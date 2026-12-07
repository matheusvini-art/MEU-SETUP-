package com.keysworship

object NativeSynth {
    init { System.loadLibrary("keysynth") }

    private const val ON = 0
    private const val OFF = 1
    private const val CC = 2
    private const val BEND = 3
    private const val PROG = 4
    private const val GAIN = 5
    private const val PANIC = 6
    private const val PAD_PLAY = 9
    private const val PROG_BANK = 12
    private const val CHANNEL_PRESSURE = 13
    private const val KEY_PRESSURE = 14

    private external fun nativeInit(gmPath: String, kawaiPath: String, outputDeviceId: Int): Boolean
    private external fun nativeLoadExtraSoundFont(path: String): Int
    private external fun nativeListSoundFontPresets(slot: Int): String
    private external fun nativeEvent(t: Int, ch: Int, a: Int, b: Int)
    private external fun nativeScheduleNoteOff(channel: Int, note: Int, delayFrames: Int)
    private external fun nativeScheduleNoteOn(channel: Int, note: Int, velocity: Int, delayFrames: Int)
    private external fun nativeScheduleNotePair(
        channel: Int, note: Int, velocity: Int, startDelayFrames: Int, releaseFrames: Int
    )
    private external fun nativeAudioFramePosition(): Long
    private external fun nativeTestTone()
    private external fun nativeActivateAudioTrackOutput(): Boolean
    private external fun nativeRenderPcm(output: ShortArray)
    private external fun nativeSampleRate(): Int
    private external fun nativeSetOutputDevice(deviceId: Int): Boolean
    private external fun nativeSetSafeRouting(enabled: Boolean)
    private external fun nativeSuspendOutput(): Boolean
    private external fun nativeResumeOutput(): Boolean
    private external fun nativeActiveOutputDeviceId(): Int
    private external fun nativeRequestedOutputDeviceId(): Int
    private external fun nativeSetBursts(n: Int)
    private external fun nativeSetPad(enabled: Boolean, volume: Float)
    private external fun nativeSetDrumVolume(volume: Float)
    private external fun nativeSetCustomPadVolume(pad: Int, volume: Float)
    private external fun nativeSetEffects(reverb: Float, delay: Float, reverbEnabled: Boolean, delayEnabled: Boolean)
    private external fun nativeSetPadEffects(reverb: Float, delay: Float, reverbEnabled: Boolean, delayEnabled: Boolean)
    private external fun nativeSetToneShaping(cutoff: Float, drive: Float)
    private external fun nativeSetToneEq(low: Float, mid: Float, high: Float)
    private external fun nativeSetMasterCompressor(amount: Float)
    private external fun nativeSetChorus(amount: Float)
    private external fun nativeSetDelayTimeMs(milliseconds: Int)
    private external fun nativeLoadCustomPad(pad: Int, samples: FloatArray, sampleRate: Int): Boolean
    private external fun nativeClearCustomPad(pad: Int)
    private external fun nativeStartRecording(fileDescriptor: Int): Boolean
    private external fun nativeStopRecording(): Long
    private external fun nativeInfo(): String
    private external fun nativeStop()

