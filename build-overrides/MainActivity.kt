package com.keysworship

import android.app.Activity
import android.app.AlertDialog
import android.content.ContentValues
import android.media.AudioAttributes
import android.media.MediaScannerConnection
import android.net.Uri
import android.media.AudioDeviceCallback
import android.media.AudioDeviceInfo
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.media.midi.*
import android.os.Bundle
import android.os.Build
import android.os.Environment
import android.os.ParcelFileDescriptor
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.widget.*
import android.provider.MediaStore
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger

class MainActivity : Activity() {
    private val ui = Handler(Looper.getMainLooper())
    private val bg = Color.parseColor("#0E1116")
    private val card = Color.parseColor("#1B222C")
    private val muted = Color.parseColor("#8A94A3")
    private lateinit var dot: View
    private lateinit var status: TextView
    private lateinit var info: TextView
    private lateinit var grid: LinearLayout
    private lateinit var outputButton: TextView
    private lateinit var recordButton: TextView
    private lateinit var keyboardModeButton: TextView
    private lateinit var drumsModeButton: TextView
    private var ready = false
    @Volatile private var drumMode = false
    private var selectedPreset = 1

    private var midi: MidiManager? = null
    private var openDev: MidiDevice? = null
    private var openPort: MidiOutputPort? = null
    private var openId = -1
    private var openingId = -1
    private var openName = "Teclado MIDI"
    private val triedDevices = mutableSetOf<Int>()
    private val midiNotes = AtomicInteger(0)
    private val firstMidiNote = AtomicBoolean(false)
    private var audioManager: AudioManager? = null
    private var audioFocusRequest: AudioFocusRequest? = null
    @Volatile private var selectedOutputDeviceId = -1
    private var outputChoices: List<OutputChoice> = emptyList()
    private var testToken = 0
    private var recordingActive = false
    private var recordingUri: Uri? = null
    private var recordingPath: String? = null

    private data class OutputChoice(val deviceId: Int, val label: String)
    private data class DrumPad(val name: String, val note: Int, val color: Int)
    private val drumPads = listOf(
        DrumPad("BUMBO", 36, 0xFF3D7BFF.toInt()),
        DrumPad("CAIXA", 38, 0xFFFF9F43.toInt()),
        DrumPad("ARO", 37, 0xFFFF9F43.toInt()),
        DrumPad("CLAP", 39, 0xFFFF9F43.toInt()),
        DrumPad("CHIMBAL FECHADO", 42, 0xFF3FD0C0.toInt()),
        DrumPad("CHIMBAL ABERTO", 46, 0xFF3FD0C0.toInt()),
        DrumPad("CRASH", 49, 0xFFB074FF.toInt()),
        DrumPad("RIDE", 51, 0xFFB074FF.toInt()),
        DrumPad("TOM BAIXO", 43, 0xFFFF6FA8.toInt()),
        DrumPad("TOM MÉDIO", 47, 0xFFFF6FA8.toInt()),
        DrumPad("TOM ALTO", 50, 0xFFFF6FA8.toInt()),
        DrumPad("PERCUSSÃO", 54, 0xFF9BD65B.toInt()),
        DrumPad("COWBELL", 56, 0xFF9BD65B.toInt()),
        DrumPad("TAMBORIM", 70, 0xFF9BD65B.toInt()),
        DrumPad("BELL", 53, 0xFF9BD65B.toInt()),
        DrumPad("SHAKER", 82, 0xFF9BD65B.toInt())
    )

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()
    private fun rounded(fill: Int, stroke: Int = 0, strokeW: Int = 0, r: Int = 18) =
        GradientDrawable().apply {
            setColor(fill)
            cornerRadius = dp(r).toFloat()
            if (strokeW > 0) setStroke(dp(strokeW), stroke)
        }

