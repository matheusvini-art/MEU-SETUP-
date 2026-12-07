package com.keysworship

import android.content.Context
import android.media.AudioDeviceCallback
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.OpenableColumns
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.ActivityResultLauncher
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.BugReport
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.Palette
import androidx.compose.material.icons.filled.Piano
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Divider
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.lifecycleScope
import com.keysworship.audio.NativeAudioEngine
import com.keysworship.instruments.InstrumentCatalog
import com.keysworship.midi.MidiDeviceItem
import com.keysworship.midi.SmkMidiController
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.util.Locale
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors

private data class AudioOutput(
    val id: Int,
    val label: String,
    val type: Int
)

private data class RackEffects(
    val reverb: Float = 0.30f,
    val chorus: Float = 0.12f,
    val delayMix: Float = 0.0f,
    val delayMs: Float = 360f,
    val feedback: Float = 0.25f,
    val master: Float = 0.80f,
    val reverbOn: Boolean = true,
    val chorusOn: Boolean = true,
    val delayOn: Boolean = false
)

private data class MidiLearnBinding(val command: Int, val number: Int) {
    fun label(): String = when (command) {
        0xB0 -> "CC " + number
        0x90 -> "Nota " + number
        0xC0 -> "Programa " + number
        else -> "MIDI " + number
    }
}

private val LearnTargets = listOf(
    "MASTER" to "Volume Master",
    "REVERB" to "Reverb",
    "CHORUS" to "Chorus",
    "DELAY" to "Delay Mix",
    "NEXT" to "Próximo timbre",
    "PREV" to "Timbre anterior",
    "PANIC" to "Panic"
)

private val DefaultPadColors = listOf(
    0xFF5F69D9.toInt(), 0xFF7354C5.toInt(), 0xFF9A4DAB.toInt(), 0xFFBC5C86.toInt(),
    0xFF3C83B8.toInt(), 0xFF3B9D9A.toInt(), 0xFF4D9C69.toInt(), 0xFF8AA344.toInt(),
    0xFFB28B3D.toInt(), 0xFFC47A42.toInt(), 0xFFB95D5D.toInt(), 0xFF8F678B.toInt(),
    0xFF3E6F9F.toInt(), 0xFF5867A8.toInt(), 0xFF667C89.toInt(), 0xFF7D8797.toInt()
)

class MainActivity : ComponentActivity() {
    private val mainHandler = Handler(Looper.getMainLooper())
    private val outputExecutor: ExecutorService = Executors.newSingleThreadExecutor { runnable -> Thread(runnable, "SMK37Pro-OutputRoute") }
    private lateinit var audioManager: AudioManager
    private lateinit var audioEngine: NativeAudioEngine
    private lateinit var midiController: SmkMidiController
    private lateinit var soundFontPicker: ActivityResultLauncher<Array<String>>

    private val midiDevicesState = mutableStateOf<List<MidiDeviceItem>>(emptyList())
    private val midiStatusState = mutableStateOf<String?>(null)
    private val audioOutputsState = mutableStateOf<List<AudioOutput>>(emptyList())
    private val selectedOutputIdState = mutableIntStateOf(-1)
    private val soundFontNameState = mutableStateOf<String?>(null)
    private val operationState = mutableStateOf("Preparando motor de áudio…")
    private val diagnosticState = mutableStateOf<List<String>>(emptyList())
    private val selectedProgramState = mutableIntStateOf(0)
    private val rackEffectsState = mutableStateOf(RackEffects())
    private val midiLearningTargetState = mutableStateOf<String?>(null)
    private val midiBindingsState = mutableStateOf<Map<String, MidiLearnBinding>>(emptyMap())
    private val lastLearnedValues = mutableMapOf<String, Int>()
    private val rgbSelectedColorState = mutableIntStateOf(0xFF43D9C4.toInt())
    private val rgbModeState = mutableStateOf("ESTÁTICO")
    private val rgbPadColorsState = mutableStateOf(DefaultPadColors)
    private var automaticRouting = true

    private val audioDeviceCallback = object : AudioDeviceCallback() {
        override fun onAudioDevicesAdded(addedDevices: Array<out AudioDeviceInfo>) {
            mainHandler.post { refreshAudioOutputs(preferUsb = true) }
        }

        override fun onAudioDevicesRemoved(removedDevices: Array<out AudioDeviceInfo>) {
            mainHandler.post { refreshAudioOutputs(preferUsb = true) }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        audioEngine = NativeAudioEngine()
        audioManager = getSystemService(Context.AUDIO_SERVICE) as AudioManager
        restoreCompanionSettings()

        outputExecutor.execute {
            val started = runCatching { audioEngine.nativeStart(-1) }.getOrDefault(false)
            if (started) {
                val preferences = getSharedPreferences("smk37pro_settings", MODE_PRIVATE)
                val savedName = preferences.getString("active_soundfont", null)
                val soundFontDirectory = File(filesDir, "soundfonts").apply { mkdirs() }
                val savedFont = savedName?.let { File(soundFontDirectory, it) }
                val fontToLoad = if (savedFont?.isFile == true) {
                    savedFont
                } else {
                    runCatching {
                        val bundledFont = File(soundFontDirectory, "GeneralUser-GS.sf2")
                        if (!bundledFont.isFile) {
                            assets.open("GeneralUser-GS.sf2").use { input ->
                                bundledFont.outputStream().use { output -> input.copyTo(output) }
                            }
                        }
                        bundledFont
                    }.onFailure { error ->
                        log("Banco de timbres integrado indisponível: ${error.message}")
                    }.getOrNull()
                }

                if (fontToLoad?.isFile == true) {
                    val loaded = runCatching {
                        audioEngine.nativeLoadSoundFont(fontToLoad.absolutePath) >= 0
                    }.getOrDefault(false)
                    if (loaded) {
                        preferences.edit().putString("active_soundfont", fontToLoad.name).apply()
                        mainHandler.post {
                            soundFontNameState.value = fontToLoad.name
                            audioEngine.selectProgram(selectedProgramState.intValue)
                            operationState.value = if (savedFont?.isFile == true) {
                                "SoundFont restaurado: ${fontToLoad.name}"
                            } else {
                                "Banco integrado GeneralUser GS carregado."
                            }
                        }
                    } else {
                        log("FluidSynth não conseguiu carregar: ${fontToLoad.name}")
                    }
                }
            }
            log(if (started) "Motor FluidSynth + Oboe iniciado." else "Falha ao iniciar o motor de áudio.")
        }

        midiController = SmkMidiController(
            context = this,
            onStatus = { status ->
                midiStatusState.value = status
                log(status ?: "Conexão MIDI encerrada.")
            },
            onMidiMessage = { status, data1, data2 ->
                handleMidiMessage(status, data1, data2)
            }
        )

        soundFontPicker = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
            if (uri != null) importSoundFont(uri)
        }

        audioManager.registerAudioDeviceCallback(audioDeviceCallback, mainHandler)
        refreshMidiDevices()
        refreshAudioOutputs(preferUsb = true)

        setContent {
            val colors = darkColorScheme(
                primary = Color(0xFF9385FF),
                secondary = Color(0xFF43D9C4),
                background = Color(0xFF0B0D12),
                surface = Color(0xFF171A23),
                surfaceVariant = Color(0xFF222633)
            )
            MaterialTheme(colorScheme = colors) {
                SMK37ProApp(
                    midiDevices = midiDevicesState.value,
                    midiStatus = midiStatusState.value,
                    audioOutputs = audioOutputsState.value,
                    selectedOutputId = selectedOutputIdState.intValue,
                    soundFontName = soundFontNameState.value,
                    operationStatus = operationState.value,
                    diagnostics = diagnosticState.value,
                    selectedProgram = selectedProgramState.intValue,
                    rackEffects = rackEffectsState.value,
                    midiLearningTarget = midiLearningTargetState.value,
                    midiBindings = midiBindingsState.value,
                    rgbSelectedColor = rgbSelectedColorState.intValue,
                    rgbMode = rgbModeState.value,
                    rgbPadColors = rgbPadColorsState.value,
                    onConnectMidi = { midiController.connect(it) },
                    onRefreshMidi = { refreshMidiDevices() },
                    onChooseOutput = { selectAudioOutput(it) },
                    onImportSoundFont = { soundFontPicker.launch(arrayOf("*/*")) },
                    onSelectProgram = { program -> selectInstrument(program) },
                    onNoteOn = { note, velocity, channel -> audioEngine.noteOn(note, velocity, channel) },
                    onNoteOff = { note, channel -> audioEngine.noteOff(note, channel) },
                    onEffectsChanged = { reverb, chorus, delayMix, delayMs, feedback, master ->
                        audioEngine.nativeSetEffects(reverb, chorus, delayMix, delayMs, feedback, master)
                    },
                    onRackEffectsChanged = { updateRackEffects(it) },
                    onStartMidiLearn = { midiLearningTargetState.value = it; log("MIDI Learn: mova o controle físico associado a " + it) },
                    onCancelMidiLearn = { midiLearningTargetState.value = null },
                    onClearMidiBinding = { clearMidiBinding(it) },
                    onRgbModeChanged = { mode ->
                        rgbModeState.value = mode
                        getSharedPreferences("smk37pro_settings", MODE_PRIVATE).edit().putString("rgb_mode", mode).apply()
                    },
                    onRgbColorChanged = { color ->
                        rgbSelectedColorState.intValue = color
                        getSharedPreferences("smk37pro_settings", MODE_PRIVATE).edit().putInt("rgb_selected_color", color).apply()
                    },
                    onRgbPadColorsChanged = { savePadColors(it) },
                    onSendPadColor = { pad, color -> midiController.sendPadColor(pad, color) },
                    onPanic = { audioEngine.panic(); log("PANIC: notas liberadas em todos os canais.") },
                    onRefreshDiagnostics = { refreshDiagnostics() }
                )
            }
        }

        refreshDiagnostics()
    }

