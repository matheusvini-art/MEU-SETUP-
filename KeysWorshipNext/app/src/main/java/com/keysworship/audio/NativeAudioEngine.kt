package com.keysworship.audio

class NativeAudioEngine {
    companion object {
        init {
            System.loadLibrary("keysworship_engine")
        }
    }

    external fun nativeStart(deviceId: Int): Boolean
    external fun nativeStop()
    external fun nativeLoadSoundFont(path: String): Int
    external fun nativeNoteOn(channel: Int, note: Int, velocity: Int)
    external fun nativeNoteOff(channel: Int, note: Int)
    external fun nativeSelectProgram(channel: Int, bank: Int, program: Int)
    external fun nativeControlChange(channel: Int, controller: Int, value: Int)
    external fun nativePitchBend(channel: Int, value: Int)
    external fun nativeKeyPressure(channel: Int, note: Int, value: Int)
    external fun nativeChannelPressure(channel: Int, value: Int)
    external fun nativeAllNotesOff(channel: Int)
    external fun nativeSetEffects(
        reverb: Float,
        chorus: Float,
        delayMix: Float,
        delayMs: Float,
        feedback: Float,
        master: Float
    )
    external fun nativeGetStats(): String

    fun noteOn(note: Int, velocity: Int, channel: Int = 0) =
        nativeNoteOn(channel, note, velocity.coerceIn(1, 127))

    fun noteOff(note: Int, channel: Int = 0) = nativeNoteOff(channel, note)

    fun selectProgram(program: Int, bank: Int = 0, channel: Int = 0) =
        nativeSelectProgram(channel, bank, program.coerceIn(0, 127))

    fun panic() {
        for (channel in 0..15) nativeAllNotesOff(channel)
    }
}
