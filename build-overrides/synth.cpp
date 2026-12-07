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
#include <cstddef>
#include <vector>
#include <algorithm>
#include <cmath>
#include <cstring>
#include <string>
#include <chrono>
#include <new>
#include <unistd.h>

extern "C" {
struct fluid_settings_t; struct fluid_synth_t;
fluid_settings_t* new_fluid_settings(void);
void delete_fluid_settings(fluid_settings_t*);
int fluid_settings_setnum(fluid_settings_t*, const char*, double);
int fluid_settings_setint(fluid_settings_t*, const char*, int);
fluid_synth_t* new_fluid_synth(fluid_settings_t*);
void delete_fluid_synth(fluid_synth_t*);
int fluid_synth_sfload(fluid_synth_t*, const char*, int);
int fluid_synth_sfunload(fluid_synth_t*, int, int);
int fluid_synth_noteon(fluid_synth_t*, int, int, int);
int fluid_synth_noteoff(fluid_synth_t*, int, int);
void fluid_synth_set_gen(fluid_synth_t*, int, int, float);
int fluid_synth_cc(fluid_synth_t*, int, int, int);
int fluid_synth_pitch_bend(fluid_synth_t*, int, int);
int fluid_synth_key_pressure(fluid_synth_t*, int, int, int);
int fluid_synth_channel_pressure(fluid_synth_t*, int, int);
int fluid_synth_program_select(fluid_synth_t*, int, int, int, int);
typedef struct _fluid_sfont_t fluid_sfont_t;
typedef struct _fluid_preset_t fluid_preset_t;
fluid_sfont_t* fluid_synth_get_sfont_by_id(fluid_synth_t*, int);
void fluid_sfont_iteration_start(fluid_sfont_t*);
fluid_preset_t* fluid_sfont_iteration_next(fluid_sfont_t*);
const char* fluid_preset_get_name(fluid_preset_t*);
int fluid_preset_get_banknum(fluid_preset_t*);
int fluid_preset_get_num(fluid_preset_t*);
int fluid_synth_write_float(fluid_synth_t*, int, void*, int, int, void*, int, int);
void fluid_synth_set_gain(fluid_synth_t*, float);
int fluid_synth_all_sounds_off(fluid_synth_t*, int);
int fluid_synth_all_notes_off(fluid_synth_t*, int);
}

#define LOG(...) __android_log_print(ANDROID_LOG_INFO, "KeysWorship", __VA_ARGS__)
#define LOGE(...) __android_log_print(ANDROID_LOG_ERROR, "KeysWorship", __VA_ARGS__)

enum { EV_ON, EV_OFF, EV_CC, EV_BEND, EV_PROG, EV_GAIN, EV_PANIC, EV_PAD, EV_EFFECTS, EV_PAD_PLAY, EV_PAD_STOP, EV_PAD_EFFECTS, EV_PROG_BANK, EV_CHANNEL_PRESSURE, EV_KEY_PRESSURE };
static constexpr int PAD_CHANNEL = 14;
// Cada timbre mantém o envelope natural de release definido no SoundFont.
struct Ev {
    int t, ch, a, b;
    uint64_t targetFrame = 0;
    uint32_t noteToken = 0;
};

static constexpr size_t QN = 2048;
static_assert((QN & (QN - 1)) == 0, "Event queue size must be a power of two");
struct QueueCell {
    std::atomic<size_t> sequence{0};
    Ev data{};
};
static QueueCell g_q[QN];
static std::atomic<size_t> g_enqueuePos{0}, g_dequeuePos{0};
static std::atomic<uint64_t> g_eventDropped{0};
static Ev g_scheduledHeap[QN];
static size_t g_scheduledCount = 0; // somente thread de renderização
static std::atomic<uint64_t> g_audioFramePosition{0};
static std::atomic<uint32_t> g_noteGeneration[16][128] = {};

static fluid_settings_t* g_set = nullptr;
static fluid_synth_t* g_syn = nullptr;       // barramento principal: teclado
static fluid_synth_t* g_padSyn = nullptr;    // barramento independente: pads e bateria
static constexpr int MAX_SOUND_FONTS = 10;
static int g_sf[MAX_SOUND_FONTS] = {-1, -1, -1, -1, -1, -1, -1, -1, -1, -1};
static int g_padSf[MAX_SOUND_FONTS] = {-1, -1, -1, -1, -1, -1, -1, -1, -1, -1};
struct StreamErrorContext { uint64_t generation; };
static StreamErrorContext* g_streamErrorContext = nullptr; // vive até AAudioStream_close concluir os callbacks.
static std::atomic<uint64_t> g_routeGeneration{1};
static AAudioStream* g_stream = nullptr;
static int32_t g_rate = 0, g_burst = 0;
static std::atomic<int32_t> g_outputDeviceId{-1}; // -1 = rota padrão do Android.
static std::atomic<int32_t> g_activeDeviceId{0};
static std::atomic<bool> g_activeSharedOutput{false};
static std::atomic<bool> g_safeRoutingMode{false};
static std::atomic<int32_t> g_activePerformanceMode{AAUDIO_PERFORMANCE_MODE_NONE};
// Tablet backend: same FluidSynth renderer, delivered through Android AudioTrack.
static std::atomic<bool> g_trackBackendRequested{false};
static std::atomic<bool> g_trackFallbackActive{false};
static std::atomic<bool> g_outputMuted{true};
static std::atomic<bool> g_routeFailed{false};
static std::atomic<int32_t> g_testToneFrames{0};
static std::atomic<int32_t> g_testToneTotalFrames{0};
static float g_testTonePhase = 0.0f; // acessado somente pelo callback AAudio
static std::atomic<uint64_t> g_audioCallbackCount{0};
static std::atomic<uint64_t> g_lastMonitoredCallbackCount{0};
static std::atomic<int> g_stalledCallbackPolls{0};
static std::atomic<bool> g_recoveryPending{false};
static std::atomic<int32_t> g_audioPeakPercent{0};
// Ganho master aplicado no último estágio da mixagem para controlar também pads e efeitos.
static std::atomic<float> g_masterGain{0.55f};
static std::atomic<float> g_toneCutoff{1.0f};
static std::atomic<float> g_toneDrive{0.0f};
static std::atomic<float> g_toneEqLow{0.5f}, g_toneEqMid{0.5f}, g_toneEqHigh{0.5f};
static std::atomic<float> g_masterCompressor{0.0f};
static std::atomic<float> g_chorusAmount{0.0f};
static std::vector<float> g_chorusL, g_chorusR;
static size_t g_chorusPos = 0;
static float g_chorusPhase = 0.0f;
static float g_lastChorusAmount = 0.0f;
static float g_compressorEnvelope = 0.0f;
static float g_filterStateLeft = 0.0f;
static float g_filterStateRight = 0.0f;
static float g_eqLowStateLeft = 0.0f, g_eqLowStateRight = 0.0f;
static float g_eqMidStateLeft = 0.0f, g_eqMidStateRight = 0.0f;
static bool g_lastEqEnabled = false;
static std::atomic<float> g_drumSampleGain{1.0f};
static std::atomic<float> g_customPadVolume[16] = {
    1.0f, 1.0f, 1.0f, 1.0f, 1.0f, 1.0f, 1.0f, 1.0f,
    1.0f, 1.0f, 1.0f, 1.0f, 1.0f, 1.0f, 1.0f, 1.0f
};
static aaudio_format_t g_format = AAUDIO_FORMAT_PCM_FLOAT;
// 0 = AUTO (ajuste dinâmico); valores positivos representam múltiplos do burst AAudio.
static std::atomic<int> g_bursts{0};
static std::atomic<int> g_autoBufferBursts{1};
static std::atomic<int> g_lastXRunCount{-1};
static std::atomic<int> g_stableXRunPolls{0};
static std::mutex g_mx;
// Alocado antes do início do áudio. O callback não aloca memória.
static std::vector<float> g_floatBuffer;
static std::vector<float> g_padRenderBuffer;
static bool g_padEnabled = false;
// Efeitos do teclado: jamais recebem áudio de bateria ou pads.
static std::atomic<int> g_reverbAmount{0}, g_delayAmount{0};
static std::atomic<bool> g_reverbEnabled{false}, g_delayEnabled{false};
static std::atomic<int> g_keyboardDelayFrames{16320};
static std::vector<float> g_delayL, g_delayR;
static size_t g_delayPos = 0;
static std::vector<float> g_reverbBuffers[8];
static size_t g_reverbPos[8] = {};
static float g_reverbDamp[8] = {};
// Efeitos independentes do barramento Pads/Drums.
static std::atomic<int> g_padReverbAmount{0}, g_padDelayAmount{0};
static std::atomic<bool> g_padReverbEnabled{false}, g_padDelayEnabled{false};
static std::vector<float> g_padDelayL, g_padDelayR;
static size_t g_padDelayPos = 0;
static std::vector<float> g_padReverbBuffers[8];
static size_t g_padReverbPos[8] = {};
static float g_padReverbDamp[8] = {};

struct CustomPadSample {
    std::vector<float> stereo;
    int sampleRate = 48000;
};
static std::atomic<CustomPadSample*> g_customPadSamples[16] = {};
static std::vector<CustomPadSample*> g_ownedCustomPadSamples;
static std::mutex g_customPadMutex;
static std::atomic<int> g_customPadReaders{0};
// These playback cursors are only accessed by the AAudio callback thread.
static bool g_customPadPlaying[16] = {};
static double g_customPadPosition[16] = {};
static float g_customPadVelocity[16] = {};

// Gravador WAV: o callback só copia amostras para uma fila fixa; a escrita em disco
// acontece nesta thread separada para preservar o buffer mínimo de áudio.
static constexpr uint64_t REC_RING_SAMPLES = 1ULL << 22; // 8 MiB, cerca de 43 s em 48 kHz estéreo.
static std::vector<int16_t> g_recRing;
static std::atomic<uint64_t> g_recWrite{0}, g_recRead{0}, g_recDropped{0};
static std::atomic<bool> g_recActive{false};
static std::mutex g_recControlMutex;
static std::thread g_recWriter;

static void resetEventQueue() {
    for (size_t i = 0; i < QN; ++i)
        g_q[i].sequence.store(i, std::memory_order_relaxed);
    g_enqueuePos.store(0, std::memory_order_relaxed);
    g_dequeuePos.store(0, std::memory_order_relaxed);
    g_eventDropped.store(0, std::memory_order_relaxed);
    g_scheduledCount = 0;
    g_audioFramePosition.store(0, std::memory_order_release);
    for (int channel = 0; channel < 16; ++channel)
        for (int note = 0; note < 128; ++note)
            g_noteGeneration[channel][note].store(0, std::memory_order_relaxed);
}

static void push(Ev e) {
    size_t pos = g_enqueuePos.load(std::memory_order_relaxed);
    QueueCell* cell = nullptr;
    for (;;) {
        cell = &g_q[pos & (QN - 1)];
        const size_t sequence = cell->sequence.load(std::memory_order_acquire);
        const std::intptr_t difference =
            static_cast<std::intptr_t>(sequence) - static_cast<std::intptr_t>(pos);
        if (difference == 0) {
            if (g_enqueuePos.compare_exchange_weak(
                    pos, pos + 1, std::memory_order_relaxed, std::memory_order_relaxed))
                break;
        } else if (difference < 0) {
            g_eventDropped.fetch_add(1, std::memory_order_relaxed);
            return; // Nunca bloqueia uma thread de controle esperando a fila liberar.
        } else {
            pos = g_enqueuePos.load(std::memory_order_relaxed);
        }
    }
    cell->data = e;
    cell->sequence.store(pos + 1, std::memory_order_release);
}

static bool popEvent(Ev& event) {
    size_t pos = g_dequeuePos.load(std::memory_order_relaxed);
    QueueCell* cell = nullptr;
    for (;;) {
        cell = &g_q[pos & (QN - 1)];
        const size_t sequence = cell->sequence.load(std::memory_order_acquire);
        const std::intptr_t difference =
            static_cast<std::intptr_t>(sequence) - static_cast<std::intptr_t>(pos + 1);
        if (difference == 0) {
            if (g_dequeuePos.compare_exchange_weak(
                    pos, pos + 1, std::memory_order_relaxed, std::memory_order_relaxed))
                break;
        } else if (difference < 0) {
            return false;
        } else {
            pos = g_dequeuePos.load(std::memory_order_relaxed);
        }
    }
    event = cell->data;
    cell->sequence.store(pos + QN, std::memory_order_release);
    return true;
}

static void clearDelayBuffers(bool padBus = false) {
    auto& left = padBus ? g_padDelayL : g_delayL;
    auto& right = padBus ? g_padDelayR : g_delayR;
    size_t& position = padBus ? g_padDelayPos : g_delayPos;
    std::fill(left.begin(), left.end(), 0.0f);
    std::fill(right.begin(), right.end(), 0.0f);
    position = 0;
}

static void clearReverbBuffers(bool padBus = false) {
    auto* buffers = padBus ? g_padReverbBuffers : g_reverbBuffers;
    auto* positions = padBus ? g_padReverbPos : g_reverbPos;
    auto* damping = padBus ? g_padReverbDamp : g_reverbDamp;
    for (int i = 0; i < 8; ++i) {
        std::fill(buffers[i].begin(), buffers[i].end(), 0.0f);
        positions[i] = 0;
        damping[i] = 0.0f;
    }
}