    override fun onResume() {
        super.onResume()
        refreshMidiDevices()
        refreshAudioOutputs(preferUsb = true)
    }

    override fun onDestroy() {
        runCatching { audioManager.unregisterAudioDeviceCallback(audioDeviceCallback) }
        runCatching { midiController.close() }
        outputExecutor.execute {
            runCatching { audioEngine.nativeStop() }
            log("Aplicativo encerrado; stream nativo liberado.")
            outputExecutor.shutdown()
        }
        super.onDestroy()
    }

    private fun log(message: String) {
        val time = java.text.SimpleDateFormat("HH:mm:ss.SSS", Locale.getDefault()).format(java.util.Date())
        val line = "$time  $message"
        mainHandler.post {
            diagnosticState.value = (diagnosticState.value + line).takeLast(250)
        }
        android.util.Log.i("SMK37ProNext", message)
    }

    private fun refreshMidiDevices() {
        midiDevicesState.value = midiController.devices()
        log("Busca MIDI: ${midiDevicesState.value.size} dispositivo(s) enumerado(s).")
    }

    private fun refreshAudioOutputs(preferUsb: Boolean) {
        val allowed = setOf(
            AudioDeviceInfo.TYPE_BUILTIN_SPEAKER,
            AudioDeviceInfo.TYPE_WIRED_HEADPHONES,
            AudioDeviceInfo.TYPE_WIRED_HEADSET,
            AudioDeviceInfo.TYPE_USB_DEVICE,
            AudioDeviceInfo.TYPE_USB_HEADSET,
            AudioDeviceInfo.TYPE_BLUETOOTH_A2DP
        )
        val realDevices = audioManager.getDevices(AudioManager.GET_DEVICES_OUTPUTS)
            .filter { it.type in allowed }
            .map { device ->
                val product = device.productName?.toString().orEmpty()
                val usb = device.type == AudioDeviceInfo.TYPE_USB_DEVICE ||
                    device.type == AudioDeviceInfo.TYPE_USB_HEADSET
                val label = when {
                    usb && product.contains("SMK", ignoreCase = true) ->
                        "SMK-37 Pro • áudio USB / P2"
                    usb -> "Áudio USB • ${product.ifBlank { "dispositivo USB" }}"
                    device.type == AudioDeviceInfo.TYPE_BUILTIN_SPEAKER -> "Alto-falante do aparelho"
                    device.type == AudioDeviceInfo.TYPE_WIRED_HEADPHONES ||
                        device.type == AudioDeviceInfo.TYPE_WIRED_HEADSET -> "Fone com fio"
                    else -> "Bluetooth • ${product.ifBlank { "dispositivo" }}"
                }
                AudioOutput(device.id, label, device.type)
            }

        audioOutputsState.value = listOf(AudioOutput(-1, "Automático • Android", -1)) + realDevices
        val usb = realDevices.firstOrNull {
            it.type == AudioDeviceInfo.TYPE_USB_DEVICE ||
                it.type == AudioDeviceInfo.TYPE_USB_HEADSET
        }
        val stillAvailable = realDevices.any { it.id == selectedOutputIdState.intValue }

        val target = when {
            automaticRouting && preferUsb -> usb?.id ?: -1
            selectedOutputIdState.intValue >= 0 && !stillAvailable -> -1
            else -> selectedOutputIdState.intValue
        }

        if (target != selectedOutputIdState.intValue) {
            selectedOutputIdState.intValue = target
            outputExecutor.execute {
                val ok = runCatching { audioEngine.nativeStart(target) }.getOrDefault(false)
                log(
                    if (ok && target >= 0) "Rota de áudio solicitada: ${audioOutputsState.value.firstOrNull { it.id == target }?.label}."
                    else if (ok) "Rota automática do Android solicitada."
                    else "Falha ao abrir a rota de áudio solicitada (ID $target)."
                )
            }
        }
    }

    private fun selectAudioOutput(deviceId: Int) {
        automaticRouting = deviceId == -1
        selectedOutputIdState.intValue = deviceId
        val label = audioOutputsState.value.firstOrNull { it.id == deviceId }?.label ?: "dispositivo"
        operationState.value = "Solicitando saída: $label"
        outputExecutor.execute {
            val ok = runCatching { audioEngine.nativeStart(deviceId) }.getOrDefault(false)
            val result = if (ok) "Saída solicitada: $label" else "Falha ao abrir: $label"
            mainHandler.post { operationState.value = result }
            log(result)
        }
    }

    private fun handleMidiMessage(status: Int, data1: Int, data2: Int) {
        val channel = status and 0x0F
        val command = status and 0xF0

        val learning = midiLearningTargetState.value
        if (learning != null && command in setOf(0xB0, 0x90, 0xC0)) {
            val binding = MidiLearnBinding(command, data1)
            midiBindingsState.value = midiBindingsState.value + (learning to binding)
            getSharedPreferences("smk37pro_settings", MODE_PRIVATE).edit()
                .putString("midi_binding_" + learning, command.toString() + ":" + data1).apply()
            midiLearningTargetState.value = null
            log("MIDI Learn associado: " + learning + " ← " + binding.label())
            return
        }

        val learned = midiBindingsState.value.entries.firstOrNull { (_, binding) ->
            binding.number == data1 && (binding.command == command || (binding.command == 0x90 && command == 0x80))
        }
        if (learned != null) {
            val value = when (command) {
                0x80 -> 0
                0x90 -> data2
                0xC0 -> 127
                else -> data2
            }
            applyLearnedControl(learned.key, value, command)
            if (command == 0x80 || command == 0x90 || command == 0xC0) return
        }

        // No modo reativo, Note-On de pad físico do canal 10 acende o LED correspondente.
        if (command == 0x90 && data2 > 0 && channel == 9 && data1 in 36..51 && rgbModeState.value == "REATIVO") {
            val pad = data1 - 36
            midiController.sendPadColor(pad, rgbSelectedColorState.intValue)
            mainHandler.postDelayed({ midiController.sendPadColor(pad, rgbPadColorsState.value[pad]) }, 650L)
        }

        when (command) {
            0x80 -> audioEngine.noteOff(data1, channel)
            0x90 -> if (data2 == 0) audioEngine.noteOff(data1, channel) else audioEngine.noteOn(data1, data2, channel)
            0xA0 -> audioEngine.nativeKeyPressure(channel, data1, data2)
            0xB0 -> audioEngine.nativeControlChange(channel, data1, data2)
            0xC0 -> if (data1 in 0..126) {
                selectedProgramState.intValue = data1
                getSharedPreferences("smk37pro_settings", MODE_PRIVATE).edit().putInt("selected_program", data1).apply()
                audioEngine.nativeSelectProgram(channel, 0, data1)
            }
            0xD0 -> audioEngine.nativeChannelPressure(channel, data1)
            0xE0 -> audioEngine.nativePitchBend(channel, data1 or (data2 shl 7))
        }
    }

