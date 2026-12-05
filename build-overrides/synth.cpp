// Renderização local: MIDI recebido por USB -> FluidSynth -> saída padrão do Android (AAudio).
// O SMK-37 funciona somente como controlador; os timbres são sintetizados no celular.
#include <jni.h>
#include <aaudio/AAudio.h>
#include <android/log.h>
#include <atomic>
#include <thread>
#include <mutex>
#include <cstdio>
#include <cstdint>
#include <vector>
#include <algorithm>
#include <cmath>
#include <cstring>

extern "C" {
struct fluid_settings_t; struct fluid_synth_t;
fluid_settings_t* new_fluid_settings(void);
void delete_fluid_settings(fluid_settings_t*);
int fluid_settings_setnum(fluid_settings_t*, const char*, double);
int fluid_settings_setint(fluid_settings_t*, const char*, int);
fluid_synth_t* new_fluid_synth(fluid_settings_t*);
void delete_fluid_synth(fluid_synth_t*);
int fluid_synth_sfload(fluid_synth_t*, const char*, int);
int fluid_synth_noteon(fluid_synth_t*, int, int, int);
int fluid_synth_noteoff(fluid_synth_t*, int, int);
int fluid_synth_cc(fluid_synth_t*, int, int, int);
int fluid_synth_pitch_bend(fluid_synth_t*, int, int);
int fluid_synth_program_select(fluid_synth_t*, int, int, int, int);
int fluid_synth_write_float(fluid_synth_t*, int, void*, int, int, void*, int, int);
void fluid_synth_set_gain(fluid_synth_t*, float);
int fluid_synth_all_sounds_off(fluid_synth_t*, int);
int fluid_synth_all_notes_off(fluid_synth_t*, int);
}

#define LOG(...) __android_log_print(ANDROID_LOG_INFO, "KeysSynth", __VA_ARGS__)
#define LOGE(...) __android_log_print(ANDROID_LOG_ERROR, "KeysSynth", __VA_ARGS__)

enum { EV_ON, EV_OFF, EV_CC, EV_BEND, EV_PROG, EV_GAIN, EV_PANIC };
struct Ev { int t, ch, a, b; };

static constexpr uint32_t QN = 2048;
static Ev g_q[QN];
static std::atomic<uint32_t> g_head{0}, g_tail{0};
static std::atomic_flag g_lock = ATOMIC_FLAG_INIT;

static fluid_settings_t* g_set = nullptr;
static fluid_synth_t* g_syn = nullptr;
static int g_sf[2] = {-1, -1};
static AAudioStream* g_stream = nullptr;
static int32_t g_rate = 0, g_burst = 0;
static std::atomic<int32_t> g_outputDeviceId{0}; // Alto-falante escolhido pelo Android.
static std::atomic<int32_t> g_activeDeviceId{0};
static aaudio_format_t g_format = AAUDIO_FORMAT_PCM_FLOAT;
static std::atomic<int> g_bursts{2};
static std::mutex g_mx;
// Alocado antes do início do áudio. O callback não aloca memória.
static std::vector<float> g_floatBuffer;

static void push(Ev e) {
    while (g_lock.test_and_set(std::memory_order_acquire)) {}
    uint32_t t = g_tail.load(std::memory_order_relaxed);
    if (t - g_head.load(std::memory_order_acquire) < QN) {
        g_q[t % QN] = e;
        g_tail.store(t + 1, std::memory_order_release);
    }
    g_lock.clear(std::memory_order_release);
}

static void apply(const Ev& e) {
    if (!g_syn) return;
    switch (e.t) {
        case EV_ON:    fluid_synth_noteon(g_syn, e.ch, e.a, e.b); break;
        case EV_OFF:   fluid_synth_noteoff(g_syn, e.ch, e.a); break;
        case EV_CC:    fluid_synth_cc(g_syn, e.ch, e.a, e.b); break;
        case EV_BEND:  fluid_synth_pitch_bend(g_syn, e.ch, e.a); break;
        case EV_PROG:
            if (e.a >= 0 && e.a < 2 && g_sf[e.a] >= 0) {
                const int bank = (e.ch == 9) ? 128 : 0;
                fluid_synth_program_select(g_syn, e.ch, g_sf[e.a], bank, e.b);
            }
            break;
        case EV_GAIN:  fluid_synth_set_gain(g_syn, e.a / 1000.0f); break;
        case EV_PANIC:
            fluid_synth_all_sounds_off(g_syn, -1);
            fluid_synth_all_notes_off(g_syn, -1);
            break;
    }
}