static void apply(const Ev& e) {
    if (!g_syn || !g_padSyn) return;
    switch (e.t) {
        case EV_ON: {
            // Canal 10 MIDI (índice 9) é dedicado ao barramento dos pads/drums.
            fluid_synth_t* target = (e.ch == 9) ? g_padSyn : g_syn;
            fluid_synth_noteon(target, e.ch, e.a, e.b);
            if (g_padEnabled && e.ch != 9 && e.ch != PAD_CHANNEL) {
                const int padVelocity = std::max(1, std::min(127, (e.b * 78) / 100));
                fluid_synth_noteon(g_padSyn, PAD_CHANNEL, e.a, padVelocity);
            }
            break;
        }
        case EV_OFF: {
            fluid_synth_t* target = (e.ch == 9) ? g_padSyn : g_syn;
            fluid_synth_noteoff(target, e.ch, e.a);
            if (g_padEnabled && e.ch != 9 && e.ch != PAD_CHANNEL)
                fluid_synth_noteoff(g_padSyn, PAD_CHANNEL, e.a);
            break;
        }
        case EV_CC: {
            fluid_synth_t* target = (e.ch == 9) ? g_padSyn : g_syn;
            fluid_synth_cc(target, e.ch, e.a, e.b);
            if (g_padEnabled && e.ch != 9 && e.ch != PAD_CHANNEL &&
                (e.a == 1 || e.a == 11 || e.a == 64))
                fluid_synth_cc(g_padSyn, PAD_CHANNEL, e.a, e.b);
            break;
        }
        case EV_BEND: {
            fluid_synth_t* target = (e.ch == 9) ? g_padSyn : g_syn;
            fluid_synth_pitch_bend(target, e.ch, e.a);
            break;
        }
        case EV_CHANNEL_PRESSURE: {
            fluid_synth_t* target = (e.ch == 9) ? g_padSyn : g_syn;
            fluid_synth_channel_pressure(target, e.ch, e.a);
            break;
        }
        case EV_KEY_PRESSURE: {
            fluid_synth_t* target = (e.ch == 9) ? g_padSyn : g_syn;
            fluid_synth_key_pressure(target, e.ch, e.a, e.b);
            break;
        }
        case EV_GAIN: {
            const float gain = std::max(0.0f, std::min(1.5f, e.a / 1000.0f));
            g_masterGain.store(gain, std::memory_order_release);
            break;
        }
        case EV_PROG: {
            const bool drumChannel = (e.ch == 9);
            fluid_synth_t* target = drumChannel ? g_padSyn : g_syn;
            int* soundFonts = drumChannel ? g_padSf : g_sf;
            int sfIndex = e.a;
            if (sfIndex < 0 || sfIndex >= MAX_SOUND_FONTS || soundFonts[sfIndex] < 0) {
                const int alternate = (soundFonts[0] >= 0) ? 0 : 1;
                if (soundFonts[alternate] >= 0) sfIndex = alternate;
            }
            if (sfIndex >= 0 && sfIndex < MAX_SOUND_FONTS && soundFonts[sfIndex] >= 0) {
                const int bank = drumChannel ? 128 : 0;
                int rc = fluid_synth_program_select(target, e.ch, soundFonts[sfIndex], bank, e.b);
                if (rc != 0)
                    rc = fluid_synth_program_select(target, e.ch, soundFonts[sfIndex], 0, e.b);
                if (rc != 0) {
                    LOGE("Falha ao selecionar timbre: canal=%d sf=%d programa=%d rc=%d",
                        e.ch, sfIndex, e.b, rc);
                } else if (!drumChannel) {
                }
            } else {
                LOGE("Nenhum SoundFont disponível para o canal %d (solicitado=%d)", e.ch, e.a);
            }
            break;
        }
        case EV_PROG_BANK: {
            const bool drumChannel = (e.ch == 9);
            fluid_synth_t* target = drumChannel ? g_padSyn : g_syn;
            int* soundFonts = drumChannel ? g_padSf : g_sf;
            const int sfIndex = e.a;
            const int bank = static_cast<unsigned int>(e.b) >> 7;
            const int program = e.b & 0x7f;
            if (sfIndex >= 0 && sfIndex < MAX_SOUND_FONTS && soundFonts[sfIndex] >= 0) {
                const int selectedBank = drumChannel ? 128 : bank;
                const int rc = fluid_synth_program_select(
                    target, e.ch, soundFonts[sfIndex], selectedBank, program
                );
                if (rc != 0) {
                    LOGE("Falha ao selecionar preset SoundFont: canal=%d sf=%d banco=%d programa=%d rc=%d",
                        e.ch, sfIndex, selectedBank, program, rc);
                } else if (!drumChannel) {
                }
            } else {
                LOGE("SoundFont indisponível para seleção: slot=%d", sfIndex);
            }
            break;
        }
        case EV_PAD: {
            const bool enabled = e.ch != 0;
            const float volume = std::max(0, std::min(1000, e.a)) / 1000.0f;
            if (enabled && !g_padEnabled && g_padSf[0] >= 0)
                fluid_synth_program_select(g_padSyn, PAD_CHANNEL, g_padSf[0], 0, 89);
            g_padEnabled = enabled;
            fluid_synth_cc(g_padSyn, PAD_CHANNEL, 7, static_cast<int>(volume * 127.0f));
            if (!enabled) fluid_synth_all_sounds_off(g_padSyn, PAD_CHANNEL);
            break;
        }
        case EV_EFFECTS: {
            // Rack exclusivo do teclado.
            const int reverb = std::max(0, std::min(1000, e.a));
            const int delay = std::max(0, std::min(1000, e.b));
            const bool reverbEnabled = (e.ch & 1) != 0;
            const bool delayEnabled = (e.ch & 2) != 0;
            g_reverbAmount.store(reverb, std::memory_order_release);
            g_delayAmount.store(delay, std::memory_order_release);
            g_reverbEnabled.store(reverbEnabled, std::memory_order_release);
            g_delayEnabled.store(delayEnabled, std::memory_order_release);
            if (!reverbEnabled || reverb == 0) clearReverbBuffers(false);
            if (!delayEnabled || delay == 0) clearDelayBuffers(false);
            break;
        }
        case EV_PAD_EFFECTS: {
            // Rack exclusivo de pads e bateria: não compartilha buffers com o teclado.
            const int reverb = std::max(0, std::min(1000, e.a));
            const int delay = std::max(0, std::min(1000, e.b));
            const bool reverbEnabled = (e.ch & 1) != 0;
            const bool delayEnabled = (e.ch & 2) != 0;
            g_padReverbAmount.store(reverb, std::memory_order_release);
            g_padDelayAmount.store(delay, std::memory_order_release);
            g_padReverbEnabled.store(reverbEnabled, std::memory_order_release);
            g_padDelayEnabled.store(delayEnabled, std::memory_order_release);
            if (!reverbEnabled || reverb == 0) clearReverbBuffers(true);
            if (!delayEnabled || delay == 0) clearDelayBuffers(true);
            break;
        }
        case EV_PAD_PLAY:
            if (e.ch >= 0 && e.ch < 16 &&
                g_customPadSamples[e.ch].load(std::memory_order_acquire)) {
                g_customPadPosition[e.ch] = 0.0;
                g_customPadVelocity[e.ch] = std::max(1, std::min(127, e.a)) / 127.0f;
                g_customPadPlaying[e.ch] = true;
            }
            break;
        case EV_PAD_STOP:
            if (e.ch >= 0 && e.ch < 16) {
                g_customPadPlaying[e.ch] = false;
                g_customPadPosition[e.ch] = 0.0;
                g_customPadVelocity[e.ch] = 0.0f;
            }
            break;
        case EV_PANIC:
            // Invalida também eventos futuros de ARP/Repeat, não apenas as vozes atuais.
            g_scheduledCount = 0;
            for (int ch = 0; ch < 16; ++ch) {
                for (int note = 0; note < 128; ++note)
                    g_noteGeneration[ch][note].fetch_add(1, std::memory_order_acq_rel);
                fluid_synth_all_sounds_off(g_syn, ch);
                fluid_synth_all_sounds_off(g_padSyn, ch);
            }
            for (int pad = 0; pad < 16; ++pad) {
                g_customPadPlaying[pad] = false;
                g_customPadPosition[pad] = 0.0;
                g_customPadVelocity[pad] = 0.0f;
            }
            break;
    }
}

static bool prepareEffects() {
    try {
        const int rate = g_rate > 0 ? g_rate : 48000;
        const int padDelayFrames = std::max(1, static_cast<int>(rate * 0.34));
        const int keyboardDelayCapacity = std::max(1, static_cast<int>(rate * 1.55f));
        g_delayL.assign(static_cast<size_t>(keyboardDelayCapacity), 0.0f);
        g_delayR.assign(static_cast<size_t>(keyboardDelayCapacity), 0.0f);
        g_padDelayL.assign(static_cast<size_t>(padDelayFrames), 0.0f);
        g_padDelayR.assign(static_cast<size_t>(padDelayFrames), 0.0f);
        g_keyboardDelayFrames.store(padDelayFrames, std::memory_order_release);
        const int chorusFrames = std::max(1, static_cast<int>(rate * 0.055f));
        g_chorusL.assign(static_cast<size_t>(chorusFrames), 0.0f);
        g_chorusR.assign(static_cast<size_t>(chorusFrames), 0.0f);
        g_chorusPos = 0;
        g_chorusPhase = 0.0f;
        const float times[4] = {0.0297f, 0.0371f, 0.0411f, 0.0437f};
        for (int i = 0; i < 4; ++i) {
            const int length = std::max(1, static_cast<int>(rate * times[i]));
            g_reverbBuffers[i * 2].assign(static_cast<size_t>(length), 0.0f);
            g_reverbBuffers[i * 2 + 1].assign(static_cast<size_t>(length + 17), 0.0f);
            g_padReverbBuffers[i * 2].assign(static_cast<size_t>(length), 0.0f);
            g_padReverbBuffers[i * 2 + 1].assign(static_cast<size_t>(length + 17), 0.0f);
        }
        // Scratch fixo para o segundo barramento; nenhuma alocação ocorre no callback.
        if (g_padRenderBuffer.size() < 8192) g_padRenderBuffer.assign(8192, 0.0f);
        clearDelayBuffers(false);
        clearReverbBuffers(false);
        clearDelayBuffers(true);
        clearReverbBuffers(true);
        g_reverbAmount.store(0, std::memory_order_release);
        g_delayAmount.store(0, std::memory_order_release);
        g_reverbEnabled.store(false, std::memory_order_release);
        g_delayEnabled.store(false, std::memory_order_release);
        g_padReverbAmount.store(0, std::memory_order_release);
        g_padDelayAmount.store(0, std::memory_order_release);
        g_padReverbEnabled.store(false, std::memory_order_release);
        g_padDelayEnabled.store(false, std::memory_order_release);
        g_padEnabled = false;
        return true;
    } catch (...) {
        LOGE("Não foi possível preparar os buffers independentes de efeitos");
        return false;
    }
}

static void processCustomPads(float* samples, int32_t frames) {
    if (!samples || frames <= 0) return;
    g_customPadReaders.fetch_add(1, std::memory_order_seq_cst);
    const int outputRate = g_rate > 0 ? g_rate : 48000;
    const float drumGain = g_drumSampleGain.load(std::memory_order_acquire);
    for (int pad = 0; pad < 16; ++pad) {
        if (!g_customPadPlaying[pad]) continue;
        const float padGain = g_customPadVolume[pad].load(std::memory_order_acquire);
        CustomPadSample* sound = g_customPadSamples[pad].load(std::memory_order_acquire);
        if (!sound || sound->stereo.size() < 2 || sound->sampleRate <= 0) {
            g_customPadPlaying[pad] = false;
            continue;
        }
        double position = g_customPadPosition[pad];
        const double step = static_cast<double>(sound->sampleRate) / outputRate;
        const size_t count = sound->stereo.size() / 2;
        for (int frame = 0; frame < frames; ++frame) {
            const size_t sourceIndex = static_cast<size_t>(position);
            if (sourceIndex >= count) {
                g_customPadPlaying[pad] = false;
                position = 0.0;
                break;
            }
            // Interpolação linear estéreo preserva panorâmica e evita degraus
            // quando o sample usa taxa diferente da saída do sintetizador.
            const size_t nextIndex = std::min(sourceIndex + 1, count - 1);
            const float fraction = static_cast<float>(position - static_cast<double>(sourceIndex));
            const float left = sound->stereo[sourceIndex * 2] +
                (sound->stereo[nextIndex * 2] - sound->stereo[sourceIndex * 2]) * fraction;
            const float right = sound->stereo[sourceIndex * 2 + 1] +
                (sound->stereo[nextIndex * 2 + 1] - sound->stereo[sourceIndex * 2 + 1]) * fraction;
            const double attackFrames = std::max(1.0, sound->sampleRate * 0.0015);
            const double releaseFrames = std::max(1.0, sound->sampleRate * 0.004);
            const float attackGain = static_cast<float>(
                std::min(1.0, std::max(0.0, position / attackFrames)));
            const double remainingFrames = static_cast<double>(count - 1 - sourceIndex);
            const float releaseGain = static_cast<float>(
                std::min(1.0, std::max(0.0, remainingFrames / releaseFrames)));
            const float velocityGain = g_customPadVelocity[pad];
            const float gain = 0.72f * drumGain * padGain * velocityGain *
                std::min(attackGain, releaseGain);
            samples[frame * 2] += left * gain;
            samples[frame * 2 + 1] += right * gain;
            position += step;
        }
        g_customPadPosition[pad] = position;
    }
    g_customPadReaders.fetch_sub(1, std::memory_order_seq_cst);
}

static void collectUnusedCustomPadSamples() {
    if (g_customPadReaders.load(std::memory_order_seq_cst) != 0) return;
    std::lock_guard<std::mutex> lock(g_customPadMutex);
    if (g_customPadReaders.load(std::memory_order_seq_cst) != 0) return;
    auto it = g_ownedCustomPadSamples.begin();
    while (it != g_ownedCustomPadSamples.end()) {
        CustomPadSample* sample = *it;
        bool isCurrent = false;
        for (int pad = 0; pad < 16; ++pad) {
            if (g_customPadSamples[pad].load(std::memory_order_acquire) == sample) {
                isCurrent = true;
                break;
            }
        }
        if (isCurrent) {
            ++it;
        } else {
            delete sample;
            it = g_ownedCustomPadSamples.erase(it);
        }
    }
}

