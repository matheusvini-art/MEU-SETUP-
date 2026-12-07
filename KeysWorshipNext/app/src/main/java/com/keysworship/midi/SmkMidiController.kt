package com.keysworship.midi

import android.content.Context
import android.media.midi.MidiDevice
import android.media.midi.MidiDeviceInfo
import android.media.midi.MidiInputPort
import android.media.midi.MidiManager
import android.media.midi.MidiOutputPort
import android.media.midi.MidiReceiver
import android.os.Handler
import android.os.HandlerThread

data class MidiDeviceItem(
    val id: Int,
    val name: String,
    val inputPorts: Int,
    val outputPorts: Int
)

class SmkMidiController(
    context: Context,
    private val onStatus: (String?) -> Unit,
    private val onMidiMessage: (status: Int, data1: Int, data2: Int) -> Unit
) {
    private val manager =
        context.getSystemService(Context.MIDI_SERVICE) as? MidiManager

    private val midiThread = HandlerThread("KeysWorship-MIDI").apply { start() }
    private val midiHandler = Handler(midiThread.looper)
    private val mainHandler = Handler(context.mainLooper)

    private var openedDevice: MidiDevice? = null
    private var deviceInputPort: MidiInputPort? = null
    private val outputPorts = mutableListOf<Pair<MidiOutputPort, MidiReceiver>>()

    fun devices(): List<MidiDeviceItem> =
        manager?.devices?.map { info ->
            MidiDeviceItem(
                id = info.id,
                name = info.properties.getString(MidiDeviceInfo.PROPERTY_NAME)
                    ?: "Controlador MIDI #${info.id}",
                inputPorts = info.inputPortCount,
                outputPorts = info.outputPortCount
            )
        } ?: emptyList()

    fun connect(deviceId: Int) {
        val midiManager = manager
        val info = midiManager?.devices?.firstOrNull { it.id == deviceId }
        if (info == null) {
            onStatus("Dispositivo MIDI não encontrado.")
            return
        }
        disconnect()
        onStatus("Abrindo ${info.properties.getString(MidiDeviceInfo.PROPERTY_NAME) ?: "dispositivo MIDI"}…")

        midiManager.openDevice(info, { device ->
            if (device == null) {
                mainHandler.post { onStatus("O Android não conseguiu abrir o dispositivo MIDI.") }
                return@openDevice
            }
            openedDevice = device

            for (portNumber in 0 until info.outputPortCount) {
                val output = device.openOutputPort(portNumber) ?: continue
                val receiver = object : MidiReceiver() {
                    private val parser = MidiByteParser { status, data1, data2 ->
                        // Dispatch note events on the dedicated MIDI thread, not the UI thread.
                        onMidiMessage(status, data1, data2)
                    }

                    override fun onSend(
                        msg: ByteArray,
                        offset: Int,
                        count: Int,
                        timestamp: Long
                    ) {
                        parser.feed(msg, offset, count)
                    }
                }
                output.connect(receiver)
                outputPorts += output to receiver
            }

            if (info.inputPortCount > 0) {
                deviceInputPort = device.openInputPort(0)
            }

            mainHandler.post {
                onStatus(
                    if (outputPorts.isNotEmpty()) {
                        "MIDI conectado: ${info.properties.getString(MidiDeviceInfo.PROPERTY_NAME) ?: "controlador"}"
                    } else {
                        "Dispositivo aberto, mas sem porta MIDI de saída."
                    }
                )
            }
        }, midiHandler)
    }

    fun sendSysEx(bytes: ByteArray): Boolean {
        val port = deviceInputPort ?: return false
        return try {
            port.send(bytes, 0, bytes.size, System.nanoTime())
            true
        } catch (_: Exception) {
            false
        }
    }

    fun disconnect() {
        outputPorts.forEach { (port, receiver) ->
            runCatching { port.disconnect(receiver) }
            runCatching { port.close() }
        }
        outputPorts.clear()
        runCatching { deviceInputPort?.close() }
        deviceInputPort = null
        runCatching { openedDevice?.close() }
        openedDevice = null
        mainHandler.post { onStatus(null) }
    }

    fun close() {
        disconnect()
        midiThread.quitSafely()
    }
}

private class MidiByteParser(
    private val onMessage: (status: Int, data1: Int, data2: Int) -> Unit
) {
    private var runningStatus = -1
    private var expectedBytes = 0
    private var receivedBytes = 0
    private var firstData = 0

    fun feed(bytes: ByteArray, offset: Int, count: Int) {
        val end = (offset + count).coerceAtMost(bytes.size)
        for (index in offset until end) {
            val value = bytes[index].toInt() and 0xFF
            when {
                value >= 0xF8 -> Unit // Realtime bytes may appear between MIDI data bytes.
                value >= 0xF0 -> {
                    runningStatus = -1
                    expectedBytes = 0
                    receivedBytes = 0
                }
                value >= 0x80 -> {
                    runningStatus = value
                    expectedBytes = when (value and 0xF0) {
                        0xC0, 0xD0 -> 1
                        else -> 2
                    }
                    receivedBytes = 0
                }
                runningStatus >= 0 && expectedBytes > 0 -> {
                    if (receivedBytes == 0) {
                        firstData = value
                        receivedBytes = 1
                    } else {
                        onMessage(runningStatus, firstData, value)
                        receivedBytes = 0
                    }
                    if (expectedBytes == 1 && receivedBytes == 1) {
                        onMessage(runningStatus, firstData, 0)
                        receivedBytes = 0
                    }
                }
            }
        }
    }
}
