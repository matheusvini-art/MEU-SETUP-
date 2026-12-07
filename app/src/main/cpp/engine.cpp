#include <jni.h>
#include <android/log.h>
#include <oboe/Oboe.h>
#include <fluidsynth.h>

#include <algorithm>
#include <array>
#include <atomic>
#include <cmath>
#include <cstdint>
#include <memory>
#include <mutex>
#include <string>

namespace {
constexpr const char* kTag = "KeysWorshipNext";
constexpr int kSampleRate = 48000;
constexpr int kMaxBlockFrames = 1024;
constexpr int kDelayCapacity = kSampleRate * 2;
constexpr uint32_t kCommandCapacity = 4096;

enum class CommandType : uint8_t {
    NoteOn, NoteOff, Program, ControlChange, PitchBend,
    KeyPressure, ChannelPressure, AllNotesOff
};

struct Command {
    CommandType type{};
    int channel{};
    int first{};
    int second{};
};

class AudioEngine final : public oboe::AudioStreamDataCallback,
                          public oboe::AudioStreamErrorCallback {
public:
    bool start(int32_t deviceId) {
        if (stream_ && stream_->getState() == oboe::StreamState::Started &&
            requestedDeviceId_.load(std::memory_order_acquire) == deviceId) {
            return true;
        }
        closeStream();
        if (!createSynth()) return false;

        oboe::AudioStreamBuilder builder;
        builder.setDirection(oboe::Direction::Output)
            ->setPerformanceMode(oboe::PerformanceMode::LowLatency)
            ->setSharingMode(oboe::SharingMode::Shared)
            ->setFormat(oboe::AudioFormat::Float)
            ->setChannelCount(oboe::ChannelCount::Stereo)
            ->setSampleRate(kSampleRate)
            ->setDataCallback(this)
            ->setErrorCallback(this);

        if (deviceId >= 0) builder.setDeviceId(deviceId);

        const auto result = builder.openStream(stream_);
        requestedDeviceId_.store(deviceId, std::memory_order_release);
        if (result != oboe::Result::OK || !stream_) {
            active_.store(false, std::memory_order_release);
            __android_log_print(ANDROID_LOG_ERROR, kTag,
                                "Oboe openStream failed: %s",
                                oboe::convertToText(result));
            return false;
        }

        sampleRate_.store(stream_->getSampleRate(), std::memory_order_release);
        deviceId_.store(stream_->getDeviceId(), std::memory_order_release);
        const int32_t burst = stream_->getFramesPerBurst();
        if (burst > 0) {
            (void) stream_->setBufferSizeInFrames(burst * 2);
        }

        const auto startResult = stream_->requestStart();
        if (startResult != oboe::Result::OK) {
            __android_log_print(ANDROID_LOG_ERROR, kTag,
                                "Oboe requestStart failed: %s",
                                oboe::convertToText(startResult));
            closeStream();
            return false;
        }

        active_.store(true, std::memory_order_release);
        __android_log_print(ANDROID_LOG_INFO, kTag,
                            "Audio started: requestedDevice=%d activeDevice=%d rate=%d",
                            deviceId, deviceId_.load(), sampleRate_.load());
        return true;
    }

    void shutdown() {
        closeStream();
        if (synth_) {
            delete_fluid_synth(synth_);
            synth_ = nullptr;
        }
        if (settings_) {
            delete_fluid_settings(settings_);
            settings_ = nullptr;
        }
        soundFontId_ = FLUID_FAILED;
        requestedDeviceId_.store(-1, std::memory_order_release);
        active_.store(false, std::memory_order_release);
    }

    int loadSoundFont(const std::string& path) {
        const bool wasRunning = stream_ != nullptr;
        const int32_t previousDevice = requestedDeviceId_.load(std::memory_order_acquire);
        closeStream();

        if (!createSynth()) return FLUID_FAILED;
        const int id = fluid_synth_sfload(synth_, path.c_str(), 1);
        if (id != FLUID_FAILED) {
            soundFontId_ = id;
            enqueue({CommandType::Program, 0, 0, 0});
        } else {
            __android_log_print(ANDROID_LOG_ERROR, kTag,
                                "Could not load SoundFont: %s", path.c_str());
        }

        if (wasRunning && !start(previousDevice)) {
            __android_log_print(ANDROID_LOG_ERROR, kTag,
                                "SoundFont loaded but output stream did not restart");
        }
        return id;
    }

    void noteOn(int channel, int note, int velocity) {
        enqueue({CommandType::NoteOn, channel, note, velocity});
    }
    void noteOff(int channel, int note) {
        enqueue({CommandType::NoteOff, channel, note, 0});
    }
    void program(int channel, int bank, int programNumber) {
        enqueue({CommandType::Program, channel, bank, programNumber});
    }
    void controlChange(int channel, int controller, int value) {
        enqueue({CommandType::ControlChange, channel, controller, value});
    }
    void pitchBend(int channel, int value) {
        enqueue({CommandType::PitchBend, channel, value, 0});
    }
    void keyPressure(int channel, int note, int value) {
        enqueue({CommandType::KeyPressure, channel, note, value});
    }
    void channelPressure(int channel, int value) {
        enqueue({CommandType::ChannelPressure, channel, value, 0});
    }
    void allNotesOff(int channel) {
        enqueue({CommandType::AllNotesOff, channel, 0, 0});
    }

    void setEffects(float reverb, float chorus, float delayMix,
                    float delayMs, float feedback, float master) {
        reverb_.store(std::clamp(reverb, 0.0f, 1.0f));
        chorus_.store(std::clamp(chorus, 0.0f, 1.0f));
        delayMix_.store(std::clamp(delayMix, 0.0f, 1.0f));
        delayMs_.store(std::clamp(delayMs, 20.0f, 1500.0f));
        feedback_.store(std::clamp(feedback, 0.0f, 0.85f));
        master_.store(std::clamp(master, 0.0f, 1.0f));
    }

    std::string stats() const {
        const bool hasSoundFont = soundFontId_ != FLUID_FAILED;
        std::string value = "{";
        value += "\"engine\":\"FluidSynth + Oboe\",";
        value += "\"active\":" + std::string(active_.load() ? "true" : "false") + ",";
        value += "\"requestedDeviceId\":" + std::to_string(requestedDeviceId_.load()) + ",";
        value += "\"activeDeviceId\":" + std::to_string(deviceId_.load()) + ",";
        value += "\"sampleRate\":" + std::to_string(sampleRate_.load()) + ",";
        value += "\"callbacks\":" + std::to_string(callbackCount_.load()) + ",";
        value += "\"frames\":" + std::to_string(framesRendered_.load()) + ",";
        value += "\"droppedCommands\":" + std::to_string(droppedCommands_.load()) + ",";
        value += "\"soundFontLoaded\":" + std::string(hasSoundFont ? "true" : "false");
        value += "}";
        return value;
    }

private:
    bool createSynth() {
        if (synth_) return true;

        settings_ = new_fluid_settings();
        if (!settings_) return false;
        fluid_settings_setnum(settings_, "synth.sample-rate", kSampleRate);
        fluid_settings_setint(settings_, "synth.polyphony", 256);
        fluid_settings_setint(settings_, "synth.reverb.active", 1);
        fluid_settings_setint(settings_, "synth.chorus.active", 1);
        fluid_settings_setnum(settings_, "synth.gain", 0.8);
        synth_ = new_fluid_synth(settings_);
        if (!synth_) {
            delete_fluid_settings(settings_);
            settings_ = nullptr;
            return false;
        }
        return true;
    }

    void closeStream() {
        active_.store(false, std::memory_order_release);
        if (stream_) {
            (void) stream_->requestStop();
            (void) stream_->close();
            stream_.reset();
        }
        deviceId_.store(-1, std::memory_order_release);
    }

    bool enqueue(const Command& command) {
        const uint32_t write = writeIndex_.load(std::memory_order_relaxed);
        const uint32_t next = (write + 1) % kCommandCapacity;
        if (next == readIndex_.load(std::memory_order_acquire)) {
            droppedCommands_.fetch_add(1, std::memory_order_relaxed);
            return false;
        }
        commands_[write] = command;
        writeIndex_.store(next, std::memory_order_release);
        return true;
    }

    void consumeCommands() {
        uint32_t read = readIndex_.load(std::memory_order_relaxed);
        const uint32_t write = writeIndex_.load(std::memory_order_acquire);
        while (read != write) {
            const Command& command = commands_[read];
            const int channel = std::clamp(command.channel, 0, 15);
            switch (command.type) {
                case CommandType::NoteOn:
                    (void) fluid_synth_noteon(synth_, channel, command.first,
                                               std::clamp(command.second, 0, 127));
                    break;
                case CommandType::NoteOff:
                    (void) fluid_synth_noteoff(synth_, channel, command.first);
                    break;
                case CommandType::Program:
                    if (soundFontId_ != FLUID_FAILED) {
                        (void) fluid_synth_program_select(
                            synth_, channel, soundFontId_,
                            std::clamp(command.first, 0, 16383),
                            std::clamp(command.second, 0, 127));
                    }
                    break;
                case CommandType::ControlChange:
                    (void) fluid_synth_cc(synth_, channel, command.first,
                                          std::clamp(command.second, 0, 127));
                    break;
                case CommandType::PitchBend:
                    (void) fluid_synth_pitch_bend(synth_, channel,
                                                  std::clamp(command.first, 0, 16383));
                    break;
                case CommandType::KeyPressure:
                    (void) fluid_synth_key_pressure(synth_, channel, command.first,
                                                    std::clamp(command.second, 0, 127));
                    break;
                case CommandType::ChannelPressure:
                    (void) fluid_synth_channel_pressure(
                        synth_, channel, std::clamp(command.first, 0, 127));
                    break;
                case CommandType::AllNotesOff:
                    (void) fluid_synth_all_notes_off(synth_, channel);
                    (void) fluid_synth_all_sounds_off(synth_, channel);
                    break;
            }
            read = (read + 1) % kCommandCapacity;
        }
        readIndex_.store(read, std::memory_order_release);
    }

    void applyEffects() {
        const float reverb = reverb_.load(std::memory_order_relaxed);
        const float chorus = chorus_.load(std::memory_order_relaxed);
        if (std::fabs(reverb - appliedReverb_) > 0.005f) {
            fluid_synth_set_reverb(synth_, 0.15 + 0.8 * reverb,
                                   0.25, 100.0, 0.85 * reverb);
            appliedReverb_ = reverb;
        }
        if (std::fabs(chorus - appliedChorus_) > 0.005f) {
            fluid_synth_set_chorus(synth_, 3, 0.25 + chorus * 1.25,
                                   0.25, 6.0 + chorus * 8.0, FLUID_CHORUS_MOD_SINE);
            appliedChorus_ = chorus;
        }
    }

    oboe::DataCallbackResult onAudioReady(
        oboe::AudioStream*, void* audioData, int32_t numFrames) override {
        auto* output = static_cast<float*>(audioData);
        if (!synth_ || !output) return oboe::DataCallbackResult::Stop;

        consumeCommands();
        applyEffects();

        int32_t completed = 0;
        while (completed < numFrames) {
            const int32_t frames = std::min(kMaxBlockFrames, numFrames - completed);
            const int result = fluid_synth_write_float(
                synth_, frames,
                left_.data(), 0, 1,
                right_.data(), 0, 1);
            if (result != FLUID_OK) {
                std::fill(output + completed * 2,
                          output + (completed + frames) * 2, 0.0f);
                completed += frames;
                continue;
            }

            const float master = master_.load(std::memory_order_relaxed);
            const float mix = delayMix_.load(std::memory_order_relaxed);
            const float feedback = feedback_.load(std::memory_order_relaxed);
            const int rate = std::max(1, sampleRate_.load(std::memory_order_relaxed));
            const int delayFrames = std::clamp(
                static_cast<int>(delayMs_.load(std::memory_order_relaxed) * rate / 1000.0f),
                1, kDelayCapacity - 1);

            for (int32_t i = 0; i < frames; ++i) {
                const int readAt = (delayIndex_ - delayFrames + kDelayCapacity) % kDelayCapacity;
                const float inL = left_[i];
                const float inR = right_[i];
                const float delayedL = delayLeft_[readAt];
                const float delayedR = delayRight_[readAt];
                delayLeft_[delayIndex_] = inL + delayedL * feedback;
                delayRight_[delayIndex_] = inR + delayedR * feedback;

                output[(completed + i) * 2] =
                    std::clamp((inL + delayedL * mix) * master, -1.0f, 1.0f);
                output[(completed + i) * 2 + 1] =
                    std::clamp((inR + delayedR * mix) * master, -1.0f, 1.0f);

                delayIndex_ = (delayIndex_ + 1) % kDelayCapacity;
            }
            completed += frames;
        }

        callbackCount_.fetch_add(1, std::memory_order_relaxed);
        framesRendered_.fetch_add(static_cast<uint64_t>(numFrames),
                                  std::memory_order_relaxed);
        return oboe::DataCallbackResult::Continue;
    }

    void onErrorAfterClose(oboe::AudioStream*, oboe::Result error) override {
        active_.store(false, std::memory_order_release);
        __android_log_print(ANDROID_LOG_ERROR, kTag,
                            "Audio stream error after close: %s",
                            oboe::convertToText(error));
    }

    std::shared_ptr<oboe::AudioStream> stream_;
    fluid_settings_t* settings_ = nullptr;
    fluid_synth_t* synth_ = nullptr;
    int soundFontId_ = FLUID_FAILED;
    std::atomic<bool> active_{false};
    std::atomic<int32_t> deviceId_{-1};
    std::atomic<int32_t> requestedDeviceId_{-1};
    std::atomic<int32_t> sampleRate_{kSampleRate};
    std::atomic<uint64_t> callbackCount_{0};
    std::atomic<uint64_t> framesRendered_{0};
    std::atomic<uint64_t> droppedCommands_{0};

    std::array<Command, kCommandCapacity> commands_{};
    std::atomic<uint32_t> writeIndex_{0};
    std::atomic<uint32_t> readIndex_{0};

    std::atomic<float> reverb_{0.25f};
    std::atomic<float> chorus_{0.10f};
    std::atomic<float> delayMix_{0.0f};
    std::atomic<float> delayMs_{360.0f};
    std::atomic<float> feedback_{0.25f};
    std::atomic<float> master_{0.8f};
    float appliedReverb_ = -1.0f;
    float appliedChorus_ = -1.0f;

    std::array<float, kMaxBlockFrames> left_{};
    std::array<float, kMaxBlockFrames> right_{};
    std::array<float, kDelayCapacity> delayLeft_{};
    std::array<float, kDelayCapacity> delayRight_{};
    int delayIndex_ = 0;
};

AudioEngine gEngine;
std::mutex gEngineMutex;
}