static void processEffects(float* samples, int32_t frames, bool padBus = false) {
    if (!samples || frames <= 0) return;
    const int reverbSetting = (padBus ? g_padReverbEnabled : g_reverbEnabled).load(std::memory_order_acquire)
        ? (padBus ? g_padReverbAmount : g_reverbAmount).load(std::memory_order_acquire) : 0;
    const int delaySetting = (padBus ? g_padDelayEnabled : g_delayEnabled).load(std::memory_order_acquire)
        ? (padBus ? g_padDelayAmount : g_delayAmount).load(std::memory_order_acquire) : 0;
    const float toneCutoff = padBus ? 1.0f : g_toneCutoff.load(std::memory_order_acquire);
    const float toneDrive = padBus ? 0.0f : g_toneDrive.load(std::memory_order_acquire);
    const float eqLow = padBus ? 0.5f : g_toneEqLow.load(std::memory_order_acquire);
    const float eqMid = padBus ? 0.5f : g_toneEqMid.load(std::memory_order_acquire);
    const float eqHigh = padBus ? 0.5f : g_toneEqHigh.load(std::memory_order_acquire);
    const float chorusMix = padBus ? 0.0f : g_chorusAmount.load(std::memory_order_acquire);
    if (!padBus && chorusMix > 0.001f && g_lastChorusAmount <= 0.001f) {
        std::fill(g_chorusL.begin(), g_chorusL.end(), 0.0f);
        std::fill(g_chorusR.begin(), g_chorusR.end(), 0.0f);
        g_chorusPos = 0;
        g_chorusPhase = 0.0f;
    }
    if (!padBus) g_lastChorusAmount = chorusMix;
    const float lowGain = powf(10.0f, (eqLow - 0.5f) * 18.0f / 20.0f);
    const float midGain = powf(10.0f, (eqMid - 0.5f) * 18.0f / 20.0f);
    const float highGain = powf(10.0f, (eqHigh - 0.5f) * 18.0f / 20.0f);
    const float sampleRate = static_cast<float>(std::max(8000, g_rate));
    const float cutoffHz = 120.0f + toneCutoff * toneCutoff * 17880.0f;
    const float filterAlpha = 1.0f - expf(-6.28318530718f * cutoffHz / sampleRate);
    const float eqLowAlpha = 1.0f - expf(-6.28318530718f * 180.0f / sampleRate);
    const float eqMidAlpha = 1.0f - expf(-6.28318530718f * 2800.0f / sampleRate);

    auto& delayL = padBus ? g_padDelayL : g_delayL;
    auto& delayR = padBus ? g_padDelayR : g_delayR;
    size_t& delayPos = padBus ? g_padDelayPos : g_delayPos;
    auto* reverbBuffers = padBus ? g_padReverbBuffers : g_reverbBuffers;
    auto* reverbPos = padBus ? g_padReverbPos : g_reverbPos;
    auto* reverbDamp = padBus ? g_padReverbDamp : g_reverbDamp;

    const bool eqNeutral = std::fabs(eqLow - 0.5f) < 0.001f &&
        std::fabs(eqMid - 0.5f) < 0.001f && std::fabs(eqHigh - 0.5f) < 0.001f;
    if (!padBus) {
        const bool eqEnabled = !eqNeutral;
        if (eqEnabled && !g_lastEqEnabled) {
            g_eqLowStateLeft = g_eqLowStateRight = 0.0f;
            g_eqMidStateLeft = g_eqMidStateRight = 0.0f;
        }
        g_lastEqEnabled = eqEnabled;
    }
    if (reverbSetting == 0 && delaySetting == 0 && toneCutoff >= 0.999f &&
        toneDrive <= 0.001f && eqNeutral && chorusMix <= 0.001f) {
        // A proteção final é aplicada depois da soma dos barramentos e do Master.
        return;
    }

    const float reverbMix = reverbSetting / 1000.0f;
    const float delayMix = delaySetting / 1000.0f;
    const float feedback = 0.70f;
    for (int frame = 0; frame < frames; ++frame) {
        float dryL = samples[frame * 2];
        float dryR = samples[frame * 2 + 1];
        if (!padBus && toneCutoff < 0.999f) {
            g_filterStateLeft += filterAlpha * (dryL - g_filterStateLeft);
            g_filterStateRight += filterAlpha * (dryR - g_filterStateRight);
            dryL = g_filterStateLeft;
            dryR = g_filterStateRight;
        }
        if (!padBus && toneDrive > 0.001f) {
            const float driveGain = 1.0f + toneDrive * 11.0f;
            const float normalizer = tanhf(driveGain);
            dryL = tanhf(dryL * driveGain) / normalizer;
            dryR = tanhf(dryR * driveGain) / normalizer;
        }
        if (!padBus && !eqNeutral) {
            g_eqLowStateLeft += eqLowAlpha * (dryL - g_eqLowStateLeft);
            g_eqLowStateRight += eqLowAlpha * (dryR - g_eqLowStateRight);
            g_eqMidStateLeft += eqMidAlpha * (dryL - g_eqMidStateLeft);
            g_eqMidStateRight += eqMidAlpha * (dryR - g_eqMidStateRight);
            const float lowL = g_eqLowStateLeft;
            const float lowR = g_eqLowStateRight;
            const float midL = g_eqMidStateLeft - lowL;
            const float midR = g_eqMidStateRight - lowR;
            const float highL = dryL - g_eqMidStateLeft;
            const float highR = dryR - g_eqMidStateRight;
            dryL = lowL * lowGain + midL * midGain + highL * highGain;
            dryR = lowR * lowGain + midR * midGain + highR * highGain;
        }
        if (!padBus && chorusMix > 0.001f && !g_chorusL.empty() && !g_chorusR.empty()) {
            const float rate = static_cast<float>(std::max(8000, g_rate));
            const float modulation = sinf(g_chorusPhase);
            const float delayMs = 20.0f + modulation * 5.0f;
            const size_t delayFrames = static_cast<size_t>(
                std::max(1.0f, delayMs * rate / 1000.0f));
            const size_t size = g_chorusL.size();
            const size_t readIndex = (g_chorusPos + size - std::min(delayFrames, size - 1)) % size;
            const float delayedL = g_chorusL[readIndex];
            const float delayedR = g_chorusR[readIndex];
            g_chorusL[g_chorusPos] = dryL;
            g_chorusR[g_chorusPos] = dryR;
            if (++g_chorusPos >= size) g_chorusPos = 0;
            g_chorusPhase += 6.28318530718f * 0.27f / rate;
            if (g_chorusPhase >= 6.28318530718f) g_chorusPhase -= 6.28318530718f;
            dryL += delayedR * chorusMix * 0.28f;
            dryR += delayedL * chorusMix * 0.28f;
        }
        float wetL = 0.0f;
        float wetR = 0.0f;

        if (reverbSetting > 0) {
            for (int i = 0; i < 4; ++i) {
                const int leftIndex = i * 2;
                const int rightIndex = leftIndex + 1;
                auto& left = reverbBuffers[leftIndex];
                auto& right = reverbBuffers[rightIndex];
                if (!left.empty() && !right.empty()) {
                    const float dl = left[reverbPos[leftIndex]];
                    const float dr = right[reverbPos[rightIndex]];
                    reverbDamp[leftIndex] = dl * 0.72f + reverbDamp[leftIndex] * 0.28f;
                    reverbDamp[rightIndex] = dr * 0.72f + reverbDamp[rightIndex] * 0.28f;
                    left[reverbPos[leftIndex]] = dryL * 0.24f + reverbDamp[leftIndex] * feedback;
                    right[reverbPos[rightIndex]] = dryR * 0.24f + reverbDamp[rightIndex] * feedback;
                    if (++reverbPos[leftIndex] >= left.size()) reverbPos[leftIndex] = 0;
                    if (++reverbPos[rightIndex] >= right.size()) reverbPos[rightIndex] = 0;
                    wetL += dl * 0.25f;
                    wetR += dr * 0.25f;
                }
            }
        }

        float outL = dryL + wetL * reverbMix * 0.85f;
        float outR = dryR + wetR * reverbMix * 0.85f;
        if (delaySetting > 0 && !delayL.empty() && !delayR.empty()) {
            const size_t activeDelayFrames = padBus ? delayL.size() :
                static_cast<size_t>(std::max(1, std::min(
                    g_keyboardDelayFrames.load(std::memory_order_acquire),
                    static_cast<int>(delayL.size()))));
            if (delayPos >= activeDelayFrames) delayPos = 0;
            const float delayedL = delayL[delayPos];
            const float delayedR = delayR[delayPos];
            delayL[delayPos] = outL + delayedR * 0.30f;
            delayR[delayPos] = outR + delayedL * 0.30f;
            if (++delayPos >= activeDelayFrames) delayPos = 0;
            outL += delayedL * delayMix * 0.55f;
            outR += delayedR * delayMix * 0.55f;
        }
        samples[frame * 2] = outL;
        samples[frame * 2 + 1] = outR;
    }
}

static void renderTestTone(float* samples, int32_t frames) {
    if (!samples || frames <= 0) return;
    int remaining = g_testToneFrames.load(std::memory_order_acquire);
    if (remaining <= 0) return;

    const int32_t total = std::max(1, g_testToneTotalFrames.load(std::memory_order_acquire));
    const int32_t count = std::min<int32_t>(frames, remaining);
    const float rate = static_cast<float>(g_rate > 0 ? g_rate : 48000);
    const float phaseStep = 6.28318530718f * 660.0f / rate;
    for (int32_t frame = 0; frame < count; ++frame) {
        const float elapsed = static_cast<float>(total - remaining + frame) / total;
        const float left = static_cast<float>(remaining - frame) / total;
        const float envelope = std::min(1.0f, std::min(elapsed / 0.025f, left / 0.08f));
        const float value = 0.22f * std::max(0.0f, envelope) * sinf(g_testTonePhase);
        samples[frame * 2] += value;
        samples[frame * 2 + 1] += value;
        g_testTonePhase += phaseStep;
        if (g_testTonePhase >= 6.28318530718f) g_testTonePhase -= 6.28318530718f;
    }
    g_testToneFrames.store(std::max(0, remaining - count), std::memory_order_release);
}

static int32_t measurePeakPercent(const float* samples, int32_t frames) {
    if (!samples || frames <= 0) return 0;
    float peak = 0.0f;
    for (int32_t i = 0; i < frames * 2; ++i)
        peak = std::max(peak, std::fabs(samples[i]));
    return static_cast<int32_t>(std::min(100.0f, peak * 100.0f));
}

static int32_t measurePeakPercent(const int16_t* samples, int32_t frames) {
    if (!samples || frames <= 0) return 0;
    int32_t peak = 0;
    for (int32_t i = 0; i < frames * 2; ++i)
        peak = std::max(peak, std::abs(static_cast<int32_t>(samples[i])));
    return static_cast<int32_t>(std::min(100.0, peak * (100.0 / 32767.0)));
}

static void pushScheduledEvent(const Ev& event) {
    if (g_scheduledCount >= QN) {
        g_eventDropped.fetch_add(1, std::memory_order_relaxed);
        return;
    }
    size_t index = g_scheduledCount++;
    g_scheduledHeap[index] = event;
    while (index > 0) {
        const size_t parent = (index - 1) / 2;
        if (g_scheduledHeap[parent].targetFrame <= g_scheduledHeap[index].targetFrame) break;
        std::swap(g_scheduledHeap[parent], g_scheduledHeap[index]);
        index = parent;
    }
}

static Ev popScheduledEvent() {
    const Ev result = g_scheduledHeap[0];
    --g_scheduledCount;
    if (g_scheduledCount > 0) {
        g_scheduledHeap[0] = g_scheduledHeap[g_scheduledCount];
        size_t index = 0;
        for (;;) {
            const size_t left = index * 2 + 1;
            const size_t right = left + 1;
            if (left >= g_scheduledCount) break;
            size_t smallest = left;
            if (right < g_scheduledCount &&
                g_scheduledHeap[right].targetFrame < g_scheduledHeap[left].targetFrame)
                smallest = right;
            if (g_scheduledHeap[index].targetFrame <= g_scheduledHeap[smallest].targetFrame) break;
            std::swap(g_scheduledHeap[index], g_scheduledHeap[smallest]);
            index = smallest;
        }
    }
    return result;
}

static void drainEvents() {
    Ev event{};
    while (popEvent(event)) {
        if (event.targetFrame == 0) apply(event);
        else pushScheduledEvent(event);
    }
}

static void applyDueScheduledEvents(uint64_t frame) {
    while (g_scheduledCount > 0 && g_scheduledHeap[0].targetFrame <= frame) {
        const Ev event = popScheduledEvent();
        if ((event.t == EV_ON || event.t == EV_OFF) &&
            event.noteToken != 0 && event.ch >= 0 && event.ch < 16 &&
            event.a >= 0 && event.a < 128 &&
            g_noteGeneration[event.ch][event.a].load(std::memory_order_acquire) != event.noteToken)
            continue;
        apply(event);
    }
}

static void recordFloatSamples(const float* samples, int32_t frames) {
    if (!samples || frames <= 0 || !g_recActive.load(std::memory_order_acquire)) return;
    const uint64_t count = static_cast<uint64_t>(frames) * 2;
    const uint64_t write = g_recWrite.load(std::memory_order_relaxed);
    const uint64_t read = g_recRead.load(std::memory_order_acquire);
    if (g_recRing.size() != REC_RING_SAMPLES || count > REC_RING_SAMPLES - (write - read)) {
        g_recDropped.fetch_add(count, std::memory_order_relaxed);
        return;
    }
    const uint64_t mask = REC_RING_SAMPLES - 1;
    for (uint64_t i = 0; i < count; ++i) {
        const float sample = std::max(-1.0f, std::min(1.0f, samples[i]));
        g_recRing[static_cast<size_t>((write + i) & mask)] =
            static_cast<int16_t>(lrintf(sample * 32767.0f));
    }
    g_recWrite.store(write + count, std::memory_order_release);
}

static void putLe16(FILE* file, uint16_t value) {
    const uint8_t bytes[2] = {
        static_cast<uint8_t>(value & 0xFF),
        static_cast<uint8_t>((value >> 8) & 0xFF)
    };
    fwrite(bytes, 1, sizeof(bytes), file);
}