    override fun onCreate(s: Bundle?) {
        super.onCreate(s)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        setVolumeControlStream(AudioManager.STREAM_MUSIC)
        requestMusicAudioFocus()
        outputChoices = queryOutputChoices()
        selectedOutputDeviceId = preferredKeyboardOutputId() ?: -1
        audioManager?.registerAudioDeviceCallback(audioDeviceCallback, ui)
        @Suppress("DEPRECATION")
        window.decorView.systemUiVisibility = View.SYSTEM_UI_FLAG_FULLSCREEN or
            View.SYSTEM_UI_FLAG_HIDE_NAVIGATION or View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY or
            View.SYSTEM_UI_FLAG_LAYOUT_STABLE
        setContentView(buildUi())
        status("Carregando sons...", false)

        Thread {
            val gm = copyAsset("GeneralUser-GS.sf2")
            val kw = copyAsset("KawaiStereoGrand.sf3")
            val ok = NativeSynth.start(gm, kw, selectedOutputDeviceId)
            ui.post {
                if (ok) {
                    ready = true
                    choose(selectedPreset)
                    NativeSynth.drumKit()
                    NativeSynth.gain(0.8f)
                    if (selectedOutputDeviceId > 0) {
                        status("Áudio preparado · tentando ${selectedOutputLabel()}", true)
                    } else {
                        status("Aguardando áudio USB do teclado · celular silenciado", false)
                    }
                    startMidi()
                } else {
                    status("Falha ao iniciar áudio · confira a saída", false)
                    info.text = NativeSynth.info()
                }
            }
        }.start()
        tick()
    }