extern "C" JNIEXPORT jboolean JNICALL
Java_com_keysworship_audio_NativeAudioEngine_nativeStart(
    JNIEnv*, jobject, jint deviceId) {
    std::lock_guard<std::mutex> lock(gEngineMutex);
    return gEngine.start(deviceId) ? JNI_TRUE : JNI_FALSE;
}

extern "C" JNIEXPORT void JNICALL
Java_com_keysworship_audio_NativeAudioEngine_nativeStop(
    JNIEnv*, jobject) {
    std::lock_guard<std::mutex> lock(gEngineMutex);
    gEngine.shutdown();
}

extern "C" JNIEXPORT jint JNICALL
Java_com_keysworship_audio_NativeAudioEngine_nativeLoadSoundFont(
    JNIEnv* env, jobject, jstring path) {
    if (!path) return FLUID_FAILED;
    const char* chars = env->GetStringUTFChars(path, nullptr);
    if (!chars) return FLUID_FAILED;
    const std::string nativePath(chars);
    env->ReleaseStringUTFChars(path, chars);
    std::lock_guard<std::mutex> lock(gEngineMutex);
    return gEngine.loadSoundFont(nativePath);
}

extern "C" JNIEXPORT void JNICALL
Java_com_keysworship_audio_NativeAudioEngine_nativeNoteOn(
    JNIEnv*, jobject, jint channel, jint note, jint velocity) {
    std::lock_guard<std::mutex> lock(gEngineMutex);
    gEngine.noteOn(channel, note, velocity);
}