    private fun restoreCompanionSettings() {
        val prefs = getSharedPreferences("smk37pro_settings", MODE_PRIVATE)
        selectedProgramState.intValue = prefs.getInt("selected_program", 0).coerceIn(0, 126)
        rgbSelectedColorState.intValue = prefs.getInt("rgb_selected_color", 0xFF43D9C4.toInt())
        rgbModeState.value = prefs.getString("rgb_mode", "ESTÁTICO") ?: "ESTÁTICO"
        rgbPadColorsState.value = List(16) { index -> prefs.getInt("rgb_pad_color_" + index, DefaultPadColors[index]) }
        midiBindingsState.value = LearnTargets.mapNotNull { pair ->
            val raw = prefs.getString("midi_binding_" + pair.first, null) ?: return@mapNotNull null
            val pieces = raw.split(":")
            val command = pieces.getOrNull(0)?.toIntOrNull() ?: return@mapNotNull null
            val number = pieces.getOrNull(1)?.toIntOrNull() ?: return@mapNotNull null
            pair.first to MidiLearnBinding(command, number)
        }.toMap()
    }

    private fun selectInstrument(program: Int) {
        val safe = program.coerceIn(0, 126)
        selectedProgramState.intValue = safe
        audioEngine.selectProgram(safe)
        getSharedPreferences("smk37pro_settings", MODE_PRIVATE).edit().putInt("selected_program", safe).apply()
    }

    private fun updateRackEffects(settings: RackEffects) {
        rackEffectsState.value = settings
        audioEngine.nativeSetEffects(
            if (settings.reverbOn) settings.reverb else 0f,
            if (settings.chorusOn) settings.chorus else 0f,
            if (settings.delayOn) settings.delayMix else 0f,
            settings.delayMs,
            settings.feedback,
            settings.master
        )
    }

    private fun applyLearnedControl(target: String, value: Int, command: Int) {
        val safe = value.coerceIn(0, 127)
        val normalized = safe / 127f
        val previous = lastLearnedValues[target] ?: 0
        lastLearnedValues[target] = safe
        val pressed = if (command == 0x90 || command == 0xC0) safe > 0 else safe >= 64 && previous < 64
        when (target) {
            "MASTER" -> updateRackEffects(rackEffectsState.value.copy(master = normalized))
            "REVERB" -> updateRackEffects(rackEffectsState.value.copy(reverb = normalized, reverbOn = safe > 0))
            "CHORUS" -> updateRackEffects(rackEffectsState.value.copy(chorus = normalized, chorusOn = safe > 0))
            "DELAY" -> updateRackEffects(rackEffectsState.value.copy(delayMix = normalized, delayOn = safe > 0))
            "NEXT" -> if (pressed) selectInstrument((selectedProgramState.intValue + 1) % 127)
            "PREV" -> if (pressed) selectInstrument((selectedProgramState.intValue + 126) % 127)
            "PANIC" -> if (pressed) audioEngine.panic()
        }
    }

    private fun clearMidiBinding(target: String) {
        midiBindingsState.value = midiBindingsState.value - target
        getSharedPreferences("smk37pro_settings", MODE_PRIVATE).edit().remove("midi_binding_" + target).apply()
    }

    private fun savePadColors(colors: List<Int>) {
        val safe = colors.take(16).toMutableList()
        while (safe.size < 16) safe.add(DefaultPadColors[safe.size])
        rgbPadColorsState.value = safe
        val editor = getSharedPreferences("smk37pro_settings", MODE_PRIVATE).edit()
        safe.forEachIndexed { index, color -> editor.putInt("rgb_pad_color_" + index, color) }
        editor.apply()
    }

    private fun importSoundFont(uri: Uri) {
        operationState.value = "Importando SoundFont SF2…"
        lifecycleScope.launch {
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    val displayName = contentResolver.query(
                        uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null
                    )?.use { cursor ->
                        if (cursor.moveToFirst()) cursor.getString(0) else null
                    } ?: "soundfont.sf2"

                    require(displayName.lowercase(Locale.ROOT).endsWith(".sf2")) {
                        "Nesta compilação, importe arquivos SoundFont SF2."
                    }

                    val directory = File(filesDir, "soundfonts").apply { mkdirs() }
                    val safeName = displayName.replace(Regex("[^A-Za-z0-9._-]"), "_")
                    val destination = File(directory, safeName)
                    contentResolver.openInputStream(uri).use { input ->
                        requireNotNull(input) { "Não foi possível abrir o arquivo selecionado." }
                        destination.outputStream().use { output -> input.copyTo(output) }
                    }
                    val id = audioEngine.nativeLoadSoundFont(destination.absolutePath)
                    require(id >= 0) { "FluidSynth não conseguiu carregar esse arquivo SF2." }
                    destination.name
                }
            }

            result.onSuccess { name ->
                soundFontNameState.value = name
                getSharedPreferences("smk37pro_settings", MODE_PRIVATE).edit()
                    .putString("active_soundfont", name)
                    .apply()
                selectedProgramState.intValue = 0
                audioEngine.selectProgram(0)
                getSharedPreferences("smk37pro_settings", MODE_PRIVATE).edit().putInt("selected_program", 0).apply()
                operationState.value = "SoundFont carregado: $name"
                log(operationState.value)
            }.onFailure { error ->
                operationState.value = error.message ?: "Falha ao importar SoundFont."
                log(operationState.value)
            }
        }
    }

    private fun refreshDiagnostics() {
        val native = runCatching { audioEngine.nativeGetStats() }
            .getOrElse { "Erro ao consultar motor: ${it.message}" }
        val lines = listOf(
            "Estado do app: ${operationState.value}",
            "MIDI: ${midiStatusState.value ?: "não conectado"}",
            "SoundFont: ${soundFontNameState.value ?: "nenhum carregado"}",
            "Saída solicitada: ${audioOutputsState.value.firstOrNull { it.id == selectedOutputIdState.intValue }?.label ?: "automática"}",
            "Motor nativo: $native"
        )
        diagnosticState.value = (diagnosticState.value + lines).takeLast(250)
        log("Diagnóstico atualizado.")
    }
}