static void putLe32(FILE* file, uint32_t value) {
    const uint8_t bytes[4] = {
        static_cast<uint8_t>(value & 0xFF),
        static_cast<uint8_t>((value >> 8) & 0xFF),
        static_cast<uint8_t>((value >> 16) & 0xFF),
        static_cast<uint8_t>((value >> 24) & 0xFF)
    };
    fwrite(bytes, 1, sizeof(bytes), file);
}

static void writeWavHeader(FILE* file, int sampleRate, uint64_t sampleCount) {
    const uint64_t rawBytes = sampleCount * sizeof(int16_t);
    const uint32_t dataBytes = static_cast<uint32_t>(
        std::min<uint64_t>(rawBytes, 0xFFFFFFFFULL - 36ULL)
    );
    fseek(file, 0, SEEK_SET);
    fwrite("RIFF", 1, 4, file);
    putLe32(file, 36 + dataBytes);
    fwrite("WAVE", 1, 4, file);
    fwrite("fmt ", 1, 4, file);
    putLe32(file, 16);
    putLe16(file, 1); // PCM
    putLe16(file, 2); // estéreo
    putLe32(file, static_cast<uint32_t>(sampleRate));
    putLe32(file, static_cast<uint32_t>(sampleRate * 2 * sizeof(int16_t)));
    putLe16(file, 2 * sizeof(int16_t));
    putLe16(file, 16);
    fwrite("data", 1, 4, file);
    putLe32(file, dataBytes);
    fseek(file, 0, SEEK_END);
}

static void recordingWriterLoop(FILE* file, int sampleRate) {
    uint8_t blankHeader[44] = {};
    if (fwrite(blankHeader, 1, sizeof(blankHeader), file) != sizeof(blankHeader)) {
        g_recActive.store(false, std::memory_order_release);
        fclose(file);
        return;
    }

    int16_t chunk[8192];
    uint64_t samplesWritten = 0;
    const uint64_t mask = REC_RING_SAMPLES - 1;
    while (g_recActive.load(std::memory_order_acquire) ||
           g_recRead.load(std::memory_order_relaxed) < g_recWrite.load(std::memory_order_acquire)) {
        const uint64_t read = g_recRead.load(std::memory_order_relaxed);
        const uint64_t write = g_recWrite.load(std::memory_order_acquire);
        const uint64_t available = write - read;
        if (available == 0) {
            std::this_thread::sleep_for(std::chrono::milliseconds(2));
            continue;
        }
        const uint64_t count = std::min<uint64_t>(available, sizeof(chunk) / sizeof(chunk[0]));
        for (uint64_t i = 0; i < count; ++i) {
            chunk[i] = g_recRing[static_cast<size_t>((read + i) & mask)];
        }
        const size_t written = fwrite(chunk, sizeof(int16_t), static_cast<size_t>(count), file);
        samplesWritten += written;
        g_recRead.store(read + count, std::memory_order_release);
        if (written != count) {
            g_recDropped.fetch_add(count - written, std::memory_order_relaxed);
            g_recActive.store(false, std::memory_order_release);
            break;
        }
    }

    writeWavHeader(file, sampleRate, samplesWritten);
    fflush(file);
    fclose(file);
}

static uint64_t stopRecordingInternal() {
    std::thread writer;
    {
        std::lock_guard<std::mutex> lock(g_recControlMutex);
        g_recActive.store(false, std::memory_order_release);
        if (g_recWriter.joinable()) writer = std::move(g_recWriter);
    }
    if (writer.joinable()) writer.join();
    return g_recDropped.load(std::memory_order_acquire);
}

static void renderPadBusInto(float* destination, int32_t frames, int32_t destinationOffsetFrames) {
    if (!destination || frames <= 0 || !g_padSyn) return;
    const int capacity = static_cast<int>(g_padRenderBuffer.size() / 2);
    if (capacity <= 0) return;

    int offset = 0;
    while (offset < frames) {
        const int count = std::min(capacity, frames - offset);
        const size_t sampleCount = static_cast<size_t>(count) * 2;
        std::fill(g_padRenderBuffer.begin(), g_padRenderBuffer.begin() + sampleCount, 0.0f);

        const int rc = fluid_synth_write_float(
            g_padSyn, count,
            g_padRenderBuffer.data(), 0, 2,
            g_padRenderBuffer.data(), 1, 2
        );
        if (rc != 0) {
            std::fill(g_padRenderBuffer.begin(), g_padRenderBuffer.begin() + sampleCount, 0.0f);
        } else {
            processCustomPads(g_padRenderBuffer.data(), count);
            processEffects(g_padRenderBuffer.data(), count, true);
        }

        const int targetOffset = (destinationOffsetFrames + offset) * 2;
        for (size_t i = 0; i < sampleCount; ++i) {
            destination[targetOffset + static_cast<int>(i)] += g_padRenderBuffer[i];
        }
        offset += count;
    }
}

// Limitador suave no master: mantém o nível normal intacto e arredonda picos
// para evitar clipping duro quando timbre, pads e efeitos são somados.
static inline float masterSoftLimit(float sample) {
    const float magnitude = std::fabs(sample);
    if (magnitude <= 0.90f) return sample;
    const float compressed = 0.90f + 0.10f *
        ((magnitude - 0.90f) / (magnitude - 0.80f));
    return sample < 0.0f ? -compressed : compressed;
}

static void processMasterCompressor(float* samples, int32_t frames) {
    if (!samples || frames <= 0) return;
    const float amount = g_masterCompressor.load(std::memory_order_acquire);
    if (amount <= 0.001f) {
        g_compressorEnvelope = 0.0f;
        return;
    }
    const float rate = static_cast<float>(std::max(8000, g_rate));
    const float attack = expf(-1.0f / (0.005f * rate));
    const float release = expf(-1.0f / (0.120f * rate));
    const float threshold = 0.90f - 0.35f * amount;
    const float ratio = 1.0f + 3.5f * amount;
    for (int frame = 0; frame < frames; ++frame) {
        const float left = samples[frame * 2];
        const float right = samples[frame * 2 + 1];
        const float peak = std::max(std::fabs(left), std::fabs(right));
        const float coefficient = peak > g_compressorEnvelope ? attack : release;
        g_compressorEnvelope = coefficient * g_compressorEnvelope + (1.0f - coefficient) * peak;
        float gain = 1.0f;
        if (g_compressorEnvelope > threshold && g_compressorEnvelope > 0.00001f) {
            const float compressed = threshold +
                (g_compressorEnvelope - threshold) / ratio;
            gain = compressed / g_compressorEnvelope;
        }
        samples[frame * 2] *= gain;
        samples[frame * 2 + 1] *= gain;
    }
}

static void renderFloatSegment(float* mixed, int32_t frames) {
    if (!mixed || frames <= 0 || !g_syn || !g_padSyn) return;
    const int keyRc = fluid_synth_write_float(g_syn, frames, mixed, 0, 2, mixed, 1, 2);
    if (keyRc != 0) {
        memset(mixed, 0, static_cast<size_t>(frames) * 2 * sizeof(float));
    } else {
        processEffects(mixed, frames, false);
    }
    renderPadBusInto(mixed, frames, 0);
    renderTestTone(mixed, frames);
    const float masterGain = g_masterGain.load(std::memory_order_acquire);
    for (int i = 0; i < frames * 2; ++i) mixed[i] *= masterGain;
    processMasterCompressor(mixed, frames);
    for (int i = 0; i < frames * 2; ++i) mixed[i] = masterSoftLimit(mixed[i]);
    recordFloatSamples(mixed, frames);
}

static aaudio_data_callback_result_t onAudio(AAudioStream*, void*, void* audio, int32_t frames) {
    if (!g_syn || !g_padSyn || !audio || frames <= 0) return AAUDIO_CALLBACK_RESULT_CONTINUE;
    drainEvents();

    const uint64_t blockStart = g_audioFramePosition.load(std::memory_order_relaxed);
    int32_t offset = 0;
    if (g_format == AAUDIO_FORMAT_PCM_FLOAT) {
        auto* output = static_cast<float*>(audio);
        while (offset < frames) {
            drainEvents();
            const uint64_t currentFrame = blockStart + static_cast<uint64_t>(offset);
            applyDueScheduledEvents(currentFrame);
            int32_t count = frames - offset;
            if (g_scheduledCount > 0 && g_scheduledHeap[0].targetFrame > currentFrame) {
                const uint64_t untilEvent = g_scheduledHeap[0].targetFrame - currentFrame;
                if (untilEvent < static_cast<uint64_t>(count))
                    count = static_cast<int32_t>(untilEvent);
            }
            if (count <= 0) continue;
            renderFloatSegment(output + static_cast<size_t>(offset) * 2, count);
            offset += count;
        }
        if (g_outputMuted.load(std::memory_order_acquire))
            memset(audio, 0, static_cast<size_t>(frames) * 2 * sizeof(float));
        g_audioPeakPercent.store(measurePeakPercent(static_cast<const float*>(audio), frames),
                                 std::memory_order_release);
    } else if (g_format == AAUDIO_FORMAT_PCM_I16) {
        auto* output = static_cast<int16_t*>(audio);
        const size_t required = static_cast<size_t>(frames) * 2;
        if (g_floatBuffer.size() < required) {
            memset(audio, 0, required * sizeof(int16_t));
            return AAUDIO_CALLBACK_RESULT_CONTINUE;
        }
        while (offset < frames) {
            drainEvents();
            const uint64_t currentFrame = blockStart + static_cast<uint64_t>(offset);
            applyDueScheduledEvents(currentFrame);
            int32_t count = frames - offset;
            if (g_scheduledCount > 0 && g_scheduledHeap[0].targetFrame > currentFrame) {
                const uint64_t untilEvent = g_scheduledHeap[0].targetFrame - currentFrame;
                if (untilEvent < static_cast<uint64_t>(count))
                    count = static_cast<int32_t>(untilEvent);
            }
            if (count <= 0) continue;
            renderFloatSegment(g_floatBuffer.data(), count);
            const size_t samples = static_cast<size_t>(count) * 2;
            const size_t outputOffset = static_cast<size_t>(offset) * 2;
            for (size_t i = 0; i < samples; ++i) {
                const float sample = std::max(-1.0f, std::min(1.0f, g_floatBuffer[i]));
                output[outputOffset + i] = static_cast<int16_t>(lrintf(sample * 32767.0f));
            }
            offset += count;
        }
        if (g_outputMuted.load(std::memory_order_acquire))
            memset(audio, 0, required * sizeof(int16_t));
        g_audioPeakPercent.store(measurePeakPercent(static_cast<const int16_t*>(audio), frames),
                                 std::memory_order_release);
    } else {
        memset(audio, 0, static_cast<size_t>(frames) * 2 * sizeof(float));
    }

    g_audioFramePosition.store(blockStart + static_cast<uint64_t>(frames), std::memory_order_release);
    g_audioCallbackCount.fetch_add(1, std::memory_order_relaxed);
    return AAUDIO_CALLBACK_RESULT_CONTINUE;
}
static int32_t setBufferBursts(int bursts) {
    if (!g_stream || g_burst <= 0) return 0;
    const int minimumBursts = g_safeRoutingMode.load(std::memory_order_acquire) ? 3 : 1;
    const int requested = std::max(minimumBursts, std::min(4, bursts));
    return AAudioStream_setBufferSizeInFrames(g_stream, g_burst * requested);
}

static void resetAdaptiveBufferState() {
    g_autoBufferBursts.store(g_safeRoutingMode.load(std::memory_order_acquire) ? 3 : 1, std::memory_order_release);
    g_stableXRunPolls.store(0, std::memory_order_release);
    g_lastXRunCount.store(g_stream ? AAudioStream_getXRunCount(g_stream) : -1,
                          std::memory_order_release);
}

static void adaptBufferFromXruns(int xruns) {
    if (!g_stream || g_bursts.load(std::memory_order_acquire) != 0 || xruns < 0)
        return;

    const int previous = g_lastXRunCount.exchange(xruns, std::memory_order_acq_rel);
    if (previous < 0) return;

    int desired = g_autoBufferBursts.load(std::memory_order_acquire);
    if (xruns > previous) {
        const int next = std::min(4, desired + 1);
        if (next != desired) {
            const int32_t actual = setBufferBursts(next);
            if (actual >= 0) {
                g_autoBufferBursts.store(next, std::memory_order_release);
                LOG("AUTO buffer: XRuns %d -> %d; burst=%d; buffer pedido=%d; aceito=%d",
                    previous, xruns, g_burst, next, actual);
            }
        }
        g_stableXRunPolls.store(0, std::memory_order_release);
        return;
    }

    // Após 12 segundos sem novos XRuns, tenta reduzir um nível para recuperar latência.
    const int stable = g_stableXRunPolls.fetch_add(1, std::memory_order_acq_rel) + 1;
    const int minimumBursts = g_safeRoutingMode.load(std::memory_order_acquire) ? 3 : 1;
    if (stable >= 12 && desired > minimumBursts) {
        const int next = desired - 1;
        const int32_t actual = setBufferBursts(next);
        if (actual >= 0) {
            g_autoBufferBursts.store(next, std::memory_order_release);
            LOG("AUTO buffer: período estável; reduzindo para %dx burst (aceito=%d)", next, actual);
        }
        g_stableXRunPolls.store(0, std::memory_order_release);
    }
}

static void closeStream() {
    // Invalida primeiro qualquer callback de erro pendente. Uma desconexão antiga
    // nunca poderá fechar o stream novo aberto por uma troca manual de saída.
    g_routeGeneration.fetch_add(1, std::memory_order_acq_rel);
    g_stalledCallbackPolls.store(0, std::memory_order_release);
    g_lastMonitoredCallbackCount.store(g_audioCallbackCount.load(std::memory_order_acquire),
                                       std::memory_order_release);
    AAudioStream* closingStream = g_stream;
    g_stream = nullptr;
    if (closingStream) {
        AAudioStream_requestStop(closingStream);
        AAudioStream_close(closingStream);
    }
    delete g_streamErrorContext;
    g_streamErrorContext = nullptr;
}