extern "C" JNIEXPORT void JNICALL
Java_com_keysworship_audio_NativeAudioEngine_nativeNoteOff(
    JNIEnv*, jobject, jint channel, jint note) {
    std::lock_guard<std::mutex> lock(gEngineMutex);
    gEngine.noteOff(channel, note);
}

extern "C" JNIEXPORT void JNICALL
Java_com_keysworship_audio_NativeAudioEngine_nativeSelectProgram(
    JNIEnv*, jobject, jint channel, jint bank, jint program) {
    std::lock_guard<std::mutex> lock(gEngineMutex);
    gEngine.program(channel, bank, program);
}

extern "C" JNIEXPORT void JNICALL
Java_com_keysworship_audio_NativeAudioEngine_nativeControlChange(
    JNIEnv*, jobject, jint channel, jint controller, jint value) {
    std::lock_guard<std::mutex> lock(gEngineMutex);
    gEngine.controlChange(channel, controller, value);
}

extern "C" JNIEXPORT void JNICALL
Java_com_keysworship_audio_NativeAudioEngine_nativePitchBend(
    JNIEnv*, jobject, jint channel, jint value) {
    std::lock_guard<std::mutex> lock(gEngineMutex);
    gEngine.pitchBend(channel, value);
}

extern "C" JNIEXPORT void JNICALL
Java_com_keysworship_audio_NativeAudioEngine_nativeKeyPressure(
    JNIEnv*, jobject, jint channel, jint note, jint value) {
    std::lock_guard<std::mutex> lock(gEngineMutex);
    gEngine.keyPressure(channel, note, value);
}