@Composable
private fun SMK37ProApp(
    midiDevices: List<MidiDeviceItem>,
    midiStatus: String?,
    audioOutputs: List<AudioOutput>,
    selectedOutputId: Int,
    soundFontName: String?,
    operationStatus: String,
    diagnostics: List<String>,
    selectedProgram: Int,
    rackEffects: RackEffects,
    midiLearningTarget: String?,
    midiBindings: Map<String, MidiLearnBinding>,
    rgbSelectedColor: Int,
    rgbMode: String,
    rgbPadColors: List<Int>,
    onConnectMidi: (Int) -> Unit,
    onRefreshMidi: () -> Unit,
    onChooseOutput: (Int) -> Unit,
    onImportSoundFont: () -> Unit,
    onSelectProgram: (Int) -> Unit,
    onNoteOn: (Int, Int, Int) -> Unit,
    onNoteOff: (Int, Int) -> Unit,
    onEffectsChanged: (Float, Float, Float, Float, Float, Float) -> Unit,
    onRackEffectsChanged: (RackEffects) -> Unit,
    onStartMidiLearn: (String) -> Unit,
    onCancelMidiLearn: () -> Unit,
    onClearMidiBinding: (String) -> Unit,
    onRgbModeChanged: (String) -> Unit,
    onRgbColorChanged: (Int) -> Unit,
    onRgbPadColorsChanged: (List<Int>) -> Unit,
    onSendPadColor: (Int, Int) -> Unit,
    onPanic: () -> Unit,
    onRefreshDiagnostics: () -> Unit
) {
    var selectedTab by rememberSaveable { mutableStateOf("TOCAR") }
    Surface(modifier = Modifier.fillMaxSize(), color = Color(0xFF0B0D12)) {
        Column {
            AppHeader(
                midiStatus = midiStatus,
                soundFontName = soundFontName,
                operationStatus = operationStatus
            )
            Box(modifier = Modifier.weight(1f)) {
                when (selectedTab) {
                    "TOCAR" -> PlayScreen(
                        audioOutputs = audioOutputs,
                        selectedOutputId = selectedOutputId,
                        onChooseOutput = onChooseOutput,
                        midiDevices = midiDevices,
                        midiStatus = midiStatus,
                        onConnectMidi = onConnectMidi,
                        onRefreshMidi = onRefreshMidi,
                        onNoteOn = onNoteOn,
                        onNoteOff = onNoteOff,
                        onPanic = onPanic
                    )
                    "TIMBRES" -> TimbreLibraryScreen(
                        soundFontName = soundFontName,
                        selectedProgram = selectedProgram,
                        onImportSoundFont = onImportSoundFont,
                        onSelectProgram = onSelectProgram
                    )
                    "EFEITOS" -> FxRackScreen(rackEffects, onRackEffectsChanged)
                    "CONTROLES" -> MidiControlsScreen(
                        midiStatus = midiStatus,
                        learningTarget = midiLearningTarget,
                        bindings = midiBindings,
                        onStartLearn = onStartMidiLearn,
                        onCancelLearn = onCancelMidiLearn,
                        onClearBinding = onClearMidiBinding
                    )
                    "RGB" -> RgbControlScreen(
                        selectedColorArgb = rgbSelectedColor,
                        padColors = rgbPadColors,
                        animationMode = rgbMode,
                        midiConnected = midiStatus != null,
                        onModeChanged = onRgbModeChanged,
                        onColorChanged = onRgbColorChanged,
                        onPadColorsChanged = onRgbPadColorsChanged,
                        onSendPadColor = onSendPadColor
                    )
                    else -> DiagnosticsScreen(
                        diagnostics = diagnostics,
                        onRefresh = onRefreshDiagnostics
                    )
                }
            }
            NavigationBar(containerColor = Color(0xFF11141C)) {
                val destinations = listOf(
                    Triple("TOCAR", Icons.Default.Piano, "Tocar"),
                    Triple("TIMBRES", Icons.Default.MusicNote, "Timbres"),
                    Triple("EFEITOS", Icons.Default.GraphicEq, "Mixer + FX"),
                    Triple("CONTROLES", Icons.Default.Tune, "Controles"),
                    Triple("RGB", Icons.Default.Palette, "RGB"),
                    Triple("DIAG", Icons.Default.BugReport, "Diagnóstico")
                )
                destinations.forEach { (key, icon, label) ->
                    NavigationBarItem(
                        selected = selectedTab == key || (key == "DIAG" && selectedTab == "DIAGNÓSTICO"),
                        onClick = { selectedTab = if (key == "DIAG") "DIAGNÓSTICO" else key },
                        icon = { androidx.compose.material3.Icon(icon, contentDescription = label) },
                        label = { Text(label, fontSize = 9.sp, maxLines = 1) }
                    )
                }
            }
        }
    }
}

@Composable
private fun AppHeader(
    midiStatus: String?,
    soundFontName: String?,
    operationStatus: String
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(Color(0xFF11141C))
            .padding(horizontal = 18.dp, vertical = 14.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(modifier = Modifier.weight(1f)) {
                Text("SMK 37 PRO", color = Color.White, fontWeight = FontWeight.Black, fontSize = 20.sp)
                Text("USB MIDI WORKSTATION", color = Color(0xFF9EA5B8), fontSize = 10.sp, letterSpacing = 2.sp)
            }
            Surface(color = Color(0xFF27243E), shape = RoundedCornerShape(20.dp)) {
                Text("LIVE", color = Color(0xFFB5A9FF), fontSize = 11.sp, fontWeight = FontWeight.Bold,
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp))
            }
        }
        Spacer(Modifier.height(10.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            StatusChip("MIDI", if (midiStatus != null) "CONECTADO" else "AGUARDANDO",
                if (midiStatus != null) Color(0xFF43D9C4) else Color(0xFFFFC266))
            StatusChip("SOUNDFONT", if (soundFontName != null) "CARREGADO" else "IMPORTAR SF2",
                if (soundFontName != null) Color(0xFF43D9C4) else Color(0xFFFFC266))
        }
        Text(operationStatus, color = Color(0xFF8F97AA), fontSize = 10.sp,
            modifier = Modifier.padding(top = 6.dp), maxLines = 1)
    }
}