static void onError(AAudioStream*, void*, aaudio_result_t err);
static int32_t setBufferBursts(int bursts);
static void resetAdaptiveBufferState();

static bool openStreamForDevice(int32_t deviceId) {
    AAudioStreamBuilder* builder = nullptr;
    auto* errorContext = new (std::nothrow) StreamErrorContext{
        g_routeGeneration.load(std::memory_order_acquire)
    };
    if (!errorContext) return false;

    // A mesma política de áudio é usada em celulares e tablets.
    const aaudio_format_t formats[] = { AAUDIO_FORMAT_PCM_FLOAT, AAUDIO_FORMAT_PCM_I16 };
    const bool safeRouting = g_safeRoutingMode.load(std::memory_order_acquire);
    const aaudio_performance_mode_t performanceModes[] = {
        safeRouting ? AAUDIO_PERFORMANCE_MODE_NONE : AAUDIO_PERFORMANCE_MODE_LOW_LATENCY,
        safeRouting ? AAUDIO_PERFORMANCE_MODE_LOW_LATENCY : AAUDIO_PERFORMANCE_MODE_NONE
    };
    aaudio_result_t result = AAUDIO_ERROR_UNAVAILABLE;

    // Alguns drivers aceitam somente um modo de desempenho. Cada tentativa usa
    // um builder limpo para não herdar parâmetros recusados pelo driver anterior.
    for (int perfIndex = 0; perfIndex < 2 && !g_stream; ++perfIndex) {
        builder = nullptr;
        if (AAudio_createStreamBuilder(&builder) != AAUDIO_OK || !builder) continue;

        AAudioStreamBuilder_setDirection(builder, AAUDIO_DIRECTION_OUTPUT);
        AAudioStreamBuilder_setPerformanceMode(builder, performanceModes[perfIndex]);
#if __ANDROID_API__ >= 28
        AAudioStreamBuilder_setUsage(builder, AAUDIO_USAGE_MEDIA);
        AAudioStreamBuilder_setContentType(builder, AAUDIO_CONTENT_TYPE_MUSIC);
#endif
        if (deviceId > 0) AAudioStreamBuilder_setDeviceId(builder, deviceId);
        AAudioStreamBuilder_setChannelCount(builder, 2);
        AAudioStreamBuilder_setDataCallback(builder, onAudio, nullptr);
        AAudioStreamBuilder_setErrorCallback(builder, onError, errorContext);
        if (g_rate > 0) AAudioStreamBuilder_setSampleRate(builder, g_rate);

        for (aaudio_format_t format : formats) {
            AAudioStreamBuilder_setFormat(builder, format);
            // Use the Android shared mixer so other media apps can play normally.
            AAudioStreamBuilder_setSharingMode(builder, AAUDIO_SHARING_MODE_SHARED);
            result = AAudioStreamBuilder_openStream(builder, &g_stream);
            if (result == AAUDIO_OK && g_stream) break;
            g_stream = nullptr;
        }
        AAudioStreamBuilder_delete(builder);
        builder = nullptr;
    }

    if (builder) AAudioStreamBuilder_delete(builder);
    if (!g_stream) {
        delete errorContext;
        LOGE("Não foi possível abrir AAudio para dispositivo %d: %d", deviceId, result);
        return false;
    }
    g_streamErrorContext = errorContext;

    // O callback precisa interpretar o buffer no mesmo formato que o driver aceitou.
    // Alguns tablets recusam PCM_FLOAT e abrem somente PCM_I16; sem esta leitura,
    // o callback trataria áudio 16-bit como float e a saída poderia ficar muda.
    g_format = AAudioStream_getFormat(g_stream);

    g_rate = AAudioStream_getSampleRate(g_stream);
    g_burst = AAudioStream_getFramesPerBurst(g_stream);
    g_activeDeviceId = AAudioStream_getDeviceId(g_stream);
    g_activePerformanceMode.store(AAudioStream_getPerformanceMode(g_stream), std::memory_order_release);
    g_activeSharedOutput.store(
        AAudioStream_getSharingMode(g_stream) == AAUDIO_SHARING_MODE_SHARED,
        std::memory_order_release);
    const int32_t capacity = AAudioStream_getBufferCapacityInFrames(g_stream);
    const int32_t safeFrames = std::max<int32_t>(2048, capacity > 0 ? capacity : g_burst * 8);
    g_floatBuffer.resize(static_cast<size_t>(safeFrames) * 2);
    if (g_bursts.load(std::memory_order_acquire) == 0) resetAdaptiveBufferState();
    const int requestedBursts = g_bursts.load(std::memory_order_acquire) == 0
        ? g_autoBufferBursts.load(std::memory_order_acquire)
        : g_bursts.load(std::memory_order_acquire);
    const int32_t acceptedFrames = setBufferBursts(requestedBursts);
    g_lastXRunCount.store(AAudioStream_getXRunCount(g_stream), std::memory_order_release);
    LOG("AAudio pronto: %d Hz, formato=%d, perf=%s, safe=%d, burst=%d, capacity=%d, buffer pedido=%dx aceito=%d, destino pedido=%d ativo=%d shared=%d",
        g_rate, static_cast<int>(g_format),
        g_activePerformanceMode.load() == AAUDIO_PERFORMANCE_MODE_LOW_LATENCY ? "LOW_LATENCY" : "NONE",
        safeRouting ? 1 : 0, g_burst, capacity, requestedBursts,
        acceptedFrames, deviceId, g_activeDeviceId.load(),
        g_activeSharedOutput.load() ? 1 : 0);
    return true;
}

static bool openStream() {
    const int32_t preferredDevice = g_outputDeviceId.load(std::memory_order_acquire);
    g_outputMuted.store(true, std::memory_order_release);
    g_routeFailed.store(false, std::memory_order_release);

    if (preferredDevice > 0) {
        // Primeiro tenta a saída escolhida. Se o aparelho/firmware não aceitar
        // o ID explícito, volta para a política de mídia do Android (rota automática).
        if (!openStreamForDevice(preferredDevice)) {
            LOGE("Saída solicitada indisponível (%d); tentando rota automática do Android", preferredDevice);
            if (!openStreamForDevice(AAUDIO_UNSPECIFIED)) {
                g_activeDeviceId.store(0, std::memory_order_release);
                g_routeFailed.store(true, std::memory_order_release);
                return false;
            }
            g_outputDeviceId.store(AAUDIO_UNSPECIFIED, std::memory_order_release);
            g_outputMuted.store(false, std::memory_order_release);
            return true;
        }

        const int32_t activeDevice = g_activeDeviceId.load(std::memory_order_acquire);
        // Alguns aparelhos abrem a rota de mídia do sistema mesmo após receber
        // um ID explícito diferente. Mantém o stream audível e registra os dois IDs,
        // em vez de encerrar todo o áudio por uma diferença de identificação.
        if (activeDevice != preferredDevice) {
            LOGE("Android abriu rota diferente da solicitada. Pedido=%d ativo=%d; mantendo stream.",
                 preferredDevice, activeDevice);
        }
        g_outputMuted.store(false, std::memory_order_release);
        return true;
    }

    // Rota automática: o Android escolhe USB/SMK, fone ou alto-falante
    // conforme a política de saída de mídia do aparelho.
    if (!openStreamForDevice(AAUDIO_UNSPECIFIED)) {
        g_activeDeviceId.store(0, std::memory_order_release);
        return false;
    }
    g_outputMuted.store(false, std::memory_order_release);
    return true;
}

static const char* audioStateName(aaudio_stream_state_t state) {
    switch (state) {
        case AAUDIO_STREAM_STATE_UNINITIALIZED: return "UNINIT";
        case AAUDIO_STREAM_STATE_UNKNOWN: return "UNKNOWN";
        case AAUDIO_STREAM_STATE_OPEN: return "OPEN";
        case AAUDIO_STREAM_STATE_STARTING: return "STARTING";
        case AAUDIO_STREAM_STATE_STARTED: return "STARTED";
        case AAUDIO_STREAM_STATE_PAUSING: return "PAUSING";
        case AAUDIO_STREAM_STATE_PAUSED: return "PAUSED";
        case AAUDIO_STREAM_STATE_FLUSHING: return "FLUSHING";
        case AAUDIO_STREAM_STATE_FLUSHED: return "FLUSHED";
        case AAUDIO_STREAM_STATE_STOPPING: return "STOPPING";
        case AAUDIO_STREAM_STATE_STOPPED: return "STOPPED";
        case AAUDIO_STREAM_STATE_CLOSING: return "CLOSING";
        case AAUDIO_STREAM_STATE_CLOSED: return "CLOSED";
        case AAUDIO_STREAM_STATE_DISCONNECTED: return "DISCONNECTED";
        default: return "STATE?";
    }
}

static void scheduleAudioRecovery(uint64_t expectedGeneration, const char* reason) {
    bool expected = false;
    if (!g_recoveryPending.compare_exchange_strong(
            expected, true, std::memory_order_acq_rel, std::memory_order_relaxed)) {
        return;
    }

    try {
        std::thread([expectedGeneration, reasonText = std::string(reason ? reason : "monitor")] {
            struct RecoveryPendingReset {
                ~RecoveryPendingReset() {
                    g_recoveryPending.store(false, std::memory_order_release);
                }
            } resetPending;

            std::lock_guard<std::mutex> lock(g_mx);
            if (expectedGeneration != g_routeGeneration.load(std::memory_order_acquire) ||
                !g_syn || !g_padSyn) {
                LOG("Ignorando recuperação antiga (%s)", reasonText.c_str());
                return;
            }

            LOG("Recuperando motor de áudio: %s (geração=%llu)", reasonText.c_str(),
                static_cast<unsigned long long>(expectedGeneration));
            if (reasonText.find("DISCONNECTED") != std::string::npos) {
                g_outputDeviceId.store(AAUDIO_UNSPECIFIED, std::memory_order_release);
            }
            g_outputMuted.store(true, std::memory_order_release);
            closeStream();
            if (!openStream()) {
                g_activeDeviceId.store(0, std::memory_order_release);
                g_outputMuted.store(true, std::memory_order_release);
                g_routeFailed.store(true, std::memory_order_release);
                LOGE("Não foi possível reabrir nenhuma saída de áudio");
                return;
            }

            aaudio_result_t rc = AAudioStream_requestStart(g_stream);
            if (rc != AAUDIO_OK) {
                LOGE("Falha ao reiniciar saída atual (%d); tentando rota automática", rc);
                closeStream();
                g_outputDeviceId.store(AAUDIO_UNSPECIFIED, std::memory_order_release);
                if (openStream()) rc = AAudioStream_requestStart(g_stream);
            }
            if (rc != AAUDIO_OK) {
                closeStream();
                g_activeDeviceId.store(0, std::memory_order_release);
                g_outputMuted.store(true, std::memory_order_release);
                g_routeFailed.store(true, std::memory_order_release);
                LOGE("Falha também na saída automática: %d", rc);
                return;
            }

            g_routeFailed.store(false, std::memory_order_release);
            g_outputMuted.store(false, std::memory_order_release);
            g_stalledCallbackPolls.store(0, std::memory_order_release);
            g_lastMonitoredCallbackCount.store(
                g_audioCallbackCount.load(std::memory_order_acquire),
                std::memory_order_release);
            LOG("Saída de áudio recuperada sem reiniciar os SoundFonts");
        }).detach();
    } catch (...) {
        g_recoveryPending.store(false, std::memory_order_release);
        LOGE("Não foi possível iniciar a thread de recuperação de áudio");
    }
}

static void onError(AAudioStream*, void* userData, aaudio_result_t err) {
    LOGE("AAudio callback error: %d", err);
    if (err != AAUDIO_ERROR_DISCONNECTED || !userData) return;

    // Um ID USB deixa de ser válido quando o SMK é removido. Não tente reabrir
    // a rota antiga: a nova sessão deve usar a política padrão do Android
    // (alto-falante interno/fone disponível), preservando o motor e os SoundFonts.
    // O callback não altera o ID solicitado: pode ser um callback atrasado de
    // um stream antigo. A rota só será limpa depois da validação da geração sob g_mx.
    g_safeRoutingMode.store(true, std::memory_order_release);

    // O callback só agenda a recuperação; fechar/reabrir acontece fora da thread de áudio.
    const uint64_t failedGeneration =
        static_cast<StreamErrorContext*>(userData)->generation;
    scheduleAudioRecovery(failedGeneration, "AAudio DISCONNECTED · rota automática");
}