extern "C" JNIEXPORT void JNICALL
Java_com_keysworship_audio_NativeAudioEngine_nativeChannelPressure(
    JNIEnv*, jobject, jint channel, jint value) {
    std::lock_guard<std::mutex> lock(gEngineMutex);
    gEngine.channelPressure(channel, value);
}

extern "C" JNIEXPORT void JNICALL
Java_com_keysworship_audio_NativeAudioEngine_nativeAllNotesOff(
    JNIEnv*, jobject, jint channel) {
    std::lock_guard<std::mutex> lock(gEngineMutex);
    gEngine.allNotesOff(channel);
}

extern "C" JNIEXPORT void JNICALL
Java_com_keysworship_audio_NativeAudioEngine_nativeSetEffects(
    JNIEnv*, jobject, jfloat reverb, jfloat chorus, jfloat delayMix,
    jfloat delayMs, jfloat feedback, jfloat master) {
    std::lock_guard<std::mutex> lock(gEngineMutex);
    gEngine.setEffects(reverb, chorus, delayMix, delayMs, feedback, master);
}

extern "C" JNIEXPORT jstring JNICALL
Java_com_keysworship_audio_NativeAudioEngine_nativeGetStats(
    JNIEnv* env, jobject) {
    std::lock_guard<std::mutex> lock(gEngineMutex);
    const std::string stats = gEngine.stats();
    return env->NewStringUTF(stats.c_str());
}