    private fun requestMusicAudioFocus() {
        audioManager = getSystemService(AUDIO_SERVICE) as AudioManager
        val attributes = AudioAttributes.Builder()
            .setUsage(AudioAttributes.USAGE_MEDIA)
            .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
            .build()
        val request = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN)
            .setAudioAttributes(attributes)
            .setAcceptsDelayedFocusGain(false)
            .setOnAudioFocusChangeListener { change ->
                // Não dispara pânico quando o Android troca a rota de áudio.
            }
            .build()
        audioFocusRequest = request
        audioManager?.requestAudioFocus(request)
    }

    private val audioDeviceCallback = object : AudioDeviceCallback() {
        override fun onAudioDevicesAdded(addedDevices: Array<out AudioDeviceInfo>) {
            ui.post { onAudioDevicesChanged() }
        }

        override fun onAudioDevicesRemoved(removedDevices: Array<out AudioDeviceInfo>) {
            ui.post { onAudioDevicesChanged() }
        }
    }

    private fun queryOutputChoices(): List<OutputChoice> {
        val manager = audioManager ?: (getSystemService(AUDIO_SERVICE) as AudioManager)
        val devices = manager.getDevices(AudioManager.GET_DEVICES_OUTPUTS)
            .filter {
                it.type != AudioDeviceInfo.TYPE_UNKNOWN &&
                it.type != AudioDeviceInfo.TYPE_BUILTIN_SPEAKER &&
                it.type != AudioDeviceInfo.TYPE_BUILTIN_EARPIECE
            }
            .distinctBy { it.id }
            .sortedWith(compareBy<AudioDeviceInfo> {
                when (it.type) {
                    AudioDeviceInfo.TYPE_USB_HEADSET, AudioDeviceInfo.TYPE_USB_DEVICE,
                    AudioDeviceInfo.TYPE_USB_ACCESSORY -> 0
                    AudioDeviceInfo.TYPE_WIRED_HEADSET, AudioDeviceInfo.TYPE_WIRED_HEADPHONES,
                    AudioDeviceInfo.TYPE_LINE_ANALOG, AudioDeviceInfo.TYPE_AUX_LINE -> 1
                    AudioDeviceInfo.TYPE_BLUETOOTH_A2DP, AudioDeviceInfo.TYPE_BLUETOOTH_SCO -> 2
                    else -> 3
                }
            }.thenBy { it.productName.toString() })

        val found = devices.map { device ->
            val product = device.productName.toString().trim()
            val suffix = product.takeIf { it.isNotEmpty() && !it.equals("unknown", true) }
                ?.let { " · $it" } ?: ""
            val isKeyboard = product.contains("SMK", true) ||
                product.contains("M-VAVE", true) || product.contains("M VAVE", true)
            val label = when (device.type) {
                AudioDeviceInfo.TYPE_WIRED_HEADSET -> "Fone do celular (com microfone)$suffix"
                AudioDeviceInfo.TYPE_WIRED_HEADPHONES -> "Fone do celular$suffix"
                AudioDeviceInfo.TYPE_LINE_ANALOG, AudioDeviceInfo.TYPE_AUX_LINE -> "Saída analógica$suffix"
                AudioDeviceInfo.TYPE_USB_HEADSET -> if (isKeyboard) "P10 do teclado$suffix" else "Fone USB$suffix"
                AudioDeviceInfo.TYPE_USB_DEVICE, AudioDeviceInfo.TYPE_USB_ACCESSORY ->
                    if (isKeyboard) "P10 do teclado$suffix" else "Saída de áudio USB$suffix"
                AudioDeviceInfo.TYPE_BLUETOOTH_A2DP, AudioDeviceInfo.TYPE_BLUETOOTH_SCO ->
                    "Fone / caixa Bluetooth$suffix"
                else -> "Saída de áudio$suffix"
            }
            OutputChoice(device.id, label)
        }
        return listOf(OutputChoice(-1, "Aguardar saída externa · celular silenciado")) + found
    }

    private fun preferredKeyboardOutputId(): Int? {
        val keyboard = outputChoices.firstOrNull {
            it.deviceId > 0 && it.label.startsWith("P10 do teclado")
        }
        if (keyboard != null) return keyboard.deviceId
        return outputChoices.firstOrNull {
            it.deviceId > 0 && (
                it.label.startsWith("Saída de áudio USB") ||
                it.label.startsWith("Fone USB")
            )
        }?.deviceId
    }

    private fun selectedOutputLabel(): String =
        if (selectedOutputDeviceId < 0) "Aguardar USB · celular silenciado"
        else outputChoices.firstOrNull { it.deviceId == selectedOutputDeviceId }?.label
            ?: "Saída externa"

    private fun updateOutputButton() {
        if (::outputButton.isInitialized) outputButton.text = selectedOutputLabel()
    }

    private fun onAudioDevicesChanged() {
        outputChoices = queryOutputChoices()
        val selectedStillAvailable = selectedOutputDeviceId < 0 ||
            outputChoices.any { it.deviceId == selectedOutputDeviceId }
        if (!selectedStillAvailable) {
            selectedOutputDeviceId = -1
            if (ready) NativeSynth.setOutputDevice(-1)
            status("Saída USB desconectada · celular silenciado", false)
        } else if (selectedOutputDeviceId < 0) {
            val candidate = preferredKeyboardOutputId()
            if (candidate != null) {
                selectedOutputDeviceId = candidate
                if (ready) NativeSynth.setOutputDevice(candidate)
                status("Saída USB detectada · ${selectedOutputLabel()}", true)
            }
        }
        updateOutputButton()
    }

    private fun showOutputPicker() {
        outputChoices = queryOutputChoices()
        val labels = outputChoices.map { it.label }.toTypedArray()
        AlertDialog.Builder(this)
            .setTitle("Escolher saída (alto-falante do celular desativado)")
            .setItems(labels) { _, which ->
                val choice = outputChoices[which]
                selectedOutputDeviceId = choice.deviceId
                if (ready) NativeSynth.setOutputDevice(choice.deviceId)
                updateOutputButton()
                if (choice.deviceId < 0) {
                    status("Aguardando saída externa · celular silenciado", false)
                } else {
                    status("Tentando saída · ${choice.label}", true)
                }
            }
            .setNegativeButton("Fechar", null)
            .show()
    }

    private fun buildUi(): View {
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setBackgroundColor(bg)
            setPadding(dp(14), dp(14), dp(14), dp(14))
        }
        val left = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        root.addView(left, LinearLayout.LayoutParams(dp(230), LinearLayout.LayoutParams.MATCH_PARENT))
        left.addView(label("KEYS WORSHIP", 20, Color.WHITE, true))
        val row = LinearLayout(this).apply { gravity = Gravity.CENTER_VERTICAL; setPadding(0, dp(10), 0, dp(4)) }
        dot = View(this)
        row.addView(dot, LinearLayout.LayoutParams(dp(14), dp(14)).apply { rightMargin = dp(8) })
        status = label("", 14, Color.WHITE, true)
        row.addView(status)
        left.addView(row)
        info = label("", 11, muted, false)
        left.addView(info)

        left.addView(label("SAÍDA DE ÁUDIO · TOQUE PARA TROCAR", 10, muted, true).apply { setPadding(0, dp(12), 0, dp(4)) })
        outputButton = tile(selectedOutputLabel(), 11)
        outputButton.maxLines = 1
        outputButton.setOnClickListener { showOutputPicker() }
        left.addView(outputButton, LinearLayout.LayoutParams(-1, dp(40)))

        left.addView(label("MODO", 12, muted, true).apply { setPadding(0, dp(14), 0, dp(4)) })
        val modeRow = LinearLayout(this)
        keyboardModeButton = tile("TECLADO", 12)
        drumsModeButton = tile("DRUM PADS", 12)
        keyboardModeButton.setOnClickListener { setMode(false) }
        drumsModeButton.setOnClickListener { setMode(true) }
        modeRow.addView(keyboardModeButton, LinearLayout.LayoutParams(0, dp(42), 1f).apply { rightMargin = dp(4) })
        modeRow.addView(drumsModeButton, LinearLayout.LayoutParams(0, dp(42), 1f).apply { leftMargin = dp(4) })
        left.addView(modeRow)

        left.addView(label("VOLUME", 12, muted, true).apply { setPadding(0, dp(14), 0, 0) })
        left.addView(SeekBar(this).apply {
            max = 100
            progress = 53
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(b: SeekBar?, p: Int, u: Boolean) {
                    if (ready) NativeSynth.gain(p / 100f * 1.5f)
                }
                override fun onStartTrackingTouch(b: SeekBar?) {}
                override fun onStopTrackingTouch(b: SeekBar?) {}
            })
        }, LinearLayout.LayoutParams(-1, dp(48)))

        left.addView(label("LATÊNCIA (BUFFER)", 12, muted, true).apply { setPadding(0, dp(8), 0, dp(4)) })
        val br = LinearLayout(this)
        listOf("Mín" to 1, "Normal" to 2, "Seguro" to 4).forEachIndexed { i, (n, bursts) ->
            val t = tile(n, 13)
            t.setOnClickListener { NativeSynth.setBursts(bursts); markBurst(br, i) }
            br.addView(t, LinearLayout.LayoutParams(0, dp(42), 1f).apply { rightMargin = dp(4) })
        }
        left.addView(br)
        markBurst(br, 0)

        left.addView(View(this), LinearLayout.LayoutParams(-1, 0, 1f))
        recordButton = tile("● GRAVAR WAV", 14)
        updateRecordButton()
        recordButton.setOnClickListener { toggleRecording() }
        left.addView(recordButton, LinearLayout.LayoutParams(-1, dp(48)).apply { bottomMargin = dp(8) })
        val test = tile("TESTAR ÁUDIO", 14)
        test.background = rounded(Color.parseColor("#24543D"))
        test.setOnClickListener { testAudio() }
        left.addView(test, LinearLayout.LayoutParams(-1, dp(48)).apply { bottomMargin = dp(8) })
        val panic = tile("PÂNICO · SILENCIAR", 13)
        panic.background = rounded(Color.parseColor("#5A1F25"))
        panic.setOnClickListener { if (ready) NativeSynth.panic() }
        left.addView(panic, LinearLayout.LayoutParams(-1, dp(48)))

        grid = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        root.addView(grid, LinearLayout.LayoutParams(0, -1, 1f).apply { leftMargin = dp(10) })
        renderGrid()
        setMode(false)
        return root
    }

    private fun renderGrid() {
        if (!::grid.isInitialized) return
        grid.removeAllViews()
        for (r in 0 until 4) {
            val line = LinearLayout(this)
            grid.addView(line, LinearLayout.LayoutParams(-1, 0, 1f))
            for (c in 0 until 4) {
                val idx = r * 4 + c
                val t: TextView
                if (drumMode) {
                    val pad = drumPads[idx]
                    t = tile(pad.name, 15)
                    t.background = rounded(pad.color, Color.WHITE, 1)
                    t.setOnClickListener { if (ready) playDrumPad(pad.note) }
                } else {
                    val preset = Presets.list[idx]
                    t = tile(preset.name, 17)
                    val selected = idx == selectedPreset
                    t.background = if (selected) rounded(preset.color) else rounded(card, preset.color, 2)
                    if (selected) t.setTextColor(bg)
                    t.setOnClickListener { if (ready) choose(idx) }
                }
                line.addView(t, LinearLayout.LayoutParams(0, -1, 1f).apply {
                    setMargins(dp(5), dp(5), dp(5), dp(5))
                })
            }
        }
    }

    private fun setMode(drums: Boolean) {
        drumMode = drums
        if (::keyboardModeButton.isInitialized) {
            keyboardModeButton.background = rounded(if (!drums) Color.parseColor("#3D7BFF") else card, 0, 0, 12)
            drumsModeButton.background = rounded(if (drums) Color.parseColor("#3D7BFF") else card, 0, 0, 12)
        }
        if (ready) {
            NativeSynth.panic()
            if (drums) NativeSynth.drumKit() else choose(selectedPreset)
        }
        renderGrid()
    }

    private fun label(text: String, sp: Int, color: Int, bold: Boolean) = TextView(this).apply {
        this.text = text
        textSize = sp.toFloat()
        setTextColor(color)
        if (bold) typeface = Typeface.DEFAULT_BOLD
    }

    private fun tile(text: String, sp: Int) = TextView(this).apply {
        this.text = text
        textSize = sp.toFloat()
        setTextColor(Color.WHITE)
        typeface = Typeface.DEFAULT_BOLD
        gravity = Gravity.CENTER
        background = rounded(card)
        isClickable = true
    }

    private fun choose(i: Int) {
        selectedPreset = i
        val preset = Presets.list[i]
        NativeSynth.program(preset.sf, preset.prog)
        renderGrid()
    }

    private fun markBurst(row: LinearLayout, selected: Int) {
        for (i in 0 until row.childCount) {
            (row.getChildAt(i) as? TextView)?.background = rounded(
                if (i == selected) Color.parseColor("#3D7BFF") else card, 0, 0, 12
            )
        }
    }

    private fun status(text: String, ok: Boolean) {
        status.text = text
        dot.background = GradientDrawable().apply {
            shape = GradientDrawable.OVAL
            setColor(if (ok) Color.parseColor("#3DDC84") else Color.parseColor("#FF5555"))
        }
    }

    private fun updateRecordButton() {
        if (!::recordButton.isInitialized) return
        recordButton.text = if (recordingActive) "■ PARAR GRAVAÇÃO" else "● GRAVAR WAV"
        recordButton.background = rounded(
            if (recordingActive) Color.parseColor("#7A252B") else Color.parseColor("#24543D")
        )
    }

    private fun toggleRecording() {
        if (recordingActive) stopRecording(true) else startRecording()
    }

    private fun startRecording() {
        if (!ready) {
            status("O áudio ainda não está pronto", false)
            return
        }
        val fileName = "KeysWorship_" +
            SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date()) + ".wav"
        var pendingUri: Uri? = null
        var descriptor: ParcelFileDescriptor? = null
        var detached = false
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                val values = ContentValues().apply {
                    put(MediaStore.MediaColumns.DISPLAY_NAME, fileName)
                    put(MediaStore.MediaColumns.MIME_TYPE, "audio/wav")
                    put(
                        MediaStore.MediaColumns.RELATIVE_PATH,
                        Environment.DIRECTORY_MUSIC + "/KeysWorship"
                    )
                    put(MediaStore.MediaColumns.IS_PENDING, 1)
                }
                pendingUri = contentResolver.insert(
                    MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, values
                ) ?: throw IllegalStateException("Não foi possível criar o arquivo")
                descriptor = contentResolver.openFileDescriptor(pendingUri, "w")
                    ?: throw IllegalStateException("Não foi possível abrir o arquivo")
                recordingPath = null
            } else {
                val base = getExternalFilesDir(Environment.DIRECTORY_MUSIC) ?: filesDir
                val folder = File(base, "KeysWorship")
                if (!folder.exists() && !folder.mkdirs()) {
                    throw IllegalStateException("Não foi possível criar a pasta de gravações")
                }
                val file = File(folder, fileName)
                descriptor = ParcelFileDescriptor.open(
                    file,
                    ParcelFileDescriptor.MODE_CREATE or
                        ParcelFileDescriptor.MODE_TRUNCATE or
                        ParcelFileDescriptor.MODE_READ_WRITE
                )
                recordingPath = file.absolutePath
            }

            val fd = descriptor!!.detachFd()
            detached = true
            if (!NativeSynth.startRecording(fd)) {
                throw IllegalStateException("O gravador de áudio não iniciou")
            }
            recordingUri = pendingUri
            recordingActive = true
            updateRecordButton()
            status("Gravando áudio do instrumento · WAV", true)
            Toast.makeText(this, "Gravação iniciada", Toast.LENGTH_SHORT).show()
        } catch (e: Exception) {
            if (!detached) {
                try { descriptor?.close() } catch (_: Exception) { }
            }
            pendingUri?.let { try { contentResolver.delete(it, null, null) } catch (_: Exception) { } }
            recordingUri = null
            recordingPath = null
            status("Falha ao iniciar gravação: ${e.message ?: "erro"}", false)
        }
    }

    private fun stopRecording(showMessage: Boolean) {
        if (!recordingActive) return
        val droppedSamples = NativeSynth.stopRecording()
        recordingActive = false
        val uri = recordingUri
        val path = recordingPath
        recordingUri = null
        recordingPath = null
        if (uri != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val values = ContentValues().apply {
                put(MediaStore.MediaColumns.IS_PENDING, 0)
            }
            try { contentResolver.update(uri, values, null, null) } catch (_: Exception) { }
        } else if (path != null) {
            MediaScannerConnection.scanFile(this, arrayOf(path), arrayOf("audio/wav"), null)
        }
        updateRecordButton()
        val saveLocation = if (uri != null) {
            "Música/KeysWorship"
        } else {
            "Arquivos do app/KeysWorship"
        }
        status(
            if (droppedSamples > 0) "Gravação salva · alguns samples não couberam no buffer"
            else "Gravação salva · $saveLocation",
            true
        )
        if (showMessage) {
            Toast.makeText(this, "WAV salvo em $saveLocation", Toast.LENGTH_LONG).show()
        }
    }

    private fun testAudio() {
        if (!ready) {
            status("Áudio ainda não está pronto", false)
            return
        }
        val channel = if (drumMode) 9 else 0
        val note = if (drumMode) 36 else 72
        val token = ++testToken
        NativeSynth.noteOn(channel, note, 110)
        ui.postDelayed({ if (token == testToken && ready) NativeSynth.noteOff(channel, note) }, 450)
    }

    private fun playDrumPad(note: Int) {
        NativeSynth.noteOn(9, note, 120)
        ui.postDelayed({ if (ready) NativeSynth.noteOff(9, note) }, 220)
    }

    private fun tick() {
        if (ready) info.text = NativeSynth.info() + " · MIDI: " + midiNotes.get() + " notas"
        ui.postDelayed({ tick() }, 1000)
    }

    private fun copyAsset(name: String): String {
        val out = File(filesDir, name)
        val size = assets.openFd(name).use { it.length }
        if (!out.exists() || out.length() != size) {
            assets.open(name).use { input -> out.outputStream().use { output -> input.copyTo(output, 1 shl 16) } }
        }
        return out.absolutePath
    }

    // MIDI 1.0 parser with running status and USB packets split across callbacks.
    private var runningStatus = -1
    private var pendingStatus = -1
    private var pendingCount = 0
    private val pendingData = IntArray(2)
    private var inSysEx = false

    private val receiver = object : MidiReceiver() {
        override fun onSend(data: ByteArray, offset: Int, count: Int, timestamp: Long) {
            synchronized(this@MainActivity) {
                val end = offset + count
                for (index in offset until end) {
                    val value = data[index].toInt() and 0xFF
                    if (value >= 0xF8) continue
                    if (inSysEx) {
                        if (value == 0xF7) inSysEx = false
                        continue
                    }
                    if (value and 0x80 != 0) {
                        when {
                            value in 0x80..0xEF -> {
                                runningStatus = value
                                pendingStatus = value
                                pendingCount = 0
                            }
                            value == 0xF0 -> {
                                inSysEx = true
                                runningStatus = -1
                                pendingStatus = -1
                                pendingCount = 0
                            }
                            else -> {
                                runningStatus = -1
                                pendingStatus = value
                                pendingCount = 0
                                if (bytesNeeded(value) == 0) pendingStatus = -1
                            }
                        }
                    } else {
                        if (pendingStatus < 0) {
                            if (runningStatus < 0) continue
                            pendingStatus = runningStatus
                            pendingCount = 0
                        }
                        val needed = bytesNeeded(pendingStatus)
                        if (needed <= 0) {
                            pendingStatus = -1
                            continue
                        }
                        if (pendingCount < pendingData.size) pendingData[pendingCount++] = value
                        if (pendingCount >= needed) {
                            dispatchMidi(pendingStatus, pendingData[0], if (needed > 1) pendingData[1] else 0)
                            pendingCount = 0
                            pendingStatus = if (pendingStatus in 0x80..0xEF) runningStatus else -1
                        }
                    }
                }
            }
        }
    }

    private fun bytesNeeded(status: Int): Int = when (status and 0xF0) {
        0x80, 0x90, 0xA0, 0xB0, 0xE0 -> 2
        0xC0, 0xD0 -> 1
        else -> when (status) {
            0xF1, 0xF3 -> 1
            0xF2 -> 2
            else -> 0
        }
    }

    private fun dispatchMidi(statusByte: Int, a: Int, b: Int) {
        if (statusByte !in 0x80..0xEF) return
        val inputChannel = statusByte and 0x0F
        val channel = if (drumMode) 9 else inputChannel
        when (statusByte and 0xF0) {
            0x80 -> NativeSynth.noteOff(channel, a)
            0x90 -> {
                if (b == 0) NativeSynth.noteOff(channel, a) else {
                    NativeSynth.noteOn(channel, a, b)
                    midiNotes.incrementAndGet()
                    if (firstMidiNote.compareAndSet(false, true)) {
                        ui.post { if (openId >= 0) status(openName + " · recebendo notas", true) }
                    }
                }
            }
            0xB0 -> NativeSynth.cc(channel, a, b)
            0xE0 -> NativeSynth.bend(channel, (b shl 7) or a)
        }
    }

    private val midiCallback = object : MidiManager.DeviceCallback() {
        override fun onDeviceAdded(device: MidiDeviceInfo) {
            triedDevices.remove(device.id)
            connectAvailableMidi()
        }

        override fun onDeviceRemoved(device: MidiDeviceInfo) {
            if (device.id == openId) {
                closeMidi()
                firstMidiNote.set(false)
                status("Teclado USB desconectado", false)
                connectAvailableMidi()
            } else {
                triedDevices.remove(device.id)
            }
        }
    }

    private fun startMidi() {
        val manager = getSystemService(MIDI_SERVICE) as? MidiManager
        if (manager == null) {
            status("MIDI não disponível neste Android", false)
            return
        }
        midi = manager
        manager.registerDeviceCallback(midiCallback, ui)
        connectAvailableMidi()
    }

    private fun connectAvailableMidi() {
        if (openId >= 0 || openingId >= 0) return
        val manager = midi ?: return
        val candidates = manager.devices
            .filter { it.outputPortCount > 0 && !triedDevices.contains(it.id) }
            .sortedBy {
                when (it.type) {
                    MidiDeviceInfo.TYPE_USB -> 0
                    MidiDeviceInfo.TYPE_BLUETOOTH -> 1
                    else -> 2
                }
            }
        val next = candidates.firstOrNull()
        if (next == null) {
            status("Conecte o SMK-37 por USB", false)
            return
        }
        openMidi(next)
    }

    private fun openMidi(deviceInfo: MidiDeviceInfo) {
        if (openId >= 0 || openingId >= 0 || deviceInfo.outputPortCount == 0) return
        openingId = deviceInfo.id
        midi?.openDevice(deviceInfo, { device ->
            if (openingId != deviceInfo.id) {
                device?.close()
                return@openDevice
            }
            if (device == null) {
                triedDevices.add(deviceInfo.id)
                openingId = -1
                connectAvailableMidi()
                return@openDevice
            }
            var port: MidiOutputPort? = null
            for (portNumber in 0 until deviceInfo.outputPortCount) {
                port = device.openOutputPort(portNumber)
                if (port != null) break
            }
            if (port == null) {
                device.close()
                triedDevices.add(deviceInfo.id)
                openingId = -1
                connectAvailableMidi()
                return@openDevice
            }
            try {
                port.connect(receiver)
                openDev = device
                openPort = port
                openId = deviceInfo.id
                openingId = -1
                openName = deviceInfo.properties.getString(MidiDeviceInfo.PROPERTY_NAME) ?: "Teclado MIDI"
                status(openName + " conectado · aguardando notas", true)
            } catch (_: Exception) {
                port.close()
                device.close()
                triedDevices.add(deviceInfo.id)
                openingId = -1
                connectAvailableMidi()
            }
        }, ui)
    }

    private fun closeMidi() {
        try {
            openPort?.disconnect(receiver)
            openPort?.close()
            openDev?.close()
        } catch (_: Exception) { }
        openPort = null
        openDev = null
        openId = -1
        openingId = -1
    }

    override fun onDestroy() {
        if (recordingActive) stopRecording(false)
        closeMidi()
        try { midi?.unregisterDeviceCallback(midiCallback) } catch (_: Exception) { }
        try { audioManager?.unregisterAudioDeviceCallback(audioDeviceCallback) } catch (_: Exception) { }
        audioFocusRequest?.let { audioManager?.abandonAudioFocusRequest(it) }
        NativeSynth.stop()
        super.onDestroy()
    }
}