static void drainEvents() {
    uint32_t h = g_head.load(std::memory_order_relaxed);
    const uint32_t t = g_tail.load(std::memory_order_acquire);
    while (h != t) {
        apply(g_q[h % QN]);
        ++h;
    }
    g_head.store(h, std::memory_order_release);
}

static aaudio_data_callback_result_t onAudio(AAudioStream*, void*, void* audio, int32_t frames) {
    if (!g_syn || !audio || frames <= 0) return AAUDIO_CALLBACK_RESULT_CONTINUE;
    drainEvents();

    if (g_format == AAUDIO_FORMAT_PCM_FLOAT) {
        const int rc = fluid_synth_write_float(g_syn, frames, audio, 0, 2, audio, 1, 2);
        if (rc != 0) memset(audio, 0, static_cast<size_t>(frames) * 2 * sizeof(float));
    } else if (g_format == AAUDIO_FORMAT_PCM_I16) {
        auto* out = static_cast<int16_t*>(audio);
        const int capacity = static_cast<int>(g_floatBuffer.size() / 2);
        if (capacity <= 0) {
            memset(audio, 0, static_cast<size_t>(frames) * 2 * sizeof(int16_t));
            return AAUDIO_CALLBACK_RESULT_CONTINUE;
        }
        int offset = 0;
        while (offset < frames) {
            const int count = std::min(capacity, frames - offset);
            const int rc = fluid_synth_write_float(g_syn, count,
                g_floatBuffer.data(), 0, 2, g_floatBuffer.data(), 1, 2);
            if (rc != 0) {
                memset(out + static_cast<size_t>(offset) * 2, 0,
                       static_cast<size_t>(count) * 2 * sizeof(int16_t));
            } else {
                for (int i = 0; i < count * 2; ++i) {
                    const float sample = std::max(-1.0f, std::min(1.0f, g_floatBuffer[i]));
                    out[static_cast<size_t>(offset) * 2 + i] = static_cast<int16_t>(lrintf(sample * 32767.0f));
                }
            }
            offset += count;
        }
    } else {
        memset(audio, 0, static_cast<size_t>(frames) * 2 * sizeof(float));
    }
    return AAUDIO_CALLBACK_RESULT_CONTINUE;
}

static void closeStream() {
    if (g_stream) {
        AAudioStream_requestStop(g_stream);
        AAudioStream_close(g_stream);
        g_stream = nullptr;
    }
}

static void onError(AAudioStream*, void*, aaudio_result_t err);