    fun start(gm: String, kawai: String, outputDeviceId: Int) = nativeInit(gm, kawai, outputDeviceId)
    /** Loads an additional SF2/SF3 pack outside the audio-render callback and returns its slot. */
    fun loadExtraSoundFont(path: String): Int = nativeLoadExtraSoundFont(path)
    /** Returns the actual preset names, banks and programs stored inside a SoundFont. */
    fun listSoundFontPresets(slot: Int): String = nativeListSoundFontPresets(slot)
    fun stop() = nativeStop()
    fun noteOn(ch: Int, key: Int, vel: Int) = nativeEvent(ON, ch, key, vel)
    fun testTone() = nativeTestTone()
    fun activateAudioTrackOutput(): Boolean = nativeActivateAudioTrackOutput()
    fun renderPcm(output: ShortArray) = nativeRenderPcm(output)
    fun sampleRate(): Int = nativeSampleRate()
    fun noteOff(ch: Int, key: Int) = nativeEvent(OFF, ch, key, 0)
    /** Agenda o Note-Off no relógio de frames do motor, sem depender do relógio da UI. */
    fun scheduleNoteOff(ch: Int, key: Int, delayFrames: Int) =
        nativeScheduleNoteOff(ch, key, delayFrames.coerceAtLeast(1))
    fun scheduleNoteOn(ch: Int, key: Int, velocity: Int, delayFrames: Int) =
        nativeScheduleNoteOn(ch, key, velocity.coerceIn(1, 127), delayFrames.coerceAtLeast(0))
    fun scheduleNotePair(ch: Int, key: Int, velocity: Int, startDelayFrames: Int, releaseFrames: Int) =
        nativeScheduleNotePair(ch, key, velocity.coerceIn(1, 127),
            startDelayFrames.coerceAtLeast(0), releaseFrames.coerceAtLeast(1))
    fun audioFramePosition(): Long = nativeAudioFramePosition()
    fun cc(ch: Int, num: Int, value: Int) = nativeEvent(CC, ch, num, value)
    fun bend(ch: Int, value14: Int) = nativeEvent(BEND, ch, value14, 0)
    /** Polyphonic aftertouch (MIDI 0xA0), por nota. */
    fun keyPressure(ch: Int, key: Int, pressure: Int) =
        nativeEvent(KEY_PRESSURE, ch, key.coerceIn(0, 127), pressure.coerceIn(0, 127))
    /** Channel aftertouch (MIDI 0xD0), por canal. */
    fun channelPressure(ch: Int, pressure: Int) =
        nativeEvent(CHANNEL_PRESSURE, ch, pressure.coerceIn(0, 127), 0)
    fun gain(value: Float) = nativeEvent(GAIN, 0, (value * 1000).toInt(), 0)
    fun panic() = nativeEvent(PANIC, 0, 0, 0)
    fun setOutputDevice(deviceId: Int): Boolean = nativeSetOutputDevice(deviceId)
    /** Evita MMAP em rotas USB e usa buffer mínimo maior. */
    fun setSafeRouting(enabled: Boolean) = nativeSetSafeRouting(enabled)
    fun suspendOutput(): Boolean = nativeSuspendOutput()
    fun resumeOutput(): Boolean = nativeResumeOutput()
    fun activeOutputDeviceId(): Int = nativeActiveOutputDeviceId()
    fun requestedOutputDeviceId(): Int = nativeRequestedOutputDeviceId()
    fun setBursts(n: Int) = nativeSetBursts(n)
    fun setPad(enabled: Boolean, volume: Float) = nativeSetPad(enabled, volume.coerceIn(0f, 1f))
    fun setDrumVolume(volume: Float) {
        val level = volume.coerceIn(0f, 1f)
        nativeSetDrumVolume(level)
        nativeEvent(CC, 9, 7, (level * 127f).toInt().coerceIn(0, 127))
    }
    fun setCustomPadVolume(pad: Int, volume: Float) {
        if (pad in 0..15) nativeSetCustomPadVolume(pad, volume.coerceIn(0f, 1f))
    }
    /** Efeitos exclusivos do barramento do teclado. */
    fun setEffects(reverb: Float, delay: Float, reverbEnabled: Boolean, delayEnabled: Boolean) =
        nativeSetEffects(reverb.coerceIn(0f, 1f), delay.coerceIn(0f, 1f), reverbEnabled, delayEnabled)
    /** Efeitos exclusivos do barramento dos pads e bateria. */
    fun setPadEffects(reverb: Float, delay: Float, reverbEnabled: Boolean, delayEnabled: Boolean) =
        nativeSetPadEffects(reverb.coerceIn(0f, 1f), delay.coerceIn(0f, 1f), reverbEnabled, delayEnabled)
    /** Filtro passa-baixa e saturação do barramento melódico. */
    fun setToneShaping(cutoff: Float, drive: Float) =
        nativeSetToneShaping(cutoff.coerceIn(0f, 1f), drive.coerceIn(0f, 1f))
    /** EQ de três bandas; 0,5 é neutro em cada banda. */
    fun setToneEq(low: Float, mid: Float, high: Float) =
        nativeSetToneEq(low.coerceIn(0f, 1f), mid.coerceIn(0f, 1f), high.coerceIn(0f, 1f))
    fun setMasterCompressor(amount: Float) =
        nativeSetMasterCompressor(amount.coerceIn(0f, 1f))
    fun setChorus(amount: Float) = nativeSetChorus(amount.coerceIn(0f, 1f))
    fun setDelayTimeMs(milliseconds: Int) = nativeSetDelayTimeMs(milliseconds.coerceIn(20, 1550))
    fun loadCustomPad(pad: Int, samples: FloatArray, sampleRate: Int): Boolean =
        nativeLoadCustomPad(pad, samples, sampleRate)
    fun playCustomPad(pad: Int, velocity: Int = 100) =
        nativeEvent(PAD_PLAY, pad, velocity.coerceIn(1, 127), 0)
    fun clearCustomPad(pad: Int) = nativeClearCustomPad(pad)
    fun startRecording(fileDescriptor: Int): Boolean = nativeStartRecording(fileDescriptor)
    fun stopRecording(): Long = nativeStopRecording()
    fun info(): String = nativeInfo()

    /** Programas melódicos; canal 10 (índice 9) fica reservado à bateria GM. */
    fun program(sf: Int, prog: Int) {
        for (ch in 0 until 16) if (ch != 9 && ch != 14) nativeEvent(PROG, ch, sf, prog)
    }

    /** Selects a concrete SoundFont bank and preset on every melodic channel. */
    fun programBank(sf: Int, bank: Int, prog: Int) {
        val packedBankAndProgram =
            (bank.coerceIn(0, 16383) shl 7) or prog.coerceIn(0, 127)
        for (ch in 0 until 16) {
            if (ch != 9 && ch != 14) nativeEvent(PROG_BANK, ch, sf, packedBankAndProgram)
        }
    }

    /** Seleciona o banco GM de percussão no canal 10 (índice MIDI 9). */
    fun drumKit(program: Int = 0) = nativeEvent(PROG, 9, 0, program.coerceIn(0, 127))
}