@Composable
private fun StatusChip(label: String, value: String, color: Color) {
    Surface(color = color.copy(alpha = 0.12f), shape = RoundedCornerShape(12.dp)) {
        Row(
            modifier = Modifier.padding(horizontal = 9.dp, vertical = 5.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(5.dp)
        ) {
            Box(Modifier.size(6.dp).background(color, RoundedCornerShape(50)))
            Text("$label · $value", color = color, fontSize = 9.sp, fontWeight = FontWeight.Bold)
        }
    }
}

@Composable
private fun PageTitle(title: String, subtitle: String) {
    Column(modifier = Modifier.padding(bottom = 12.dp)) {
        Text(title, color = Color.White, fontWeight = FontWeight.Bold, fontSize = 20.sp)
        Text(subtitle, color = Color(0xFF9EA5B8), fontSize = 12.sp)
    }
}

@Composable
private fun PlayScreen(
    audioOutputs: List<AudioOutput>,
    selectedOutputId: Int,
    onChooseOutput: (Int) -> Unit,
    midiDevices: List<MidiDeviceItem>,
    midiStatus: String?,
    onConnectMidi: (Int) -> Unit,
    onRefreshMidi: () -> Unit,
    onNoteOn: (Int, Int, Int) -> Unit,
    onNoteOff: (Int, Int) -> Unit,
    onPanic: () -> Unit
) {
    Column(
        modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(modifier = Modifier.weight(1f)) {
                PageTitle("PALCO", "Controlador externo + teclado virtual")
            }
            OutlinedButton(onClick = onPanic) { Text("PANIC") }
        }
        Card(colors = CardDefaults.cardColors(containerColor = Color(0xFF171A23))) {
            Column(Modifier.padding(14.dp)) {
                Text("CONTROLADOR MIDI USB", color = Color.White, fontWeight = FontWeight.Bold, fontSize = 12.sp)
                Text(midiStatus ?: "Nenhum controlador conectado", color = Color(0xFF9EA5B8), fontSize = 11.sp)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick = onRefreshMidi) { Text("BUSCAR") }
                    var deviceMenu by remember { mutableStateOf(false) }
                    Box {
                        Button(onClick = { deviceMenu = true }, enabled = midiDevices.isNotEmpty()) {
                            Text("CONECTAR SMK")
                        }
                        DropdownMenu(expanded = deviceMenu, onDismissRequest = { deviceMenu = false }) {
                            midiDevices.forEach { device ->
                                DropdownMenuItem(
                                    text = { Text(device.name) },
                                    onClick = { deviceMenu = false; onConnectMidi(device.id) }
                                )
                            }
                        }
                    }
                }
            }
        }
        Card(colors = CardDefaults.cardColors(containerColor = Color(0xFF171A23))) {
            Column(Modifier.padding(14.dp)) {
                Text("SAÍDA DE ÁUDIO", color = Color.White, fontWeight = FontWeight.Bold, fontSize = 12.sp)
                Text(
                    audioOutputs.firstOrNull { it.id == selectedOutputId }?.label ?: "Automático • Android",
                    color = Color(0xFF9EA5B8), fontSize = 11.sp
                )
                var outputMenu by remember { mutableStateOf(false) }
                Box {
                    OutlinedButton(onClick = { outputMenu = true }) { Text("SELECIONAR SAÍDA") }
                    DropdownMenu(expanded = outputMenu, onDismissRequest = { outputMenu = false }) {
                        audioOutputs.forEach { output ->
                            DropdownMenuItem(
                                text = { Text(output.label) },
                                onClick = { outputMenu = false; onChooseOutput(output.id) }
                            )
                        }
                    }
                }
            }
        }
        Card(colors = CardDefaults.cardColors(containerColor = Color(0xFF171A23))) {
            Column(Modifier.padding(14.dp)) {
                Text("TECLADO VIRTUAL", color = Color.White, fontWeight = FontWeight.Bold, fontSize = 12.sp)
                Text("Use para testar o motor sem o controlador conectado.", color = Color(0xFF9EA5B8), fontSize = 11.sp)
                Spacer(Modifier.height(10.dp))
                LazyRow(horizontalArrangement = Arrangement.spacedBy(3.dp)) {
                    items(37) { index ->
                        val note = 48 + index
                        PianoKey(
                            note = note,
                            onDown = { onNoteOn(note, 100, 0) },
                            onUp = { onNoteOff(note, 0) }
                        )
                    }
                }
            }
        }
        Card(colors = CardDefaults.cardColors(containerColor = Color(0xFF171A23))) {
            Column(Modifier.padding(14.dp)) {
                Text("16 PADS", color = Color.White, fontWeight = FontWeight.Bold, fontSize = 12.sp)
                Text("Pads virtuais no canal 10 (MIDI canal 9 internamente).", color = Color(0xFF9EA5B8), fontSize = 11.sp)
                Spacer(Modifier.height(10.dp))
                for (row in 0 until 4) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        for (column in 0 until 4) {
                            val pad = row * 4 + column
                            val note = 36 + pad
                            val padColors = listOf(
                                Color(0xFF5F69D9), Color(0xFF7354C5), Color(0xFF9A4DAB), Color(0xFFBC5C86),
                                Color(0xFF3C83B8), Color(0xFF3B9D9A), Color(0xFF4D9C69), Color(0xFF8AA344),
                                Color(0xFFB28B3D), Color(0xFFC47A42), Color(0xFFB95D5D), Color(0xFF8F678B),
                                Color(0xFF3E6F9F), Color(0xFF5867A8), Color(0xFF667C89), Color(0xFF7D8797)
                            )
                            PadKey(
                                label = "PAD ${pad + 1}",
                                color = padColors[pad],
                                modifier = Modifier.weight(1f).aspectRatio(1.15f),
                                onDown = { onNoteOn(note, 110, 9) },
                                onUp = { onNoteOff(note, 9) }
                            )
                        }
                    }
                    if (row != 3) Spacer(Modifier.height(8.dp))
                }
            }
        }
    }
}

@Composable
private fun PadKey(
    label: String,
    color: Color,
    modifier: Modifier = Modifier,
    onDown: () -> Unit,
    onUp: () -> Unit
) {
    Surface(
        modifier = modifier.pointerInput(label) {
            awaitEachGesture {
                awaitFirstDown(requireUnconsumed = false)
                onDown()
                try {
                    waitForUpOrCancellation()
                } finally {
                    onUp()
                }
            }
        },
        color = color,
        shape = RoundedCornerShape(12.dp),
        shadowElevation = 3.dp
    ) {
        Box(contentAlignment = Alignment.Center) {
            Text(label, color = Color.White, fontWeight = FontWeight.Bold, fontSize = 11.sp)
        }
    }
}

@Composable
private fun PianoKey(note: Int, onDown: () -> Unit, onUp: () -> Unit) {
    val pitchClass = note % 12
    val black = pitchClass in setOf(1, 3, 6, 8, 10)
    val background = if (black) Color(0xFF222633) else Color(0xFFF1F0F6)
    val foreground = if (black) Color.White else Color(0xFF1C2130)
    Box(
        modifier = Modifier
            .width(if (black) 27.dp else 34.dp)
            .height(if (black) 112.dp else 132.dp)
            .background(background, RoundedCornerShape(bottomStart = 6.dp, bottomEnd = 6.dp))
            .pointerInput(note) {
                awaitEachGesture {
                    awaitFirstDown(requireUnconsumed = false)
                    onDown()
                    try {
                        waitForUpOrCancellation()
                    } finally {
                        onUp()
                    }
                }
            },
        contentAlignment = Alignment.BottomCenter
    ) {
        Text(noteName(note), fontSize = 8.sp, color = foreground, modifier = Modifier.padding(bottom = 6.dp))
    }
}

private fun noteName(note: Int): String {
    val names = listOf("C", "C#", "D", "D#", "E", "F", "F#", "G", "G#", "A", "A#", "B")
    return names[note % 12] + (note / 12 - 1)
}

@Composable
private fun InstrumentsScreen(
    soundFontName: String?,
    onImportSoundFont: () -> Unit,
    onSelectProgram: (Int) -> Unit
) {
    Column(Modifier.fillMaxSize()) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp)) {
            PageTitle("BIBLIOTECA DE TIMBRES", "127 timbres musicais General MIDI · seleção pelo SoundFont ativo")
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = onImportSoundFont) { Text("Importar outro SF2") }
                Text(soundFontName ?: "Nenhum SF2 carregado", color = Color(0xFFFFC266), fontSize = 11.sp,
                    modifier = Modifier.align(Alignment.CenterVertically))
            }
            Text("Banco integrado: GeneralUser GS · S. Christian Collins · licença incluída.",
                color = Color(0xFF9EA5B8), fontSize = 10.sp, modifier = Modifier.padding(top = 6.dp))
            if (soundFontName == null) {
                Text("Para ouvir instrumentos reais, importe um arquivo SF2 que você tenha autorização para usar.",
                    color = Color(0xFF9EA5B8), fontSize = 11.sp, modifier = Modifier.padding(top = 8.dp))
            }
        }
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 12.dp, vertical = 4.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            items(InstrumentCatalog.all) { preset ->
                Card(
                    modifier = Modifier.fillMaxWidth().clickable { onSelectProgram(preset.program) },
                    colors = CardDefaults.cardColors(containerColor = Color(0xFF171A23))
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 11.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(String.format(Locale.US, "%03d", preset.program + 1),
                            color = Color(0xFF8F84E8), fontSize = 11.sp, fontWeight = FontWeight.Bold)
                        Spacer(Modifier.width(12.dp))
                        Column(Modifier.weight(1f)) {
                            Text(preset.name, color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.Medium)
                            Text(preset.family, color = Color(0xFF8E96A9), fontSize = 10.sp)
                        }
                        Text("SELECIONAR", color = Color(0xFF43D9C4), fontSize = 9.sp, fontWeight = FontWeight.Bold)
                    }
                }
            }
        }
    }
}