static bool openStream() {
    AAudioStreamBuilder* builder = nullptr;
    if (AAudio_createStreamBuilder(&builder) != AAUDIO_OK) return false;
    AAudioStreamBuilder_setDirection(builder, AAUDIO_DIRECTION_OUTPUT);
    AAudioStreamBuilder_setPerformanceMode(builder, AAUDIO_PERFORMANCE_MODE_LOW_LATENCY);
    AAudioStreamBuilder_setUsage(builder, AAUDIO_USAGE_MEDIA);
    AAudioStreamBuilder_setContentType(builder, AAUDIO_CONTENT_TYPE_MUSIC);
    const int32_t preferredDevice = g_outputDeviceId.load(std::memory_order_acquire);
    if (preferredDevice > 0) AAudioStreamBuilder_setDeviceId(builder, preferredDevice);
    AAudioStreamBuilder_setChannelCount(builder, 2);
    AAudioStreamBuilder_setDataCallback(builder, onAudio, nullptr);
    AAudioStreamBuilder_setErrorCallback(builder, onError, nullptr);
    if (g_rate > 0) AAudioStreamBuilder_setSampleRate(builder, g_rate);

    // Tenta float e, se o aparelho não aceitar, usa PCM 16-bit.
    // Cada formato tenta compartilhado e exclusivo para ampliar a compatibilidade.
    const aaudio_format_t formats[] = { AAUDIO_FORMAT_PCM_FLOAT, AAUDIO_FORMAT_PCM_I16 };
    const aaudio_sharing_mode_t modes[] = { AAUDIO_SHARING_MODE_EXCLUSIVE, AAUDIO_SHARING_MODE_SHARED };
    aaudio_result_t result = AAUDIO_ERROR_UNAVAILABLE;
    for (aaudio_format_t format : formats) {
        AAudioStreamBuilder_setFormat(builder, format);
        for (aaudio_sharing_mode_t mode : modes) {
            AAudioStreamBuilder_setSharingMode(builder, mode);
            result = AAudioStreamBuilder_openStream(builder, &g_stream);
            if (result == AAUDIO_OK && g_stream) {
                g_format = AAudioStream_getFormat(g_stream);
                break;
            }
            g_stream = nullptr;
        }
        if (g_stream) break;
    }
    AAudioStreamBuilder_delete(builder);
    if (!g_stream) {
        LOGE("Não foi possível abrir saída AAudio: %d", result);
        return false;
    }

    g_rate = AAudioStream_getSampleRate(g_stream);
    g_burst = AAudioStream_getFramesPerBurst(g_stream);
    g_activeDeviceId = AAudioStream_getDeviceId(g_stream);
    if (preferredDevice > 0 && g_activeDeviceId.load() != preferredDevice) {
        LOGE("AAudio não confirmou alto-falante solicitado. Pedido=%d, ativo=%d", preferredDevice, g_activeDeviceId.load());
    }
    const int32_t capacity = AAudioStream_getBufferCapacityInFrames(g_stream);
    const int32_t safeFrames = std::max<int32_t>(2048, capacity > 0 ? capacity : g_burst * 8);
    g_floatBuffer.resize(static_cast<size_t>(safeFrames) * 2);
    AAudioStream_setBufferSizeInFrames(g_stream, g_burst * g_bursts.load());
    LOG("AAudio pronto: %d Hz, formato=%d, burst=%d, capacity=%d, destino pedido=%d, destino ativo=%d",
        g_rate, static_cast<int>(g_format), g_burst, capacity, preferredDevice, g_activeDeviceId.load());
    return true;
}

static void onError(AAudioStream*, void*, aaudio_result_t err) {
    LOGE("AAudio callback error: %d", err);
    if (err == AAUDIO_ERROR_DISCONNECTED) {
        std::thread([] {
            std::lock_guard<std::mutex> lock(g_mx);
            closeStream();
            if (openStream()) {
                const aaudio_result_t rc = AAudioStream_requestStart(g_stream);
                if (rc != AAUDIO_OK) LOGE("Falha ao reiniciar AAudio: %d", rc);
            }
        }).detach();
    }
}

