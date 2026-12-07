package com.keysworship

import android.app.Activity
import android.app.AlertDialog
import android.animation.ValueAnimator
import android.content.Context
import android.content.ContentValues
import android.content.Intent
import android.content.pm.ActivityInfo
import android.content.SharedPreferences
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaScannerConnection
import android.net.Uri
import android.media.AudioDeviceCallback
import android.media.AudioDeviceInfo
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.media.AudioTrack
import android.media.midi.*
import android.os.Bundle
import android.os.Build
import android.os.Environment
import android.os.ParcelFileDescriptor
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.widget.*
import android.provider.MediaStore
import android.provider.OpenableColumns
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.RandomAccessFile
import java.nio.ByteOrder
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.Executors

class MainActivity : Activity() {
    private val ui = Handler(Looper.getMainLooper())
    private val bg = Color.parseColor("#0B0F15")
    private val card = Color.parseColor("#171F2A")
    private val muted = Color.parseColor("#9AA8B8")
    private lateinit var dot: View
    private lateinit var statusLabel: TextView
    private lateinit var info: TextView
    private lateinit var grid: LinearLayout
    private val drumPadViews = mutableMapOf<Int, TextView>()
    private val drumPadGradients = mutableMapOf<Int, GradientDrawable>()
    private val drumPadFlashTokens = IntArray(16)
    private var padAnimationMode = 2
    private var padAnimationStatusLabel: TextView? = null
    private var padAnimationLoopActive = false
    private var padAnimationEpochMs = 0L
    private var activityVisible = false
    private val padAnimationTick = object : Runnable {
        override fun run() {
            if (!canAnimatePadColors()) {
                stopPadAnimationLoop()
                return
            }
            applyPadAnimationFrame()
            ui.postDelayed(this, 60L)
        }
    }
    private var touchControlPanel: View? = null
    private var synthPianoKeyboard: SynthPianoKeyboard? = null
    private var virtualKeyboardTouchEnabled = false
    private val virtualOutputNotes = mutableMapOf<Int, Int>()
    private var pianoRangeLabel: TextView? = null
    private var compactLayout = false
    private var tightLandscape = false
    private var mainScreen = 0
    private var mainScreenTabs = mutableListOf<Pair<Int, TextView>>()
    private var mainScreenContainer: FrameLayout? = null
    private var padsScreen: View? = null
    private var mixerScreen: View? = null
    private var keyboardScreen: View? = null
    private var performanceScreen: View? = null
    private var libraryScreen: View? = null
    private var stageScreen: View? = null
    private var performanceScreenRefresh: (() -> Unit)? = null
    private var stageScreenRefresh: (() -> Unit)? = null
    private var stageSongStatusLabel: TextView? = null
    private val stageQuickSliders = arrayOfNulls<SeekBar>(4)
    private val stageQuickValues = arrayOfNulls<TextView>(4)
    @Volatile private var currentStageSong = ""
    private var masterFader: VerticalFader? = null
    private var masterValueLabel: TextView? = null
    private var masterMuteButton: TextView? = null
    private var vuMeter: ProgressBar? = null
    private var effectsBusLabel: TextView? = null
    private var delayEffectSlider: SeekBar? = null
    private var reverbEffectSlider: SeekBar? = null
    private var delayEffectValue: TextView? = null
    private var reverbEffectValue: TextView? = null
    private var delayEffectToggle: TextView? = null
    private var reverbEffectToggle: TextView? = null
    private var keyboardFxTab: TextView? = null
    private var padsFxTab: TextView? = null
    private var padVolumeValueLabel: TextView? = null
    private var padSensitivityValueLabel: TextView? = null
    private var padPackButton: TextView? = null
    private var delayValueLabel: TextView? = null
    private var reverbValueLabel: TextView? = null
    private var ambienceValueLabel: TextView? = null
    private var sustainButton: TextView? = null
    private var splitButton: TextView? = null
    private var transposeValueLabel: TextView? = null
    private var octaveValueLabel: TextView? = null
    private var toneNameLabel: TextView? = null
    private var physicalKeyboardStatusLabel: TextView? = null
    @Volatile private var padSensitivity = 1.0f
    @Volatile private var masterMuted = false
    @Volatile private var octaveShift = 0
    @Volatile private var transposeSemitones = 0
    @Volatile private var sustainEnabled = false
    @Volatile private var splitEnabled = false
    private val splitPoint = 60
    private var useAudioTrackBackend = false
    @Volatile private var tabletAudioTrack: AudioTrack? = null
    @Volatile private var tabletTrackRunning = false
    @Volatile private var lastTabletRouteRequestStatus = "Ainda não solicitada"
    @Volatile private var lastTabletActualRouteId = -1
    private var tabletAudioRoutingListener: AudioTrack.OnRoutingChangedListener? = null
    private var tabletTrackThread: Thread? = null
    private val tabletRouteRefreshTask = Runnable { refreshTabletAudioRouteNow() }
    private val audioDeviceChangeTask = Runnable { if (!activityDestroyed) onAudioDevicesChanged() }
    private var liveProfile = false
    private var velocityCurve = 1 // 0 = natural, 1 = expressiva, 2 = firme
    private var audioBufferMode = 0 // 0 = AUTO adaptativo, 2 = normal, 4 = seguro
    private var selectedToneCategory = "PIANO"
    private var selectedToneCategoryGroup = "INSTRUMENTOS"
    private var toneCategoryGroupButtons = mutableListOf<Pair<String, TextView>>()
    private var selectedSynthFamily = "LEADS"
    private var selectedDrumCategory = "TODOS"
    private var categoryStrip: LinearLayout? = null
    private var categoryScroll: HorizontalScrollView? = null
    private var padsCategoryStrip: LinearLayout? = null
    private var padsCategoryScroll: HorizontalScrollView? = null
    private var tonesCategoryStrip: LinearLayout? = null
    private var tonesCategoryScroll: HorizontalScrollView? = null
    private val categoryButtons = mutableListOf<Pair<String, TextView>>()
    private val soundFontPacks = mutableListOf<SoundFontPack>()
    private val soundFontLibraryPreferences by lazy {
        getSharedPreferences("soundfont_library", MODE_PRIVATE)
    }
    private val toneUiPreferences by lazy {
        getSharedPreferences("tone_library_navigation", MODE_PRIVATE)
    }
    private var velocityCurveRow: LinearLayout? = null
    private var pitchWheelLearnStatus: TextView? = null
    private var modWheelLearnStatus: TextView? = null
    @Volatile private var pendingWheelLearn = 0 // 1 = pitch, 2 = mod
    @Volatile private var softwareArpEnabled = false
    @Volatile private var softwareRepeatEnabled = false
    @Volatile private var softwareScaleEnabled = false
    @Volatile private var softwareChordEnabled = false
    @Volatile private var softwareLatchEnabled = false
    @Volatile private var performanceTempo = 120
    @Volatile private var performanceGate = 62
    @Volatile private var performanceSwing = 0
    @Volatile private var performanceRate = 8
    @Volatile private var performanceArpMode = 0
    @Volatile private var performanceScaleRoot = 0
    @Volatile private var performanceScaleType = 0
    @Volatile private var performanceChordQuality = 0
    @Volatile private var performanceChordExtension = 0
    @Volatile private var toneCutoff = 1.0f
    @Volatile private var toneDrive = 0.0f
    @Volatile private var toneEqLow = 0.5f
    @Volatile private var toneEqMid = 0.5f
    @Volatile private var toneEqHigh = 0.5f
    @Volatile private var masterCompressor = 0.0f
    @Volatile private var toneChorus = 0.0f
    @Volatile private var delaySyncMode = 0
    @Volatile private var delayManualMs = 340
    private data class PerformanceHeldNote(val channel: Int, val notes: IntArray, val velocity: Int)
    private val performanceHeldNotes = linkedMapOf<Int, PerformanceHeldNote>()
    private val directPerformanceNotes = mutableMapOf<Int, IntArray>()
    private val performanceActiveNotes = mutableSetOf<Int>()
    private val performanceClockLock = Any()
    private var performanceClockThread: android.os.HandlerThread? = null
    private var performanceClockHandler: Handler? = null
    @Volatile private var performanceTicker: Runnable? = null
    @Volatile private var performanceStepIndex = 0
    @Volatile private var performanceNextFrame = 0L
    private var lastTempoTapMs = 0L
    private val tempoTapIntervals = mutableListOf<Long>()
    @Volatile private var pitchWheelChannel = -1
    @Volatile private var pitchWheelController = -1 // -1 = MIDI Pitch Bend (14-bit)
    @Volatile private var modulationWheelChannel = -1
    @Volatile private var modulationWheelController = 1 // padrão MIDI CC1
    private var pitchTouchWheel: TouchMidiWheel? = null
    private var modTouchWheel: TouchMidiWheel? = null
    private var pitchValueLabel: TextView? = null
    private var modValueLabel: TextView? = null
    @Volatile private var activeMidiChannel = 0
    private lateinit var outputButton: TextView
    private lateinit var recordButton: TextView
    private lateinit var keyboardModeButton: TextView
    private lateinit var drumsModeButton: TextView
    private lateinit var drumKitButton: TextView
    private lateinit var returnTimbresButton: TextView
    private lateinit var gridTitle: TextView
    private lateinit var gridSubtitle: TextView
    private lateinit var effectsButton: TextView
    private lateinit var knobsButton: TextView
    private lateinit var editPadsButton: TextView
    private var liveRouteText: TextView? = null
    private var liveHealthText: TextView? = null
    private var liveReverbButton: TextView? = null
    private var liveDelayButton: TextView? = null
    private var livePerformanceDialog: AlertDialog? = null
    private var livePerformanceLocked = false
    private var lastAudioDiagnostics = "Aguardando diagnóstico de áudio..."
    private var masterVolumeSeek: SeekBar? = null
    private var delayMeterText: TextView? = null
    private var delayMeterBar: ProgressBar? = null
    private var lastDelayMeterProgress = -1
    private var reverbMeterText: TextView? = null
    private var reverbMeterBar: ProgressBar? = null
    private var lastReverbMeterProgress = -1
    private var quickReverbButton: TextView? = null
    private var quickDelayButton: TextView? = null
    private var padMeterText: TextView? = null
    private var padMeterBar: ProgressBar? = null
    private var lastPadMeterProgress = -1
    private var padLayerSwitch: Switch? = null
    private var reverbSwitchControl: Switch? = null
    private var delaySwitchControl: Switch? = null
    private var ready = false
    private val audioOutputSuspended = AtomicBoolean(false)
    @Volatile private var drumMode = false
    private var selectedPreset = 1
    private var activeToneName = ""
    private var activeToneSf = 0
    private var activeToneBank = 0
    private var activeToneProgram = 0
    private var activeToneCustom = false
    private val userTonePresets = mutableListOf<UserTonePreset>()
    private val stageSetlist = mutableListOf<StageSetlistEntry>()
    private val stageSetlistPreferences by lazy {
        getSharedPreferences("keys_worship_stage_setlist", MODE_PRIVATE)
    }
    private var stageSetlistLoaded = false
    private val MAX_USER_TONE_PRESETS = 128
    @Volatile private var padEnabled = false
    @Volatile private var padVolume = 0.45f
    @Volatile private var masterLevel = 0.55f
    @Volatile private var drumLevel = 1.0f
    @Volatile private var reverbLevel = 0f
    @Volatile private var delayLevel = 0f
    @Volatile private var reverbEnabled = false
    @Volatile private var delayEnabled = false
    // Rack independente do banco de pads; começa desligado para evitar FX acidental.
    @Volatile private var padReverbLevel = 0f
    @Volatile private var padDelayLevel = 0f
    @Volatile private var padReverbEnabled = false
    @Volatile private var padDelayEnabled = false
    @Volatile private var effectsTargetBus = 0
    private var selectedDrumKit = 0
    private var selectedPadPackName = "WORSHIP GERAL"
    private val userPadPackNames = linkedSetOf<String>()
    @Volatile private var pendingPhysicalPadLearn = -1
    private val physicalPadBindings = mutableMapOf<Int, Int>()
    private val physicalPadActiveOutputNotes = Array(16) { IntArray(128) { -1 } }
    private val physicalPadActiveIndexes = Array(16) { IntArray(128) { -1 } }
    private var drumPresetLibraryVisible = false
    private var drumEditMode = false
    private var padBankGeneration = 0
    private data class DrumKitChoice(
        val name: String,
        val program: Int,
        val description: String,
        val category: String
    )
    private data class SoundFontPack(val slot: Int, val name: String, val path: String)
    private data class SoundFontPreset(val bank: Int, val program: Int, val name: String)
    private data class ToneLibrarySection(
        val pack: SoundFontPack,
        val presets: List<SoundFontPreset>,
        val showsFullPack: Boolean = false
    )
    private data class FactoryTonePreset(
        val collection: String,
        val id: String,
        val name: String,
        val description: String,
        val soundFont: Int,
        val program: Int,
        val master: Float,
        val reverb: Float,
        val delay: Float,
        val reverbEnabled: Boolean,
        val delayEnabled: Boolean,
        val padEnabled: Boolean,
        val padVolume: Float,
        val padReverb: Float,
        val padDelay: Float,
        val padReverbEnabled: Boolean,
        val padDelayEnabled: Boolean,
        val transpose: Int,
        val velocityCurve: Int
    )
    private data class GmFamily(val name: String, val programs: IntRange)
    private val MAX_SOUND_FONT_SLOTS = 10
    private val soundFontFamilies = listOf(
        GmFamily("PIANOS", 0..3),
        GmFamily("ELÉTRICOS", 4..7),
        GmFamily("ÓRGÃOS", 16..23),
        GmFamily("GUITARRAS", 24..31),
        GmFamily("BAIXOS ELÉTRICOS", 32..35),
        GmFamily("SLAP / FRETLESS", 35..37),
        GmFamily("SYNTH BASS", 38..39),
        GmFamily("CORDAS", 40..55),
        GmFamily("METAIS", 56..63),
        GmFamily("SOPROS", 64..79),
        GmFamily("SYNTH LEADS", 80..87),
        GmFamily("AMBIENTES", 88..103),
        GmFamily("JAZZ", 0..127)
    )
    private val gmInstrumentNames = arrayOf(
        "Acoustic Grand Piano", "Bright Acoustic Piano", "Electric Grand Piano", "Honky-tonk Piano",
        "Electric Piano 1", "Electric Piano 2", "Harpsichord", "Clavinet",
        "Celesta", "Glockenspiel", "Music Box", "Vibraphone", "Marimba", "Xylophone", "Tubular Bells", "Dulcimer",
        "Drawbar Organ", "Percussive Organ", "Rock Organ", "Church Organ", "Reed Organ", "Accordion", "Harmonica", "Tango Accordion",
        "Acoustic Guitar (nylon)", "Acoustic Guitar (steel)", "Electric Guitar (jazz)", "Electric Guitar (clean)",
        "Electric Guitar (muted)", "Overdriven Guitar", "Distortion Guitar", "Guitar Harmonics",
        "Acoustic Bass", "Electric Bass (finger)", "Electric Bass (pick)", "Fretless Bass",
        "Slap Bass 1", "Slap Bass 2", "Synth Bass 1", "Synth Bass 2",
        "Violin", "Viola", "Cello", "Contrabass", "Tremolo Strings", "Pizzicato Strings", "Orchestral Harp", "Timpani",
        "String Ensemble 1", "String Ensemble 2", "Synth Strings 1", "Synth Strings 2",
        "Choir Aahs", "Voice Oohs", "Synth Voice", "Orchestra Hit",
        "Trumpet", "Trombone", "Tuba", "Muted Trumpet", "French Horn", "Brass Section", "Synth Brass 1", "Synth Brass 2",
        "Soprano Sax", "Alto Sax", "Tenor Sax", "Baritone Sax", "Oboe", "English Horn", "Bassoon", "Clarinet",
        "Piccolo", "Flute", "Recorder", "Pan Flute", "Blown Bottle", "Shakuhachi", "Whistle", "Ocarina",
        "Lead 1 (square)", "Lead 2 (sawtooth)", "Lead 3 (calliope)", "Lead 4 (chiff)",
        "Lead 5 (charang)", "Lead 6 (voice)", "Lead 7 (fifths)", "Lead 8 (bass + lead)",
        "Pad 1 (new age)", "Pad 2 (warm)", "Pad 3 (polysynth)", "Pad 4 (choir)",
        "Pad 5 (bowed)", "Pad 6 (metallic)", "Pad 7 (halo)", "Pad 8 (sweep)",
        "FX 1 (rain)", "FX 2 (soundtrack)", "FX 3 (crystal)", "FX 4 (atmosphere)",
        "FX 5 (brightness)", "FX 6 (goblins)", "FX 7 (echoes)", "FX 8 (sci-fi)",
        "Sitar", "Banjo", "Shamisen", "Koto", "Kalimba", "Bag Pipe", "Fiddle", "Shanai",
        "Tinkle Bell", "Agogo", "Steel Drums", "Woodblock", "Taiko Drum", "Melodic Tom", "Synth Drum", "Reverse Cymbal",
        "Guitar Fret Noise", "Breath Noise", "Seashore", "Bird Tweet", "Telephone Ring", "Helicopter",
        "Applause", "Gunshot"
    )
    private val drumKits = listOf(
        DrumKitChoice("ACÚSTICA", 0, "Bateria tradicional", "WORSHIP"),
        DrumKitChoice("WORSHIP ROOM", 8, "Bateria acústica com ambiência de sala", "WORSHIP"),
        DrumKitChoice("POWER", 16, "Bumbo e caixa encorpados", "WORSHIP"),
        DrumKitChoice("ELETRÔNICA", 24, "Bateria eletrônica", "ELETRÔNICA"),
        DrumKitChoice("TRAP 808", 25, "Bateria eletrônica estilo 808", "ELETRÔNICA"),
        DrumKitChoice("JAZZ", 32, "Bateria suave de jazz", "JAZZ"),
        DrumKitChoice("BRUSH", 40, "Textura de escovinhas", "JAZZ"),
        DrumKitChoice("ORQUESTRA", 48, "Percussão orquestral", "CINEMA / FX"),
        DrumKitChoice("EFEITOS", 56, "Sons especiais de percussão", "CINEMA / FX")
    )

    private var midi: MidiManager? = null
    @Volatile private var midiStarted = false
    private var openDev: MidiDevice? = null
    private var openPort: MidiOutputPort? = null
    private var midiLedInputPort: MidiInputPort? = null
    private var midiLedDevice: MidiDevice? = null
    private var midiLedInputPortCount = 0
    private var midiLedOutputPortCount = 0
    private var midiLedPortLabel = "porta RGB ainda não selecionada"
    private var midiLedSentMessages = 0L
    private var midiLedLastBytes = 0
    private var midiLedLastError = "nenhum erro registrado"
    private var midiLedLastTestStatus = "nenhum teste executado"
    private var midiConnectionDetails = "Nenhum controlador MIDI conectado"
    private val midiLedQueue = java.util.ArrayDeque<ByteArray>()
    private var midiLedSending = false
    private var smkRgbAnimationMode = 1
    private var smkRgbAnimationSpeed = 3
    private var smkRgbAnimationRunning = false
    private var smkRgbAnimationStep = 0
    private var smkRgbAnimationCycle = 0
    private var smkRgbAnimationStartedAt = 0L
    private var smkRgbPreviousChasePad = -1
    private val smkRgbAnimationTask = object : Runnable {
        override fun run() {
            tickSmkPhysicalRgbAnimation()
        }
    }
    private var openId = -1
    private var openingId = -1
    private var openName = "Teclado MIDI"
    private val triedDevices = mutableSetOf<Int>()
    @Volatile private var midiConnectionGeneration = 0
    private var midiReconnectAttempts = 0
    private val midiReconnectTask = object : Runnable {
        override fun run() {
            if (activityDestroyed || !midiStarted || openId >= 0) {
                midiReconnectAttempts = 0
                return
            }
            val manager = midi ?: return
            val available: Array<MidiDeviceInfo> = try {
                manager.devices
            } catch (_: Exception) {
                emptyArray<MidiDeviceInfo>()
            }
            val availableIds = available.map { it.id }.toSet()
            if (openingId >= 0 && openingId !in availableIds) openingId = -1
            triedDevices.retainAll(availableIds)
            if (openingId < 0) {
                // USB devices may be announced before Android finishes publishing
                // their ports. Retry the current enumeration instead of requiring
                // the user to unplug and reboot the tablet.
                triedDevices.clear()
                connectAvailableMidi()
            }
            if (openId < 0 && openingId < 0 && midiReconnectAttempts < 4) {
                midiReconnectAttempts += 1
                ui.postDelayed(this, 350L * midiReconnectAttempts)
            } else {
                midiReconnectAttempts = 0
            }
        }
    }
    private val midiNotes = AtomicInteger(0)
    private val firstMidiNote = AtomicBoolean(false)
    private val physicalHeldNotes = Array(16) { BooleanArray(128) }
    // Mantém a nota exata associada a cada Note-On, mesmo quando oitava/transposição mudam.
    private val physicalOutputNotes = Array(16) { IntArray(128) { -1 } }
    private var audioManager: AudioManager? = null
    private var audioFocusRequest: AudioFocusRequest? = null
    @Volatile private var selectedOutputDeviceId = -1
    @Volatile private var outputManuallySelected = false
    @Volatile private var lastWorkingOutputDeviceId = -1
    @Volatile private var lastDetectedSmkAudioOutputId = -1
    private var outputChoices: List<OutputChoice> = emptyList()
    private val outputRouteExecutor = Executors.newSingleThreadExecutor { task ->
        Thread(task, "KW-AudioRoute").apply { isDaemon = true }
    }
    private val outputRouteRequest = AtomicInteger(0)
    private val diagnosticsExecutor = Executors.newSingleThreadExecutor { task ->
        Thread(task, "KW-AudioMonitor").apply { isDaemon = true }
    }
    private val diagnosticsBusy = AtomicBoolean(false)
    private val audioTrackRecoveryBusy = AtomicBoolean(false)
    private val audioTrackStalledPolls = AtomicInteger(0)
    @Volatile private var lastAudioTrackCallbackCount = 0L
    @Volatile private var lastAudioTrackRecoveryAt = 0L
    @Volatile private var audioTrackRecoveryAttempts = 0
    @Volatile private var audioFocusScale = 1.0f
    @Volatile private var audioFocusHeld = false
    @Volatile private var gmSoundFontPath = ""
    @Volatile private var kawaiSoundFontPath = ""
    @Volatile private var lastBackendCallbackCount = 0L
    @Volatile private var backendStalledPolls = 0
    @Volatile private var audioBackendRecoveryAttempts = 0
    private val audioBackendRecoveryBusy = AtomicBoolean(false)
    private val padDecodeLock = Any()
    @Volatile private var uiCreated = false
    @Volatile private var activityDestroyed = false
    private var testToken = 0
    private var recordingActive = false
    private var recordingUri: Uri? = null
    private var recordingPath: String? = null
    private var lastWavUri: Uri? = null
    private var pendingVideoUri: Uri? = null

    private data class OutputChoice(val deviceId: Int, val label: String)
    private data class DrumPad(val name: String, val note: Int, val color: Int)
    private data class KnobBinding(val channel: Int, val controller: Int)
    private data class MidiActionBinding(val channel: Int, val statusType: Int, val number: Int)
    private data class CustomPad(val title: String, val path: String)
    private data class StageSetlistEntry(
        val songName: String, val toneName: String, val soundFont: Int,
        val bank: Int, val program: Int, val custom: Boolean
    )
    private data class UserTonePreset(
        val name: String,
        val sourcePreset: Int,
        val soundFont: Int,
        val bank: Int,
        val program: Int,
        val master: Float,
        val reverb: Float,
        val delay: Float,
        val reverbEnabled: Boolean,
        val delayEnabled: Boolean,
        val padEnabled: Boolean,
        val padVolume: Float,
        val selectedDrumKit: Int = 0,
        val selectedPadPackName: String = "WORSHIP GERAL",
        val drumLevel: Float = 1f,
        val drumMode: Boolean = false,
        val velocityCurve: Int,
        val transpose: Int = 0,
        val padReverb: Float = 0f,
        val padDelay: Float = 0f,
        val padReverbEnabled: Boolean = false,
        val padDelayEnabled: Boolean = false,
        val performanceArpEnabled: Boolean = false,
        val performanceRepeatEnabled: Boolean = false,
        val performanceScaleEnabled: Boolean = false,
        val performanceChordEnabled: Boolean = false,
        val performanceLatchEnabled: Boolean = false,
        val performanceTempo: Int = 120,
        val performanceGate: Int = 62,
        val performanceSwing: Int = 0,
        val performanceRate: Int = 8,
        val performanceArpMode: Int = 0,
        val performanceScaleRoot: Int = 0,
        val performanceScaleType: Int = 0,
        val performanceChordQuality: Int = 0,
        val performanceChordExtension: Int = 0,
        val toneCutoff: Float = 1f,
        val toneDrive: Float = 0f,
        val toneEqLow: Float = 0.5f,
        val toneEqMid: Float = 0.5f,
        val toneEqHigh: Float = 0.5f,
        val masterCompressor: Float = 0f,
        val toneChorus: Float = 0f,
        val delaySyncMode: Int = 0,
        val delayManualMs: Int = 340
    )
    private data class DecodedPadAudio(val samples: FloatArray, val sampleRate: Int)
    private class FloatSampleBuffer {
        private var values = FloatArray(8192)
        var size: Int = 0
            private set
        fun add(value: Float) {
            if (size == values.size) values = values.copyOf(values.size * 2)
            values[size++] = value
        }
        fun toArray(): FloatArray = values.copyOf(size)
    }
    private val customPadSamples = mutableMapOf<Int, CustomPad>()
    private val customPadVolumes = FloatArray(16) { 1.0f }
    private val customPadLabels = mutableMapOf<Int, String>()
    private val customPadNotes = mutableMapOf<Int, Int>()
    private val customPadColors = mutableMapOf<Int, Int>()
    private val padColorPalette = listOf(
        "AZUL" to 0xFF3D7BFF.toInt(),
        "CIANO" to 0xFF16B8C8.toInt(),
        "ROXO" to 0xFF9164F7.toInt(),
        "ROSA" to 0xFFE45B9A.toInt(),
        "CORAL" to 0xFFFF6B5E.toInt(),
        "LARANJA" to 0xFFF39A38.toInt(),
        "AMARELO" to 0xFFE0B83F.toInt(),
        "VERDE" to 0xFF38B889.toInt(),
        "MENTA" to 0xFF57CDB0.toInt(),
        "VIOLETA" to 0xFFB06BE8.toInt()
    )
    private val padImportTokens = IntArray(16)
    private var pendingPadPickerIndex = -1
    private val padPreferences: SharedPreferences
        get() = getSharedPreferences(padBankPreferenceName(liveProfile), MODE_PRIVATE)
    private val knobPreferences by lazy { getSharedPreferences("midi_knob_mapping", MODE_PRIVATE) }
    private val faderPreferences by lazy { getSharedPreferences("midi_fader_mapping", MODE_PRIVATE) }
    private val performanceControlPreferences by lazy { getSharedPreferences("kw_performance_controls", MODE_PRIVATE) }
    private val wheelPreferences by lazy { getSharedPreferences("midi_wheel_mapping", MODE_PRIVATE) }
    private val responsePreferences by lazy { getSharedPreferences("synth_response", MODE_PRIVATE) }
    private val profileEffectsPreferences by lazy { getSharedPreferences("profile_effects", MODE_PRIVATE) }
    private val profilePerformancePreferences by lazy { getSharedPreferences("profile_performance", MODE_PRIVATE) }
    private val userTonePreferences by lazy { getSharedPreferences("user_tone_library", MODE_PRIVATE) }
    private val midiLedPreferences by lazy { getSharedPreferences("midi_rgb_lights", MODE_PRIVATE) }
    // Mapeamento inicial dos oito encoders do SMK-37 Pro.
    // Cada função é aplicada ao motor de áudio do Keys Worship, não ao volume do Android.
    private val knobTargets = arrayOf(
        "CUTOFF", "DELAY", "REVERB", "PAD_VOLUME",
        "PAD_TOGGLE", "DELAY_TOGGLE", "REVERB_TOGGLE", "EXPRESSION"
    )
    private val knobTargetLabels = arrayOf(
        "Filtro / brilho do timbre", "Quantidade de delay", "Quantidade de reverb", "Ambiente · volume",
        "Ambiente · ligar/desligar", "Delay · ligar/desligar",
        "Reverb · ligar/desligar", "Expressão · volume do timbre"
    )
    private val faderTargets = arrayOf("MASTER", "PAD_VOLUME", "REVERB", "DELAY")
    private val faderTargetLabels = arrayOf("Volume master", "Camada ambiente", "Reverb", "Delay")
    private val faderBindings = arrayOfNulls<KnobBinding>(4)
    private val faderPickupArmed = BooleanArray(4)
    private val faderLastMidiValues = IntArray(4) { -1 }
    private val faderTargetStatus = arrayOfNulls<TextView>(4)
    private val performanceActionNames = arrayOf("ARP", "NOTE REPEAT", "SCALE", "CHORD", "LATCH", "PANIC", "FX")
    private val performanceActionBindings = arrayOfNulls<MidiActionBinding>(7)
    private val performanceActionStatus = arrayOfNulls<TextView>(7)
    private val performanceActionCcDown = BooleanArray(7)
    private val performanceActionNoteDown = BooleanArray(7)
    private val performanceActionPreferences by lazy {
        getSharedPreferences("smk_performance_action_midi", MODE_PRIVATE)
    }
    @Volatile private var pendingPerformanceActionLearn = -1
    @Volatile private var pendingFaderLearn = -1
    private val knobBindings = arrayOfNulls<KnobBinding>(8)
    private val knobPickupArmed = BooleanArray(8)
    private val knobLastMidiValues = IntArray(8) { -1 }
    private val knobTargetStatus = arrayOfNulls<TextView>(8)
    @Volatile private var pendingKnobLearn = -1
    private val drumPads = listOf(
        DrumPad("BUMBO", 36, 0xFFEF5350.toInt()),
        DrumPad("CAIXA", 38, 0xFFFFA726.toInt()),
        DrumPad("HI-HAT", 42, 0xFFFFD54F.toInt()),
        DrumPad("PALMA", 39, 0xFF66BB6A.toInt()),
        DrumPad("TOM 1", 43, 0xFF4285F4.toInt()),
        DrumPad("TOM 2", 47, 0xFF26C6DA.toInt()),
        DrumPad("TOM 3", 50, 0xFF5C6BC0.toInt()),
        DrumPad("TOM 4", 45, 0xFF7986CB.toInt()),
        DrumPad("CRASH", 49, 0xFFAB47BC.toInt()),
        DrumPad("RIDE", 51, 0xFF7E57C2.toInt()),
        DrumPad("TAMBORIM", 54, 0xFF26A69A.toInt()),
        DrumPad("VIBRASLAP", 58, 0xFF8793A3.toInt()),
        DrumPad("COWBELL", 56, 0xFF73B5FF.toInt()),
        DrumPad("MARACAS", 70, 0xFF57CDB0.toInt()),
        DrumPad("BELL", 53, 0xFFCF9B37.toInt()),
        DrumPad("SHAKER", 82, 0xFF9B87F5.toInt())
    )

    private val REQUEST_PAD_AUDIO = 4107
    private val REQUEST_SOUNDFONT_IMPORT = 4112
    private val REQUEST_VIDEO_CAPTURE = 4110
    private val REQUEST_SYNC_WAV = 4111
    private val MAX_PAD_AUDIO_SECONDS = 10

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()
    private fun rounded(fill: Int, stroke: Int = 0, strokeW: Int = 0, r: Int = 18) =
        GradientDrawable().apply {
            setColor(fill)
            cornerRadius = dp(r).toFloat()
            if (strokeW > 0) setStroke(dp(strokeW), stroke)
        }

    private fun shadeColor(color: Int, factor: Float): Int = Color.rgb(
        (Color.red(color) * factor).toInt().coerceIn(0, 255),
        (Color.green(color) * factor).toInt().coerceIn(0, 255),
        (Color.blue(color) * factor).toInt().coerceIn(0, 255)
    )

    private fun gradientSurface(
        top: Int,
        bottom: Int,
        stroke: Int = Color.TRANSPARENT,
        strokeWidth: Int = 0,
        radius: Int = 18
    ) = GradientDrawable(
        GradientDrawable.Orientation.TL_BR,
        intArrayOf(top, bottom)
    ).apply {
        cornerRadius = dp(radius).toFloat()
        if (strokeWidth > 0) setStroke(dp(strokeWidth), stroke)
    }

    private fun accentSurface(color: Int, radius: Int = 12) = GradientDrawable(
        GradientDrawable.Orientation.TL_BR,
        intArrayOf(
            mixColor(color, Color.parseColor("#29394A"), 0.30f),
            mixColor(color, Color.parseColor("#151F2A"), 0.22f)
        )
    ).apply {
        cornerRadius = dp(radius).toFloat()
        setStroke(dp(1), mixColor(color, Color.parseColor("#A9BED4"), 0.72f))
    }

    private fun padColor(index: Int): Int =
        customPadColors[index] ?: drumPads[index].color

    private fun mixColor(foreground: Int, background: Int, amount: Float): Int {
        val a = amount.coerceIn(0f, 1f)
        return Color.rgb(
            (Color.red(foreground) * a + Color.red(background) * (1f - a)).toInt(),
            (Color.green(foreground) * a + Color.green(background) * (1f - a)).toInt(),
            (Color.blue(foreground) * a + Color.blue(background) * (1f - a)).toInt()
        )
    }

    private fun contrastingTextColor(color: Int): Int {
        val brightness = (Color.red(color) * 299 +
            Color.green(color) * 587 + Color.blue(color) * 114) / 1000
        return if (brightness >= 148) Color.parseColor("#101722") else Color.WHITE
    }

    private fun colorButtonSurface(color: Int, selected: Boolean = false, radius: Int = 12): GradientDrawable {
        val dark = Color.parseColor("#0D131C")
        val strength = if (selected) 0.92f else 0.78f
        val upper = mixColor(color, Color.WHITE, if (selected) 0.16f else 0.08f)
        val lower = shadeColor(color, if (selected) 0.78f else 0.68f)
        return GradientDrawable(
            GradientDrawable.Orientation.TL_BR,
            intArrayOf(mixColor(upper, dark, strength), mixColor(lower, dark, strength))
        ).apply {
            cornerRadius = dp(radius).toFloat()
            setStroke(dp(if (selected) 2 else 1),
                mixColor(color, Color.WHITE, if (selected) 0.78f else 0.48f))
        }
    }

    private fun padBackground(color: Int, editing: Boolean): android.graphics.drawable.StateListDrawable {
        fun face(pressed: Boolean): GradientDrawable = GradientDrawable(
            GradientDrawable.Orientation.TL_BR,
            if (pressed) intArrayOf(shadeColor(color, 0.84f), shadeColor(color, 0.60f))
            else intArrayOf(shadeColor(color, 1.12f), shadeColor(color, 0.78f))
        ).apply {
            cornerRadius = dp(13).toFloat()
            setStroke(
                dp(if (editing || pressed) 2 else 1),
                if (editing || pressed) Color.WHITE
                else mixColor(color, Color.WHITE, 0.72f)
            )
        }

        return android.graphics.drawable.StateListDrawable().apply {
            addState(intArrayOf(android.R.attr.state_pressed), face(true))
            addState(intArrayOf(android.R.attr.state_focused), face(true))
            addState(intArrayOf(), face(false))
        }
    }

    private fun padAnimationGradient(color: Int, editing: Boolean): GradientDrawable =
        GradientDrawable(
            GradientDrawable.Orientation.TL_BR,
            intArrayOf(shadeColor(color, 1.12f), shadeColor(color, 0.78f))
        ).apply {
            cornerRadius = dp(13).toFloat()
            setStroke(
                dp(if (editing) 2 else 1),
                if (editing) Color.WHITE else mixColor(color, Color.WHITE, 0.72f)
            )
        }

    private data class PadAnimationOption(
        val mode: Int,
        val title: String,
        val description: String
    )

    private val padAnimationOptions = listOf(
        PadAnimationOption(0, "Estático", "Mantém as cores originais sem movimento."),
        PadAnimationOption(1, "Respiração", "Todos os pads brilham suavemente ao mesmo tempo."),
        PadAnimationOption(2, "Onda horizontal", "O brilho percorre os pads da esquerda para a direita."),
        PadAnimationOption(3, "Pulso sequencial", "Um pad por vez recebe um destaque luminoso."),
        PadAnimationOption(4, "Contratempo", "Grupos alternados acendem em um ritmo suave."),
        PadAnimationOption(5, "Cascata", "O brilho desce pelas colunas em sequência.")
    )

    private fun padAnimationIntensity(mode: Int, phase: Float, index: Int, columns: Int): Float {
        if (mode == 0) return 0f
        val safeColumns = columns.coerceAtLeast(1)
        val total = if (safeColumns == 4) 16 else 4
        val row = index / safeColumns
        val column = index % safeColumns
        val wave = { value: Float ->
            ((kotlin.math.sin(value.toDouble()).toFloat() + 1f) * 0.5f).coerceIn(0f, 1f)
        }
        return when (mode) {
            1 -> 0.035f + wave(phase) * 0.10f
            2 -> 0.025f + wave(phase * 1.15f - index * 0.62f) * 0.22f
            3 -> {
                val cycle = ((phase / (Math.PI.toFloat() * 2f)) * total.toFloat() * 0.72f) % total.toFloat()
                val rawDistance = kotlin.math.abs(index.toFloat() - cycle)
                val distance = minOf(rawDistance, total.toFloat() - rawDistance)
                (1f - distance / 1.65f).coerceIn(0f, 1f) * 0.25f
            }
            4 -> {
                val group = (row + column) % 2
                0.02f + wave(phase * 1.65f + group * Math.PI.toFloat()) * 0.18f
            }
            5 -> 0.025f + wave(phase * 1.10f - column * 0.90f - row * 0.22f) * 0.21f
            else -> 0f
        }
    }

    private inner class PadAnimationPreviewView(context: Context) : View(context) {
        var mode: Int = padAnimationMode
            set(value) { field = value.coerceIn(0, 5); invalidate() }
        private var phase = 0f
        private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        private val animator = ValueAnimator.ofFloat(0f, (Math.PI * 2.0).toFloat()).apply {
            duration = 2600L
            repeatCount = ValueAnimator.INFINITE
            interpolator = android.view.animation.LinearInterpolator()
            addUpdateListener {
                phase = it.animatedValue as Float
                invalidate()
            }
        }

        init {
            minimumHeight = dp(112)
            background = rounded(Color.parseColor("#0C1521"), Color.parseColor("#30445B"), 1, 13)
        }

        override fun onAttachedToWindow() {
            super.onAttachedToWindow()
            if (!animator.isStarted) animator.start()
        }

        override fun onDetachedFromWindow() {
            animator.cancel()
            super.onDetachedFromWindow()
        }

        override fun onDraw(canvas: Canvas) {
            super.onDraw(canvas)
            val gap = dp(8).toFloat()
            val outer = dp(9).toFloat()
            val cellWidth = ((width.toFloat() - outer * 2f - gap) / 2f).coerceAtLeast(1f)
            val cellHeight = ((height.toFloat() - outer * 2f - gap) / 2f).coerceAtLeast(1f)
            val colors = intArrayOf(
                padColor(0), padColor(2), padColor(4), padColor(7)
            )
            for (index in 0 until 4) {
                val x = outer + (index % 2) * (cellWidth + gap)
                val y = outer + (index / 2) * (cellHeight + gap)
                val intensity = padAnimationIntensity(mode, phase, index, 2)
                val color = mixColor(colors[index], Color.WHITE, intensity)
                paint.color = color
                paint.style = Paint.Style.FILL
                val rect = RectF(x, y, x + cellWidth, y + cellHeight)
                canvas.drawRoundRect(rect, dp(10).toFloat(), dp(10).toFloat(), paint)
                paint.color = mixColor(color, Color.WHITE, 0.58f)
                paint.style = Paint.Style.STROKE
                paint.strokeWidth = dp(1).toFloat()
                canvas.drawRoundRect(rect, dp(10).toFloat(), dp(10).toFloat(), paint)
            }
        }
    }

    private fun padAnimationName(mode: Int = padAnimationMode): String =
        padAnimationOptions.firstOrNull { it.mode == mode }?.title ?: "Onda horizontal"

    private fun updatePadAnimationStatusLabel() {
        padAnimationStatusLabel?.text = "VISUAL · " + padAnimationName().uppercase(Locale.ROOT)
    }

    private fun loadPadAnimationMode() {
        padAnimationMode = padPreferences.getInt("pad_animation_mode", 2).coerceIn(0, 5)
        updatePadAnimationStatusLabel()
    }

    private fun canAnimatePadColors(): Boolean =
        activityVisible && !activityDestroyed && mainScreen == 0 &&
            drumMode && !drumPresetLibraryVisible && padAnimationMode != 0 &&
            drumPadGradients.isNotEmpty()

    private fun updatePadAnimationLoop() {
        if (canAnimatePadColors()) {
            if (!padAnimationLoopActive) {
                padAnimationLoopActive = true
                padAnimationEpochMs = android.os.SystemClock.uptimeMillis()
                ui.removeCallbacks(padAnimationTick)
                ui.post(padAnimationTick)
            }
        } else {
            stopPadAnimationLoop()
        }
    }

    private fun stopPadAnimationLoop() {
        ui.removeCallbacks(padAnimationTick)
        padAnimationLoopActive = false
        drumPadGradients.forEach { (index, gradient) ->
            val base = padColor(index)
            gradient.setColors(intArrayOf(shadeColor(base, 1.12f), shadeColor(base, 0.78f)))
            gradient.invalidateSelf()
        }
        drumPadViews.values.forEach { pad ->
            pad.scaleX = 1f
            pad.scaleY = 1f
        }
    }

    private fun applyPadAnimationFrame() {
        val elapsed = (android.os.SystemClock.uptimeMillis() - padAnimationEpochMs).coerceAtLeast(0L)
        val phase = elapsed / 1000f * 2.35f
        drumPadGradients.forEach { (index, gradient) ->
            val base = padColor(index)
            val intensity = padAnimationIntensity(padAnimationMode, phase, index, 4)
            val lit = mixColor(base, Color.WHITE, intensity)
            gradient.setColors(intArrayOf(shadeColor(lit, 1.12f), shadeColor(lit, 0.78f)))
            gradient.invalidateSelf()
        }
    }

    private fun showPadAnimationGallery() {
        var selectedMode = padAnimationMode
        val content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(14), dp(8), dp(14), dp(10))
        }
        content.addView(label(
            "Esta galeria anima os pads na tela. Para escolher efeitos que acontecem nos LEDs físicos do SMK-37, abra ILUMINAÇÃO DO SMK na Central de Configurações.",
            10, muted, false
        ).apply { setPadding(dp(2), 0, dp(2), dp(9)) })

        val previewCard = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = rounded(Color.parseColor("#142235"), Color.parseColor("#36516D"), 1, 14)
            setPadding(dp(10), dp(9), dp(10), dp(10))
        }
        previewCard.addView(label("PRÉVIA AO VIVO", 9, Color.parseColor("#67D7F0"), true))
        val preview = PadAnimationPreviewView(this)
        preview.mode = selectedMode
        previewCard.addView(preview, LinearLayout.LayoutParams(-1, dp(112)).apply {
            topMargin = dp(7)
        })
        val selectedDescription = label("", 9, muted, false).apply {
            setPadding(dp(2), dp(7), dp(2), 0)
        }
        previewCard.addView(selectedDescription)
        content.addView(previewCard, LinearLayout.LayoutParams(-1, -2).apply {
            bottomMargin = dp(9)
        })

        val optionRows = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        val optionViews = mutableListOf<Pair<Int, TextView>>()
        fun refreshOptions() {
            val selected = padAnimationOptions.first { it.mode == selectedMode }
            selectedDescription.text = selected.title.uppercase(Locale.ROOT) + " · " + selected.description
            optionViews.forEach { (mode, view) ->
                val active = mode == selectedMode
                view.background = if (active)
                    rounded(Color.parseColor("#24465C"), Color.parseColor("#59CBEA"), 2, 11)
                else rounded(Color.parseColor("#182637"), Color.parseColor("#30445B"), 1, 11)
                view.setTextColor(if (active) Color.WHITE else Color.parseColor("#D8E3F0"))
                view.text = (if (active) "✓  " else "") +
                    padAnimationOptions.first { it.mode == mode }.title.uppercase(Locale.ROOT)
            }
            preview.mode = selectedMode
        }

        for (chunk in padAnimationOptions.chunked(2)) {
            val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
            chunk.forEach { option ->
                val optionView = tile(option.title.uppercase(Locale.ROOT), 9).apply {
                    gravity = Gravity.CENTER
                    minHeight = dp(43)
                    setOnClickListener {
                        selectedMode = option.mode
                        refreshOptions()
                    }
                }
                optionViews.add(option.mode to optionView)
                row.addView(optionView, LinearLayout.LayoutParams(0, dp(46), 1f).apply {
                    setMargins(dp(3), dp(3), dp(3), dp(3))
                })
            }
            if (chunk.size == 1) row.addView(View(this), LinearLayout.LayoutParams(0, dp(46), 1f))
            optionRows.addView(row)
        }
        content.addView(optionRows)
        refreshOptions()

        val scroll = ScrollView(this).apply {
            isFillViewport = true
            isVerticalScrollBarEnabled = false
            addView(content, android.view.ViewGroup.LayoutParams(-1, -2))
        }
        val dialog = AlertDialog.Builder(this)
            .setTitle("DRUM PADS · ANIMAÇÕES")
            .setView(scroll)
            .setNegativeButton("CANCELAR", null)
            .setPositiveButton("APLICAR", null)
            .create()
        dialog.setOnShowListener {
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                padAnimationMode = selectedMode
                padPreferences.edit().putInt("pad_animation_mode", padAnimationMode).apply()
                updatePadAnimationLoop()
                updatePadAnimationStatusLabel()
                Toast.makeText(
                    this,
                    "Animação aplicada: " + padAnimationOptions.first { it.mode == selectedMode }.title,
                    Toast.LENGTH_SHORT
                ).show()
                dialog.dismiss()
            }
        }
        dialog.show()
    }

    override fun onCreate(s: Bundle?) {
        super.onCreate(s)
        liveProfile = getSharedPreferences("keys_worship_ui", MODE_PRIVATE)
            .getBoolean("profile_live", false)
        selectedToneCategory = toneUiPreferences.getString("last_category", "PIANO")
            ?.takeIf {
                it in setOf(
                    "WORSHIP", "SOLOS", "ELETRÔNICO", "BLUES", "AMBIENTES",
                    "PIANO", "ELÉTRICOS", "ÓRGÃOS", "GUITARRAS", "BAIXOS",
                    "CORDAS", "METAIS", "SOPROS", "SYNTH", "OUTROS", "TODOS"
                )
            } ?: "PIANO"
        selectedToneCategoryGroup = toneUiPreferences.getString("last_category_group", null)
            ?.takeIf { it == "ESTILOS" || it == "INSTRUMENTOS" }
            ?: if (selectedToneCategory in setOf("WORSHIP", "SOLOS", "ELETRÔNICO", "BLUES", "AMBIENTES")) "ESTILOS"
               else "INSTRUMENTOS"
        selectedSynthFamily = toneUiPreferences.getString("last_synth_family", "LEADS")
            ?.takeIf { it in setOf("LEADS", "PADS", "FX", "TODOS") }
            ?: "LEADS"
        ensurePadBankInitialized(liveProfile, migrateLegacy = true)
        loadPadAnimationMode()
        requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE
        padSensitivity = responsePreferences.getFloat("pad_sensitivity", 1.0f).coerceIn(0.25f, 1.5f)
        loadProfilePerformance(liveProfile)
        loadUserTonePresets(liveProfile)
        loadProfileEffects(liveProfile)
        velocityCurve = responsePreferences.getInt("velocity_curve", 1).coerceIn(0, 2)
        audioBufferMode = responsePreferences.getInt("audio_buffer_mode", 0)
            .let { if (it in 0..4) it else 0 }
        loadWheelSettings()
        loadPerformanceControlSettings()
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        setVolumeControlStream(AudioManager.STREAM_MUSIC)
        requestMusicAudioFocus()
        outputChoices = queryOutputChoices()
        lastDetectedSmkAudioOutputId = preferredKeyboardOutputId() ?: -1
        // A arquitetura de áudio não depende do tamanho da tela: todos os aparelhos
        // tentam AAudio primeiro e usam AudioTrack somente se o stream não iniciar
        // ou se o callback nativo não começar a processar áudio.
        // Comportamento original: o Android escolhe automaticamente a saída de mídia.
        // Com o SMK USB conectado, o sistema pode encaminhar o áudio para a saída AUDIO
        // do teclado; o alto-falante continua disponível no seletor.
        // AUTO não fixa o ID USB do SMK. O Android encaminha a mídia para
        // a rota ativa (incluindo o USB/P2 do controlador quando ele é o destino do sistema).
        selectedOutputDeviceId = -1
        outputManuallySelected = false
        audioManager?.registerAudioDeviceCallback(audioDeviceCallback, ui)
        @Suppress("DEPRECATION")
        window.decorView.systemUiVisibility = View.SYSTEM_UI_FLAG_FULLSCREEN or
            View.SYSTEM_UI_FLAG_HIDE_NAVIGATION or View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY or
            View.SYSTEM_UI_FLAG_LAYOUT_STABLE
        setContentView(buildUi())
        uiCreated = true
        updatePadAnimationStatusLabel()
        loadKnobSettings()
        loadFaderSettings()
        loadPerformanceActionBindings()
        validatePhysicalControlBindings()
        NativeSynth.setBursts(audioBufferMode) // AUTO inicia no menor burst e se adapta aos XRuns
        status("Carregando sons...", false)
        // MIDI e motor de áudio são serviços independentes. Descobrir o SMK
        // aqui evita mostrar "Conecte o SMK" quando o áudio ainda está inicializando.
        startMidi()

        Thread {
            var startupError: String? = null
            var ok = false
            var outputOk = false
            var startupSoundFonts: List<SoundFontPack> = emptyList()
            try {
                val gm = copyAsset("GeneralUser-GS.sf2")
                val kw = copyAsset("KawaiStereoGrand.sf3")
                gmSoundFontPath = gm
                kawaiSoundFontPath = kw

                // Estratégia universal por capacidade real, não por categoria do aparelho:
                // 1) tenta AAudio no celular, tablet ou Chromebook compatível;
                // 2) confirma que o callback está realmente renderizando;
                // 3) se falhar, reinicia o motor e usa AudioTrack pelo mixer Android.
                // Tablets Android podem manter o callback AAudio ativo mesmo quando a
                // rota USB muda e o fluxo deixa de chegar à saída física. Neles usamos
                // AudioTrack desde o início: o mixer do Android administra USB, P2 e alto-falantes.
                // Se uma saída USB já estiver presente, seleciona modo seguro antes de abrir AAudio.
                try { NativeSynth.setSafeRouting(usbAudioOutputPresent()) } catch (_: Exception) { }
                // Celulares usam AAudio primeiro para manter baixa latência.
                // Tablets usam AudioTrack por compatibilidade com a política de mídia Android.
                // Em AUTO, nunca fixamos o ID USB: o Android gerencia a rota ativa,
                // inclusive a saída USB/P2 do SMK quando ela é escolhida pelo sistema.
                val preferTabletMixer = resources.configuration.smallestScreenWidthDp >= 600
                val aaudioStarted = if (preferTabletMixer) false else NativeSynth.start(gm, kw, -1)
                var aaudioHealthy = false
                if (aaudioStarted) {
                    val callbacksBefore = audioCallbackCount()
                    Thread.sleep(650)
                    val callbacksAfter = audioCallbackCount()
                    aaudioHealthy = callbacksAfter > callbacksBefore
                }

                if (aaudioHealthy) {
                    ok = true
                    outputOk = true
                    useAudioTrackBackend = false
                } else {
                    // Descarta completamente a tentativa anterior antes do fallback.
                    if (aaudioStarted) NativeSynth.stop()
                    val trackEngineStarted = NativeSynth.start(gm, kw, -2)
                    if (trackEngineStarted) {
                        useAudioTrackBackend = true
                        ok = true
                        outputOk = startTabletAudioTrack()
                    } else {
                        startupError = if (aaudioStarted)
                            "AAudio iniciou, mas não entregou callbacks; AudioTrack também não iniciou"
                        else if (preferTabletMixer)
                            "O mixer de áudio Android não conseguiu iniciar no tablet"
                        else
                            "AAudio e AudioTrack não conseguiram iniciar o sintetizador"
                    }
                }
            } catch (error: Exception) {
                startupError = error.message ?: error.javaClass.simpleName
                ok = false
                outputOk = false
            }
            if (ok && outputOk) {
                startupSoundFonts = restoreSavedSoundFontsNative()
            }
            ui.post {
                if (ok && outputOk) {
                    soundFontPacks.clear()
                    soundFontPacks.addAll(startupSoundFonts)
                    ready = true
                    startAudioEngineService()
                    val startupActiveRoute = NativeSynth.activeOutputDeviceId()
                    if (startupActiveRoute > 0) lastWorkingOutputDeviceId = startupActiveRoute
                    lastBackendCallbackCount = audioCallbackCount()
                    lastAudioTrackCallbackCount = lastBackendCallbackCount
                    backendStalledPolls = 0
                    if (drumMode) NativeSynth.drumKit(drumKits[selectedDrumKit].program)
                    else applyActiveTone()
                    NativeSynth.gain(masterLevel * audioFocusScale)
                    NativeSynth.setDrumVolume(drumLevel)
                    NativeSynth.setPad(padEnabled, padVolume)
                    NativeSynth.setEffects(reverbLevel, delayLevel, reverbEnabled, delayEnabled)
                    NativeSynth.setPadEffects(padReverbLevel, padDelayLevel, padReverbEnabled, padDelayEnabled)
                    NativeSynth.setToneShaping(toneCutoff, toneDrive)
                    NativeSynth.setToneEq(toneEqLow, toneEqMid, toneEqHigh)
                    NativeSynth.setMasterCompressor(masterCompressor)
                    NativeSynth.setChorus(toneChorus)
                    NativeSynth.setDelayTimeMs(currentDelayTimeMs())
                    restoreSavedPadSamples()

                    if (!outputManuallySelected) {
                        outputChoices = queryOutputChoices()
                        selectedOutputDeviceId = -1
                    }
                    if (outputManuallySelected && selectedOutputDeviceId > 0) {
                        requestOutputRoute(
                            selectedOutputDeviceId,
                            "Saída solicitada · ${selectedOutputLabel()}"
                        )
                    } else {
                        val smkOutputId = preferredKeyboardOutputId()
                        lastDetectedSmkAudioOutputId = smkOutputId ?: -1
                        val routeDescription = when {
                            smkOutputId != null ->
                                "Áudio preparado · SMK detectado · rota automática Android"
                            useAudioTrackBackend ->
                                "Áudio preparado · mixer Android · rota automática"
                            else ->
                                "Áudio preparado · AAudio compartilhado · rota automática"
                        }
                        // O Android decide a rota automática; não prendemos o stream ao ID USB.
                        status(routeDescription, true)
                    }
                    // As animações são visuais e não podem depender do backend de áudio.
                    updatePadAnimationLoop()
                    if (!getSharedPreferences("keys_worship_ui", MODE_PRIVATE)
                            .getBoolean("first_run_guide_seen", false)) {
                        ui.postDelayed({
                            if (!activityDestroyed && !isFinishing && ready) showHelpDialog(true)
                        }, 700)
                    }
                } else {
                    status(
                        "Não foi possível iniciar a saída de áudio neste aparelho",
                        false
                    )
                    info.text = startupError ?: NativeSynth.info()
                    Toast.makeText(
                        this,
                        "Falha ao carregar o mecanismo de áudio. Abra AJUDA para ver os passos.",
                        Toast.LENGTH_LONG
                    ).show()
                }
            }
        }.start()
        tick()
    }

    private fun startAudioEngineService() {
        val serviceIntent = Intent(this, AudioEngineService::class.java)
            .setAction(AudioEngineService.ACTION_KEEP_ALIVE)
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) startForegroundService(serviceIntent)
            else startService(serviceIntent)
        } catch (_: Exception) {
            if (::statusLabel.isInitialized) {
                status("Áudio ativo · proteção em segundo plano indisponível", false)
            }
        }
    }

    private fun stopAudioSession() {
        try {
            if (ready) {
                NativeSynth.gain(0f)
                NativeSynth.panic()
            }
        } catch (_: Exception) { }
        releaseMusicAudioFocus()
        releasePhysicalMidiState()
        synthPianoKeyboard?.releaseAll()
        closeMidi()
        stopTabletAudioTrack()
        try { NativeSynth.stop() } catch (_: Exception) { }
        ready = false
        stopService(Intent(this, AudioEngineService::class.java))
        Toast.makeText(
            this,
            "Áudio liberado. Você já pode usar o som do Android.",
            Toast.LENGTH_LONG
        ).show()
        finishAffinity()
    }

    private fun releaseMusicAudioFocus() {
        val manager = audioManager
        val request = audioFocusRequest
        if (manager != null && request != null) {
            try { manager.abandonAudioFocusRequest(request) } catch (_: Exception) { }
        }
        audioFocusRequest = null
        audioFocusHeld = false
        audioFocusScale = 1.0f
    }

    private fun requestMusicAudioFocus() {
        audioManager = getSystemService(AUDIO_SERVICE) as AudioManager
        if (audioFocusHeld && audioFocusRequest != null) return
        audioFocusRequest?.let { previous ->
            try { audioManager?.abandonAudioFocusRequest(previous) } catch (_: Exception) { }
        }
        val attributes = AudioAttributes.Builder()
            .setUsage(AudioAttributes.USAGE_MEDIA)
            .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
            .build()
        val request = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN)
            .setAudioAttributes(attributes)
            .setAcceptsDelayedFocusGain(false)
            .setOnAudioFocusChangeListener { change ->
                when (change) {
                    AudioManager.AUDIOFOCUS_GAIN -> {
                        audioFocusHeld = true
                        audioFocusScale = 1.0f
                        if (ready) NativeSynth.gain(masterLevel)
                        if (uiCreated && !activityDestroyed) status("Foco de áudio recuperado", true)
                    }
                    AudioManager.AUDIOFOCUS_LOSS_TRANSIENT_CAN_DUCK -> {
                        audioFocusHeld = true
                        audioFocusScale = 0.20f
                        if (ready) NativeSynth.gain(masterLevel * audioFocusScale)
                    }
                    AudioManager.AUDIOFOCUS_LOSS_TRANSIENT,
                    AudioManager.AUDIOFOCUS_LOSS -> {
                        audioFocusHeld = false
                        audioFocusScale = 0.0f
                        if (ready) NativeSynth.gain(0f)
                        if (uiCreated && !activityDestroyed) status("Áudio pausado temporariamente por outro aplicativo", false)
                    }
                }
            }
            .build()
        audioFocusRequest = request
        val result = audioManager?.requestAudioFocus(request)
        if (result != AudioManager.AUDIOFOCUS_REQUEST_GRANTED) {
            audioFocusHeld = false
            audioFocusScale = 0.0f
        } else {
            audioFocusHeld = true
            audioFocusScale = 1.0f
        }
    }

    /** True when Android currently exposes a USB audio output endpoint. */
    private fun usbAudioOutputPresent(): Boolean {
        val manager = audioManager ?: (getSystemService(AUDIO_SERVICE) as AudioManager)
        return try {
            manager.getDevices(AudioManager.GET_DEVICES_OUTPUTS).any {
                it.type == AudioDeviceInfo.TYPE_USB_DEVICE ||
                    it.type == AudioDeviceInfo.TYPE_USB_HEADSET ||
                    it.type == AudioDeviceInfo.TYPE_USB_ACCESSORY
            }
        } catch (_: Exception) {
            false
        }
    }

    private fun audioCallbackCount(): Long {
        return try {
            Regex("CB:(\\d+)")
                .find(NativeSynth.info())
                ?.groupValues?.getOrNull(1)
                ?.toLongOrNull() ?: 0L
        } catch (_: Exception) {
            0L
        }
    }

    private fun actualTabletRouteId(track: AudioTrack): Int {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.M) return -1
        return try { track.routedDevice?.id ?: -1 } catch (_: Exception) { -1 }
    }

    /** A preferência do AudioTrack não garante a rota física efetiva. */
    private fun updateTabletRouteSnapshot(track: AudioTrack, requestedDeviceId: Int) {
        val actual = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) try { track.routedDevice } catch (_: Exception) { null } else null
        val preferred = try { track.preferredDevice } catch (_: Exception) { null }
        lastTabletActualRouteId = actual?.id ?: -1
        val actualText = actual?.let { "${it.productName} (ID ${it.id})" } ?: "rota não informada pelo Android"
        lastTabletRouteRequestStatus = when {
            requestedDeviceId > 0 && actual?.id == requestedDeviceId -> "Rota confirmada: $actualText"
            requestedDeviceId > 0 -> "Preferência solicitada: ${preferred?.productName ?: "ID $requestedDeviceId"}; rota real: $actualText (não confirmada)"
            else -> "Automático · rota real: $actualText"
        }
    }

    private fun waitForTabletRoute(track: AudioTrack, requestedDeviceId: Int, timeoutMs: Long = 650L): Int {
        var actual = actualTabletRouteId(track)
        if (requestedDeviceId > 0 && Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            val start = android.os.SystemClock.elapsedRealtime()
            while (actual != requestedDeviceId && android.os.SystemClock.elapsedRealtime() - start < timeoutMs) {
                android.os.SystemClock.sleep(50L)
                actual = actualTabletRouteId(track)
            }
        }
        updateTabletRouteSnapshot(track, requestedDeviceId)
        return actual
    }

    @Suppress("DEPRECATION")
    private fun installTabletRoutingListener(track: AudioTrack) {
        // AudioTrack.OnRoutingChangedListener existe desde API 23; a interface
        // AudioRouting mais nova chegou na API 24. Mantém compatibilidade com M.
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.M) return
        val listener = AudioTrack.OnRoutingChangedListener { changedTrack ->
            if (tabletAudioTrack === track && changedTrack === track) {
                val preferredId = try { track.preferredDevice?.id ?: -1 } catch (_: Exception) { -1 }
                updateTabletRouteSnapshot(track, preferredId)
                ui.post { if (tabletAudioTrack === track && !activityDestroyed) { updateOutputButton(); updateLivePerformanceInfo() } }
            }
        }
        try { track.addOnRoutingChangedListener(listener, ui); tabletAudioRoutingListener = listener }
        catch (error: Exception) { lastTabletRouteRequestStatus = "Monitor de rota indisponível: ${error.message}" }
    }

    private fun startTabletAudioTrack(): Boolean {
        var requestedRouteDeviceId = -1
        val sampleRate = NativeSynth.sampleRate().coerceIn(8000, 192000)
        val channelMask = AudioFormat.CHANNEL_OUT_STEREO
        val encoding = AudioFormat.ENCODING_PCM_16BIT
        val minimum = AudioTrack.getMinBufferSize(sampleRate, channelMask, encoding)
        if (minimum <= 0) return false

        val track = try {
            AudioTrack.Builder()
                .setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_MEDIA)
                        .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                        .build()
                )
                .setAudioFormat(
                    AudioFormat.Builder()
                        .setSampleRate(sampleRate)
                        .setChannelMask(channelMask)
                        .setEncoding(encoding)
                        .build()
                )
                // Evita o buffer excessivo de 8 KB que aumentava a latência no fallback.
                // Parte do mínimo reportado pelo Android, com piso de 512 frames estéreo.
                .setBufferSizeInBytes(maxOf(minimum, 2048))
                .setTransferMode(AudioTrack.MODE_STREAM)
                .build()
        } catch (_: Exception) {
            return false
        }

        if (track.state != AudioTrack.STATE_INITIALIZED) {
            track.release()
            return false
        }

        try {
            val manager = audioManager ?: (getSystemService(AUDIO_SERVICE) as AudioManager)
            // USB-C expõe MIDI e USB Audio em endpoints independentes. O áudio
            // sintetizado pelo app segue para o USB Audio do SMK e daí ao AUDIO P2.
            val targetDeviceId =
                if (outputManuallySelected && selectedOutputDeviceId > 0) selectedOutputDeviceId else -1
            requestedRouteDeviceId = targetDeviceId
            val preferred = if (targetDeviceId > 0) manager.getDevices(AudioManager.GET_DEVICES_OUTPUTS).firstOrNull { it.id == targetDeviceId } else null
            if (targetDeviceId > 0 && preferred == null) {
                lastTabletRouteRequestStatus = "Dispositivo solicitado (ID $targetDeviceId), mas ausente na enumeração atual"
            } else if (preferred != null) {
                val accepted = try { track.setPreferredDevice(preferred) } catch (error: Exception) {
                    lastTabletRouteRequestStatus = "setPreferredDevice falhou: ${error.message}"; false
                }
                if (!accepted) {
                    lastTabletRouteRequestStatus = "Android recusou a preferência para ${preferred.productName}; usando rota padrão"
                    try { track.setPreferredDevice(null) } catch (_: Exception) { }
                }
            } else lastTabletRouteRequestStatus = "Preferência automática do Android"
            track.play()
            // A aceitação da preferência não comprova o destino: consulta routedDevice.
            if (preferred != null) try { track.setPreferredDevice(preferred) } catch (_: Exception) { }
        } catch (_: Exception) {
            try { track.release() } catch (_: Exception) { }
            return false
        }

        if (!NativeSynth.activateAudioTrackOutput()) {
            try { track.pause(); track.flush(); track.stop() } catch (_: Exception) { }
            try { track.release() } catch (_: Exception) { }
            return false
        }

        tabletAudioTrack = track
        installTabletRoutingListener(track)
        tabletTrackRunning = true
        val worker = Thread {
            val block = ShortArray(512) // 256 frames, stereo PCM16
            var noProgressWrites = 0
            while (tabletTrackRunning && !Thread.currentThread().isInterrupted) {
                try {
                    NativeSynth.renderPcm(block)
                    var offset = 0
                    var failed = false
                    while (offset < block.size && tabletTrackRunning) {
                        val written = track.write(
                            block, offset, block.size - offset, AudioTrack.WRITE_BLOCKING
                        )
                        when {
                            written > 0 -> {
                                offset += written
                                noProgressWrites = 0
                            }
                            written < 0 -> {
                                failed = true
                                break
                            }
                            else -> {
                                // WRITE_BLOCKING normalmente aguarda espaço. Se o driver
                                // começar a devolver zero continuamente, evita um loop ativo
                                // e aciona a mesma recuperação de rota do USB desconectado.
                                noProgressWrites += 1
                                Thread.sleep(2)
                                if (noProgressWrites >= 150) {
                                    failed = true
                                    break
                                }
                            }
                        }
                    }
                    if (failed) {
                        tabletTrackRunning = false
                        ui.post {
                            if (!activityDestroyed) {
                                status("Saída de áudio interrompida · tentando recuperar a rota", false)
                                scheduleTabletAudioRouteRefresh()
                            }
                        }
                        break
                    }
                } catch (_: Exception) {
                    tabletTrackRunning = false
                    ui.post {
                        if (!activityDestroyed) {
                            status("Falha no fluxo de áudio · tentando recuperar a rota", false)
                            scheduleTabletAudioRouteRefresh()
                        }
                    }
                    break
                }
            }
        }.apply {
            name = "KW-Tablet-AudioTrack"
            isDaemon = true
        }
        tabletTrackThread = worker
        worker.start()
        // A rota só é conferida depois do primeiro envio de PCM pelo worker.
        waitForTabletRoute(track, requestedRouteDeviceId, 650L)
        return true
    }

    private fun setTabletAudioRoute(deviceId: Int): Boolean {
        val track = tabletAudioTrack ?: return false
        val preferred = if (deviceId > 0) {
            val manager = audioManager ?: (getSystemService(AUDIO_SERVICE) as AudioManager)
            manager.getDevices(AudioManager.GET_DEVICES_OUTPUTS).firstOrNull { it.id == deviceId } ?: run {
                lastTabletRouteRequestStatus = "Saída solicitada (ID $deviceId) não está mais conectada"; return false
            }
        } else null
        return try {
            val accepted = track.setPreferredDevice(preferred)
            if (!accepted && preferred != null) { lastTabletRouteRequestStatus = "Android recusou a preferência para ${preferred.productName}"; return false }
            val actual = waitForTabletRoute(track, deviceId, 700L)
            if (deviceId > 0) {
                val confirmed = actual == deviceId
                if (!confirmed) lastTabletRouteRequestStatus += " · destino solicitado ainda não é a rota efetiva"
                confirmed
            } else accepted
        } catch (error: Exception) { lastTabletRouteRequestStatus = "Falha ao alterar rota: ${error.message}"; false }
    }

    private fun stopTabletAudioTrack() {
        tabletTrackRunning = false
        val track = tabletAudioTrack
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) tabletAudioRoutingListener?.let { try { track?.removeOnRoutingChangedListener(it) } catch (_: Exception) { } }
        tabletAudioRoutingListener = null
        lastTabletActualRouteId = -1
        // Interrompe o worker e para a escrita bloqueante antes de liberar o track.
        tabletTrackThread?.interrupt()
        try { track?.pause(); track?.flush(); track?.stop() } catch (_: Exception) { }
        val worker = tabletTrackThread
        try { worker?.join(1800) } catch (_: InterruptedException) {
            Thread.currentThread().interrupt()
        }
        if (worker?.isAlive == true) {
            android.util.Log.e("KeysWorship", "AudioTrack worker não encerrou; release será usado para desbloquear write")
            try { track?.release() } catch (_: Exception) { }
            try { worker.join(800) } catch (_: InterruptedException) { Thread.currentThread().interrupt() }
        } else {
            try { track?.release() } catch (_: Exception) { }
        }
        if (worker?.isAlive == true) android.util.Log.e("KeysWorship", "AudioTrack worker ainda ativo após release")
        tabletTrackThread = null
        tabletAudioTrack = null
    }

    private val audioDeviceCallback = object : AudioDeviceCallback() {
        override fun onAudioDevicesAdded(addedDevices: Array<out AudioDeviceInfo>) {
            ui.removeCallbacks(audioDeviceChangeTask)
            ui.postDelayed(audioDeviceChangeTask, 300L)
        }

        override fun onAudioDevicesRemoved(removedDevices: Array<out AudioDeviceInfo>) {
            ui.removeCallbacks(audioDeviceChangeTask)
            ui.postDelayed(audioDeviceChangeTask, 450L)
        }
    }

    private fun requestAutomaticAudioRoute(deviceId: Int, reason: String) {
        if (activityDestroyed || !ready || outputManuallySelected) return
        if (useAudioTrackBackend) {
            scheduleTabletAudioRouteRefresh()
            return
        }

        val requestId = outputRouteRequest.incrementAndGet()
        try {
            outputRouteExecutor.execute routeTask@{
                if (activityDestroyed || requestId != outputRouteRequest.get()) return@routeTask
                val target = if (deviceId > 0) deviceId else -1
                var routeOk = try { NativeSynth.setOutputDevice(target) } catch (_: Exception) { false }
                if (!routeOk && target > 0) {
                    // Se o endpoint USB desaparecer entre a consulta e a abertura,
                    // não preserve um ID morto: reabra imediatamente a rota padrão.
                    routeOk = try { NativeSynth.setOutputDevice(-1) } catch (_: Exception) { false }
                }
                if (!routeOk && target <= 0) {
                    val speakerId = internalSpeakerDeviceId()
                    if (speakerId > 0) {
                        routeOk = try { NativeSynth.setOutputDevice(speakerId) } catch (_: Exception) { false }
                    }
                }
                val activeId = try { NativeSynth.activeOutputDeviceId() } catch (_: Exception) { 0 }
                val requestedId = try { NativeSynth.requestedOutputDeviceId() } catch (_: Exception) { -1 }
                if (routeOk && activeId > 0) lastWorkingOutputDeviceId = activeId
                ui.post {
                    if (activityDestroyed || requestId != outputRouteRequest.get() ||
                        outputManuallySelected) return@post
                    val actuallyOnSmk = deviceId > 0 && activeId == deviceId
                    when {
                        !routeOk -> status("Não foi possível recuperar a saída de áudio · verifique o áudio do Android", false)
                        deviceId > 0 && !actuallyOnSmk ->
                            status("SMK conectado, mas o Android manteve a rota padrão. Confira a saída USB no sistema.", false)
                        deviceId > 0 -> status("Áudio direcionado para a saída P2 do SMK-37", true)
                        else -> status(reason, true)
                    }
                    if (::info.isInitialized) {
                        info.text = lastAudioDiagnostics + " · rota solicitada: " +
                            (if (requestedId > 0) requestedId.toString() else "AUTO") +
                            " · rota ativa: " + activeId
                    }
                    updateOutputButton()
                    updateLivePerformanceInfo()
                }
            }
        } catch (_: java.util.concurrent.RejectedExecutionException) {
            status("Não foi possível renegociar a saída de áudio", false)
        }
    }

    private fun queryOutputChoices(): List<OutputChoice> {
        val manager = audioManager ?: (getSystemService(AUDIO_SERVICE) as AudioManager)
        val devices = manager.getDevices(AudioManager.GET_DEVICES_OUTPUTS)
            .filter {
                it.type != AudioDeviceInfo.TYPE_UNKNOWN &&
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
                    AudioDeviceInfo.TYPE_BUILTIN_SPEAKER -> 3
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
                AudioDeviceInfo.TYPE_BUILTIN_SPEAKER -> "Alto-falante interno"
                AudioDeviceInfo.TYPE_WIRED_HEADSET -> "Fone P2 (com microfone)$suffix"
                AudioDeviceInfo.TYPE_WIRED_HEADPHONES -> "Fone P2$suffix"
                AudioDeviceInfo.TYPE_LINE_ANALOG, AudioDeviceInfo.TYPE_AUX_LINE -> "Saída analógica$suffix"
                AudioDeviceInfo.TYPE_USB_HEADSET -> if (isKeyboard) "Saída AUDIO do SMK · P2 3,5 mm$suffix" else "Saída de áudio USB$suffix"
                AudioDeviceInfo.TYPE_USB_DEVICE, AudioDeviceInfo.TYPE_USB_ACCESSORY ->
                    if (isKeyboard) "Saída AUDIO do SMK · P2 3,5 mm$suffix" else "Saída de áudio USB$suffix"
                AudioDeviceInfo.TYPE_BLUETOOTH_A2DP, AudioDeviceInfo.TYPE_BLUETOOTH_SCO ->
                    "Fone / caixa Bluetooth$suffix"
                else -> "Saída de áudio$suffix"
            }
            OutputChoice(device.id, label)
        }
        return listOf(OutputChoice(-1, "Automático · Android (saída ativa)")) + found
    }

    /**
     * O SMK-37 Pro expõe uma saída USB de áudio separada da entrada/saída MIDI.
     * É essa saída USB que alimenta o conector P2 físico do teclado.
     * Em AUTO, priorizamos esse endpoint enquanto ele estiver conectado.
     */
    private fun isSmkUsbAudioDevice(device: AudioDeviceInfo): Boolean {
        val usbAudio = device.type == AudioDeviceInfo.TYPE_USB_DEVICE ||
            device.type == AudioDeviceInfo.TYPE_USB_HEADSET ||
            device.type == AudioDeviceInfo.TYPE_USB_ACCESSORY
        val product = device.productName.toString()
        return usbAudio && (
            product.contains("SMK", true) ||
            product.contains("M-VAVE", true) ||
            product.contains("M VAVE", true)
        )
    }

    private fun preferredKeyboardOutputId(): Int? {
        val manager = audioManager ?: (getSystemService(AUDIO_SERVICE) as AudioManager)
        return manager.getDevices(AudioManager.GET_DEVICES_OUTPUTS)
            .firstOrNull { isSmkUsbAudioDevice(it) }?.id
    }

    private fun internalSpeakerDeviceId(): Int {
        val manager = audioManager ?: (getSystemService(AUDIO_SERVICE) as AudioManager)
        return manager.getDevices(AudioManager.GET_DEVICES_OUTPUTS)
            .firstOrNull { it.type == AudioDeviceInfo.TYPE_BUILTIN_SPEAKER }
            ?.id ?: 0
    }

    private fun selectedOutputLabel(): String {
        val deviceLabel = outputChoices.firstOrNull { it.deviceId == selectedOutputDeviceId }?.label
        if (selectedOutputDeviceId > 0 && !deviceLabel.isNullOrBlank()) {
            return if (outputManuallySelected) deviceLabel else "Automático · $deviceLabel"
        }
        return "Automático · Android (saída ativa)"
    }

    private fun updateOutputButton() {
        if (!::outputButton.isInitialized) return
        val full = selectedOutputLabel()
        outputButton.contentDescription = full
        outputButton.text = when {
            full.contains("SMK", true) -> "P2"
            full.contains("Automático", true) -> "AUTO"
            full.contains("Bluetooth", true) -> "BT"
            full.contains("Alto-falante", true) -> "SPK"
            full.contains("Fone", true) -> "HP"
            else -> "SAÍDA"
        }
    }

    /**
     * Troca a rota fora da thread de interface. O AAudio pode levar algum tempo para
     * fechar/liberar o dispositivo anterior; a tela e o teclado continuam responsivos.
     * A fila serializa as trocas e descarta pedidos antigos ainda não iniciados.
     */
    private fun requestOutputRoute(deviceId: Int, successMessage: String) {
        val requestId = outputRouteRequest.incrementAndGet()
        if (!ready) {
            status("O áudio ainda está iniciando · a saída será aplicada em seguida", true)
            return
        }
        status("Trocando saída de áudio...", true)
        try {
            outputRouteExecutor.execute routeTask@{
                if (activityDestroyed || requestId != outputRouteRequest.get()) return@routeTask
                if (tabletAudioTrack != null) {
                    val routeOk = setTabletAudioRoute(deviceId)
                    ui.post {
                        if (activityDestroyed || requestId != outputRouteRequest.get()) return@post
                        status(
                            if (routeOk) successMessage
                            else "Rota solicitada não confirmada · $lastTabletRouteRequestStatus",
                            routeOk
                        )
                        updateOutputButton()
                        updateLivePerformanceInfo()
                    }
                    return@routeTask
                }
                val previousActiveId = try { NativeSynth.activeOutputDeviceId() } catch (_: Exception) { 0 }
                if (previousActiveId > 0) lastWorkingOutputDeviceId = previousActiveId
                var routeOk = try {
                    NativeSynth.setOutputDevice(deviceId)
                } catch (_: Exception) {
                    false
                }
                var restoredPreviousRoute = false
                // Se a camada nativa precisou cair para AUTO, tenta primeiro a última
                // saída que estava funcionando nesta sessão antes de aceitar a rota automática.
                if (routeOk && deviceId > 0 &&
                    NativeSynth.requestedOutputDeviceId() <= 0 &&
                    lastWorkingOutputDeviceId > 0 &&
                    lastWorkingOutputDeviceId != deviceId) {
                    val restored = try {
                        NativeSynth.setOutputDevice(lastWorkingOutputDeviceId)
                    } catch (_: Exception) {
                        false
                    }
                    restoredPreviousRoute = restored &&
                        NativeSynth.requestedOutputDeviceId() == lastWorkingOutputDeviceId
                }
                if (!routeOk && lastWorkingOutputDeviceId > 0 &&
                    lastWorkingOutputDeviceId != deviceId) {
                    routeOk = try {
                        NativeSynth.setOutputDevice(lastWorkingOutputDeviceId)
                    } catch (_: Exception) {
                        false
                    }
                    restoredPreviousRoute = routeOk &&
                        NativeSynth.requestedOutputDeviceId() == lastWorkingOutputDeviceId
                }
                if (!routeOk && deviceId > 0) {
                    // Último recurso: volta à rota automática do Android.
                    routeOk = try { NativeSynth.setOutputDevice(-1) } catch (_: Exception) { false }
                }
                val activeAfterSwitch = try { NativeSynth.activeOutputDeviceId() } catch (_: Exception) { 0 }
                val requestedAfterSwitch = try { NativeSynth.requestedOutputDeviceId() } catch (_: Exception) { -1 }
                if (routeOk && activeAfterSwitch > 0) lastWorkingOutputDeviceId = activeAfterSwitch
                ui.post {
                    if (activityDestroyed || requestId != outputRouteRequest.get()) return@post
                    when {
                        !routeOk -> status("Falha ao trocar a saída · o áudio não conseguiu recuperar uma rota", false)
                        restoredPreviousRoute -> {
                            selectedOutputDeviceId = lastWorkingOutputDeviceId
                            outputManuallySelected = true
                            status("Nova saída falhou · mantida a última saída funcional", true)
                        }
                        deviceId > 0 && requestedAfterSwitch <= 0 -> {
                            selectedOutputDeviceId = -1
                            outputManuallySelected = false
                            status("Saída indisponível · áudio recuperado pela rota automática", true)
                        }
                        else -> status(successMessage, true)
                    }
                    info.text = lastAudioDiagnostics + " · MIDI: " + midiNotes.get() + " notas"
                    updateOutputButton()
                    updateLivePerformanceInfo()
                }
            }
        } catch (_: java.util.concurrent.RejectedExecutionException) {
            status("Não foi possível iniciar a troca de saída de áudio", false)
        }
    }

    private fun onAudioDevicesChanged() {
        if (ready && !useAudioTrackBackend) {
            val usbNow = try { usbAudioOutputPresent() } catch (_: Exception) { false }
            if (usbNow) {
                // JNI pode aguardar o fechamento do stream; não execute isso no callback/UI.
                try {
                    outputRouteExecutor.execute {
                        if (!activityDestroyed && ready) {
                            try { NativeSynth.setSafeRouting(true) } catch (_: Exception) { }
                            android.util.Log.i("KeysWorship", "USB audio detectado; modo seguro solicitado")
                        }
                    }
                } catch (_: java.util.concurrent.RejectedExecutionException) { }
            }
        }
        outputChoices = queryOutputChoices()
        val currentSmkId = preferredKeyboardOutputId() ?: -1
        lastDetectedSmkAudioOutputId = currentSmkId

        var manualRouteWasLost = false
        if (outputManuallySelected) {
            val selectedStillAvailable = selectedOutputDeviceId > 0 &&
                outputChoices.any { it.deviceId == selectedOutputDeviceId }
            if (!selectedStillAvailable) {
                selectedOutputDeviceId = -1
                outputManuallySelected = false
                manualRouteWasLost = true
            }
        }

        if (!outputManuallySelected) {
            selectedOutputDeviceId = -1
            if (ready && manualRouteWasLost) {
                if (useAudioTrackBackend) {
                    scheduleTabletAudioRouteRefresh()
                } else {
                    requestAutomaticAudioRoute(
                        -1,
                        "Saída selecionada removida · rota automática Android restaurada"
                    )
                }
            } else if (ready && useAudioTrackBackend) {
                val track = tabletAudioTrack
                val routeId = track?.let { actualTabletRouteId(it) } ?: -1
                val routeDisappeared = routeId > 0 &&
                    outputChoices.none { it.deviceId == routeId }
                // Não recriamos o stream apenas porque um USB foi conectado.
                // Em AUTO, o mixer do Android acompanha a mudança de rota.
                if (track == null || !tabletTrackRunning || routeDisappeared) {
                    scheduleTabletAudioRouteRefresh()
                }
            } else if (ready && !useAudioTrackBackend) {
                val activeId = try { NativeSynth.activeOutputDeviceId() } catch (_: Exception) { 0 }
                val activeRouteDisappeared = activeId > 0 &&
                    outputChoices.none { it.deviceId == activeId }
                if (activeRouteDisappeared) {
                    requestAutomaticAudioRoute(
                        -1,
                        "Saída USB removida · rota padrão do Android restaurada"
                    )
                }
            }
        }

        updateOutputButton()
    }

    private fun scheduleTabletAudioRouteRefresh() {
        if (activityDestroyed || !ready || !useAudioTrackBackend) return
        ui.removeCallbacks(tabletRouteRefreshTask)
        ui.postDelayed(tabletRouteRefreshTask, 450)
    }

    private fun refreshTabletAudioRouteNow() {
        if (activityDestroyed || !ready || !useAudioTrackBackend) return
        if (!audioTrackRecoveryBusy.compareAndSet(false, true)) return
        try {
            outputRouteExecutor.execute {
                var refreshed = false
                try {
                    var attempt = 0
                    while (!refreshed && attempt < 3 && !activityDestroyed && ready) {
                        stopTabletAudioTrack()
                        refreshed = startTabletAudioTrack()
                        if (!refreshed) {
                            attempt += 1
                            Thread.sleep(250L * attempt)
                        }
                    }
                } catch (_: Exception) {
                    refreshed = false
                } finally {
                    audioTrackRecoveryBusy.set(false)
                }
                ui.post {
                    if (!activityDestroyed && ready) {
                        if (refreshed) {
                            audioTrackStalledPolls.set(0)
                            status("Saída de áudio renegociada pelo Android", true)
                        } else {
                            status("A saída USB mudou, mas o áudio não reiniciou. Abra DIAGNÓSTICO.", false)
                        }
                    }
                }
            }
        } catch (_: java.util.concurrent.RejectedExecutionException) {
            audioTrackRecoveryBusy.set(false)
        }
    }

    private fun showOutputPicker() {
        outputChoices = queryOutputChoices()
        val labels = outputChoices.map { it.label }.toTypedArray()
        AlertDialog.Builder(this)
            .setTitle("Escolher saída de áudio")
            .setMessage("Comece em Automático. O Android encaminha o som para a saída ativa; escolha outra rota somente se precisar.")
            .setItems(labels) { _, which ->
                val choice = outputChoices[which]
                selectedOutputDeviceId = choice.deviceId
                outputManuallySelected = choice.deviceId > 0
                updateOutputButton()
                val message = if (choice.deviceId <= 0)
                    "Rota automática Android ativa"
                else
                    "Saída solicitada · ${choice.label}"
                if (ready) {
                    requestOutputRoute(choice.deviceId, message)
                } else {
                    status("Saída selecionada · será aplicada quando o áudio iniciar", true)
                }
            }
            .setNegativeButton("Fechar", null)
            .show()
    }

    private fun showLivePerformancePanel() {
        if (livePerformanceDialog?.isShowing == true) return
        livePerformanceLocked = false
        val protectedControls = mutableListOf<View>()
        val panel = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(18), dp(18), dp(18), dp(14))
            background = gradientSurface(
                Color.parseColor("#172B39"), Color.parseColor("#0B121C"),
                Color.parseColor("#34776E"), 1, 0
            )
        }
        val heading = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val titleColumn = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        titleColumn.addView(label("LIVE PERFORMANCE", 20, Color.WHITE, true))
        titleColumn.addView(label(
            "PAINEL DE PALCO · CONTROLES ESSENCIAIS",
            9, Color.parseColor("#9FB8BB"), true
        ).apply { setPadding(0, dp(4), 0, 0) })
        heading.addView(titleColumn, LinearLayout.LayoutParams(0, -2, 1f))
        val lockButton = tile("BLOQUEAR AJUSTES", 9).apply {
            background = gradientSurface(
                Color.parseColor("#375C56"), Color.parseColor("#203D3A"),
                Color.parseColor("#65A89B"), 1, 10
            )
        }
        heading.addView(lockButton, LinearLayout.LayoutParams(dp(132), dp(42)))
        panel.addView(heading)

        val routeCard = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = gradientSurface(
                Color.parseColor("#243C4C"), Color.parseColor("#192B38"),
                Color.parseColor("#426E78"), 1, 14
            )
            setPadding(dp(14), dp(12), dp(14), dp(12))
        }
        routeCard.addView(label("MONITOR DE SAÍDA", 9, Color.parseColor("#A9C3C9"), true))
        liveRouteText = label("Rota ativa: verificando...", 13, Color.WHITE, true).apply {
            setPadding(0, dp(5), 0, 0)
            maxLines = 2
        }
        routeCard.addView(liveRouteText)
        liveHealthText = label("Aguardando diagnóstico do motor...", 9, Color.parseColor("#B4C2CC"), false).apply {
            setPadding(0, dp(6), 0, 0)
            maxLines = 3
        }
        routeCard.addView(liveHealthText)
        panel.addView(routeCard, LinearLayout.LayoutParams(-1, -2).apply {
            topMargin = dp(14)
            bottomMargin = dp(12)
        })

        fun liveButton(
            text: String,
            accent: Int,
            configAction: Boolean = true,
            action: () -> Unit
        ): TextView {
            val button = tile(text, 12).apply {
                background = gradientSurface(
                    accent, shadeColor(accent, 0.58f),
                    shadeColor(accent, 1.28f), 1, 13
                )
                setPadding(dp(8), dp(8), dp(8), dp(8))
                maxLines = 2
                setOnClickListener { action() }
            }
            if (configAction) protectedControls.add(button)
            return button
        }

        val routeButton = liveButton("TROCAR SAÍDA DE ÁUDIO", Color.parseColor("#246D70")) {
            showOutputPicker()
        }
        panel.addView(routeButton, LinearLayout.LayoutParams(-1, dp(54)).apply {
            bottomMargin = dp(8)
        })

        val instrumentRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        val presetsButton = liveButton("ESCOLHER TIMBRE", Color.parseColor("#365C91")) {
            val names = Presets.list.map { it.name }.toTypedArray()
            AlertDialog.Builder(this@MainActivity)
                .setTitle("Selecionar timbre")
                .setItems(names) { _, which ->
                    choose(which)
                    updateLivePerformanceInfo()
                }
                .setNegativeButton("Cancelar", null)
                .show()
        }
        val padsButton = liveButton("PADS / DRUMS", Color.parseColor("#A05C37")) {
            setMode(true)
            livePerformanceDialog?.dismiss()
        }
        instrumentRow.addView(presetsButton, LinearLayout.LayoutParams(0, dp(58), 1f).apply {
            rightMargin = dp(5)
        })
        instrumentRow.addView(padsButton, LinearLayout.LayoutParams(0, dp(58), 1f).apply {
            leftMargin = dp(5)
        })
        panel.addView(instrumentRow)

        val effectRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        val reverbButton = liveButton(
            if (reverbEnabled) "REVERB · LIGADO" else "REVERB · DESLIGADO",
            Color.parseColor("#7054C8")
        ) {
            setReverbEnabled(!reverbEnabled)
            updateLiveEffectButtons()
        }
        val delayButton = liveButton(
            if (delayEnabled) "DELAY · LIGADO" else "DELAY · DESLIGADO",
            Color.parseColor("#315F91")
        ) {
            setDelayEnabled(!delayEnabled)
            updateLiveEffectButtons()
        }
        liveReverbButton = reverbButton
        liveDelayButton = delayButton
        effectRow.addView(reverbButton, LinearLayout.LayoutParams(0, dp(52), 1f).apply {
            rightMargin = dp(5)
        })
        effectRow.addView(delayButton, LinearLayout.LayoutParams(0, dp(52), 1f).apply {
            leftMargin = dp(5)
        })
        panel.addView(effectRow, LinearLayout.LayoutParams(-1, -2).apply {
            topMargin = dp(9)
        })

        panel.addView(label("VOLUME MASTER", 10, Color.WHITE, true).apply {
            setPadding(dp(2), dp(16), 0, dp(2))
        })
        val masterSeek = SeekBar(this).apply {
            max = 150
            progress = (masterLevel * 100f).toInt().coerceIn(0, 150)
            progressTintList = android.content.res.ColorStateList.valueOf(Color.parseColor("#45C3A5"))
            thumbTintList = android.content.res.ColorStateList.valueOf(Color.WHITE)
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(seek: SeekBar?, progress: Int, fromUser: Boolean) {
                    if (fromUser) setMasterLevel(progress / 100f)
                }
                override fun onStartTrackingTouch(seek: SeekBar?) {}
                override fun onStopTrackingTouch(seek: SeekBar?) {}
            })
        }
        panel.addView(masterSeek, LinearLayout.LayoutParams(-1, dp(46)))

        val safetyRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        val testButton = liveButton("TESTAR ÁUDIO", Color.parseColor("#344F68")) {
            testAudio()
        }
        val panicButton = liveButton("SILENCIAR AGORA", Color.parseColor("#8C303A"), configAction = false) {
            releasePhysicalMidiState()
            synthPianoKeyboard?.releaseAll()
            if (ready) NativeSynth.panic()
            Toast.makeText(this@MainActivity, "Notas silenciadas", Toast.LENGTH_SHORT).show()
        }
        safetyRow.addView(testButton, LinearLayout.LayoutParams(0, dp(58), 1f).apply {
            rightMargin = dp(5)
        })
        safetyRow.addView(panicButton, LinearLayout.LayoutParams(0, dp(58), 1f).apply {
            leftMargin = dp(5)
        })
        panel.addView(safetyRow, LinearLayout.LayoutParams(-1, -2).apply {
            topMargin = dp(12)
        })

        val closeButton = tile("VOLTAR AO SINTETIZADOR", 10).apply {
            background = gradientSurface(
                Color.parseColor("#273446"), Color.parseColor("#1B2634"),
                Color.parseColor("#435A70"), 1, 11
            )
            setOnClickListener { livePerformanceDialog?.dismiss() }
        }
        panel.addView(closeButton, LinearLayout.LayoutParams(-1, dp(44)).apply {
            topMargin = dp(14)
        })

        fun applyLockState() {
            protectedControls.forEach { view ->
                view.isEnabled = !livePerformanceLocked
                view.alpha = if (livePerformanceLocked) 0.38f else 1f
            }
            lockButton.text = if (livePerformanceLocked) "AJUSTES BLOQUEADOS" else "BLOQUEAR AJUSTES"
            lockButton.background = if (livePerformanceLocked)
                gradientSurface(Color.parseColor("#853943"), Color.parseColor("#4C252E"),
                    Color.parseColor("#C45C69"), 1, 10)
            else gradientSurface(Color.parseColor("#375C56"), Color.parseColor("#203D3A"),
                Color.parseColor("#65A89B"), 1, 10)
        }
        lockButton.setOnClickListener {
            livePerformanceLocked = !livePerformanceLocked
            applyLockState()
        }

        val scroll = ScrollView(this).apply {
            isFillViewport = false
            isVerticalScrollBarEnabled = false
            addView(panel)
        }
        val dialog = AlertDialog.Builder(this).setView(scroll).create()
        dialog.setCanceledOnTouchOutside(false)
        dialog.setOnDismissListener {
            livePerformanceDialog = null
            liveRouteText = null
            liveHealthText = null
            liveReverbButton = null
            liveDelayButton = null
        }
        livePerformanceDialog = dialog
        dialog.setOnShowListener {
            dialog.window?.setLayout(
                WindowManager.LayoutParams.MATCH_PARENT,
                WindowManager.LayoutParams.MATCH_PARENT
            )
            dialog.window?.setBackgroundDrawable(rounded(Color.parseColor("#0B121C"), r = 0))
            dialog.window?.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        }
        updateLiveEffectButtons()
        applyLockState()
        updateLivePerformanceInfo()
        dialog.show()
    }

    private fun updateLiveEffectButtons() {
        liveReverbButton?.text = if (reverbEnabled) "REVERB · LIGADO" else "REVERB · DESLIGADO"
        liveDelayButton?.text = if (delayEnabled) "DELAY · LIGADO" else "DELAY · DESLIGADO"
        updateQuickEffectButtons()
    }

    private fun updateLivePerformanceInfo() {
        if (livePerformanceDialog == null) return
        val activeId = try { NativeSynth.activeOutputDeviceId() } catch (_: Exception) { 0 }
        val requestedId = try { NativeSynth.requestedOutputDeviceId() } catch (_: Exception) { -1 }
        val activeLabel = outputChoices.firstOrNull { it.deviceId == activeId }?.label
            ?: if (activeId <= 0) "Rota automática Android" else "Dispositivo $activeId"
        val requestedLabel = outputChoices.firstOrNull { it.deviceId == requestedId }?.label
            ?: if (requestedId <= 0) "Automático" else "Dispositivo $requestedId"
        liveRouteText?.text = "ATIVA: $activeLabel\nSOLICITADA: $requestedLabel"
        liveHealthText?.text = lastAudioDiagnostics.take(220)
    }


    /**
     * Controle vertical tátil: pitch volta suavemente ao centro; modulação mantém o valor.
     * value = 0..1, com 0 embaixo e 1 no topo.
     */
    private inner class TouchMidiWheel(
        context: Context,
        private val accent: Int,
        private val centerReturn: Boolean,
        initialValue: Float,
        private val onValueChanged: (Float) -> Unit
    ) : View(context) {
        private val trackPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#354151")
        }
        private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = accent }
        private val centerPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#AAB6C5")
            strokeWidth = dp(1).toFloat()
        }
        private val thumbPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            setShadowLayer(dp(4).toFloat(), 0f, dp(2).toFloat(), 0x88000000.toInt())
        }
        private val thumbOutlinePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = accent
            style = Paint.Style.STROKE
            strokeWidth = dp(3).toFloat()
        }
        private var animator: ValueAnimator? = null
        var value: Float = initialValue.coerceIn(0f, 1f)
            private set

        init {
            isClickable = true
            isFocusable = true
            setLayerType(View.LAYER_TYPE_SOFTWARE, null)
        }

        override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
            setMeasuredDimension(
                resolveSize(dp(48), widthMeasureSpec),
                resolveSize(dp(104), heightMeasureSpec)
            )
        }

        override fun onDraw(canvas: Canvas) {
            super.onDraw(canvas)
            val cx = width / 2f
            val top = dp(8).toFloat()
            val bottom = (height - dp(8)).toFloat()
            if (bottom <= top) return
            val centerY = (top + bottom) / 2f
            val y = bottom - value * (bottom - top)
            val track = RectF(cx - dp(5), top, cx + dp(5), bottom)
            canvas.drawRoundRect(track, dp(5).toFloat(), dp(5).toFloat(), trackPaint)

            val fillTop = if (centerReturn) minOf(y, centerY) else y
            val fillBottom = if (centerReturn) maxOf(y, centerY) else bottom
            if (fillBottom - fillTop > dp(1)) {
                canvas.drawRoundRect(
                    RectF(cx - dp(5), fillTop, cx + dp(5), fillBottom),
                    dp(5).toFloat(), dp(5).toFloat(), fillPaint
                )
            }
            if (centerReturn) {
                canvas.drawLine(cx - dp(14), centerY, cx + dp(14), centerY, centerPaint)
            }
            canvas.drawCircle(cx, y, dp(12).toFloat(), thumbPaint)
            canvas.drawCircle(cx, y, dp(12).toFloat(), thumbOutlinePaint)
        }

        private fun updateFromY(y: Float) {
            val top = dp(8).toFloat()
            val bottom = (height - dp(8)).toFloat()
            if (bottom <= top) return
            value = ((bottom - y) / (bottom - top)).coerceIn(0f, 1f)
            invalidate()
            onValueChanged(value)
        }

        private fun animateToCenter() {
            animator?.cancel()
            animator = ValueAnimator.ofFloat(value, 0.5f).apply {
                duration = 135L
                addUpdateListener {
                    value = (it.animatedValue as Float).coerceIn(0f, 1f)
                    invalidate()
                    onValueChanged(value)
                }
                start()
            }
        }

        override fun onTouchEvent(event: MotionEvent): Boolean {
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    parent?.requestDisallowInterceptTouchEvent(true)
                    animator?.cancel()
                    updateFromY(event.y)
                    return true
                }
                MotionEvent.ACTION_MOVE -> {
                    updateFromY(event.y)
                    return true
                }
                MotionEvent.ACTION_UP -> {
                    updateFromY(event.y)
                    if (centerReturn) animateToCenter()
                    parent?.requestDisallowInterceptTouchEvent(false)
                    performClick()
                    return true
                }
                MotionEvent.ACTION_CANCEL -> {
                    if (centerReturn) animateToCenter()
                    parent?.requestDisallowInterceptTouchEvent(false)
                    return true
                }
            }
            return true
        }

        override fun performClick(): Boolean {
            super.performClick()
            return true
        }

        fun reset(value: Float, notify: Boolean = false) {
            animator?.cancel()
            this.value = value.coerceIn(0f, 1f)
            invalidate()
            if (notify) onValueChanged(this.value)
        }
    }

    private inner class VerticalFader(initial: Float, private val onChanged: (Float) -> Unit) : View(this@MainActivity) {
        private val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#FFB020") }
        private val track = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#303743") }
        private val thumb = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE }
        var value = initial.coerceIn(0f, 1f)
            private set

        fun setValue(next: Float) {
            value = next.coerceIn(0f, 1f)
            invalidate()
        }

        override fun onDraw(canvas: Canvas) {
            super.onDraw(canvas)
            val x = width * 0.5f
            val top = dp(15).toFloat()
            val bottom = height - dp(15).toFloat()
            if (bottom <= top) return
            val y = bottom - (bottom - top) * value
            canvas.drawRoundRect(x - dp(5), top, x + dp(5), bottom, dp(5).toFloat(), dp(5).toFloat(), track)
            canvas.drawRoundRect(x - dp(5), y, x + dp(5), bottom, dp(5).toFloat(), dp(5).toFloat(), fill)
            canvas.drawRoundRect(x - dp(16), y - dp(5), x + dp(16), y + dp(5), dp(4).toFloat(), dp(4).toFloat(), thumb)
        }

        private fun setAt(y: Float) {
            val top = dp(15).toFloat()
            val bottom = height - dp(15).toFloat()
            if (bottom <= top) return
            setValue((bottom - y) / (bottom - top))
            onChanged(value)
        }

        override fun onTouchEvent(event: MotionEvent): Boolean {
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN, MotionEvent.ACTION_MOVE -> {
                    parent?.requestDisallowInterceptTouchEvent(true)
                    setAt(event.y)
                    return true
                }
                MotionEvent.ACTION_UP -> {
                    setAt(event.y)
                    parent?.requestDisallowInterceptTouchEvent(false)
                    performClick()
                    return true
                }
                MotionEvent.ACTION_CANCEL -> parent?.requestDisallowInterceptTouchEvent(false)
            }
            return true
        }

        override fun performClick(): Boolean {
            super.performClick()
            return true
        }
    }

    private fun buildUi(): View {
        compactLayout = resources.configuration.screenWidthDp < 720
        tightLandscape = resources.displayMetrics.heightPixels / resources.displayMetrics.density < 430f
        val ink = Color.parseColor("#F3F7FC")
        val secondary = Color.parseColor("#9AACC0")
        val amber = Color.parseColor("#F4B860")
        val panel = Color.parseColor("#172333")
        val raised = Color.parseColor("#1D2C3F")
        val edge = Color.parseColor("#2D4056")

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Color.parseColor("#080E17"))
            setPadding(dp(10), dp(8), dp(10), dp(8))
        }

        fun flat(color: Int = panel) = rounded(color, edge, 1, 13)
        fun action(text: String, accent: Int = amber, selected: Boolean = false) =
            tile(text, 10).apply {
                setTextColor(if (selected) Color.parseColor("#071521") else ink)
                background = if (selected) gradientSurface(
                    mixColor(accent, Color.WHITE, 0.12f), shadeColor(accent, 0.90f), accent, 1, 11
                ) else flat(raised)
                setPadding(dp(8), dp(6), dp(8), dp(6))
                minHeight = dp(40)
                maxLines = 1
                isAllCaps = false
                elevation = if (selected) dp(2).toFloat() else 0f
            }

        // Barra superior: identidade, conexão e ações globais em uma faixa própria.
        val header = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            background = gradientSurface(
                Color.parseColor("#17283A"), Color.parseColor("#101A28"),
                Color.parseColor("#2E435B"), 1, 16
            )
            setPadding(dp(10), dp(5), dp(7), dp(5))
        }
        val brandBlock = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_VERTICAL
        }
        brandBlock.addView(label("KEYS", 16, Color.parseColor("#66D9F2"), true))
        brandBlock.addView(label("WORSHIP STUDIO", 7, secondary, true).apply {
            letterSpacing = 0.10f
            setPadding(0, dp(2), 0, 0)
        })
        header.addView(brandBlock, LinearLayout.LayoutParams(dp(92), -1))

        val connection = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(5), 0, dp(5), 0)
        }
        val connectionLine = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        dot = View(this).apply {
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(Color.parseColor("#27C982"))
            }
        }
        connectionLine.addView(dot, LinearLayout.LayoutParams(dp(8), dp(8)).apply {
            rightMargin = dp(6)
        })
        statusLabel = label("CONECTANDO", 9, ink, true).apply {
            maxLines = 1
            ellipsize = android.text.TextUtils.TruncateAt.END
        }
        connectionLine.addView(statusLabel)
        connection.addView(connectionLine)
        info = label("USB / MIDI", 8, secondary, false).apply {
            maxLines = 1
            ellipsize = android.text.TextUtils.TruncateAt.END
            setPadding(dp(14), dp(3), 0, 0)
        }
        connection.addView(info)
        header.addView(connection, LinearLayout.LayoutParams(0, -1, 1f))

        outputButton = action("AUTO", Color.parseColor("#4FC3F7")).apply {
            textSize = 9f
            contentDescription = "Saída de áudio"
            setOnClickListener { showOutputPicker() }
        }
        header.addView(outputButton, LinearLayout.LayoutParams(dp(48), dp(40)).apply {
            rightMargin = dp(4)
        })

        recordButton = action("● REC", Color.parseColor("#F06B78")).apply {
            textSize = 9f
            setOnClickListener { toggleRecording() }
        }
        header.addView(recordButton, LinearLayout.LayoutParams(dp(56), dp(40)).apply {
            rightMargin = dp(4)
        })
        updateRecordButton()

        val settings = action("⚙", amber).apply {
            textSize = 17f
            contentDescription = "Configurações"
            setOnClickListener { showSettingsCenter() }
        }
        header.addView(settings, LinearLayout.LayoutParams(dp(42), dp(40)))
        root.addView(header, LinearLayout.LayoutParams(-1, dp(58)).apply {
            bottomMargin = dp(7)
        })

        // Navegação independente da barra de estado. Em celulares estreitos ela rola,
        // em vez de comprimir os nomes e os alvos de toque.
        val navStrip = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(5), dp(4), dp(5), dp(4))
        }
        fun tab(text: String, index: Int, width: Int) = action(text, Color.parseColor("#54D0EC"), index == 5).apply {
            textSize = 9f
            minWidth = dp(width)
            minHeight = dp(38)
            setOnClickListener { setMainScreen(index) }
        }
        val tabStage = tab("PALCO", 5, 68)
        val tabKeyboard = tab("TECLAS", 2, 74)
        val tabMixer = tab("MIXER", 1, 62)
        val tabPads = tab("PADS", 0, 56)
        val tabPerformance = tab("PERF.", 3, 64)
        val tabLibrary = tab("BIBLIOTECA", 4, 88)
        mainScreenTabs.clear()
        mainScreenTabs.addAll(listOf(
            5 to tabStage, 2 to tabKeyboard, 1 to tabMixer,
            0 to tabPads, 3 to tabPerformance, 4 to tabLibrary
        ))
        listOf(tabStage, tabKeyboard, tabMixer, tabPads, tabPerformance, tabLibrary).forEach { tab ->
            navStrip.addView(tab, LinearLayout.LayoutParams(-2, dp(38)).apply {
                leftMargin = dp(3)
                rightMargin = dp(3)
            })
        }
        val navScroll = HorizontalScrollView(this).apply {
            isHorizontalScrollBarEnabled = false
            isVerticalScrollBarEnabled = false
            clipToPadding = false
            background = rounded(Color.parseColor("#101A28"), Color.parseColor("#25364A"), 1, 14)
            addView(navStrip, android.view.ViewGroup.LayoutParams(-2, -1))
        }
        root.addView(navScroll, LinearLayout.LayoutParams(-1, dp(48)).apply {
            bottomMargin = dp(8)
        })

        val host = FrameLayout(this).apply {
            background = rounded(Color.parseColor("#0D1622"), Color.parseColor("#26394E"), 1, 16)
            clipToPadding = false
        }
        mainScreenContainer = host
        padsScreen = buildPadsScreen(ink, secondary, amber, panel, raised, edge)
        mixerScreen = buildMixerScreen(ink, secondary, amber, panel, raised, edge)
        keyboardScreen = buildKeyboardScreen(ink, secondary, amber, panel, raised, edge)
        performanceScreen = buildPerformanceScreen(ink, secondary, amber, panel, raised, edge)
        libraryScreen = buildLibraryScreen(ink, secondary, amber, panel, raised, edge)
        stageScreen = buildStageScreen(ink, secondary, amber, panel, raised, edge)
        host.addView(stageScreen, FrameLayout.LayoutParams(-1, -1))
        host.addView(padsScreen, FrameLayout.LayoutParams(-1, -1))
        host.addView(mixerScreen, FrameLayout.LayoutParams(-1, -1))
        host.addView(keyboardScreen, FrameLayout.LayoutParams(-1, -1))
        host.addView(performanceScreen, FrameLayout.LayoutParams(-1, -1))
        host.addView(libraryScreen, FrameLayout.LayoutParams(-1, -1))
        root.addView(host, LinearLayout.LayoutParams(-1, 0, 1f))

        keyboardModeButton = TextView(this)
        drumsModeButton = TextView(this)
        returnTimbresButton = action("TIMBRES")
        returnTimbresButton.visibility = View.GONE
        effectsButton = action("EFEITOS")
        knobsButton = action("KNOBS")
        editPadsButton = action("EDITAR PADS")
        setMainScreen(5, true)
        updateQuickEffectButtons()
        updateMasterUi()
        updatePadMeter()
        updateDelayMeter()
        updateReverbMeter()
        return root
    }

    private fun smkAction(
        text: String,
        accent: Int = Color.parseColor("#FFB020"),
        selected: Boolean = false
    ): TextView = tile(text, 10).apply {
        setTextColor(if (selected) Color.parseColor("#17130A") else Color.parseColor("#F2F4F7"))
        background = if (selected) rounded(accent, accent, 1, 9)
            else rounded(Color.parseColor("#202630"), Color.parseColor("#303743"), 1, 9)
        setPadding(dp(8), dp(6), dp(8), dp(6))
        minHeight = dp(40)
        maxLines = 1
        isAllCaps = false
        elevation = 0f
    }

    private fun buildPadsScreen(
        ink: Int, secondary: Int, amber: Int, panel: Int, raised: Int, edge: Int
    ): View {
        val page = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(dp(8), dp(7), dp(8), dp(7))
        }
        val main = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = gradientSurface(
                Color.parseColor("#1A2B3E"), Color.parseColor("#111D2B"), edge, 1, 15
            )
            setPadding(dp(11), dp(10), dp(11), dp(9))
        }
        val heading = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        val titleColumn = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        gridTitle = label("DRUM PADS", 15, ink, true)
        gridSubtitle = label("16 pads · toque para disparar", 9, secondary, false).apply { setPadding(0, dp(3), 0, 0) }
        titleColumn.addView(gridTitle)
        titleColumn.addView(gridSubtitle)
        heading.addView(titleColumn, LinearLayout.LayoutParams(0, -2, 1f))
        heading.addView(label("16 SLOTS", 8, Color.parseColor("#78DFF4"), true).apply {
            background = rounded(Color.parseColor("#193B50"), Color.parseColor("#39718A"), 1, 8)
            setPadding(dp(9), dp(6), dp(9), dp(6))
        })
        main.addView(heading, LinearLayout.LayoutParams(-1, dp(42)).apply { bottomMargin = dp(7) })

        val padCategories = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        categoryStrip = padCategories
        padsCategoryStrip = padCategories
        val padCategoryScroll = HorizontalScrollView(this).apply {
            isHorizontalScrollBarEnabled = false
            addView(padCategories, android.view.ViewGroup.LayoutParams(-2, -1))
            visibility = View.GONE
        }
        categoryScroll = padCategoryScroll
        padsCategoryScroll = padCategoryScroll
        main.addView(padCategoryScroll, LinearLayout.LayoutParams(-1, dp(30)).apply { bottomMargin = dp(4) })
        grid = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(1), dp(1), dp(1), dp(1)) }
        val gridScroll = ScrollView(this).apply {
            isFillViewport = true
            isVerticalScrollBarEnabled = false
            addView(grid, android.view.ViewGroup.LayoutParams(-1, -2))
        }
        main.addView(gridScroll, LinearLayout.LayoutParams(-1, 0, 1f))
        page.addView(main, LinearLayout.LayoutParams(0, -1, 1f).apply { rightMargin = dp(7) })

        val side = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = gradientSurface(
                Color.parseColor("#1A2A3C"), Color.parseColor("#121D2A"), edge, 1, 15
            )
            setPadding(dp(11), dp(10), dp(11), dp(9))
        }
        side.addView(label("PAINEL DE CONTROLE", 10, Color.parseColor("#78DFF4"), true))
        side.addView(label("KIT ATUAL", 9, secondary, true).apply { setPadding(0, dp(8), 0, dp(4)) })
        drumKitButton = smkAction(drumKits[selectedDrumKit].name, amber).apply {
            textSize = 10f
            setOnClickListener {
                drumPresetLibraryVisible = !drumPresetLibraryVisible
                updateDrumLibraryHeader()
                renderGrid()
            }
        }
        side.addView(drumKitButton, LinearLayout.LayoutParams(-1, dp(42)).apply { bottomMargin = dp(5) })
        val padPackControl = smkAction("PACK: " + selectedPadPackName, Color.parseColor("#36C9A5")).apply {
            textSize = 9f
            ellipsize = android.text.TextUtils.TruncateAt.END
            gravity = Gravity.CENTER
            setOnClickListener { showDrumPadPackManager() }
        }
        padPackButton = padPackControl
        side.addView(padPackControl, LinearLayout.LayoutParams(-1, dp(38)).apply { bottomMargin = dp(5) })
        side.addView(smkAction("✦  ANIMAÇÕES", Color.parseColor("#55C9E8")).apply {
            textSize = 9f
            setOnClickListener { showPadAnimationGallery() }
        }, LinearLayout.LayoutParams(-1, dp(38)).apply { bottomMargin = dp(3) })
        side.addView(smkAction("RGB DO SMK-37", Color.parseColor("#F1B84D")).apply {
            textSize = 9f
            setOnClickListener { showSmkPhysicalColorsDialog() }
        }, LinearLayout.LayoutParams(-1, dp(36)).apply { bottomMargin = dp(3) })
        padAnimationStatusLabel = label("VISUAL · " + padAnimationName().uppercase(Locale.ROOT),
            8, Color.parseColor("#67D7F0"), true).apply {
            setPadding(dp(3), 0, dp(3), dp(5))
            maxLines = 1
            ellipsize = android.text.TextUtils.TruncateAt.END
        }
        side.addView(padAnimationStatusLabel)
        side.addView(View(this).apply { setBackgroundColor(Color.parseColor("#30445A")) },
            LinearLayout.LayoutParams(-1, dp(1)).apply {
                topMargin = dp(4); bottomMargin = dp(7)
            })
        side.addView(label("DINÂMICA", 9, Color.parseColor("#78DFF4"), true))
        side.addView(label("VOLUME DOS PADS", 9, secondary, true).apply { setPadding(0, dp(5), 0, dp(2)) })
        val padVolumeLabel = label((drumLevel * 100f).toInt().toString() + "%", 11, amber, true)
        padVolumeValueLabel = padVolumeLabel
        side.addView(padVolumeLabel)
        val volume = SeekBar(this).apply {
            max = 100
            progress = (drumLevel * 100f).toInt()
            progressTintList = android.content.res.ColorStateList.valueOf(amber)
            thumbTintList = android.content.res.ColorStateList.valueOf(Color.WHITE)
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(seek: SeekBar?, progress: Int, fromUser: Boolean) {
                    if (fromUser) {
                        setDrumVolume(progress / 100f)
                        padVolumeValueLabel?.text = progress.toString() + "%"
                    }
                }
                override fun onStartTrackingTouch(seek: SeekBar?) {}
                override fun onStopTrackingTouch(seek: SeekBar?) {}
            })
        }
        side.addView(volume, LinearLayout.LayoutParams(-1, dp(48)))

        side.addView(label("SENSIBILIDADE", 9, secondary, true).apply { setPadding(0, dp(8), 0, dp(2)) })
        val padSensitivityLabel = label((padSensitivity * 100f).toInt().toString() + "%", 11, amber, true)
        padSensitivityValueLabel = padSensitivityLabel
        side.addView(padSensitivityLabel)
        val sensitivity = SeekBar(this).apply {
            max = 150
            progress = (padSensitivity * 100f).toInt().coerceIn(25, 150)
            progressTintList = android.content.res.ColorStateList.valueOf(amber)
            thumbTintList = android.content.res.ColorStateList.valueOf(Color.WHITE)
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(seek: SeekBar?, progress: Int, fromUser: Boolean) {
                    if (fromUser) setPadSensitivity(progress / 100f)
                }
                override fun onStartTrackingTouch(seek: SeekBar?) {}
                override fun onStopTrackingTouch(seek: SeekBar?) {}
            })
        }
        side.addView(sensitivity, LinearLayout.LayoutParams(-1, dp(48)))
        side.addView(View(this).apply { setBackgroundColor(Color.parseColor("#30445A")) },
            LinearLayout.LayoutParams(-1, dp(1)).apply {
                topMargin = dp(7); bottomMargin = dp(7)
            })
        side.addView(View(this), LinearLayout.LayoutParams(-1, 0, 1f))
        editPadsButton = smkAction("✎  EDITAR PAD", amber).apply {
            textSize = 9f
            setOnClickListener {
                drumEditMode = !drumEditMode
                updateDrumLibraryHeader()
                renderGrid()
            }
        }
        side.addView(editPadsButton, LinearLayout.LayoutParams(-1, dp(43)))
        side.addView(label("Toque longo para editar um pad.", 8, secondary, false).apply {
            setPadding(dp(2), dp(7), dp(2), 0)
        })
        page.addView(side, LinearLayout.LayoutParams(dp(214), -1))
        return page
    }

    private fun buildMixerScreen(
        ink: Int, secondary: Int, amber: Int, panel: Int, raised: Int, edge: Int
    ): View {
        val page = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(dp(8), dp(7), dp(8), dp(7))
        }
        val master = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = gradientSurface(
                Color.parseColor("#1B2B3E"), Color.parseColor("#111C2A"), edge, 1, 15
            )
            setPadding(dp(11), dp(10), dp(11), dp(9))
        }
        master.addView(label("VOLUME MASTER", 10, ink, true))
        masterValueLabel = label((masterLevel * 100f).toInt().toString() + "%", 25, amber, true).apply {
            gravity = Gravity.CENTER
            setPadding(0, dp(4), 0, dp(3))
        }
        master.addView(masterValueLabel)

        val faderRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER }
        val masterFaderView = VerticalFader((masterLevel / 1.5f).coerceIn(0f, 1f)) { value ->
            if (masterMuted && value > 0f) setMasterMuted(false)
            setMasterLevel(value * 1.5f)
        }
        masterFader = masterFaderView
        faderRow.addView(masterFaderView, LinearLayout.LayoutParams(dp(60), 0, 1f).apply {
            rightMargin = dp(5)
        })
        val vuColumn = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
        }
        vuColumn.addView(label("VU", 8, secondary, true))
        val vuMeterView = ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal).apply {
            max = 100
            progressTintList = android.content.res.ColorStateList.valueOf(Color.parseColor("#34D399"))
            progressBackgroundTintList = android.content.res.ColorStateList.valueOf(edge)
            rotation = -90f
        }
        vuMeter = vuMeterView
        vuColumn.addView(vuMeterView, LinearLayout.LayoutParams(dp(18), dp(126)).apply {
            topMargin = dp(10)
        })
        faderRow.addView(vuColumn, LinearLayout.LayoutParams(dp(28), -1))
        master.addView(faderRow, LinearLayout.LayoutParams(-1, 0, 1f))

        val masterMute = smkAction(if (masterMuted) "ATIVAR" else "MUDO", Color.parseColor("#E35B63")).apply {
            textSize = 9f
            setOnClickListener { setMasterMuted(!masterMuted) }
        }
        masterMuteButton = masterMute
        master.addView(masterMute, LinearLayout.LayoutParams(-1, dp(40)).apply {
            topMargin = dp(6)
        })
        master.addView(label("ARRASTE PARA AJUSTAR", 8, secondary, false).apply {
            gravity = Gravity.CENTER
            setPadding(0, dp(5), 0, 0)
        })
        page.addView(master, LinearLayout.LayoutParams(dp(166), -1).apply {
            rightMargin = dp(7)
        })

        val rack = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = gradientSurface(
                Color.parseColor("#172638"), Color.parseColor("#0F1926"), edge, 1, 15
            )
            setPadding(dp(10), dp(9), dp(10), dp(9))
        }

        val targetRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        keyboardFxTab = smkAction("TECLADO", amber, effectsTargetBus == 0).apply {
            textSize = 9f
            setOnClickListener { selectEffectsTarget(0) }
        }
        padsFxTab = smkAction("PADS / DRUMS", Color.parseColor("#36C9A5"), effectsTargetBus == 1).apply {
            textSize = 9f
            setOnClickListener { selectEffectsTarget(1) }
        }
        targetRow.addView(keyboardFxTab, LinearLayout.LayoutParams(0, dp(38), 1f).apply {
            rightMargin = dp(5)
        })
        targetRow.addView(padsFxTab, LinearLayout.LayoutParams(0, dp(38), 1f).apply {
            leftMargin = dp(5)
        })
        rack.addView(targetRow, LinearLayout.LayoutParams(-1, dp(38)))

        effectsBusLabel = label("", 9, secondary, true).apply {
            gravity = Gravity.CENTER
            setPadding(0, dp(5), 0, dp(6))
            maxLines = 1
            ellipsize = android.text.TextUtils.TruncateAt.END
        }
        rack.addView(effectsBusLabel, LinearLayout.LayoutParams(-1, dp(26)))

        fun effectCard(
            title: String,
            color: Int,
            initial: Float,
            enabled: Boolean,
            onToggle: (Boolean) -> Unit,
            onLevel: (Float) -> Unit,
            onReset: () -> Unit
        ): LinearLayout {
            val cardView = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                background = gradientSurface(
                    Color.parseColor("#202F42"), Color.parseColor("#172333"), edge, 1, 13
                )
                setPadding(dp(10), dp(10), dp(10), dp(9))
            }
            val top = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
            }
            top.addView(label(title, 12, ink, true), LinearLayout.LayoutParams(0, dp(32), 1f))
            val toggle = smkAction(if (enabled) "ON" else "OFF", color, enabled).apply {
                textSize = 8f
                minHeight = dp(32)
                setOnClickListener { onToggle(text.toString() == "OFF") }
            }
            top.addView(toggle, LinearLayout.LayoutParams(dp(48), dp(32)))
            cardView.addView(top)
            cardView.addView(label("NÍVEL", 9, secondary, true).apply {
                setPadding(0, dp(12), 0, 0)
            })
            val value = label((initial * 100f).toInt().toString() + "%", 17, color, true)
            cardView.addView(value)
            val slider = SeekBar(this).apply {
                max = 100
                progress = (initial * 100f).toInt().coerceIn(0, 100)
                progressTintList = android.content.res.ColorStateList.valueOf(color)
                thumbTintList = android.content.res.ColorStateList.valueOf(Color.WHITE)
                setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                    override fun onProgressChanged(bar: SeekBar?, progress: Int, fromUser: Boolean) {
                        value.text = progress.toString() + "%"
                        if (fromUser) onLevel(progress / 100f)
                    }
                    override fun onStartTrackingTouch(bar: SeekBar?) {}
                    override fun onStopTrackingTouch(bar: SeekBar?) {}
                })
            }
            cardView.addView(slider, LinearLayout.LayoutParams(-1, dp(48)).apply { slider.contentDescription = "$title, controle de nível" })
            cardView.addView(View(this), LinearLayout.LayoutParams(-1, dp(1)).apply {
                topMargin = dp(8)
                bottomMargin = dp(8)
            })
            cardView.addView(smkAction("↺  RESET", color).apply {
                textSize = 8f
                setOnClickListener {
                    onReset()
                    value.text = "0%"
                    slider.progress = 0
                    toggle.text = "OFF"
                }
            }, LinearLayout.LayoutParams(-1, dp(36)))

            when (title) {
                "DELAY" -> {
                    quickDelayButton = toggle
                    delayEffectValue = value
                    delayValueLabel = value
                    delayEffectSlider = slider
                    delayEffectToggle = toggle
                }
                "REVERB" -> {
                    quickReverbButton = toggle
                    reverbEffectValue = value
                    reverbValueLabel = value
                    reverbEffectSlider = slider
                    reverbEffectToggle = toggle
                }
                "PAD LAYER" -> {
                    ambienceButton = toggle
                    ambienceValueLabel = value
                    padMeterText = value
                }
            }
            return cardView
        }

        val cards = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }

        val delayCard = effectCard(
            "DELAY", Color.parseColor("#3CA7F5"), delayLevel, delayEnabled,
            { setCurrentDelayEnabled(it) },
            { setCurrentDelayLevel(it) },
            {
                setCurrentDelayLevel(0f)
                setCurrentDelayEnabled(false)
            }
        )
        val reverbCard = effectCard(
            "REVERB", Color.parseColor("#A78BFA"), reverbLevel, reverbEnabled,
            { setCurrentReverbEnabled(it) },
            { setCurrentReverbLevel(it) },
            {
                setCurrentReverbLevel(0f)
                setCurrentReverbEnabled(false)
            }
        )
        val ambienceCard = effectCard(
            "PAD LAYER", Color.parseColor("#36C9A5"), padVolume, padEnabled,
            { setPadEnabled(it) },
            { setPadVolume(it) },
            {
                setPadVolume(0f)
                setPadEnabled(false)
            }
        )

        listOf(delayCard, reverbCard, ambienceCard).forEachIndexed { index, card ->
            cards.addView(card, LinearLayout.LayoutParams(0, -1, 1f).apply {
                if (index < 2) rightMargin = dp(7)
            })
        }
        rack.addView(cards, LinearLayout.LayoutParams(-1, 0, 1f))
        page.addView(rack, LinearLayout.LayoutParams(0, -1, 1f))
        updateMixerEffectUi()
        return page
    }

    private var ambienceButton: TextView? = null


    private fun tapTempo() {
        val now = android.os.SystemClock.elapsedRealtime()
        val previous = lastTempoTapMs
        lastTempoTapMs = now
        if (previous > 0L) {
            val interval = now - previous
            if (interval in 250L..2000L) {
                tempoTapIntervals.add(interval)
                while (tempoTapIntervals.size > 5) tempoTapIntervals.removeAt(0)
                val sorted = tempoTapIntervals.sorted()
                val median = sorted[sorted.size / 2]
                performanceTempo = (60000L / median).toInt().coerceIn(30, 240)
                performanceNextFrame = 0L
                savePerformanceControlSettings()
                applyDelayTime()
                performanceScreenRefresh?.invoke()
                Toast.makeText(this, "Tempo definido: \${performanceTempo} BPM", Toast.LENGTH_SHORT).show()
            } else {
                tempoTapIntervals.clear()
                Toast.makeText(this, "Toque novamente em um intervalo regular", Toast.LENGTH_SHORT).show()
            }
        } else {
            tempoTapIntervals.clear()
            Toast.makeText(this, "Toque mais algumas vezes para medir o BPM", Toast.LENGTH_SHORT).show()
        }
    }

    private fun buildPerformanceScreen(
        ink: Int, secondary: Int, amber: Int, panel: Int, raised: Int, edge: Int
    ): View {
        val page = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(10), dp(8), dp(10), dp(8))
        }
        val scroll = ScrollView(this).apply {
            isFillViewport = true
            isVerticalScrollBarEnabled = false
        }
        val content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(2), dp(2), dp(2), dp(8))
        }
        scroll.addView(content, android.view.ViewGroup.LayoutParams(-1, -2))

        val heading = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val headingText = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        headingText.addView(label("CENTRAL DE PERFORMANCE", 16, ink, true))
        headingText.addView(label("Execução, harmonia e controles do timbre", 9, secondary, false))
        heading.addView(headingText, LinearLayout.LayoutParams(0, -2, 1f))
        heading.addView(tile("AJUSTES AVANÇADOS  ⚙", 9).apply {
            background = rounded(Color.parseColor("#25394D"), Color.parseColor("#3D6C91"), 1, 9)
            minHeight = dp(42)
            setOnClickListener { showAdvancedPerformanceControls() }
        })
        content.addView(heading, LinearLayout.LayoutParams(-1, dp(52)).apply { bottomMargin = dp(8) })

        val statusCard = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = rounded(Color.parseColor("#151E29"), Color.parseColor("#2D4155"), 1, 11)
            setPadding(dp(12), dp(10), dp(12), dp(10))
        }
        val connectionStatus = label("", 10, Color.WHITE, true)
        val modeStatus = label("", 9, secondary, false)
        statusCard.addView(connectionStatus)
        statusCard.addView(modeStatus, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(4) })
        content.addView(statusCard, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(10) })

        val toggleCard = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = gradientSurface(
                Color.parseColor("#1A2A3D"), Color.parseColor("#121E2D"), edge, 1, 14
            )
            setPadding(dp(12), dp(10), dp(12), dp(11))
        }
        toggleCard.addView(label("EXECUÇÃO E HARMONIA", 11, amber, true))
        val rowA = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        val rowB = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        lateinit var arpButton: TextView
        lateinit var repeatButton: TextView
        lateinit var scaleButton: TextView
        lateinit var chordButton: TextView
        fun styleToggle(button: TextView, title: String, active: Boolean, accent: Int) {
            button.text = title + if (active) "  ·  ON" else "  ·  OFF"
            button.setTextColor(if (active) Color.parseColor("#10151B") else ink)
            button.background = rounded(
                if (active) accent else raised,
                if (active) accent else edge, 1, 9
            )
        }
        fun refresh() {
            styleToggle(arpButton, "ARPEGIADOR", softwareArpEnabled, Color.parseColor("#39B9E8"))
            styleToggle(repeatButton, "NOTE REPEAT", softwareRepeatEnabled, Color.parseColor("#39B9E8"))
            styleToggle(scaleButton, "SCALE", softwareScaleEnabled, Color.parseColor("#A78BFA"))
            styleToggle(chordButton, "CHORD", softwareChordEnabled, Color.parseColor("#A78BFA"))
            connectionStatus.text = if (ready) {
                "ÁUDIO PRONTO  ·  " + if (openId >= 0) "MIDI conectado" else "MIDI aguardando"
            } else "ÁUDIO INICIALIZANDO / INDISPONÍVEL"
            modeStatus.text = "Perfil: " + (if (liveProfile) "IGREJA / AO VIVO" else "CASA / ESTUDO") +
                "  ·  BPM " + performanceTempo + "  ·  divisão 1/" + performanceRate +
                "  ·  " + if (softwareLatchEnabled) "Latch ligado" else "Latch desligado"
        }
        fun toggleButton(title: String, accent: Int, action: () -> Unit): TextView =
            tile(title, 11).apply {
                minHeight = dp(52)
                setOnClickListener {
                    action()
                    refresh()
                }
                setTextColor(ink)
                background = rounded(raised, edge, 1, 9)
            }
        arpButton = toggleButton("ARPEGIADOR", Color.WHITE) { setSoftwareArp(!softwareArpEnabled) }
        repeatButton = toggleButton("NOTE REPEAT", Color.WHITE) { setSoftwareRepeat(!softwareRepeatEnabled) }
        scaleButton = toggleButton("SCALE", Color.WHITE) {
            softwareScaleEnabled = !softwareScaleEnabled
            savePerformanceControlSettings()
        }
        chordButton = toggleButton("CHORD", Color.WHITE) {
            softwareChordEnabled = !softwareChordEnabled
            savePerformanceControlSettings()
        }
        listOf(arpButton, repeatButton).forEach {
            rowA.addView(it, LinearLayout.LayoutParams(0, dp(52), 1f).apply { leftMargin = dp(3); rightMargin = dp(3) })
        }
        listOf(scaleButton, chordButton).forEach {
            rowB.addView(it, LinearLayout.LayoutParams(0, dp(52), 1f).apply { leftMargin = dp(3); rightMargin = dp(3) })
        }
        toggleCard.addView(rowA, LinearLayout.LayoutParams(-1, dp(56)).apply { topMargin = dp(8) })
        toggleCard.addView(rowB, LinearLayout.LayoutParams(-1, dp(56)).apply { topMargin = dp(4) })
        content.addView(toggleCard, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(10) })

        val rhythmCard = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = rounded(panel, edge, 1, 11)
            setPadding(dp(12), dp(9), dp(12), dp(10))
        }
        rhythmCard.addView(label("CONTROLE RÍTMICO", 11, amber, true))
        fun addPerformanceSlider(
            title: String, initial: Int, maxValue: Int, suffix: String,
            minValue: Int = 0, onChange: (Int) -> Unit
        ) {
            val header = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
            val value = label(initial.toString() + suffix, 10, ink, true)
            header.addView(label(title, 10, ink, true), LinearLayout.LayoutParams(0, dp(24), 1f))
            header.addView(value)
            rhythmCard.addView(header, LinearLayout.LayoutParams(-1, dp(25)).apply { topMargin = dp(5) })
            rhythmCard.addView(SeekBar(this).apply {
                min = minValue
                max = maxValue
                progress = initial.coerceIn(minValue, maxValue)
                setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                    override fun onProgressChanged(bar: SeekBar?, progress: Int, fromUser: Boolean) {
                        value.text = progress.toString() + suffix
                        if (fromUser) {
                            onChange(progress)
                            refresh()
                        }
                    }
                    override fun onStartTrackingTouch(bar: SeekBar?) {}
                    override fun onStopTrackingTouch(bar: SeekBar?) {}
                })
            }, LinearLayout.LayoutParams(-1, dp(48)))
        }
        addPerformanceSlider("ANDAMENTO", performanceTempo, 240, " BPM", 30) {
            performanceTempo = it
            performanceNextFrame = 0L
            savePerformanceControlSettings()
            applyDelayTime()
        }
        rhythmCard.addView(smkAction("TAP TEMPO · TOQUE NO PULSO", Color.parseColor("#39B9E8")).apply {
            setOnClickListener { tapTempo() }
        }, LinearLayout.LayoutParams(-1, dp(42)).apply { bottomMargin = dp(6) })
        addPerformanceSlider("GATE / DURAÇÃO", performanceGate, 100, "%", 10) {
            performanceGate = it
            savePerformanceControlSettings()
        }
        addPerformanceSlider("SWING", performanceSwing, 70, "%") {
            performanceSwing = it
            savePerformanceControlSettings()
        }
        content.addView(rhythmCard, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(10) })

        val mixerCard = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = rounded(panel, edge, 1, 11)
            setPadding(dp(12), dp(9), dp(12), dp(10))
        }
        mixerCard.addView(label("CONTROLES NA TELA · ALTERNATIVOS", 11, amber, true))
        fun addMixerSlider(title: String, initial: Int, onChange: (Int) -> Unit) {
            val header = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
            val value = label(initial.toString() + "%", 10, ink, true)
            header.addView(label(title, 10, ink, true), LinearLayout.LayoutParams(0, dp(24), 1f))
            header.addView(value)
            mixerCard.addView(header, LinearLayout.LayoutParams(-1, dp(25)).apply { topMargin = dp(4) })
            mixerCard.addView(SeekBar(this).apply {
                max = 100
                progress = initial.coerceIn(0, 100)
                setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                    override fun onProgressChanged(bar: SeekBar?, progress: Int, fromUser: Boolean) {
                        value.text = progress.toString() + "%"
                        if (fromUser) onChange(progress)
                    }
                    override fun onStartTrackingTouch(bar: SeekBar?) {}
                    override fun onStopTrackingTouch(bar: SeekBar?) {}
                })
            }, LinearLayout.LayoutParams(-1, dp(48)))
        }
        addMixerSlider("MASTER · NA TELA", (masterLevel / 1.5f * 100).toInt()) {
            setMasterLevel(it / 100f * 1.5f)
        }
        addMixerSlider("AMBIENTE · NA TELA", (padVolume * 100).toInt()) {
            setPadVolume(it / 100f)
            if (it > 0 && !padEnabled) setPadEnabled(true)
        }
        addMixerSlider("REVERB · NA TELA", (reverbLevel * 100).toInt()) {
            setReverbLevel(it / 100f)
            if (it > 0 && !reverbEnabled) setReverbEnabled(true)
        }
        addMixerSlider("DELAY · NA TELA", (delayLevel * 100).toInt()) {
            setDelayLevel(it / 100f)
            if (it > 0 && !delayEnabled) setDelayEnabled(true)
        }
        content.addView(mixerCard, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(10) })

        content.addView(tile("ABRIR AJUSTES COMPLETOS DE ARP, ESCALA, ACORDES E FX  →", 10).apply {
            background = rounded(Color.parseColor("#243448"), Color.parseColor("#3D5A78"), 1, 10)
            minHeight = dp(48)
            setOnClickListener { showAdvancedPerformanceControls() }
        }, LinearLayout.LayoutParams(-1, dp(50)))
        performanceScreenRefresh = { refresh() }
        refresh()
        page.addView(scroll, LinearLayout.LayoutParams(-1, 0, 1f))
        return page
    }

    private fun buildLibraryScreen(
        ink: Int, secondary: Int, amber: Int, panel: Int, raised: Int, edge: Int
    ): View {
        val page = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(12), dp(10), dp(12), dp(10))
        }
        val heading = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val headingText = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        headingText.addView(label("BIBLIOTECA", 17, ink, true))
        headingText.addView(label(
            "Seus instrumentos, timbres, kits e ferramentas.",
            9, secondary, false
        ).apply { setPadding(0, dp(3), 0, 0) })
        heading.addView(headingText, LinearLayout.LayoutParams(0, -2, 1f))
        heading.addView(label("▦", 25, Color.parseColor("#69D3EF"), true))
        page.addView(heading, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(8) })

        val scroll = ScrollView(this).apply {
            isFillViewport = true
            isVerticalScrollBarEnabled = false
        }
        val content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, dp(3), 0, dp(8))
        }
        scroll.addView(content, android.view.ViewGroup.LayoutParams(-1, -2))

        fun libraryEntry(
            glyph: String, title: String, subtitle: String,
            actionTitle: String, tint: Int, action: () -> Unit
        ) {
            val card = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                background = gradientSurface(
                    Color.parseColor("#1C2D41"), Color.parseColor("#142233"), edge, 1, 14
                )
                setPadding(dp(10), dp(9), dp(10), dp(9))
            }
            val icon = label(glyph, 22, tint, true).apply {
                gravity = Gravity.CENTER
                background = rounded(Color.parseColor("#263B50"), Color.parseColor("#3A5872"), 1, 10)
            }
            card.addView(icon, LinearLayout.LayoutParams(dp(46), dp(46)).apply {
                rightMargin = dp(10)
            })
            val texts = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
            texts.addView(label(title, 11, ink, true))
            texts.addView(label(subtitle, 8, secondary, false).apply {
                maxLines = 2
                setPadding(0, dp(4), 0, 0)
            })
            card.addView(texts, LinearLayout.LayoutParams(0, -2, 1f))
            card.addView(tile(actionTitle, 8).apply {
                background = rounded(Color.parseColor("#26384D"), Color.parseColor("#3B5876"), 1, 9)
                minWidth = dp(78)
                minHeight = dp(40)
                setOnClickListener { action() }
            })
            content.addView(card, LinearLayout.LayoutParams(-1, dp(68)).apply { bottomMargin = dp(7) })
        }

        libraryEntry(
            "♫", "MEUS TIMBRES",
            "Salve, carregue, renomeie e organize seus timbres personalizados.",
            "ABRIR", Color.parseColor("#67D4F1")
        ) { showTonePresetManager() }
        libraryEntry(
            "▤", "BIBLIOTECA DE TECLADOS",
            "SoundFonts internos e bancos SF2/SF3 importados.",
            "ABRIR", Color.parseColor("#C3A0FF")
        ) { showSoundFontManager() }
        libraryEntry(
            "▦", "BANCOS DE PADS",
            "Organize kits, samples e coleções da seção de bateria.",
            "ABRIR", Color.parseColor("#F2B65B")
        ) { showDrumPadPackManager() }
        libraryEntry(
            "◎", "DIAGNÓSTICO",
            "Confira áudio, rota USB, conexão MIDI e controles.",
            "VER STATUS", Color.parseColor("#72DDAA")
        ) { showDiagnosticsDialog() }

        page.addView(scroll, LinearLayout.LayoutParams(-1, 0, 1f))
        return page
    }

        private fun buildKeyboardScreen(
        ink: Int, secondary: Int, amber: Int, panel: Int, raised: Int, edge: Int
    ): View {
        val page = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(10), dp(8), dp(10), dp(8))
        }
        val titleRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        val titles = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        titles.addView(label("SMK-37 · INSTRUMENTO", 13, ink, true))
        toneNameLabel = label(activeToneName.ifBlank { "Piano acústico" }, 9, secondary, false).apply {
            setPadding(0, dp(3), 0, 0)
        }
        titles.addView(toneNameLabel)
        titleRow.addView(titles, LinearLayout.LayoutParams(0, -2, 1f))
        titleRow.addView(smkAction("BIBLIOTECAS", amber).apply {
            textSize = 9f
            setOnClickListener { showToneCategoryPicker() }
        }, LinearLayout.LayoutParams(dp(116), dp(38)).apply { rightMargin = dp(5) })
        titleRow.addView(smkAction("PACKS +", Color.parseColor("#3CA7F5")).apply {
            textSize = 9f
            setOnClickListener { showSoundFontManager() }
        }, LinearLayout.LayoutParams(dp(68), dp(38)).apply { rightMargin = dp(4) })
        titleRow.addView(smkAction("CONTROLES", Color.parseColor("#16B8C8")).apply {
            textSize = 8f
            setOnClickListener { setMainScreen(3) }
        }, LinearLayout.LayoutParams(dp(92), dp(38)))
        page.addView(titleRow, LinearLayout.LayoutParams(-1, dp(40)).apply { bottomMargin = dp(4) })

        val toneCategoryModeRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        toneCategoryGroupButtons.clear()
        listOf("ESTILOS", "INSTRUMENTOS").forEachIndexed { index, group ->
            val button = smkAction(group, Color.parseColor("#54C8E8")).apply {
                textSize = 9f
                minHeight = dp(29)
                setOnClickListener { setToneCategoryGroup(group) }
            }
            toneCategoryGroupButtons.add(group to button)
            toneCategoryModeRow.addView(button, LinearLayout.LayoutParams(0, dp(29), 1f).apply {
                if (index == 0) rightMargin = dp(4) else leftMargin = dp(4)
            })
        }
        page.addView(toneCategoryModeRow, LinearLayout.LayoutParams(-1, dp(30)).apply {
            bottomMargin = dp(3)
        })
        updateToneCategoryGroupButtons()

        val toneCategories = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        categoryStrip = toneCategories
        tonesCategoryStrip = toneCategories
        val toneCategoryScroll = HorizontalScrollView(this).apply {
            isHorizontalScrollBarEnabled = false
            isVerticalScrollBarEnabled = false
            addView(toneCategories, android.view.ViewGroup.LayoutParams(-2, -1))
        }
        categoryScroll = toneCategoryScroll
        tonesCategoryScroll = toneCategoryScroll
        page.addView(toneCategoryScroll, LinearLayout.LayoutParams(-1, dp(34)).apply { bottomMargin = dp(6) })

        val controls = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            background = rounded(panel, edge, 1, 10)
            setPadding(dp(6), dp(5), dp(6), dp(5))
        }
        fun group(title: String, body: View, weight: Float) {
            val column = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(6), 0, dp(6), 0) }
            column.addView(label(title, 8, secondary, true), LinearLayout.LayoutParams(-1, dp(18)))
            column.addView(body)
            controls.addView(column, LinearLayout.LayoutParams(0, -1, weight))
        }

        val octaveControl = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        val octaveDown = smkAction("−").apply {
            setOnClickListener {
                octaveShift = (octaveShift - 1).coerceIn(-3, 3)
                synthPianoKeyboard?.shiftOctave(-1)
                octaveValueLabel?.text = octaveShift.toString()
                pianoRangeLabel?.text = synthPianoKeyboard?.rangeLabel() ?: "C3–C6"
            }
        }
        octaveValueLabel = label(octaveShift.toString(), 10, ink, true).apply { gravity = Gravity.CENTER }
        val octaveUp = smkAction("+").apply {
            setOnClickListener {
                octaveShift = (octaveShift + 1).coerceIn(-3, 3)
                synthPianoKeyboard?.shiftOctave(1)
                octaveValueLabel?.text = octaveShift.toString()
                pianoRangeLabel?.text = synthPianoKeyboard?.rangeLabel() ?: "C3–C6"
            }
        }
        octaveControl.addView(octaveDown, LinearLayout.LayoutParams(dp(32), dp(32)))
        octaveControl.addView(octaveValueLabel, LinearLayout.LayoutParams(0, dp(32), 1f))
        octaveControl.addView(octaveUp, LinearLayout.LayoutParams(dp(32), dp(32)))
        group("OITAVA", octaveControl, 1f)

        val transposeControl = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        val transposeDown = smkAction("−").apply {
            setOnClickListener {
                transposeSemitones = (transposeSemitones - 1).coerceIn(-12, 12)
                transposeValueLabel?.text = transposeSemitones.toString()
            }
        }
        transposeValueLabel = label(transposeSemitones.toString(), 10, ink, true).apply { gravity = Gravity.CENTER }
        val transposeUp = smkAction("+").apply {
            setOnClickListener {
                transposeSemitones = (transposeSemitones + 1).coerceIn(-12, 12)
                transposeValueLabel?.text = transposeSemitones.toString()
            }
        }
        transposeControl.addView(transposeDown, LinearLayout.LayoutParams(dp(32), dp(32)))
        transposeControl.addView(transposeValueLabel, LinearLayout.LayoutParams(0, dp(32), 1f))
        transposeControl.addView(transposeUp, LinearLayout.LayoutParams(dp(32), dp(32)))
        group("TRANSPOSIÇÃO", transposeControl, 1.1f)

        sustainButton = smkAction(if (sustainEnabled) "SUSTAIN ON" else "SUSTAIN OFF", Color.parseColor("#39B9E8"), sustainEnabled).apply {
            setOnClickListener { setSustainEnabled(!sustainEnabled) }
        }
        group("SUSTAIN", sustainButton!!, 0.85f)
        splitButton = smkAction(if (splitEnabled) "SPLIT ON" else "SPLIT OFF", Color.parseColor("#A78BFA"), splitEnabled).apply {
            setOnClickListener { setSplitEnabled(!splitEnabled) }
        }
        group("DIVISÃO", splitButton!!, 0.85f)
        page.addView(controls, LinearLayout.LayoutParams(-1, dp(55)).apply { bottomMargin = dp(7) })

        // A tela é voltada ao instrumento físico, não à execução por teclas na tela.
        val physicalDeck = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            background = rounded(Color.parseColor("#131C27"), Color.parseColor("#34465B"), 1, 12)
            setPadding(dp(18), dp(16), dp(18), dp(16))
        }
        val monitorHeader = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        monitorHeader.addView(label("MONITOR DE TECLAS", 11, amber, true),
            LinearLayout.LayoutParams(0, dp(34), 1f))
        val touchModeButton = smkAction("TOQUE NA TELA · OFF", Color.parseColor("#39B9E8"))
        touchModeButton.textSize = 9f
        touchModeButton.setOnClickListener {
            virtualKeyboardTouchEnabled = !virtualKeyboardTouchEnabled
            synthPianoKeyboard?.setTouchEnabled(virtualKeyboardTouchEnabled)
            touchModeButton.text = if (virtualKeyboardTouchEnabled) "TOQUE NA TELA · ON" else "TOQUE NA TELA · OFF"
            touchModeButton.background = rounded(
                if (virtualKeyboardTouchEnabled) Color.parseColor("#39B9E8") else Color.parseColor("#202630"),
                if (virtualKeyboardTouchEnabled) Color.parseColor("#39B9E8") else Color.parseColor("#303743"), 1, 9
            )
            touchModeButton.setTextColor(if (virtualKeyboardTouchEnabled) Color.parseColor("#10151B") else Color.WHITE)
        }
        monitorHeader.addView(touchModeButton, LinearLayout.LayoutParams(dp(156), dp(34)))
        physicalDeck.addView(monitorHeader, LinearLayout.LayoutParams(-1, dp(36)))
        synthPianoKeyboard = SynthPianoKeyboard(
            this,
            { inputNote, velocity ->
                val outputNote = transformVirtualNote(inputNote)
                synchronized(virtualOutputNotes) { virtualOutputNotes[inputNote] = outputNote }
                if (ready) NativeSynth.noteOn(0, outputNote, shapeVelocity(velocity))
            },
            { inputNote ->
                val outputNote = synchronized(virtualOutputNotes) { virtualOutputNotes.remove(inputNote) }
                    ?: transformVirtualNote(inputNote)
                if (ready) NativeSynth.noteOff(0, outputNote)
            },
            baseMidiNote = 36,
            octaveCount = 3
        ).apply {
            setTouchEnabled(virtualKeyboardTouchEnabled)
            setBackgroundColor(Color.TRANSPARENT)
        }
        physicalDeck.addView(synthPianoKeyboard, LinearLayout.LayoutParams(-1, dp(116)).apply {
            bottomMargin = dp(8)
        })
        physicalDeck.addView(label("EXECUÇÃO PELO TECLADO FÍSICO", 13, amber, true).apply {
            gravity = Gravity.CENTER
        })
        physicalKeyboardStatusLabel = label(
            if (openId >= 0) "$openName conectado · pronto para tocar" else "Aguardando conexão USB / MIDI",
            16, Color.WHITE, true
        ).apply {
            gravity = Gravity.CENTER
            setPadding(0, dp(12), 0, dp(8))
        }
        physicalDeck.addView(physicalKeyboardStatusLabel)
        physicalDeck.addView(label(
            "Toque nas teclas do SMK-37 Pro. O Keys Worship recebe o MIDI, aplica o timbre e os efeitos e envia o áudio pela saída selecionada.",
            10, secondary, false
        ).apply {
            gravity = Gravity.CENTER
            setPadding(dp(6), dp(4), dp(6), dp(14))
        })
        val hardwareActions = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
        }
        hardwareActions.addView(smkAction("MAPEAR CONTROLES", Color.parseColor("#39B9E8")).apply {
            textSize = 9f
            setOnClickListener { showKnobMappingDialog() }
        }, LinearLayout.LayoutParams(0, dp(44), 1f).apply { rightMargin = dp(5) })
        hardwareActions.addView(smkAction("MIXER / FADERS", Color.parseColor("#36C9A5")).apply {
            textSize = 9f
            setOnClickListener { setMainScreen(1) }
        }, LinearLayout.LayoutParams(0, dp(44), 1f).apply { leftMargin = dp(5) })
        physicalDeck.addView(hardwareActions, LinearLayout.LayoutParams(-1, dp(46)))
        physicalDeck.addView(label(
            "DICA: conecte o SMK-37 por USB. Escolha o timbre nesta tela e toque no teclado físico; os controles aprendidos continuam funcionando nas outras telas.",
            9, secondary, false
        ).apply {
            gravity = Gravity.CENTER
            setPadding(dp(6), dp(12), dp(6), 0)
        })
        page.addView(physicalDeck, LinearLayout.LayoutParams(-1, 0, 1f))
        return page
    }


    /**
     * Visão de palco: conexão, timbre ativo, níveis essenciais e liberação de emergência.
     * O fluxo principal de execução permanece no controlador MIDI físico.
     */

    private fun loadStageSetlist() {
        if (stageSetlistLoaded) return
        stageSetlistLoaded = true
        stageSetlist.clear()
        currentStageSong = stageSetlistPreferences.getString("current_song", "") ?: ""
        try {
            val array = org.json.JSONArray(stageSetlistPreferences.getString("entries", "[]") ?: "[]")
            for (i in 0 until array.length()) {
                val item = array.optJSONObject(i) ?: continue
                val song = item.optString("song").trim().take(48)
                val tone = item.optString("tone").trim().take(64)
                val sf = item.optInt("sf", 0)
                val bank = item.optInt("bank", 0)
                val program = item.optInt("program", 0)
                if (song.isNotBlank() && tone.isNotBlank() && sf in 0 until MAX_SOUND_FONT_SLOTS &&
                    bank in 0..16383 && program in 0..127) {
                    stageSetlist.add(StageSetlistEntry(song, tone, sf, bank, program, item.optBoolean("custom", false)))
                }
            }
        } catch (_: Exception) {
            stageSetlist.clear()
        }
    }

    private fun saveStageSetlist() {
        val array = org.json.JSONArray()
        stageSetlist.forEach { entry ->
            array.put(org.json.JSONObject().apply {
                put("song", entry.songName)
                put("tone", entry.toneName)
                put("sf", entry.soundFont)
                put("bank", entry.bank)
                put("program", entry.program)
                put("custom", entry.custom)
            })
        }
        stageSetlistPreferences.edit()
            .putString("entries", array.toString())
            .putString("current_song", currentStageSong)
            .apply()
    }


    private fun snapshotCurrentTone(name: String): UserTonePreset = UserTonePreset(
        name = name.take(28),
        sourcePreset = selectedPreset,
        soundFont = activeToneSf,
        bank = activeToneBank,
        program = activeToneProgram,
        master = masterLevel,
        reverb = reverbLevel,
        delay = delayLevel,
        reverbEnabled = reverbEnabled,
        delayEnabled = delayEnabled,
        padEnabled = padEnabled,
        padVolume = padVolume,
        selectedDrumKit = selectedDrumKit,
        selectedPadPackName = selectedPadPackName,
        drumLevel = drumLevel,
        drumMode = false,
        velocityCurve = velocityCurve,
        transpose = transposeSemitones,
        padReverb = padReverbLevel,
        padDelay = padDelayLevel,
        padReverbEnabled = padReverbEnabled,
        padDelayEnabled = padDelayEnabled,
        performanceArpEnabled = softwareArpEnabled,
        performanceRepeatEnabled = softwareRepeatEnabled,
        performanceScaleEnabled = softwareScaleEnabled,
        performanceChordEnabled = softwareChordEnabled,
        performanceLatchEnabled = softwareLatchEnabled,
        performanceTempo = performanceTempo,
        performanceGate = performanceGate,
        performanceSwing = performanceSwing,
        performanceRate = performanceRate,
        performanceArpMode = performanceArpMode,
        performanceScaleRoot = performanceScaleRoot,
        performanceScaleType = performanceScaleType,
        performanceChordQuality = performanceChordQuality,
        performanceChordExtension = performanceChordExtension,
        toneCutoff = toneCutoff,
        toneDrive = toneDrive,
        toneEqLow = toneEqLow,
        toneEqMid = toneEqMid,
        toneEqHigh = toneEqHigh,
        masterCompressor = masterCompressor,
        toneChorus = toneChorus,
        delaySyncMode = delaySyncMode,
        delayManualMs = delayManualMs
    )

    private fun addCurrentToneToSetlist() {
        if (!ready) {
            Toast.makeText(this, "Aguarde o áudio ficar pronto", Toast.LENGTH_SHORT).show()
            return
        }
        val field = EditText(this).apply {
            hint = "Nome da música"
            setSingleLine(true)
            setText(activeToneName.ifBlank { Presets.list[selectedPreset.coerceIn(0, Presets.list.lastIndex)].name })
            setSelection(text.length)
        }
        val wrap = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(18), dp(8), dp(18), dp(4))
            addView(label("A música será associada ao timbre atual.", 10, muted, false))
            addView(field, LinearLayout.LayoutParams(-1, dp(52)).apply { topMargin = dp(8) })
        }
        AlertDialog.Builder(this).setTitle("ADICIONAR À SETLIST").setView(wrap)
            .setPositiveButton("SALVAR") { _, _ ->
                val name = field.text.toString().trim().take(48)
                if (name.isBlank()) {
                    Toast.makeText(this, "Informe o nome da música", Toast.LENGTH_SHORT).show()
                    return@setPositiveButton
                }
                loadStageSetlist()
                currentStageSong = name
                val snapshotName = ("SETLIST " + name.take(12) + " " +
                    Integer.toHexString(name.lowercase(Locale.ROOT).hashCode())).take(28)
                val snapshotIndex = userTonePresets.indexOfFirst { it.name == snapshotName }
                if (snapshotIndex < 0 && userTonePresets.size >= MAX_USER_TONE_PRESETS) {
                    Toast.makeText(this, "Biblioteca cheia: remova timbres antigos antes de salvar cenas na setlist.", Toast.LENGTH_LONG).show()
                    return@setPositiveButton
                }
                val snapshot = snapshotCurrentTone(snapshotName)
                if (snapshotIndex >= 0) userTonePresets[snapshotIndex] = snapshot
                else userTonePresets.add(0, snapshot)
                val entry = StageSetlistEntry(
                    name, snapshotName,
                    activeToneSf.coerceIn(0, MAX_SOUND_FONT_SLOTS - 1),
                    activeToneBank.coerceIn(0, 16383),
                    activeToneProgram.coerceIn(0, 127),
                    true
                )
                val existing = stageSetlist.indexOfFirst { it.songName.equals(name, true) }
                if (existing >= 0) {
                    val old = stageSetlist[existing]
                    stageSetlist[existing] = entry
                    if (old.custom && old.toneName != snapshotName &&
                        stageSetlist.none { it.custom && it.toneName == old.toneName } &&
                        old.toneName.startsWith("SETLIST ")) {
                        userTonePresets.removeAll { it.name == old.toneName }
                    }
                } else stageSetlist.add(entry)
                persistUserTonePresets()
                saveStageSetlist()
                stageScreenRefresh?.invoke()
                Toast.makeText(this, "Música salva na setlist", Toast.LENGTH_SHORT).show()
                showStageSetlist()
            }.setNegativeButton("CANCELAR", null).show()
    }

    private fun recallStageSetlistEntry(entry: StageSetlistEntry) {
        if (!ready) return
        ensureMelodicMode()
        currentStageSong = entry.songName
        clearPerformanceState()
        releasePhysicalMidiState()
        synthPianoKeyboard?.releaseAll()
        NativeSynth.panic()
        val customPreset = if (entry.custom) userTonePresets.firstOrNull {
            it.name == entry.toneName && it.soundFont == entry.soundFont &&
                it.bank == entry.bank && it.program == entry.program
        } else null
        if (customPreset != null) {
            applyUserTonePreset(customPreset)
        } else {
            val builtInIndex = Presets.list.indexOfFirst {
                it.sf == entry.soundFont && it.prog == entry.program && it.name == entry.toneName
            }
            if (builtInIndex >= 0) {
                choose(builtInIndex)
            } else {
                activeToneName = entry.toneName
                activeToneSf = entry.soundFont
                activeToneBank = entry.bank
                activeToneProgram = entry.program
                activeToneCustom = entry.custom
                NativeSynth.programBank(activeToneSf, activeToneBank, activeToneProgram)
                saveProfilePerformance()
                updateDrumLibraryHeader()
                renderGrid()
            }
        }
        saveStageSetlist()
        stageScreenRefresh?.invoke()
        Toast.makeText(this, "Música carregada: " + entry.songName, Toast.LENGTH_SHORT).show()
    }


    private fun exportStageSetlist() {
        loadStageSetlist()
        val root = org.json.JSONObject().put("format", "keys-worship-setlist").put("version", 1)
        val entries = org.json.JSONArray()
        stageSetlist.forEach { entry ->
            entries.put(org.json.JSONObject()
                .put("song", entry.songName).put("tone", entry.toneName)
                .put("sf", entry.soundFont).put("bank", entry.bank)
                .put("program", entry.program).put("custom", entry.custom))
        }
        root.put("entries", entries)
        root.put("current_song", currentStageSong)
        persistUserTonePresets()
        val allPresets = JSONArray(userTonePreferences.getString(toneLibraryKey(), "[]") ?: "[]")
        val referencedSceneNames = stageSetlist.filter { it.custom }.map { it.toneName }.toSet()
        val scenes = JSONArray()
        for (i in 0 until allPresets.length()) {
            val preset = allPresets.optJSONObject(i) ?: continue
            if (preset.optString("name") in referencedSceneNames) scenes.put(preset)
        }
        root.put("scenes", scenes)
        val share = Intent(Intent.ACTION_SEND).apply {
            type = "application/json"
            putExtra(Intent.EXTRA_SUBJECT, "Keys Worship · Setlist")
            putExtra(Intent.EXTRA_TEXT, root.toString(2))
        }
        try { startActivity(Intent.createChooser(share, "Exportar setlist")) }
        catch (_: Exception) {
            Toast.makeText(this, "Não foi possível compartilhar a setlist", Toast.LENGTH_LONG).show()
        }
    }

    @Suppress("DEPRECATION")
    private fun requestStageSetlistImport() {
        val intent = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
            type = "application/json"
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        try { startActivityForResult(intent, 8806) }
        catch (_: Exception) {
            Toast.makeText(this, "Não foi possível abrir o arquivo da setlist", Toast.LENGTH_LONG).show()
        }
    }

    private fun importStageSetlist(uri: Uri) {
        Thread {
            var imported = mutableListOf<StageSetlistEntry>()
            var importedScenes = JSONArray()
            var importedCurrentSong = ""
            var failure: String? = null
            try {
                val raw = contentResolver.openInputStream(uri)?.bufferedReader()?.use { it.readText() }
                    ?: throw IllegalStateException("Não foi possível ler o arquivo.")
                val root = org.json.JSONObject(raw)
                if (root.optString("format") != "keys-worship-setlist" ||
                    root.optInt("version", -1) != 1) {
                    throw IllegalArgumentException("Este arquivo não é uma setlist Keys Worship compatível.")
                }
                importedScenes = root.optJSONArray("scenes") ?: JSONArray()
                importedCurrentSong = root.optString("current_song").trim().take(48)
                val entries = root.optJSONArray("entries")
                    ?: throw IllegalArgumentException("A lista de músicas está vazia ou inválida.")
                for (i in 0 until entries.length()) {
                    val item = entries.optJSONObject(i) ?: continue
                    val song = item.optString("song").trim().take(48)
                    val tone = item.optString("tone").trim().take(64)
                    val sf = item.optInt("sf", -1)
                    val bank = item.optInt("bank", -1)
                    val program = item.optInt("program", -1)
                    if (song.isNotBlank() && tone.isNotBlank() && sf in 0 until MAX_SOUND_FONT_SLOTS &&
                        bank in 0..16383 && program in 0..127) {
                        imported.add(StageSetlistEntry(song, tone, sf, bank, program, item.optBoolean("custom", false)))
                    }
                }
                if (imported.isEmpty()) throw IllegalArgumentException("O arquivo não contém músicas válidas.")
            } catch (error: Exception) {
                failure = error.message ?: "Falha ao importar setlist."
            }
            val errorMessage = failure
            val scenesToImport = importedScenes
            val currentSongToImport = importedCurrentSong
            runOnUiThread {
                if (errorMessage != null) {
                    Toast.makeText(this, errorMessage, Toast.LENGTH_LONG).show()
                } else {
                    val currentScenes = try {
                        JSONArray(userTonePreferences.getString(toneLibraryKey(), "[]") ?: "[]")
                    } catch (_: Exception) { JSONArray() }
                    val scenesByName = linkedMapOf<String, JSONObject>()
                    fun keepScene(item: JSONObject, requireSetlistName: Boolean) {
                        val sceneName = item.optString("name").trim()
                        val sf = item.optInt("sf", -1)
                        val program = item.optInt("program", -1)
                        val bank = item.optInt("bank", 0)
                        if (sceneName.isNotBlank() &&
                            (!requireSetlistName || sceneName.startsWith("SETLIST ")) &&
                            sf in 0 until MAX_SOUND_FONT_SLOTS &&
                            program in 0..127 && bank in 0..16383) scenesByName[sceneName] = item
                    }
                    for (i in 0 until currentScenes.length())
                        currentScenes.optJSONObject(i)?.let { keepScene(it, false) }
                    for (i in 0 until scenesToImport.length())
                        scenesToImport.optJSONObject(i)?.let { keepScene(it, false) }
                    val mergedScenes = JSONArray()
                    scenesByName.values.take(MAX_USER_TONE_PRESETS).forEach { mergedScenes.put(it) }
                    userTonePreferences.edit().putString(toneLibraryKey(), mergedScenes.toString()).apply()
                    loadUserTonePresets(liveProfile)
                    imported.forEach { incoming ->
                        val index = stageSetlist.indexOfFirst { it.songName.equals(incoming.songName, true) }
                        if (index >= 0) stageSetlist[index] = incoming else stageSetlist.add(incoming)
                    }
                    if (currentSongToImport.isNotBlank() &&
                        stageSetlist.any { it.songName.equals(currentSongToImport, true) }) {
                        currentStageSong = currentSongToImport
                    } else if (stageSetlist.none { it.songName == currentStageSong }) {
                        currentStageSong = ""
                    }
                    val referencedSnapshots = stageSetlist.filter { it.custom }.map { it.toneName }.toSet()
                    userTonePresets.removeAll {
                        it.name.startsWith("SETLIST ") && it.name !in referencedSnapshots
                    }
                    persistUserTonePresets()
                    saveStageSetlist()
                    stageScreenRefresh?.invoke()
                    Toast.makeText(
                        this,
                        imported.size.toString() + " músicas importadas. SoundFonts e packs de pads precisam existir nos mesmos slots/nomes.",
                        Toast.LENGTH_LONG
                    ).show()
                    showStageSetlist()
                }
            }
        }.start()
    }

    private fun renameStageSetlistEntry(entry: StageSetlistEntry) {
        val field = EditText(this).apply {
            setSingleLine(true)
            setText(entry.songName)
            setSelection(text.length)
        }
        AlertDialog.Builder(this).setTitle("RENOMEAR MÚSICA").setView(field)
            .setPositiveButton("SALVAR") { _, _ ->
                val name = field.text.toString().trim().take(48)
                if (name.isBlank()) {
                    Toast.makeText(this, "O nome não pode ficar vazio", Toast.LENGTH_SHORT).show()
                    return@setPositiveButton
                }
                val index = stageSetlist.indexOf(entry)
                if (index >= 0) {
                    val duplicate = stageSetlist.indexOfFirst { it.songName.equals(name, true) }
                    if (duplicate >= 0 && duplicate != index) {
                        Toast.makeText(this, "Já existe uma música com esse nome", Toast.LENGTH_SHORT).show()
                        return@setPositiveButton
                    }
                    stageSetlist[index] = entry.copy(songName = name)
                    if (currentStageSong == entry.songName) currentStageSong = name
                    stageScreenRefresh?.invoke()
                    saveStageSetlist()
                    showStageSetlist()
                }
            }.setNegativeButton("CANCELAR", null).show()
    }

    private fun showStageSetlist() {
        loadStageSetlist()
        val panel = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(12), dp(6), dp(12), dp(6))
        }
        if (stageSetlist.isEmpty()) {
            panel.addView(label(
                "Sua setlist está vazia. Adicione uma música na tela PALCO para guardar o timbre associado.",
                12, Color.WHITE, false
            ))
        } else {
            stageSetlist.toList().forEachIndexed { index, entry ->
                val row = LinearLayout(this).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER_VERTICAL
                    background = rounded(Color.parseColor("#182432"), Color.parseColor("#34465B"), 1, 10)
                    setPadding(dp(10), dp(8), dp(8), dp(8))
                }
                val info = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
                val scene = userTonePresets.firstOrNull { it.name == entry.toneName }
                val sceneDetails = scene?.let {
                    "BPM ${it.performanceTempo} · Kit " +
                        drumKits[it.selectedDrumKit.coerceIn(0, drumKits.lastIndex)].name +
                        " · Pack " + it.selectedPadPackName + " · " +
                        (if (it.reverbEnabled) "Reverb" else "Sem reverb") + " · " +
                        (if (it.delayEnabled) "Delay" else "Sem delay")
                } ?: "Timbre: " + entry.toneName
                info.addView(label((index + 1).toString() + ". " + entry.songName, 12, Color.WHITE, true))
                info.addView(label(sceneDetails, 9, muted, false))
                row.addView(info, LinearLayout.LayoutParams(0, -2, 1f))
                row.addView(smkAction("↑", Color.parseColor("#39B9E8")).apply {
                    setOnClickListener {
                        val currentIndex = stageSetlist.indexOf(entry)
                        if (currentIndex > 0) {
                            java.util.Collections.swap(stageSetlist, currentIndex, currentIndex - 1)
                            saveStageSetlist()
                            showStageSetlist()
                        }
                    }
                }, LinearLayout.LayoutParams(dp(32), dp(38)).apply { rightMargin = dp(3) })
                row.addView(smkAction("↓", Color.parseColor("#39B9E8")).apply {
                    setOnClickListener {
                        val currentIndex = stageSetlist.indexOf(entry)
                        if (currentIndex >= 0 && currentIndex < stageSetlist.lastIndex) {
                            java.util.Collections.swap(stageSetlist, currentIndex, currentIndex + 1)
                            saveStageSetlist()
                            showStageSetlist()
                        }
                    }
                }, LinearLayout.LayoutParams(dp(32), dp(38)).apply { rightMargin = dp(3) })
                row.addView(smkAction("CARREGAR", Color.parseColor("#36C9A5")).apply {
                    setOnClickListener {
                        recallStageSetlistEntry(entry)
                        showStageSetlist()
                    }
                }, LinearLayout.LayoutParams(dp(92), dp(38)))
                row.setOnLongClickListener {
                    AlertDialog.Builder(this@MainActivity)
                        .setTitle(entry.songName)
                        .setItems(arrayOf("RENOMEAR MÚSICA", "REMOVER DA SETLIST")) { _, action ->
                            if (action == 0) renameStageSetlistEntry(entry)
                            else {
                                val currentIndex = stageSetlist.indexOf(entry)
                                if (currentIndex >= 0) stageSetlist.removeAt(currentIndex)
                                if (currentStageSong == entry.songName) currentStageSong = ""
                                if (entry.custom && entry.toneName.startsWith("SETLIST ") &&
                                    stageSetlist.none { it.custom && it.toneName == entry.toneName }) {
                                    userTonePresets.removeAll { it.name == entry.toneName }
                                    persistUserTonePresets()
                                }
                                saveStageSetlist()
                                stageScreenRefresh?.invoke()
                                showStageSetlist()
                            }
                        }.setNegativeButton("CANCELAR", null).show()
                    true
                }
                panel.addView(row, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(6) })
            }
        }
        val backupRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        backupRow.addView(smkAction("EXPORTAR", Color.parseColor("#39B9E8")).apply {
            setOnClickListener { exportStageSetlist() }
        }, LinearLayout.LayoutParams(0, dp(40), 1f).apply { rightMargin = dp(5) })
        backupRow.addView(smkAction("IMPORTAR", Color.parseColor("#A78BFA")).apply {
            setOnClickListener { requestStageSetlistImport() }
        }, LinearLayout.LayoutParams(0, dp(40), 1f))
        panel.addView(backupRow, LinearLayout.LayoutParams(-1, dp(40)).apply { topMargin = dp(5) })
        val scroll = ScrollView(this).apply { addView(panel) }
        AlertDialog.Builder(this).setTitle("SETLIST · " + stageSetlist.size + " MÚSICAS")
            .setView(scroll).setPositiveButton("FECHAR", null)
            .setNeutralButton("ADICIONAR TIMBRE ATUAL") { _, _ -> addCurrentToneToSetlist() }
            .show()
    }

    private fun buildStageScreen(
        ink: Int, secondary: Int, amber: Int, panel: Int, raised: Int, edge: Int
    ): View {
        loadStageSetlist()
        val page = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(12), dp(10), dp(12), dp(10))
        }
        val scroll = ScrollView(this).apply {
            isFillViewport = true
            isVerticalScrollBarEnabled = false
        }
        val content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(2), dp(2), dp(2), dp(8))
        }
        scroll.addView(content, android.view.ViewGroup.LayoutParams(-1, -2))

        val header = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val titleBlock = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        titleBlock.addView(label("PALCO", 20, ink, true))
        titleBlock.addView(label("Instrumento pronto para execução física", 10, secondary, false))
        header.addView(titleBlock, LinearLayout.LayoutParams(0, -2, 1f))
        header.addView(smkAction("SETLIST", Color.parseColor("#39B9E8")).apply {
            setOnClickListener { showStageSetlist() }
        }, LinearLayout.LayoutParams(dp(86), dp(44)).apply { rightMargin = dp(6) })
        header.addView(smkAction("CENAS", Color.parseColor("#A78BFA")).apply {
            setOnClickListener { showTonePresetManager() }
        }, LinearLayout.LayoutParams(dp(82), dp(44)).apply { rightMargin = dp(5) })
        header.addView(smkAction("TAP", Color.parseColor("#39B9E8")).apply {
            setOnClickListener { tapTempo() }
        }, LinearLayout.LayoutParams(dp(54), dp(44)))
        content.addView(header, LinearLayout.LayoutParams(-1, dp(52)).apply { bottomMargin = dp(8) })

        val statusCard = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            background = rounded(Color.parseColor("#142331"), Color.parseColor("#34516A"), 1, 12)
            setPadding(dp(12), dp(10), dp(12), dp(10))
        }
        val statusDot = View(this).apply {
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(Color.parseColor("#FFB020"))
            }
        }
        statusCard.addView(statusDot, LinearLayout.LayoutParams(dp(10), dp(10)).apply { rightMargin = dp(9) })
        val statusText = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        val statusTitle = label("PREPARANDO ÁUDIO", 12, Color.WHITE, true)
        val statusDetail = label("Verificando controlador e saída...", 10, secondary, false)
        statusText.addView(statusTitle)
        statusText.addView(statusDetail, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(3) })
        statusCard.addView(statusText, LinearLayout.LayoutParams(0, -2, 1f))
        content.addView(statusCard, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(8) })

        val toneCard = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            background = rounded(panel, edge, 1, 12)
            setPadding(dp(14), dp(10), dp(14), dp(10))
        }
        val toneInfo = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        val songStatus = label(
            "MÚSICA: " + currentStageSong.ifBlank { "NÃO SELECIONADA" },
            10, amber, true
        )
        stageSongStatusLabel = songStatus
        toneInfo.addView(songStatus)
        toneInfo.addView(label("TIMBRE ATIVO", 10, amber, true))
        val toneTitle = label(activeToneName.ifBlank { "Piano acústico" }, 19, Color.WHITE, true)
        toneInfo.addView(toneTitle, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(3) })
        val toneSub = label("Perfil " + (if (liveProfile) "IGREJA / AO VIVO" else "CASA / ESTUDO"), 10, secondary, false)
        toneInfo.addView(toneSub, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(2) })
        toneCard.addView(toneInfo, LinearLayout.LayoutParams(0, -2, 1f))
        toneCard.addView(smkAction("TIMBRES", Color.parseColor("#36C9A5")).apply {
            setOnClickListener { setMainScreen(2) }
        }, LinearLayout.LayoutParams(dp(100), dp(44)))
        content.addView(toneCard, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(8) })
        content.addView(smkAction("＋ ADICIONAR MÚSICA À SETLIST", Color.parseColor("#A78BFA")).apply {
            setOnClickListener { addCurrentToneToSetlist() }
        }, LinearLayout.LayoutParams(-1, dp(44)).apply { bottomMargin = dp(8) })

        val levelsCard = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = rounded(panel, edge, 1, 12)
            setPadding(dp(12), dp(9), dp(12), dp(8))
        }
        levelsCard.addView(label("CONTROLES RÁPIDOS", 11, amber, true))
        fun quickSlider(index: Int, title: String, initial: Int, maxValue: Int = 100, suffix: String = "%",
                        onChange: (Int) -> Unit) {
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
            }
            val valueLabel = label("$initial$suffix", 11, Color.WHITE, true)
            stageQuickValues[index] = valueLabel
            row.addView(label(title, 10, ink, true), LinearLayout.LayoutParams(0, dp(26), 1f))
            row.addView(valueLabel)
            levelsCard.addView(row, LinearLayout.LayoutParams(-1, dp(26)).apply { topMargin = dp(3) })
            val stageSlider = SeekBar(this).apply {
                max = maxValue
                progress = initial.coerceIn(0, maxValue)
                minHeight = dp(42)
                splitTrack = false
                progressTintList = android.content.res.ColorStateList.valueOf(amber)
                thumbTintList = android.content.res.ColorStateList.valueOf(Color.WHITE)
                contentDescription = title
                setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                    override fun onProgressChanged(seek: SeekBar?, progress: Int, fromUser: Boolean) {
                        valueLabel.text = "$progress$suffix"
                        if (fromUser) onChange(progress)
                    }
                    override fun onStartTrackingTouch(seek: SeekBar?) {}
                    override fun onStopTrackingTouch(seek: SeekBar?) {}
                })
            }
            stageQuickSliders[index] = stageSlider
            levelsCard.addView(stageSlider, LinearLayout.LayoutParams(-1, dp(48)))
        }
        quickSlider(0, "MASTER · AJUSTE NA TELA", (masterLevel / 1.5f * 100f).toInt(), 100) {
            setMasterLevel(it / 100f * 1.5f)
        }
        quickSlider(1, "AMBIENTE · AJUSTE NA TELA", (padVolume * 100f).toInt()) {
            setPadVolume(it / 100f)
            setPadEnabled(it > 0)
        }
        quickSlider(2, "REVERB · AJUSTE NA TELA", (reverbLevel * 100f).toInt()) {
            setReverbLevel(it / 100f)
            setReverbEnabled(it > 0)
        }
        quickSlider(3, "DELAY · AJUSTE NA TELA", (delayLevel * 100f).toInt()) {
            setDelayLevel(it / 100f)
            setDelayEnabled(it > 0)
        }
        content.addView(levelsCard, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(8) })

        val bottomRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        bottomRow.addView(smkAction("MIDI / CONTROLES", Color.parseColor("#39B9E8")).apply {
            setOnClickListener { setMainScreen(2) }
        }, LinearLayout.LayoutParams(0, dp(48), 1f).apply { rightMargin = dp(6) })
        bottomRow.addView(smkAction("PANIC · LIBERAR NOTAS", Color.parseColor("#D9535D")).apply {
            setOnClickListener {
                releasePhysicalMidiState()
                synthPianoKeyboard?.releaseAll()
                if (ready) NativeSynth.panic()
                Toast.makeText(this@MainActivity, "Todas as notas foram liberadas", Toast.LENGTH_SHORT).show()
            }
        }, LinearLayout.LayoutParams(0, dp(48), 1f))
        content.addView(bottomRow, LinearLayout.LayoutParams(-1, dp(48)).apply { bottomMargin = dp(6) })

        stageScreenRefresh = {
            statusTitle.text = when {
                !ready -> "ÁUDIO INDISPONÍVEL / INICIALIZANDO"
                openId >= 0 -> "ÁUDIO PRONTO · MIDI CONECTADO"
                else -> "ÁUDIO PRONTO · MIDI AGUARDANDO"
            }
            val smkUsbAudioDetected = preferredKeyboardOutputId() != null
            val keyboardStatus = when {
                openId >= 0 -> openName
                smkUsbAudioDetected -> "SMK-37 detectado · MIDI conectando"
                else -> "Conecte o SMK-37"
            }
            statusDetail.text = keyboardStatus +
                "  ·  " + (if (useAudioTrackBackend) "AudioTrack" else "AAudio") +
                "  ·  " + outputButton.text
            stageSongStatusLabel?.text = "MÚSICA: " + currentStageSong.ifBlank { "NÃO SELECIONADA" }
            toneTitle.text = activeToneName.ifBlank { Presets.list[selectedPreset.coerceIn(0, Presets.list.lastIndex)].name }
            toneSub.text = "Perfil " + (if (liveProfile) "IGREJA / AO VIVO" else "CASA / ESTUDO") +
                "  ·  BPM " + performanceTempo +
                (if (padEnabled) "  ·  CAMADA AMBIENTE ATIVA" else "  ·  CAMADA AMBIENTE OFF")
            val currentLevels = intArrayOf(
                (masterLevel / 1.5f * 100f).toInt().coerceIn(0, 100),
                (padVolume * 100f).toInt().coerceIn(0, 100),
                (reverbLevel * 100f).toInt().coerceIn(0, 100),
                (delayLevel * 100f).toInt().coerceIn(0, 100)
            )
            for (index in currentLevels.indices) {
                stageQuickValues[index]?.text = currentLevels[index].toString() + "%"
                stageQuickSliders[index]?.let { slider ->
                    if (slider.progress != currentLevels[index]) slider.progress = currentLevels[index]
                }
            }
            statusDot.background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(if (ready && openId >= 0) Color.parseColor("#27C982")
                    else if (ready) Color.parseColor("#FFB020") else Color.parseColor("#E35B5D"))
            }
        }
        stageScreenRefresh?.invoke()
        page.addView(scroll, LinearLayout.LayoutParams(-1, 0, 1f))
        return page
    }

    private fun refreshStageScreen() {
        ui.post { stageScreenRefresh?.invoke() }
    }

    private fun setMainScreen(index: Int, updateMode: Boolean = true) {
        mainScreen = index.coerceIn(0, 5)
        padsScreen?.visibility = if (mainScreen == 0) View.VISIBLE else View.GONE
        mixerScreen?.visibility = if (mainScreen == 1) View.VISIBLE else View.GONE
        keyboardScreen?.visibility = if (mainScreen == 2) View.VISIBLE else View.GONE
        performanceScreen?.visibility = if (mainScreen == 3) View.VISIBLE else View.GONE
        libraryScreen?.visibility = if (mainScreen == 4) View.VISIBLE else View.GONE
        stageScreen?.visibility = if (mainScreen == 5) View.VISIBLE else View.GONE
        mainScreenTabs.forEach { (screenIndex, tab) ->
            val selected = screenIndex == mainScreen
            tab.background = if (selected) gradientSurface(
                Color.parseColor("#6DDBF2"), Color.parseColor("#2B9BBE"),
                Color.parseColor("#9CEBFA"), 1, 11
            ) else rounded(
                Color.parseColor("#19283A"), Color.parseColor("#31465D"), 1, 11
            )
            tab.setTextColor(if (selected) Color.parseColor("#071521")
                else Color.parseColor("#D5E2EF"))
            tab.elevation = if (selected) dp(2).toFloat() else 0f
        }
        if (updateMode) {
            when (mainScreen) {
                0 -> setMode(true)
                2 -> setMode(false)
            }
        } else {
            updateDrumLibraryHeader()
            updateCategoryStrip()
        }
        if (mainScreen == 2) toneNameLabel?.text = activeToneName.ifBlank { Presets.list[selectedPreset].name }
        updatePadAnimationLoop()
        if (mainScreen == 3) performanceScreenRefresh?.invoke()
        if (mainScreen == 5) stageScreenRefresh?.invoke()
    }

    private fun setPadSensitivity(value: Float) {
        padSensitivity = value.coerceIn(0.25f, 1.5f)
        responsePreferences.edit().putFloat("pad_sensitivity", padSensitivity).apply()
        padSensitivityValueLabel?.text = (padSensitivity * 100f).toInt().toString() + "%"
    }

    private fun shapePadVelocity(input: Int): Int =
        (input.coerceIn(1, 127) * padSensitivity).toInt().coerceIn(1, 127)

    private fun transformPhysicalNote(note: Int): Int {
        val splitOffset = if (splitEnabled && note < 60) -12 else 0
        return (note + octaveShift * 12 + transposeSemitones + splitOffset).coerceIn(0, 127)
    }

    private fun transformVirtualNote(note: Int): Int {
        val splitOffset = if (splitEnabled && note < 60) -12 else 0
        return (note + transposeSemitones + splitOffset).coerceIn(0, 127)
    }

    private fun setSustainEnabled(enabled: Boolean) {
        sustainEnabled = enabled
        if (ready) for (channel in 0 until 16) if (channel != 9) NativeSynth.cc(channel, 64, if (enabled) 127 else 0)
        sustainButton?.apply {
            text = if (enabled) "SUSTAIN ON" else "SUSTAIN OFF"
            background = rounded(if (enabled) Color.parseColor("#39B9E8") else Color.parseColor("#202630"), Color.parseColor("#303743"), 1, 9)
            setTextColor(if (enabled) Color.parseColor("#10151B") else Color.WHITE)
        }
    }

    private fun setSplitEnabled(enabled: Boolean) {
        splitEnabled = enabled
        splitButton?.apply {
            text = if (enabled) "SPLIT ON · C4" else "SPLIT OFF"
            background = rounded(if (enabled) Color.parseColor("#A78BFA") else Color.parseColor("#202630"), Color.parseColor("#303743"), 1, 9)
            setTextColor(if (enabled) Color.parseColor("#10151B") else Color.WHITE)
        }
    }

    private fun setMasterMuted(muted: Boolean) {
        masterMuted = muted
        if (ready) NativeSynth.gain(if (muted) 0f else masterLevel * audioFocusScale)
        masterMuteButton?.apply {
            text = if (muted) "ATIVAR ÁUDIO" else "MUDO"
            background = rounded(
                if (muted) Color.parseColor("#2BA77B") else Color.parseColor("#E35B63"),
                if (muted) Color.parseColor("#2BA77B") else Color.parseColor("#E35B63"), 1, 9
            )
        }
    }

    private fun updateMasterUi() {
        masterValueLabel?.text = (masterLevel * 100f).toInt().toString() + "%"
        masterFader?.setValue((masterLevel / 1.5f).coerceIn(0f, 1f))
        masterMuteButton?.text = if (masterMuted) "ATIVAR ÁUDIO" else "MUDO"
        vuMeter?.progress = Regex("PK:(\\d+)%").find(lastAudioDiagnostics)?.groupValues?.getOrNull(1)?.toIntOrNull()?.coerceIn(0, 100) ?: 0
    }

    private fun loadSoundFontPresets(
        pack: SoundFontPack,
        onLoaded: (List<SoundFontPreset>) -> Unit
    ) {
        Thread {
            val presets = try {
                val raw = NativeSynth.listSoundFontPresets(pack.slot)
                val array = JSONArray(raw)
                buildList {
                    for (index in 0 until array.length()) {
                        val item = array.optJSONObject(index) ?: continue
                        val bank = item.optInt("bank", -1)
                        val program = item.optInt("program", -1)
                        val name = item.optString("name", "").trim()
                        if (bank in 0..16383 && program in 0..127 && name.isNotBlank()) {
                            add(SoundFontPreset(bank, program, name))
                        }
                    }
                }
            } catch (_: Exception) {
                emptyList()
            }
            ui.post { onLoaded(presets) }
        }.start()
    }

    private fun showSoundFontPresetPicker(
        pack: SoundFontPack,
        presets: List<SoundFontPreset>,
        title: String = pack.name
    ) {
        if (presets.isEmpty()) {
            AlertDialog.Builder(this)
                .setTitle(title)
                .setMessage("Este banco não retornou presets de instrumento. Confira se o arquivo SoundFont foi carregado corretamente.")
                .setPositiveButton("OK", null)
                .show()
            return
        }
        val names = presets.map { preset ->
            "B${preset.bank.toString().padStart(3, '0')} · ${preset.name} · P${preset.program + 1}"
        }.toTypedArray()
        AlertDialog.Builder(this)
            .setTitle(title)
            .setItems(names) { _, selected ->
                presets.getOrNull(selected)?.let { applyImportedSoundFont(pack, it) }
            }
            .setNegativeButton("FECHAR", null)
            .show()
    }

    private fun showSoundFontFamilyPicker(pack: SoundFontPack) {
        if (!ready) {
            Toast.makeText(this, "A biblioteca de áudio ainda está carregando.", Toast.LENGTH_SHORT).show()
            return
        }
        loadSoundFontPresets(pack) { presets ->
            if (presets.isEmpty()) {
                AlertDialog.Builder(this)
                    .setTitle(pack.name)
                    .setMessage("Não foi possível ler os nomes dos instrumentos deste SoundFont.")
                    .setPositiveButton("OK", null)
                    .show()
                return@loadSoundFontPresets
            }
            val banks = presets.groupBy { it.bank }.toSortedMap()
            if (banks.size <= 1) {
                showSoundFontPresetPicker(pack, presets, "${pack.name} · INSTRUMENTOS")
                return@loadSoundFontPresets
            }
            val bankEntries = banks.entries.toList()
            val bankLabels = bankEntries.map { (bank, entries) ->
                "BANCO $bank · ${entries.size} SONS"
            }.toTypedArray()
            AlertDialog.Builder(this)
                .setTitle("${pack.name} · ESCOLHA O BANCO")
                .setItems(bankLabels) { _, selected ->
                    bankEntries.getOrNull(selected)?.let { entry ->
                        showSoundFontPresetPicker(
                            pack,
                            entry.value,
                            "${pack.name} · BANCO ${entry.key}"
                        )
                    }
                }
                .setNegativeButton("VOLTAR") { _, _ -> showSoundFontManager() }
                .show()
        }
    }

    private fun saveToneNavigationState() {
        toneUiPreferences.edit()
            .putString("last_category", selectedToneCategory)
            .putString("last_category_group", selectedToneCategoryGroup)
            .putString("last_synth_family", selectedSynthFamily)
            .apply()
    }

    private fun factoryTone(
        collection: String,
        id: String,
        name: String,
        description: String,
        program: Int,
        soundFont: Int = 0,
        master: Float = 0.70f,
        reverb: Float = 0.22f,
        delay: Float = 0.0f,
        reverbEnabled: Boolean = true,
        delayEnabled: Boolean = false,
        padEnabled: Boolean = false,
        padVolume: Float = 0.0f,
        padReverb: Float = 0.30f,
        padDelay: Float = 0.0f,
        padReverbEnabled: Boolean = false,
        padDelayEnabled: Boolean = false,
        transpose: Int = 0,
        velocityCurve: Int = 1
    ) = FactoryTonePreset(
        collection, id, name, description, soundFont, program,
        master, reverb, delay, reverbEnabled, delayEnabled,
        padEnabled, padVolume, padReverb, padDelay,
        padReverbEnabled, padDelayEnabled, transpose, velocityCurve
    )

    // Coleções de fábrica construídas com instrumentos sampleados dos SoundFonts
    // GeneralUser GS e Kawai que já acompanham o app. Não são apenas nomes de marca:
    // cada cartão seleciona um programa de instrumento e aplica uma combinação de FX.
    private val factoryTonePresets = listOf(
        // WORSHIP · piano, camadas suaves e teclas para louvor
        factoryTone("WORSHIP", "worship_piano_intimo", "Piano Íntimo", "Grand macio para momentos calmos", 0, soundFont = 1, master = 0.66f, reverb = 0.20f),
        factoryTone("WORSHIP", "worship_grand_hall", "Grand Hall", "Piano amplo com cauda de sala", 0, soundFont = 1, master = 0.70f, reverb = 0.44f),
        factoryTone("WORSHIP", "worship_grand_layer", "Grand + Warm Layer", "Piano com camada quente ao fundo", 0, soundFont = 1, master = 0.70f, reverb = 0.34f, delay = 0.12f, delayEnabled = true, padEnabled = true, padVolume = 0.25f, padReverb = 0.42f, padReverbEnabled = true),
        factoryTone("WORSHIP", "worship_piano_delay", "Piano Atmosférico", "Piano com delay e pad sustentado", 0, master = 0.68f, reverb = 0.40f, delay = 0.26f, delayEnabled = true, padEnabled = true, padVolume = 0.32f, padReverb = 0.48f, padDelay = 0.12f, padReverbEnabled = true, padDelayEnabled = true),
        factoryTone("WORSHIP", "worship_ep_soft", "Electric Piano Soft", "Teclas macias com espaço e profundidade", 4, master = 0.72f, reverb = 0.30f, delay = 0.18f, delayEnabled = true, padEnabled = true, padVolume = 0.18f, padReverb = 0.34f, padReverbEnabled = true),
        factoryTone("WORSHIP", "worship_ep_glass", "Electric Piano Glass", "Ataque brilhante com delay discreto", 5, master = 0.70f, reverb = 0.24f, delay = 0.22f, delayEnabled = true),
        factoryTone("WORSHIP", "worship_church_organ", "Church Organ", "Órgão de igreja com ambiência", 19, master = 0.72f, reverb = 0.36f),
        factoryTone("WORSHIP", "worship_strings", "Strings Worship", "Cordas largas para acompanhar o piano", 48, master = 0.64f, reverb = 0.46f, padEnabled = true, padVolume = 0.16f, padReverb = 0.40f, padReverbEnabled = true),
        factoryTone("WORSHIP", "worship_choir", "Choir Aahs", "Vocal coral suave para sustentar acordes", 52, master = 0.62f, reverb = 0.48f),
        factoryTone("WORSHIP", "worship_warm_pad", "Warm Pad", "Camada contínua e macia", 89, master = 0.62f, reverb = 0.50f, delay = 0.10f, delayEnabled = true),

        // SOLOS · timbres de destaque, leads agudos e leads graves
        factoryTone("SOLOS", "solo_square_clean", "Square Lead", "Lead definido para frases rápidas", 80, master = 0.72f, reverb = 0.16f, delay = 0.16f, delayEnabled = true),
        factoryTone("SOLOS", "solo_saw_high", "Saw Lead · Agudo", "Lead brilhante com registro elevado", 81, master = 0.72f, reverb = 0.20f, delay = 0.24f, delayEnabled = true, transpose = 12),
        factoryTone("SOLOS", "solo_calliope", "Calliope Lead", "Lead brilhante com presença", 82, master = 0.70f, reverb = 0.18f, delay = 0.12f, delayEnabled = true),
        factoryTone("SOLOS", "solo_chiff_pluck", "Chiff Pluck", "Ataque curto para solos articulados", 83, master = 0.72f, reverb = 0.12f, delay = 0.28f, delayEnabled = true),
        factoryTone("SOLOS", "solo_charang", "Charang Solo", "Lead expressivo com bastante recorte", 84, master = 0.72f, reverb = 0.26f, delay = 0.16f, delayEnabled = true),
        factoryTone("SOLOS", "solo_voice", "Voice Lead", "Lead vocalizado com ambiência", 85, master = 0.68f, reverb = 0.34f, delay = 0.22f, delayEnabled = true),
        factoryTone("SOLOS", "solo_fifths", "Fifths Lead", "Lead aberto para melodias amplas", 86, master = 0.68f, reverb = 0.32f, delay = 0.28f, delayEnabled = true),
        factoryTone("SOLOS", "solo_bass_lead_low", "Bass + Lead · Grave", "Camada grave para frases encorpadas", 87, master = 0.76f, reverb = 0.12f, delay = 0.08f, delayEnabled = true, transpose = -12),
        factoryTone("SOLOS", "solo_synth_bass_low", "Synth Bass Solo", "Solo grave e eletrônico", 38, master = 0.78f, reverb = 0.10f, transpose = -12),
        factoryTone("SOLOS", "solo_overdrive", "Overdrive Solo", "Guitarra saturada para frases de destaque", 29, master = 0.72f, reverb = 0.22f, delay = 0.10f, delayEnabled = true),
        factoryTone("SOLOS", "solo_distortion", "Distortion Lead", "Guitarra distorcida com cauda curta", 30, master = 0.68f, reverb = 0.18f, delay = 0.08f, delayEnabled = true),

        // ELETRÔNICO · bass, synth leads, brass e efeitos digitais
        factoryTone("ELETRÔNICO", "electro_bass_1", "Synth Bass 1", "Grave eletrônico firme", 38, master = 0.78f, reverb = 0.08f),
        factoryTone("ELETRÔNICO", "electro_bass_2", "Synth Bass 2", "Grave eletrônico com mais corpo", 39, master = 0.76f, reverb = 0.12f),
        factoryTone("ELETRÔNICO", "electro_square", "Square Pulse", "Pulso digital para riffs e melodias", 80, master = 0.72f, reverb = 0.12f, delay = 0.12f, delayEnabled = true),
        factoryTone("ELETRÔNICO", "electro_saw", "Saw Drive", "Lead serrilhado com presença", 81, master = 0.72f, reverb = 0.16f, delay = 0.18f, delayEnabled = true),
        factoryTone("ELETRÔNICO", "electro_poly", "Poly Synth", "Sintetizador cheio para acordes", 90, master = 0.68f, reverb = 0.28f, delay = 0.14f, delayEnabled = true),
        factoryTone("ELETRÔNICO", "electro_brass", "Synth Brass", "Metais sintéticos para ataques fortes", 62, master = 0.72f, reverb = 0.18f),
        factoryTone("ELETRÔNICO", "electro_crystal", "Crystal FX", "Textura cristalina e brilhante", 98, master = 0.66f, reverb = 0.36f, delay = 0.24f, delayEnabled = true),
        factoryTone("ELETRÔNICO", "electro_atmosphere", "Atmosphere FX", "Efeito amplo para introduções", 99, master = 0.62f, reverb = 0.48f, delay = 0.28f, delayEnabled = true),

        // BLUES · piano elétrico, órgão e guitarras
        factoryTone("BLUES", "blues_ep1", "Electric Piano Blues", "Tecla elétrica clássica para blues", 4, master = 0.72f, reverb = 0.20f),
        factoryTone("BLUES", "blues_ep2", "Electric Piano Bite", "Ataque mais marcado para riffs", 5, master = 0.74f, reverb = 0.18f),
        factoryTone("BLUES", "blues_jazz_guitar", "Jazz Guitar", "Guitarra limpa e redonda", 26, master = 0.70f, reverb = 0.16f),
        factoryTone("BLUES", "blues_clean_guitar", "Clean Guitar", "Guitarra limpa com brilho", 27, master = 0.72f, reverb = 0.18f, delay = 0.06f, delayEnabled = true),
        factoryTone("BLUES", "blues_overdrive", "Blues Overdrive", "Drive moderado para solo", 29, master = 0.72f, reverb = 0.20f, delay = 0.08f, delayEnabled = true),
        factoryTone("BLUES", "blues_rock_organ", "Rock Organ", "Órgão encorpado para blues", 18, master = 0.74f, reverb = 0.22f),
        factoryTone("BLUES", "blues_drawbar", "Drawbar Organ", "Órgão clássico para acompanhamento", 16, master = 0.72f, reverb = 0.18f),
        factoryTone("BLUES", "blues_bass_fretless", "Fretless Blues Bass", "Baixo fretless para linhas suaves", 35, master = 0.76f, reverb = 0.10f),

        // BAIXOS · sons de baixo reais do banco interno, sem depender do SMK
        factoryTone("BAIXOS", "bass_acoustic", "Acoustic Bass", "Baixo acústico para jazz e worship", 32, master = 0.78f, reverb = 0.08f),
        factoryTone("BAIXOS", "bass_finger", "Electric Finger", "Baixo elétrico finger", 33, master = 0.80f, reverb = 0.08f),
        factoryTone("BAIXOS", "bass_pick", "Electric Pick", "Baixo elétrico com ataque de palheta", 34, master = 0.78f, reverb = 0.06f),
        factoryTone("BAIXOS", "bass_fretless", "Fretless Bass", "Baixo sem trastes e timbre macio", 35, master = 0.78f, reverb = 0.10f),
        factoryTone("BAIXOS", "bass_slap_1", "Slap Bass 1", "Slap com ataque e estalo", 36, master = 0.78f, reverb = 0.06f),
        factoryTone("BAIXOS", "bass_slap_2", "Slap Bass 2", "Slap mais encorpado", 37, master = 0.78f, reverb = 0.06f),
        factoryTone("BAIXOS", "bass_synth_1", "Synth Bass 1", "Baixo eletrônico para linhas graves", 38, master = 0.80f, reverb = 0.04f),
        factoryTone("BAIXOS", "bass_synth_2", "Synth Bass 2", "Baixo eletrônico com textura diferente", 39, master = 0.78f, reverb = 0.06f),

        // AMBIENTES · camadas, pads e texturas longas
        factoryTone("AMBIENTES", "amb_new_age", "New Age Pad", "Camada suave para sustentar acordes", 88, master = 0.62f, reverb = 0.50f),
        factoryTone("AMBIENTES", "amb_warm_pad", "Warm Pad", "Pad quente com cauda longa", 89, master = 0.62f, reverb = 0.54f),
        factoryTone("AMBIENTES", "amb_poly_pad", "Polysynth Pad", "Camada mais definida e moderna", 90, master = 0.64f, reverb = 0.42f, delay = 0.12f, delayEnabled = true),
        factoryTone("AMBIENTES", "amb_choir_pad", "Choir Pad", "Camada coral para momentos suaves", 91, master = 0.60f, reverb = 0.52f),
        factoryTone("AMBIENTES", "amb_bowed_pad", "Bowed Pad", "Textura de cordas sustentadas", 92, master = 0.60f, reverb = 0.50f),
        factoryTone("AMBIENTES", "amb_halo_pad", "Halo Pad", "Ambiência ampla e brilhante", 94, master = 0.60f, reverb = 0.54f, delay = 0.18f, delayEnabled = true),
        factoryTone("AMBIENTES", "amb_sweep_pad", "Sweep Pad", "Textura que cresce e se movimenta", 95, master = 0.60f, reverb = 0.46f, delay = 0.22f, delayEnabled = true),
        factoryTone("AMBIENTES", "amb_strings", "String Ensemble", "Cordas largas para fundos", 48, master = 0.64f, reverb = 0.48f, padEnabled = true, padVolume = 0.15f, padReverb = 0.44f, padReverbEnabled = true),
        factoryTone("AMBIENTES", "amb_choir", "Choir Aahs", "Voz coral com bastante espaço", 52, master = 0.60f, reverb = 0.52f),
        factoryTone("AMBIENTES", "amb_fx", "Soundtrack FX", "Textura cinematográfica para introduções", 97, master = 0.58f, reverb = 0.50f, delay = 0.20f, delayEnabled = true)
    )

    private fun factoryCollectionTitle(collection: String): String = when (collection) {
        "WORSHIP" -> "WORSHIP · TECLAS E CAMADAS"
        "SOLOS" -> "SOLOS · LEADS E DESTAQUES"
        "ELETRÔNICO" -> "ELETRÔNICO · SYNTH E FX"
        "BLUES" -> "BLUES · PIANO, ÓRGÃO E GUITARRA"
        "BAIXOS" -> "BAIXOS · 8 SONORIDADES"
        "AMBIENTES" -> "AMBIENTES · PADS E TEXTURAS"
        else -> "BIBLIOTECA DE TIMBRES"
    }

    private fun factoryCollectionAccent(collection: String): Int = when (collection) {
        "WORSHIP" -> Color.parseColor("#47A9E8")
        "SOLOS" -> Color.parseColor("#A78BFA")
        "ELETRÔNICO" -> Color.parseColor("#38C6C8")
        "BLUES" -> Color.parseColor("#E3A34C")
        "BAIXOS" -> Color.parseColor("#36C9A5")
        "AMBIENTES" -> Color.parseColor("#D98DBB")
        else -> Color.parseColor("#FFB020")
    }

    private fun showFactoryToneLibrary(collection: String) {
        if (!ready) {
            Toast.makeText(this, "O áudio ainda está carregando.", Toast.LENGTH_SHORT).show()
            return
        }
        selectedToneCategory = collection
        saveToneNavigationState()
        val presets = factoryTonePresets.filter { it.collection == collection }
        if (presets.isEmpty()) {
            Toast.makeText(this, "Esta biblioteca ainda não tem presets.", Toast.LENGTH_SHORT).show()
            return
        }

        val accent = factoryCollectionAccent(collection)
        val body = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(13), dp(10), dp(13), dp(12))
        }
        val hero = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = rounded(Color.parseColor("#17212D"), Color.parseColor("#34465B"), 1, 13)
            setPadding(dp(13), dp(11), dp(13), dp(11))
        }
        hero.addView(label("COLEÇÃO DE PERFORMANCE", 8, accent, true))
        hero.addView(label(factoryCollectionTitle(collection), 16, Color.WHITE, true).apply {
            setPadding(0, dp(4), 0, dp(3))
        })
        hero.addView(label(
            presets.size.toString() + " presets prontos · cada cartão carrega instrumento, efeitos e camada",
            9, Color.parseColor("#A9B8C9"), false
        ))
        body.addView(hero, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(9) })

        lateinit var dialog: AlertDialog
        val columns = 2
        presets.chunked(columns).forEach { rowPresets ->
            val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
            rowPresets.forEach { preset ->
                val active = activeToneName == (preset.collection + " · " + preset.name)
                val tags = buildList {
                    if (preset.reverbEnabled) add("REV " + (preset.reverb * 100f).toInt() + "%")
                    if (preset.delayEnabled) add("DLY " + (preset.delay * 100f).toInt() + "%")
                    if (preset.padEnabled) add("LAYER " + (preset.padVolume * 100f).toInt() + "%")
                    if (preset.transpose != 0) add(if (preset.transpose > 0) "+12 SEMI" else "-12 SEMI")
                }.joinToString(" · ").ifBlank { "FX DESLIGADOS" }
                val card = tile(
                    preset.name + "\n" + preset.description + "\n" + tags,
                    9
                ).apply {
                    isAllCaps = false
                    gravity = Gravity.CENTER_VERTICAL
                    maxLines = 4
                    minHeight = dp(82)
                    setPadding(dp(10), dp(8), dp(10), dp(8))
                    setTextColor(Color.WHITE)
                    background = if (active)
                        rounded(accent, accent, 2, 11)
                    else
                        rounded(Color.parseColor("#202A36"), Color.parseColor("#3A4A5F"), 1, 11)
                    contentDescription = preset.name + ". " + preset.description + ". " + tags
                    setOnClickListener {
                        dialog.dismiss()
                        applyFactoryTonePreset(preset)
                    }
                }
                row.addView(card, LinearLayout.LayoutParams(0, dp(88), 1f).apply {
                    setMargins(dp(3), dp(3), dp(3), dp(3))
                })
            }
            repeat(columns - rowPresets.size) {
                row.addView(View(this), LinearLayout.LayoutParams(0, dp(88), 1f))
            }
            body.addView(row, LinearLayout.LayoutParams(-1, dp(94)))
        }

        if (collection == "BAIXOS") {
            body.addView(tile("VER BAIXOS DOS PACKS IMPORTADOS", 9).apply {
                isAllCaps = false
                background = rounded(Color.parseColor("#183B35"), Color.parseColor("#36C9A5"), 1, 10)
                setTextColor(Color.WHITE)
                setOnClickListener {
                    dialog.dismiss()
                    val packs = listOf(
                        SoundFontPack(0, "GENERALUSER GS · INTERNO", gmSoundFontPath)
                    ) + soundFontPacks.sortedBy { it.slot }
                    showToneCategoryBrowser("BAIXOS", packs)
                }
            }, LinearLayout.LayoutParams(-1, dp(42)).apply { topMargin = dp(7) })
        }

        body.addView(tile("＋  IMPORTAR OUTROS SOUNDFONTS / PACKS", 9).apply {
            isAllCaps = false
            background = rounded(Color.parseColor("#243D53"), Color.parseColor("#3CA7F5"), 1, 10)
            setTextColor(Color.WHITE)
            setOnClickListener {
                dialog.dismiss()
                showSoundFontManager()
            }
        }, LinearLayout.LayoutParams(-1, dp(42)).apply { topMargin = dp(7) })

        val scroll = ScrollView(this).apply {
            isFillViewport = true
            isVerticalScrollBarEnabled = false
            addView(body, android.view.ViewGroup.LayoutParams(-1, -2))
        }
        dialog = AlertDialog.Builder(this)
            .setTitle("KEYS WORSHIP · BIBLIOTECAS")
            .setView(scroll)
            .setNegativeButton("FECHAR", null)
            .create()
        dialog.show()
        dialog.window?.setLayout(
            (resources.displayMetrics.widthPixels * 0.92f).toInt(),
            (resources.displayMetrics.heightPixels * 0.82f).toInt()
        )
    }

    private fun applyFactoryTonePreset(preset: FactoryTonePreset) {
        ensureMelodicMode()
        if (!ready) {
            Toast.makeText(this, "O áudio ainda está carregando.", Toast.LENGTH_SHORT).show()
            return
        }
        releasePhysicalMidiState()
        synthPianoKeyboard?.releaseAll()
        NativeSynth.panic()

        selectedToneCategory = preset.collection
        saveToneNavigationState()
        selectedPreset = Presets.list.indexOfFirst {
            it.sf == preset.soundFont && it.prog == preset.program
        }.takeIf { it >= 0 } ?: selectedPreset
        activeToneName = preset.collection + " · " + preset.name
        activeToneSf = preset.soundFont
        activeToneBank = 0
        activeToneProgram = preset.program.coerceIn(0, 127)
        activeToneCustom = false
        NativeSynth.programBank(activeToneSf, activeToneBank, activeToneProgram)

        setMasterLevel(preset.master)
        setReverbLevel(preset.reverb)
        setDelayLevel(preset.delay)
        setReverbEnabled(preset.reverbEnabled)
        setDelayEnabled(preset.delayEnabled)
        setPadVolume(preset.padVolume)
        setPadEnabled(preset.padEnabled)
        setPadReverbLevel(preset.padReverb)
        setPadDelayLevel(preset.padDelay)
        setPadReverbEnabled(preset.padReverbEnabled)
        setPadDelayEnabled(preset.padDelayEnabled)
        setVelocityCurve(preset.velocityCurve)
        armAllPhysicalControlsPickup()
        transposeSemitones = preset.transpose.coerceIn(-12, 12)
        transposeValueLabel?.text = transposeSemitones.toString()

        saveProfileEffects()
        saveProfilePerformance()
        toneNameLabel?.text = activeToneName
        updateDrumLibraryHeader()
        renderGrid()
        Toast.makeText(this, preset.name + " carregado · " + preset.collection, Toast.LENGTH_SHORT).show()
        status("Preset de performance ativo · " + preset.name, true)
        refreshStageScreen()
    }

    private fun toneCategoryRange(category: String, synthFamily: String = selectedSynthFamily): IntRange? =
        when (category) {
            "PIANO" -> 0..3
            "ELÉTRICOS" -> 4..7
            "ÓRGÃOS" -> 16..23
            "GUITARRAS" -> 24..31
            "BAIXOS" -> 32..39
            "CORDAS" -> 40..55
            "METAIS" -> 56..63
            "SOPROS" -> 64..79
            "SYNTH" -> when (synthFamily) {
                "LEADS" -> 80..87
                "PADS" -> 88..95
                "FX" -> 96..103
                else -> 80..103
            }
            "OUTROS" -> 104..119
            "TODOS" -> 0..127
            else -> null
        }

    private fun toneCategoryKeywords(category: String, synthFamily: String = selectedSynthFamily): List<String> =
        when (category) {
            "PIANO" -> listOf("piano", "grand", "upright", "acoustic")
            "ELÉTRICOS" -> listOf("electric piano", "e.piano", "epiano", "clav", "harpsichord")
            "ÓRGÃOS" -> listOf("organ", "órgão", "church", "drawbar", "percussive")
            "GUITARRAS" -> listOf("guitar", "guitarra", "nylon", "steel", "clean")
            "BAIXOS" -> listOf("bass", "baixo", "slap", "fretless", "finger")
            "CORDAS" -> listOf("violin", "viola", "cello", "string", "harp", "timpani")
            "METAIS" -> listOf("brass", "trumpet", "trombone", "tuba", "horn")
            "SOPROS" -> listOf("sax", "flute", "clarinet", "oboe", "bassoon", "piccolo", "recorder")
            "SYNTH" -> when (synthFamily) {
                "LEADS" -> listOf("lead", "solo", "square", "saw", "chiff", "charang")
                "PADS" -> listOf("pad", "warm", "polysynth", "choir", "halo", "sweep", "bowed")
                "FX" -> listOf("fx", "effect", "rain", "crystal", "atmosphere", "echo", "sci-fi")
                else -> listOf("synth", "lead", "pad", "fx", "ambient")
            }
            "OUTROS" -> listOf("sitar", "banjo", "shamisen", "koto", "kalimba", "bag pipe", "bell", "agogo")
            else -> emptyList()
        }

    private fun showBassLibrary() {
        showFactoryToneLibrary("BAIXOS")
    }

    private fun showSynthSoundLibrary() {
        selectedToneCategory = "SYNTH"
        saveToneNavigationState()
        val packs = listOf(
            SoundFontPack(0, "GENERALUSER GS · INTERNO", gmSoundFontPath)
        ) + soundFontPacks.sortedBy { it.slot }
        showToneCategoryBrowser("SYNTH", packs, selectedSynthFamily)
    }

    private fun showToneCategoryPicker() {
        val category = selectedToneCategory
        if (category in setOf("WORSHIP", "SOLOS", "ELETRÔNICO", "BLUES", "BAIXOS", "AMBIENTES")) {
            showFactoryToneLibrary(category)
            return
        }
        val packs = mutableListOf(
            SoundFontPack(0, "GENERALUSER GS · INTERNO", gmSoundFontPath)
        )
        // O Kawai Stereo Grand já vem no aplicativo; agora ele aparece de forma
        // explícita na categoria Piano, em vez de ficar escondido como banco interno.
        if (category == "PIANO") {
            packs.add(SoundFontPack(1, "KAWAI STEREO GRAND", kawaiSoundFontPath))
        }
        packs.addAll(soundFontPacks.sortedBy { it.slot })
        showToneCategoryBrowser(category, packs)
    }

    private fun showToneCategoryBrowser(
        category: String,
        packs: List<SoundFontPack>,
        synthFamily: String = selectedSynthFamily
    ) {
        if (!ready) {
            Toast.makeText(this, "A biblioteca de áudio ainda está carregando.", Toast.LENGTH_SHORT).show()
            return
        }
        if (category == "SYNTH" && synthFamily in setOf("LEADS", "PADS", "FX", "TODOS")) {
            selectedSynthFamily = synthFamily
        }

        val sections = mutableListOf<ToneLibrarySection>()
        val remaining = AtomicInteger(packs.size.coerceAtLeast(1))
        if (packs.isEmpty()) {
            showToneLibraryDialog(category, emptyList(), synthFamily)
            return
        }

        packs.forEach { pack ->
            loadSoundFontPresets(pack) { available ->
                val range = toneCategoryRange(category, synthFamily)
                val keywords = toneCategoryKeywords(category, synthFamily)
                val matched = when {
                    pack.slot == 1 -> {
                        if (category == "PIANO") available else emptyList()
                    }
                    pack.slot == 0 -> available.filter { preset ->
                        range?.contains(preset.program) == true
                    }
                    else -> available.filter { preset ->
                        range?.contains(preset.program) == true ||
                            keywords.any { keyword -> preset.name.contains(keyword, ignoreCase = true) }
                    }
                }
                val useWholePack = pack.slot >= 2 && matched.isEmpty() && available.isNotEmpty()
                sections.add(
                    ToneLibrarySection(
                        pack = pack,
                        presets = if (useWholePack) available else matched,
                        showsFullPack = useWholePack
                    )
                )
                if (remaining.decrementAndGet() == 0) {
                    showToneLibraryDialog(category, sections.sortedBy { it.pack.slot }, synthFamily)
                }
            }
        }
    }

    private fun showToneLibraryDialog(
        category: String,
        sections: List<ToneLibrarySection>,
        synthFamily: String
    ) {
        val accent = when (category) {
            "BAIXOS" -> Color.parseColor("#36C9A5")
            "SYNTH" -> Color.parseColor("#A78BFA")
            "CORDAS" -> Color.parseColor("#E58AB8")
            "ÓRGÃOS" -> Color.parseColor("#45B9E8")
            else -> Color.parseColor("#FFB020")
        }
        val categoryTitle = when (category) {
            "PIANO" -> "PIANOS"
            "ELÉTRICOS" -> "PIANOS ELÉTRICOS"
            "ÓRGÃOS" -> "ÓRGÃOS"
            "GUITARRAS" -> "GUITARRAS"
            "BAIXOS" -> "BAIXOS"
            "CORDAS" -> "CORDAS E ORQUESTRA"
            "METAIS" -> "METAIS"
            "SOPROS" -> "SOPROS"
            "SYNTH" -> when (synthFamily) {
                "LEADS" -> "LEADS E SOLOS"
                "PADS" -> "PADS E CAMADAS"
                "FX" -> "SYNTH FX"
                else -> "TODOS OS SYNTHS"
            }
            "OUTROS" -> "OUTROS INSTRUMENTOS"
            else -> "BIBLIOTECA DE TIMBRES"
        }

        val body = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(13), dp(10), dp(13), dp(12))
        }
        val hero = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = rounded(Color.parseColor("#17212D"), Color.parseColor("#34465B"), 1, 13)
            setPadding(dp(13), dp(11), dp(13), dp(11))
        }
        hero.addView(label("BIBLIOTECA DE TIMBRES", 8, accent, true))
        hero.addView(label(categoryTitle, 17, Color.WHITE, true).apply {
            setPadding(0, dp(3), 0, dp(2))
        })
        val soundCount = sections.sumOf { it.presets.size }
        hero.addView(label(
            soundCount.toString() + " sons disponíveis · selecione um cartão para carregar",
            9, Color.parseColor("#A9B8C9"), false
        ))
        body.addView(hero, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(9) })

        lateinit var dialog: AlertDialog

        if (category == "SYNTH") {
            body.addView(label("FAMÍLIA DE SYNTH", 9, Color.parseColor("#A9B8C9"), true).apply {
                setPadding(dp(2), dp(3), 0, dp(5))
            })
            val familyRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
            listOf("LEADS" to "LEADS", "PADS" to "PADS", "FX" to "FX", "TODOS" to "TODOS")
                .forEachIndexed { index, option ->
                    val button = tile(option.first, 8).apply {
                        isAllCaps = false
                        minHeight = dp(34)
                        background = if (synthFamily == option.second)
                            rounded(accent, accent, 1, 9)
                        else rounded(Color.parseColor("#202A36"), Color.parseColor("#3A4A5F"), 1, 9)
                        setTextColor(if (synthFamily == option.second) Color.BLACK else Color.WHITE)
                        setOnClickListener {
                            selectedSynthFamily = option.second
                            selectedToneCategory = "SYNTH"
                            saveToneNavigationState()
                            dialog.dismiss()
                            showSynthSoundLibrary()
                        }
                    }
                    familyRow.addView(button, LinearLayout.LayoutParams(0, dp(34), 1f).apply {
                        if (index < 3) rightMargin = dp(4)
                    })
                }
            body.addView(familyRow, LinearLayout.LayoutParams(-1, dp(34)).apply {
                bottomMargin = dp(8)
            })
        }

        if (sections.none { it.presets.isNotEmpty() }) {
            body.addView(label(
                "Não encontrei timbres nesta família nos bancos carregados. Importe outro SoundFont ou abra a biblioteca completa do pack.",
                11, Color.parseColor("#C1CBD8"), false
            ).apply { setPadding(dp(4), dp(15), dp(4), dp(15)) })
        }

        val columns = if (compactLayout) 2 else 3
        sections.forEach { section ->
            if (section.presets.isEmpty()) return@forEach
            val titleRow = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
            }
            titleRow.addView(label(section.pack.name, 10, Color.WHITE, true),
                LinearLayout.LayoutParams(0, dp(26), 1f))
            titleRow.addView(label(section.presets.size.toString() + " SONS", 8, accent, true))
            body.addView(titleRow, LinearLayout.LayoutParams(-1, dp(26)).apply { topMargin = dp(5) })
            if (section.showsFullPack) {
                body.addView(label(
                    "Este pack não usa a numeração GM padrão; mostrando os timbres que ele contém.",
                    8, Color.parseColor("#9AA8B8"), false
                ).apply { setPadding(0, 0, 0, dp(4)) })
            }

            section.presets.chunked(columns).forEach { rowPresets ->
                val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
                rowPresets.forEach { preset ->
                    val active = activeToneSf == section.pack.slot &&
                        activeToneBank == preset.bank && activeToneProgram == preset.program
                    val card = tile(
                        preset.name + "\nPROG " + (preset.program + 1) + " · BANCO " + preset.bank,
                        9
                    ).apply {
                        isAllCaps = false
                        gravity = Gravity.CENTER
                        maxLines = 3
                        minHeight = dp(62)
                        setPadding(dp(5), dp(6), dp(5), dp(6))
                        setTextColor(Color.WHITE)
                        background = if (active)
                            rounded(accent, accent, 2, 11)
                        else rounded(Color.parseColor("#202A36"), Color.parseColor("#3A4A5F"), 1, 11)
                        contentDescription = preset.name + ", programa " + (preset.program + 1) + ", banco " + preset.bank
                        setOnClickListener {
                            dialog.dismiss()
                            applyImportedSoundFont(section.pack, preset)
                        }
                    }
                    row.addView(card, LinearLayout.LayoutParams(0, dp(66), 1f).apply {
                        setMargins(dp(3), dp(3), dp(3), dp(3))
                    })
                }
                repeat(columns - rowPresets.size) {
                    row.addView(View(this), LinearLayout.LayoutParams(0, dp(66), 1f))
                }
                body.addView(row, LinearLayout.LayoutParams(-1, dp(72)))
            }
            if (section.pack.slot >= 2 && !section.showsFullPack) {
                body.addView(tile("VER TODOS OS SONS DE " + section.pack.name, 8).apply {
                    isAllCaps = false
                    setTextColor(Color.parseColor("#C5D5E8"))
                    background = rounded(Color.parseColor("#182432"), Color.parseColor("#34465B"), 1, 9)
                    setOnClickListener {
                        dialog.dismiss()
                        showSoundFontFamilyPicker(section.pack)
                    }
                }, LinearLayout.LayoutParams(-1, dp(34)).apply { topMargin = dp(3) })
            }
        }

        val importButton = tile("＋  IMPORTAR / GERENCIAR PACKS DE SONS", 9).apply {
            isAllCaps = false
            minHeight = dp(42)
            setTextColor(Color.WHITE)
            background = rounded(Color.parseColor("#243D53"), Color.parseColor("#3CA7F5"), 1, 10)
            setOnClickListener {
                dialog.dismiss()
                showSoundFontManager()
            }
        }
        body.addView(importButton, LinearLayout.LayoutParams(-1, dp(42)).apply { topMargin = dp(10) })

        val scroll = ScrollView(this).apply {
            isFillViewport = true
            isVerticalScrollBarEnabled = false
            addView(body, android.view.ViewGroup.LayoutParams(-1, -2))
        }
        dialog = AlertDialog.Builder(this)
            .setTitle("KEYS WORSHIP · TIMBRES")
            .setView(scroll)
            .setNegativeButton("FECHAR", null)
            .create()
        dialog.show()
        dialog.window?.setLayout(
            (resources.displayMetrics.widthPixels * 0.92f).toInt(),
            (resources.displayMetrics.heightPixels * 0.80f).toInt()
        )
    }

    private fun showSettingsCenter() {
        lateinit var dialog: AlertDialog
        val body = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(14), dp(10), dp(14), dp(12))
        }
        body.addView(label("PERSONALIZE SUA EXPERIÊNCIA", 9, Color.parseColor("#65D4F1"), true))
        body.addView(label(
            "Ajuste o Keys Worship para tocar ao vivo, estudar e controlar seu SMK-37.",
            10, Color.parseColor("#A7B6C8"), false
        ).apply { setPadding(0, dp(4), 0, dp(10)) })

        val profileRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        fun profileCard(title: String, subtitle: String, glyph: String, live: Boolean): View {
            val selected = liveProfile == live
            val card = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                background = if (selected)
                    rounded(Color.parseColor("#173D55"), Color.parseColor("#49C5E8"), 2, 13)
                else rounded(Color.parseColor("#1B2837"), Color.parseColor("#35485E"), 1, 13)
                setPadding(dp(11), dp(9), dp(9), dp(9))
                isClickable = true
                isFocusable = true
                setOnClickListener {
                    dialog.dismiss()
                    setUiProfile(live)
                    showSettingsCenter()
                }
            }
            card.addView(label(glyph, 24, if (selected) Color.parseColor("#75E0F8") else Color.parseColor("#B8C8D9"), true))
            card.addView(label(title, 11, Color.WHITE, true).apply { setPadding(0, dp(4), 0, dp(2)) })
            card.addView(label(subtitle, 8, Color.parseColor("#A6B6C8"), false))
            card.addView(label(if (selected) "✓ ATIVO" else "SELECIONAR", 8,
                if (selected) Color.parseColor("#70E2A9") else Color.parseColor("#86B8D2"), true
            ).apply { setPadding(0, dp(7), 0, 0) })
            return card
        }
        profileRow.addView(profileCard("Igreja / ao vivo", "Apresentações e culto", "♫", true),
            LinearLayout.LayoutParams(0, dp(116), 1f).apply { rightMargin = dp(5) })
        profileRow.addView(profileCard("Casa / estudo", "Prática e aprendizado", "⌂", false),
            LinearLayout.LayoutParams(0, dp(116), 1f).apply { leftMargin = dp(5) })
        body.addView(profileRow, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(12) })

        fun section(title: String) {
            body.addView(label(title, 9, Color.parseColor("#69D5EF"), true).apply {
                setPadding(dp(2), dp(4), 0, dp(6))
            })
        }
        fun entry(glyph: String, title: String, subtitle: String, tint: Int = Color.parseColor("#65CBEA"), run: () -> Unit) {
            val card = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                background = gradientSurface(
                    Color.parseColor("#1C2A3A"), Color.parseColor("#152130"),
                    Color.parseColor("#344A60"), 1, 12
                )
                setPadding(dp(10), dp(8), dp(10), dp(8))
                isClickable = true
                isFocusable = true
                setOnClickListener { dialog.dismiss(); run() }
            }
            val icon = label(glyph, 21, tint, true).apply {
                gravity = Gravity.CENTER
                background = rounded(Color.parseColor("#27394D"), Color.parseColor("#3B5870"), 1, 10)
            }
            card.addView(icon, LinearLayout.LayoutParams(dp(42), dp(42)).apply { rightMargin = dp(10) })
            val texts = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
            texts.addView(label(title, 11, Color.WHITE, true))
            texts.addView(label(subtitle, 8, Color.parseColor("#9EAFBF"), false).apply {
                setPadding(0, dp(3), 0, 0)
            })
            card.addView(texts, LinearLayout.LayoutParams(0, -2, 1f))
            card.addView(label("›", 22, Color.parseColor("#8198AD"), true))
            body.addView(card, LinearLayout.LayoutParams(-1, dp(59)).apply { bottomMargin = dp(6) })
        }

        section("ÁUDIO E RESPOSTA")
        entry("♫", "Saída de áudio", "Alto-falante, fone, USB e rota AUTO") { showOutputPicker() }
        entry("◉", "Desempenho e latência", "Buffer de áudio e resposta das teclas") { showPerformanceSettings() }
        section("CONTROLADOR E ILUMINAÇÃO")
        entry("⌘", "Controles físicos SMK-37", "Knobs, faders, rodas e comandos MIDI") { showKnobMappingDialog() }
        entry("✦", "Iluminação e animações RGB", "Cores individuais e efeitos nos 16 pads físicos") { showSmkPhysicalColorsDialog() }
        section("BIBLIOTECA E SUPORTE")
        entry("▦", "Biblioteca de teclados", "SoundFonts e bancos de instrumentos") { showSoundFontManager() }
        entry("♫", "Meus timbres", "Presets personalizados por perfil") { showTonePresetManager() }
        entry("◎", "Diagnóstico", "Estado do áudio, USB e MIDI", Color.parseColor("#70DDA8")) { showDiagnosticsDialog() }
        entry("?", "Ajuda rápida", "Como conectar, tocar e configurar") { showHelpDialog(false) }
        body.addView(tile("LIBERAR ÁUDIO DO ANDROID", 9).apply {
            background = rounded(Color.parseColor("#462B35"), Color.parseColor("#A85C69"), 1, 10)
            setTextColor(Color.parseColor("#FFDCE2"))
            minHeight = dp(44)
            setOnClickListener {
                dialog.dismiss()
                AlertDialog.Builder(this@MainActivity)
                    .setTitle("LIBERAR ÁUDIO DO ANDROID?")
                    .setMessage(
                        "O Keys Worship vai parar o motor, fechar as conexões USB/MIDI, " +
                        "liberar o foco de áudio e encerrar o aplicativo. " +
                        "Depois, abra o Keys Worship novamente para continuar tocando."
                    )
                    .setNegativeButton("CANCELAR", null)
                    .setPositiveButton("LIBERAR ÁUDIO") { _, _ -> stopAudioSession() }
                    .show()
            }
        }, LinearLayout.LayoutParams(-1, dp(44)).apply { topMargin = dp(5) })

        val scroll = ScrollView(this).apply {
            isVerticalScrollBarEnabled = false
            addView(body, android.view.ViewGroup.LayoutParams(-1, -2))
        }
        dialog = AlertDialog.Builder(this)
            .setTitle("CENTRAL DE CONFIGURAÇÕES")
            .setView(scroll)
            .setNegativeButton("FECHAR", null)
            .create()
        dialog.show()
        dialog.window?.setLayout(
            (resources.displayMetrics.widthPixels * 0.90f).toInt(),
            (resources.displayMetrics.heightPixels * 0.88f).toInt()
        )
    }

    private fun showPerformanceSettings() {
        val dialogContent = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(18), dp(10), dp(18), dp(8))
            background = rounded(Color.parseColor("#101923"), r = 16)
        }
        dialogContent.addView(label("LATÊNCIA DE ÁUDIO", 10, Color.WHITE, true).apply {
            setPadding(0, 0, 0, dp(7))
        })
        dialogContent.addView(label(
            "AUTO mede a estabilidade e ajusta sozinho. 1 MS* força o menor buffer que o aparelho aceitar. Se houver estalos ou cortes, volte para AUTO ou aumente o nível.",
            9, Color.parseColor("#93A3B5"), false
        ).apply {
            setPadding(0, 0, 0, dp(7))
        })
        val bufferRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
        }
        listOf("AUTO" to 0, "1 MS*" to 1, "2X" to 2, "3X" to 3, "4X" to 4).forEachIndexed { index, option ->
            val button = tile(option.first, 8)
            button.setOnClickListener {
                audioBufferMode = option.second
                responsePreferences.edit().putInt("audio_buffer_mode", option.second).apply()
                NativeSynth.setBursts(option.second)
                markBurst(bufferRow, index)
            }
            bufferRow.addView(button, LinearLayout.LayoutParams(0, dp(36), 1f).apply {
                if (index < 4) rightMargin = dp(3)
            })
        }
        dialogContent.addView(bufferRow)
        markBurst(bufferRow, audioBufferMode.coerceIn(0, 4))

        dialogContent.addView(label("RESPOSTA DAS TECLAS", 10, Color.WHITE, true).apply {
            setPadding(0, dp(17), 0, dp(7))
        })
        dialogContent.addView(label(
            "A curva expressiva preserva as notas suaves e aumenta gradualmente o volume conforme a força.",
            9, Color.parseColor("#93A3B5"), false
        ).apply { setPadding(0, 0, 0, dp(7)) })
        val responseRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
        }
        listOf("NATURAL" to 0, "EXPRESSIVA" to 1, "FIRME" to 2).forEachIndexed { index, option ->
            val button = tile(option.first, 9)
            button.setOnClickListener { setVelocityCurve(option.second) }
            responseRow.addView(button, LinearLayout.LayoutParams(0, dp(38), 1f).apply {
                if (index < 2) rightMargin = dp(5)
            })
        }
        velocityCurveRow = responseRow
        dialogContent.addView(responseRow)
        markBurst(responseRow, velocityCurve)
        AlertDialog.Builder(this)
            .setTitle("Desempenho")
            .setView(dialogContent)
            .setPositiveButton("FECHAR", null)
            .show()
    }

    private fun toneMatchesCategory(program: Int): Boolean {
        val p = program.coerceIn(0, 127)
        return when (selectedToneCategory) {
            "TODOS" -> true
            "PIANO" -> p in 0..3
            "ELÉTRICOS" -> p in 4..7
            "ÓRGÃOS" -> p in 16..23
            "GUITARRAS" -> p in 24..31
            "BAIXOS" -> p in 32..39
            "CORDAS" -> p in 40..55
            "METAIS" -> p in 56..63
            "SOPROS" -> p in 64..79
            "SYNTH" -> p in 80..103
            "OUTROS" -> p in 104..119
            "JAZZ" -> p in 0..7 || p in 16..23 || p in 32..39 ||
                p in 56..63 || p in 64..71
            else -> false
        }
    }

    private fun updateToneCategoryGroupButtons() {
        toneCategoryGroupButtons.forEach { (group, button) ->
            val selected = selectedToneCategoryGroup == group
            button.background = if (selected)
                rounded(Color.parseColor("#23617A"), Color.parseColor("#62D8F3"), 1, 9)
            else rounded(Color.parseColor("#1B2938"), Color.parseColor("#35495F"), 1, 9)
            button.setTextColor(if (selected) Color.WHITE else Color.parseColor("#B9C8D8"))
        }
    }

    private fun setToneCategoryGroup(group: String) {
        selectedToneCategoryGroup = if (group == "ESTILOS") "ESTILOS" else "INSTRUMENTOS"
        val styleCategories = setOf("WORSHIP", "SOLOS", "ELETRÔNICO", "BLUES", "AMBIENTES")
        val instrumentCategories = setOf(
            "TODOS", "PIANO", "ELÉTRICOS", "ÓRGÃOS", "GUITARRAS", "BAIXOS",
            "CORDAS", "METAIS", "SOPROS", "SYNTH", "OUTROS"
        )
        if (selectedToneCategoryGroup == "ESTILOS" && selectedToneCategory !in styleCategories) {
            selectedToneCategory = "WORSHIP"
        } else if (selectedToneCategoryGroup == "INSTRUMENTOS" && selectedToneCategory !in instrumentCategories) {
            selectedToneCategory = "PIANO"
        }
        saveToneNavigationState()
        updateToneCategoryGroupButtons()
        updateCategoryStrip()
    }

    private fun updateCategoryStrip() {
        val strip = if (drumMode) padsCategoryStrip ?: return else tonesCategoryStrip ?: return
        val scroll = if (drumMode) padsCategoryScroll ?: return else tonesCategoryScroll ?: return
        strip.removeAllViews()
        categoryButtons.clear()
        if (!drumMode) updateToneCategoryGroupButtons()

        val categories = when {
            drumMode && drumPresetLibraryVisible ->
                listOf("TODOS", "WORSHIP", "ELETRÔNICA", "JAZZ", "CINEMA / FX")
            mainScreen == 2 && !drumMode && selectedToneCategoryGroup == "ESTILOS" ->
                listOf("WORSHIP", "SOLOS", "ELETRÔNICO", "BLUES", "AMBIENTES")
            mainScreen == 2 && !drumMode ->
                listOf(
                    "TODOS", "PIANO", "ELÉTRICOS", "ÓRGÃOS", "GUITARRAS",
                    "BAIXOS", "CORDAS", "METAIS", "SOPROS", "SYNTH", "OUTROS"
                )
            else -> emptyList()
        }
        if (categories.isEmpty()) {
            scroll.visibility = View.GONE
            return
        }
        scroll.visibility = View.VISIBLE
        val selected = if (drumMode) selectedDrumCategory else selectedToneCategory
        categories.forEach { category ->
            val selectedCategory = category == selected
            val button = tile(category, 9).apply {
                textSize = 9f
                setPadding(dp(12), dp(4), dp(12), dp(4))
                minHeight = dp(32)
                maxLines = 1
                background = if (selectedCategory)
                    rounded(Color.parseColor("#FFB020"), Color.parseColor("#FFB020"), 1, 9)
                else
                    rounded(Color.parseColor("#202630"), Color.parseColor("#303743"), 1, 9)
                setTextColor(if (selectedCategory) Color.parseColor("#17130A") else Color.parseColor("#E8EBF0"))
                setOnClickListener {
                    if (drumMode) {
                        selectedDrumCategory = category
                        updateCategoryStrip()
                        renderGrid()
                    } else {
                        selectedToneCategory = category
                        if (category in setOf("WORSHIP", "SOLOS", "ELETRÔNICO", "BLUES", "AMBIENTES")) {
                            selectedToneCategoryGroup = "ESTILOS"
                            saveToneNavigationState()
                            updateToneCategoryGroupButtons()
                            updateCategoryStrip()
                            showFactoryToneLibrary(category)
                        } else {
                            selectedToneCategoryGroup = "INSTRUMENTOS"
                            saveToneNavigationState()
                            updateToneCategoryGroupButtons()
                            updateCategoryStrip()
                            when (category) {
                                "BAIXOS" -> showBassLibrary()
                                "SYNTH" -> showSynthSoundLibrary()
                                else -> showToneCategoryPicker()
                            }
                        }
                    }
                }
            }
            categoryButtons.add(category to button)
            strip.addView(button, LinearLayout.LayoutParams(-2, dp(32)).apply {
                setMargins(dp(2), 0, dp(6), 0)
            })
        }
    }

    private fun renderGrid() {
        if (!::grid.isInitialized) return
        grid.removeAllViews()
        drumPadViews.clear()
        drumPadGradients.clear()

        val presetLibrary = drumMode && drumPresetLibraryVisible
        val filteredToneIndices = if (!drumMode) {
            Presets.list.indices.filter { toneMatchesCategory(Presets.list[it].prog) }
        } else emptyList()
        val filteredKitIndices = if (presetLibrary) {
            drumKits.indices.filter { selectedDrumCategory == "TODOS" ||
                drumKits[it].category == selectedDrumCategory }
        } else emptyList()

        val itemCount = when {
            presetLibrary -> filteredKitIndices.size
            drumMode -> 16
            else -> filteredToneIndices.size
        }
        if (itemCount == 0) {
            val emptyText = if (presetLibrary)
                "Nenhum kit nesta categoria."
            else
                "Nenhum timbre nesta categoria."
            grid.addView(
                label(emptyText, 11, Color.parseColor("#9AA3B2"), false).apply {
                    gravity = Gravity.CENTER
                    setPadding(dp(12), dp(24), dp(12), dp(24))
                },
                LinearLayout.LayoutParams(-1, dp(76))
            )
            return
        }

        val columns = when {
            presetLibrary -> 3
            drumMode -> 4
            compactLayout -> 4
            else -> 6
        }
        val rows = (itemCount + columns - 1) / columns
        val rowHeight = when {
            presetLibrary -> 84
            drumMode -> if (tightLandscape) 62 else 78
            compactLayout -> 78
            else -> 86
        }

        for (r in 0 until rows) {
            val line = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
            }
            grid.addView(line, LinearLayout.LayoutParams(-1, dp(rowHeight)))
            for (col in 0 until columns) {
                val idx = r * columns + col
                if (idx >= itemCount) {
                    line.addView(View(this), LinearLayout.LayoutParams(0, -1, 1f))
                    continue
                }

                val tileView: TextView
                if (presetLibrary) {
                    val kitIndex = filteredKitIndices[idx]
                    val kit = drumKits[kitIndex]
                    val selected = kitIndex == selectedDrumKit
                    tileView = tile(kit.name + "\n" + kit.description, 10).apply {
                        background = colorButtonSurface(drumPads[(kitIndex * 2) % drumPads.size].color, selected, 10)
                        setTextColor(Color.parseColor("#F1F5FA"))
                        setPadding(dp(7), dp(6), dp(7), dp(6))
                        isAllCaps = false
                        maxLines = 2
                        includeFontPadding = false
                    }
                    tileView.setOnClickListener {
                        selectedDrumKit = kitIndex
                        saveProfilePerformance()
                        if (ready) {
                            NativeSynth.panic()
                            NativeSynth.drumKit(kit.program)
                        }
                        drumPresetLibraryVisible = false
                        updateDrumLibraryHeader()
                        renderGrid()
                        drumKitButton.text = kit.name
                        Toast.makeText(this, "Preset " + kit.name + " carregado", Toast.LENGTH_SHORT).show()
                    }
                } else if (drumMode) {
                    val labelText = (idx + 1).toString().padStart(2, '0') + "\n" +
                        drumPadTitle(idx) + "\nTOQUE"
                    val padInk = contrastingTextColor(padColor(idx))
                    val accent = padColor(idx)
                    val padGradient = padAnimationGradient(accent, drumEditMode)
                    tileView = tile(labelText, 11).apply {
                        background = padGradient
                        setTextColor(padInk)
                        setPadding(dp(5), dp(5), dp(5), dp(5))
                        gravity = Gravity.CENTER
                        maxLines = 3
                        includeFontPadding = false
                        letterSpacing = 0.01f
                        setLineSpacing(dp(2).toFloat(), 1f)
                        contentDescription = "Pad " + (idx + 1) + ": " + drumPadTitle(idx)
                        elevation = dp(1).toFloat()
                    }
                    tileView.setOnClickListener {
                        if (!ready) return@setOnClickListener
                        if (drumEditMode) configureDrumPad(idx) else playDrumPad(idx)
                    }
                    tileView.setOnLongClickListener {
                        configureDrumPad(idx)
                        true
                    }
                    drumPadGradients[idx] = padGradient
                } else {
                    val presetIndex = filteredToneIndices[idx]
                    val preset = Presets.list[presetIndex]
                    val selected = presetIndex == selectedPreset
                    tileView = tile(preset.name, 10).apply {
                        background = colorButtonSurface(preset.color, selected, 10)
                        setTextColor(if (selected) Color.WHITE else Color.parseColor("#E4EBF4"))
                        setPadding(dp(6), dp(5), dp(6), dp(5))
                        gravity = Gravity.CENTER
                        maxLines = 2
                        includeFontPadding = false
                    }
                    tileView.setOnClickListener { if (ready) choose(presetIndex) }
                }
                if (drumMode && !presetLibrary) drumPadViews[idx] = tileView
                line.addView(tileView, LinearLayout.LayoutParams(0, -1, 1f).apply {
                    setMargins(dp(4), dp(4), dp(4), dp(4))
                })
            }
        }
        updatePadAnimationLoop()
    }

        private fun updateDrumLibraryHeader() {
        if (!::gridTitle.isInitialized) return
        drumKitButton.visibility = View.VISIBLE
        padPackButton?.text = "PACK: " + selectedPadPackName
        returnTimbresButton.visibility = View.VISIBLE
        returnTimbresButton.text = "TIMBRES"

        if (drumMode && drumPresetLibraryVisible) {
            editPadsButton.visibility = View.GONE
            gridTitle.text = "ESCOLHER KIT"
            gridSubtitle.text = "Selecione uma categoria e carregue um banco de bateria"
            drumKitButton.text = "VOLTAR"
        } else if (drumMode) {
            gridTitle.text = "DRUM PADS"
            gridSubtitle.text = if (drumEditMode)
                "Modo de edição ativo · toque em um pad para configurar"
            else
                "Pack " + selectedPadPackName + " · 16 pads prontos para tocar"
            drumKitButton.text = drumKits[selectedDrumKit].name
            editPadsButton.visibility = View.VISIBLE
            editPadsButton.text = if (drumEditMode) "CONCLUIR" else "EDITAR PADS"
            editPadsButton.background = if (drumEditMode)
                accentSurface(Color.parseColor("#29915D"), 9)
            else gradientSurface(
                Color.parseColor("#1C2836"), Color.parseColor("#161F2B"),
                Color.parseColor("#3D5877"), 1, 9
            )
        } else {
            editPadsButton.visibility = View.GONE
            gridTitle.text = if (liveProfile) "TIMBRES · IGREJA AO VIVO" else "TIMBRES · CASA / ESTUDO"
            val currentTone = activeToneName.ifBlank { Presets.list[selectedPreset].name }
            gridSubtitle.text = if (liveProfile)
                "Ativo: $currentTone · biblioteca do perfil da igreja"
            else
                "Ativo: $currentTone · biblioteca do perfil de estudo"
            drumKitButton.text = "PADS"
        }
        returnTimbresButton.background = if (!drumMode)
            rounded(Color.parseColor("#173F55"), Color.parseColor("#39B9E8"), 1, 11)
        else
            rounded(Color.parseColor("#182432"), Color.parseColor("#293B4F"), 1, 11)
        drumKitButton.background = if (drumMode)
            rounded(Color.parseColor("#173F55"), Color.parseColor("#39B9E8"), 1, 11)
        else
            rounded(Color.parseColor("#182432"), Color.parseColor("#293B4F"), 1, 11)
        updateCategoryStrip()
    }

    private fun setMode(drums: Boolean, persistProfile: Boolean = true) {
        drumMode = drums
        synthPianoKeyboard?.clearExternalNotes()
        if (persistProfile) saveProfilePerformance()
        touchControlPanel?.visibility = if (drums || liveProfile || tightLandscape) View.GONE else View.VISIBLE
        if (drums) {
            pitchTouchWheel?.reset(0.5f)
            modTouchWheel?.reset(0f)
            sendTouchPitchBend(8192)
            sendTouchModulation(0)
            pitchValueLabel?.text = "CENTRO"
            modValueLabel?.text = "0%"
        }
        drumPresetLibraryVisible = false
        drumEditMode = false
        if (ready) {
            releasePhysicalMidiState()
            NativeSynth.panic()
            if (drums) NativeSynth.drumKit(drumKits[selectedDrumKit].program)
            else applyActiveTone()
        }
        updateDrumLibraryHeader()
        renderGrid()
    }

    private fun ensureMelodicMode() {
        if (drumMode) setMode(false, persistProfile = true)
    }

    private fun setUiProfile(live: Boolean) {
        val profileChanged = liveProfile != live
        if (profileChanged) {
            // Troca de perfil interrompe qualquer nota pendente antes de carregar outro estado.
            clearPerformanceState()
            releasePhysicalMidiState()
            synthPianoKeyboard?.releaseAll()
            if (ready) NativeSynth.panic()
            saveProfileEffects()
            saveProfilePerformance()
            liveProfile = live
            ensurePadBankInitialized(live, migrateLegacy = false)
            clearRuntimePadBank()
            loadProfilePerformance(live)
            loadUserTonePresets(live)
            loadProfileEffects(live)
            armAllPhysicalControlsPickup()
        }

        getSharedPreferences("keys_worship_ui", MODE_PRIVATE)
            .edit().putBoolean("profile_live", live).apply()

        if (::keyboardModeButton.isInitialized && ::drumsModeButton.isInitialized) {
            keyboardModeButton.background = if (live)
                rounded(Color.parseColor("#173F55"), Color.parseColor("#39B9E8"), 1, 10)
                else rounded(Color.parseColor("#182432"), Color.parseColor("#293B4F"), 1, 10)
            drumsModeButton.background = if (!live)
                rounded(Color.parseColor("#173F55"), Color.parseColor("#39B9E8"), 1, 10)
                else rounded(Color.parseColor("#182432"), Color.parseColor("#293B4F"), 1, 10)
        }

        touchControlPanel?.visibility = if (live || drumMode || tightLandscape) View.GONE else View.VISIBLE

        if (profileChanged && ready) {
            setMode(drumMode, persistProfile = false)
            NativeSynth.setDrumVolume(drumLevel)
            NativeSynth.setPad(padEnabled, padVolume)
            NativeSynth.setEffects(reverbLevel, delayLevel, reverbEnabled, delayEnabled)
            NativeSynth.setPadEffects(padReverbLevel, padDelayLevel, padReverbEnabled, padDelayEnabled)
            restoreSavedPadSamples()
        }

        if (::gridTitle.isInitialized && ::gridSubtitle.isInitialized) {
            updateDrumLibraryHeader()
            renderGrid()
        }
        if (profileChanged) {
            refreshProfileEffectsUi()
            updatePadMeter()
        }
        updateMasterUi()
        refreshStageScreen()
    }
    private fun sendTouchPitchBend(value14: Int) {
        if (!ready) return
        NativeSynth.bend(activeMidiChannel, value14.coerceIn(0, 16383))
    }

    private fun sendTouchModulation(value: Int) {
        if (!ready) return
        NativeSynth.cc(activeMidiChannel, 1, value.coerceIn(0, 127))
    }

    private fun shapeVelocity(input: Int): Int {
        if (input <= 0) return 0
        val exponent = when (velocityCurve) {
            0 -> 1.0  // NATURAL: mantém a velocidade recebida
            1 -> 1.32 // EXPRESSIVA: amplia a diferença entre toque leve e forte
            else -> 1.68 // FIRME: pede mais força para chegar ao volume máximo
        }
        val normalized = input.coerceIn(1, 127) / 127.0
        // Pequeno piso para a nota suave continuar audível, sem achatar a dinâmica.
        return (4.0 + 123.0 * Math.pow(normalized, exponent))
            .toInt().coerceIn(4, 127)
    }

    private fun setVelocityCurve(curve: Int) {
        velocityCurve = curve.coerceIn(0, 2)
        responsePreferences.edit().putInt("velocity_curve", velocityCurve).apply()
        velocityCurveRow?.let { markBurst(it, velocityCurve) }
    }

    private fun applyPitchWheel(sourceChannel: Int, value14: Int) {
        if (!ready || drumMode) return
        val channels = listOf(activeMidiChannel, sourceChannel).distinct().filter { it in 0..15 && it != 9 }
        channels.forEach { NativeSynth.bend(it, value14.coerceIn(0, 16383)) }
    }

    private fun pitchFromCc(value: Int): Int {
        val v = value.coerceIn(0, 127)
        return if (v >= 64) 8192 + ((v - 64) * 8191 / 63)
            else (v * 8192 / 64)
    }

    private fun applyModWheel(sourceChannel: Int, value: Int) {
        if (!ready || drumMode) return
        val channels = listOf(activeMidiChannel, sourceChannel).distinct().filter { it in 0..15 && it != 9 }
        channels.forEach { NativeSynth.cc(it, 1, value.coerceIn(0, 127)) }
    }

    private fun loadWheelSettings() {
        pitchWheelChannel = wheelPreferences.getInt("pitch_channel", -1)
        pitchWheelController = wheelPreferences.getInt("pitch_cc", -1)
        modulationWheelChannel = wheelPreferences.getInt("mod_channel", -1)
        modulationWheelController = wheelPreferences.getInt("mod_cc", 1).let {
            if (it in 0..127) it else -1
        }
    }

    private fun armWheelLearn(which: Int) {
        pendingPerformanceActionLearn = -1
        pendingKnobLearn = -1
        pendingFaderLearn = -1
        pendingWheelLearn = which
        val message = if (which == 1) "Mova apenas a roda PITCH do SMK-37." else
            "Mova apenas a roda MOD do SMK-37."
        if (which == 1) pitchWheelLearnStatus?.text = "Aguardando movimento do PITCH..."
        else modWheelLearnStatus?.text = "Aguardando movimento do MOD..."
        Toast.makeText(this, message, Toast.LENGTH_LONG).show()
    }

    private fun setMasterLevel(level: Float) {
        masterLevel = level.coerceIn(0f, 1.5f)
        if (ready) NativeSynth.gain(if (masterMuted) 0f else masterLevel * audioFocusScale)
        val progress = (masterLevel / 1.5f * 100f).toInt()
        ui.post {
            masterVolumeSeek?.let { if (it.progress != progress) it.progress = progress }
            updateMasterUi()
            stageScreenRefresh?.invoke()
        }
    }

    private fun setDrumVolume(level: Float) {
        drumLevel = level.coerceIn(0f, 1f)
        saveProfilePerformance()
        if (ready) NativeSynth.setDrumVolume(drumLevel)
        ui.post { padVolumeValueLabel?.text = (drumLevel * 100f).toInt().toString() + "%" }
    }

    private fun setPadVolume(level: Float) {
        padVolume = level.coerceIn(0f, 1f)
        saveProfilePerformance()
        if (ready) NativeSynth.setPad(padEnabled, padVolume)
        updatePadMeter()
        ui.post {
            ambienceValueLabel?.text = (padVolume * 100f).toInt().toString() + "%"
            stageScreenRefresh?.invoke()
        }
    }

    private fun setPadEnabled(enabled: Boolean) {
        padEnabled = enabled
        saveProfilePerformance()
        if (ready) NativeSynth.setPad(padEnabled, padVolume)
        updatePadMeter()
        updateQuickEffectButtons()
        ui.post {
            padLayerSwitch?.let { if (it.isChecked != enabled) it.isChecked = enabled }
            stageScreenRefresh?.invoke()
        }
    }

    private fun profileEffectKey(name: String, live: Boolean = liveProfile) =
        "${if (live) "live" else "home"}_$name"

    private fun profilePerformanceKey(name: String, live: Boolean = liveProfile) =
        "${if (live) "live" else "home"}_$name"

    private fun loadProfilePerformance(live: Boolean) {
        selectedPreset = profilePerformancePreferences.getInt(
            profilePerformanceKey("synth_preset", live), 1
        ).coerceIn(0, Presets.list.lastIndex)
        val fallbackTone = Presets.list[selectedPreset]
        activeToneName = profilePerformancePreferences.getString(
            profilePerformanceKey("tone_name", live), fallbackTone.name
        ) ?: fallbackTone.name
        activeToneSf = profilePerformancePreferences.getInt(
            profilePerformanceKey("tone_sf", live), fallbackTone.sf
        ).let { if (it in 0 until MAX_SOUND_FONT_SLOTS) it else fallbackTone.sf }
        activeToneBank = profilePerformancePreferences.getInt(
            profilePerformanceKey("tone_bank", live), 0
        ).coerceIn(0, 16383)
        activeToneProgram = profilePerformancePreferences.getInt(
            profilePerformanceKey("tone_program", live), fallbackTone.prog
        ).let { if (it in 0..127) it else fallbackTone.prog }
        activeToneCustom = profilePerformancePreferences.getBoolean(
            profilePerformanceKey("tone_custom", live), false
        )
        transposeSemitones = profilePerformancePreferences.getInt(
            profilePerformanceKey("transpose", live), 0
        ).coerceIn(-12, 12)
        masterLevel = profilePerformancePreferences.getFloat(
            profilePerformanceKey("master_level", live), 0.55f
        ).coerceIn(0f, 1.5f)
        selectedDrumKit = profilePerformancePreferences.getInt(
            profilePerformanceKey("drum_kit", live), 0
        ).coerceIn(0, drumKits.lastIndex)
        selectedPadPackName = profilePerformancePreferences.getString(
            profilePerformanceKey("pad_pack", live), "WORSHIP GERAL"
        ) ?: "WORSHIP GERAL"
        loadPadAnimationMode()
        loadPhysicalPadBindings(live)
        loadUserPadPackNames(live)
        drumLevel = profilePerformancePreferences.getFloat(
            profilePerformanceKey("drum_level", live), 1f
        ).coerceIn(0f, 1f)
        padVolume = profilePerformancePreferences.getFloat(
            profilePerformanceKey("ambient_pad_level", live), 0.45f
        ).coerceIn(0f, 1f)
        padEnabled = profilePerformancePreferences.getBoolean(
            profilePerformanceKey("ambient_pad_on", live), false
        )
        drumMode = profilePerformancePreferences.getBoolean(
            profilePerformanceKey("drum_mode", live), false
        )
    }

    private fun saveProfilePerformance() {
        profilePerformancePreferences.edit()
            .putInt(profilePerformanceKey("synth_preset"), selectedPreset)
            .putString(profilePerformanceKey("tone_name"), activeToneName)
            .putInt(profilePerformanceKey("tone_sf"), activeToneSf)
            .putInt(profilePerformanceKey("tone_bank"), activeToneBank)
            .putInt(profilePerformanceKey("tone_program"), activeToneProgram)
            .putBoolean(profilePerformanceKey("tone_custom"), activeToneCustom)
            .putInt(profilePerformanceKey("transpose"), transposeSemitones)
            .putFloat(profilePerformanceKey("master_level"), masterLevel)
            .putInt(profilePerformanceKey("drum_kit"), selectedDrumKit)
            .putString(profilePerformanceKey("pad_pack"), selectedPadPackName)
            .putFloat(profilePerformanceKey("drum_level"), drumLevel)
            .putFloat(profilePerformanceKey("ambient_pad_level"), padVolume)
            .putBoolean(profilePerformanceKey("ambient_pad_on"), padEnabled)
            .putBoolean(profilePerformanceKey("drum_mode"), drumMode)
            .apply()
    }

    private fun padBankPreferenceName(live: Boolean): String {
        val base = if (live) "custom_drum_pads_live" else "custom_drum_pads_home"
        if (selectedPadPackName == "WORSHIP GERAL") return base
        val safeName = selectedPadPackName.uppercase(Locale.ROOT)
            .replace(Regex("[^A-Z0-9]+"), "_").trim('_').take(42)
            .ifBlank { "CUSTOM" }
        return base + "_pack_" + safeName
    }

    private fun ensurePadBankInitialized(live: Boolean, migrateLegacy: Boolean) {
        val bank = getSharedPreferences(padBankPreferenceName(live), MODE_PRIVATE)
        if (bank.getBoolean("_bank_initialized", false)) return
        val editor = bank.edit()
        if (migrateLegacy) {
            val legacy = getSharedPreferences("custom_drum_pads", MODE_PRIVATE)
            legacy.all.forEach { (key, value) ->
                if (!key.startsWith("pad_")) return@forEach
                when (value) {
                    is String -> editor.putString(key, value)
                    is Int -> editor.putInt(key, value)
                    is Boolean -> editor.putBoolean(key, value)
                    is Float -> editor.putFloat(key, value)
                    is Long -> editor.putLong(key, value)
                    is Set<*> -> editor.putStringSet(key, value.filterIsInstance<String>().toSet())
                }
            }
        }
        editor.putBoolean("_bank_initialized", true).apply()
    }

    private fun padPackNames(): List<String> =
        (listOf("WORSHIP GERAL", "MORADA · WORSHIP FX", "ESTAÇÕES · DUNAMIS FX") +
            userPadPackNames).distinct()

    private fun userPadPackPreferenceKey(live: Boolean) =
        if (live) "live_user_packs" else "home_user_packs"

    private fun loadUserPadPackNames(live: Boolean) {
        val prefs = getSharedPreferences("drum_pad_pack_library", MODE_PRIVATE)
        userPadPackNames.clear()
        userPadPackNames.addAll(
            prefs.getStringSet(userPadPackPreferenceKey(live), emptySet()) ?: emptySet()
        )
    }

    private fun saveUserPadPackNames() {
        val prefs = getSharedPreferences("drum_pad_pack_library", MODE_PRIVATE)
        prefs.edit().putStringSet(
            userPadPackPreferenceKey(liveProfile),
            userPadPackNames.toSet()
        ).apply()
    }

    private fun selectPadPack(name: String) {
        val clean = name.trim().take(36)
        if (clean.isBlank() || clean == selectedPadPackName) return
        selectedPadPackName = clean
        loadPadAnimationMode()
        profilePerformancePreferences.edit()
            .putString(profilePerformanceKey("pad_pack"), selectedPadPackName)
            .apply()
        clearRuntimePadBank()
        ensurePadBankInitialized(liveProfile, migrateLegacy = false)
        restoreSavedPadSamples()
        updateDrumLibraryHeader()
        renderGrid()
        Toast.makeText(this, "Pack " + selectedPadPackName + " carregado", Toast.LENGTH_SHORT).show()
    }

    private fun showDrumPadPackManager() {
        val packs = padPackNames()
        val options = packs.map { name ->
            val suffix = if (name == "WORSHIP GERAL") " · banco principal"
                else if (name in userPadPackNames) " · personalizado"
                else " · modelo vazio para importar seus sons"
            (if (name == selectedPadPackName) "✓  " else "") + name + suffix
        }.toMutableList()
        options.add("＋  CRIAR PACK DE MÚSICA")
        AlertDialog.Builder(this)
            .setTitle("BIBLIOTECA DE PACKS DE PADS")
            .setItems(options.toTypedArray()) { _, which ->
                if (which < packs.size) {
                    selectPadPack(packs[which])
                } else {
                    createUserPadPack()
                }
            }
            .setNeutralButton("SOBRE OS PACKS") { _, _ ->
                AlertDialog.Builder(this)
                    .setTitle("PACKS DE MÚSICAS")
                    .setMessage(
                        "MORADA · WORSHIP FX e ESTAÇÕES · DUNAMIS FX são modelos de organização, " +
                        "não contêm gravações extraídas das músicas. Entre no pack e importe sons " +
                        "que você criou ou tem autorização para usar. Cada pack guarda seus próprios " +
                        "16 pads, nomes, notas e samples."
                    )
                    .setPositiveButton("ENTENDI", null)
                    .show()
            }
            .setNegativeButton("FECHAR", null)
            .show()
    }

    private fun createUserPadPack() {
        val field = EditText(this).apply {
            hint = "Ex.: Minha música · versão ao vivo"
            setSingleLine(true)
            setPadding(dp(14), dp(10), dp(14), dp(10))
        }
        AlertDialog.Builder(this)
            .setTitle("CRIAR PACK PERSONALIZADO")
            .setMessage("Crie um banco independente com 16 posições para seus próprios samples.")
            .setView(field)
            .setPositiveButton("CRIAR") { _, _ ->
                val name = field.text.toString().trim().take(36)
                if (name.isBlank()) {
                    Toast.makeText(this, "Digite um nome para o pack.", Toast.LENGTH_SHORT).show()
                    return@setPositiveButton
                }
                if (padPackNames().any { it.equals(name, ignoreCase = true) }) {
                    Toast.makeText(this, "Já existe um pack com esse nome.", Toast.LENGTH_SHORT).show()
                    return@setPositiveButton
                }
                userPadPackNames.add(name)
                saveUserPadPackNames()
                selectPadPack(name)
            }
            .setNegativeButton("CANCELAR", null)
            .show()
    }

    private fun physicalPadMapPreferenceKey(live: Boolean) =
        if (live) "live_pad_map" else "home_pad_map"

    private fun midiPadInputKey(channel: Int, note: Int): Int =
        channel.coerceIn(0, 15) * 128 + note.coerceIn(0, 127)

    private fun loadPhysicalPadBindings(live: Boolean) {
        physicalPadBindings.clear()
        val raw = getSharedPreferences("physical_pad_midi", MODE_PRIVATE)
            .getStringSet(physicalPadMapPreferenceKey(live), emptySet()) ?: emptySet()
        raw.forEach { item ->
            val parts = item.split(":")
            if (parts.size != 3) return@forEach
            val channel = parts[0].toIntOrNull() ?: return@forEach
            val note = parts[1].toIntOrNull() ?: return@forEach
            val pad = parts[2].toIntOrNull() ?: return@forEach
            if (channel in 0..15 && note in 0..127 && pad in 0..15) {
                physicalPadBindings[midiPadInputKey(channel, note)] = pad
            }
        }
    }

    private fun savePhysicalPadBindings() {
        val serialized = physicalPadBindings.map { (key, pad) ->
            val channel = key / 128
            val note = key % 128
            "$channel:$note:$pad"
        }.toSet()
        getSharedPreferences("physical_pad_midi", MODE_PRIVATE)
            .edit().putStringSet(physicalPadMapPreferenceKey(liveProfile), serialized).apply()
    }

    private fun startPhysicalPadLearn(index: Int) {
        if (index !in 0..15) return
        pendingPerformanceActionLearn = -1
        pendingWheelLearn = 0
        pendingFaderLearn = -1
        pendingKnobLearn = -1
        pendingPhysicalPadLearn = index
        Toast.makeText(
            this,
            "APRENDER PAD " + (index + 1) + ": pressione agora o pad físico do SMK-37.",
            Toast.LENGTH_LONG
        ).show()
    }

    private fun mappedPhysicalPadIndex(channel: Int, note: Int): Int? =
        physicalPadBindings[midiPadInputKey(channel, note)]
            ?: if (channel == 9) {
                (0 until 16).firstOrNull { drumPadNote(it) == note }
            } else null

    private fun clearRuntimePadBank() {
        padBankGeneration++
        for (i in 0 until 16) {
            padImportTokens[i]++
            if (ready) NativeSynth.clearCustomPad(i)
        }
        customPadSamples.clear()
        customPadLabels.clear()
        customPadNotes.clear()
        customPadColors.clear()
        for (index in 0 until 16) {
            customPadVolumes[index] = 1.0f
            if (ready) NativeSynth.setCustomPadVolume(index, 1.0f)
        }
    }

    private fun loadProfileEffects(live: Boolean) {
        val home = !live
        reverbLevel = profileEffectsPreferences.getFloat(
            profileEffectKey("reverb_level", live), if (home) 0.34f else 0.24f
        ).coerceIn(0f, 1f)
        delayLevel = profileEffectsPreferences.getFloat(
            profileEffectKey("delay_level", live), if (home) 0.10f else 0.08f
        ).coerceIn(0f, 1f)
        reverbEnabled = profileEffectsPreferences.getBoolean(profileEffectKey("reverb_on", live), true)
        delayEnabled = profileEffectsPreferences.getBoolean(profileEffectKey("delay_on", live), true)
        padReverbLevel = profileEffectsPreferences.getFloat(profileEffectKey("pad_reverb_level", live), 0f).coerceIn(0f, 1f)
        padDelayLevel = profileEffectsPreferences.getFloat(profileEffectKey("pad_delay_level", live), 0f).coerceIn(0f, 1f)
        padReverbEnabled = profileEffectsPreferences.getBoolean(profileEffectKey("pad_reverb_on", live), false)
        padDelayEnabled = profileEffectsPreferences.getBoolean(profileEffectKey("pad_delay_on", live), false)
    }

    private fun saveProfileEffects() {
        profileEffectsPreferences.edit()
            .putFloat(profileEffectKey("reverb_level"), reverbLevel)
            .putFloat(profileEffectKey("delay_level"), delayLevel)
            .putBoolean(profileEffectKey("reverb_on"), reverbEnabled)
            .putBoolean(profileEffectKey("delay_on"), delayEnabled)
            .putFloat(profileEffectKey("pad_reverb_level"), padReverbLevel)
            .putFloat(profileEffectKey("pad_delay_level"), padDelayLevel)
            .putBoolean(profileEffectKey("pad_reverb_on"), padReverbEnabled)
            .putBoolean(profileEffectKey("pad_delay_on"), padDelayEnabled)
            .apply()
    }

    private fun refreshProfileEffectsUi() {
        syncEffects()
        updateReverbMeter()
        updateDelayMeter()
        reverbSwitchControl?.let { if (it.isChecked != reverbEnabled) it.isChecked = reverbEnabled }
        delaySwitchControl?.let { if (it.isChecked != delayEnabled) it.isChecked = delayEnabled }
        padLayerSwitch?.let { if (it.isChecked != padEnabled) it.isChecked = padEnabled }
        updateQuickEffectButtons()
        updateMixerEffectUi()
    }

    private fun updateQuickEffectButtons() {
        ui.post {
            val reverbOn = if (effectsTargetBus == 0) reverbEnabled else padReverbEnabled
            val delayOn = if (effectsTargetBus == 0) delayEnabled else padDelayEnabled
            quickReverbButton?.apply {
                text = if (reverbOn) "ON" else "OFF"
                background = rounded(
                    if (reverbOn) Color.parseColor("#A78BFA") else Color.parseColor("#202630"),
                    if (reverbOn) Color.parseColor("#A78BFA") else Color.parseColor("#303743"), 1, 9
                )
                setTextColor(if (reverbOn) Color.parseColor("#17130A") else Color.WHITE)
            }
            quickDelayButton?.apply {
                text = if (delayOn) "ON" else "OFF"
                background = rounded(
                    if (delayOn) Color.parseColor("#3CA7F5") else Color.parseColor("#202630"),
                    if (delayOn) Color.parseColor("#3CA7F5") else Color.parseColor("#303743"), 1, 9
                )
                setTextColor(if (delayOn) Color.parseColor("#10151B") else Color.WHITE)
            }
            ambienceButton?.apply {
                text = if (padEnabled) "ON" else "OFF"
                background = rounded(
                    if (padEnabled) Color.parseColor("#36C9A5") else Color.parseColor("#202630"),
                    if (padEnabled) Color.parseColor("#36C9A5") else Color.parseColor("#303743"), 1, 9
                )
                setTextColor(if (padEnabled) Color.parseColor("#10151B") else Color.WHITE)
            }
        }
    }

    private fun selectEffectsTarget(bus: Int) {
        effectsTargetBus = bus.coerceIn(0, 1)
        updateMixerEffectUi()
        updateQuickEffectButtons()
    }

    private fun updateMixerEffectUi() {
        val keyBus = effectsTargetBus == 0
        val delay = if (keyBus) delayLevel else padDelayLevel
        val reverb = if (keyBus) reverbLevel else padReverbLevel
        val delayOn = if (keyBus) delayEnabled else padDelayEnabled
        val reverbOn = if (keyBus) reverbEnabled else padReverbEnabled

        effectsBusLabel?.text = if (keyBus)
            "EFEITOS APLICADOS SOMENTE AO TECLADO"
        else
            "EFEITOS APLICADOS SOMENTE AOS PADS / DRUMS"

        delayEffectSlider?.let {
            val progress = (delay * 100f).toInt().coerceIn(0, 100)
            if (it.progress != progress) it.progress = progress
        }
        reverbEffectSlider?.let {
            val progress = (reverb * 100f).toInt().coerceIn(0, 100)
            if (it.progress != progress) it.progress = progress
        }
        delayEffectValue?.text = (delay * 100f).toInt().toString() + "%"
        reverbEffectValue?.text = (reverb * 100f).toInt().toString() + "%"
        delayEffectToggle?.apply {
            text = if (delayOn) "ON" else "OFF"
            background = rounded(
                if (delayOn) Color.parseColor("#3CA7F5") else Color.parseColor("#202630"),
                if (delayOn) Color.parseColor("#3CA7F5") else Color.parseColor("#303743"), 1, 9
            )
            setTextColor(if (delayOn) Color.parseColor("#10151B") else Color.WHITE)
        }
        reverbEffectToggle?.apply {
            text = if (reverbOn) "ON" else "OFF"
            background = rounded(
                if (reverbOn) Color.parseColor("#A78BFA") else Color.parseColor("#202630"),
                if (reverbOn) Color.parseColor("#A78BFA") else Color.parseColor("#303743"), 1, 9
            )
            setTextColor(if (reverbOn) Color.parseColor("#17130A") else Color.WHITE)
        }
        keyboardFxTab?.apply {
            background = if (keyBus) rounded(Color.parseColor("#FFB020"), Color.parseColor("#FFB020"), 1, 9)
                else rounded(Color.parseColor("#202630"), Color.parseColor("#303743"), 1, 9)
            setTextColor(if (keyBus) Color.parseColor("#17130A") else Color.WHITE)
        }
        padsFxTab?.apply {
            background = if (!keyBus) rounded(Color.parseColor("#36C9A5"), Color.parseColor("#36C9A5"), 1, 9)
                else rounded(Color.parseColor("#202630"), Color.parseColor("#303743"), 1, 9)
            setTextColor(if (!keyBus) Color.parseColor("#10151B") else Color.WHITE)
        }
    }

    private fun currentDelayTimeMs(): Int {
        if (delaySyncMode == 0) return delayManualMs.coerceIn(20, 1550)
        val beatMs = 60000.0 / performanceTempo.coerceIn(30, 240)
        val multiplier = when (delaySyncMode) {
            1 -> 1.0
            2 -> 0.5
            3 -> 0.75
            4 -> 0.25
            5 -> 1.5
            else -> 0.5
        }
        return (beatMs * multiplier).toInt().coerceIn(20, 1550)
    }

    private fun applyDelayTime() {
        if (ready) NativeSynth.setDelayTimeMs(currentDelayTimeMs())
    }

    private fun syncEffects() {
        if (ready) {
            NativeSynth.setDelayTimeMs(currentDelayTimeMs())
            NativeSynth.setEffects(reverbLevel, delayLevel, reverbEnabled, delayEnabled)
            NativeSynth.setPadEffects(padReverbLevel, padDelayLevel, padReverbEnabled, padDelayEnabled)
            NativeSynth.setToneShaping(toneCutoff, toneDrive)
            NativeSynth.setToneEq(toneEqLow, toneEqMid, toneEqHigh)
            NativeSynth.setMasterCompressor(masterCompressor)
            NativeSynth.setChorus(toneChorus)
        }
    }

    private fun setPadReverbLevel(level: Float) {
        padReverbLevel = level.coerceIn(0f, 1f)
        saveProfileEffects()
        syncEffects()
        updateMixerEffectUi()
    }

    private fun setPadDelayLevel(level: Float) {
        padDelayLevel = level.coerceIn(0f, 1f)
        saveProfileEffects()
        syncEffects()
        updateMixerEffectUi()
    }

    private fun setPadReverbEnabled(enabled: Boolean) {
        padReverbEnabled = enabled
        saveProfileEffects()
        syncEffects()
        updateMixerEffectUi()
    }

    private fun setPadDelayEnabled(enabled: Boolean) {
        padDelayEnabled = enabled
        saveProfileEffects()
        syncEffects()
        updateMixerEffectUi()
    }

    private fun setCurrentReverbLevel(level: Float) {
        if (effectsTargetBus == 0) setReverbLevel(level) else setPadReverbLevel(level)
    }

    private fun setCurrentDelayLevel(level: Float) {
        if (effectsTargetBus == 0) setDelayLevel(level) else setPadDelayLevel(level)
    }

    private fun setCurrentReverbEnabled(enabled: Boolean) {
        if (effectsTargetBus == 0) setReverbEnabled(enabled) else setPadReverbEnabled(enabled)
    }

    private fun setCurrentDelayEnabled(enabled: Boolean) {
        if (effectsTargetBus == 0) setDelayEnabled(enabled) else setPadDelayEnabled(enabled)
    }

    private fun setReverbLevel(level: Float) {
        reverbLevel = level.coerceIn(0f, 1f)
        saveProfileEffects()
        syncEffects()
        updateReverbMeter()
        updateMixerEffectUi()
        ui.post {
            reverbValueLabel?.text = (reverbLevel * 100f).toInt().toString() + "%"
            stageScreenRefresh?.invoke()
        }
    }

    private fun setDelayLevel(level: Float) {
        delayLevel = level.coerceIn(0f, 1f)
        saveProfileEffects()
        syncEffects()
        updateDelayMeter()
        updateMixerEffectUi()
        ui.post {
            delayValueLabel?.text = (delayLevel * 100f).toInt().toString() + "%"
            stageScreenRefresh?.invoke()
        }
    }

    private fun updateDelayMeter() {
        val progress = (delayLevel * 100f).toInt().coerceIn(0, 100)
        val enabled = delayEnabled
        ui.post {
            val previous = delayMeterBar?.progress ?: lastDelayMeterProgress
            val direction = when {
                previous < 0 -> ""
                progress > previous -> "  ↑"
                progress < previous -> "  ↓"
                enabled -> "  · ATIVO"
                else -> "  · DESLIGADO"
            }
            delayMeterText?.text = "DELAY · $progress%$direction"
            delayMeterText?.setTextColor(
                if (enabled) Color.WHITE else muted
            )
            delayMeterBar?.progressTintList = android.content.res.ColorStateList.valueOf(
                if (enabled) Color.parseColor("#3D7BFF") else Color.parseColor("#657080")
            )
            delayMeterBar?.setProgress(progress, true)
            lastDelayMeterProgress = progress
        }
    }

    private fun updateReverbMeter() {
        val progress = (reverbLevel * 100f).toInt().coerceIn(0, 100)
        val enabled = reverbEnabled
        ui.post {
            val direction = when {
                lastReverbMeterProgress < 0 -> ""
                progress > lastReverbMeterProgress -> "  ↑"
                progress < lastReverbMeterProgress -> "  ↓"
                enabled -> "  · ATIVO"
                else -> "  · DESLIGADO"
            }
            reverbMeterText?.text = "REVERB · $progress%$direction"
            reverbMeterText?.setTextColor(if (enabled) Color.WHITE else muted)
            reverbMeterBar?.progressTintList = android.content.res.ColorStateList.valueOf(
                if (enabled) Color.parseColor("#9164F7") else Color.parseColor("#657080")
            )
            reverbMeterBar?.setProgress(progress, true)
            lastReverbMeterProgress = progress
        }
    }

    private fun updatePadMeter() {
        val progress = (padVolume * 100f).toInt().coerceIn(0, 100)
        val enabled = padEnabled
        ui.post {
            val direction = when {
                lastPadMeterProgress < 0 -> ""
                progress > lastPadMeterProgress -> "  ↑"
                progress < lastPadMeterProgress -> "  ↓"
                enabled -> "  · ATIVO"
                else -> "  · DESLIGADO"
            }
            padMeterText?.text = "PAD · $progress%$direction"
            padMeterText?.setTextColor(if (enabled) Color.WHITE else muted)
            padMeterBar?.progressTintList = android.content.res.ColorStateList.valueOf(
                if (enabled) Color.parseColor("#16B8C8") else Color.parseColor("#657080")
            )
            padMeterBar?.setProgress(progress, true)
            lastPadMeterProgress = progress
        }
    }

    private fun setReverbEnabled(enabled: Boolean) {
        reverbEnabled = enabled
        saveProfileEffects()
        syncEffects()
        updateQuickEffectButtons()
        updateReverbMeter()
        updateMixerEffectUi()
        ui.post {
            reverbSwitchControl?.let { if (it.isChecked != enabled) it.isChecked = enabled }
            stageScreenRefresh?.invoke()
        }
    }

    private fun setDelayEnabled(enabled: Boolean) {
        delayEnabled = enabled
        saveProfileEffects()
        syncEffects()
        updateQuickEffectButtons()
        updateDelayMeter()
        updateMixerEffectUi()
        ui.post {
            delaySwitchControl?.let { if (it.isChecked != enabled) it.isChecked = enabled }
            stageScreenRefresh?.invoke()
        }
    }

    private fun loadKnobSettings() {
        for (index in 0 until 8) {
            val key = "k${index + 1}_target"
            val savedTarget = knobPreferences.getString(key, null)
            if (savedTarget != null) {
                // Master agora pertence somente ao Fader 1.
                val migratedTarget = when {
                    savedTarget == "MASTER" -> "CUTOFF"
                    index == 4 && savedTarget == "REVERB_TOGGLE" -> "PAD_TOGGLE"
                    index == 6 && savedTarget == "PAD_TOGGLE" -> "REVERB_TOGGLE"
                    index == 7 && savedTarget == "NONE" -> "EXPRESSION"
                    else -> savedTarget
                }
                if (migratedTarget in knobTargetsTargetChoices()) {
                    knobTargets[index] = migratedTarget
                    if (migratedTarget != savedTarget)
                        knobPreferences.edit().putString(key, migratedTarget).apply()
                }
            }
            val cc = knobPreferences.getInt("k${index + 1}_cc", -1)
            val channel = knobPreferences.getInt("k${index + 1}_channel", -1)
            if (cc in 0..127 && channel in 0..15) {
                knobBindings[index] = KnobBinding(channel, cc)
                knobPickupArmed[index] = true
            }
            knobLastMidiValues[index] = -1
        }
    }

    private fun validatePhysicalControlBindings() {
        for (index in 0 until 4) {
            val binding = faderBindings[index] ?: continue
            removeDuplicatePhysicalBinding(binding.channel, binding.controller, keepFader = index)
        }
        for (index in 0 until 8) {
            val binding = knobBindings[index] ?: continue
            removeDuplicatePhysicalBinding(binding.channel, binding.controller, keepKnob = index)
        }
    }

    private fun loadFaderSettings() {
        for (index in 0 until 4) {
            val cc = faderPreferences.getInt("f${index + 1}_cc", -1)
            val channel = faderPreferences.getInt("f${index + 1}_channel", -1)
            if (cc in 0..127 && channel in 0..15) {
                faderBindings[index] = KnobBinding(channel, cc)
                faderPickupArmed[index] = true
            }
            faderLastMidiValues[index] = -1
        }
        // Um mesmo CC físico nunca controla dois destinos.
        for (faderIndex in 0 until 4) {
            val binding = faderBindings[faderIndex] ?: continue
            for (other in faderIndex + 1 until 4) {
                if (faderBindings[other] == binding) {
                    faderBindings[other] = null
                    faderPreferences.edit().remove("f${other + 1}_cc")
                        .remove("f${other + 1}_channel").apply()
                }
            }
            for (knobIndex in 0 until 8) {
                if (knobBindings[knobIndex] == binding) {
                    knobBindings[knobIndex] = null
                    knobPreferences.edit().remove("k${knobIndex + 1}_cc")
                        .remove("k${knobIndex + 1}_channel").apply()
                }
            }
        }
    }

    private fun saveKnobTarget(index: Int, target: String) {
        if (index !in 0 until 8 || target !in knobTargetsTargetChoices()) return
        synchronized(this) {
            knobTargets[index] = target
        }
        knobPickupArmed[index] = true
        knobLastMidiValues[index] = -1
        knobPreferences.edit().putString("k${index + 1}_target", target).apply()
    }

    private fun knobTargetsTargetChoices(): List<String> =
        listOf("CUTOFF", "DELAY", "REVERB", "PAD_VOLUME",
            "PAD_TOGGLE", "DELAY_TOGGLE", "REVERB_TOGGLE", "EXPRESSION")

    private fun armFaderLearn(index: Int) {
        if (index !in 0 until 4) return
        pendingPerformanceActionLearn = -1
        pendingPhysicalPadLearn = -1
        pendingKnobLearn = -1
        pendingWheelLearn = 0
        pendingFaderLearn = index
        faderTargetStatus[index]?.text = "Movimente somente F${index + 1}..."
        Toast.makeText(this, "Mova apenas o Fader ${index + 1} físico do SMK-37.", Toast.LENGTH_LONG).show()
    }

    private fun showKnobMappingDialog() {
        val content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(14), dp(8), dp(14), dp(8))
        }
        content.addView(label("FADERS FÍSICOS DO SMK-37", 11, Color.WHITE, true).apply {
            setPadding(0, dp(4), 0, dp(5))
        })
        content.addView(label(
            "F1 Master · F2 Ambiente · F3 Reverb · F4 Delay. Mova somente o fader indicado em APRENDER. Cada CC fica vinculado a uma única função.",
            9, muted, false
        ).apply { setPadding(0, 0, 0, dp(6)) })
        for (index in 0 until 4) {
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
            }
            val infoColumn = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
            infoColumn.addView(label("F${index + 1} · ${faderTargetLabels[index]}", 10, Color.WHITE, true))
            val binding = faderBindings[index]
            val statusView = label(
                if (binding == null) "MIDI não aprendido" else
                    "Canal ${binding.channel + 1} · CC ${binding.controller}",
                9, muted, false
            ).apply { setPadding(0, dp(2), 0, 0) }
            faderTargetStatus[index] = statusView
            infoColumn.addView(statusView)
            row.addView(infoColumn, LinearLayout.LayoutParams(0, -2, 1f))
            row.addView(tile("APRENDER", 9).apply {
                background = rounded(Color.parseColor("#1D3544"), Color.parseColor("#36C9A5"), 1, 9)
                setOnClickListener { armFaderLearn(index) }
            }, LinearLayout.LayoutParams(dp(88), dp(36)).apply { leftMargin = dp(6) })
            content.addView(row, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(5) })
        }
        content.addView(View(this).apply { setBackgroundColor(Color.parseColor("#28313D")) },
            LinearLayout.LayoutParams(-1, dp(1)).apply { bottomMargin = dp(7) })
        content.addView(label("RODAS FÍSICAS · PITCH E MOD", 10, Color.WHITE, true).apply {
            setPadding(0, dp(4), 0, dp(5))
        })
        fun addWheelLearnRow(title: String, statusText: String, learnAction: () -> Unit, isPitch: Boolean) {
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
            }
            val infoColumn = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
            infoColumn.addView(label(title, 11, Color.WHITE, true))
            val statusView = label(statusText, 9, muted, false).apply {
                setPadding(0, dp(3), 0, 0)
                maxLines = 2
            }
            if (isPitch) pitchWheelLearnStatus = statusView else modWheelLearnStatus = statusView
            infoColumn.addView(statusView)
            row.addView(infoColumn, LinearLayout.LayoutParams(0, -2, 1f))
            val learn = tile("APRENDER", 9).apply {
                background = rounded(Color.parseColor("#1D3544"), Color.parseColor("#3D7BFF"), 1, 9)
                setOnClickListener { learnAction() }
            }
            row.addView(learn, LinearLayout.LayoutParams(dp(88), dp(36)).apply {
                leftMargin = dp(6)
            })
            content.addView(row, LinearLayout.LayoutParams(-1, -2).apply {
                bottomMargin = dp(5)
            })
        }
        val pitchStatus = if (pitchWheelController >= 0)
            "CC $pitchWheelController · canal ${pitchWheelChannel + 1}" else
            "Pitch Bend automático · mova para testar ou aprenda novamente"
        val modStatus = "CC $modulationWheelController" +
            if (modulationWheelChannel >= 0) " · canal ${modulationWheelChannel + 1}" else " · detecção automática"
        addWheelLearnRow("PITCH BEND", pitchStatus, { armWheelLearn(1) }, true)
        addWheelLearnRow("MODULATION", modStatus, { armWheelLearn(2) }, false)
        content.addView(label(
            "Knobs: K1 filtro/brilho do timbre, K2 delay, K3 reverb, K4 volume da camada ambiente, K5 liga/desliga ambiente, K6 delay on/off, K7 reverb on/off e K8 expressão. O Master fica exclusivamente no Fader 1.",
            9, muted, false
        ).apply { setPadding(0, dp(6), 0, dp(10)) })

        for (index in 0 until 8) {
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
            }
            row.addView(label("K${index + 1}", 12, Color.WHITE, true),
                LinearLayout.LayoutParams(dp(30), dp(42)))
            val spinner = Spinner(this)
            spinner.adapter = ArrayAdapter(
                this, android.R.layout.simple_spinner_item, knobTargetLabels
            ).also { it.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item) }
            val selectedTarget = knobTargetsTargetChoices().indexOf(knobTargets[index]).coerceAtLeast(0)
            spinner.setSelection(selectedTarget)
            spinner.onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
                override fun onNothingSelected(parent: AdapterView<*>?) {}
                override fun onItemSelected(parent: AdapterView<*>?, view: View?, position: Int, id: Long) {
                    val target = knobTargetsTargetChoices().getOrNull(position) ?: "NONE"
                    saveKnobTarget(index, target)
                }
            }
            row.addView(spinner, LinearLayout.LayoutParams(0, dp(44), 1f))
            val learnButton = tile("APRENDER", 9).apply {
                background = rounded(Color.parseColor("#1D3544"), Color.parseColor("#3D7BFF"), 1, 9)
                setPadding(dp(5), dp(4), dp(5), dp(4))
                setOnClickListener {
                    pendingPerformanceActionLearn = -1
                    pendingPhysicalPadLearn = -1
                    pendingWheelLearn = 0
                    pendingFaderLearn = -1
                    pendingKnobLearn = index
                    knobTargetStatus[index]?.text = "Gire K${index + 1} agora..."
                    Toast.makeText(this@MainActivity,
                        "Gire apenas o knob K${index + 1} no seu controlador",
                        Toast.LENGTH_LONG).show()
                }
            }
            row.addView(learnButton, LinearLayout.LayoutParams(dp(82), dp(36)).apply {
                leftMargin = dp(5)
            })
            content.addView(row)
            val binding = knobBindings[index]
            val bindingText = if (binding == null) "MIDI não aprendido" else
                "Canal ${binding.channel + 1} · CC ${binding.controller}"
            val statusView = label(bindingText, 9, muted, false).apply {
                setPadding(dp(32), 0, 0, dp(5))
            }
            knobTargetStatus[index] = statusView
            content.addView(statusView)
            content.addView(View(this).apply {
                setBackgroundColor(Color.parseColor("#28313D"))
            }, LinearLayout.LayoutParams(-1, dp(1)).apply {
                bottomMargin = dp(5)
            })
        }

        content.addView(label("BOTÕES FÍSICOS · APRENDIZADO MIDI", 10, Color.WHITE, true).apply {
            setPadding(0, dp(8), 0, dp(5))
        })
        content.addView(label(
            "Se os botões ARP, Scale, Chord, Note Repeat ou FX enviarem MIDI, associe-os aqui. O app não presume números CC ou notas.",
            9, muted, false
        ).apply { setPadding(0, 0, 0, dp(6)) })
        for (index in performanceActionBindings.indices) {
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
            }
            val column = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
            column.addView(label(performanceActionNames[index], 10, Color.WHITE, true))
            val binding = performanceActionBindings[index]
            val statusText = if (binding == null) "MIDI não aprendido" else
                (if (binding.statusType == 0xB0) "CC " else "Nota ") +
                    binding.number + " · Canal " + (binding.channel + 1)
            val statusView = label(statusText, 9, muted, false)
            performanceActionStatus[index] = statusView
            column.addView(statusView)
            row.addView(column, LinearLayout.LayoutParams(0, -2, 1f))
            row.addView(tile("APRENDER", 9).apply {
                background = rounded(Color.parseColor("#1D3544"), Color.parseColor("#A78BFA"), 1, 9)
                setOnClickListener { armPerformanceActionLearn(index) }
            }, LinearLayout.LayoutParams(dp(88), dp(36)))
            content.addView(row, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(6) })
        }

        content.addView(tile("REDEFINIR MAPEAMENTOS DE KNOBS, FADERS E BOTÕES", 10).apply {
            background = rounded(Color.parseColor("#33252A"), Color.parseColor("#A44D5B"), 1, 10)
            minHeight = dp(44)
            setOnClickListener {
                AlertDialog.Builder(this@MainActivity)
                    .setTitle("REDEFINIR CONTROLES MIDI?")
                    .setMessage("Isso apaga os aprendizados de K1–K8, F1–F4, Pitch, Mod e botões de performance. Os pads físicos não serão apagados.")
                    .setPositiveButton("REDEFINIR") { _, _ ->
                        knobBindings.fill(null)
                        knobPickupArmed.fill(false)
                        knobLastMidiValues.fill(-1)
                        val defaultKnobTargets = arrayOf(
                            "CUTOFF", "DELAY", "REVERB", "PAD_VOLUME",
                            "PAD_TOGGLE", "DELAY_TOGGLE", "REVERB_TOGGLE", "EXPRESSION"
                        )
                        defaultKnobTargets.copyInto(knobTargets)
                        faderBindings.fill(null)
                        performanceActionBindings.fill(null)
                        performanceActionCcDown.fill(false)
                        performanceActionNoteDown.fill(false)
                        faderPickupArmed.fill(false)
                        faderLastMidiValues.fill(-1)
                        knobPreferences.edit().clear().apply()
                        faderPreferences.edit().clear().apply()
                        performanceActionPreferences.edit().clear().apply()
                        wheelPreferences.edit().clear().apply()
                        pitchWheelChannel = -1
                        pitchWheelController = -1
                        modulationWheelChannel = -1
                        modulationWheelController = 1
                        pendingPerformanceActionLearn = -1
                        pendingFaderLearn = -1
                        pendingKnobLearn = -1
                        pendingWheelLearn = 0
                        for (i in 0 until 4) faderTargetStatus[i]?.text = "MIDI não aprendido"
                        for (i in 0 until 8) knobTargetStatus[i]?.text = "MIDI não aprendido"
                        for (i in performanceActionStatus.indices) performanceActionStatus[i]?.text = "MIDI não aprendido"
                        Toast.makeText(this@MainActivity, "Mapeamentos redefinidos. Feche e reabra esta tela.", Toast.LENGTH_SHORT).show()
                    }
                    .setNegativeButton("CANCELAR", null)
                    .show()
            }
        }, LinearLayout.LayoutParams(-1, dp(44)).apply { topMargin = dp(8) })

        val scroll = ScrollView(this).apply {
            isFillViewport = true
            addView(content)
        }
        AlertDialog.Builder(this)
            .setTitle("CONTROLES FÍSICOS · SMK-37")
            .setView(scroll)
            .setPositiveButton("FECHAR", null)
            .show()
    }


    private fun loadPerformanceActionBindings() {
        for (index in performanceActionBindings.indices) {
            val channel = performanceActionPreferences.getInt("a\${index}_channel", -1)
            val type = performanceActionPreferences.getInt("a\${index}_type", -1)
            val number = performanceActionPreferences.getInt("a\${index}_number", -1)
            performanceActionBindings[index] =
                if (channel in 0..15 && type in intArrayOf(0x90, 0xB0) && number in 0..127)
                    MidiActionBinding(channel, type, number) else null
        }
    }

    private fun savePerformanceActionBinding(index: Int, binding: MidiActionBinding?) {
        if (index !in performanceActionBindings.indices) return
        performanceActionBindings[index] = binding
        val edit = performanceActionPreferences.edit()
        if (binding == null) {
            edit.remove("a\${index}_channel").remove("a\${index}_type").remove("a\${index}_number")
        } else {
            edit.putInt("a\${index}_channel", binding.channel)
                .putInt("a\${index}_type", binding.statusType)
                .putInt("a\${index}_number", binding.number)
        }
        edit.apply()
    }

    private fun armPerformanceActionLearn(index: Int) {
        if (index !in performanceActionBindings.indices) return
        pendingWheelLearn = 0
        pendingFaderLearn = -1
        pendingKnobLearn = -1
        pendingPhysicalPadLearn = -1
        pendingPerformanceActionLearn = index
        performanceActionStatus[index]?.text = "Pressione o botão físico agora..."
        Toast.makeText(this, "Pressione somente o botão que deseja associar a \${performanceActionNames[index]}.", Toast.LENGTH_LONG).show()
    }

    private fun capturePerformanceAction(index: Int, channel: Int, statusType: Int, number: Int) {
        if (index !in performanceActionBindings.indices) return
        if (statusType == 0xB0) removeDuplicatePhysicalBinding(channel, number)
        else if (statusType == 0x90) {
            val padKey = midiPadInputKey(channel, number)
            if (physicalPadBindings.remove(padKey) != null) savePhysicalPadBindings()
        }
        performanceActionBindings.indices.forEach { other ->
            val binding = performanceActionBindings[other]
            if (other != index && binding != null && binding.channel == channel &&
                binding.statusType == statusType && binding.number == number) {
                savePerformanceActionBinding(other, null)
                ui.post { performanceActionStatus[other]?.text = "MIDI não aprendido" }
            }
        }
        savePerformanceActionBinding(index, MidiActionBinding(channel, statusType, number))
        performanceActionCcDown[index] = false
        performanceActionNoteDown[index] = false
        pendingPerformanceActionLearn = -1
        ui.post {
            performanceActionStatus[index]?.text =
                (if (statusType == 0xB0) "CC " else "Nota ") + number + " · Canal " + (channel + 1)
            Toast.makeText(this, "\${performanceActionNames[index]} aprendido", Toast.LENGTH_SHORT).show()
        }
    }

    private fun findPerformanceAction(channel: Int, statusType: Int, number: Int): Int =
        performanceActionBindings.indexOfFirst {
            it != null && it.channel == channel && it.statusType == statusType && it.number == number
        }

    private fun applyPerformanceAction(index: Int) {
        when (index) {
            0 -> setSoftwareArp(!softwareArpEnabled)
            1 -> setSoftwareRepeat(!softwareRepeatEnabled)
            2 -> { softwareScaleEnabled = !softwareScaleEnabled; savePerformanceControlSettings() }
            3 -> { softwareChordEnabled = !softwareChordEnabled; savePerformanceControlSettings() }
            4 -> { softwareLatchEnabled = !softwareLatchEnabled; savePerformanceControlSettings() }
            5 -> {
                releasePhysicalMidiState()
                synthPianoKeyboard?.releaseAll()
                if (ready) NativeSynth.panic()
            }
            6 -> {
                val enabled = !(reverbEnabled && delayEnabled)
                setReverbEnabled(enabled)
                setDelayEnabled(enabled)
            }
        }
        ui.post {
            performanceScreenRefresh?.invoke()
            val state = when (index) {
                0 -> if (softwareArpEnabled) "ON" else "OFF"
                1 -> if (softwareRepeatEnabled) "ON" else "OFF"
                2 -> if (softwareScaleEnabled) "ON" else "OFF"
                3 -> if (softwareChordEnabled) "ON" else "OFF"
                4 -> if (softwareLatchEnabled) "ON" else "OFF"
                6 -> if (reverbEnabled && delayEnabled) "ON" else "OFF"
                else -> "acionado"
            }
            Toast.makeText(this, "\${performanceActionNames[index]} · $state", Toast.LENGTH_SHORT).show()
        }
    }

    private fun handleMidiControlChange(channel: Int, controller: Int, value: Int): Boolean {
        if (controller !in 0..127 || value !in 0..127 || channel !in 0..15) return false

        val actionLearning = pendingPerformanceActionLearn
        if (actionLearning in performanceActionBindings.indices) {
            capturePerformanceAction(actionLearning, channel, 0xB0, controller)
            return true
        }
        val mappedAction = findPerformanceAction(channel, 0xB0, controller)
        if (mappedAction >= 0) {
            val pressed = value > 0
            val risingEdge = pressed && !performanceActionCcDown[mappedAction]
            performanceActionCcDown[mappedAction] = pressed
            if (risingEdge) applyPerformanceAction(mappedAction)
            return true
        }

        when (pendingWheelLearn) {
            1 -> {
                removeDuplicatePhysicalBinding(channel, controller)
                pitchWheelChannel = channel
                pitchWheelController = controller
                wheelPreferences.edit().putInt("pitch_channel", channel)
                    .putInt("pitch_cc", controller).apply()
                pendingWheelLearn = 0
                applyPitchWheel(channel, pitchFromCc(value))
                ui.post {
                    pitchWheelLearnStatus?.text = "CC $controller · canal ${channel + 1} · aprendido"
                    Toast.makeText(this, "PITCH aprendido", Toast.LENGTH_SHORT).show()
                }
                return true
            }
            2 -> {
                removeDuplicatePhysicalBinding(channel, controller)
                modulationWheelChannel = channel
                modulationWheelController = controller
                wheelPreferences.edit().putInt("mod_channel", channel)
                    .putInt("mod_cc", controller).apply()
                pendingWheelLearn = 0
                applyModWheel(channel, value)
                ui.post {
                    modWheelLearnStatus?.text = "CC $controller · canal ${channel + 1} · aprendido"
                    Toast.makeText(this, "MOD aprendido", Toast.LENGTH_SHORT).show()
                }
                return true
            }
        }

        // Durante o aprendizado de knob/fader, qualquer CC recebido pertence ao controle
        // que o usuário está movendo, inclusive CCs normalmente reservados a MOD/PITCH.
        val hasPendingControlLearn = pendingFaderLearn in 0 until 4 || pendingKnobLearn in 0 until 8
        val isPitchCc = !hasPendingControlLearn && pitchWheelController >= 0 &&
            controller == pitchWheelController && (pitchWheelChannel < 0 || channel == pitchWheelChannel)
        if (isPitchCc) {
            applyPitchWheel(channel, pitchFromCc(value))
            return true
        }
        val isModCc = !hasPendingControlLearn && controller == modulationWheelController &&
            (modulationWheelChannel < 0 || channel == modulationWheelChannel)
        if (isModCc) {
            applyModWheel(channel, value)
            return true
        }

        val faderLearning = pendingFaderLearn
        if (faderLearning in 0 until 4) {
            pendingWheelLearn = 0
            pendingKnobLearn = -1
            val binding = KnobBinding(channel, controller)
            removeDuplicatePhysicalBinding(channel, controller, keepFader = faderLearning)
            faderBindings[faderLearning] = binding
            faderPickupArmed[faderLearning] = true
            faderLastMidiValues[faderLearning] = -1
            faderPreferences.edit()
                .putInt("f${faderLearning + 1}_cc", controller)
                .putInt("f${faderLearning + 1}_channel", channel).apply()
            pendingFaderLearn = -1
            applyFaderValue(faderLearning, value)
            ui.post {
                faderTargetStatus[faderLearning]?.text =
                    "Aprendido · Canal ${channel + 1} · CC $controller"
                Toast.makeText(this, "Fader ${faderLearning + 1} aprendido", Toast.LENGTH_SHORT).show()
            }
            return true
        }

        val learning = pendingKnobLearn
        if (learning in 0 until 8) {
            pendingWheelLearn = 0
            pendingFaderLearn = -1
            val binding = KnobBinding(channel, controller)
            removeDuplicatePhysicalBinding(channel, controller, keepKnob = learning)
            knobBindings[learning] = binding
            knobPickupArmed[learning] = true
            knobLastMidiValues[learning] = -1
            knobPreferences.edit()
                .putInt("k${learning + 1}_cc", controller)
                .putInt("k${learning + 1}_channel", channel)
                .putString("k${learning + 1}_target", knobTargets[learning])
                .apply()
            pendingKnobLearn = -1
            applyKnobValue(learning, value)
            ui.post {
                knobTargetStatus[learning]?.text =
                    "Aprendido · Canal ${channel + 1} · CC ${controller}"
                Toast.makeText(this, "K${learning + 1} aprendido com sucesso", Toast.LENGTH_SHORT).show()
            }
            return true
        }

        val mappedFader = faderBindings.indexOfFirst {
            it != null && it.channel == channel && it.controller == controller
        }
        if (mappedFader >= 0) {
            applyFaderValue(mappedFader, value)
            return true
        }
        val mappedIndex = knobBindings.indexOfFirst {
            it != null && it.channel == channel && it.controller == controller
        }
        if (mappedIndex < 0) return false
        applyKnobValue(mappedIndex, value)
        return true
    }

    private fun removeDuplicatePhysicalBinding(
        channel: Int, controller: Int, keepFader: Int = -1, keepKnob: Int = -1
    ) {
        if (pitchWheelController == controller &&
            (pitchWheelChannel < 0 || pitchWheelChannel == channel)) {
            pitchWheelController = -1
            pitchWheelChannel = -1
            wheelPreferences.edit().remove("pitch_cc").remove("pitch_channel").apply()
        }
        if (modulationWheelController == controller &&
            (modulationWheelChannel < 0 || modulationWheelChannel == channel)) {
            modulationWheelController = -1
            modulationWheelChannel = -1
            wheelPreferences.edit().putInt("mod_cc", -1).remove("mod_channel").apply()
        }
        for (index in performanceActionBindings.indices) {
            val binding = performanceActionBindings[index]
            if (binding != null && binding.statusType == 0xB0 &&
                binding.channel == channel && binding.number == controller) {
                savePerformanceActionBinding(index, null)
                performanceActionCcDown[index] = false
                ui.post { performanceActionStatus[index]?.text = "MIDI não aprendido" }
            }
        }
        val faderEdit = faderPreferences.edit()
        val knobEdit = knobPreferences.edit()
        var fadersChanged = false
        var knobsChanged = false
        for (index in 0 until 4) {
            val binding = faderBindings[index]
            if (index != keepFader && binding != null &&
                binding.channel == channel && binding.controller == controller) {
                faderBindings[index] = null
                faderEdit.remove("f${index + 1}_cc").remove("f${index + 1}_channel")
                ui.post { faderTargetStatus[index]?.text = "MIDI não aprendido" }
                fadersChanged = true
            }
        }
        for (index in 0 until 8) {
            val binding = knobBindings[index]
            if (index != keepKnob && binding != null &&
                binding.channel == channel && binding.controller == controller) {
                knobBindings[index] = null
                knobEdit.remove("k${index + 1}_cc").remove("k${index + 1}_channel")
                ui.post { knobTargetStatus[index]?.text = "MIDI não aprendido" }
                knobsChanged = true
            }
        }
        if (fadersChanged) faderEdit.apply()
        if (knobsChanged) knobEdit.apply()
    }

    private fun applyFaderValue(index: Int, midiValue: Int) {
        if (index !in 0 until 4) return
        val safeValue = midiValue.coerceIn(0, 127)
        val amount = safeValue / 127f

        // Soft takeover evita saltos quando o usuário carrega uma cena com níveis diferentes.
        if (faderPickupArmed[index]) {
            val current = when (faderTargets[index]) {
                "MASTER" -> (masterLevel / 1.5f).coerceIn(0f, 1f)
                "PAD_VOLUME" -> padVolume.coerceIn(0f, 1f)
                "REVERB" -> reverbLevel.coerceIn(0f, 1f)
                "DELAY" -> delayLevel.coerceIn(0f, 1f)
                else -> 0f
            }
            val previous = faderLastMidiValues[index]
            val closeEnough = kotlin.math.abs(amount - current) <= 0.035f
            val crossed = previous >= 0 &&
                ((previous / 127f - current) * (amount - current) <= 0f)
            faderLastMidiValues[index] = safeValue
            if (!closeEnough && !crossed) return
            faderPickupArmed[index] = false
            ui.post { faderTargetStatus[index]?.text = "Controle assumido" }
        } else {
            faderLastMidiValues[index] = safeValue
        }
        when (faderTargets[index]) {
            "MASTER" -> setMasterLevel(amount * 1.5f)
            "PAD_VOLUME" -> {
                setPadVolume(amount)
                setPadEnabled(amount > 0f)
            }
            "REVERB" -> {
                setReverbLevel(amount)
                setReverbEnabled(amount > 0f)
            }
            "DELAY" -> {
                setDelayLevel(amount)
                setDelayEnabled(amount > 0f)
            }
        }
    }

    private fun armAllPhysicalControlsPickup() {
        for (index in 0 until 4) {
            if (faderBindings[index] != null) {
                faderPickupArmed[index] = true
                faderLastMidiValues[index] = -1
            }
        }
        for (index in 0 until 8) {
            if (knobBindings[index] != null && knobTargets[index] in
                setOf("CUTOFF", "DELAY", "REVERB", "PAD_VOLUME")) {
                knobPickupArmed[index] = true
                knobLastMidiValues[index] = -1
            }
        }
    }

    private fun applyKnobValue(index: Int, midiValue: Int) {
        if (index !in 0 until 8) return
        val safeValue = midiValue.coerceIn(0, 127)
        val amount = safeValue / 127f
        val target = knobTargets[index]
        if (target in setOf("CUTOFF", "DELAY", "REVERB", "PAD_VOLUME") && knobPickupArmed[index]) {
            val current = when (target) {
                "CUTOFF" -> toneCutoff
                "DELAY" -> delayLevel
                "REVERB" -> reverbLevel
                "PAD_VOLUME" -> padVolume
                else -> 0f
            }.coerceIn(0f, 1f)
            val previous = knobLastMidiValues[index]
            val closeEnough = kotlin.math.abs(amount - current) <= 0.035f
            val crossed = previous >= 0 &&
                ((previous / 127f - current) * (amount - current) <= 0f)
            knobLastMidiValues[index] = safeValue
            if (!closeEnough && !crossed) return
            knobPickupArmed[index] = false
            ui.post { knobTargetStatus[index]?.text = "Controle assumido · CC ${knobBindings[index]?.controller ?: "-"}" }
        } else {
            knobLastMidiValues[index] = safeValue
        }
        when (target) {
            "CUTOFF" -> setToneCutoff(amount)
            // Os knobs de nível também ativam o efeito ao sair do zero.
            // Assim o usuário não precisa mapear outro knob apenas para ligar delay/reverb/pad.
            "DELAY" -> {
                setDelayLevel(amount)
                // O próprio movimento do knob controla também o liga/desliga.
                setDelayEnabled(amount > 0f)
            }
            "REVERB" -> {
                setReverbLevel(amount)
                setReverbEnabled(amount > 0f)
            }
            "PAD_VOLUME" -> {
                setPadVolume(amount)
                // Ao sair do zero o pad de fundo liga sozinho; em zero fica silenciado.
                setPadEnabled(amount > 0f)
            }
            "REVERB_TOGGLE" -> setReverbEnabled(midiValue >= 64)
            "DELAY_TOGGLE" -> setDelayEnabled(midiValue >= 64)
            "PAD_TOGGLE" -> setPadEnabled(midiValue >= 64)
            "EXPRESSION" -> if (ready) NativeSynth.cc(activeMidiChannel, 11, midiValue.coerceIn(0, 127))
        }
    }

    private fun showPadEffectsDialog() {
        val panel = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(18), dp(8), dp(18), dp(4))
        }

        val padSwitch = Switch(this).apply {
            text = "CAMADA PAD DE FUNDO"
            textSize = 13f
            setTextColor(Color.WHITE)
            isChecked = padEnabled
            setOnCheckedChangeListener { _, checked ->
                setPadEnabled(checked)
            }
        }
        padLayerSwitch = padSwitch
        panel.addView(padSwitch, LinearLayout.LayoutParams(-1, dp(46)))

        val reverbSwitch = Switch(this).apply {
            text = "REVERB · LIGAR / DESLIGAR"
            textSize = 12f
            setTextColor(Color.WHITE)
            isChecked = reverbEnabled
            setOnCheckedChangeListener { _, checked ->
                setReverbEnabled(checked)
            }
        }
        reverbSwitchControl = reverbSwitch
        panel.addView(reverbSwitch, LinearLayout.LayoutParams(-1, dp(44)))

        val delaySwitch = Switch(this).apply {
            text = "DELAY · LIGAR / DESLIGAR"
            textSize = 12f
            setTextColor(Color.WHITE)
            isChecked = delayEnabled
            setOnCheckedChangeListener { _, checked ->
                setDelayEnabled(checked)
            }
        }
        delaySwitchControl = delaySwitch
        panel.addView(delaySwitch, LinearLayout.LayoutParams(-1, dp(44)))

        fun addControl(title: String, initial: Float, onChange: (Float) -> Unit) {
            val header = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
            }
            val caption = label(title, 11, Color.WHITE, true)
            val value = label("${(initial * 100).toInt()}%", 10, muted, true)
            header.addView(caption, LinearLayout.LayoutParams(0, -2, 1f))
            header.addView(value)
            panel.addView(header, LinearLayout.LayoutParams(-1, dp(24)))
            val seek = SeekBar(this).apply {
                max = 100
                progress = (initial * 100).toInt()
                progressTintList = android.content.res.ColorStateList.valueOf(Color.parseColor("#3D7BFF"))
                thumbTintList = android.content.res.ColorStateList.valueOf(Color.WHITE)
                setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                    override fun onProgressChanged(bar: SeekBar?, progress: Int, fromUser: Boolean) {
                        val amount = progress / 100f
                        value.text = "$progress%"
                        onChange(amount)
                    }
                    override fun onStartTrackingTouch(bar: SeekBar?) {}
                    override fun onStopTrackingTouch(bar: SeekBar?) {}
                })
            }
            panel.addView(seek, LinearLayout.LayoutParams(-1, dp(40)))
        }

        addControl("VOLUME DO PAD DE FUNDO", padVolume) { amount ->
            setPadVolume(amount)
        }
        addControl("VOLUME DA BATERIA / KICKS", drumLevel) { amount ->
            setDrumVolume(amount)
        }
        addControl("REVERB · AMBIÊNCIA", reverbLevel) { amount ->
            setReverbLevel(amount)
        }
        addControl("DELAY · REPETIÇÃO", delayLevel) { amount ->
            setDelayLevel(amount)
        }

        AlertDialog.Builder(this)
            .setTitle("${if (liveProfile) "IGREJA · AO VIVO" else "CASA · ESTUDO"} · MIXER E EFEITOS")
            .setView(panel)
            .setPositiveButton("FECHAR", null)
            .show()
    }

    private fun loadPerformanceControlSettings() {
        val p = performanceControlPreferences
        softwareArpEnabled = p.getBoolean("arp", false)
        softwareRepeatEnabled = p.getBoolean("repeat", false)
        if (softwareArpEnabled && softwareRepeatEnabled) softwareRepeatEnabled = false
        softwareScaleEnabled = p.getBoolean("scale", false)
        softwareChordEnabled = p.getBoolean("chord", false)
        softwareLatchEnabled = p.getBoolean("latch", false)
        performanceTempo = p.getInt("tempo", 120).coerceIn(30, 240)
        performanceGate = p.getInt("gate", 62).coerceIn(10, 100)
        performanceSwing = p.getInt("swing", 0).coerceIn(0, 70)
        performanceRate = p.getInt("rate", 8).let { if (it in setOf(4, 8, 16, 32)) it else 8 }
        performanceArpMode = p.getInt("arp_mode", 0).coerceIn(0, 4)
        performanceScaleRoot = p.getInt("scale_root", 0).coerceIn(0, 11)
        performanceScaleType = p.getInt("scale_type", 0).coerceIn(0, 5)
        performanceChordQuality = p.getInt("chord_quality", 0).coerceIn(0, 5)
        performanceChordExtension = p.getInt("chord_extension", 0).coerceIn(0, 4)
        toneCutoff = p.getFloat("cutoff", 1.0f).coerceIn(0f, 1f)
        toneDrive = p.getFloat("drive", 0.0f).coerceIn(0f, 1f)
        toneEqLow = p.getFloat("eq_low", 0.5f).coerceIn(0f, 1f)
        toneEqMid = p.getFloat("eq_mid", 0.5f).coerceIn(0f, 1f)
        toneEqHigh = p.getFloat("eq_high", 0.5f).coerceIn(0f, 1f)
        masterCompressor = p.getFloat("master_compressor", 0f).coerceIn(0f, 1f)
        toneChorus = p.getFloat("tone_chorus", 0f).coerceIn(0f, 1f)
        delaySyncMode = p.getInt("delay_sync_mode", 0).coerceIn(0, 5)
        delayManualMs = p.getInt("delay_manual_ms", 340).coerceIn(20, 1550)
    }

    private fun savePerformanceControlSettings() {
        performanceControlPreferences.edit()
            .putBoolean("arp", softwareArpEnabled)
            .putBoolean("repeat", softwareRepeatEnabled)
            .putBoolean("scale", softwareScaleEnabled)
            .putBoolean("chord", softwareChordEnabled)
            .putBoolean("latch", softwareLatchEnabled)
            .putInt("tempo", performanceTempo)
            .putInt("gate", performanceGate)
            .putInt("swing", performanceSwing)
            .putInt("rate", performanceRate)
            .putInt("arp_mode", performanceArpMode)
            .putInt("scale_root", performanceScaleRoot)
            .putInt("scale_type", performanceScaleType)
            .putInt("chord_quality", performanceChordQuality)
            .putInt("chord_extension", performanceChordExtension)
            .putFloat("cutoff", toneCutoff)
            .putFloat("drive", toneDrive)
            .putFloat("eq_low", toneEqLow)
            .putFloat("eq_mid", toneEqMid)
            .putFloat("eq_high", toneEqHigh)
            .putFloat("master_compressor", masterCompressor)
            .putFloat("tone_chorus", toneChorus)
            .putInt("delay_sync_mode", delaySyncMode)
            .putInt("delay_manual_ms", delayManualMs)
            .apply()
    }

    private fun scaleIntervals(type: Int): IntArray = when (type) {
        1 -> intArrayOf(0, 2, 3, 5, 7, 8, 10)
        2 -> intArrayOf(0, 2, 3, 5, 7, 9, 10)
        3 -> intArrayOf(0, 2, 4, 6, 7, 9, 11)
        4 -> intArrayOf(0, 2, 4, 7, 9)
        5 -> intArrayOf(0, 3, 5, 7, 10)
        else -> intArrayOf(0, 2, 4, 5, 7, 9, 11)
    }

    private fun correctToSoftwareScale(note: Int): Int {
        if (!softwareScaleEnabled) return note.coerceIn(0, 127)
        val intervals = scaleIntervals(performanceScaleType)
        val relative = Math.floorMod(note - performanceScaleRoot, 12)
        if (relative in intervals) return note.coerceIn(0, 127)
        for (distance in 1..6) {
            if (Math.floorMod(relative - distance, 12) in intervals)
                return (note - distance).coerceIn(0, 127)
            if (Math.floorMod(relative + distance, 12) in intervals)
                return (note + distance).coerceIn(0, 127)
        }
        return note.coerceIn(0, 127)
    }

    private fun chordIntervals(): IntArray {
        val triad = when (performanceChordQuality) {
            1 -> intArrayOf(0, 3, 7)
            2 -> intArrayOf(0, 3, 6)
            3 -> intArrayOf(0, 4, 8)
            4 -> intArrayOf(0, 2, 7)
            5 -> intArrayOf(0, 5, 7)
            else -> intArrayOf(0, 4, 7)
        }
        val extension = when (performanceChordExtension) {
            1 -> if (performanceChordQuality == 1) 10 else 11
            2 -> 14
            3 -> 17
            4 -> 21
            else -> -1
        }
        return if (extension < 0) triad else triad + extension
    }

    private fun performanceNotesFor(note: Int): IntArray {
        val root = correctToSoftwareScale(note)
        if (!softwareChordEnabled) return intArrayOf(root)
        return chordIntervals().map { (root + it).coerceIn(0, 127) }.distinct().toIntArray()
    }

    private fun performanceNoteKey(channel: Int, inputNote: Int): Int =
        channel.coerceIn(0, 15) * 128 + inputNote.coerceIn(0, 127)

    private fun performanceNoteOn(channel: Int, inputNote: Int, outputNote: Int, velocity: Int) {
        if (!ready || channel !in 0..15 || channel == 9) return
        val key = performanceNoteKey(channel, inputNote)
        val notes = performanceNotesFor(outputNote)
        if (softwareArpEnabled || softwareRepeatEnabled) {
            synchronized(performanceHeldNotes) {
                performanceHeldNotes[key] = PerformanceHeldNote(channel, notes, velocity.coerceIn(1, 127))
            }
            startPerformanceTicker()
            return
        }
        synchronized(directPerformanceNotes) { directPerformanceNotes[key] = notes }
        notes.forEach { NativeSynth.noteOn(channel, it, velocity.coerceIn(1, 127)) }
    }

    private fun performanceNoteOff(channel: Int, inputNote: Int) {
        val key = performanceNoteKey(channel, inputNote)
        if (softwareArpEnabled || softwareRepeatEnabled) {
            if (!softwareLatchEnabled) {
                synchronized(performanceHeldNotes) { performanceHeldNotes.remove(key) }
                val empty = synchronized(performanceHeldNotes) { performanceHeldNotes.isEmpty() }
                if (empty) stopPerformanceTicker()
            }
            return
        }
        val notes = synchronized(directPerformanceNotes) { directPerformanceNotes.remove(key) }
            ?: return
        notes.forEach { NativeSynth.noteOff(channel, it) }
    }

    private fun performanceClock(): Handler = synchronized(performanceClockLock) {
        performanceClockHandler ?: run {
            val thread = android.os.HandlerThread(
                "KW-PerformanceClock",
                android.os.Process.THREAD_PRIORITY_AUDIO
            ).apply { start() }
            performanceClockThread = thread
            Handler(thread.looper).also { performanceClockHandler = it }
        }
    }

    // Relógio dedicado para não competir com o desenho da interface. Continua sendo
    // agendamento por milissegundos; não é um sequenciador sample-accurate no motor C++.
    private fun startPerformanceTicker() {
        synchronized(performanceClockLock) {
            if (performanceTicker != null || activityDestroyed) return
            val clock = performanceClock()
            performanceStepIndex = 0
            performanceNextFrame = 0L
            val task = object : Runnable {
                override fun run() {
                    if (performanceTicker !== this) return
                    if (!softwareArpEnabled && !softwareRepeatEnabled) {
                        performanceTicker = null
                        return
                    }
                    val held = synchronized(performanceHeldNotes) { performanceHeldNotes.values.toList() }
                    if (held.isEmpty()) {
                        performanceTicker = null
                        return
                    }
                    val interval = (60000.0 * 4.0 / (performanceTempo.toDouble() * performanceRate))
                        .toLong().coerceIn(35L, 2000L)
                    val swingOffset = if (performanceStepIndex % 2 == 1)
                        (interval * performanceSwing / 100.0 * 0.45).toLong() else 0L
                    val all = held.flatMap { item ->
                        item.notes.map { note -> Triple(item.channel, note, item.velocity) }
                    }
                    if (all.isNotEmpty()) {
                        val triggered = if (softwareArpEnabled) {
                            val ordered = when (performanceArpMode) {
                                1 -> all.sortedByDescending { it.second }
                                2 -> all.sortedBy { it.second }.let { sorted ->
                                    if (sorted.size <= 2) sorted else sorted + sorted.drop(1).dropLast(1).reversed()
                                }
                                3 -> all.shuffled()
                                4 -> all
                                else -> all.sortedBy { it.second }
                            }
                            listOf(ordered[performanceStepIndex % ordered.size])
                        } else all
                        val duration = (interval * performanceGate / 100L).coerceIn(20L, interval)
                        val sampleRate = NativeSynth.sampleRate().coerceAtLeast(8000)
                        val nowFrame = NativeSynth.audioFramePosition()
                        val intervalFrames = (sampleRate.toLong() * interval / 1000L).coerceAtLeast(1L)
                        if (performanceNextFrame == 0L) performanceNextFrame = nowFrame + sampleRate / 100L
                        // Pequenos atrasos do Handler não descartam a batida: ela entra no próximo bloco.
                        // Se perdeu mais de um ciclo inteiro, reancora sem tentar "correr atrás" em rajadas.
                        if (performanceNextFrame < nowFrame - intervalFrames)
                            performanceNextFrame = nowFrame
                        val startDelayFrames = (performanceNextFrame - nowFrame)
                            .coerceIn(0L, Int.MAX_VALUE.toLong()).toInt()
                        val releaseFrames = (sampleRate.toLong() * duration / 1000L)
                            .coerceIn(1L, Int.MAX_VALUE.toLong()).toInt()
                        triggered.forEach { (ch, note, vel) ->
                            val activeKey = ch * 128 + note
                            synchronized(performanceActiveNotes) { performanceActiveNotes.add(activeKey) }
                            NativeSynth.scheduleNotePair(ch, note, vel, startDelayFrames, releaseFrames)
                        }
                        val swingFrames = if (performanceStepIndex % 2 == 1)
                            (intervalFrames * performanceSwing / 100.0 * 0.45).toLong() else 0L
                        performanceNextFrame += intervalFrames + swingFrames
                        performanceStepIndex++
                    }
                    if (performanceTicker === this) {
                        clock.postDelayed(this, (interval + swingOffset).coerceIn(25L, 2500L))
                    }
                }
            }
            performanceTicker = task
            clock.post(task)
        }
    }

    private fun stopPerformanceTicker(releaseVoices: Boolean = true) {
        val active = synchronized(performanceClockLock) {
            performanceTicker?.let { performanceClockHandler?.removeCallbacks(it) }
            performanceTicker = null
            performanceStepIndex = 0
            performanceNextFrame = 0L
            if (releaseVoices) synchronized(performanceActiveNotes) {
                performanceActiveNotes.toList().also { performanceActiveNotes.clear() }
            } else emptyList()
        }
        active.forEach { key ->
            val ch = key / 128
            val note = key % 128
            if (ready) NativeSynth.noteOff(ch, note)
        }
    }

    private fun clearPerformanceState() {
        synchronized(performanceHeldNotes) { performanceHeldNotes.clear() }
        val direct = synchronized(directPerformanceNotes) {
            directPerformanceNotes.entries.map { it.key to it.value }.also { directPerformanceNotes.clear() }
        }
        stopPerformanceTicker()
        direct.forEach { (key, notes) ->
            val channel = key / 128
            notes.forEach { note -> if (ready) NativeSynth.noteOff(channel, note) }
        }
    }

    private fun setSoftwareArp(enabled: Boolean) {
        if (enabled && softwareRepeatEnabled) softwareRepeatEnabled = false
        softwareArpEnabled = enabled
        clearPerformanceState()
        savePerformanceControlSettings()
    }

    private fun setSoftwareRepeat(enabled: Boolean) {
        if (enabled && softwareArpEnabled) softwareArpEnabled = false
        softwareRepeatEnabled = enabled
        clearPerformanceState()
        savePerformanceControlSettings()
    }

    private fun setToneCutoff(value: Float) {
        toneCutoff = value.coerceIn(0f, 1f)
        savePerformanceControlSettings()
        if (ready) NativeSynth.setToneShaping(toneCutoff, toneDrive)
    }

    private fun setToneDrive(value: Float) {
        toneDrive = value.coerceIn(0f, 1f)
        savePerformanceControlSettings()
        if (ready) NativeSynth.setToneShaping(toneCutoff, toneDrive)
    }

    private fun setToneEq(low: Float = toneEqLow, mid: Float = toneEqMid, high: Float = toneEqHigh) {
        toneEqLow = low.coerceIn(0f, 1f)
        toneEqMid = mid.coerceIn(0f, 1f)
        toneEqHigh = high.coerceIn(0f, 1f)
        savePerformanceControlSettings()
        if (ready) NativeSynth.setToneEq(toneEqLow, toneEqMid, toneEqHigh)
    }

    private fun setMasterCompressor(amount: Float) {
        masterCompressor = amount.coerceIn(0f, 1f)
        savePerformanceControlSettings()
        if (ready) NativeSynth.setMasterCompressor(masterCompressor)
    }

    private fun setToneChorus(amount: Float) {
        toneChorus = amount.coerceIn(0f, 1f)
        savePerformanceControlSettings()
        if (ready) NativeSynth.setChorus(toneChorus)
    }

    private fun showAdvancedPerformanceControls() {
        val panel = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(14), dp(8), dp(14), dp(8))
        }
        lateinit var dialog: AlertDialog

        fun section(title: String, subtitle: String? = null) {
            panel.addView(label(title, 12, Color.parseColor("#65C8EE"), true).apply {
                setPadding(0, dp(12), 0, dp(3))
            })
            if (subtitle != null) panel.addView(label(subtitle, 9, muted, false).apply {
                setPadding(0, 0, 0, dp(5))
            })
        }

        fun controlButton(text: String, selected: Boolean, color: Int, action: () -> Unit): TextView =
            tile(text, 10).apply {
                setTextColor(if (selected) Color.parseColor("#10151B") else Color.WHITE)
                background = rounded(
                    if (selected) color else Color.parseColor("#202630"),
                    if (selected) color else Color.parseColor("#3A4656"), 1, 9
                )
                setOnClickListener { dialog.dismiss(); action(); showAdvancedPerformanceControls() }
            }

        section("PERFORMANCE", "Ative os recursos no aplicativo; não é necessário apertar o botão físico para usá-los.")
        val modes = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        val modeButtons = listOf(
            controlButton("ARP", softwareArpEnabled, Color.parseColor("#39B9E8")) {
                setSoftwareArp(!softwareArpEnabled)
            },
            controlButton("NOTE REPEAT", softwareRepeatEnabled, Color.parseColor("#39B9E8")) {
                setSoftwareRepeat(!softwareRepeatEnabled)
            }
        )
        modeButtons.forEach { modes.addView(it, LinearLayout.LayoutParams(0, dp(42), 1f).apply {
            leftMargin = dp(3); rightMargin = dp(3)
        }) }
        panel.addView(modes)

        val harmonic = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        harmonic.addView(controlButton("SCALE ${if (softwareScaleEnabled) "ON" else "OFF"}", softwareScaleEnabled, Color.parseColor("#A78BFA")) {
            softwareScaleEnabled = !softwareScaleEnabled; savePerformanceControlSettings()
        }, LinearLayout.LayoutParams(0, dp(42), 1f).apply { rightMargin = dp(3) })
        harmonic.addView(controlButton("CHORD ${if (softwareChordEnabled) "ON" else "OFF"}", softwareChordEnabled, Color.parseColor("#A78BFA")) {
            softwareChordEnabled = !softwareChordEnabled; savePerformanceControlSettings()
        }, LinearLayout.LayoutParams(0, dp(42), 1f).apply { leftMargin = dp(3) })
        panel.addView(harmonic)

        fun addSlider(title: String, initial: Int, maxValue: Int, suffix: String = "", minValue: Int = 0,
                      onChanged: (Int) -> Unit) {
            val line = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
            val value = label("$initial$suffix", 10, Color.WHITE, true)
            line.addView(label(title, 10, Color.WHITE, true), LinearLayout.LayoutParams(0, dp(24), 1f))
            line.addView(value)
            panel.addView(line, LinearLayout.LayoutParams(-1, dp(30)))
            val slider = SeekBar(this).apply {
                minHeight = dp(42)
                max = (maxValue - minValue).coerceAtLeast(1)
                progress = (initial - minValue).coerceIn(0, max)
                value.text = "${progress + minValue}$suffix"
                setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                    override fun onProgressChanged(bar: SeekBar?, progress: Int, fromUser: Boolean) {
                        value.text = "${progress + minValue}$suffix"
                        if (fromUser) onChanged(progress + minValue)
                    }
                    override fun onStartTrackingTouch(bar: SeekBar?) {}
                    override fun onStopTrackingTouch(bar: SeekBar?) {}
                })
            }
            panel.addView(slider, LinearLayout.LayoutParams(-1, dp(48)))
        }

        section("ARPEGIADOR E REPETIÇÃO", "Os parâmetros são salvos e compartilhados pelos dois modos.")
        addSlider("ANDAMENTO", performanceTempo, 240, " BPM", 30) {
            performanceTempo = it; performanceNextFrame = 0L; savePerformanceControlSettings(); applyDelayTime()
        }
        panel.addView(smkAction("TAP TEMPO", Color.parseColor("#39B9E8")).apply {
            setOnClickListener { tapTempo() }
        }, LinearLayout.LayoutParams(-1, dp(42)).apply { bottomMargin = dp(6) })
        addSlider("DURAÇÃO / GATE", performanceGate, 100, "%", 10) {
            performanceGate = it; savePerformanceControlSettings()
        }
        addSlider("SWING", performanceSwing, 70, "%", 0) {
            performanceSwing = it; savePerformanceControlSettings()
        }
        val rateChoices = arrayOf("1/4", "1/8", "1/16", "1/32")
        panel.addView(tile("DIVISÃO RÍTMICA · 1/${performanceRate}", 10).apply {
            setOnClickListener {
                AlertDialog.Builder(this@MainActivity).setTitle("DIVISÃO RÍTMICA")
                    .setSingleChoiceItems(rateChoices, rateChoices.indexOf("1/${performanceRate}")) { d, which ->
                        performanceRate = intArrayOf(4, 8, 16, 32)[which]
                        savePerformanceControlSettings(); d.dismiss(); dialog.dismiss(); showAdvancedPerformanceControls()
                    }.setNegativeButton("FECHAR", null).show()
            }
        }, LinearLayout.LayoutParams(-1, dp(38)).apply { topMargin = dp(4) })

        val arpModes = arrayOf("SUBIR", "DESCER", "SUBIR E DESCER", "ALEATÓRIO", "ORDEM DE TOQUE")
        panel.addView(tile("MODO ARP · ${arpModes[performanceArpMode]}", 10).apply {
            setOnClickListener {
                AlertDialog.Builder(this@MainActivity).setTitle("MODO DO ARPEGIADOR")
                    .setSingleChoiceItems(arpModes, performanceArpMode) { d, which ->
                        performanceArpMode = which; savePerformanceControlSettings()
                        d.dismiss(); dialog.dismiss(); showAdvancedPerformanceControls()
                    }.setNegativeButton("FECHAR", null).show()
            }
        }, LinearLayout.LayoutParams(-1, dp(38)).apply { topMargin = dp(4) })

        val latch = Switch(this).apply {
            text = "LATCH · continuar após soltar as teclas"
            setTextColor(Color.WHITE)
            textSize = 10f
            isChecked = softwareLatchEnabled
            setOnCheckedChangeListener { _, checked ->
                softwareLatchEnabled = checked
                if (!checked) {
                    synchronized(performanceHeldNotes) { performanceHeldNotes.clear() }
                    stopPerformanceTicker(releaseVoices = true)
                }
                savePerformanceControlSettings()
            }
        }
        panel.addView(latch, LinearLayout.LayoutParams(-1, dp(42)))

        section("SCALE E CHORD", "As notas são processadas antes de chegar ao sintetizador.")
        val noteNames = arrayOf("C", "C#", "D", "D#", "E", "F", "F#", "G", "G#", "A", "A#", "B")
        val scaleNames = arrayOf("MAIOR", "MENOR", "DÓRICA", "LÍDIA", "PENTATÔNICA MAIOR", "PENTATÔNICA MENOR")
        val chordNames = arrayOf("MAIOR", "MENOR", "DIMINUTO", "AUMENTADO", "SUS2", "SUS4")
        val extensionNames = arrayOf("TRÍADE", "7ª", "9ª", "11ª", "13ª")
        fun choiceButton(text: String, choices: Array<String>, initial: Int, apply: (Int) -> Unit) {
            panel.addView(tile(text, 10).apply {
                setOnClickListener {
                    AlertDialog.Builder(this@MainActivity).setTitle(text)
                        .setSingleChoiceItems(choices, initial) { d, which ->
                            apply(which); savePerformanceControlSettings()
                            d.dismiss(); dialog.dismiss(); showAdvancedPerformanceControls()
                        }.setNegativeButton("FECHAR", null).show()
                }
            }, LinearLayout.LayoutParams(-1, dp(38)).apply { topMargin = dp(4) })
        }
        choiceButton("TONALIDADE · ${noteNames[performanceScaleRoot]}", noteNames, performanceScaleRoot) {
            performanceScaleRoot = it
        }
        choiceButton("ESCALA · ${scaleNames[performanceScaleType]}", scaleNames, performanceScaleType) {
            performanceScaleType = it
        }
        choiceButton("ACORDE · ${chordNames[performanceChordQuality]}", chordNames, performanceChordQuality) {
            performanceChordQuality = it
        }
        choiceButton("EXTENSÃO · ${extensionNames[performanceChordExtension]}", extensionNames, performanceChordExtension) {
            performanceChordExtension = it
        }

        section("FX DO TIMBRE", "Filtro e saturação reais no áudio do sintetizador. Pads e bateria permanecem em barramento separado.")
        addSlider("CUTOFF · ABERTO ↔ FECHADO", (toneCutoff * 100).toInt(), 100) {
            setToneCutoff(it / 100f)
        }
        addSlider("DRIVE · SATURAÇÃO", (toneDrive * 100).toInt(), 100) {
            setToneDrive(it / 100f)
        }
        section("EQ · TIMBRE", "Centro = neutro. Ajuste cada faixa gradualmente.")
        addSlider("GRAVES", (toneEqLow * 18f - 9f).toInt(), 9, " dB", -9) {
            setToneEq(low = (it + 9) / 18f)
        }
        addSlider("MÉDIOS", (toneEqMid * 18f - 9f).toInt(), 9, " dB", -9) {
            setToneEq(mid = (it + 9) / 18f)
        }
        addSlider("AGUDOS", (toneEqHigh * 18f - 9f).toInt(), 9, " dB", -9) {
            setToneEq(high = (it + 9) / 18f)
        }
        addSlider("COMPRESSOR · MASTER", (masterCompressor * 100).toInt(), 100) {
            setMasterCompressor(it / 100f)
        }
        addSlider("CHORUS · MODULAÇÃO", (toneChorus * 100).toInt(), 100) {
            setToneChorus(it / 100f)
        }
        addSlider("REVERB", (reverbLevel * 100).toInt(), 100) {
            setReverbLevel(it / 100f); if (it > 0 && !reverbEnabled) setReverbEnabled(true)
        }
        addSlider("DELAY", (delayLevel * 100).toInt(), 100) {
            setDelayLevel(it / 100f); if (it > 0 && !delayEnabled) setDelayEnabled(true)
        }
        val delayDivisions = arrayOf("MANUAL", "1/4 · SEMÍNIMA", "1/8 · COLCHEIA",
            "1/8 PONTUADA", "1/16 · SEMICOLCHEIA", "1/4 PONTUADA")
        choiceButton("DELAY SYNC · " + delayDivisions[delaySyncMode], delayDivisions, delaySyncMode) {
            delaySyncMode = it
            savePerformanceControlSettings()
            applyDelayTime()
        }
        if (delaySyncMode == 0) {
            addSlider("TEMPO DO DELAY", delayManualMs, 1550, " ms", 20) {
                delayManualMs = it
                savePerformanceControlSettings()
                applyDelayTime()
            }
        }

        section("FADERS DO APP · MAPA DO SMK", "F1 Master · F2 Ambiente · F3 Reverb · F4 Delay. Vincule os controles físicos em Configurações → Controles físicos.")
        addSlider("FADER 1 · MASTER", (masterLevel / 1.5f * 100).toInt(), 100) {
            setMasterLevel(it / 100f * 1.5f)
        }
        addSlider("FADER 2 · CAMADA AMBIENTE", (padVolume * 100).toInt(), 100) {
            setPadVolume(it / 100f); if (it > 0 && !padEnabled) setPadEnabled(true)
        }
        addSlider("FADER 3 · REVERB", (reverbLevel * 100).toInt(), 100) {
            setReverbLevel(it / 100f); if (it > 0 && !reverbEnabled) setReverbEnabled(true)
        }
        addSlider("FADER 4 · DELAY", (delayLevel * 100).toInt(), 100) {
            setDelayLevel(it / 100f); if (it > 0 && !delayEnabled) setDelayEnabled(true)
        }

        val scroll = ScrollView(this).apply {
            isFillViewport = true
            isVerticalScrollBarEnabled = false
            addView(panel, android.view.ViewGroup.LayoutParams(-1, -2))
        }
        dialog = AlertDialog.Builder(this)
            .setTitle("KEYS WORSHIP · CENTRAL DE CONTROLES")
            .setView(scroll)
            .setPositiveButton("FECHAR", null)
            .create()
        dialog.show()
        dialog.window?.setLayout(
            (resources.displayMetrics.widthPixels * 0.84f).toInt(),
            (resources.displayMetrics.heightPixels * 0.86f).toInt()
        )
    }

    private fun showPerformanceControlCenter() {
        setMainScreen(3)
    }

    private fun label(text: String, sp: Int, color: Int, bold: Boolean) = TextView(this).apply {
        this.text = text
        textSize = (sp.toFloat() + if (sp <= 10) 1.1f else 0.4f).coerceAtMost(24f)
        setTextColor(color)
        includeFontPadding = false
        letterSpacing = if (bold) 0.012f else 0.002f
        typeface = if (bold) Typeface.create("sans-serif-medium", Typeface.NORMAL)
            else Typeface.create("sans-serif", Typeface.NORMAL)
        setLineSpacing(dp(1).toFloat(), 1.02f)
    }

    private fun tile(text: String, sp: Int) = TextView(this).apply {
        this.text = text
        textSize = (sp.toFloat() + if (sp <= 9) 1f else 0.3f).coerceAtMost(22f)
        setTextColor(Color.parseColor("#EAF0F8"))
        typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
        gravity = Gravity.CENTER
        includeFontPadding = false
        letterSpacing = 0.012f
        background = gradientSurface(
            Color.parseColor("#252A32"), Color.parseColor("#171B22"),
            Color.parseColor("#444C58"), 1, 10
        )
        isClickable = true
        isFocusable = true
        elevation = dp(1).toFloat()
        setPadding(dp(8), dp(7), dp(8), dp(7))
        foreground = android.graphics.drawable.RippleDrawable(
            android.content.res.ColorStateList.valueOf(0x35FFFFFF),
            null,
            GradientDrawable().apply { setColor(Color.WHITE); cornerRadius = dp(10).toFloat() }
        )
        setOnTouchListener { view, event ->
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> view.animate()
                    .scaleX(0.975f).scaleY(0.975f)
                    .setDuration(55L).start()
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> view.animate()
                    .scaleX(1f).scaleY(1f)
                    .setDuration(105L)
                    .setInterpolator(android.view.animation.OvershootInterpolator(1.25f))
                    .start()
            }
            false
        }
    }

    private fun toneLibraryKey(live: Boolean = liveProfile): String =
        if (live) "live_tones_json" else "home_tones_json"

    private fun loadUserTonePresets(live: Boolean) {
        userTonePresets.clear()
        val raw = userTonePreferences.getString(toneLibraryKey(live), "[]") ?: "[]"
        try {
            val array = JSONArray(raw)
            for (index in 0 until array.length()) {
                val item = array.optJSONObject(index) ?: continue
                val sf = item.optInt("sf", -1)
                val bank = item.optInt("bank", 0).coerceIn(0, 16383)
                val program = item.optInt("program", -1)
                if (sf !in 0 until MAX_SOUND_FONT_SLOTS || program !in 0..127) continue
                userTonePresets.add(
                    UserTonePreset(
                        name = item.optString("name", "Timbre ${index + 1}").take(28),
                        sourcePreset = item.optInt("sourcePreset", selectedPreset)
                            .coerceIn(0, Presets.list.lastIndex),
                        soundFont = sf,
                        bank = bank,
                        program = program,
                        master = item.optDouble("master", 0.55).toFloat().coerceIn(0f, 1.5f),
                        reverb = item.optDouble("reverb", 0.24).toFloat().coerceIn(0f, 1f),
                        delay = item.optDouble("delay", 0.08).toFloat().coerceIn(0f, 1f),
                        reverbEnabled = item.optBoolean("reverbEnabled", true),
                        delayEnabled = item.optBoolean("delayEnabled", true),
                        padEnabled = item.optBoolean("padEnabled", false),
                        padVolume = item.optDouble("padVolume", 0.45).toFloat().coerceIn(0f, 1f),
                        selectedDrumKit = item.optInt("selectedDrumKit", 0).coerceIn(0, drumKits.lastIndex),
                        selectedPadPackName = item.optString("selectedPadPackName", "WORSHIP GERAL").take(36),
                        drumLevel = item.optDouble("drumLevel", 1.0).toFloat().coerceIn(0f, 1f),
                        drumMode = item.optBoolean("drumMode", false),
                        velocityCurve = item.optInt("velocityCurve", 0).coerceIn(0, 2),
                        transpose = item.optInt("transpose", 0).coerceIn(-12, 12),
                        padReverb = item.optDouble("padReverb", 0.0).toFloat().coerceIn(0f, 1f),
                        padDelay = item.optDouble("padDelay", 0.0).toFloat().coerceIn(0f, 1f),
                        padReverbEnabled = item.optBoolean("padReverbEnabled", false),
                        padDelayEnabled = item.optBoolean("padDelayEnabled", false),
                        performanceArpEnabled = item.optBoolean("performanceArpEnabled", false),
                        performanceRepeatEnabled = item.optBoolean("performanceRepeatEnabled", false),
                        performanceScaleEnabled = item.optBoolean("performanceScaleEnabled", false),
                        performanceChordEnabled = item.optBoolean("performanceChordEnabled", false),
                        performanceLatchEnabled = item.optBoolean("performanceLatchEnabled", false),
                        performanceTempo = item.optInt("performanceTempo", 120).coerceIn(30, 240),
                        performanceGate = item.optInt("performanceGate", 62).coerceIn(10, 100),
                        performanceSwing = item.optInt("performanceSwing", 0).coerceIn(0, 70),
                        performanceRate = item.optInt("performanceRate", 8).let { if (it in setOf(4, 8, 16, 32)) it else 8 },
                        performanceArpMode = item.optInt("performanceArpMode", 0).coerceIn(0, 4),
                        performanceScaleRoot = item.optInt("performanceScaleRoot", 0).coerceIn(0, 11),
                        performanceScaleType = item.optInt("performanceScaleType", 0).coerceIn(0, 5),
                        performanceChordQuality = item.optInt("performanceChordQuality", 0).coerceIn(0, 5),
                        performanceChordExtension = item.optInt("performanceChordExtension", 0).coerceIn(0, 4),
                        toneCutoff = item.optDouble("toneCutoff", 1.0).toFloat().coerceIn(0f, 1f),
                        toneDrive = item.optDouble("toneDrive", 0.0).toFloat().coerceIn(0f, 1f),
                        toneEqLow = item.optDouble("toneEqLow", 0.5).toFloat().coerceIn(0f, 1f),
                        toneEqMid = item.optDouble("toneEqMid", 0.5).toFloat().coerceIn(0f, 1f),
                        toneEqHigh = item.optDouble("toneEqHigh", 0.5).toFloat().coerceIn(0f, 1f),
                        masterCompressor = item.optDouble("masterCompressor", 0.0).toFloat().coerceIn(0f, 1f),
                        toneChorus = item.optDouble("toneChorus", 0.0).toFloat().coerceIn(0f, 1f),
                        delaySyncMode = item.optInt("delaySyncMode", 0).coerceIn(0, 5),
                        delayManualMs = item.optInt("delayManualMs", 340).coerceIn(20, 1550)
                    )
                )
            }
        } catch (_: Exception) {
            userTonePresets.clear()
            Toast.makeText(this, "A biblioteca de timbres precisou ser reiniciada", Toast.LENGTH_LONG).show()
        }
    }

    private fun persistUserTonePresets() {
        val array = JSONArray()
        userTonePresets.forEach { preset ->
            array.put(
                JSONObject()
                    .put("name", preset.name)
                    .put("sourcePreset", preset.sourcePreset)
                    .put("sf", preset.soundFont)
                    .put("bank", preset.bank)
                    .put("program", preset.program)
                    .put("master", preset.master.toDouble())
                    .put("reverb", preset.reverb.toDouble())
                    .put("delay", preset.delay.toDouble())
                    .put("reverbEnabled", preset.reverbEnabled)
                    .put("delayEnabled", preset.delayEnabled)
                    .put("padEnabled", preset.padEnabled)
                    .put("padVolume", preset.padVolume.toDouble())
                    .put("selectedDrumKit", preset.selectedDrumKit)
                    .put("selectedPadPackName", preset.selectedPadPackName)
                    .put("drumLevel", preset.drumLevel.toDouble())
                    .put("drumMode", preset.drumMode)
                    .put("velocityCurve", preset.velocityCurve)
                    .put("transpose", preset.transpose)
                    .put("padReverb", preset.padReverb.toDouble())
                    .put("padDelay", preset.padDelay.toDouble())
                    .put("padReverbEnabled", preset.padReverbEnabled)
                    .put("padDelayEnabled", preset.padDelayEnabled)
                    .put("performanceArpEnabled", preset.performanceArpEnabled)
                    .put("performanceRepeatEnabled", preset.performanceRepeatEnabled)
                    .put("performanceScaleEnabled", preset.performanceScaleEnabled)
                    .put("performanceChordEnabled", preset.performanceChordEnabled)
                    .put("performanceLatchEnabled", preset.performanceLatchEnabled)
                    .put("performanceTempo", preset.performanceTempo)
                    .put("performanceGate", preset.performanceGate)
                    .put("performanceSwing", preset.performanceSwing)
                    .put("performanceRate", preset.performanceRate)
                    .put("performanceArpMode", preset.performanceArpMode)
                    .put("performanceScaleRoot", preset.performanceScaleRoot)
                    .put("performanceScaleType", preset.performanceScaleType)
                    .put("performanceChordQuality", preset.performanceChordQuality)
                    .put("performanceChordExtension", preset.performanceChordExtension)
                    .put("toneCutoff", preset.toneCutoff.toDouble())
                    .put("toneDrive", preset.toneDrive.toDouble())
                    .put("toneEqLow", preset.toneEqLow.toDouble())
                    .put("toneEqMid", preset.toneEqMid.toDouble())
                    .put("toneEqHigh", preset.toneEqHigh.toDouble())
                    .put("masterCompressor", preset.masterCompressor.toDouble())
                    .put("toneChorus", preset.toneChorus.toDouble())
                    .put("delaySyncMode", preset.delaySyncMode)
                    .put("delayManualMs", preset.delayManualMs)
            )
        }
        userTonePreferences.edit().putString(toneLibraryKey(), array.toString()).apply()
    }

    private fun applyActiveTone() {
        if (!ready) return
        if (activeToneSf !in 0 until MAX_SOUND_FONT_SLOTS || activeToneProgram !in 0..127) {
            val fallback = Presets.list[selectedPreset.coerceIn(0, Presets.list.lastIndex)]
            activeToneName = fallback.name
            activeToneSf = fallback.sf
            activeToneBank = 0
            activeToneProgram = fallback.prog
            activeToneCustom = false
        }
        NativeSynth.programBank(activeToneSf, activeToneBank, activeToneProgram)
    }

    private fun persistSoundFontPacks() {
        val array = JSONArray()
        soundFontPacks.sortedBy { it.slot }.forEach { pack ->
            array.put(
                JSONObject()
                    .put("name", pack.name)
                    .put("path", pack.path)
            )
        }
        soundFontLibraryPreferences.edit()
            .putString("packs", array.toString())
            .apply()
    }

    // Chamado fora da UI depois que o sintetizador base já iniciou.
    // Os packs são carregados na mesma ordem em que foram importados para
    // manter os slots usados pelos timbres salvos.
    private fun restoreSavedSoundFontsNative(): List<SoundFontPack> {
        val restored = mutableListOf<SoundFontPack>()
        val raw = soundFontLibraryPreferences.getString("packs", "[]") ?: "[]"
        try {
            val array = JSONArray(raw)
            val maxPacks = MAX_SOUND_FONT_SLOTS - 2
            for (index in 0 until minOf(array.length(), maxPacks)) {
                val item = array.optJSONObject(index) ?: break
                val path = item.optString("path", "")
                val name = item.optString("name", "SoundFont ${index + 1}")
                val file = File(path)
                if (!file.isFile || file.length() <= 0L) break
                val slot = NativeSynth.loadExtraSoundFont(file.absolutePath)
                if (slot < 2) break
                restored.add(SoundFontPack(slot, name, file.absolutePath))
            }
        } catch (_: Exception) {
            // A biblioteca base continua funcionando mesmo se um pack adicional falhar.
        }
        return restored
    }

    private fun detectSoundFontBrand(name: String): String {
        val normalized = name.uppercase(Locale.ROOT)
        return when {
            "YAMAHA" in normalized || "MOTIF" in normalized || "MONTAGE" in normalized || "CP80" in normalized -> "YAMAHA"
            "ROLAND" in normalized || "FANTOM" in normalized || "JUNO" in normalized || "JUPITER" in normalized -> "ROLAND"
            "KORG" in normalized || "KRONOS" in normalized || "NAUTILUS" in normalized || "TRITON" in normalized -> "KORG"
            "NORD" in normalized || "CLAVIA" in normalized -> "NORD"
            "MOOG" in normalized -> "MOOG"
            "KAWAI" in normalized -> "KAWAI"
            else -> "OUTRAS"
        }
    }

    private fun showSoundFontManager() {
        val brandOrder = listOf("YAMAHA", "ROLAND", "KORG", "NORD", "MOOG", "KAWAI", "OUTRAS")
        val counts = soundFontPacks.groupingBy { detectSoundFontBrand(it.name) }.eachCount()
        lateinit var dialog: AlertDialog
        val body = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(13), dp(10), dp(13), dp(12))
        }
        val hero = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = gradientSurface(
                Color.parseColor("#17334A"), Color.parseColor("#142333"),
                Color.parseColor("#3D7898"), 1, 14
            )
            setPadding(dp(13), dp(12), dp(13), dp(12))
        }
        hero.addView(label("CENTRAL DE INSTRUMENTOS", 8, Color.parseColor("#77DEF4"), true))
        hero.addView(label("Biblioteca de Teclados", 17, Color.WHITE, true).apply {
            setPadding(0, dp(4), 0, dp(3))
        })
        hero.addView(label(
            "Acesse os bancos internos e os SoundFonts que você importou.",
            9, Color.parseColor("#B4C5D5"), false
        ))
        body.addView(hero, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(10) })

        body.addView(tile("＋  IMPORTAR SOUNDFONT  ·  SF2 / SF3", 11).apply {
            background = rounded(Color.parseColor("#174A3A"), Color.parseColor("#48B98B"), 1, 11)
            minHeight = dp(48)
            setTextColor(Color.WHITE)
            setOnClickListener { dialog.dismiss(); requestSoundFontImport() }
        }, LinearLayout.LayoutParams(-1, dp(48)).apply { bottomMargin = dp(10) })

        fun section(title: String, subtitle: String? = null) {
            body.addView(label(title, 9, Color.parseColor("#65D2EE"), true).apply {
                setPadding(dp(2), dp(4), 0, dp(4))
            })
            if (subtitle != null) body.addView(label(subtitle, 8, Color.parseColor("#91A4B8"), false).apply {
                setPadding(dp(2), 0, 0, dp(6))
            })
        }
        fun packCard(glyph: String, title: String, subtitle: String, status: String, tint: Int, open: () -> Unit) {
            val card = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                background = gradientSurface(
                    Color.parseColor("#1D2B3B"), Color.parseColor("#162231"),
                    Color.parseColor("#354A60"), 1, 12
                )
                setPadding(dp(10), dp(9), dp(10), dp(9))
                isClickable = true
                isFocusable = true
                setOnClickListener { dialog.dismiss(); open() }
            }
            card.addView(label(glyph, 23, tint, true).apply {
                gravity = Gravity.CENTER
                background = rounded(Color.parseColor("#293C50"), Color.parseColor("#405A70"), 1, 10)
            }, LinearLayout.LayoutParams(dp(44), dp(44)).apply { rightMargin = dp(10) })
            val texts = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
            texts.addView(label(title, 11, Color.WHITE, true))
            texts.addView(label(subtitle, 8, Color.parseColor("#9EAFBF"), false).apply {
                setPadding(0, dp(3), 0, 0)
            })
            texts.addView(label(status, 8, tint, true).apply { setPadding(0, dp(4), 0, 0) })
            card.addView(texts, LinearLayout.LayoutParams(0, -2, 1f))
            card.addView(label("›", 22, Color.parseColor("#8197AB"), true))
            body.addView(card, LinearLayout.LayoutParams(-1, dp(66)).apply { bottomMargin = dp(6) })
        }

        section("BANCOS INCLUÍDOS NO APLICATIVO")
        packCard("♫", "GeneralUser GS", "Banco completo de instrumentos", "INCLUÍDO · PRONTO PARA USAR",
            Color.parseColor("#62D5F0")) {
            showSoundFontFamilyPicker(SoundFontPack(0, "GENERALUSER GS", gmSoundFontPath))
        }
        packCard("♬", "Kawai Stereo Grand", "Piano sampleado", "INCLUÍDO · PIANO",
            Color.parseColor("#C3A0FF")) {
            showSoundFontFamilyPicker(SoundFontPack(1, "KAWAI STEREO GRAND", kawaiSoundFontPath))
        }

        section("PACKS IMPORTADOS", soundFontPacks.size.toString() + " banco(s) instalado(s)")
        packCard("▤", "Todos os packs", "Visualize e abra seus bancos importados",
            soundFontPacks.size.toString() + " PACK(S)", Color.parseColor("#78DDB0")) {
            showSoundFontBrandPacks("TODOS")
        }

        section("FABRICANTES / CATEGORIAS")
        for (chunk in brandOrder.chunked(2)) {
            val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
            chunk.forEach { brand ->
                val count = counts[brand] ?: 0
                val card = LinearLayout(this).apply {
                    orientation = LinearLayout.VERTICAL
                    background = rounded(Color.parseColor("#1B2938"), Color.parseColor("#35495D"), 1, 11)
                    setPadding(dp(10), dp(8), dp(8), dp(8))
                    isClickable = true
                    isFocusable = true
                    setOnClickListener { dialog.dismiss(); showSoundFontBrandPacks(brand) }
                }
                card.addView(label("♫", 18, Color.parseColor("#76CFE9"), true))
                card.addView(label(brand, 9, Color.WHITE, true).apply { setPadding(0, dp(3), 0, 0) })
                card.addView(label("$count pack(s)", 8, Color.parseColor("#9EAFBF"), false))
                row.addView(card, LinearLayout.LayoutParams(0, dp(76), 1f).apply {
                    setMargins(dp(3), dp(3), dp(3), dp(3))
                })
            }
            if (chunk.size == 1) row.addView(View(this), LinearLayout.LayoutParams(0, dp(76), 1f))
            body.addView(row, LinearLayout.LayoutParams(-1, dp(82)))
        }

        body.addView(label(
            "Os nomes de fabricantes identificam a categoria do arquivo importado; não significam que seja um pack oficial.",
            8, Color.parseColor("#91A4B8"), false
        ).apply { setPadding(dp(3), dp(8), dp(3), 0) })

        val scroll = ScrollView(this).apply {
            isFillViewport = true
            isVerticalScrollBarEnabled = false
            addView(body, android.view.ViewGroup.LayoutParams(-1, -2))
        }
        dialog = AlertDialog.Builder(this)
            .setTitle("BIBLIOTECA DE TECLADOS")
            .setView(scroll)
            .setNeutralButton("COMO FUNCIONA") { _, _ ->
                AlertDialog.Builder(this)
                    .setTitle("SONS E PACKS")
                    .setMessage(
                        "O GeneralUser GS e o Kawai Stereo Grand são bancos internos com áudio sampleado. " +
                        "Packs de outros teclados aparecem aqui quando você importa um arquivo SF2 ou SF3 compatível e autorizado. " +
                        "O nome do fabricante identifica o arquivo importado; não significa que seja um pack oficial. " +
                        "O app não redistribui ROMs ou samples proprietários de teclados comerciais."
                    )
                    .setPositiveButton("ENTENDI", null)
                    .show()
            }
            .setNegativeButton("FECHAR", null)
            .create()
        dialog.show()
        dialog.window?.setLayout(
            (resources.displayMetrics.widthPixels * 0.90f).toInt(),
            (resources.displayMetrics.heightPixels * 0.86f).toInt()
        )
    }

        private fun showSoundFontBrandPacks(brand: String) {
        val packs = soundFontPacks.sortedBy { it.slot }.filter {
            brand == "TODOS" || detectSoundFontBrand(it.name) == brand
        }
        lateinit var dialog: AlertDialog
        val body = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(13), dp(10), dp(13), dp(12))
        }
        body.addView(label(
            if (brand == "TODOS") "SEUS BANCOS IMPORTADOS"
            else "CATEGORIA · " + brand,
            9, Color.parseColor("#6BD4EF"), true
        ))
        body.addView(label(
            packs.size.toString() + " pack(s) disponível(is). Toque em um cartão para abrir os instrumentos.",
            9, Color.parseColor("#A6B7C8"), false
        ).apply { setPadding(0, dp(4), 0, dp(10)) })

        if (packs.isEmpty()) {
            val empty = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER
                background = rounded(Color.parseColor("#1B2938"), Color.parseColor("#354B60"), 1, 13)
                setPadding(dp(14), dp(18), dp(14), dp(18))
            }
            empty.addView(label("♫", 30, Color.parseColor("#79CDE8"), true))
            empty.addView(label("Nenhum pack nesta categoria", 12, Color.WHITE, true).apply {
                setPadding(0, dp(7), 0, dp(4))
            })
            empty.addView(label("Importe um banco SF2 ou SF3 para ele aparecer aqui.", 9,
                Color.parseColor("#9EAFBF"), false))
            body.addView(empty, LinearLayout.LayoutParams(-1, dp(136)).apply { bottomMargin = dp(9) })
        } else {
            packs.forEach { pack ->
                val card = LinearLayout(this).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER_VERTICAL
                    background = gradientSurface(
                        Color.parseColor("#1D2B3B"), Color.parseColor("#162231"),
                        Color.parseColor("#354A60"), 1, 12
                    )
                    setPadding(dp(10), dp(9), dp(10), dp(9))
                    isClickable = true
                    isFocusable = true
                    setOnClickListener { dialog.dismiss(); showSoundFontFamilyPicker(pack) }
                }
                card.addView(label("♫", 23, Color.parseColor("#75D3EE"), true).apply {
                    gravity = Gravity.CENTER
                    background = rounded(Color.parseColor("#293C50"), Color.parseColor("#405A70"), 1, 10)
                }, LinearLayout.LayoutParams(dp(44), dp(44)).apply { rightMargin = dp(10) })
                val texts = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
                texts.addView(label(pack.name, 11, Color.WHITE, true))
                texts.addView(label("PACK " + (pack.slot - 1) + " · SOUNDFONT CARREGADO", 8,
                    Color.parseColor("#9EAFBF"), false).apply { setPadding(0, dp(3), 0, 0) })
                card.addView(texts, LinearLayout.LayoutParams(0, -2, 1f))
                card.addView(label("›", 22, Color.parseColor("#8197AB"), true))
                body.addView(card, LinearLayout.LayoutParams(-1, dp(62)).apply { bottomMargin = dp(6) })
            }
        }

        body.addView(tile("＋  IMPORTAR OUTRO SOUNDFONT", 10).apply {
            background = rounded(Color.parseColor("#174A3A"), Color.parseColor("#48B98B"), 1, 10)
            minHeight = dp(43)
            setOnClickListener { dialog.dismiss(); requestSoundFontImport() }
        }, LinearLayout.LayoutParams(-1, dp(43)).apply { topMargin = dp(5) })

        dialog = AlertDialog.Builder(this)
            .setTitle(if (brand == "TODOS") "PACKS IMPORTADOS" else brand)
            .setView(ScrollView(this).apply {
                isVerticalScrollBarEnabled = false
                addView(body, android.view.ViewGroup.LayoutParams(-1, -2))
            })
            .setNegativeButton("VOLTAR") { _, _ -> showSoundFontManager() }
            .setNeutralButton("FECHAR", null)
            .create()
        dialog.show()
        dialog.window?.setLayout(
            (resources.displayMetrics.widthPixels * 0.88f).toInt(),
            (resources.displayMetrics.heightPixels * 0.78f).toInt()
        )
    }

        @Suppress("DEPRECATION")
    private fun requestSoundFontImport() {
        if (soundFontPacks.size >= MAX_SOUND_FONT_SLOTS - 2) {
            Toast.makeText(this, "A biblioteca já tem o limite de oito packs extras.", Toast.LENGTH_LONG).show()
            return
        }
        val intent = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
            type = "*/*"
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        try {
            startActivityForResult(intent, REQUEST_SOUNDFONT_IMPORT)
        } catch (_: Exception) {
            Toast.makeText(this, "Não foi possível abrir o seletor de arquivos.", Toast.LENGTH_LONG).show()
        }
    }

    private fun importSoundFont(uri: Uri) {
        if (soundFontPacks.size >= MAX_SOUND_FONT_SLOTS - 2) {
            Toast.makeText(this, "A biblioteca já tem o limite de oito packs extras.", Toast.LENGTH_LONG).show()
            return
        }
        Toast.makeText(
            this,
            "Importando SoundFont. Evite tocar enquanto o pack é carregado.",
            Toast.LENGTH_LONG
        ).show()

        Thread {
            var copiedFile: File? = null
            var failure: String? = null
            var pack: SoundFontPack? = null
            try {
                val displayName = queryAudioDisplayName(uri)
                val extension = displayName.substringAfterLast('.', "").lowercase(Locale.US)
                if (extension != "sf2" && extension != "sf3") {
                    throw IllegalArgumentException("Escolha um arquivo .SF2 ou .SF3.")
                }
                val folder = File(filesDir, "soundfonts")
                if (!folder.exists() && !folder.mkdirs()) {
                    throw IllegalStateException("Não foi possível criar a biblioteca de timbres.")
                }
                val safeName = displayName
                    .substringBeforeLast('.')
                    .replace(Regex("[^A-Za-z0-9À-ÿ _-]"), "")
                    .trim()
                    .take(36)
                    .ifBlank { "SoundFont" }
                copiedFile = File(folder, "${System.currentTimeMillis()}_${safeName}.$extension")

                contentResolver.openInputStream(uri)?.use { input ->
                    copiedFile!!.outputStream().buffered().use { output ->
                        val buffer = ByteArray(64 * 1024)
                        var total = 0L
                        while (true) {
                            val count = input.read(buffer)
                            if (count < 0) break
                            total += count
                            if (total > 180L * 1024L * 1024L) {
                                throw IllegalArgumentException("SoundFont maior que 180 MB.")
                            }
                            output.write(buffer, 0, count)
                        }
                    }
                } ?: throw IllegalStateException("Não foi possível ler o arquivo.")
                if (copiedFile!!.length() <= 0L) {
                    throw IllegalArgumentException("O arquivo está vazio.")
                }

                val slot = NativeSynth.loadExtraSoundFont(copiedFile!!.absolutePath)
                if (slot !in 2 until MAX_SOUND_FONT_SLOTS) {
                    throw IllegalArgumentException(
                        "O arquivo não é um SoundFont compatível ou não há slot disponível."
                    )
                }
                pack = SoundFontPack(slot, safeName, copiedFile!!.absolutePath)
            } catch (error: Exception) {
                failure = error.message ?: "Falha ao importar SoundFont."
            } catch (_: OutOfMemoryError) {
                failure = "Memória insuficiente para carregar esse SoundFont."
            }

            val loadedPack = pack
            val copied = copiedFile
            val problem = failure
            ui.post {
                if (problem != null || loadedPack == null) {
                    copied?.delete()
                    Toast.makeText(
                        this,
                        problem ?: "Não foi possível carregar o SoundFont.",
                        Toast.LENGTH_LONG
                    ).show()
                    return@post
                }
                soundFontPacks.removeAll { it.slot == loadedPack.slot }
                soundFontPacks.add(loadedPack)
                soundFontPacks.sortBy { it.slot }
                persistSoundFontPacks()
                status("SoundFont ${loadedPack.name} carregado", true)
                Toast.makeText(this, "${loadedPack.name} adicionado à biblioteca.", Toast.LENGTH_LONG).show()
                showSoundFontFamilyPicker(loadedPack)
            }
        }.start()
    }

    private fun gmProgramsForFamily(family: GmFamily): List<Int> =
        if (family.name == "JAZZ") {
            listOf(
                0, 1, 2, 4, 5, 16, 17, 18, 19, 24, 26, 27,
                32, 33, 34, 35, 36, 40, 41, 42, 48, 56, 57, 58,
                60, 61, 65, 66, 67, 68, 80, 81, 88, 89, 90, 91
            )
        } else {
            family.programs.toList()
        }

    private fun gmDisplayName(program: Int): String = when (program) {
        32 -> "Baixo acústico"
        33 -> "Baixo elétrico · Finger"
        34 -> "Baixo elétrico · Pick"
        35 -> "Baixo fretless"
        36 -> "Slap bass 1"
        37 -> "Slap bass 2"
        38 -> "Synth bass 1"
        39 -> "Synth bass 2"
        80 -> "Synth Lead · Square"
        81 -> "Synth Lead · Saw"
        82 -> "Synth Lead · Calliope"
        83 -> "Synth Lead · Chiff"
        84 -> "Synth Lead · Charang"
        85 -> "Synth Lead · Voice"
        86 -> "Synth Lead · Fifths"
        87 -> "Synth Lead · Bass + Lead"
        88 -> "Synth Pad · New Age"
        89 -> "Synth Pad · Warm"
        90 -> "Synth Pad · Polysynth"
        91 -> "Synth Pad · Choir"
        92 -> "Synth Pad · Bowed"
        93 -> "Synth Pad · Metallic"
        94 -> "Synth Pad · Halo"
        95 -> "Synth Pad · Sweep"
        96 -> "Synth FX · Rain"
        97 -> "Synth FX · Soundtrack"
        98 -> "Synth FX · Crystal"
        99 -> "Synth FX · Atmosphere"
        100 -> "Synth FX · Brightness"
        101 -> "Synth FX · Goblins"
        102 -> "Synth FX · Echoes"
        103 -> "Synth FX · Sci-fi"
        else -> gmInstrumentNames[program.coerceIn(0, 127)]
    }

    private fun showSoundFontProgramPicker(pack: SoundFontPack, family: GmFamily) {
        val programs = gmProgramsForFamily(family)
        val names = programs.map { program ->
            "${(program + 1).toString().padStart(3, '0')} · ${gmDisplayName(program)}"
        }.toTypedArray()
        AlertDialog.Builder(this)
            .setTitle("${pack.name} · ${family.name}")
            .setItems(names) { _, selected ->
                val program = programs.getOrNull(selected) ?: return@setItems
                applyImportedSoundFont(pack, program)
            }
            .setNegativeButton("FAMÍLIAS") { _, _ -> showSoundFontFamilyPicker(pack) }
            .show()
    }

    private fun applyImportedSoundFont(pack: SoundFontPack, program: Int) {
        val safeProgram = program.coerceIn(0, 127)
        applyImportedSoundFont(
            pack,
            SoundFontPreset(0, safeProgram, gmDisplayName(safeProgram))
        )
    }

    private fun applyImportedSoundFont(pack: SoundFontPack, preset: SoundFontPreset) {
        ensureMelodicMode()
        activeToneName = "${pack.name} · ${preset.name}"
        activeToneSf = pack.slot
        activeToneBank = preset.bank.coerceIn(0, 16383)
        activeToneProgram = preset.program.coerceIn(0, 127)
        activeToneCustom = pack.slot >= 2
        saveToneNavigationState()
        if (ready) NativeSynth.programBank(activeToneSf, activeToneBank, activeToneProgram)
        saveProfilePerformance()
        toneNameLabel?.text = activeToneName
        updateDrumLibraryHeader()
        renderGrid()
        Toast.makeText(this, "Timbre ${preset.name} carregado.", Toast.LENGTH_SHORT).show()
    }


    private fun exportToneLibrary() {
        persistUserTonePresets()
        val presets = JSONArray(userTonePreferences.getString(toneLibraryKey(), "[]") ?: "[]")
        val root = JSONObject()
            .put("format", "keys-worship-tone-library")
            .put("version", 1)
            .put("profile", if (liveProfile) "church" else "study")
            .put("presets", presets)
        val share = Intent(Intent.ACTION_SEND).apply {
            type = "application/json"
            putExtra(Intent.EXTRA_SUBJECT, "Keys Worship · Biblioteca de timbres")
            putExtra(Intent.EXTRA_TEXT, root.toString(2))
        }
        try { startActivity(Intent.createChooser(share, "Exportar biblioteca de timbres")) }
        catch (_: Exception) {
            Toast.makeText(this, "Não foi possível compartilhar a biblioteca", Toast.LENGTH_LONG).show()
        }
    }

    @Suppress("DEPRECATION")
    private fun requestToneLibraryImport() {
        val intent = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
            type = "application/json"
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        try { startActivityForResult(intent, 8807) }
        catch (_: Exception) {
            Toast.makeText(this, "Não foi possível abrir o arquivo da biblioteca", Toast.LENGTH_LONG).show()
        }
    }

    private fun importToneLibrary(uri: Uri) {
        Thread {
            var imported = JSONArray()
            var failure: String? = null
            try {
                val raw = contentResolver.openInputStream(uri)?.bufferedReader()?.use { it.readText() }
                    ?: throw IllegalStateException("Não foi possível ler o arquivo.")
                val root = JSONObject(raw)
                if (root.optString("format") != "keys-worship-tone-library" ||
                    root.optInt("version", -1) != 1) {
                    throw IllegalArgumentException("Arquivo de biblioteca Keys Worship incompatível.")
                }
                imported = root.optJSONArray("presets")
                    ?: throw IllegalArgumentException("O arquivo não contém timbres.")
                if (imported.length() == 0) throw IllegalArgumentException("O arquivo não contém timbres.")
            } catch (error: Exception) {
                failure = error.message ?: "Falha ao importar biblioteca."
            }
            val errorMessage = failure
            val incoming = imported
            runOnUiThread {
                if (errorMessage != null) {
                    Toast.makeText(this, errorMessage, Toast.LENGTH_LONG).show()
                } else {
                    val merged = JSONArray()
                    val byName = linkedMapOf<String, JSONObject>()
                    val current = try { JSONArray(userTonePreferences.getString(toneLibraryKey(), "[]") ?: "[]") }
                        catch (_: Exception) { JSONArray() }
                    fun addIfValid(item: JSONObject) {
                        val name = item.optString("name").trim().take(28)
                        val sf = item.optInt("sf", -1)
                        val program = item.optInt("program", -1)
                        val bank = item.optInt("bank", 0)
                        if (name.isNotBlank() && sf in 0 until MAX_SOUND_FONT_SLOTS &&
                            program in 0..127 && bank in 0..16383) byName[name.lowercase(Locale.ROOT)] = item
                    }
                    for (i in 0 until current.length()) current.optJSONObject(i)?.let(::addIfValid)
                    for (i in 0 until incoming.length()) incoming.optJSONObject(i)?.let(::addIfValid)
                    byName.values.take(MAX_USER_TONE_PRESETS).forEach { merged.put(it) }
                    userTonePreferences.edit().putString(toneLibraryKey(), merged.toString()).apply()
                    loadUserTonePresets(liveProfile)
                    Toast.makeText(
                        this,
                        userTonePresets.size.toString() + " timbres disponíveis. Feche e reabra a biblioteca. SoundFonts extras precisam estar nos mesmos slots.",
                        Toast.LENGTH_LONG
                    ).show()
                }
            }
        }.start()
    }

    private fun showTonePresetManager() {
        lateinit var dialog: AlertDialog
        val panel = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(14), dp(10), dp(14), dp(12))
        }
        panel.addView(
            label(
                "Salve seu timbre atual com volume e efeitos. Toque para carregar; segure um item para renomear ou excluir.",
                11, muted, false
            ).apply { setPadding(dp(2), 0, dp(2), dp(10)) }
        )

        val items = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        val visibleTonePresets = userTonePresets.withIndex()
            .filterNot { it.value.name.startsWith("SETLIST ") }
        if (visibleTonePresets.isEmpty()) {
            items.addView(
                label(
                    "Ainda não há timbres salvos neste perfil.\nEscolha um timbre, ajuste os efeitos e toque em SALVAR TIMBRE ATUAL.",
                    12, Color.WHITE, false
                ).apply { setPadding(dp(8), dp(14), dp(8), dp(14)) }
            )
        } else {
            visibleTonePresets.forEachIndexed { visibleIndex, indexedPreset ->
                val index = indexedPreset.index
                val preset = indexedPreset.value
                val row = LinearLayout(this).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER_VERTICAL
                    background = gradientSurface(
                        Color.parseColor("#1C2836"), Color.parseColor("#161F2B"),
                        Color.parseColor("#344B65"), 1, 12
                    )
                    setPadding(dp(10), dp(7), dp(10), dp(7))
                    isClickable = true
                    isFocusable = true
                    setOnClickListener {
                        applyUserTonePreset(preset)
                        dialog.dismiss()
                    }
                    setOnLongClickListener {
                        showUserToneActions(index)
                        true
                    }
                }
                row.addView(label("♫", 21, Color.parseColor("#71D4EE"), true).apply {
                    gravity = Gravity.CENTER
                    background = rounded(Color.parseColor("#293D51"), Color.parseColor("#405B73"), 1, 10)
                }, LinearLayout.LayoutParams(dp(42), dp(42)).apply { rightMargin = dp(10) })
                val presetInfo = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
                presetInfo.addView(label(preset.name, 10, Color.WHITE, true).apply { maxLines = 1 })
                presetInfo.addView(label(
                    "Programa ${preset.program + 1} · ${if (preset.reverbEnabled) "Reverb" else "Sem reverb"} · ${if (preset.delayEnabled) "Delay" else "Sem delay"}",
                    8, Color.parseColor("#9EAFBF"), false
                ).apply { setPadding(0, dp(3), 0, 0); maxLines = 1 })
                row.addView(presetInfo, LinearLayout.LayoutParams(0, -2, 1f))
                row.addView(label("›", 21, Color.parseColor("#8197AB"), true))
                items.addView(row, LinearLayout.LayoutParams(-1, dp(62)).apply {
                    bottomMargin = dp(6)
                })
            }
        }

        val listScroll = ScrollView(this).apply {
            isVerticalScrollBarEnabled = false
            addView(items)
        }
        panel.addView(listScroll, LinearLayout.LayoutParams(-1, dp(245)))

        val saveButton = tile("＋  SALVAR TIMBRE ATUAL", 11).apply {
            background = accentSurface(Color.parseColor("#27865D"), 12)
            minHeight = dp(46)
            setOnClickListener {
                dialog.dismiss()
                showSaveTonePresetDialog()
            }
        }
        panel.addView(saveButton, LinearLayout.LayoutParams(-1, dp(46)).apply {
            topMargin = dp(8)
        })
        val libraryBackup = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        libraryBackup.addView(smkAction("EXPORTAR", Color.parseColor("#39B9E8")).apply {
            setOnClickListener { exportToneLibrary() }
        }, LinearLayout.LayoutParams(0, dp(42), 1f).apply { rightMargin = dp(5) })
        libraryBackup.addView(smkAction("IMPORTAR", Color.parseColor("#A78BFA")).apply {
            setOnClickListener { requestToneLibraryImport() }
        }, LinearLayout.LayoutParams(0, dp(42), 1f))
        panel.addView(libraryBackup, LinearLayout.LayoutParams(-1, dp(42)).apply { topMargin = dp(6) })

        dialog = AlertDialog.Builder(this)
            .setTitle("MEUS TIMBRES · ${if (liveProfile) "IGREJA" else "ESTUDO"}")
            .setView(panel)
            .setNegativeButton("FECHAR", null)
            .create()
        dialog.show()
    }

    private fun showSaveTonePresetDialog() {
        if (activeToneSf !in 0 until MAX_SOUND_FONT_SLOTS || activeToneProgram !in 0..127) {
            Toast.makeText(this, "Selecione um timbre antes de salvar", Toast.LENGTH_SHORT).show()
            return
        }
        if (userTonePresets.size >= MAX_USER_TONE_PRESETS) {
            Toast.makeText(this, "Limite de \$MAX_USER_TONE_PRESETS timbres por perfil atingido", Toast.LENGTH_LONG).show()
            return
        }
        val field = EditText(this).apply {
            setSingleLine(true)
            hint = "Ex.: Piano suave com reverb"
            setText(activeToneName)
            setSelection(text.length)
            setPadding(dp(14), dp(10), dp(14), dp(10))
        }
        AlertDialog.Builder(this)
            .setTitle("SALVAR TIMBRE ATUAL")
            .setMessage("O timbre salva instrumento, mixer, kit e pack de pads, efeitos, resposta das teclas, ARP/Repeat, Scale/Chord e ajustes de timbre.")
            .setView(field)
            .setPositiveButton("SALVAR") { _, _ ->
                val name = field.text.toString().trim().take(28)
                if (name.isBlank()) {
                    Toast.makeText(this, "Digite um nome para o timbre", Toast.LENGTH_SHORT).show()
                    return@setPositiveButton
                }
                userTonePresets.add(
                    0,
                    UserTonePreset(
                        name = name,
                        sourcePreset = selectedPreset,
                        soundFont = activeToneSf,
                        bank = activeToneBank,
                        program = activeToneProgram,
                        master = masterLevel,
                        reverb = reverbLevel,
                        delay = delayLevel,
                        reverbEnabled = reverbEnabled,
                        delayEnabled = delayEnabled,
                        padEnabled = padEnabled,
                        padVolume = padVolume,
                        selectedDrumKit = selectedDrumKit,
                        selectedPadPackName = selectedPadPackName,
                        drumLevel = drumLevel,
                        drumMode = drumMode,
                        velocityCurve = velocityCurve,
                        transpose = transposeSemitones,
                        padReverb = padReverbLevel,
                        padDelay = padDelayLevel,
                        padReverbEnabled = padReverbEnabled,
                        padDelayEnabled = padDelayEnabled,
                        performanceArpEnabled = softwareArpEnabled,
                        performanceRepeatEnabled = softwareRepeatEnabled,
                        performanceScaleEnabled = softwareScaleEnabled,
                        performanceChordEnabled = softwareChordEnabled,
                        performanceLatchEnabled = softwareLatchEnabled,
                        performanceTempo = performanceTempo,
                        performanceGate = performanceGate,
                        performanceSwing = performanceSwing,
                        performanceRate = performanceRate,
                        performanceArpMode = performanceArpMode,
                        performanceScaleRoot = performanceScaleRoot,
                        performanceScaleType = performanceScaleType,
                        performanceChordQuality = performanceChordQuality,
                        performanceChordExtension = performanceChordExtension,
                        toneCutoff = toneCutoff,
                        toneDrive = toneDrive,
                        toneEqLow = toneEqLow,
                        toneEqMid = toneEqMid,
                        toneEqHigh = toneEqHigh,
                        masterCompressor = masterCompressor,
                        toneChorus = toneChorus,
                        delaySyncMode = delaySyncMode,
                        delayManualMs = delayManualMs
                    )
                )
                persistUserTonePresets()
                Toast.makeText(this, "Timbre \"\$name\" salvo neste perfil", Toast.LENGTH_SHORT).show()
                status("Timbre personalizado salvo · \$name", true)
            }
            .setNegativeButton("CANCELAR", null)
            .show()
    }

    private fun showUserToneActions(index: Int) {
        val preset = userTonePresets.getOrNull(index) ?: return
        AlertDialog.Builder(this)
            .setTitle(preset.name)
            .setItems(arrayOf("CARREGAR TIMBRE", "RENOMEAR", "EXCLUIR")) { _, action ->
                when (action) {
                    0 -> applyUserTonePreset(preset)
                    1 -> renameUserTonePreset(index)
                    2 -> confirmDeleteUserTonePreset(index)
                }
            }
            .setNegativeButton("CANCELAR", null)
            .show()
    }

    private fun renameUserTonePreset(index: Int) {
        val preset = userTonePresets.getOrNull(index) ?: return
        val field = EditText(this).apply {
            setSingleLine(true)
            setText(preset.name)
            setSelection(text.length)
            setPadding(dp(14), dp(10), dp(14), dp(10))
        }
        AlertDialog.Builder(this)
            .setTitle("RENOMEAR TIMBRE")
            .setView(field)
            .setPositiveButton("SALVAR") { _, _ ->
                val name = field.text.toString().trim().take(28)
                if (name.isBlank()) {
                    Toast.makeText(this, "O nome não pode ficar vazio", Toast.LENGTH_SHORT).show()
                    return@setPositiveButton
                }
                if (index in userTonePresets.indices) {
                    val oldName = userTonePresets[index].name
                    userTonePresets[index] = userTonePresets[index].copy(name = name)
                    stageSetlist.indices.forEach { setIndex ->
                        val entry = stageSetlist[setIndex]
                        if (entry.custom && entry.toneName == oldName)
                            stageSetlist[setIndex] = entry.copy(toneName = name)
                    }
                    persistUserTonePresets()
                    saveStageSetlist()
                    Toast.makeText(this, "Timbre renomeado", Toast.LENGTH_SHORT).show()
                }
            }
            .setNegativeButton("CANCELAR", null)
            .show()
    }

    private fun confirmDeleteUserTonePreset(index: Int) {
        val preset = userTonePresets.getOrNull(index) ?: return
        if (stageSetlist.any { it.custom && it.toneName == preset.name }) {
            Toast.makeText(this, "Este timbre está associado à setlist. Remova a música antes de excluir.", Toast.LENGTH_LONG).show()
            return
        }
        AlertDialog.Builder(this)
            .setTitle("EXCLUIR TIMBRE?")
            .setMessage("O timbre \"${preset.name}\" será removido da biblioteca deste perfil.")
            .setPositiveButton("EXCLUIR") { _, _ ->
                if (index in userTonePresets.indices) {
                    userTonePresets.removeAt(index)
                    persistUserTonePresets()
                    Toast.makeText(this, "Timbre excluído", Toast.LENGTH_SHORT).show()
                }
            }
            .setNegativeButton("CANCELAR", null)
            .show()
    }

    private fun applyUserTonePreset(preset: UserTonePreset) {
        ensureMelodicMode()
        if (!ready) {
            Toast.makeText(this, "O áudio ainda está carregando", Toast.LENGTH_SHORT).show()
            return
        }
        releasePhysicalMidiState()
        synthPianoKeyboard?.releaseAll()
        NativeSynth.panic()

        selectedPreset = preset.sourcePreset.coerceIn(0, Presets.list.lastIndex)
        activeToneName = preset.name
        activeToneSf = preset.soundFont
        activeToneBank = preset.bank.coerceIn(0, 16383)
        activeToneProgram = preset.program
        activeToneCustom = true
        NativeSynth.programBank(activeToneSf, activeToneBank, activeToneProgram)

        setMasterLevel(preset.master)
        setReverbLevel(preset.reverb)
        setDelayLevel(preset.delay)
        setReverbEnabled(preset.reverbEnabled)
        setDelayEnabled(preset.delayEnabled)
        setPadVolume(preset.padVolume)
        setPadEnabled(preset.padEnabled)
        if (selectedPadPackName != preset.selectedPadPackName) selectPadPack(preset.selectedPadPackName)
        selectedDrumKit = preset.selectedDrumKit.coerceIn(0, drumKits.lastIndex)
        setDrumVolume(preset.drumLevel)
        setMode(false, persistProfile = false)
        setPadReverbLevel(preset.padReverb)
        setPadDelayLevel(preset.padDelay)
        setPadReverbEnabled(preset.padReverbEnabled)
        setPadDelayEnabled(preset.padDelayEnabled)
        setVelocityCurve(preset.velocityCurve)
        transposeSemitones = preset.transpose.coerceIn(-12, 12)
        transposeValueLabel?.text = transposeSemitones.toString()
        softwareArpEnabled = preset.performanceArpEnabled
        softwareRepeatEnabled = preset.performanceRepeatEnabled && !softwareArpEnabled
        softwareScaleEnabled = preset.performanceScaleEnabled
        softwareChordEnabled = preset.performanceChordEnabled
        softwareLatchEnabled = preset.performanceLatchEnabled
        performanceTempo = preset.performanceTempo.coerceIn(30, 240)
        performanceGate = preset.performanceGate.coerceIn(10, 100)
        performanceSwing = preset.performanceSwing.coerceIn(0, 70)
        performanceRate = preset.performanceRate.let { if (it in setOf(4, 8, 16, 32)) it else 8 }
        performanceArpMode = preset.performanceArpMode.coerceIn(0, 4)
        performanceScaleRoot = preset.performanceScaleRoot.coerceIn(0, 11)
        performanceScaleType = preset.performanceScaleType.coerceIn(0, 5)
        performanceChordQuality = preset.performanceChordQuality.coerceIn(0, 5)
        performanceChordExtension = preset.performanceChordExtension.coerceIn(0, 4)
        toneCutoff = preset.toneCutoff.coerceIn(0f, 1f)
        toneDrive = preset.toneDrive.coerceIn(0f, 1f)
        toneEqLow = preset.toneEqLow.coerceIn(0f, 1f)
        toneEqMid = preset.toneEqMid.coerceIn(0f, 1f)
        toneEqHigh = preset.toneEqHigh.coerceIn(0f, 1f)
        masterCompressor = preset.masterCompressor.coerceIn(0f, 1f)
        toneChorus = preset.toneChorus.coerceIn(0f, 1f)
        delaySyncMode = preset.delaySyncMode.coerceIn(0, 5)
        delayManualMs = preset.delayManualMs.coerceIn(20, 1550)
        NativeSynth.setToneShaping(toneCutoff, toneDrive)
        NativeSynth.setToneEq(toneEqLow, toneEqMid, toneEqHigh)
        NativeSynth.setMasterCompressor(masterCompressor)
        NativeSynth.setChorus(toneChorus)
        NativeSynth.setDelayTimeMs(currentDelayTimeMs())
        armAllPhysicalControlsPickup()
        savePerformanceControlSettings()
        saveProfileEffects()
        saveProfilePerformance()
        updateDrumLibraryHeader()
        renderGrid()
        status("Timbre personalizado carregado · ${preset.name}", true)
        refreshStageScreen()
    }

    private fun diagnosticReport(): String {
        val manager = audioManager ?: (getSystemService(AUDIO_SERVICE) as AudioManager)
        val outputs = try {
            manager.getDevices(AudioManager.GET_DEVICES_OUTPUTS).joinToString("\n") {
                "• ${it.productName} · tipo ${it.type} · ID ${it.id}"
            }.ifBlank { "Nenhuma saída listada pelo Android" }
        } catch (error: Exception) {
            "Falha ao consultar saídas: ${error.message}"
        }
        val runtime = Runtime.getRuntime()
        val usedMb = (runtime.totalMemory() - runtime.freeMemory()) / (1024L * 1024L)
        val maxMb = runtime.maxMemory() / (1024L * 1024L)
        val track = tabletAudioTrack
        val trackPreferredRoute = track?.preferredDevice?.let {
            "${it.productName} (ID ${it.id})"
        } ?: "rota padrão do Android"
        val trackActualRoute = track?.routedDevice?.let {
            "${it.productName} (ID ${it.id})"
        } ?: "ainda não informada pelo Android"
        val eqLowDb = String.format(Locale.US, "%.1f", toneEqLow * 18f - 9f)
        val eqMidDb = String.format(Locale.US, "%.1f", toneEqMid * 18f - 9f)
        val eqHighDb = String.format(Locale.US, "%.1f", toneEqHigh * 18f - 9f)
        val delayModeLabel = if (delaySyncMode == 0) "manual" else "BPM sync"
        return listOf(
            "KEYS WORSHIP · RELATÓRIO DE DIAGNÓSTICO",
            "Data: ${SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.getDefault()).format(Date())}",
            "Aparelho: ${Build.MANUFACTURER} ${Build.MODEL}",
            "Android API: ${Build.VERSION.SDK_INT}",
            "Perfil: ${if (liveProfile) "Igreja · Ao Vivo" else "Casa · Estudo"}",
            "Motor: ${if (useAudioTrackBackend) "AudioTrack" else "AAudio"}",
            "Motor pronto: $ready",
            "Áudio: ${runCatching { NativeSynth.info() }.getOrElse { "indisponível: ${it.message}" }}",
            "Saída solicitada ID: $selectedOutputDeviceId",
            "Saída ativa AAudio ID: ${runCatching { NativeSynth.activeOutputDeviceId() }.getOrDefault(-1)}",
            "Saídas Android:\n$outputs",
            "AudioTrack rota solicitada: $trackPreferredRoute",
            "AudioTrack rota real: $trackActualRoute · ID $lastTabletActualRouteId",
            "AudioTrack tentativa de rota: $lastTabletRouteRequestStatus",
            "AudioTrack: estado=${track?.state ?: "não criado"} · playState=${track?.playState ?: "não criado"} · worker ativo=${tabletTrackThread?.isAlive == true}",
            "Foco de áudio: escala $audioFocusScale",
            "Performance: ARP=$softwareArpEnabled · Repeat=$softwareRepeatEnabled · Scale=$softwareScaleEnabled · Chord=$softwareChordEnabled",
            "Performance clock: thread ativa=${performanceClockThread?.isAlive == true} · notas seguradas=${synchronized(performanceHeldNotes) { performanceHeldNotes.size }} · vozes agendadas=${synchronized(performanceActiveNotes) { performanceActiveNotes.size }}",
            "Audio frame clock: ${if (ready) NativeSynth.audioFramePosition() else 0L} frames · ARP/Repeat agendados no motor nativo",
            "Performance settings: BPM=$performanceTempo · Gate=$performanceGate% · Swing=$performanceSwing% · divisão=1/$performanceRate",
            "Tone FX: EQ=$eqLowDb/$eqMidDb/$eqHighDb dB · Chorus=$toneChorus · Compressor=$masterCompressor",
            "Delay: modo=$delayModeLabel · tempo=" + currentDelayTimeMs() + " ms",
            "MIDI: $midiConnectionDetails",
            "RGB Private: porta=$midiLedPortLabel · inputPorts=$midiLedInputPortCount · outputPorts=$midiLedOutputPortCount",
            "RGB envio: mensagens=$midiLedSentMessages · últimos bytes=$midiLedLastBytes · erro=$midiLedLastError",
            "RGB teste: $midiLedLastTestStatus · fila=${midiLedQueue.size} · enviando=$midiLedSending · animação=$smkRgbAnimationRunning · modo=$smkRgbAnimationMode",
            "Memória: $usedMb MB usados / $maxMb MB máximo",
            "Recuperações AudioTrack: $audioTrackRecoveryAttempts",
            "Recuperações AAudio → AudioTrack: $audioBackendRecoveryAttempts",
            "Callbacks sem progresso: $backendStalledPolls",
            "Último diagnóstico: $lastAudioDiagnostics"
        ).joinToString("\n")
    }

    private fun showDiagnosticsDialog() {
        val report = diagnosticReport()
        val body = label(report, 11, Color.WHITE, false).apply {
            setPadding(dp(14), dp(10), dp(14), dp(10))
            setTextIsSelectable(true)
        }
        val scroll = ScrollView(this).apply {
            isVerticalScrollBarEnabled = true
            addView(body)
        }
        AlertDialog.Builder(this)
            .setTitle("CENTRAL DE DIAGNÓSTICO")
            .setView(scroll)
            .setPositiveButton("COPIAR RELATÓRIO") { _, _ ->
                val clipboard = getSystemService(CLIPBOARD_SERVICE) as android.content.ClipboardManager
                clipboard.setPrimaryClip(android.content.ClipData.newPlainText("Keys Worship diagnóstico", diagnosticReport()))
                Toast.makeText(this, "Relatório copiado. Você pode enviá-lo para análise.", Toast.LENGTH_LONG).show()
            }
            .setNegativeButton("FECHAR", null)
            .show()
    }

    private fun recoverAaudioIfNeeded(snapshot: String) {
        if (!ready || useAudioTrackBackend || activityDestroyed || recordingActive) return
        val callbacks = Regex("CB:(\\d+)")
            .find(snapshot)?.groupValues?.getOrNull(1)?.toLongOrNull() ?: 0L
        if (callbacks > lastBackendCallbackCount) {
            lastBackendCallbackCount = callbacks
            backendStalledPolls = 0
            audioBackendRecoveryAttempts = 0
            return
        }
        backendStalledPolls++
        // O callback também pode estar em recuperação interna no NDK. Só migra
        // depois de três verificações consecutivas sem progresso.
        if (backendStalledPolls < 3 || audioBackendRecoveryAttempts >= 1) return
        if (!audioBackendRecoveryBusy.compareAndSet(false, true)) return
        audioBackendRecoveryAttempts++
        try {
            val gm = gmSoundFontPath
            val kw = kawaiSoundFontPath
            if (gm.isBlank() || kw.isBlank()) {
                ui.post { if (!activityDestroyed) status("Não foi possível recuperar: SoundFonts indisponíveis", false) }
                return
            }
            ready = false
            NativeSynth.stop()
            val engineStarted = NativeSynth.start(gm, kw, -2)
            if (!engineStarted) {
                ui.post {
                    if (!activityDestroyed) {
                        ready = false
                        status("AAudio parou e o motor de compatibilidade não iniciou. Abra DIAGNÓSTICO.", false)
                    }
                }
                return
            }
            useAudioTrackBackend = true
            NativeSynth.setBursts(audioBufferMode)
            val outputStarted = startTabletAudioTrack()
            if (!outputStarted) {
                stopTabletAudioTrack()
                NativeSynth.stop()
                ui.post {
                    if (!activityDestroyed) {
                        ready = false
                        status("Falha ao migrar para AudioTrack. Consulte DIAGNÓSTICO.", false)
                    }
                }
                return
            }
            NativeSynth.gain(masterLevel * audioFocusScale)
            NativeSynth.setDrumVolume(drumLevel)
            NativeSynth.setPad(padEnabled, padVolume)
            NativeSynth.setEffects(reverbLevel, delayLevel, reverbEnabled, delayEnabled)
            NativeSynth.setPadEffects(padReverbLevel, padDelayLevel, padReverbEnabled, padDelayEnabled)
            if (drumMode) NativeSynth.drumKit(drumKits[selectedDrumKit].program)
            else applyActiveTone()
            ready = true
            lastBackendCallbackCount = audioCallbackCount()
            lastAudioTrackCallbackCount = lastBackendCallbackCount
            backendStalledPolls = 0
            audioTrackStalledPolls.set(0)
            restoreSavedPadSamples()
            ui.post {
                if (!activityDestroyed) status("Áudio recuperado automaticamente · AudioTrack ativado", true)
            }
        } catch (error: Exception) {
            ui.post {
                if (!activityDestroyed) status("Falha na recuperação automática: ${error.message}", false)
            }
        } finally {
            audioBackendRecoveryBusy.set(false)
        }
    }

    private fun recoverAudioTrackIfNeeded(snapshot: String) {
        if (!ready || !useAudioTrackBackend || activityDestroyed) return
        val track = tabletAudioTrack
        val workerAlive = tabletTrackThread?.isAlive == true
        val callbacks = Regex("CB:(\\d+)")
            .find(snapshot)?.groupValues?.getOrNull(1)?.toLongOrNull() ?: 0L
        val callbackAdvanced = callbacks > lastAudioTrackCallbackCount
        lastAudioTrackCallbackCount = callbacks
        val trackReady = track?.state == AudioTrack.STATE_INITIALIZED &&
            track.playState == AudioTrack.PLAYSTATE_PLAYING && workerAlive
        if (trackReady && callbackAdvanced) {
            audioTrackStalledPolls.set(0)
            audioTrackRecoveryAttempts = 0
            return
        }
        val stalled = audioTrackStalledPolls.incrementAndGet()
        if (stalled < 2 || audioTrackRecoveryAttempts >= 3) return
        if (!audioTrackRecoveryBusy.compareAndSet(false, true)) return
        val now = System.currentTimeMillis()
        if (now - lastAudioTrackRecoveryAt < 5000L) {
            audioTrackRecoveryBusy.set(false)
            return
        }
        lastAudioTrackRecoveryAt = now
        audioTrackRecoveryAttempts++
        try {
            stopTabletAudioTrack()
            val recovered = startTabletAudioTrack()
            if (recovered) {
                audioTrackStalledPolls.set(0)
                ui.post {
                    if (!activityDestroyed) status("Saída AudioTrack recuperada automaticamente", true)
                }
            } else {
                ui.post {
                    if (!activityDestroyed) status("Falha ao recuperar áudio. Abra DIAGNÓSTICO e copie o relatório.", false)
                }
            }
        } catch (error: Exception) {
            ui.post {
                if (!activityDestroyed) status("Erro na recuperação do áudio: ${error.message}", false)
            }
        } finally {
            audioTrackRecoveryBusy.set(false)
        }
    }

    private fun showHelpDialog(firstRun: Boolean) {
        val helpText = """
            1. CONECTAR E TOCAR
            Conecte seu teclado MIDI por USB/OTG. Se não tiver um teclado conectado, use o teclado virtual na parte inferior.

            2. ESCOLHER O SOM
            Toque em um quadrado de timbre. O som é gerado pelo aparelho; o teclado MIDI envia apenas as notas.

            3. SAÍDA DE ÁUDIO
            Comece em Automático · Android. Para fones, USB ou Bluetooth, conecte o dispositivo antes de abrir SAÍDA e escolha a rota reconhecida pelo sistema.

            4. AJUSTAR E SALVAR
            Abra EFEITOS para ajustar pad ambiente, reverb e delay. Em MEUS TIMBRES, salve a combinação atual, carregue, renomeie ou exclua presets.

            5. PADS E GRAVAÇÃO
            Entre em PADS / DRUMS e use EDITAR PADS para importar áudio, escolher sons, renomear e mudar cores. GRAVAR WAV salva o áudio do instrumento no aparelho.

            DICA DE COMPATIBILIDADE
            Se o áudio ficar mudo ou instável, abra SAÍDA e ative Compatibilidade SHARED. Ela pode melhorar a rota em alguns aparelhos, mas pode acrescentar um pouco de latência. Depois use TESTAR.
        """.trimIndent()
        val body = label(helpText, 12, Color.WHITE, false).apply {
            setPadding(dp(16), dp(10), dp(16), dp(10))
            setLineSpacing(dp(4).toFloat(), 1.0f)
        }
        val scroll = ScrollView(this).apply {
            isVerticalScrollBarEnabled = false
            addView(body)
        }
        val dialog = AlertDialog.Builder(this)
            .setTitle(if (firstRun) "BEM-VINDO AO KEYS WORSHIP" else "AJUDA RÁPIDA")
            .setView(scroll)
            .setPositiveButton("ENTENDI", null)
            .setNegativeButton(if (firstRun) "DEPOIS" else "FECHAR", null)
            .create()
        if (firstRun) {
            dialog.setOnDismissListener {
                getSharedPreferences("keys_worship_ui", MODE_PRIVATE)
                    .edit().putBoolean("first_run_guide_seen", true).apply()
            }
        }
        dialog.show()
    }

    private fun choose(i: Int) {
        ensureMelodicMode()
        // Troca segura de timbre: nenhuma nota antiga atravessa a mudança de programa.
        clearPerformanceState()
        releasePhysicalMidiState()
        synthPianoKeyboard?.releaseAll()
        if (ready) NativeSynth.panic()
        selectedPreset = i.coerceIn(0, Presets.list.lastIndex)
        val preset = Presets.list[selectedPreset]
        activeToneName = preset.name
        activeToneSf = preset.sf
        activeToneBank = 0
        activeToneProgram = preset.prog
        activeToneCustom = false
        if (ready) NativeSynth.programBank(activeToneSf, activeToneBank, activeToneProgram)
        saveProfilePerformance()
        toneNameLabel?.text = activeToneName
        updateDrumLibraryHeader()
        renderGrid()
        refreshStageScreen()
    }

    private fun markBurst(row: LinearLayout, selected: Int) {
        for (i in 0 until row.childCount) {
            (row.getChildAt(i) as? TextView)?.background =
                if (i == selected) accentSurface(Color.parseColor("#3D7BFF"), 12)
                else gradientSurface(
                    Color.parseColor("#273446"), Color.parseColor("#1B2634"),
                    Color.parseColor("#34465B"), 1, 12
                )
        }
    }

    private fun status(text: String, ok: Boolean) {
        if (::statusLabel.isInitialized) statusLabel.text = text
        physicalKeyboardStatusLabel?.let { view ->
            val smkAudioDetected = preferredKeyboardOutputId() != null
            view.text = when {
                openId >= 0 -> "$openName conectado · pronto para tocar"
                smkAudioDetected -> "SMK-37 detectado · aguardando conexão MIDI"
                else -> "Aguardando conexão USB / MIDI"
            }
            view.setTextColor(
                if (openId >= 0 || smkAudioDetected) Color.WHITE
                else Color.parseColor("#FFB86B")
            )
        }
        if (::dot.isInitialized) dot.background = GradientDrawable().apply {
            shape = GradientDrawable.OVAL
            setColor(if (ok) Color.parseColor("#3DDC84") else Color.parseColor("#FF5555"))
        }
    }

    private fun updateRecordButton() {
        if (!::recordButton.isInitialized) return
        recordButton.text = if (recordingActive) "■ STOP" else "● REC"
        recordButton.background = rounded(
            if (recordingActive) Color.parseColor("#702D36") else Color.parseColor("#173D35"),
            if (recordingActive) Color.parseColor("#C66A75") else Color.parseColor("#327B66"),
            1, 11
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
        if (uri != null) lastWavUri = uri
        else if (path != null) lastWavUri = Uri.fromFile(File(path))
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
        // Recupera o foco caso outro aplicativo tenha assumido o áudio.
        audioFocusRequest?.let { audioManager?.requestAudioFocus(it) }
        // Tom senoidal independente do SoundFont: confirma se o fluxo ativo
        // está realmente entregando amostras à saída do Android.
        NativeSynth.testTone()
        val channel = if (drumMode) 9 else 0
        val note = if (drumMode) 36 else 72
        val token = ++testToken
        NativeSynth.noteOn(channel, note, 110)
        ui.postDelayed({ if (token == testToken && ready) NativeSynth.noteOff(channel, note) }, 450)
    }

    private fun animateDrumPad(index: Int, pressed: Boolean, releaseAfterMs: Long = 0L) {
        if (index !in 0..15) return
        val pad = drumPadViews[index] ?: return
        val token = ++drumPadFlashTokens[index]
        pad.isPressed = pressed
        pad.animate().cancel()
        if (pressed) {
            pad.animate()
                .scaleX(0.955f).scaleY(0.955f)
                .translationZ(dp(5).toFloat())
                .setDuration(58L)
                .setInterpolator(android.view.animation.AccelerateDecelerateInterpolator())
                .start()
            if (releaseAfterMs > 0L) {
                ui.postDelayed({
                    if (drumPadFlashTokens[index] == token) animateDrumPad(index, false)
                }, releaseAfterMs)
            }
        } else {
            pad.animate()
                .scaleX(1f).scaleY(1f)
                .translationZ(0f)
                .setDuration(115L)
                .setInterpolator(android.view.animation.OvershootInterpolator(1.15f))
                .start()
        }
    }

    private fun flashMidiPadForNote(note: Int, pressed: Boolean) {
        // Consulta a configuração dos pads na thread principal: ela também pode
        // ser alterada pelo usuário enquanto o controlador MIDI está conectado.
        ui.post {
            val matchingPads = (0 until 16).filter { drumPadNote(it) == note }
            matchingPads.forEach { index ->
                animateDrumPad(index, pressed, if (pressed) 520L else 0L)
            }
        }
    }

    private fun playDrumPad(index: Int) {
        if (index !in 0..15) return
        animateDrumPad(index, true, 190L)
        try { window.decorView.performHapticFeedback(android.view.HapticFeedbackConstants.VIRTUAL_KEY) } catch (_: Exception) {}
        if (customPadSamples.containsKey(index)) {
            NativeSynth.playCustomPad(index, 100)
        } else {
            val note = drumPadNote(index)
            val velocity = shapePadVelocityForIndex(index, 120)
            if (velocity > 0) {
                NativeSynth.noteOn(9, note, velocity)
                ui.postDelayed({ if (ready) NativeSynth.noteOff(9, note) }, 220)
            }
        }
    }

    private fun shapePadVelocityForIndex(index: Int, input: Int): Int {
        if (index !in 0..15) return shapePadVelocity(input)
        val level = customPadVolumes[index].coerceIn(0f, 1f)
        if (level <= 0f) return 0
        return (shapePadVelocity(input) * level).toInt().coerceIn(1, 127)
    }

    private fun setPadVolumeForIndex(index: Int, volume: Float) {
        if (index !in 0..15) return
        customPadVolumes[index] = volume.coerceIn(0f, 1f)
        padPreferences.edit().putFloat("pad_${index}_volume", customPadVolumes[index]).apply()
        if (ready) NativeSynth.setCustomPadVolume(index, customPadVolumes[index])
    }

    private fun drumPadNote(index: Int): Int =
        customPadNotes[index] ?: drumPads[index].note

    private fun drumPadTitle(index: Int): String =
        customPadSamples[index]?.title
            ?: customPadLabels[index]
            ?: if (customPadNotes.containsKey(index))
                drumPads.firstOrNull { it.note == drumPadNote(index) }?.name ?: drumPads[index].name
            else drumPads[index].name

    private fun configureDrumPad(index: Int) {
        if (!ready) {
            Toast.makeText(this, "O áudio ainda está carregando", Toast.LENGTH_SHORT).show()
            return
        }
        val actions = mutableListOf<Pair<String, () -> Unit>>()
        actions.add("APRENDER PAD FÍSICO DO SMK-37" to { startPhysicalPadLearn(index) })
        actions.add("ESCOLHER FUNÇÃO / SOM DO KIT" to { choosePadKitSound(index) })
        actions.add("VOLUME INDIVIDUAL DO PAD" to { showPadVolumeDialog(index) })
        actions.add("IMPORTAR ÁUDIO DO APARELHO" to { requestPadAudio(index) })
        actions.add("RENOMEAR PAD" to { renameDrumPad(index) })
        actions.add("PERSONALIZAR COR DO PAD" to { showPadColorPicker(index) })
        val physicalBinding = physicalPadBindings.entries.firstOrNull { it.value == index }
        if (physicalBinding != null) {
            actions.add("REMOVER MAPEAMENTO FÍSICO" to {
                physicalPadBindings.remove(physicalBinding.key)
                savePhysicalPadBindings()
                Toast.makeText(this, "Mapeamento físico removido do pad " + (index + 1), Toast.LENGTH_SHORT).show()
            })
        }
        if (customPadSamples.containsKey(index)) {
            actions.add("REMOVER SAMPLE E VOLTAR AO KIT" to { removeCustomPad(index) })
        }
        val bindingDescription = if (physicalBinding != null) {
            "Pad físico associado: canal " + (physicalBinding.key / 128 + 1) +
                " · nota MIDI " + (physicalBinding.key % 128) + "."
        } else {
            "Pad físico ainda não associado. Use APRENDER PAD FÍSICO DO SMK-37."
        }
        AlertDialog.Builder(this)
            .setTitle("PAD ${index + 1} · ${drumPadTitle(index)}")
            .setMessage(bindingDescription)
            .setItems(actions.map { it.first }.toTypedArray()) { _, selected ->
                actions.getOrNull(selected)?.second?.invoke()
            }
            .setNegativeButton("CANCELAR", null)
            .show()
    }

    private fun showPadVolumeDialog(index: Int) {
        val initial = (customPadVolumes[index] * 100f).toInt().coerceIn(0, 100)
        val content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(10), dp(20), dp(8))
        }
        val value = label(initial.toString() + "%", 22, Color.parseColor("#FFB020"), true).apply {
            gravity = Gravity.CENTER
        }
        content.addView(value, LinearLayout.LayoutParams(-1, dp(38)))
        content.addView(label(
            "Este nível controla somente o PAD " + (index + 1) + " neste pack.",
            10, muted, false
        ).apply { setPadding(0, dp(3), 0, dp(5)) })
        val seek = SeekBar(this).apply {
            max = 100
            progress = initial
            progressTintList = android.content.res.ColorStateList.valueOf(Color.parseColor("#FFB020"))
            thumbTintList = android.content.res.ColorStateList.valueOf(Color.WHITE)
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(bar: SeekBar?, progress: Int, fromUser: Boolean) {
                    value.text = progress.toString() + "%"
                    if (fromUser) setPadVolumeForIndex(index, progress / 100f)
                }
                override fun onStartTrackingTouch(bar: SeekBar?) {}
                override fun onStopTrackingTouch(bar: SeekBar?) {}
            })
        }
        content.addView(seek, LinearLayout.LayoutParams(-1, dp(48)))
        AlertDialog.Builder(this)
            .setTitle("VOLUME DO PAD " + (index + 1))
            .setView(content)
            .setNeutralButton("VOLTAR A 100%") { _, _ ->
                setPadVolumeForIndex(index, 1f)
                renderGrid()
            }
            .setPositiveButton("CONCLUÍDO", null)
            .show()
    }

    private fun showPadColorPicker(index: Int) {
        lateinit var dialog: AlertDialog
        val syncEnabled = midiLedPreferences.getBoolean("sync_virtual_pad_colors", false)
        val panel = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(14), dp(10), dp(14), dp(12))
        }
        panel.addView(label(
            if (syncEnabled) "Escolha a cor do pad. A sincronização também atualiza o LED físico correspondente."
            else "Escolha a cor do pad no app. Para espelhar no SMK-37, ative a sincronização em ILUMINAÇÃO DO SMK.",
            11, muted, false
        ).apply { setPadding(dp(2), 0, dp(2), dp(10)) })

        for (rowItems in padColorPalette.chunked(4)) {
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
            }
            for ((name, color) in rowItems) {
                val selected = padColor(index) == color
                val chip = TextView(this).apply {
                    text = "●\n" + name
                    textSize = 10f
                    typeface = Typeface.DEFAULT_BOLD
                    gravity = Gravity.CENTER
                    setTextColor(Color.WHITE)
                    includeFontPadding = false
                    background = GradientDrawable(
                        GradientDrawable.Orientation.TL_BR,
                        intArrayOf(shadeColor(color, 1.15f), shadeColor(color, 0.68f))
                    ).apply {
                        cornerRadius = dp(11).toFloat()
                        setStroke(dp(if (selected) 3 else 1),
                            if (selected) Color.WHITE else shadeColor(color, 1.25f))
                    }
                    setOnClickListener {
                        customPadColors[index] = color
                        padPreferences.edit().putInt("pad_" + index + "_color", color).apply()
                        syncVirtualPadColorToSmk(index, color)
                        renderGrid()
                        dialog.dismiss()
                    }
                }
                row.addView(chip, LinearLayout.LayoutParams(0, dp(58), 1f).apply {
                    setMargins(dp(4), dp(4), dp(4), dp(4))
                })
            }
            panel.addView(row)
        }

        val reset = tile("USAR COR ORIGINAL", 10).apply {
            background = rounded(Color.parseColor("#1C2836"), Color.parseColor("#526174"), 1, 10)
            setPadding(dp(8), dp(6), dp(8), dp(6))
            setOnClickListener {
                customPadColors.remove(index)
                padPreferences.edit().remove("pad_" + index + "_color").apply()
                syncVirtualPadColorToSmk(index, drumPads[index].color)
                renderGrid()
                dialog.dismiss()
            }
        }
        panel.addView(reset, LinearLayout.LayoutParams(-1, dp(40)).apply {
            topMargin = dp(8)
        })

        dialog = AlertDialog.Builder(this)
            .setTitle("COR DO PAD " + (index + 1))
            .setView(panel)
            .setNegativeButton("FECHAR", null)
            .create()
        dialog.show()
    }

    private fun choosePadKitSound(index: Int) {
        val choices = drumPads.map { "${it.name} · nota MIDI ${it.note}" }.toTypedArray()
        AlertDialog.Builder(this)
            .setTitle("QUAL SOM O PAD ${index + 1} VAI TOCAR?")
            .setItems(choices) { _, selected ->
                val chosen = drumPads[selected]
                val previous = customPadSamples.remove(index)
                NativeSynth.clearCustomPad(index)
                previous?.let { File(it.path).delete() }
                customPadLabels.remove(index)
                customPadNotes[index] = chosen.note
                padPreferences.edit()
                    .remove("pad_${index}_path")
                    .remove("pad_${index}_title")
                    .remove("pad_${index}_label")
                    .putInt("pad_${index}_note", chosen.note)
                    .apply()
                renderGrid()
                Toast.makeText(this,
                    "Pad ${index + 1} configurado como ${chosen.name}",
                    Toast.LENGTH_SHORT).show()
            }
            .setNegativeButton("CANCELAR", null)
            .show()
    }

    @Suppress("DEPRECATION")
    private fun requestPadAudio(index: Int) {
        pendingPadPickerIndex = index
        val intent = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
            type = "audio/*"
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        try {
            startActivityForResult(intent, REQUEST_PAD_AUDIO)
        } catch (_: Exception) {
            pendingPadPickerIndex = -1
            Toast.makeText(this, "Não foi possível abrir os arquivos de áudio", Toast.LENGTH_LONG).show()
        }
    }

    @Suppress("DEPRECATION")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == 8807) {
            val uri = data?.data
            if (resultCode == RESULT_OK && uri != null) importToneLibrary(uri)
            return
        }
        if (requestCode == 8806) {
            val uri = data?.data
            if (resultCode == RESULT_OK && uri != null) importStageSetlist(uri)
            return
        }
        if (requestCode == REQUEST_PAD_AUDIO) {
            val index = pendingPadPickerIndex
            pendingPadPickerIndex = -1
            val uri = data?.data
            if (resultCode == RESULT_OK && index in 0..15 && uri != null) importPadAudio(index, uri)
            return
        }
        if (requestCode == REQUEST_SOUNDFONT_IMPORT) {
            val uri = data?.data
            if (resultCode == RESULT_OK && uri != null) importSoundFont(uri)
            return
        }
        if (requestCode == REQUEST_VIDEO_CAPTURE) {
            val video = data?.data
            if (resultCode != RESULT_OK || video == null) {
                Toast.makeText(this, "Gravação de vídeo cancelada", Toast.LENGTH_SHORT).show()
                return
            }
            pendingVideoUri = video
            if (recordingActive) stopRecording(true)
            val wav = lastWavUri
            if (wav != null) combineCapturedVideo(video, wav) else requestWavForSync()
            return
        }
        if (requestCode == REQUEST_SYNC_WAV) {
            val wav = data?.data
            val video = pendingVideoUri
            if (resultCode == RESULT_OK && wav != null && video != null) {
                try { contentResolver.takePersistableUriPermission(wav, Intent.FLAG_GRANT_READ_URI_PERMISSION) } catch (_: Exception) {}
                combineCapturedVideo(video, wav)
            }
        }
    }

    @Suppress("DEPRECATION")
    private fun launchVideoCapture() {
        if (recordingActive) {
            Toast.makeText(this, "Grave o vídeo agora. Ao voltar, o WAV digital do sintetizador será finalizado e sincronizado.", Toast.LENGTH_LONG).show()
        } else {
            Toast.makeText(this, "Para captar o som digital, inicie GRAVAR WAV antes de abrir a câmera.", Toast.LENGTH_LONG).show()
        }
        val intent = Intent(android.provider.MediaStore.ACTION_VIDEO_CAPTURE).apply {
            putExtra(android.provider.MediaStore.EXTRA_VIDEO_QUALITY, 1)
        }
        try { startActivityForResult(intent, REQUEST_VIDEO_CAPTURE) }
        catch (_: Exception) { Toast.makeText(this, "Nenhum aplicativo de câmera compatível foi encontrado", Toast.LENGTH_LONG).show() }
    }

    @Suppress("DEPRECATION")
    private fun requestWavForSync() {
        val intent = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
            type = "audio/wav"
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION)
        }
        try { startActivityForResult(intent, REQUEST_SYNC_WAV) }
        catch (_: Exception) { Toast.makeText(this, "Não foi possível localizar o WAV", Toast.LENGTH_LONG).show() }
    }

    private fun combineCapturedVideo(video: Uri, wav: Uri) {
        status("Sincronizando vídeo com o áudio digital...", true)
        Toast.makeText(this, "Preparando vídeo com o áudio do sintetizador", Toast.LENGTH_LONG).show()
        Thread {
            try {
                val output = VideoAudioMuxer.combine(this, video, wav)
                runOnUiThread {
                    pendingVideoUri = null
                    lastWavUri = null
                    status("Vídeo final salvo em Filmes/KeysWorship", true)
                    Toast.makeText(this, "Vídeo sincronizado e salvo em Filmes/KeysWorship", Toast.LENGTH_LONG).show()
                    val view = Intent(Intent.ACTION_VIEW).apply {
                        setDataAndType(output, "video/mp4")
                        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                    }
                    try { startActivity(view) } catch (_: Exception) {}
                }
            } catch (e: Exception) {
                runOnUiThread {
                    status("Falha ao sincronizar vídeo", false)
                    Toast.makeText(this, "Não foi possível sincronizar: ${e.message ?: "formato incompatível"}", Toast.LENGTH_LONG).show()
                    requestWavForSync()
                }
            }
        }.start()
    }

    private fun renameDrumPad(index: Int) {
        val field = EditText(this).apply {
            setSingleLine(true)
            setText(drumPadTitle(index))
            setSelection(text.length)
            setPadding(dp(14), dp(10), dp(14), dp(10))
        }
        AlertDialog.Builder(this)
            .setTitle("NOME DO PAD ${index + 1}")
            .setView(field)
            .setPositiveButton("SALVAR") { _, _ ->
                val name = field.text.toString().trim().take(24)
                if (name.isNotEmpty()) {
                    val sample = customPadSamples[index]
                    if (sample != null) {
                        customPadSamples[index] = sample.copy(title = name)
                        padPreferences.edit().putString("pad_${index}_title", name).apply()
                    } else {
                        customPadLabels[index] = name
                        padPreferences.edit().putString("pad_${index}_label", name).apply()
                    }
                    renderGrid()
                }
            }
            .setNegativeButton("CANCELAR", null)
            .show()
    }

    private fun removeCustomPad(index: Int) {
        val previous = customPadSamples.remove(index)
        NativeSynth.clearCustomPad(index)
        previous?.let { File(it.path).delete() }
        customPadLabels.remove(index)
        customPadNotes.remove(index)
        padPreferences.edit()
            .remove("pad_${index}_path")
            .remove("pad_${index}_title")
            .remove("pad_${index}_label")
            .remove("pad_${index}_note")
            .apply()
        renderGrid()
        Toast.makeText(this, "Pad ${index + 1} voltou ao som original do kit", Toast.LENGTH_SHORT).show()
    }

    private fun restoreSavedPadSamples() {
        val targetLiveProfile = liveProfile
        val targetGeneration = padBankGeneration
        val targetPreferences = padPreferences
        val saved = mutableListOf<Triple<Int, String, String>>()
        for (index in 0 until 16) {
            customPadVolumes[index] = targetPreferences.getFloat("pad_${index}_volume", 1.0f).coerceIn(0f, 1f)
            if (ready) NativeSynth.setCustomPadVolume(index, customPadVolumes[index])
            val savedColor = targetPreferences.getInt("pad_${index}_color", 0)
            if (savedColor != 0) customPadColors[index] = savedColor
            val savedNote = targetPreferences.getInt("pad_${index}_note", -1)
            if (savedNote in 0..127) customPadNotes[index] = savedNote
            val path = targetPreferences.getString("pad_${index}_path", null)
            val title = targetPreferences.getString("pad_${index}_title", null)
            val label = targetPreferences.getString("pad_${index}_label", null)
            if (!label.isNullOrBlank()) customPadLabels[index] = label
            if (!path.isNullOrBlank() && !title.isNullOrBlank() && File(path).isFile) {
                saved.add(Triple(index, path, title))
            }
        }
        if (::grid.isInitialized && drumMode) renderGrid()
        if (saved.isEmpty()) return

        // Decode one sample at a time so restoring a bank does not overload the audio thread.
        Thread {
            for ((index, path, title) in saved) {
                val decoded = try { synchronized(padDecodeLock) { decodePadAudio(File(path)) } }
                    catch (_: OutOfMemoryError) { null }
                    catch (_: Exception) { null }
                if (decoded != null) {
                    ui.post {
                        if (targetGeneration != padBankGeneration ||
                            targetLiveProfile != liveProfile) return@post
                        if (ready && NativeSynth.loadCustomPad(index, decoded.samples, decoded.sampleRate)) {
                            customPadSamples[index] = CustomPad(title, path)
                            if (::grid.isInitialized && drumMode) renderGrid()
                        }
                    }
                }
            }
        }.start()
    }

    private fun importPadAudio(index: Int, uri: Uri) {
        val targetLiveProfile = liveProfile
        val targetGeneration = padBankGeneration
        val targetPreferences = padPreferences
        val token = ++padImportTokens[index]
        Toast.makeText(this, "Importando som para o pad ${index + 1}...", Toast.LENGTH_SHORT).show()
        Thread {
            var importedFile: File? = null
            var importedTitle = "PAD ${index + 1}"
            var failure: String? = null
            var decoded: DecodedPadAudio? = null
            try {
                val displayName = queryAudioDisplayName(uri)
                importedTitle = displayName.substringBeforeLast('.', displayName)
                    .trim().ifBlank { "PAD ${index + 1}" }.take(24)
                val extension = displayName.substringAfterLast('.', "audio")
                    .lowercase(Locale.US).filter { it.isLetterOrDigit() }.take(8)
                    .ifBlank { "audio" }
                val folder = File(
                    filesDir,
                    "custom_drum_pads/${if (targetLiveProfile) "igreja_ao_vivo" else "casa_estudo"}"
                )
                if (!folder.exists() && !folder.mkdirs()) {
                    throw IllegalStateException("Não foi possível criar a pasta dos samples")
                }
                importedFile = File(folder, "pad_${index + 1}_${System.currentTimeMillis()}.$extension")
                contentResolver.openInputStream(uri)?.use { input ->
                    importedFile!!.outputStream().use { output -> input.copyTo(output) }
                } ?: throw IllegalStateException("Não foi possível ler esse arquivo")
                if (importedFile!!.length() == 0L) throw IllegalStateException("O arquivo está vazio")
                if (importedFile!!.length() > 50L * 1024L * 1024L) {
                    throw IllegalStateException("Arquivo muito grande. Use um áudio de até 50 MB.")
                }
                decoded = try { synchronized(padDecodeLock) { decodePadAudio(importedFile!!) } }
                    catch (_: OutOfMemoryError) {
                        throw IllegalStateException("Memória insuficiente para abrir esse áudio. Feche outros aplicativos e tente um arquivo menor.")
                    }
                if (decoded!!.samples.isEmpty()) throw IllegalStateException("Não encontrei áudio nesse arquivo")
            } catch (e: Exception) {
                failure = e.message ?: "Formato de áudio não reconhecido"
            } catch (_: OutOfMemoryError) {
                failure = "Memória insuficiente para importar esse áudio. Tente um arquivo menor."
            }
            val resultFile = importedFile
            val resultTitle = importedTitle
            val resultAudio = decoded
            val error = failure
            ui.post {
                if (token != padImportTokens[index] ||
                    targetGeneration != padBankGeneration ||
                    targetLiveProfile != liveProfile) {
                    resultFile?.delete()
                    return@post
                }
                if (error != null || resultFile == null || resultAudio == null ||
                    !NativeSynth.loadCustomPad(index, resultAudio.samples, resultAudio.sampleRate)) {
                    resultFile?.delete()
                    Toast.makeText(this,
                        error ?: "Não foi possível carregar o áudio. Tente WAV, MP3, OGG ou M4A.",
                        Toast.LENGTH_LONG).show()
                    return@post
                }
                val previous = customPadSamples.put(index, CustomPad(
                    resultTitle, resultFile.absolutePath
                ))
                targetPreferences.edit()
                    .putString("pad_${index}_path", resultFile.absolutePath)
                    .putString("pad_${index}_title", customPadSamples[index]!!.title)
                    .apply()
                previous?.let { if (it.path != resultFile.absolutePath) File(it.path).delete() }
                customPadLabels.remove(index)
                targetPreferences.edit().remove("pad_${index}_label").apply()
                renderGrid()
                Toast.makeText(this, "Som carregado no pad ${index + 1}", Toast.LENGTH_SHORT).show()
            }
        }.start()
    }

    private fun queryAudioDisplayName(uri: Uri): String {
        contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
            if (cursor.moveToFirst()) {
                val column = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                if (column >= 0) return cursor.getString(column) ?: "sample.audio"
            }
        }
        return "sample.audio"
    }

    private fun decodePadAudio(file: File): DecodedPadAudio {
        decodePcmWav(file)?.let { return it }
        return decodeCompressedPadAudio(file)
    }

    private fun decodePcmWav(file: File): DecodedPadAudio? {
        RandomAccessFile(file, "r").use { raf ->
            if (raf.length() < 44) return null
            val riff = ByteArray(4)
            raf.readFully(riff)
            if (String(riff, Charsets.US_ASCII) != "RIFF") return null
            readWavIntLE(raf)
            val wave = ByteArray(4)
            raf.readFully(wave)
            if (String(wave, Charsets.US_ASCII) != "WAVE") return null

            var encoding = 0
            var channels = 0
            var sampleRate = 0
            var bitsPerSample = 0
            var dataOffset = -1L
            var dataSize = 0L
            while (raf.filePointer + 8 <= raf.length()) {
                val idBytes = ByteArray(4)
                raf.readFully(idBytes)
                val chunkId = String(idBytes, Charsets.US_ASCII)
                val chunkSize = readWavIntLE(raf).toLong() and 0xFFFFFFFFL
                val chunkStart = raf.filePointer
                when (chunkId) {
                    "fmt " -> if (chunkSize >= 16) {
                        encoding = readWavShortLE(raf)
                        channels = readWavShortLE(raf)
                        sampleRate = readWavIntLE(raf)
                        readWavIntLE(raf)
                        readWavShortLE(raf)
                        bitsPerSample = readWavShortLE(raf)
                    }
                    "data" -> {
                        dataOffset = chunkStart
                        dataSize = chunkSize
                    }
                }
                val next = chunkStart + chunkSize + (chunkSize and 1L)
                raf.seek(next.coerceAtMost(raf.length()))
                if (dataOffset >= 0 && encoding != 0) break
            }
            if (dataOffset < 0 || channels !in 1..8 || sampleRate !in 8000..192000) return null
            if (!((encoding == 1 && bitsPerSample in listOf(8, 16, 24, 32)) ||
                  (encoding == 3 && bitsPerSample == 32))) return null
            val bytesPerSample = bitsPerSample / 8
            val frameBytes = channels * bytesPerSample
            if (frameBytes <= 0) return null
            val frameCount = minOf(dataSize / frameBytes, sampleRate.toLong() * MAX_PAD_AUDIO_SECONDS)
            if (frameCount <= 0) return null
            raf.seek(dataOffset)
            val output = FloatSampleBuffer()
            val channelValues = FloatArray(channels)
            repeat(frameCount.toInt()) {
                repeat(channels) { channel ->
                    channelValues[channel] = when {
                        encoding == 3 -> java.lang.Float.intBitsToFloat(readWavIntLE(raf)).coerceIn(-1f, 1f)
                        bitsPerSample == 8 -> (raf.readUnsignedByte() - 128) / 128f
                        bitsPerSample == 16 -> {
                            val raw = readWavShortLE(raf)
                            val signed = if (raw >= 32768) raw - 65536 else raw
                            signed / 32768f
                        }
                        bitsPerSample == 24 -> {
                            val b0 = raf.readUnsignedByte()
                            val b1 = raf.readUnsignedByte()
                            val b2 = raf.readUnsignedByte()
                            var raw = b0 or (b1 shl 8) or (b2 shl 16)
                            if ((raw and 0x800000) != 0) raw = raw or -0x1000000
                            raw / 8388608f
                        }
                        else -> readWavIntLE(raf) / 2147483648f
                    }
                }
                if (channels == 1) {
                    output.add(channelValues[0])
                    output.add(channelValues[0])
                } else {
                    var left = 0f
                    var right = 0f
                    var leftCount = 0
                    var rightCount = 0
                    for (channel in 0 until channels) {
                        if (channel % 2 == 0) { left += channelValues[channel]; leftCount++ }
                        else { right += channelValues[channel]; rightCount++ }
                    }
                    output.add((left / leftCount.coerceAtLeast(1)).coerceIn(-1f, 1f))
                    output.add((right / rightCount.coerceAtLeast(1)).coerceIn(-1f, 1f))
                }
            }
            return DecodedPadAudio(output.toArray(), sampleRate)
        }
    }

    private fun readWavShortLE(raf: RandomAccessFile): Int {
        val lo = raf.readUnsignedByte()
        val hi = raf.readUnsignedByte()
        return lo or (hi shl 8)
    }

    private fun readWavIntLE(raf: RandomAccessFile): Int {
        val b0 = raf.readUnsignedByte()
        val b1 = raf.readUnsignedByte()
        val b2 = raf.readUnsignedByte()
        val b3 = raf.readUnsignedByte()
        return b0 or (b1 shl 8) or (b2 shl 16) or (b3 shl 24)
    }

    private fun decodeCompressedPadAudio(file: File): DecodedPadAudio {
        val extractor = MediaExtractor()
        var codec: MediaCodec? = null
        try {
            extractor.setDataSource(file.absolutePath)
            val trackIndex = (0 until extractor.trackCount).firstOrNull { index ->
                extractor.getTrackFormat(index).getString(MediaFormat.KEY_MIME)?.startsWith("audio/") == true
            } ?: throw IllegalArgumentException("Nenhuma faixa de áudio encontrada")
            val format = extractor.getTrackFormat(trackIndex)
            val mime = format.getString(MediaFormat.KEY_MIME)
                ?: throw IllegalArgumentException("Formato de áudio inválido")
            extractor.selectTrack(trackIndex)
            codec = MediaCodec.createDecoderByType(mime)
            codec.configure(format, null, null, 0)
            codec.start()

            var sampleRate = format.getInteger(MediaFormat.KEY_SAMPLE_RATE)
            var channels = format.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
            var pcmEncoding = AudioFormat.ENCODING_PCM_16BIT
            val output = FloatSampleBuffer()
            val info = MediaCodec.BufferInfo()
            var inputDone = false
            var outputDone = false
            var attempts = 0
            while (!outputDone && attempts++ < 1600) {
                if (!inputDone) {
                    val inputIndex = codec.dequeueInputBuffer(10000)
                    if (inputIndex >= 0) {
                        val input = codec.getInputBuffer(inputIndex)
                            ?: throw IllegalStateException("Buffer de áudio indisponível")
                        input.clear()
                        val size = extractor.readSampleData(input, 0)
                        if (size < 0) {
                            codec.queueInputBuffer(inputIndex, 0, 0, 0,
                                MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                            inputDone = true
                        } else if (extractor.sampleTime >= MAX_PAD_AUDIO_SECONDS * 1_000_000L) {
                            codec.queueInputBuffer(inputIndex, 0, 0,
                                extractor.sampleTime.coerceAtLeast(0L),
                                MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                            inputDone = true
                        } else {
                            codec.queueInputBuffer(inputIndex, 0, size,
                                extractor.sampleTime.coerceAtLeast(0L), 0)
                            extractor.advance()
                        }
                    }
                }

                val outputIndex = codec.dequeueOutputBuffer(info, 10000)
                when {
                    outputIndex >= 0 -> {
                        val decoded = codec.getOutputBuffer(outputIndex)
                        if (info.size > 0 && decoded != null) {
                            val outFormat = codec.outputFormat
                            if (outFormat.containsKey(MediaFormat.KEY_SAMPLE_RATE))
                                sampleRate = outFormat.getInteger(MediaFormat.KEY_SAMPLE_RATE)
                            if (outFormat.containsKey(MediaFormat.KEY_CHANNEL_COUNT))
                                channels = outFormat.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
                            if (Build.VERSION.SDK_INT >= 24 && outFormat.containsKey(MediaFormat.KEY_PCM_ENCODING))
                                pcmEncoding = outFormat.getInteger(MediaFormat.KEY_PCM_ENCODING)
                            if (channels !in 1..8 || sampleRate !in 8000..192000)
                                throw IllegalArgumentException("Formato de áudio não suportado")
                            val bytesPerSample = when (pcmEncoding) {
                                AudioFormat.ENCODING_PCM_FLOAT -> 4
                                AudioFormat.ENCODING_PCM_16BIT -> 2
                                else -> throw IllegalArgumentException("Use áudio PCM 16-bit ou float")
                            }
                            val buffer = decoded.duplicate().order(ByteOrder.LITTLE_ENDIAN)
                            buffer.position(info.offset)
                            buffer.limit(info.offset + info.size)
                            val frameBytes = channels * bytesPerSample
                            val maxSamples = sampleRate * MAX_PAD_AUDIO_SECONDS * 2
                            val channelValues = FloatArray(channels)
                            while (buffer.remaining() >= frameBytes && output.size + 2 <= maxSamples) {
                                for (channel in 0 until channels) {
                                    channelValues[channel] = if (pcmEncoding == AudioFormat.ENCODING_PCM_FLOAT)
                                        buffer.float.coerceIn(-1f, 1f)
                                    else
                                        (buffer.short.toInt() / 32768f).coerceIn(-1f, 1f)
                                }
                                if (channels == 1) {
                                    output.add(channelValues[0])
                                    output.add(channelValues[0])
                                } else {
                                    var left = 0f
                                    var right = 0f
                                    var leftCount = 0
                                    var rightCount = 0
                                    for (channel in 0 until channels) {
                                        if (channel % 2 == 0) { left += channelValues[channel]; leftCount++ }
                                        else { right += channelValues[channel]; rightCount++ }
                                    }
                                    output.add((left / leftCount.coerceAtLeast(1)).coerceIn(-1f, 1f))
                                    output.add((right / rightCount.coerceAtLeast(1)).coerceIn(-1f, 1f))
                                }
                            }
                        }
                        if ((info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0)
                            outputDone = true
                        codec.releaseOutputBuffer(outputIndex, false)
                    }
                    outputIndex == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                        val outFormat = codec.outputFormat
                        sampleRate = outFormat.getInteger(MediaFormat.KEY_SAMPLE_RATE)
                        channels = outFormat.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
                        if (Build.VERSION.SDK_INT >= 24 && outFormat.containsKey(MediaFormat.KEY_PCM_ENCODING))
                            pcmEncoding = outFormat.getInteger(MediaFormat.KEY_PCM_ENCODING)
                    }
                }
            }
            if (output.size == 0) throw IllegalArgumentException("Não foi possível decodificar esse áudio")
            return DecodedPadAudio(output.toArray(), sampleRate)
        } finally {
            try { codec?.stop() } catch (_: Exception) { }
            try { codec?.release() } catch (_: Exception) { }
            extractor.release()
        }
    }



    private fun tick() {
        if (activityDestroyed) return
        if (ready && diagnosticsBusy.compareAndSet(false, true)) {
            try {
                diagnosticsExecutor.execute {
                    val snapshot = try {
                        NativeSynth.info()
                    } catch (_: Exception) {
                        "Falha ao consultar o motor de áudio"
                    }
                    if (useAudioTrackBackend) recoverAudioTrackIfNeeded(snapshot)
                    else recoverAaudioIfNeeded(snapshot)
                    ui.post {
                        diagnosticsBusy.set(false)
                        if (!activityDestroyed && ready) {
                            lastAudioDiagnostics = snapshot
                            info.text = snapshot + " · MIDI: " + midiNotes.get() + " notas"
                            vuMeter?.progress = Regex("PK:(\\d+)%").find(snapshot)
                                ?.groupValues?.getOrNull(1)?.toIntOrNull()?.coerceIn(0, 100) ?: 0
                            updateMasterUi()
                            updateLivePerformanceInfo()
                        }
                    }
                }
            } catch (_: java.util.concurrent.RejectedExecutionException) {
                diagnosticsBusy.set(false)
            }
        }
        ui.postDelayed({ tick() }, 1000)
    }

    private fun copyAsset(name: String): String {
        val out = File(filesDir, name)
        val sourceLength = try {
            assets.openFd(name).use { it.length }
        } catch (_: Exception) {
            -1L
        }
        if (!out.exists() || sourceLength < 0L || out.length() != sourceLength) {
            val temp = File(filesDir, "$name.tmp")
            assets.open(name).use { input ->
                temp.outputStream().buffered().use { output ->
                    input.copyTo(output, 1 shl 16)
                }
            }
            if (!temp.exists() || temp.length() <= 0L) {
                temp.delete()
                throw IllegalStateException("O arquivo $name está vazio")
            }
            if (out.exists()) out.delete()
            if (!temp.renameTo(out)) {
                temp.copyTo(out, overwrite = true)
                temp.delete()
            }
        }
        if (!out.isFile || out.length() <= 0L) {
            throw IllegalStateException("Não foi possível preparar $name")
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

    /**
     * Descarrega notas que ficaram pressionadas quando o controlador é removido.
     * Mapeamentos MIDI continuam salvos; somente os estados transitórios são zerados.
     */
    private fun releasePhysicalMidiState() {
        clearPerformanceState()
        val notesToRelease = ArrayList<Pair<Int, Int>>()
        synchronized(this) {
            for (channel in 0 until 16) {
                for (note in 0 until 128) {
                    if (physicalHeldNotes[channel][note]) {
                        notesToRelease.add(channel to note)
                        physicalHeldNotes[channel][note] = false
                    }
                    physicalOutputNotes[channel][note] = -1
                }
            }
            runningStatus = -1
            pendingStatus = -1
            pendingCount = 0
            inSysEx = false
        }
        ui.post {
            synthPianoKeyboard?.clearExternalNotes()
            for (index in 0 until 16) animateDrumPad(index, false)
        }
        for (channel in 0 until 16) {
            for (note in 0 until 128) {
                physicalPadActiveOutputNotes[channel][note] = -1
                physicalPadActiveIndexes[channel][note] = -1
            }
        }
        if (ready) {
            notesToRelease.forEach { (channel, note) -> NativeSynth.noteOff(channel, note) }
            for (channel in 0 until 16) {
                NativeSynth.channelPressure(channel, 0)
                NativeSynth.cc(channel, 64, 0) // solta sustain
                NativeSynth.cc(channel, 1, 0)  // limpa modulação pendente
                NativeSynth.bend(channel, 8192)
            }
        }
        pitchTouchWheel?.reset(0.5f)
        modTouchWheel?.reset(0f)
        pitchValueLabel?.text = "CENTRO"
        modValueLabel?.text = "0%"
    }

    private fun dispatchMidi(statusByte: Int, a: Int, b: Int) {
        if (statusByte !in 0x80..0xEF || a !in 0..127 || b !in 0..127) return
        val inputChannel = statusByte and 0x0F
        val command = statusByte and 0xF0
        val isNoteOff = command == 0x80 || (command == 0x90 && b == 0)

        if (command == 0x90 && b > 0 && pendingPhysicalPadLearn !in 0..15) {
            val actionLearning = pendingPerformanceActionLearn
            if (actionLearning in performanceActionBindings.indices) {
                capturePerformanceAction(actionLearning, inputChannel, 0x90, a)
                return
            }
            val mappedAction = findPerformanceAction(inputChannel, 0x90, a)
            if (mappedAction >= 0) {
                if (!performanceActionNoteDown[mappedAction]) {
                    performanceActionNoteDown[mappedAction] = true
                    applyPerformanceAction(mappedAction)
                }
                return
            }
        } else if (isNoteOff) {
            val mappedAction = findPerformanceAction(inputChannel, 0x90, a)
            if (mappedAction >= 0) {
                performanceActionNoteDown[mappedAction] = false
                return
            }
        }

        if (command == 0x80 || command == 0x90) {
            if (isNoteOff) {
                val activeOutput = physicalPadActiveOutputNotes[inputChannel][a]
                val activeIndex = physicalPadActiveIndexes[inputChannel][a]
                if (activeOutput != -1 || activeIndex != -1) {
                    if (activeOutput >= 0) {
                        NativeSynth.noteOff(9, activeOutput)
                        physicalHeldNotes[9][activeOutput] = false
                    }
                    if (activeIndex >= 0) {
                        if (::grid.isInitialized && mainScreen == 0) {
                            ui.post { animateDrumPad(activeIndex, false) }
                        }
                    }
                    physicalPadActiveOutputNotes[inputChannel][a] = -1
                    physicalPadActiveIndexes[inputChannel][a] = -1
                    return
                }

                val mappedIndex = mappedPhysicalPadIndex(inputChannel, a)
                    ?: if (drumMode) (0 until 16).firstOrNull { drumPads[it].note == a } else null
                val drumInput = inputChannel == 9 || mappedIndex != null || drumMode
                if (drumInput) {
                    val outputNote = mappedIndex?.let { drumPadNote(it) } ?: a
                    NativeSynth.noteOff(9, outputNote)
                    physicalHeldNotes[9][outputNote] = false
                    if (mappedIndex != null) ui.post { animateDrumPad(mappedIndex, false) }
                    return
                }

                val rememberedNote = physicalOutputNotes[inputChannel][a]
                val note = if (rememberedNote in 0..127) rememberedNote else transformPhysicalNote(a)
                physicalOutputNotes[inputChannel][a] = -1
                if (note in 0..127) physicalHeldNotes[inputChannel][note] = false
                ui.post { synthPianoKeyboard?.setExternalNotePressed(note, inputChannel, false) }
                performanceNoteOff(inputChannel, a)
                return
            }

            if (b <= 0) return
            val learnedIndex = pendingPhysicalPadLearn.takeIf { it in 0..15 }
            if (learnedIndex != null) {
                pendingPhysicalPadLearn = -1
                val actionDuplicate = findPerformanceAction(inputChannel, 0x90, a)
                if (actionDuplicate >= 0) {
                    savePerformanceActionBinding(actionDuplicate, null)
                    performanceActionNoteDown[actionDuplicate] = false
                    ui.post { performanceActionStatus[actionDuplicate]?.text = "MIDI não aprendido" }
                }
                synchronized(this) {
                    physicalPadBindings.entries.removeAll { it.value == learnedIndex }
                    physicalPadBindings[midiPadInputKey(inputChannel, a)] = learnedIndex
                    savePhysicalPadBindings()
                }
                val capturedIndex = learnedIndex
                ui.post {
                    Toast.makeText(
                        this,
                        "Pad físico associado ao bloco " + (capturedIndex + 1) +
                            " · canal " + (inputChannel + 1) + " · nota " + a,
                        Toast.LENGTH_LONG
                    ).show()
                    renderGrid()
                    configureDrumPad(capturedIndex)
                }
            }

            val mappedIndex = learnedIndex
                ?: mappedPhysicalPadIndex(inputChannel, a)
                ?: if (drumMode) (0 until 16).firstOrNull { drumPads[it].note == a } else null
            val drumInput = inputChannel == 9 || mappedIndex != null || drumMode

            if (drumInput) {
                val padIndex = mappedIndex ?: -1
                val outputNote = if (padIndex >= 0) drumPadNote(padIndex) else a
                val velocity = if (padIndex >= 0) shapePadVelocityForIndex(padIndex, b) else shapePadVelocity(b)
                if (padIndex >= 0) {
                    ui.post {
                        if (mainScreen == 0) animateDrumPad(padIndex, true, 520L)
                        if (drumEditMode) configureDrumPad(padIndex)
                    }
                    if (!drumEditMode) {
                        try { window.decorView.performHapticFeedback(android.view.HapticFeedbackConstants.VIRTUAL_KEY) } catch (_: Exception) {}
                        if (customPadSamples.containsKey(padIndex)) {
                            NativeSynth.playCustomPad(padIndex, velocity)
                            physicalPadActiveOutputNotes[inputChannel][a] = -2
                        } else {
                            NativeSynth.noteOn(9, outputNote, velocity)
                            physicalPadActiveOutputNotes[inputChannel][a] = outputNote
                            physicalHeldNotes[9][outputNote] = true
                        }
                    } else {
                        physicalPadActiveOutputNotes[inputChannel][a] = -2
                    }
                    physicalPadActiveIndexes[inputChannel][a] = padIndex
                } else {
                    NativeSynth.noteOn(9, outputNote, velocity)
                    physicalPadActiveOutputNotes[inputChannel][a] = outputNote
                    physicalPadActiveIndexes[inputChannel][a] = -1
                    physicalHeldNotes[9][outputNote] = true
                }
                midiNotes.incrementAndGet()
                if (firstMidiNote.compareAndSet(false, true)) {
                    ui.post { if (openId >= 0) status(openName + " · recebendo pads MIDI", true) }
                }
                return
            }

            activeMidiChannel = inputChannel
            val note = transformPhysicalNote(a)
            // Alguns controladores podem reenviar Note-On da mesma tecla antes do Note-Off.
            // Libera a voz anterior para evitar acúmulo de notas na mesma tecla.
            val previousOutput = physicalOutputNotes[inputChannel][a]
            if (previousOutput in 0..127) {
                performanceNoteOff(inputChannel, a)
                if (ready) NativeSynth.noteOff(inputChannel, previousOutput)
                physicalHeldNotes[inputChannel][previousOutput] = false
                ui.post { synthPianoKeyboard?.setExternalNotePressed(previousOutput, inputChannel, false) }
            }
            physicalOutputNotes[inputChannel][a] = note
            physicalHeldNotes[inputChannel][note] = true
            ui.post { synthPianoKeyboard?.setExternalNotePressed(note, inputChannel, true) }
            performanceNoteOn(inputChannel, a, note, shapeVelocity(b))
            midiNotes.incrementAndGet()
            if (firstMidiNote.compareAndSet(false, true)) {
                ui.post { if (openId >= 0) status(openName + " · recebendo notas", true) }
            }
            return
        }

        when (command) {
            0xA0 -> {
                // Polyphonic Key Pressure: aplica aftertouch à nota de saída,
                // respeitando transposição e mapeamento físico dos pads.
                val mappedPad = mappedPhysicalPadIndex(inputChannel, a)
                    ?: if (drumMode) (0 until 16).firstOrNull { drumPads[it].note == a } else null
                val padChannel = inputChannel == 9 || mappedPad != null || drumMode
                val pressureChannel = if (padChannel) 9 else inputChannel
                val pressureNote = if (padChannel) mappedPad?.let { drumPadNote(it) } ?: a
                    else physicalOutputNotes[inputChannel][a].takeIf { it in 0..127 } ?: transformPhysicalNote(a)
                if (pressureNote in 0..127) NativeSynth.keyPressure(pressureChannel, pressureNote, b)
            }
            0xB0 -> {
                if (!handleMidiControlChange(inputChannel, a, b)) {
                    NativeSynth.cc(inputChannel, a, b)
                }
            }
            0xD0 -> {
                // Channel Pressure também atende controles configurados em aftertouch.
                NativeSynth.channelPressure(inputChannel, a)
            }
            0xE0 -> {
                val bend14 = (b shl 7) or a
                if (pendingWheelLearn == 1) {
                    pitchWheelChannel = inputChannel
                    pitchWheelController = -1
                    wheelPreferences.edit().putInt("pitch_channel", inputChannel)
                        .putInt("pitch_cc", -1).apply()
                    pendingWheelLearn = 0
                    ui.post {
                        pitchWheelLearnStatus?.text = "Pitch Bend MIDI · canal " + (inputChannel + 1) + " · aprendido"
                        Toast.makeText(this, "PITCH aprendido", Toast.LENGTH_SHORT).show()
                    }
                }
                applyPitchWheel(inputChannel, bend14)
            }
        }
    }

    private val midiCallback = object : MidiManager.DeviceCallback() {
        override fun onDeviceAdded(device: MidiDeviceInfo) {
            triedDevices.remove(device.id)
            scheduleMidiReconnect()
            // O MIDI e o USB Audio são interfaces independentes. Reconsulta as
            // duas listas sem depender de uma reinicialização do aplicativo.
            ui.postDelayed({ if (!activityDestroyed) onAudioDevicesChanged() }, 180L)
        }

        override fun onDeviceRemoved(device: MidiDeviceInfo) {
            midiConnectionGeneration += 1
            if (device.id == openId) {
                closeMidi()
                firstMidiNote.set(false)
                status("SMK desconectado · áudio interno continua ativo", true)
            } else if (device.id == openingId) {
                openingId = -1
            }
            triedDevices.remove(device.id)
            scheduleMidiReconnect()
            ui.postDelayed({ if (!activityDestroyed) onAudioDevicesChanged() }, 180L)
        }
    }

    private fun scheduleMidiReconnect(resetAttempts: Boolean = true) {
        if (activityDestroyed || !midiStarted) return
        if (resetAttempts) midiReconnectAttempts = 0
        ui.removeCallbacks(midiReconnectTask)
        ui.postDelayed(midiReconnectTask, 350L)
    }

    private fun startMidi() {
        if (midiStarted) return
        val manager = getSystemService(MIDI_SERVICE) as? MidiManager
        if (manager == null) {
            status("Áudio pronto · conecte o SMK-37 via USB / MIDI", true)
            return
        }
        midiStarted = true
        midi = manager
        manager.registerDeviceCallback(midiCallback, ui)
        connectAvailableMidi()
        scheduleMidiReconnect()
    }

    private fun connectAvailableMidi() {
        if (openId >= 0 || openingId >= 0) return
        val manager = midi ?: return
        val candidates = manager.devices
            .filter { info ->
                val deviceName = info.properties.getString(MidiDeviceInfo.PROPERTY_NAME) ?: ""
                info.outputPortCount > 0 &&
                    !triedDevices.contains(info.id) &&
                    !deviceName.contains("private", ignoreCase = true)
            }
            .sortedWith(
                compareBy<MidiDeviceInfo> {
                    when (it.type) {
                        MidiDeviceInfo.TYPE_USB -> 0
                        MidiDeviceInfo.TYPE_BLUETOOTH -> 1
                        else -> 2
                    }
                }.thenBy {
                    val name = it.properties.getString(MidiDeviceInfo.PROPERTY_NAME) ?: ""
                    if (isSmkName(name)) 0 else 1
                }
            )
        val next = candidates.firstOrNull()
        if (next == null) {
            status("Áudio pronto · conecte um teclado MIDI ou use o teclado virtual", true)
            return
        }
        openMidi(next)
    }

    private fun openMidi(deviceInfo: MidiDeviceInfo) {
        if (openId >= 0 || openingId >= 0 || deviceInfo.outputPortCount == 0) return
        val attemptGeneration = midiConnectionGeneration
        openingId = deviceInfo.id
        midi?.openDevice(deviceInfo, { device ->
            if (attemptGeneration != midiConnectionGeneration || openingId != deviceInfo.id) {
                device?.close()
                return@openDevice
            }
            if (device == null) {
                triedDevices.add(deviceInfo.id)
                openingId = -1
                scheduleMidiReconnect(resetAttempts = false)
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
                scheduleMidiReconnect(resetAttempts = false)
                return@openDevice
            }
            var ledInput: MidiInputPort? = null
            var ledInputName = ""
            val inputPorts = deviceInfo.ports
                .filter { it.type == MidiDeviceInfo.PortInfo.TYPE_INPUT }
                .sortedByDescending { it.name.contains("private", ignoreCase = true) }
            for (portInfo in inputPorts) {
                ledInput = device.openInputPort(portInfo.portNumber)
                if (ledInput != null) {
                    ledInputName = portInfo.name.ifBlank { "entrada ${portInfo.portNumber + 1}" }
                    break
                }
            }
            try {
                port.connect(receiver)
                openDev = device
                openPort = port
                midiLedInputPort = ledInput
                midiLedPortLabel = ledInputName.ifBlank { "nenhuma porta de entrada aberta" }
                midiLedInputPortCount = deviceInfo.inputPortCount
                midiLedOutputPortCount = deviceInfo.outputPortCount
                openId = deviceInfo.id
                openingId = -1
                midiReconnectAttempts = 0
                ui.removeCallbacks(midiReconnectTask)
                openName = deviceInfo.properties.getString(MidiDeviceInfo.PROPERTY_NAME) ?: "Teclado MIDI"
                updateMidiConnectionDetails(deviceInfo)
                status(openName + " conectado · aguardando notas", true)
                val openingPrivateRgb = connectPrivateSmkRgbPort(deviceInfo.id)
                if (!openingPrivateRgb &&
                    midiLedPreferences.getBoolean("smk_rgb_v016_confirmed", false) &&
                    supportsSmkPhysicalRgb()) {
                    onSmkRgbConnectionReady()
                }
                val otherMidiDevices = midi?.devices.orEmpty()
                    .filter { it.id != deviceInfo.id }
                    .joinToString(" | ") { info ->
                        val name = info.properties.getString(MidiDeviceInfo.PROPERTY_NAME) ?: "MIDI"
                        "$name (IN:${info.inputPortCount}, OUT:${info.outputPortCount})"
                    }
                if (otherMidiDevices.isNotBlank()) {
                    midiConnectionDetails += " · auxiliares: $otherMidiDevices"
                }
            } catch (_: Exception) {
                try { ledInput?.close() } catch (_: Exception) { }
                port.close()
                device.close()
                triedDevices.add(deviceInfo.id)
                openingId = -1
                scheduleMidiReconnect(resetAttempts = false)
            }
        }, ui)
    }



    private fun isSmkName(name: String): Boolean =
        name.lowercase(Locale.US).filter { it.isLetterOrDigit() }.contains("smk37")

    private fun updateMidiConnectionDetails(info: MidiDeviceInfo) {
        val portSummary = info.ports.joinToString(" · ") { portInfo ->
            val direction = if (portInfo.type == MidiDeviceInfo.PortInfo.TYPE_INPUT) "IN" else "OUT"
            val portName = portInfo.name.ifBlank { "MIDI" }
            "$direction ${portInfo.portNumber + 1}: $portName"
        }
        midiConnectionDetails =
            "${openName} · ${portSummary.ifBlank { "sem nomes de porta" }} · RGB: $midiLedPortLabel"
    }

    /**
     * Alguns drivers expõem a porta de controle como um segundo dispositivo "SMK-37 Pro-Private".
     * Procura essa porta separadamente, sem substituir a saída MIDI que recebe as notas do teclado.
     */
    private fun connectPrivateSmkRgbPort(mainDeviceId: Int): Boolean {
        val manager = midi ?: return false
        val candidates = manager.devices.filter { candidate ->
            val candidateName = candidate.properties.getString(MidiDeviceInfo.PROPERTY_NAME) ?: ""
            candidate.id != mainDeviceId && candidate.inputPortCount > 0 &&
                isSmkName(candidateName) &&
                (candidateName.contains("private", ignoreCase = true) ||
                    candidate.ports.any {
                        it.type == MidiDeviceInfo.PortInfo.TYPE_INPUT &&
                            it.name.contains("private", ignoreCase = true)
                    })
        }
        val target = candidates.firstOrNull() ?: return false

        manager.openDevice(target, { device ->
            if (device == null || openId != mainDeviceId) {
                device?.close()
                return@openDevice
            }
            val inputPorts = target.ports
                .filter { it.type == MidiDeviceInfo.PortInfo.TYPE_INPUT }
                .sortedByDescending { it.name.contains("private", ignoreCase = true) }
            var newInput: MidiInputPort? = null
            var newLabel = ""
            for (portInfo in inputPorts) {
                newInput = device.openInputPort(portInfo.portNumber)
                if (newInput != null) {
                    newLabel = portInfo.name.ifBlank { "entrada privada ${portInfo.portNumber + 1}" }
                    break
                }
            }
            if (newInput == null) {
                device.close()
                return@openDevice
            }
            try {
                if (midiLedDevice != null) {
                    midiLedInputPort?.close()
                    midiLedDevice?.close()
                } else {
                    midiLedInputPort?.close()
                }
                midiLedDevice = device
                midiLedInputPort = newInput
                midiLedPortLabel = "${newLabel} · Private"
                midiLedInputPortCount = target.inputPortCount
                midiLedOutputPortCount = target.outputPortCount
                midiConnectionDetails =
                    "${openName} · porta RGB separada: ${midiLedPortLabel} · ${midiLedInputPortCount} entrada(s)"
                if (midiLedPreferences.getBoolean("smk_rgb_v016_confirmed", false)) {
                    onSmkRgbConnectionReady()
                }
            } catch (_: Exception) {
                try { newInput.close() } catch (_: Exception) { }
                device.close()
            }
        }, ui)
        return true
    }

    // RGB físico usa SysEx reverso. O caminho foi verificado no Pro stock v15;
    // a compatibilidade com V016 é experimental e precisa ser confirmada no próprio teclado.
    private fun isSmk37DeviceConnected(): Boolean =
        openId >= 0 && isSmkName(openName)

    private fun supportsSmkPhysicalRgb(): Boolean =
        isSmk37DeviceConnected() && midiLedInputPort != null

    private fun smkHardwarePadColor(index: Int): Int =
        midiLedPreferences.getInt("physical_pad_${index}_color", drumPads[index].color)

    private fun setSmkHardwarePadColor(index: Int, color: Int) {
        if (index !in 0 until 16) return
        stopSmkPhysicalRgbAnimation()
        midiLedPreferences.edit()
            .putBoolean("smk_rgb_animation_auto_start", false)
            .putInt("physical_pad_" + index + "_color", color)
            .apply()
        customPadColors[index] = color
        padPreferences.edit().putInt("pad_" + index + "_color", color).apply()
        renderGrid()
        requestPhysicalPadColor(index, color)
    }

    private fun requestPhysicalPadColor(index: Int, color: Int) {
        if (!isSmk37DeviceConnected()) {
            AlertDialog.Builder(this)
                .setTitle("SMK-37 NÃO CONECTADO")
                .setMessage(
                    "O Keys Worship ainda não detectou o controlador SMK-37 pela conexão MIDI. " +
                    "Conecte o teclado por USB e confira o status da conexão antes de enviar as cores."
                )
                .setPositiveButton("OK", null)
                .show()
            return
        }
        if (midiLedInputPort == null) {
            AlertDialog.Builder(this)
                .setTitle("PORTA MIDI DE ENTRADA NÃO DISPONÍVEL")
                .setMessage(
                    "${midiConnectionDetails}\n\n" +
                    "O teclado está conectado para receber notas, mas o Android não disponibilizou uma porta MIDI de entrada para enviar as alterações RGB. " +
                    "Sem essa porta, o app não consegue comandar as luzes físicas."
                )
                .setPositiveButton("OK", null)
                .show()
            return
        }
        val applyColor = {
            enqueueSmkPadColor(index, color)
            Toast.makeText(this, "Cor enviada para o pad físico ${index + 1}.", Toast.LENGTH_SHORT).show()
        }
        confirmSmkRgbAndRun(applyColor)
    }

    private fun confirmSmkRgbAndRun(onConfirmed: () -> Unit) {
        if (midiLedPreferences.getBoolean("smk_rgb_v016_confirmed", false)) {
            onConfirmed()
            return
        }
        AlertDialog.Builder(this)
            .setTitle("COMPATIBILIDADE RGB DO SMK-37")
            .setMessage(
                "Você informou que seu SMK-37 Pro está no firmware V016. O envio RGB usa um protocolo SysEx reverso, não documentado oficialmente, que foi verificado no firmware original v15; ainda precisamos confirmar a resposta do V016 no próprio teclado. " +
                "Os efeitos enviam poucas alterações por vez, com intervalos conservadores, e pausam enquanto há notas físicas pressionadas. " +
                "As cores podem voltar ao padrão quando o teclado for desligado. Deseja testar?"
            )
            .setNegativeButton("CANCELAR", null)
            .setPositiveButton("TESTAR NO V16") { _, _ ->
                midiLedPreferences.edit()
                    .putBoolean("rgb_protocol_confirmed", true)
                    .putBoolean("smk_rgb_v016_confirmed", true)
                    .apply()
                onConfirmed()
            }
            .show()
    }

    private fun testSmkRgbPadOne() {
        if (!supportsSmkPhysicalRgb()) {
            midiLedLastTestStatus = "Falhou: porta MIDI Private não encontrada ou não aberta"
            AlertDialog.Builder(this).setTitle("TESTE RGB NÃO DISPONÍVEL")
                .setMessage("$midiConnectionDetails\n\nA porta Private precisa aparecer como entrada MIDI para o app enviar SysEx.")
                .setPositiveButton("OK", null).show()
            return
        }
        confirmSmkRgbAndRun {
            midiLedQueue.clear()
            val before = midiLedSentMessages
            midiLedLastError = "nenhum erro"
            midiLedLastTestStatus = "Enviando vermelho fixo para o pad 1"
            enqueueSmkPadColor(0, Color.rgb(255, 32, 32))
            ui.postDelayed({
                val sent = midiLedSentMessages - before
                midiLedLastTestStatus = "Pad 1: $sent/3 mensagens aceitas pela API MIDI Android; sem confirmação de hardware"
                AlertDialog.Builder(this)
                    .setTitle("RESULTADO DO TESTE RGB")
                    .setMessage("Porta: $midiLedPortLabel\nMensagens aceitas: $sent de 3\nÚltimo tamanho: $midiLedLastBytes bytes\nErro: $midiLedLastError\n\nO envio aceito pelo Android não comprova que o firmware V016 aplicou a cor.")
                    .setPositiveButton("OK", null).show()
            }, 350L)
        }
    }

    private fun showSmkPhysicalColorsDialog() {
        val panel = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(14), dp(8), dp(14), dp(12))
        }
        val connectionText = label(
            if (supportsSmkPhysicalRgb()) "SMK-37 conectado · envio RGB disponível"
            else if (isSmk37DeviceConnected()) "SMK detectado, mas sem porta MIDI de entrada para RGB"
            else "Aguardando conexão MIDI do SMK-37",
            11,
            if (supportsSmkPhysicalRgb()) Color.parseColor("#50D69A") else Color.parseColor("#E6B85C"),
            true
        )
        panel.addView(connectionText, LinearLayout.LayoutParams(-1, -2).apply {
            bottomMargin = dp(5)
        })
        panel.addView(label(midiConnectionDetails, 9, muted, false).apply {
            setPadding(0, 0, 0, dp(8))
        })
        panel.addView(Button(this).apply {
            text = "TESTAR RGB · PAD 1 (VERMELHO)"
            isAllCaps = false
            setOnClickListener { testSmkRgbPadOne() }
        }, LinearLayout.LayoutParams(-1, dp(44)).apply { bottomMargin = dp(8) })

        panel.addView(label(
            "Pads físicos na mesma disposição do SMK-37: fileira superior 01–08 e fileira inferior 09–16. Você pode espelhar as cores-base do app neste teclado.",
            10, Color.WHITE, false
        ).apply { setPadding(0, 0, 0, dp(7)) })

        val syncVirtualColors = Switch(this).apply {
            text = "Manter cores do app sincronizadas com o SMK-37"
            setTextColor(Color.WHITE)
            isChecked = midiLedPreferences.getBoolean("sync_virtual_pad_colors", false)
            setOnCheckedChangeListener { _, enabled ->
                midiLedPreferences.edit().putBoolean("sync_virtual_pad_colors", enabled).apply()
                if (enabled) applyVirtualPadColorsToSmk()
            }
        }
        panel.addView(syncVirtualColors, LinearLayout.LayoutParams(-1, dp(44)).apply {
            bottomMargin = dp(3)
        })

        panel.addView(tile("SINCRONIZAR AS 16 CORES DO APP AGORA", 10).apply {
            background = rounded(Color.parseColor("#173D55"), Color.parseColor("#38B8E3"), 1, 10)
            setOnClickListener { applyVirtualPadColorsToSmk() }
        }, LinearLayout.LayoutParams(-1, dp(40)).apply { bottomMargin = dp(5) })

        panel.addView(tile("✦  ABRIR GALERIA DE ANIMAÇÕES RGB", 10).apply {
            background = rounded(Color.parseColor("#203B55"), Color.parseColor("#46C8E8"), 1, 10)
            minHeight = dp(44)
            setOnClickListener { showSmkPhysicalAnimationGallery() }
        }, LinearLayout.LayoutParams(-1, dp(44)).apply {
            bottomMargin = dp(7)
        })

        panel.addView(label(
            "Os efeitos acontecem nos LEDs físicos. O envio é gradual e pausado durante notas pressionadas para priorizar a execução musical. A velocidade real depende da resposta do firmware V016.",
            9, Color.parseColor("#E8BD71"), false
        ).apply { setPadding(0, 0, 0, dp(9)) })

        val grid = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        for (rowIndex in 0 until 2) {
            val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
            for (column in 0 until 8) {
                val index = rowIndex * 8 + column
                val color = smkHardwarePadColor(index)
                val pad = tile(String.format(Locale.US, "%02d", index + 1), 9).apply {
                    background = GradientDrawable(
                        GradientDrawable.Orientation.TL_BR,
                        intArrayOf(shadeColor(color, 1.18f), shadeColor(color, 0.62f))
                    ).apply {
                        cornerRadius = dp(8).toFloat()
                        setStroke(dp(2), Color.WHITE)
                    }
                    setTextColor(Color.WHITE)
                    setPadding(dp(1), dp(4), dp(1), dp(4))
                    contentDescription = "Pad físico ${index + 1}"
                    setOnClickListener {
                        showSmkHardwarePadColorPicker(index)
                    }
                }
                row.addView(pad, LinearLayout.LayoutParams(0, dp(54), 1f).apply {
                    setMargins(dp(2), dp(3), dp(2), dp(3))
                })
            }
            grid.addView(row)
        }
        panel.addView(grid)

        val applyAll = tile("APLICAR UMA COR AOS 16 PADS", 10).apply {
            background = rounded(Color.parseColor("#29213F"), Color.parseColor("#9164F7"), 1, 10)
            setPadding(dp(8), dp(6), dp(8), dp(6))
            setOnClickListener { showSmkApplyAllColorPicker() }
        }
        panel.addView(applyAll, LinearLayout.LayoutParams(-1, dp(42)).apply {
            topMargin = dp(8)
        })

        val refresh = tile("REENVIAR CORES SALVAS AO TECLADO", 9).apply {
            background = rounded(Color.parseColor("#1C2836"), 0, 0, 10)
            setOnClickListener {
                if (!supportsSmkPhysicalRgb()) {
                    requestPhysicalPadColor(0, smkHardwarePadColor(0))
                    return@setOnClickListener
                }
                confirmSmkRgbAndRun { applySavedSmkPadColors() }
            }
        }
        panel.addView(refresh, LinearLayout.LayoutParams(-1, dp(38)).apply {
            topMargin = dp(6)
        })

        AlertDialog.Builder(this)
            .setTitle("ILUMINAÇÃO DO SMK-37 · PADS FÍSICOS")
            .setView(ScrollView(this).apply { addView(panel) })
            .setPositiveButton("FECHAR", null)
            .show()
    }

    private data class SmkRgbAnimationOption(
        val mode: Int,
        val title: String,
        val description: String
    )

    private val smkRgbAnimationOptions = listOf(
        SmkRgbAnimationOption(0, "Desligado", "Mantém as cores-base salvas nos 16 pads."),
        SmkRgbAnimationOption(1, "Arco-íris contínuo", "Todos os pads mudam de cor juntos, com o espectro deslizando sem parar."),
        SmkRgbAnimationOption(2, "Cometa vai e volta", "Um ponto brilhante cruza os 16 pads e retorna com um rastro colorido."),
        SmkRgbAnimationOption(3, "Respiração", "Todos os pads apagam suavemente e voltam a acender em conjunto."),
        SmkRgbAnimationOption(4, "Onda luminosa", "Uma onda de brilho percorre os pads, criando faixas que acendem e diminuem."),
        SmkRgbAnimationOption(5, "Pulso alternado", "Grupos pares e ímpares se alternam, apagando e acendendo em ritmo.")
    )

    private fun showSmkPhysicalAnimationGallery() {
        var selectedMode = midiLedPreferences.getInt("smk_rgb_animation_mode", 1).coerceIn(0, 5)
        var selectedSpeed = midiLedPreferences.getInt("smk_rgb_animation_speed", 3).coerceIn(1, 5)
        var autoStart = midiLedPreferences.getBoolean("smk_rgb_animation_auto_start", true)

        val content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(14), dp(8), dp(14), dp(12))
        }
        content.addView(label(
            if (supportsSmkPhysicalRgb()) "SMK-37 conectado · efeitos disponíveis"
            else "Configure o efeito agora; ele começará quando o SMK-37 for conectado e a porta RGB estiver disponível.",
            10,
            if (supportsSmkPhysicalRgb()) Color.parseColor("#50D69A") else Color.parseColor("#E6B85C"),
            true
        ).apply { setPadding(dp(2), 0, dp(2), dp(8)) })

        content.addView(label(
            "Escolha um efeito para os 16 LEDs físicos. A descrição explica o movimento; o teclado recebe as mudanças gradualmente.",
            9, muted, false
        ).apply { setPadding(dp(2), 0, dp(2), dp(9)) })

        val optionViews = mutableListOf<Pair<Int, TextView>>()
        val description = label("", 9, muted, false).apply {
            setPadding(dp(4), dp(7), dp(4), dp(8))
        }
        fun refreshOptions() {
            val option = smkRgbAnimationOptions.first { it.mode == selectedMode }
            description.text = option.title.uppercase(Locale.ROOT) + " · " + option.description
            optionViews.forEach { (mode, view) ->
                val active = mode == selectedMode
                view.background = if (active)
                    rounded(Color.parseColor("#24465C"), Color.parseColor("#59CBEA"), 2, 11)
                else rounded(Color.parseColor("#182637"), Color.parseColor("#30445B"), 1, 11)
                view.setTextColor(if (active) Color.WHITE else Color.parseColor("#D8E3F0"))
                view.text = (if (active) "✓  " else "") +
                    smkRgbAnimationOptions.first { it.mode == mode }.title.uppercase(Locale.ROOT)
            }
        }

        for (chunk in smkRgbAnimationOptions.chunked(2)) {
            val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
            chunk.forEach { option ->
                val button = tile(option.title.uppercase(Locale.ROOT), 9).apply {
                    gravity = Gravity.CENTER
                    minHeight = dp(46)
                    setOnClickListener {
                        selectedMode = option.mode
                        refreshOptions()
                    }
                }
                optionViews.add(option.mode to button)
                row.addView(button, LinearLayout.LayoutParams(0, dp(48), 1f).apply {
                    setMargins(dp(3), dp(3), dp(3), dp(3))
                })
            }
            if (chunk.size == 1) row.addView(View(this), LinearLayout.LayoutParams(0, dp(48), 1f))
            content.addView(row)
        }
        content.addView(description)
        refreshOptions()

        val speedHeader = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val speedLabel = label("VELOCIDADE", 10, Color.WHITE, true)
        val speedValue = label(selectedSpeed.toString() + "/5", 10, Color.parseColor("#69D5EF"), true)
        speedHeader.addView(speedLabel, LinearLayout.LayoutParams(0, dp(24), 1f))
        speedHeader.addView(speedValue)
        content.addView(speedHeader, LinearLayout.LayoutParams(-1, dp(27)).apply {
            topMargin = dp(4)
        })
        content.addView(SeekBar(this).apply {
            max = 4
            progress = selectedSpeed - 1
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(bar: SeekBar?, progress: Int, fromUser: Boolean) {
                    selectedSpeed = progress + 1
                    speedValue.text = selectedSpeed.toString() + "/5"
                }
                override fun onStartTrackingTouch(bar: SeekBar?) {}
                override fun onStopTrackingTouch(bar: SeekBar?) {}
            })
        }, LinearLayout.LayoutParams(-1, dp(46)))

        val autoStartSwitch = Switch(this).apply {
            text = "Iniciar automaticamente ao conectar o SMK-37"
            setTextColor(Color.WHITE)
            isChecked = autoStart
            setOnCheckedChangeListener { _, checked -> autoStart = checked }
        }
        content.addView(autoStartSwitch, LinearLayout.LayoutParams(-1, dp(46)).apply {
            topMargin = dp(5)
        })
        content.addView(label(
            "Por segurança, o app envia a cor de um ou dois pads por vez. Se você começar a tocar, a fila RGB pausa e retoma quando as notas forem liberadas.",
            9, Color.parseColor("#A7B7C8"), false
        ).apply { setPadding(dp(2), dp(6), dp(2), 0) })

        val scroll = ScrollView(this).apply {
            isFillViewport = true
            isVerticalScrollBarEnabled = false
            addView(content, android.view.ViewGroup.LayoutParams(-1, -2))
        }
        val dialog = AlertDialog.Builder(this)
            .setTitle("SMK-37 · ANIMAÇÕES RGB")
            .setView(scroll)
            .setNegativeButton("CANCELAR", null)
            .setPositiveButton("APLICAR", null)
            .create()
        dialog.setOnShowListener {
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                smkRgbAnimationMode = selectedMode
                smkRgbAnimationSpeed = selectedSpeed
                midiLedPreferences.edit()
                    .putInt("smk_rgb_animation_mode", selectedMode)
                    .putInt("smk_rgb_animation_speed", selectedSpeed)
                    .putBoolean("smk_rgb_animation_auto_start", autoStart)
                    .apply()

                if (selectedMode == 0) {
                    stopSmkPhysicalRgbAnimation()
                    if (supportsSmkPhysicalRgb()) applySavedSmkPadColors()
                    Toast.makeText(this, "Animações RGB físicas desativadas.", Toast.LENGTH_SHORT).show()
                    dialog.dismiss()
                    return@setOnClickListener
                }
                if (!supportsSmkPhysicalRgb()) {
                    stopSmkPhysicalRgbAnimation()
                    Toast.makeText(
                        this,
                        "Efeito salvo. Ele começará quando o SMK-37 estiver conectado com a porta RGB disponível.",
                        Toast.LENGTH_LONG
                    ).show()
                    dialog.dismiss()
                    return@setOnClickListener
                }
                confirmSmkRgbAndRun {
                    startSmkPhysicalRgbAnimation()
                    Toast.makeText(
                        this,
                        "Animação física aplicada: " + smkRgbAnimationOptions.first { it.mode == selectedMode }.title,
                        Toast.LENGTH_SHORT
                    ).show()
                }
                dialog.dismiss()
            }
        }
        dialog.show()
    }

    private fun loadSmkPhysicalRgbAnimationSettings() {
        smkRgbAnimationMode = midiLedPreferences.getInt("smk_rgb_animation_mode", 1).coerceIn(0, 5)
        smkRgbAnimationSpeed = midiLedPreferences.getInt("smk_rgb_animation_speed", 3).coerceIn(1, 5)
    }

    private fun onSmkRgbConnectionReady() {
        if (!supportsSmkPhysicalRgb() ||
            !midiLedPreferences.getBoolean("smk_rgb_v016_confirmed", false)) return
        loadSmkPhysicalRgbAnimationSettings()
        val autoStart = midiLedPreferences.getBoolean("smk_rgb_animation_auto_start", true)
        if (autoStart && smkRgbAnimationMode != 0) {
            startSmkPhysicalRgbAnimation()
        } else {
            stopSmkPhysicalRgbAnimation()
            applySavedSmkPadColors()
        }
    }

    private fun resumeSmkPhysicalRgbAnimationIfEnabled() {
        if (!supportsSmkPhysicalRgb() ||
            !midiLedPreferences.getBoolean("smk_rgb_v016_confirmed", false)) return
        loadSmkPhysicalRgbAnimationSettings()
        if (midiLedPreferences.getBoolean("smk_rgb_animation_auto_start", true) &&
            smkRgbAnimationMode != 0 && !smkRgbAnimationRunning) {
            startSmkPhysicalRgbAnimation()
        }
    }

    private fun startSmkPhysicalRgbAnimation() {
        if (!supportsSmkPhysicalRgb()) return
        loadSmkPhysicalRgbAnimationSettings()
        if (smkRgbAnimationMode == 0) {
            stopSmkPhysicalRgbAnimation()
            return
        }
        midiLedQueue.clear()
        smkRgbAnimationRunning = true
        smkRgbAnimationStep = 0
        smkRgbAnimationCycle = 0
        smkRgbAnimationStartedAt = android.os.SystemClock.elapsedRealtime()
        smkRgbPreviousChasePad = -1
        ui.removeCallbacks(smkRgbAnimationTask)
        ui.postDelayed(smkRgbAnimationTask, 60L)
    }

    private fun stopSmkPhysicalRgbAnimation() {
        smkRgbAnimationRunning = false
        ui.removeCallbacks(smkRgbAnimationTask)
    }

    private fun hasPhysicalNotesHeldForRgb(): Boolean {
        synchronized(this) {
            for (channel in 0 until 16) {
                if (physicalHeldNotes[channel].any { it }) return true
                if (physicalPadActiveOutputNotes[channel].any { it != -1 }) return true
            }
        }
        return false
    }

    private fun queueSmkPadColor(pad: Int, color: Int) {
        if (pad !in 0..15) return
        val rgb = intArrayOf(Color.red(color), Color.green(color), Color.blue(color))
        for (component in 0..2) {
            midiLedQueue.addLast(encodeSmkRgbMessage(pad, component, rgb[component]))
        }
    }

    // Intervalo entre quadros completos; a fila também controla o ritmo de cada SysEx.
    private fun smkRgbAnimationIntervalMs(): Long = when (smkRgbAnimationSpeed) {
        1 -> 180L
        2 -> 110L
        3 -> 60L
        4 -> 25L
        else -> 10L
    }

    private fun smkRgbMessageIntervalMs(): Long = when (smkRgbAnimationSpeed) {
        1 -> 40L
        2 -> 28L
        3 -> 20L
        4 -> 14L
        else -> 10L
    }

    private fun smkRgbColor(hue: Float, saturation: Float = 0.92f, value: Float = 1f): Int =
        Color.HSVToColor(floatArrayOf(((hue % 360f) + 360f) % 360f, saturation, value))

    private fun scaleSmkRgbColor(color: Int, scale: Float): Int = Color.rgb(
        (Color.red(color) * scale).toInt().coerceIn(0, 255),
        (Color.green(color) * scale).toInt().coerceIn(0, 255),
        (Color.blue(color) * scale).toInt().coerceIn(0, 255)
    )

    private fun tickSmkPhysicalRgbAnimation() {
        if (!smkRgbAnimationRunning) return
        if (activityDestroyed || !activityVisible || !supportsSmkPhysicalRgb()) {
            stopSmkPhysicalRgbAnimation()
            return
        }
        if (smkRgbAnimationMode == 0) {
            stopSmkPhysicalRgbAnimation()
            return
        }
        if (hasPhysicalNotesHeldForRgb() || midiLedSending || !midiLedQueue.isEmpty()) {
            ui.removeCallbacks(smkRgbAnimationTask)
            ui.postDelayed(smkRgbAnimationTask, 140L)
            return
        }

        val elapsedSeconds =
            (android.os.SystemClock.elapsedRealtime() - smkRgbAnimationStartedAt).coerceAtLeast(0L) / 1000f
        val frame = smkRgbAnimationCycle
        val cometPhase = frame % 30
        val cometHead = if (cometPhase <= 15) cometPhase else 30 - cometPhase
        val updates = ArrayList<Pair<Int, Int>>(16)

        // Cada quadro atualiza os 16 pads: não espera uma volta inteira para animar só um LED.
        for (index in 0 until 16) {
            val baseColor = smkHardwarePadColor(index)
            val animatedColor = when (smkRgbAnimationMode) {
                1 -> {
                    val hue = index * (360f / 16f) + elapsedSeconds * 54f
                    smkRgbColor(hue, 0.96f, 1f)
                }
                2 -> {
                    val distance = kotlin.math.abs(index - cometHead)
                    val brightness = when (distance) {
                        0 -> 1f
                        1 -> 0.68f
                        2 -> 0.38f
                        3 -> 0.16f
                        else -> 0.035f
                    }
                    smkRgbColor(188f + elapsedSeconds * 65f, 0.98f, brightness)
                }
                3 -> {
                    val pulse = (kotlin.math.sin(elapsedSeconds * 2.4f) + 1f) * 0.5f
                    scaleSmkRgbColor(baseColor, 0.06f + pulse * 0.94f)
                }
                4 -> {
                    val wave = (kotlin.math.sin(elapsedSeconds * 2.3f - index * 0.58f) + 1f) * 0.5f
                    scaleSmkRgbColor(baseColor, 0.05f + wave * 0.95f)
                }
                5 -> {
                    val offset = if (index % 2 == 0) 0f else Math.PI.toFloat()
                    val pulse = (kotlin.math.sin(elapsedSeconds * 3.6f + offset) + 1f) * 0.5f
                    scaleSmkRgbColor(baseColor, 0.04f + pulse * 0.96f)
                }
                else -> baseColor
            }
            updates.add(index to animatedColor)
        }

        // Atualiza no máximo dois pads por quadro (6 SysEx), em vez de enfileirar
        // 48 mensagens a cada tick. A fila consegue esvaziar e a animação progride.
        val firstPad = (smkRgbAnimationCycle * 2) % 16
        val secondPad = (firstPad + 1) % 16
        updates.filter { it.first == firstPad || it.first == secondPad }
            .forEach { (pad, color) -> queueSmkPadColor(pad, color) }
        smkRgbAnimationStep = (smkRgbAnimationStep + 1) % 16
        smkRgbAnimationCycle += 1
        drainSmkRgbQueue()
    }

    private fun showSmkHardwarePadColorPicker(index: Int) {
        lateinit var dialog: AlertDialog
        val panel = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(14), dp(8), dp(14), dp(10))
        }
        panel.addView(label(
            "PAD FÍSICO ${index + 1} · SMK-37",
            12, Color.WHITE, true
        ).apply { setPadding(0, 0, 0, dp(8)) })

        for (colors in padColorPalette.chunked(4)) {
            val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
            for ((name, color) in colors) {
                val selected = smkHardwarePadColor(index) == color
                val chip = tile("●\n$name", 9).apply {
                    background = GradientDrawable(
                        GradientDrawable.Orientation.TL_BR,
                        intArrayOf(shadeColor(color, 1.15f), shadeColor(color, 0.68f))
                    ).apply {
                        cornerRadius = dp(10).toFloat()
                        setStroke(dp(if (selected) 3 else 1),
                            if (selected) Color.WHITE else shadeColor(color, 1.25f))
                    }
                    setOnClickListener {
                        setSmkHardwarePadColor(index, color)
                        dialog.dismiss()
                    }
                }
                row.addView(chip, LinearLayout.LayoutParams(0, dp(54), 1f).apply {
                    setMargins(dp(3), dp(3), dp(3), dp(3))
                })
            }
            panel.addView(row)
        }
        dialog = AlertDialog.Builder(this)
            .setTitle("COR DO PAD FÍSICO ${index + 1}")
            .setView(panel)
            .setNegativeButton("FECHAR", null)
            .create()
        dialog.show()
    }

    private fun showSmkApplyAllColorPicker() {
        val choices = padColorPalette.map { it.first }.toTypedArray()
        AlertDialog.Builder(this)
            .setTitle("COR PARA OS 16 PADS FÍSICOS")
            .setItems(choices) { _, selected ->
                val color = padColorPalette[selected].second
                val hardwareEditor = midiLedPreferences.edit()
                val appEditor = padPreferences.edit()
                for (index in 0 until 16) {
                    hardwareEditor.putInt("physical_pad_" + index + "_color", color)
                    appEditor.putInt("pad_" + index + "_color", color)
                    customPadColors[index] = color
                }
                hardwareEditor.apply()
                appEditor.apply()
                renderGrid()
                if (!supportsSmkPhysicalRgb()) {
                    requestPhysicalPadColor(0, color)
                    return@setItems
                }
                confirmSmkRgbAndRun {
                    applySavedSmkPadColors()
                    Toast.makeText(this, "Enviando cor para os 16 pads físicos...", Toast.LENGTH_LONG).show()
                }
            }
            .setNegativeButton("CANCELAR", null)
            .show()
    }

    private fun encodeSmkRgbMessage(pad: Int, component: Int, value: Int): ByteArray {
        require(pad in 0..15 && component in 0..2 && value in 0..255)
        val address = 0x11B + pad * 74 + component
        val body = intArrayOf(
            0x05,
            address and 0xFF,
            (address shr 8) and 0xFF,
            (address shr 16) and 0xFF,
            (address shr 24) and 0xFF,
            0x01, 0x00, 0x00, value
        )
        val checksum = body.sum().inv() and 0xFF
        val raw = intArrayOf(0x00, 0x59, 0x22, 0x09, 0x00, 0x00) + body + intArrayOf(checksum)
        val packed = ArrayList<Byte>()
        var accumulator = 0
        var bits = 0
        for (byteValue in raw) {
            accumulator = accumulator or ((byteValue and 0xFF) shl bits)
            bits += 8
            while (bits >= 7) {
                packed.add((accumulator and 0x7F).toByte())
                accumulator = accumulator ushr 7
                bits -= 7
            }
        }
        if (bits > 0) packed.add((accumulator and 0x7F).toByte())
        return byteArrayOf(0xF0.toByte()) + packed.toByteArray() + byteArrayOf(0xF7.toByte())
    }

    private fun enqueueSmkPadColor(pad: Int, color: Int) {
        if (!supportsSmkPhysicalRgb()) return
        queueSmkPadColor(pad, color)
        drainSmkRgbQueue()
    }

    private fun applySavedSmkPadColors() {
        if (!supportsSmkPhysicalRgb()) return
        // Descarta atualizações antigas para que a configuração mais recente prevaleça.
        midiLedQueue.clear()
        // Cores físicas possuem armazenamento independente dos pads virtuais do app.
        for (pad in 0 until 16) {
            val color = smkHardwarePadColor(pad)
            val rgb = intArrayOf(Color.red(color), Color.green(color), Color.blue(color))
            for (component in 0..2) {
                midiLedQueue.addLast(encodeSmkRgbMessage(pad, component, rgb[component]))
            }
        }
        drainSmkRgbQueue()
    }

    private fun applyVirtualPadColorsToSmk() {
        if (!supportsSmkPhysicalRgb()) {
            AlertDialog.Builder(this)
                .setTitle("RGB DO SMK-37 INDISPONÍVEL")
                .setMessage(
                    midiConnectionDetails + "\n\nConecte o SMK-37 por USB e confirme que a porta privada RGB está disponível."
                )
                .setPositiveButton("OK", null)
                .show()
            return
        }
        confirmSmkRgbAndRun {
            midiLedQueue.clear()
            val preferences = midiLedPreferences.edit()
            for (pad in 0 until 16) {
                val color = padColor(pad)
                preferences.putInt("physical_pad_" + pad + "_color", color)
                val rgb = intArrayOf(Color.red(color), Color.green(color), Color.blue(color))
                for (component in 0..2) {
                    midiLedQueue.addLast(encodeSmkRgbMessage(pad, component, rgb[component]))
                }
            }
            preferences.apply()
            drainSmkRgbQueue()
            Toast.makeText(
                this,
                "Enviando as 16 cores-base ao SMK-37. A atualização leva alguns segundos.",
                Toast.LENGTH_LONG
            ).show()
        }
    }

    private fun syncVirtualPadColorToSmk(index: Int, color: Int) {
        if (index !in 0 until 16 ||
            !midiLedPreferences.getBoolean("sync_virtual_pad_colors", false)) return
        midiLedPreferences.edit()
            .putInt("physical_pad_" + index + "_color", color)
            .apply()
        if (supportsSmkPhysicalRgb()) {
            confirmSmkRgbAndRun { enqueueSmkPadColor(index, color) }
        }
    }

    private fun drainSmkRgbQueue() {
        if (midiLedSending) return
        if (midiLedQueue.isEmpty()) {
            if (smkRgbAnimationRunning) {
                ui.removeCallbacks(smkRgbAnimationTask)
                ui.postDelayed(smkRgbAnimationTask, smkRgbAnimationIntervalMs())
            }
            return
        }
        // A iluminação tem prioridade baixa: enquanto uma tecla ou pad físico estiver
        // pressionado, a fila RGB aguarda para não disputar o canal MIDI da performance.
        if (hasPhysicalNotesHeldForRgb()) {
            ui.postDelayed({ drainSmkRgbQueue() }, 140L)
            return
        }
        val message = midiLedQueue.removeFirst()
        val port = midiLedInputPort
        if (port == null) {
            midiLedQueue.clear()
            stopSmkPhysicalRgbAnimation()
            return
        }
        midiLedSending = true
        try {
            port.send(message, 0, message.size)
            midiLedSentMessages += 1
            midiLedLastBytes = message.size
            midiLedLastError = "nenhum erro"
        } catch (error: Exception) {
            midiLedLastError = error.message ?: error.javaClass.simpleName
            midiLedQueue.clear()
            midiLedSending = false
            stopSmkPhysicalRgbAnimation()
            Toast.makeText(this, "Não foi possível enviar RGB ao SMK-37.", Toast.LENGTH_LONG).show()
            return
        }
        // A fila continua serializada, mas o intervalo agora acompanha a velocidade escolhida.
        ui.postDelayed({
            midiLedSending = false
            drainSmkRgbQueue()
        }, smkRgbMessageIntervalMs())
    }

    private fun closeMidi() {
        midiConnectionGeneration += 1
        ui.removeCallbacks(midiReconnectTask)
        releasePhysicalMidiState()
        try {
            openPort?.disconnect(receiver)
            openPort?.close()
            midiLedInputPort?.close()
            openDev?.close()
        } catch (_: Exception) { }
        stopSmkPhysicalRgbAnimation()
        midiLedQueue.clear()
        midiLedSending = false
        midiLedInputPort = null
        try { midiLedDevice?.close() } catch (_: Exception) { }
        midiLedDevice = null
        midiLedInputPortCount = 0
        midiLedOutputPortCount = 0
        midiLedPortLabel = "porta RGB ainda não selecionada"
        midiConnectionDetails = "Nenhum controlador MIDI conectado"
        openPort = null
        openDev = null
        openId = -1
        openingId = -1
        openName = "Teclado MIDI"
    }

    override fun onResume() {
        super.onResume()
        if (activityDestroyed) return
        activityVisible = true
        updatePadAnimationLoop()
        resumeSmkPhysicalRgbAnimationIfEnabled()
        // Ao voltar do alternador de apps, solicita novamente foco de áudio e consulta
        // o backend; nativeInfo também aciona a recuperação caso o stream tenha parado.
        requestMusicAudioFocus()
        if (ready) {
            scheduleMidiReconnect()
            if (audioOutputSuspended.compareAndSet(true, false)) {
                // O onStop libera o endpoint USB. A retomada é serializada na mesma
                // executor de rotas para não competir com uma troca de dispositivo.
                try {
                    outputRouteExecutor.execute {
                        val resumed = try {
                            if (useAudioTrackBackend) startTabletAudioTrack()
                            else NativeSynth.resumeOutput()
                        } catch (_: Exception) { false }
                        ui.post {
                            if (!activityDestroyed && ready) {
                                if (resumed) {
                                    NativeSynth.gain(if (audioFocusScale > 0f) masterLevel * audioFocusScale else 0f)
                                    if (::info.isInitialized) info.text = NativeSynth.info()
                                    onAudioDevicesChanged()
                                    android.util.Log.i("KeysWorship", "Saída de áudio retomada ao voltar para o app")
                                } else {
                                    audioOutputSuspended.set(true)
                                    status("Não foi possível retomar o áudio · abra DIAGNÓSTICO", false)
                                }
                            }
                        }
                    }
                } catch (_: java.util.concurrent.RejectedExecutionException) {
                    audioOutputSuspended.set(true)
                }
            } else {
                NativeSynth.gain(if (audioFocusScale > 0f) masterLevel * audioFocusScale else 0f)
                if (::info.isInitialized) info.text = NativeSynth.info()
                onAudioDevicesChanged()
            }
        }
    }

    override fun onPause() {
        activityVisible = false
        stopPadAnimationLoop()
        stopSmkPhysicalRgbAnimation()
        clearPerformanceState()
        releasePhysicalMidiState()
        synthPianoKeyboard?.releaseAll()
        // Em segundo plano, o instrumento fica mudo e devolve o foco ao Android.
        // O motor compartilhado continua pronto para ser reativado em onResume.
        if (ready) {
            try { NativeSynth.gain(0f) } catch (_: Exception) { }
        }
        releaseMusicAudioFocus()
        super.onPause()
    }

    override fun onStop() {
        // Não deixe um stream USB silencioso continuar segurando a rota global
        // enquanto outro app (YouTube/música) está em primeiro plano.
        if (ready && audioOutputSuspended.compareAndSet(false, true)) {
            try {
                outputRouteExecutor.execute {
                    try {
                        if (useAudioTrackBackend) stopTabletAudioTrack()
                        else NativeSynth.suspendOutput()
                        android.util.Log.i("KeysWorship", "Saída suspensa em onStop; rota do Android liberada")
                    } catch (error: Exception) {
                        android.util.Log.e("KeysWorship", "Falha ao suspender saída em onStop", error)
                    }
                }
            } catch (_: java.util.concurrent.RejectedExecutionException) {
                audioOutputSuspended.set(false)
            }
        }
        super.onStop()
    }

    override fun onDestroy() {
        activityDestroyed = true
        activityVisible = false
        stopPadAnimationLoop()
        stopSmkPhysicalRgbAnimation()
        clearPerformanceState()
        synchronized(performanceClockLock) {
            performanceClockHandler?.removeCallbacksAndMessages(null)
            performanceClockHandler = null
            performanceClockThread?.quitSafely()
            performanceClockThread = null
        }
        outputRouteRequest.incrementAndGet()
        outputRouteExecutor.shutdownNow()
        diagnosticsExecutor.shutdownNow()
        if (recordingActive) stopRecording(false)
        synthPianoKeyboard?.releaseAll()
        sendTouchPitchBend(8192)
        sendTouchModulation(0)
        closeMidi()
        ui.removeCallbacks(midiReconnectTask)
        try { midi?.unregisterDeviceCallback(midiCallback) } catch (_: Exception) { }
        ui.removeCallbacks(tabletRouteRefreshTask)
        ui.removeCallbacks(audioDeviceChangeTask)
        try { audioManager?.unregisterAudioDeviceCallback(audioDeviceCallback) } catch (_: Exception) { }
        releaseMusicAudioFocus()
        // A Activity é dona do renderer: ao ser destruída, fecha AudioTrack e
        // FluidSynth/AAudio. O serviço não deve manter um stream órfão após a tela sair.
        try { stopTabletAudioTrack() } catch (_: Exception) { }
        try { NativeSynth.stop() } catch (_: Exception) { }
        ready = false
        audioOutputSuspended.set(true)
        try { stopService(Intent(this, AudioEngineService::class.java)) } catch (_: Exception) { }
        super.onDestroy()
    }
}