@Composable
private fun EffectsScreen(
    onChanged: (Float, Float, Float, Float, Float, Float) -> Unit
) {
    var reverb by remember { mutableStateOf(0.30f) }
    var chorus by remember { mutableStateOf(0.12f) }
    var delayMix by remember { mutableStateOf(0.0f) }
    var delayMs by remember { mutableStateOf(360f) }
    var feedback by remember { mutableStateOf(0.25f) }
    var master by remember { mutableStateOf(0.80f) }

    fun send() = onChanged(reverb, chorus, delayMix, delayMs, feedback, master)

    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        PageTitle("PROCESSAMENTO DE ÁUDIO", "Efeitos em tempo real no motor principal")
        EffectSlider("REVERB", "Ambiência e profundidade", reverb, { reverb = it; send() })
        EffectSlider("CHORUS", "Largura e modulação", chorus, { chorus = it; send() })
        EffectSlider("DELAY MIX", "Quantidade do delay estéreo", delayMix, { delayMix = it; send() })
        EffectSlider("DELAY TIME", "${delayMs.toInt()} ms", (delayMs - 20f) / 1480f, {
            delayMs = 20f + it * 1480f; send()
        })
        EffectSlider("FEEDBACK", "Repetições do delay", feedback / 0.85f, {
            feedback = it * 0.85f; send()
        })
        EffectSlider("MASTER", "Volume geral do instrumento", master, { master = it; send() })
        Text("O primeiro motor já processa Reverb, Chorus e Delay estéreo. A cadeia avançada será ampliada sem simular efeitos ainda não implementados.",
            color = Color(0xFF9EA5B8), fontSize = 11.sp)
    }
}

@Composable
private fun EffectSlider(
    title: String,
    description: String,
    value: Float,
    onValueChange: (Float) -> Unit
) {
    Card(colors = CardDefaults.cardColors(containerColor = Color(0xFF171A23))) {
        Column(Modifier.fillMaxWidth().padding(14.dp)) {
            Text(title, color = Color.White, fontWeight = FontWeight.Bold, fontSize = 12.sp)
            Text(description, color = Color(0xFF9EA5B8), fontSize = 11.sp)
            Slider(value = value.coerceIn(0f, 1f), onValueChange = onValueChange)
        }
    }
}

@Composable
private fun RgbScreen() {
    var selectedColor by remember { mutableIntStateOf(0) }
    val palette = listOf(
        Color(0xFFFF4545), Color(0xFFFFA33B), Color(0xFFFFE14A), Color(0xFF67D879),
        Color(0xFF43D9C4), Color(0xFF3B95E8), Color(0xFF7765F5), Color(0xFFD35DE3)
    )
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        PageTitle("RGB DO SMK-37 PRO", "Pré-visualização e camada de protocolo dos 16 pads")
        Card(colors = CardDefaults.cardColors(containerColor = Color(0xFF171A23))) {
            Column(Modifier.padding(14.dp)) {
                Text("PALETA DE CORES", color = Color.White, fontWeight = FontWeight.Bold, fontSize = 12.sp)
                Spacer(Modifier.height(10.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    palette.forEachIndexed { index, color ->
                        val animated by animateColorAsState(
                            targetValue = if (index == selectedColor) color else color.copy(alpha = 0.45f),
                            label = "rgb-palette"
                        )
                        Box(
                            Modifier.weight(1f).aspectRatio(1f)
                                .background(animated, RoundedCornerShape(8.dp))
                                .clickable { selectedColor = index }
                        )
                    }
                }
            }
        }
        Card(colors = CardDefaults.cardColors(containerColor = Color(0xFF171A23))) {
            Column(Modifier.padding(14.dp)) {
                Text("MATRIZ DE 16 PADS", color = Color.White, fontWeight = FontWeight.Bold, fontSize = 12.sp)
                Spacer(Modifier.height(10.dp))
                for (row in 0 until 4) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        for (column in 0 until 4) {
                            val pad = row * 4 + column
                            Box(
                                Modifier.weight(1f).aspectRatio(1.2f)
                                    .background(palette[(pad + selectedColor) % palette.size], RoundedCornerShape(8.dp)),
                                contentAlignment = Alignment.Center
                            ) {
                                Text("P${pad + 1}", color = Color.White, fontSize = 10.sp, fontWeight = FontWeight.Bold)
                            }
                        }
                    }
                    if (row != 3) Spacer(Modifier.height(8.dp))
                }
            }
        }
        Card(colors = CardDefaults.cardColors(containerColor = Color(0xFF2B2417))) {
            Column(Modifier.padding(14.dp)) {
                Text("FIRMWARE V016: VALIDAÇÃO FÍSICA PENDENTE",
                    color = Color(0xFFFFC266), fontWeight = FontWeight.Bold, fontSize = 12.sp)
                Spacer(Modifier.height(6.dp))
                Text("A interface RGB e a camada MIDI/SysEx estão separadas do motor de som. Os comandos físicos de cor e animação só serão ativados depois de confirmar o protocolo no SMK-37 Pro V016; não enviaremos mensagens inventadas ao teclado.",
                    color = Color(0xFFE8DCC7), fontSize = 11.sp)
            }
        }
    }
}

@Composable
private fun DiagnosticsScreen(
    diagnostics: List<String>,
    onRefresh: () -> Unit
) {
    val clipboard = LocalClipboardManager.current
    Column(Modifier.fillMaxSize().padding(16.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                PageTitle("DIAGNÓSTICO", "Estado do motor, MIDI e roteamento")
            }
            OutlinedButton(onClick = onRefresh) { Text("ATUALIZAR") }
        }
        Button(
            onClick = { clipboard.setText(AnnotatedString(diagnostics.joinToString("\n"))) },
            modifier = Modifier.fillMaxWidth()
        ) { Text("COPIAR RELATÓRIO") }
        Spacer(Modifier.height(10.dp))
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            items(diagnostics.asReversed()) { line ->
                Surface(color = Color(0xFF171A23), shape = RoundedCornerShape(8.dp)) {
                    Text(line, color = Color(0xFFCFD4E2), fontSize = 10.sp,
                        modifier = Modifier.fillMaxWidth().padding(9.dp))
                }
            }
        }
    }
}