extern "C" {

JNIEXPORT jboolean JNICALL Java_com_keysworship_NativeSynth_nativeInit(
        JNIEnv* env, jobject, jstring gm, jstring kawai, jint outputDeviceId) {
    std::lock_guard<std::mutex> lock(g_mx);
    if (outputDeviceId > 0) g_outputDeviceId = outputDeviceId;
    if (g_syn && g_stream) return JNI_TRUE;
    if (!openStream()) return JNI_FALSE;

    g_set = new_fluid_settings();
    if (!g_set) { closeStream(); return JNI_FALSE; }
    fluid_settings_setnum(g_set, "synth.sample-rate", g_rate);
    fluid_settings_setint(g_set, "synth.threadsafe-api", 0);
    fluid_settings_setint(g_set, "synth.polyphony", 96);
    fluid_settings_setint(g_set, "synth.cpu-cores", 1);
    fluid_settings_setint(g_set, "synth.chorus.active", 0);
    fluid_settings_setint(g_set, "synth.reverb.active", 1);
    g_syn = new_fluid_synth(g_set);
    if (!g_syn) {
        delete_fluid_settings(g_set); g_set = nullptr; closeStream();
        return JNI_FALSE;
    }

    const char* gmPath = env->GetStringUTFChars(gm, nullptr);
    const char* kawaiPath = env->GetStringUTFChars(kawai, nullptr);
    g_sf[0] = fluid_synth_sfload(g_syn, gmPath, 1);
    g_sf[1] = fluid_synth_sfload(g_syn, kawaiPath, 1);
    env->ReleaseStringUTFChars(gm, gmPath);
    env->ReleaseStringUTFChars(kawai, kawaiPath);
    fluid_synth_set_gain(g_syn, 0.8f);
    LOG("SoundFonts: GeneralUser=%d Kawai=%d; rate=%d format=%d burst=%d",
        g_sf[0], g_sf[1], g_rate, static_cast<int>(g_format), g_burst);
    if (g_sf[0] < 0 && g_sf[1] < 0) {
        delete_fluid_synth(g_syn); g_syn = nullptr;
        delete_fluid_settings(g_set); g_set = nullptr;
        closeStream();
        return JNI_FALSE;
    }

    const aaudio_result_t rc = AAudioStream_requestStart(g_stream);
    if (rc != AAUDIO_OK) {
        LOGE("AAudioStream_requestStart falhou: %d", rc);
        closeStream();
        delete_fluid_synth(g_syn); g_syn = nullptr;
        delete_fluid_settings(g_set); g_set = nullptr;
        return JNI_FALSE;
    }
    return JNI_TRUE;
}

JNIEXPORT void JNICALL Java_com_keysworship_NativeSynth_nativeEvent(
        JNIEnv*, jobject, jint type, jint channel, jint a, jint b) {
    if (g_syn) push(Ev{type, channel, a, b});
}

JNIEXPORT void JNICALL Java_com_keysworship_NativeSynth_nativeSetOutputDevice(JNIEnv*, jobject, jint deviceId) {
    if (deviceId <= 0) return;
    std::lock_guard<std::mutex> lock(g_mx);
    const int32_t previous = g_outputDeviceId.exchange(deviceId, std::memory_order_acq_rel);
    if (previous == deviceId || !g_syn || !g_stream) return;
    LOG("Alterando saída de áudio: dispositivo %d -> %d", previous, deviceId);
    closeStream();
    if (openStream()) {
        const aaudio_result_t rc = AAudioStream_requestStart(g_stream);
        if (rc != AAUDIO_OK) {
            LOGE("Não foi possível reiniciar áudio no dispositivo %d: %d", deviceId, rc);
            closeStream();
        }
    }
}

JNIEXPORT void JNICALL Java_com_keysworship_NativeSynth_nativeSetBursts(JNIEnv*, jobject, jint n) {
    g_bursts = n < 1 ? 1 : n;
    if (g_stream) AAudioStream_setBufferSizeInFrames(g_stream, g_burst * g_bursts.load());
}

JNIEXPORT jstring JNICALL Java_com_keysworship_NativeSynth_nativeInfo(JNIEnv* env, jobject) {
    char buffer[192] = "áudio parado";
    if (g_stream && g_rate > 0) {
        const int32_t size = AAudioStream_getBufferSizeInFrames(g_stream);
        const int32_t xruns = AAudioStream_getXRunCount(g_stream);
        const char* format = g_format == AAUDIO_FORMAT_PCM_FLOAT ? "FLOAT" :
                             (g_format == AAUDIO_FORMAT_PCM_I16 ? "PCM16" : "OUTRO");
        snprintf(buffer, sizeof(buffer), "%d Hz · %s · saída %d/%d · buffer %.1f ms · falhas %d",
                 g_rate, format, g_activeDeviceId.load(), g_outputDeviceId.load(),
                 1000.0 * size / g_rate, xruns < 0 ? 0 : xruns);
    }
    return env->NewStringUTF(buffer);
}

JNIEXPORT void JNICALL Java_com_keysworship_NativeSynth_nativeStop(JNIEnv*, jobject) {
    std::lock_guard<std::mutex> lock(g_mx);
    closeStream();
    if (g_syn) { delete_fluid_synth(g_syn); g_syn = nullptr; }
    if (g_set) { delete_fluid_settings(g_set); g_set = nullptr; }
    g_sf[0] = g_sf[1] = -1;
    g_activeDeviceId = 0;
    g_floatBuffer.clear();
    g_head.store(0, std::memory_order_release);
    g_tail.store(0, std::memory_order_release);
}

} // extern "C"