extern "C" {

JNIEXPORT jboolean JNICALL Java_com_keysworship_NativeSynth_nativeInit(
        JNIEnv* env, jobject, jstring gm, jstring kawai, jint outputDeviceId) {
    std::lock_guard<std::mutex> lock(g_mx);
    const bool trackBackend = outputDeviceId == -2; // sentinel: Android AudioTrack output.
    g_outputDeviceId.store(trackBackend ? AAUDIO_UNSPECIFIED :
        (outputDeviceId > 0 ? outputDeviceId : AAUDIO_UNSPECIFIED),
        std::memory_order_release);
    if (g_syn && g_padSyn && (g_stream || g_trackFallbackActive.load(std::memory_order_acquire)))
        return JNI_TRUE;

    resetEventQueue();
    g_audioFramePosition.store(0, std::memory_order_release);
    g_trackBackendRequested.store(trackBackend, std::memory_order_release);
    g_trackFallbackActive.store(false, std::memory_order_release);
    if (trackBackend) {
        // 48 kHz PCM16 through Android's media mixer; it handles physical speaker/headset/USB routing.
        g_rate = 48000;
        g_burst = 256;
        g_format = AAUDIO_FORMAT_PCM_FLOAT;
        g_activeDeviceId.store(0, std::memory_order_release);
        g_activeSharedOutput.store(true, std::memory_order_release);
        g_outputMuted.store(true, std::memory_order_release);
        try {
            g_floatBuffer.resize(4096); // 2048 stereo frames, enough for the 256-frame AudioTrack blocks.
        } catch (...) {
            g_trackBackendRequested.store(false, std::memory_order_release);
            return JNI_FALSE;
        }
    } else if (!openStream()) {
        g_trackBackendRequested.store(false, std::memory_order_release);
        return JNI_FALSE;
    }

    g_set = new_fluid_settings();
    if (!g_set) {
        closeStream();
        g_trackBackendRequested.store(false, std::memory_order_release);
        return JNI_FALSE;
    }
    fluid_settings_setnum(g_set, "synth.sample-rate", g_rate);
    fluid_settings_setint(g_set, "synth.threadsafe-api", 0);
    fluid_settings_setint(g_set, "synth.polyphony", 96); // Equilíbrio entre sustain e carga de CPU móvel.
    fluid_settings_setint(g_set, "synth.cpu-cores", 1);
    fluid_settings_setint(g_set, "synth.chorus.active", 0);
    fluid_settings_setint(g_set, "synth.reverb.active", 0);
    g_syn = new_fluid_synth(g_set);
    if (!g_syn) {
        delete_fluid_settings(g_set); g_set = nullptr; closeStream();
        g_trackBackendRequested.store(false, std::memory_order_release);
        return JNI_FALSE;
    }
    g_padSyn = new_fluid_synth(g_set);
    if (!g_padSyn) {
        delete_fluid_synth(g_syn); g_syn = nullptr;
        delete_fluid_settings(g_set); g_set = nullptr; closeStream();
        g_trackBackendRequested.store(false, std::memory_order_release);
        return JNI_FALSE;
    }

    const char* gmPath = env->GetStringUTFChars(gm, nullptr);
    const char* kawaiPath = env->GetStringUTFChars(kawai, nullptr);
    for (int i = 0; i < MAX_SOUND_FONTS; ++i) {
        g_sf[i] = -1;
        g_padSf[i] = -1;
    }
    // O barramento principal recebe GM + piano Kawai; o barramento de pads
    // carrega somente GM inicialmente, reduzindo memória duplicada.
    g_sf[0] = fluid_synth_sfload(g_syn, gmPath, 1);
    g_sf[1] = fluid_synth_sfload(g_syn, kawaiPath, 1);
    g_padSf[0] = fluid_synth_sfload(g_padSyn, gmPath, 1);
    env->ReleaseStringUTFChars(gm, gmPath);
    env->ReleaseStringUTFChars(kawai, kawaiPath);

    g_masterGain.store(0.55f, std::memory_order_release);
    fluid_synth_set_gain(g_syn, 1.0f);
    fluid_synth_set_gain(g_padSyn, 1.0f);
    LOG("SoundFonts separados: teclado GM=%d Kawai=%d; pads GM=%d; rate=%d backend=%s",
        g_sf[0], g_sf[1], g_padSf[0], g_rate, trackBackend ? "AudioTrack" : "AAudio");
    if ((g_sf[0] < 0 && g_sf[1] < 0) || g_padSf[0] < 0) {
        delete_fluid_synth(g_padSyn); g_padSyn = nullptr;
        delete_fluid_synth(g_syn); g_syn = nullptr;
        delete_fluid_settings(g_set); g_set = nullptr;
        closeStream();
        g_trackBackendRequested.store(false, std::memory_order_release);
        return JNI_FALSE;
    }
    for (int ch = 0; ch < 16; ++ch) {
        if (ch != 9) {
        }
    }

    if (!prepareEffects()) {
        delete_fluid_synth(g_padSyn); g_padSyn = nullptr;
        delete_fluid_synth(g_syn); g_syn = nullptr;
        delete_fluid_settings(g_set); g_set = nullptr;
        closeStream();
        g_trackBackendRequested.store(false, std::memory_order_release);
        return JNI_FALSE;
    }

    if (!trackBackend) {
        const aaudio_result_t rc = AAudioStream_requestStart(g_stream);
        if (rc != AAUDIO_OK) {
            LOGE("AAudioStream_requestStart falhou: %d", rc);
            closeStream();
            delete_fluid_synth(g_padSyn); g_padSyn = nullptr;
            delete_fluid_synth(g_syn); g_syn = nullptr;
            delete_fluid_settings(g_set); g_set = nullptr;
            return JNI_FALSE;
        }
    } else {
        LOG("FluidSynth pronto para saída AudioTrack; aguardando mixer Android");
    }
    return JNI_TRUE;
}

JNIEXPORT jboolean JNICALL Java_com_keysworship_NativeSynth_nativeActivateAudioTrackOutput(
        JNIEnv*, jobject) {
    std::lock_guard<std::mutex> lock(g_mx);
    if (!g_syn || !g_padSyn || !g_trackBackendRequested.load(std::memory_order_acquire))
        return JNI_FALSE;
    closeStream();
    g_format = AAUDIO_FORMAT_PCM_FLOAT;
    g_outputMuted.store(false, std::memory_order_release);
    g_routeFailed.store(false, std::memory_order_release);
    g_trackFallbackActive.store(true, std::memory_order_release);
    LOG("Saída AudioTrack ativada pelo mixer Android");
    return JNI_TRUE;
}

JNIEXPORT void JNICALL Java_com_keysworship_NativeSynth_nativeRenderPcm(
        JNIEnv* env, jobject, jshortArray output) {
    if (!output) return;
    const jsize length = env->GetArrayLength(output);
    if (length < 2) return;
    jshort* destination = env->GetShortArrayElements(output, nullptr);
    if (!destination) return;

    {
        std::lock_guard<std::mutex> lock(g_mx);
        if (!g_syn || !g_padSyn || !g_trackFallbackActive.load(std::memory_order_acquire)) {
            memset(destination, 0, static_cast<size_t>(length) * sizeof(jshort));
        } else {
            const int32_t frames = static_cast<int32_t>(length / 2);
            const size_t required = static_cast<size_t>(frames) * 2;
            if (g_floatBuffer.size() < required) g_floatBuffer.resize(required);
            g_format = AAUDIO_FORMAT_PCM_FLOAT;
            onAudio(nullptr, nullptr, g_floatBuffer.data(), frames);
            for (jsize i = 0; i < length; ++i) {
                const float sample = std::max(-1.0f, std::min(1.0f,
                    g_floatBuffer[static_cast<size_t>(i)]));
                destination[i] = static_cast<jshort>(lrintf(sample * 32767.0f));
            }
        }
    }
    env->ReleaseShortArrayElements(output, destination, 0);
}

JNIEXPORT jlong JNICALL Java_com_keysworship_NativeSynth_nativeAudioFramePosition(
        JNIEnv*, jobject) {
    return static_cast<jlong>(g_audioFramePosition.load(std::memory_order_acquire));
}

JNIEXPORT jint JNICALL Java_com_keysworship_NativeSynth_nativeSampleRate(
        JNIEnv*, jobject) {
    return g_rate > 0 ? g_rate : 48000;
}

JNIEXPORT void JNICALL Java_com_keysworship_NativeSynth_nativeTestTone(
        JNIEnv*, jobject) {
    if (!g_syn || !g_padSyn || (!g_stream && !g_trackFallbackActive.load(std::memory_order_acquire))) {
        LOGE("Teste de áudio solicitado sem sintetizador/saída ativa");
        return;
    }
    if (g_outputMuted.load(std::memory_order_acquire)) {
        LOGE("Teste de áudio solicitado, mas a rota está marcada como MUDO");
        return;
    }
    const int32_t duration = std::max<int32_t>(1, (g_rate > 0 ? g_rate : 48000) * 3 / 4);
    g_testToneTotalFrames.store(duration, std::memory_order_release);
    g_testToneFrames.store(duration, std::memory_order_release);
    LOG("Tom de teste independente disparado: 660 Hz por 750 ms");
}

static std::string jsonEscapeSoundFontName(const char* value) {
    std::string escaped;
    if (!value) return escaped;
    for (const unsigned char c : std::string(value)) {
        switch (c) {
            case '"': escaped += "\\\""; break;
            case '\\': escaped += "\\\\"; break;
            case '\b': escaped += "\\b"; break;
            case '\f': escaped += "\\f"; break;
            case '\n': escaped += "\\n"; break;
            case '\r': escaped += "\\r"; break;
            case '\t': escaped += "\\t"; break;
            default:
                if (c < 0x20) {
                    char code[7];
                    snprintf(code, sizeof(code), "\\u%04x", static_cast<unsigned int>(c));
                    escaped += code;
                } else {
                    escaped += static_cast<char>(c);
                }
        }
    }
    return escaped;
}

JNIEXPORT jstring JNICALL Java_com_keysworship_NativeSynth_nativeListSoundFontPresets(
        JNIEnv* env, jobject, jint slot) {
    std::string json = "[";
    {
        std::lock_guard<std::mutex> lock(g_mx);
        if (g_syn && slot >= 0 && slot < MAX_SOUND_FONTS && g_sf[slot] >= 0) {
            fluid_sfont_t* soundFont = fluid_synth_get_sfont_by_id(g_syn, g_sf[slot]);
            if (soundFont) {
                bool first = true;
                fluid_sfont_iteration_start(soundFont);
                fluid_preset_t* preset = nullptr;
                while ((preset = fluid_sfont_iteration_next(soundFont)) != nullptr) {
                    const char* name = fluid_preset_get_name(preset);
                    const int bank = fluid_preset_get_banknum(preset);
                    const int program = fluid_preset_get_num(preset);
                    if (!name || bank < 0 || bank > 16383 || program < 0 || program > 127) continue;
                    if (!first) json += ",";
                    first = false;
                    json += "{\"bank\":" + std::to_string(bank) +
                            ",\"program\":" + std::to_string(program) +
                            ",\"name\":\"" + jsonEscapeSoundFontName(name) + "\"}";
                }
            }
        }
    }
    json += "]";
    return env->NewStringUTF(json.c_str());
}

JNIEXPORT void JNICALL Java_com_keysworship_NativeSynth_nativeEvent(
        JNIEnv*, jobject, jint type, jint channel, jint a, jint b) {
    if (!g_syn || !g_padSyn) return;
    uint32_t token = 0;
    if ((type == EV_ON || type == EV_OFF) && channel >= 0 && channel < 16 && a >= 0 && a < 128) {
        token = g_noteGeneration[channel][a].fetch_add(1, std::memory_order_acq_rel) + 1;
    }
    push(Ev{type, channel, a, b, 0, token});
}

JNIEXPORT void JNICALL Java_com_keysworship_NativeSynth_nativeScheduleNotePair(
        JNIEnv*, jobject, jint channel, jint note, jint velocity,
        jint startDelayFrames, jint releaseFrames) {
    if (!g_syn || !g_padSyn || channel < 0 || channel > 15 ||
        note < 0 || note > 127 || velocity < 1 || velocity > 127) return;
    const uint32_t token = g_noteGeneration[channel][note].fetch_add(1, std::memory_order_acq_rel) + 1;
    const uint64_t now = g_audioFramePosition.load(std::memory_order_acquire);
    const uint64_t startDelay = static_cast<uint64_t>(std::max(0, startDelayFrames));
    const uint64_t noteOnFrame = now + startDelay;
    const uint64_t noteOffFrame = noteOnFrame +
        static_cast<uint64_t>(std::max(1, releaseFrames));
    // Os dois eventos compartilham o mesmo token e a mesma referência de relógio.
    push(Ev{EV_ON, channel, note, velocity, noteOnFrame, token});
    push(Ev{EV_OFF, channel, note, 0, noteOffFrame, token});
}

JNIEXPORT void JNICALL Java_com_keysworship_NativeSynth_nativeScheduleNoteOn(
        JNIEnv*, jobject, jint channel, jint note, jint velocity, jint delayFrames) {
    if (!g_syn || !g_padSyn || channel < 0 || channel > 15 ||
        note < 0 || note > 127 || velocity < 1 || velocity > 127) return;
    const uint32_t token = g_noteGeneration[channel][note].fetch_add(1, std::memory_order_acq_rel) + 1;
    const uint64_t now = g_audioFramePosition.load(std::memory_order_acquire);
    const uint64_t delay = static_cast<uint64_t>(std::max(0, delayFrames));
    push(Ev{EV_ON, channel, note, velocity, now + delay, token});
}

JNIEXPORT void JNICALL Java_com_keysworship_NativeSynth_nativeScheduleNoteOff(
        JNIEnv*, jobject, jint channel, jint note, jint delayFrames) {
    if (!g_syn || !g_padSyn || channel < 0 || channel > 15 || note < 0 || note > 127) return;
    const uint32_t token = g_noteGeneration[channel][note].load(std::memory_order_acquire);
    const uint64_t now = g_audioFramePosition.load(std::memory_order_acquire);
    const uint64_t delay = static_cast<uint64_t>(std::max(1, delayFrames));
    push(Ev{EV_OFF, channel, note, 0, now + delay, token});
}

JNIEXPORT jint JNICALL Java_com_keysworship_NativeSynth_nativeLoadExtraSoundFont(
        JNIEnv* env, jobject, jstring path) {
    if (!path) return -1;
    const char* rawPath = env->GetStringUTFChars(path, nullptr);
    if (!rawPath) return -1;
    const std::string filePath(rawPath);
    env->ReleaseStringUTFChars(path, rawPath);

    // AudioTrack compartilha este mutex; para AAudio, o stream é pausado
    // durante o carregamento para não concorrer com o callback em tempo real.
    std::lock_guard<std::mutex> lock(g_mx);
    if (!g_syn || !g_padSyn) return -1;

    int slot = -1;
    for (int i = 2; i < MAX_SOUND_FONTS; ++i) {
        if (g_sf[i] < 0 && g_padSf[i] < 0) { slot = i; break; }
    }
    if (slot < 0) {
        LOGE("Limite de SoundFonts extras atingido");
        return -1;
    }

    const bool hadAaudioStream = (g_stream != nullptr);
    const bool wasMuted = g_outputMuted.load(std::memory_order_acquire);
    if (hadAaudioStream) {
        g_outputMuted.store(true, std::memory_order_release);
        closeStream();
    }

    for (int ch = 0; ch < 16; ++ch) {
        fluid_synth_all_sounds_off(g_syn, ch);
        fluid_synth_all_sounds_off(g_padSyn, ch);
    }

    const int soundFontId = fluid_synth_sfload(g_syn, filePath.c_str(), 0);
    const int padSoundFontId = fluid_synth_sfload(g_padSyn, filePath.c_str(), 0);
    if (soundFontId >= 0 && padSoundFontId >= 0) {
        g_sf[slot] = soundFontId;
        g_padSf[slot] = padSoundFontId;
        LOG("SoundFont extra carregado nos dois barramentos: slot=%d teclado=%d pads=%d arquivo=%s",
            slot, soundFontId, padSoundFontId, filePath.c_str());
    } else {
        if (soundFontId >= 0) fluid_synth_sfunload(g_syn, soundFontId, 1);
        if (padSoundFontId >= 0) fluid_synth_sfunload(g_padSyn, padSoundFontId, 1);
        LOGE("SoundFont incompatível com um dos barramentos; importação cancelada: %s",
             filePath.c_str());
    }

    if (hadAaudioStream) {
        bool opened = openStream();
        if (!opened) {
            LOGE("Rota anterior não reabriu; tentando áudio automático");
            g_outputDeviceId.store(AAUDIO_UNSPECIFIED, std::memory_order_release);
            opened = openStream();
        }
        if (opened && g_stream) {
            aaudio_result_t startResult = AAudioStream_requestStart(g_stream);
            if (startResult != AAUDIO_OK) {
                LOGE("Falha ao retomar AAudio após carregar SoundFont: %d", startResult);
                closeStream();
                g_outputDeviceId.store(AAUDIO_UNSPECIFIED, std::memory_order_release);
                if (openStream() && g_stream)
                    startResult = AAudioStream_requestStart(g_stream);
            }
            if (startResult != AAUDIO_OK) {
                g_routeFailed.store(true, std::memory_order_release);
                g_outputMuted.store(true, std::memory_order_release);
                LOGE("Saída não retomou depois de carregar SoundFont");
            } else {
                g_routeFailed.store(false, std::memory_order_release);
                g_outputMuted.store(wasMuted, std::memory_order_release);
            }
        } else {
            g_routeFailed.store(true, std::memory_order_release);
            g_outputMuted.store(true, std::memory_order_release);
        }
    }

    return soundFontId >= 0 && padSoundFontId >= 0 ? slot : -1;
}

JNIEXPORT void JNICALL Java_com_keysworship_NativeSynth_nativeSetPad(
        JNIEnv*, jobject, jboolean enabled, jfloat volume) {
    if (g_syn && g_padSyn) push(Ev{EV_PAD, enabled == JNI_TRUE ? 1 : 0,
        static_cast<int>(std::max(0.0f, std::min(1.0f, volume)) * 1000.0f), 0});
}

JNIEXPORT void JNICALL Java_com_keysworship_NativeSynth_nativeSetDrumVolume(
        JNIEnv*, jobject, jfloat volume) {
    g_drumSampleGain.store(std::max(0.0f, std::min(1.0f, volume)),
                           std::memory_order_release);
}

JNIEXPORT void JNICALL Java_com_keysworship_NativeSynth_nativeSetCustomPadVolume(
        JNIEnv*, jobject, jint pad, jfloat volume) {
    if (pad < 0 || pad >= 16) return;
    g_customPadVolume[pad].store(
        std::max(0.0f, std::min(1.0f, volume)),
        std::memory_order_release
    );
}

JNIEXPORT void JNICALL Java_com_keysworship_NativeSynth_nativeSetDelayTimeMs(
        JNIEnv*, jobject, jint milliseconds) {
    const int rate = std::max(8000, g_rate > 0 ? g_rate : 48000);
    const int safeMs = std::max(20, std::min(1550, milliseconds));
    const int frames = std::max(1, rate * safeMs / 1000);
    g_keyboardDelayFrames.store(frames, std::memory_order_release);
}

JNIEXPORT void JNICALL Java_com_keysworship_NativeSynth_nativeSetEffects(
        JNIEnv*, jobject, jfloat reverb, jfloat delay,
        jboolean reverbEnabled, jboolean delayEnabled) {
    if (g_syn && g_padSyn) {
        const int flags = (reverbEnabled == JNI_TRUE ? 1 : 0) |
                          (delayEnabled == JNI_TRUE ? 2 : 0);
        push(Ev{EV_EFFECTS, flags,
            static_cast<int>(std::max(0.0f, std::min(1.0f, reverb)) * 1000.0f),
            static_cast<int>(std::max(0.0f, std::min(1.0f, delay)) * 1000.0f)});
    }
}

JNIEXPORT void JNICALL Java_com_keysworship_NativeSynth_nativeSetToneShaping(
        JNIEnv*, jobject, jfloat cutoff, jfloat drive) {
    g_toneCutoff.store(std::max(0.0f, std::min(1.0f, cutoff)), std::memory_order_release);
    g_toneDrive.store(std::max(0.0f, std::min(1.0f, drive)), std::memory_order_release);
}

JNIEXPORT void JNICALL Java_com_keysworship_NativeSynth_nativeSetChorus(
        JNIEnv*, jobject, jfloat amount) {
    g_chorusAmount.store(std::max(0.0f, std::min(1.0f, amount)), std::memory_order_release);
}

JNIEXPORT void JNICALL Java_com_keysworship_NativeSynth_nativeSetMasterCompressor(
        JNIEnv*, jobject, jfloat amount) {
    g_masterCompressor.store(std::max(0.0f, std::min(1.0f, amount)), std::memory_order_release);
}

JNIEXPORT void JNICALL Java_com_keysworship_NativeSynth_nativeSetToneEq(
        JNIEnv*, jobject, jfloat low, jfloat mid, jfloat high) {
    g_toneEqLow.store(std::max(0.0f, std::min(1.0f, low)), std::memory_order_release);
    g_toneEqMid.store(std::max(0.0f, std::min(1.0f, mid)), std::memory_order_release);
    g_toneEqHigh.store(std::max(0.0f, std::min(1.0f, high)), std::memory_order_release);
}

JNIEXPORT void JNICALL Java_com_keysworship_NativeSynth_nativeSetPadEffects(
        JNIEnv*, jobject, jfloat reverb, jfloat delay,
        jboolean reverbEnabled, jboolean delayEnabled) {
    if (g_syn && g_padSyn) {
        const int flags = (reverbEnabled == JNI_TRUE ? 1 : 0) |
                          (delayEnabled == JNI_TRUE ? 2 : 0);
        push(Ev{EV_PAD_EFFECTS, flags,
            static_cast<int>(std::max(0.0f, std::min(1.0f, reverb)) * 1000.0f),
            static_cast<int>(std::max(0.0f, std::min(1.0f, delay)) * 1000.0f)});
    }
}

JNIEXPORT jboolean JNICALL Java_com_keysworship_NativeSynth_nativeLoadCustomPad(
        JNIEnv* env, jobject, jint pad, jfloatArray data, jint sampleRate) {
    if (pad < 0 || pad >= 16 || !data || sampleRate < 8000 || sampleRate > 192000)
        return JNI_FALSE;
    const jsize length = env->GetArrayLength(data);
    if (length < 2 || (length & 1) != 0 || length > sampleRate * 20) return JNI_FALSE;

    // Limite global para impedir que vários samples longos esgotem a RAM.
    constexpr size_t CUSTOM_PAD_MEMORY_LIMIT_BYTES = 48ULL * 1024ULL * 1024ULL;
    collectUnusedCustomPadSamples();
    std::unique_lock<std::mutex> sampleLock(g_customPadMutex);
    CustomPadSample* previous = g_customPadSamples[pad].load(std::memory_order_acquire);
    size_t usedBytes = 0;
    for (CustomPadSample* owned : g_ownedCustomPadSamples) {
        if (owned && owned != previous) usedBytes += owned->stereo.size() * sizeof(float);
    }
    const size_t requestedBytes = static_cast<size_t>(length) * sizeof(float);
    if (requestedBytes > CUSTOM_PAD_MEMORY_LIMIT_BYTES ||
        usedBytes > CUSTOM_PAD_MEMORY_LIMIT_BYTES - requestedBytes) {
        LOGE("Sample do pad %d recusado: limite de memória dos pads atingido", pad + 1);
        return JNI_FALSE;
    }

    CustomPadSample* sample = new (std::nothrow) CustomPadSample();
    if (!sample) return JNI_FALSE;
    try {
        sample->stereo.resize(static_cast<size_t>(length));
    } catch (...) {
        delete sample;
        return JNI_FALSE;
    }
    env->GetFloatArrayRegion(data, 0, length, sample->stereo.data());
    if (env->ExceptionCheck()) {
        env->ExceptionClear();
        delete sample;
        return JNI_FALSE;
    }
    sample->sampleRate = sampleRate;
    try {
        g_ownedCustomPadSamples.push_back(sample);
    } catch (...) {
        delete sample;
        return JNI_FALSE;
    }
    g_customPadSamples[pad].store(sample, std::memory_order_release);
    sampleLock.unlock();
    collectUnusedCustomPadSamples();
    push(Ev{EV_PAD_STOP, pad, 0, 0});
    LOG("Sample estéreo personalizado carregado no pad %d: %d frames a %d Hz",
        pad + 1, length / 2, sampleRate);
    return JNI_TRUE;
}

JNIEXPORT void JNICALL Java_com_keysworship_NativeSynth_nativeClearCustomPad(
        JNIEnv*, jobject, jint pad) {
    if (pad < 0 || pad >= 16) return;
    g_customPadSamples[pad].store(nullptr, std::memory_order_release);
    push(Ev{EV_PAD_STOP, pad, 0, 0});
    collectUnusedCustomPadSamples();
}

JNIEXPORT void JNICALL Java_com_keysworship_NativeSynth_nativeSetSafeRouting(
        JNIEnv*, jobject, jboolean enabled) {
    const bool wanted = enabled == JNI_TRUE;
    uint64_t generation = 0;
    bool shouldRecover = false;
    {
        std::lock_guard<std::mutex> lock(g_mx);
        const bool previous = g_safeRoutingMode.exchange(wanted, std::memory_order_acq_rel);
        if (previous == wanted) return;
        shouldRecover = g_stream && g_syn && g_padSyn;
        generation = g_routeGeneration.load(std::memory_order_acquire);
    }
    if (shouldRecover) {
        scheduleAudioRecovery(generation, wanted ? "modo seguro ativado" : "modo seguro desativado");
    }
}

JNIEXPORT jboolean JNICALL Java_com_keysworship_NativeSynth_nativeSuspendOutput(JNIEnv*, jobject) {
    std::lock_guard<std::mutex> lock(g_mx);
    if (!g_syn || !g_padSyn) return JNI_FALSE;
    g_outputMuted.store(true, std::memory_order_release);
    if (!g_trackBackendRequested.load(std::memory_order_acquire)) {
        closeStream();
    }
    LOG("Saída suspensa para liberar a rota de mídia do Android");
    return JNI_TRUE;
}

JNIEXPORT jboolean JNICALL Java_com_keysworship_NativeSynth_nativeResumeOutput(JNIEnv*, jobject) {
    std::lock_guard<std::mutex> lock(g_mx);
    if (!g_syn || !g_padSyn) return JNI_FALSE;
    if (g_trackBackendRequested.load(std::memory_order_acquire)) return JNI_TRUE;
    if (g_stream && AAudioStream_getState(g_stream) == AAUDIO_STREAM_STATE_STARTED) {
        g_outputMuted.store(false, std::memory_order_release);
        return JNI_TRUE;
    }
    closeStream();
    if (!openStream()) {
        g_routeFailed.store(true, std::memory_order_release);
        g_outputMuted.store(true, std::memory_order_release);
        LOGE("Não foi possível retomar a saída AAudio");
        return JNI_FALSE;
    }
    const aaudio_result_t rc = AAudioStream_requestStart(g_stream);
    if (rc != AAUDIO_OK) {
        closeStream();
        g_routeFailed.store(true, std::memory_order_release);
        g_outputMuted.store(true, std::memory_order_release);
        LOGE("AAudio resume falhou: %d", rc);
        return JNI_FALSE;
    }
    g_routeFailed.store(false, std::memory_order_release);
    g_outputMuted.store(false, std::memory_order_release);
    LOG("Saída AAudio retomada · dispositivo ativo=%d", g_activeDeviceId.load());
    return JNI_TRUE;
}

JNIEXPORT jboolean JNICALL Java_com_keysworship_NativeSynth_nativeSetOutputDevice(JNIEnv*, jobject, jint deviceId) {
    if (deviceId < -1) return JNI_FALSE;
    const int32_t requestedDevice = deviceId > 0 ? deviceId : AAUDIO_UNSPECIFIED;
    std::lock_guard<std::mutex> lock(g_mx);
    const int32_t previous = g_outputDeviceId.exchange(requestedDevice, std::memory_order_acq_rel);

    if (!g_syn || !g_padSyn) return JNI_FALSE;

    // Não interrompe o áudio quando a seleção já corresponde à rota ativa.
    // Isso também evita reinicializações repetidas por notificações do Android.
    const bool requestedRouteAlreadyActive = requestedDevice <= 0 ||
        g_activeDeviceId.load(std::memory_order_acquire) == requestedDevice;
    if (previous == requestedDevice && g_stream && requestedRouteAlreadyActive)
        return JNI_TRUE;

    g_outputMuted.store(true, std::memory_order_release);
    // Mesmo sem stream aberto, invalida qualquer recuperação atrasada da rota anterior.
    closeStream();

    LOG("Abrindo rota de áudio: dispositivo anterior=%d solicitado=%d", previous, requestedDevice);
    if (!openStream()) {
        LOGE("Não foi possível abrir a rota solicitada nem a rota automática do Android.");
        g_activeDeviceId.store(0, std::memory_order_release);
        g_outputMuted.store(true, std::memory_order_release);
        g_routeFailed.store(true, std::memory_order_release);
        return JNI_FALSE;
    }

    aaudio_result_t rc = AAudioStream_requestStart(g_stream);
    if (rc != AAUDIO_OK && requestedDevice > 0) {
        // Alguns aparelhos abrem o dispositivo, mas recusam iniciar o stream nele.
        // Nesse caso, recupera a saída padrão automaticamente em vez de deixar o app mudo.
        LOGE("Saída solicitada abriu, mas não iniciou (%d); tentando rota automática", rc);
        closeStream();
        g_outputDeviceId.store(AAUDIO_UNSPECIFIED, std::memory_order_release);
        if (openStream()) rc = AAudioStream_requestStart(g_stream);
    }
    if (rc != AAUDIO_OK) {
        LOGE("Não foi possível iniciar áudio na saída selecionada: %d", rc);
        closeStream();
        g_activeDeviceId.store(0, std::memory_order_release);
        g_outputMuted.store(true, std::memory_order_release);
        g_routeFailed.store(true, std::memory_order_release);
        return JNI_FALSE;
    }
    g_routeFailed.store(false, std::memory_order_release);
    g_outputMuted.store(false, std::memory_order_release);
    return JNI_TRUE;
}

JNIEXPORT jboolean JNICALL Java_com_keysworship_NativeSynth_nativeStartRecording(
        JNIEnv*, jobject, jint fileDescriptor) {
    if (fileDescriptor < 0 || !g_syn || !g_padSyn ||
        (!g_stream && !g_trackFallbackActive.load(std::memory_order_acquire))) {
        if (fileDescriptor >= 0) close(fileDescriptor);
        return JNI_FALSE;
    }

    std::lock_guard<std::mutex> lock(g_recControlMutex);
    if (g_recActive.load(std::memory_order_acquire) || g_recWriter.joinable()) {
        close(fileDescriptor);
        return JNI_FALSE;
    }

    try {
        if (g_recRing.size() != REC_RING_SAMPLES) {
            g_recRing.resize(static_cast<size_t>(REC_RING_SAMPLES));
        }
    } catch (...) {
        close(fileDescriptor);
        return JNI_FALSE;
    }

    FILE* file = fdopen(fileDescriptor, "wb");
    if (!file) {
        close(fileDescriptor);
        return JNI_FALSE;
    }

    g_recWrite.store(0, std::memory_order_release);
    g_recRead.store(0, std::memory_order_release);
    g_recDropped.store(0, std::memory_order_release);
    g_recActive.store(true, std::memory_order_release);
    try {
        const int sampleRate = g_rate > 0 ? g_rate : 48000;
        g_recWriter = std::thread(recordingWriterLoop, file, sampleRate);
    } catch (...) {
        g_recActive.store(false, std::memory_order_release);
        fclose(file);
        return JNI_FALSE;
    }
    LOG("Gravação WAV iniciada: %d Hz, estéreo PCM 16-bit", g_rate);
    return JNI_TRUE;
}

JNIEXPORT jlong JNICALL Java_com_keysworship_NativeSynth_nativeStopRecording(
        JNIEnv*, jobject) {
    const uint64_t dropped = stopRecordingInternal();
    LOG("Gravação WAV finalizada; samples perdidos=%llu",
        static_cast<unsigned long long>(dropped));
    return static_cast<jlong>(dropped);
}

JNIEXPORT void JNICALL Java_com_keysworship_NativeSynth_nativeSetBursts(JNIEnv*, jobject, jint n) {
    const int mode = n <= 0 ? 0 : std::max(1, std::min(4, static_cast<int>(n)));
    g_bursts.store(mode, std::memory_order_release);
    if (mode == 0) {
        resetAdaptiveBufferState();
        setBufferBursts(1);
    } else {
        g_stableXRunPolls.store(0, std::memory_order_release);
        g_lastXRunCount.store(g_stream ? AAudioStream_getXRunCount(g_stream) : -1,
                              std::memory_order_release);
        setBufferBursts(mode);
    }
}

JNIEXPORT jstring JNICALL Java_com_keysworship_NativeSynth_nativeInfo(JNIEnv* env, jobject) {
    // Serializa a leitura do stream com trocas de rota; esta consulta roda no monitor,
    // nunca na thread de interface nem no callback de áudio.
    std::lock_guard<std::mutex> lock(g_mx);
    char buffer[512] = "áudio parado";
    if (g_trackBackendRequested.load(std::memory_order_acquire) &&
        !g_trackFallbackActive.load(std::memory_order_acquire) && g_syn) {
        snprintf(buffer, sizeof(buffer), "%dkHz AudioTrack · aguardando ativação · mixer Android",
                 g_rate / 1000);
        return env->NewStringUTF(buffer);
    }
    if (g_trackFallbackActive.load(std::memory_order_acquire) && g_syn) {
        snprintf(buffer, sizeof(buffer),
                 "%dkHz AudioTrack PCM16 · %s · PK:%d%% · CB:%llu · mixer Android",
                 g_rate / 1000,
                 g_outputMuted.load(std::memory_order_acquire) ? "MUDO" : "SAÍDA",
                 g_audioPeakPercent.load(std::memory_order_acquire),
                 static_cast<unsigned long long>(g_audioCallbackCount.load(std::memory_order_acquire)));
        return env->NewStringUTF(buffer);
    }
    if (g_syn && !g_stream && g_routeFailed.load(std::memory_order_acquire)) {
        snprintf(buffer, sizeof(buffer), "MOTOR SEM SAÍDA · recuperação pendente · pedido=%d",
                 g_outputDeviceId.load(std::memory_order_acquire));
        scheduleAudioRecovery(g_routeGeneration.load(std::memory_order_acquire),
                              "stream ausente detectado pelo monitor");
        return env->NewStringUTF(buffer);
    }

    if (g_stream && g_rate > 0) {
        const int32_t xruns = AAudioStream_getXRunCount(g_stream);
        adaptBufferFromXruns(xruns);
        const int32_t size = AAudioStream_getBufferSizeInFrames(g_stream);
        const int mode = g_bursts.load(std::memory_order_acquire);
        const int burstLevel = mode == 0
            ? g_autoBufferBursts.load(std::memory_order_acquire) : mode;
        const float bufferMs = size > 0
            ? (static_cast<float>(size) * 1000.0f / static_cast<float>(g_rate)) : 0.0f;
        const char* format = g_format == AAUDIO_FORMAT_PCM_FLOAT ? "FLOAT" :
                             (g_format == AAUDIO_FORMAT_PCM_I16 ? "PCM16" : "OUTRO");
        const char* route = g_outputMuted.load(std::memory_order_acquire) ? "MUDO" : "SAÍDA";
        const char* modeName = mode == 0 ? "AUTO" : "FIXO";
        const char* routeMode = g_activeSharedOutput.load(std::memory_order_acquire)
            ? "SHARED" : "EXCLUSIVE";
        const char* rec = g_recActive.load(std::memory_order_acquire) ? " REC" : "";
        const uint64_t dropped = g_eventDropped.load(std::memory_order_acquire);
        const uint64_t callbacks = g_audioCallbackCount.load(std::memory_order_acquire);
        const int peak = g_audioPeakPercent.load(std::memory_order_acquire);
        const aaudio_stream_state_t state = AAudioStream_getState(g_stream);

        if (state == AAUDIO_STREAM_STATE_STARTED) {
            const uint64_t previous = g_lastMonitoredCallbackCount.exchange(
                callbacks, std::memory_order_acq_rel);
            if (callbacks == previous) {
                const int stalled = g_stalledCallbackPolls.fetch_add(1, std::memory_order_acq_rel) + 1;
                if (stalled >= 3) {
                    scheduleAudioRecovery(g_routeGeneration.load(std::memory_order_acquire),
                                          "callbacks de áudio pararam");
                }
            } else {
                g_stalledCallbackPolls.store(0, std::memory_order_release);
            }
        } else if (state == AAUDIO_STREAM_STATE_DISCONNECTED ||
                   state == AAUDIO_STREAM_STATE_STOPPED ||
                   state == AAUDIO_STREAM_STATE_CLOSED) {
            scheduleAudioRecovery(g_routeGeneration.load(std::memory_order_acquire),
                                  audioStateName(state));
        }

        snprintf(buffer, sizeof(buffer),
                 "%dkHz %s %s · %s %dx · buf:%df/%.1fms · XR:%d · PK:%d%% · CB:%llu · MIDI drop:%llu · dev:%d/%d · PERF:%s SAFE:%d · %s %s%s",
                 g_rate / 1000, format, route, modeName, burstLevel,
                 size, bufferMs, std::max(0, xruns), peak,
                 static_cast<unsigned long long>(callbacks),
                 static_cast<unsigned long long>(dropped),
                 g_activeDeviceId.load(), g_outputDeviceId.load(),
                 g_activePerformanceMode.load() == AAUDIO_PERFORMANCE_MODE_LOW_LATENCY ? "LOW_LATENCY" : "NONE",
                 g_safeRoutingMode.load(std::memory_order_acquire) ? 1 : 0,
                 routeMode, audioStateName(state), rec);
    }
    return env->NewStringUTF(buffer);
}

JNIEXPORT jint JNICALL Java_com_keysworship_NativeSynth_nativeActiveOutputDeviceId(
        JNIEnv*, jobject) {
    return g_activeDeviceId.load(std::memory_order_acquire);
}

JNIEXPORT jint JNICALL Java_com_keysworship_NativeSynth_nativeRequestedOutputDeviceId(
        JNIEnv*, jobject) {
    return g_outputDeviceId.load(std::memory_order_acquire);
}

JNIEXPORT void JNICALL Java_com_keysworship_NativeSynth_nativeStop(JNIEnv*, jobject) {
    stopRecordingInternal();
    std::lock_guard<std::mutex> lock(g_mx);
    closeStream();
    if (g_padSyn) { delete_fluid_synth(g_padSyn); g_padSyn = nullptr; }
    if (g_syn) { delete_fluid_synth(g_syn); g_syn = nullptr; }
    if (g_set) { delete_fluid_settings(g_set); g_set = nullptr; }
    for (int i = 0; i < MAX_SOUND_FONTS; ++i) {
        g_sf[i] = -1;
        g_padSf[i] = -1;
    }
    g_activeDeviceId = 0;
    g_activeSharedOutput.store(false, std::memory_order_release);
    g_trackBackendRequested.store(false, std::memory_order_release);
    g_trackFallbackActive.store(false, std::memory_order_release);
    g_routeFailed.store(false, std::memory_order_release);
    g_testToneFrames.store(0, std::memory_order_release);
    g_testToneTotalFrames.store(0, std::memory_order_release);
    g_audioPeakPercent.store(0, std::memory_order_release);
    g_masterGain.store(0.55f, std::memory_order_release);
    g_filterStateLeft = 0.0f;
    g_filterStateRight = 0.0f;
    g_toneCutoff.store(1.0f, std::memory_order_release);
    g_toneDrive.store(0.0f, std::memory_order_release);
    g_toneEqLow.store(0.5f, std::memory_order_release);
    g_toneEqMid.store(0.5f, std::memory_order_release);
    g_toneEqHigh.store(0.5f, std::memory_order_release);
    g_masterCompressor.store(0.0f, std::memory_order_release);
    g_chorusAmount.store(0.0f, std::memory_order_release);
    g_chorusL.clear();
    g_chorusR.clear();
    g_chorusPos = 0;
    g_chorusPhase = 0.0f;
    g_lastChorusAmount = 0.0f;
    g_compressorEnvelope = 0.0f;
    g_eqLowStateLeft = g_eqLowStateRight = 0.0f;
    g_eqMidStateLeft = g_eqMidStateRight = 0.0f;
    g_lastEqEnabled = false;
    g_drumSampleGain.store(1.0f, std::memory_order_release);
    g_bursts.store(0, std::memory_order_release);
    g_autoBufferBursts.store(1, std::memory_order_release);
    g_lastXRunCount.store(-1, std::memory_order_release);
    g_stableXRunPolls.store(0, std::memory_order_release);
    g_stalledCallbackPolls.store(0, std::memory_order_release);
    g_lastMonitoredCallbackCount.store(g_audioCallbackCount.load(std::memory_order_acquire),
                                       std::memory_order_release);
    g_recoveryPending.store(false, std::memory_order_release);
    resetEventQueue();
    g_floatBuffer.clear();
    g_padRenderBuffer.clear();
    g_delayL.clear();
    g_delayR.clear();
    g_padDelayL.clear();
    g_padDelayR.clear();
    for (int i = 0; i < 8; ++i) {
        g_reverbBuffers[i].clear();
        g_padReverbBuffers[i].clear();
    }
    g_recRing.clear();
    g_padEnabled = false;
    for (int i = 0; i < 16; ++i) g_customPadVolume[i].store(1.0f, std::memory_order_release);
    g_reverbAmount.store(0, std::memory_order_release);
    g_delayAmount.store(0, std::memory_order_release);
    g_keyboardDelayFrames.store(std::max(1, (g_rate > 0 ? g_rate : 48000) * 340 / 1000),
                                std::memory_order_release);
    g_reverbEnabled.store(false, std::memory_order_release);
    g_delayEnabled.store(false, std::memory_order_release);
    g_padReverbAmount.store(0, std::memory_order_release);
    g_padDelayAmount.store(0, std::memory_order_release);
    g_padReverbEnabled.store(false, std::memory_order_release);
    g_padDelayEnabled.store(false, std::memory_order_release);
    for (int i = 0; i < 16; ++i) {
        g_customPadSamples[i].store(nullptr, std::memory_order_release);
        g_customPadPlaying[i] = false;
        g_customPadPosition[i] = 0.0;
        g_customPadVelocity[i] = 0.0f;
    }
    {
        std::lock_guard<std::mutex> sampleLock(g_customPadMutex);
        for (CustomPadSample* sample : g_ownedCustomPadSamples) delete sample;
        g_ownedCustomPadSamples.clear();
    }
    resetEventQueue();
}

} // extern "C"