@Composable
private fun TimbreLibraryScreen(
    soundFontName: String?,
    selectedProgram: Int,
    onImportSoundFont: () -> Unit,
    onSelectProgram: (Int) -> Unit
) {
    var selectedFamily by rememberSaveable { mutableStateOf("Todos") }
    val families = remember { InstrumentCatalog.all.map { it.family }.distinct() }
    val visible = remember(selectedFamily) {
        if (selectedFamily == "Todos") InstrumentCatalog.all
        else InstrumentCatalog.all.filter { it.family == selectedFamily }
    }
    val active = InstrumentCatalog.all.firstOrNull { it.program == selectedProgram }

    Column(Modifier.fillMaxSize()) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp)) {
            PageTitle("INSTRUMENTOS", "Timbres separados por família")
            Card(colors = CardDefaults.cardColors(containerColor = Color(0xFF202A43))) {
                Row(Modifier.fillMaxWidth().padding(13.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("TIMBRE ATIVO", color = Color(0xFF9CA8CA), fontSize = 9.sp, fontWeight = FontWeight.Bold)
                        Text(active?.name ?: "Acoustic Grand Piano", color = Color.White, fontWeight = FontWeight.Bold, fontSize = 15.sp)
                        Text(
                            "Programa " + "%03d".format(Locale.US, selectedProgram + 1) + " · " + (active?.family ?: "Pianos"),
                            color = Color(0xFFB6C5E8), fontSize = 10.sp
                        )
                    }
                    Text("✓ ATIVO", color = Color(0xFF43D9C4), fontWeight = FontWeight.Black, fontSize = 11.sp)
                }
            }
            Spacer(Modifier.height(9.dp))
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = onImportSoundFont) { Text("Importar SF2") }
                Text(
                    soundFontName ?: "GeneralUser GS integrado",
                    color = if (soundFontName != null) Color(0xFF43D9C4) else Color(0xFFFFC266),
                    fontSize = 10.sp,
                    modifier = Modifier.weight(1f)
                )
            }
        }

        LazyRow(
            modifier = Modifier.fillMaxWidth(),
            contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 12.dp),
            horizontalArrangement = Arrangement.spacedBy(7.dp)
        ) {
            items(listOf("Todos") + families) { family ->
                FilterChip(
                    selected = selectedFamily == family,
                    onClick = { selectedFamily = family },
                    label = { Text(family, fontSize = 10.sp) }
                )
            }
        }

        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 12.dp, vertical = 9.dp),
            verticalArrangement = Arrangement.spacedBy(7.dp)
        ) {
            items(visible, key = { it.program }) { preset ->
                val selected = preset.program == selectedProgram
                val cardColor by animateColorAsState(
                    targetValue = if (selected) Color(0xFF253653) else Color(0xFF171A23),
                    label = "smk37-instrument-selected"
                )
                Card(
                    modifier = Modifier
                        .fillMaxWidth()
                        .border(
                            if (selected) 1.5.dp else 0.dp,
                            if (selected) Color(0xFF43D9C4) else Color.Transparent,
                            RoundedCornerShape(13.dp)
                        )
                        .clickable { onSelectProgram(preset.program) },
                    colors = CardDefaults.cardColors(containerColor = cardColor)
                ) {
                    Row(
                        Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            "%03d".format(Locale.US, preset.program + 1),
                            color = if (selected) Color(0xFF43D9C4) else Color(0xFF8F84E8),
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Bold
                        )
                        Spacer(Modifier.width(12.dp))
                        Column(Modifier.weight(1f)) {
                            Text(
                                preset.name,
                                color = Color.White,
                                fontSize = 13.sp,
                                fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium
                            )
                            Text(preset.family, color = Color(0xFF8E96A9), fontSize = 10.sp)
                        }
                        Text(
                            if (selected) "✓ ATIVO" else "SELECIONAR",
                            color = if (selected) Color(0xFF43D9C4) else Color(0xFF929AAF),
                            fontSize = 9.sp,
                            fontWeight = FontWeight.Bold
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun FxRackScreen(
    settings: RackEffects,
    onChanged: (RackEffects) -> Unit
) {
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        PageTitle("MIXER + FX", "Processamento separado da biblioteca de timbres")
        Text("RACK DE EFEITOS", color = Color(0xFF9EA5B8), fontSize = 10.sp, fontWeight = FontWeight.Bold)

        RackModule("REVERB", "Ambiência e profundidade", settings.reverbOn,
            { onChanged(settings.copy(reverbOn = !settings.reverbOn)) }) {
            RackSlider("MIX", settings.reverb) { onChanged(settings.copy(reverb = it)) }
        }
        RackModule("CHORUS", "Largura estéreo e modulação", settings.chorusOn,
            { onChanged(settings.copy(chorusOn = !settings.chorusOn)) }) {
            RackSlider("DEPTH", settings.chorus) { onChanged(settings.copy(chorus = it)) }
        }
        RackModule("DELAY", "Repetições estéreo", settings.delayOn,
            { onChanged(settings.copy(delayOn = !settings.delayOn)) }) {
            RackSlider("MIX", settings.delayMix) { onChanged(settings.copy(delayMix = it)) }
            RackSlider("TIME · " + settings.delayMs.toInt() + " ms", (settings.delayMs - 20f) / 1480f) {
                onChanged(settings.copy(delayMs = 20f + it * 1480f))
            }
            RackSlider("FEEDBACK", settings.feedback / 0.85f) {
                onChanged(settings.copy(feedback = it * 0.85f))
            }
        }
        RackModule("MASTER", "Volume geral de saída", true, {}) {
            RackSlider("VOLUME", settings.master) { onChanged(settings.copy(master = it)) }
        }
        Text(
            "Controles físicos podem ser associados a Master, Reverb, Chorus e Delay na aba CONTROLES.",
            color = Color(0xFF9EA5B8), fontSize = 10.sp
        )
    }
}

@Composable
private fun RackModule(
    title: String,
    description: String,
    enabled: Boolean,
    onToggle: () -> Unit,
    content: @Composable () -> Unit
) {
    Card(colors = CardDefaults.cardColors(containerColor = Color(0xFF171A23))) {
        Column(Modifier.fillMaxWidth().padding(14.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(title, color = Color.White, fontWeight = FontWeight.Black, fontSize = 13.sp)
                    Text(description, color = Color(0xFF9EA5B8), fontSize = 10.sp)
                }
                if (title != "MASTER") {
                    OutlinedButton(onClick = onToggle) { Text(if (enabled) "LIGADO" else "DESLIGADO", fontSize = 9.sp) }
                } else {
                    Text("OUTPUT", color = Color(0xFF43D9C4), fontSize = 9.sp, fontWeight = FontWeight.Bold)
                }
            }
            if (enabled || title == "MASTER") {
                Spacer(Modifier.height(7.dp))
                content()
            }
        }
    }
}

@Composable
private fun RackSlider(title: String, value: Float, onValueChange: (Float) -> Unit) {
    Column(Modifier.fillMaxWidth().padding(top = 5.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(title, color = Color.White, fontWeight = FontWeight.Bold, fontSize = 10.sp)
            Spacer(Modifier.weight(1f))
            Text(((value.coerceIn(0f, 1f) * 100).toInt()).toString() + "%", color = Color(0xFF43D9C4), fontSize = 10.sp)
        }
        Slider(value = value.coerceIn(0f, 1f), onValueChange = onValueChange)
    }
}

@Composable
private fun MidiControlsScreen(
    midiStatus: String?,
    learningTarget: String?,
    bindings: Map<String, MidiLearnBinding>,
    onStartLearn: (String) -> Unit,
    onCancelLearn: () -> Unit,
    onClearBinding: (String) -> Unit
) {
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        PageTitle("CONTROLES FÍSICOS", "MIDI Learn para knobs, faders, rodas e botões")
        Card(colors = CardDefaults.cardColors(containerColor = Color(0xFF202A43))) {
            Column(Modifier.fillMaxWidth().padding(13.dp)) {
                Text(
                    if (midiStatus != null) "CONTROLADOR MIDI CONECTADO" else "AGUARDANDO CONTROLADOR",
                    color = if (midiStatus != null) Color(0xFF43D9C4) else Color(0xFFFFC266),
                    fontWeight = FontWeight.Bold, fontSize = 11.sp
                )
                Text(
                    "Toque em APRENDER e mova um knob/fader ou pressione um botão no SMK-37. A mensagem será associada à função escolhida.",
                    color = Color(0xFFCFD6E6), fontSize = 11.sp, modifier = Modifier.padding(top = 5.dp)
                )
            }
        }
        LearnTargets.forEach { target ->
            val key = target.first
            val label = target.second
            val binding = bindings[key]
            Card(colors = CardDefaults.cardColors(containerColor = Color(0xFF171A23))) {
                Column(Modifier.fillMaxWidth().padding(12.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(label, color = Color.White, fontWeight = FontWeight.Bold, fontSize = 12.sp)
                            Text(binding?.label() ?: "Sem associação", color = Color(0xFF9EA5B8), fontSize = 10.sp)
                        }
                        if (binding != null) Text("✓", color = Color(0xFF43D9C4), fontSize = 18.sp)
                    }
                    Spacer(Modifier.height(7.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(
                            onClick = { onStartLearn(key) },
                            enabled = midiStatus != null && learningTarget == null
                        ) { Text(if (learningTarget == key) "AGUARDANDO…" else "APRENDER", fontSize = 10.sp) }
                        if (learningTarget == key) {
                            OutlinedButton(onClick = onCancelLearn) { Text("CANCELAR", fontSize = 10.sp) }
                        } else if (binding != null) {
                            OutlinedButton(onClick = { onClearBinding(key) }) { Text("LIMPAR", fontSize = 10.sp) }
                        }
                    }
                    if (learningTarget == key) {
                        Text("Agora mova o controle físico ou pressione o botão.", color = Color(0xFFFFC266), fontSize = 10.sp)
                    }
                }
            }
        }
        Text(
            "Os mapeamentos ficam salvos neste aparelho. O controle precisa emitir CC, Note-On ou Program Change para ser aprendido.",
            color = Color(0xFF9EA5B8), fontSize = 10.sp
        )
    }
}

@Composable
private fun RgbControlScreen(
    selectedColorArgb: Int,
    padColors: List<Int>,
    animationMode: String,
    midiConnected: Boolean,
    onModeChanged: (String) -> Unit,
    onColorChanged: (Int) -> Unit,
    onPadColorsChanged: (List<Int>) -> Unit,
    onSendPadColor: (Int, Int) -> Unit
) {
    var selectedPad by rememberSaveable { mutableIntStateOf(0) }
    var phase by rememberSaveable { mutableIntStateOf(0) }
    var bpm by rememberSaveable { mutableIntStateOf(120) }
    val colors = listOf(
        Color(0xFFFF4545), Color(0xFFFFA33B), Color(0xFFFFE14A), Color(0xFF67D879),
        Color(0xFF43D9C4), Color(0xFF3B95E8), Color(0xFF7765F5), Color(0xFFD35DE3),
        Color.White, Color(0xFF20232B)
    )
    val selected = Color(selectedColorArgb)
    val modes = listOf("ESTÁTICO", "REATIVO", "ONDA", "RAINBOW", "PULSO BPM")

    LaunchedEffect(animationMode, midiConnected, selectedColorArgb, bpm) {
        if (animationMode == "ONDA" || animationMode == "RAINBOW" || animationMode == "PULSO BPM") {
            while (true) {
                val pad = phase % 16
                val previous = (pad + 15) % 16
                if (midiConnected) {
                    onSendPadColor(previous, padColors[previous])
                    val next = if (animationMode == "RAINBOW") colors[phase % colors.size].toArgb() else selectedColorArgb
                    onSendPadColor(pad, next)
                }
                phase = (phase + 1) % 16
                val wait = if (animationMode == "PULSO BPM") (60000f / bpm.coerceIn(40, 200)).toLong()
                    else if (animationMode == "RAINBOW") 380L else 420L
                delay(wait.coerceAtLeast(360L))
            }
        }
    }

    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        PageTitle("RGB DO SMK-37 PRO", "Cores por pad e animações MIDI/SysEx")
        Card(colors = CardDefaults.cardColors(containerColor = Color(0xFF242033))) {
            Column(Modifier.fillMaxWidth().padding(13.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("COMUNICAÇÃO RGB", color = Color.White, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                    Spacer(Modifier.weight(1f))
                    Text(
                        if (midiConnected) "MIDI CONECTADO" else "OFFLINE",
                        color = if (midiConnected) Color(0xFF43D9C4) else Color(0xFFFFC266),
                        fontSize = 9.sp, fontWeight = FontWeight.Bold
                    )
                }
                Text(
                    "Protocolo comunitário observado no firmware stock v15. V016/Elite ainda precisa de confirmação no teclado físico.",
                    color = Color(0xFFFFD28B), fontSize = 10.sp, modifier = Modifier.padding(top = 6.dp)
                )
            }
        }

        Card(colors = CardDefaults.cardColors(containerColor = Color(0xFF171A23))) {
            Column(Modifier.fillMaxWidth().padding(13.dp)) {
                Text("MODO DE ILUMINAÇÃO", color = Color.White, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    items(modes) { mode ->
                        FilterChip(
                            selected = animationMode == mode,
                            onClick = { onModeChanged(mode); phase = 0 },
                            label = { Text(mode, fontSize = 9.sp) }
                        )
                    }
                }
                if (animationMode == "PULSO BPM") {
                    Text("BPM: " + bpm, color = Color(0xFF43D9C4), fontSize = 10.sp)
                    Slider(value = bpm.toFloat(), onValueChange = { bpm = it.toInt() }, valueRange = 40f..200f)
                }
                Text(
                    if (animationMode == "REATIVO")
                        "O LED do pad acende quando o SMK envia Note-On no canal 10."
                    else
                        "A prévia da tela é fluida; o envio aos LEDs físicos é mais lento para respeitar o enlace MIDI.",
                    color = Color(0xFF9EA5B8), fontSize = 10.sp
                )
            }
        }

        Card(colors = CardDefaults.cardColors(containerColor = Color(0xFF171A23))) {
            Column(Modifier.fillMaxWidth().padding(13.dp)) {
                Text("PALETA", color = Color.White, fontWeight = FontWeight.Bold, fontSize = 11.sp)
                Spacer(Modifier.height(8.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    colors.forEach { color ->
                        Box(
                            Modifier.weight(1f).aspectRatio(1f)
                                .background(color, RoundedCornerShape(7.dp))
                                .border(
                                    if (color.toArgb() == selectedColorArgb) 2.dp else 0.5.dp,
                                    if (color.toArgb() == selectedColorArgb) Color.White else Color(0xFF4A5060),
                                    RoundedCornerShape(7.dp)
                                )
                                .clickable { onColorChanged(color.toArgb()) }
                        )
                    }
                }
                Spacer(Modifier.height(10.dp))
                Box(
                    Modifier.fillMaxWidth().height(30.dp).background(selected, RoundedCornerShape(7.dp)),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        "R " + (selected.red * 255).toInt() + "   G " + (selected.green * 255).toInt() + "   B " + (selected.blue * 255).toInt(),
                        color = Color.Black, fontWeight = FontWeight.Black, fontSize = 10.sp
                    )
                }
            }
        }

        Card(colors = CardDefaults.cardColors(containerColor = Color(0xFF171A23))) {
            Column(Modifier.fillMaxWidth().padding(13.dp)) {
                Text("MATRIZ 4 × 4 · 16 PADS", color = Color.White, fontWeight = FontWeight.Bold, fontSize = 11.sp)
                Spacer(Modifier.height(9.dp))
                for (row in 0 until 4) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        for (column in 0 until 4) {
                            val pad = row * 4 + column
                            val chosen = selectedPad == pad
                            val animated by animateColorAsState(
                                targetValue = if (animationMode == "RAINBOW" && phase % 16 == pad)
                                    colors[phase % colors.size]
                                else if ((animationMode == "ONDA" || animationMode == "PULSO BPM") && phase % 16 == pad)
                                    selected
                                else Color(padColors.getOrElse(pad) { DefaultPadColors[pad] }),
                                label = "rgb-pad-" + pad
                            )
                            Surface(
                                modifier = Modifier.weight(1f).aspectRatio(1.15f)
                                    .border(
                                        if (chosen) 2.dp else 0.5.dp,
                                        if (chosen) Color.White else Color(0xFF303747),
                                        RoundedCornerShape(9.dp)
                                    )
                                    .clickable { selectedPad = pad },
                                color = animated,
                                shape = RoundedCornerShape(9.dp),
                                shadowElevation = if (chosen) 7.dp else 1.dp
                            ) {
                                Box(contentAlignment = Alignment.Center) {
                                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                        Text("PAD " + (pad + 1), color = Color.White, fontWeight = FontWeight.Black, fontSize = 10.sp)
                                        if (chosen) Text("SELECIONADO", color = Color.White, fontSize = 7.sp)
                                    }
                                }
                            }
                        }
                    }
                    if (row != 3) Spacer(Modifier.height(8.dp))
                }
                Text("Pad escolhido: " + (selectedPad + 1), color = Color(0xFF9EA5B8), fontSize = 10.sp)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(
                        onClick = {
                            val updated = padColors.toMutableList().apply { this[selectedPad] = selectedColorArgb }
                            onPadColorsChanged(updated)
                            onSendPadColor(selectedPad, selectedColorArgb)
                        },
                        enabled = midiConnected,
                        modifier = Modifier.weight(1f)
                    ) { Text("APLICAR NO PAD", fontSize = 9.sp) }
                    OutlinedButton(
                        onClick = {
                            val updated = List(16) { selectedColorArgb }
                            onPadColorsChanged(updated)
                            updated.forEachIndexed { index, color -> onSendPadColor(index, color) }
                        },
                        enabled = midiConnected
                    ) { Text("TODOS", fontSize = 9.sp) }
                }
            }
        }
        Text(
            "Cada cor usa três mensagens SysEx. O envio é serializado e pode levar alguns segundos para todos os pads. Teste primeiro uma cor estática; o protocolo não é oficial e a cor pode não persistir após desligar o teclado.",
            color = Color(0xFF9EA5B8), fontSize = 10.sp
        )
    }
}
