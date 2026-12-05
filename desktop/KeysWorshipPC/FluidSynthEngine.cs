using System.Collections.Concurrent;
using System.Runtime.InteropServices;

namespace KeysWorshipPC;

internal sealed class FluidSynthEngine : IDisposable
{
    private const string NativeLibrary = "libfluidsynth-3.dll";
    private const int DrumChannel = 9;
    private const int PadChannel = 14;

    private enum CommandType
    {
        NoteOn, NoteOff, Control, PitchBend, Program, DrumKit, MasterGain,
        Pad, Effects, Panic
    }

    private readonly record struct Command(CommandType Type, int Channel, int A, int B, int C = 0);
    private readonly ConcurrentQueue<Command> _commands = new();
    private readonly object _renderGate = new();
    private readonly int _sampleRate;
    private IntPtr _settings;
    private IntPtr _synth;
    private int _gmSoundFont = -1;
    private int _kawaiSoundFont = -1;
    private bool _padEnabled;
    private float _reverbAmount;
    private float _delayAmount;
    private float _masterGain = 0.8f;

    private readonly float[] _delayLeft;
    private readonly float[] _delayRight;
    private int _delayPosition;
    private readonly float[][] _combBuffers = new float[8][];
    private readonly int[] _combPositions = new int[8];
    private readonly float[] _combDamping = new float[8];

    private static class Native
    {
        [DllImport(NativeLibrary, CallingConvention = CallingConvention.Cdecl)]
        internal static extern IntPtr new_fluid_settings();

        [DllImport(NativeLibrary, CallingConvention = CallingConvention.Cdecl)]
        internal static extern void delete_fluid_settings(IntPtr settings);

        [DllImport(NativeLibrary, CallingConvention = CallingConvention.Cdecl, CharSet = CharSet.Ansi)]
        internal static extern int fluid_settings_setnum(IntPtr settings, string name, double value);

        [DllImport(NativeLibrary, CallingConvention = CallingConvention.Cdecl, CharSet = CharSet.Ansi)]
        internal static extern int fluid_settings_setint(IntPtr settings, string name, int value);

        [DllImport(NativeLibrary, CallingConvention = CallingConvention.Cdecl)]
        internal static extern IntPtr new_fluid_synth(IntPtr settings);

        [DllImport(NativeLibrary, CallingConvention = CallingConvention.Cdecl)]
        internal static extern void delete_fluid_synth(IntPtr synth);

        [DllImport(NativeLibrary, CallingConvention = CallingConvention.Cdecl)]
        internal static extern int fluid_synth_sfload(IntPtr synth, IntPtr filename, int resetPresets);

        [DllImport(NativeLibrary, CallingConvention = CallingConvention.Cdecl)]
        internal static extern int fluid_synth_program_select(IntPtr synth, int channel, int soundFontId, int bank, int preset);

        [DllImport(NativeLibrary, CallingConvention = CallingConvention.Cdecl)]
        internal static extern int fluid_synth_noteon(IntPtr synth, int channel, int key, int velocity);

        [DllImport(NativeLibrary, CallingConvention = CallingConvention.Cdecl)]
        internal static extern int fluid_synth_noteoff(IntPtr synth, int channel, int key);

        [DllImport(NativeLibrary, CallingConvention = CallingConvention.Cdecl)]
        internal static extern int fluid_synth_cc(IntPtr synth, int channel, int controller, int value);

        [DllImport(NativeLibrary, CallingConvention = CallingConvention.Cdecl)]
        internal static extern int fluid_synth_pitch_bend(IntPtr synth, int channel, int value);

        [DllImport(NativeLibrary, CallingConvention = CallingConvention.Cdecl)]
        internal static extern int fluid_synth_write_float(
            IntPtr synth, int length,
            IntPtr left, int leftOffset, int leftIncrement,
            IntPtr right, int rightOffset, int rightIncrement);

        [DllImport(NativeLibrary, CallingConvention = CallingConvention.Cdecl)]
        internal static extern void fluid_synth_set_gain(IntPtr synth, float gain);

        [DllImport(NativeLibrary, CallingConvention = CallingConvention.Cdecl)]
        internal static extern int fluid_synth_all_sounds_off(IntPtr synth, int channel);

        [DllImport(NativeLibrary, CallingConvention = CallingConvention.Cdecl)]
        internal static extern int fluid_synth_all_notes_off(IntPtr synth, int channel);
    }

    public FluidSynthEngine(string gmSoundFontPath, string kawaiSoundFontPath, int sampleRate = 44100)
    {
        _sampleRate = sampleRate;
        _delayLeft = new float[Math.Max(1, (int)(sampleRate * 0.34))];
        _delayRight = new float[_delayLeft.Length];

        float[] combTimes = { 0.0297f, 0.0371f, 0.0411f, 0.0437f };
        for (int i = 0; i < 4; i++)
        {
            int length = Math.Max(1, (int)(sampleRate * combTimes[i]));
            _combBuffers[i * 2] = new float[length];
            _combBuffers[i * 2 + 1] = new float[length + 17];
        }

        try
        {
            _settings = Native.new_fluid_settings();
            if (_settings == IntPtr.Zero)
                throw new InvalidOperationException("O FluidSynth não conseguiu criar as configurações de áudio.");

            Native.fluid_settings_setnum(_settings, "synth.sample-rate", sampleRate);
            Native.fluid_settings_setint(_settings, "synth.threadsafe-api", 0);
            Native.fluid_settings_setint(_settings, "synth.polyphony", 128);
            Native.fluid_settings_setint(_settings, "synth.cpu-cores", 1);
            Native.fluid_settings_setint(_settings, "synth.chorus.active", 0);
            Native.fluid_settings_setint(_settings, "synth.reverb.active", 0);

            _synth = Native.new_fluid_synth(_settings);
            if (_synth == IntPtr.Zero)
                throw new InvalidOperationException("Não foi possível iniciar o sintetizador FluidSynth.");

            _gmSoundFont = LoadSoundFont(gmSoundFontPath);
            _kawaiSoundFont = LoadSoundFont(kawaiSoundFontPath);
            Native.fluid_synth_set_gain(_synth, _masterGain);
        }
        catch
        {
            Dispose();
            throw;
        }
    }

    private int LoadSoundFont(string path)
    {
        if (!File.Exists(path))
            throw new FileNotFoundException("SoundFont não encontrado.", path);

        IntPtr utf8Path = Marshal.StringToCoTaskMemUTF8(path);
        try
        {
            int id = Native.fluid_synth_sfload(_synth, utf8Path, 1);
            if (id < 0)
                throw new InvalidOperationException("O FluidSynth não conseguiu carregar o SoundFont: " + Path.GetFileName(path));
            return id;
        }
        finally
        {
            Marshal.FreeCoTaskMem(utf8Path);
        }
    }

    public void NoteOn(int channel, int key, int velocity) =>
        _commands.Enqueue(new Command(CommandType.NoteOn, ClampChannel(channel), Clamp7(key), Clamp7(velocity)));

    public void NoteOff(int channel, int key) =>
        _commands.Enqueue(new Command(CommandType.NoteOff, ClampChannel(channel), Clamp7(key), 0));

    public void ControlChange(int channel, int controller, int value) =>
        _commands.Enqueue(new Command(CommandType.Control, ClampChannel(channel), Clamp7(controller), Clamp7(value)));

    public void PitchBend(int channel, int value14) =>
        _commands.Enqueue(new Command(CommandType.PitchBend, ClampChannel(channel), Math.Clamp(value14, 0, 16383), 0));

    public void SelectInstrument(int soundFontIndex, int program) =>
        _commands.Enqueue(new Command(CommandType.Program, soundFontIndex, Math.Clamp(program, 0, 127), 0));

    public void SelectDrumKit(int program) =>
        _commands.Enqueue(new Command(CommandType.DrumKit, DrumChannel, Math.Clamp(program, 0, 127), 0));

    public void SetMasterGain(float gain) =>
        _commands.Enqueue(new Command(CommandType.MasterGain, 0, (int)(Math.Clamp(gain, 0f, 1.5f) * 1000), 0));

    public void SetPad(bool enabled, float volume) =>
        _commands.Enqueue(new Command(CommandType.Pad, enabled ? 1 : 0, (int)(Math.Clamp(volume, 0f, 1f) * 1000), 0));

    public void SetEffects(float reverb, float delay) =>
        _commands.Enqueue(new Command(CommandType.Effects, 0,
            (int)(Math.Clamp(reverb, 0f, 1f) * 1000),
            (int)(Math.Clamp(delay, 0f, 1f) * 1000)));

    public void Panic() => _commands.Enqueue(new Command(CommandType.Panic, 0, 0, 0));

    public unsafe void Render(float[] left, float[] right, int frames)
    {
        if (_synth == IntPtr.Zero || frames <= 0) return;

        lock (_renderGate)
        {
            while (_commands.TryDequeue(out Command command))
                Apply(command);

            fixed (float* leftPointer = left)
            fixed (float* rightPointer = right)
            {
                int result = Native.fluid_synth_write_float(
                    _synth, frames, (IntPtr)leftPointer, 0, 1, (IntPtr)rightPointer, 0, 1);

                if (result != 0)
                {
                    Array.Clear(left, 0, frames);
                    Array.Clear(right, 0, frames);
                    return;
                }
            }

            ProcessEffects(left, right, frames);
        }
    }

    private void Apply(Command command)
    {
        switch (command.Type)
        {
            case CommandType.NoteOn:
                Native.fluid_synth_noteon(_synth, command.Channel, command.A, command.B);
                if (_padEnabled && command.Channel != DrumChannel && command.Channel != PadChannel)
                {
                    int velocity = Math.Clamp(command.B * 72 / 100, 1, 127);
                    Native.fluid_synth_noteon(_synth, PadChannel, command.A, velocity);
                }
                break;

            case CommandType.NoteOff:
                Native.fluid_synth_noteoff(_synth, command.Channel, command.A);
                if (_padEnabled && command.Channel != DrumChannel && command.Channel != PadChannel)
                    Native.fluid_synth_noteoff(_synth, PadChannel, command.A);
                break;

            case CommandType.Control:
                Native.fluid_synth_cc(_synth, command.Channel, command.A, command.B);
                if (_padEnabled && command.Channel != DrumChannel &&
                    (command.A == 1 || command.A == 11 || command.A == 64))
                    Native.fluid_synth_cc(_synth, PadChannel, command.A, command.B);
                break;

            case CommandType.PitchBend:
                Native.fluid_synth_pitch_bend(_synth, command.Channel, command.A);
                break;

            case CommandType.Program:
                int soundFontId = command.Channel == 1 ? _kawaiSoundFont : _gmSoundFont;
                int program = command.A;
                for (int channel = 0; channel < 16; channel++)
                {
                    if (channel == DrumChannel || channel == PadChannel) continue;
                    Native.fluid_synth_program_select(_synth, channel, soundFontId, 0, program);
                }
                break;

            case CommandType.DrumKit:
                Native.fluid_synth_program_select(_synth, DrumChannel, _gmSoundFont, 128, command.A);
                break;

            case CommandType.MasterGain:
                _masterGain = command.A / 1000f;
                Native.fluid_synth_set_gain(_synth, _masterGain);
                break;

            case CommandType.Pad:
                bool enabled = command.Channel != 0;
                if (enabled && !_padEnabled)
                    Native.fluid_synth_program_select(_synth, PadChannel, _gmSoundFont, 0, 89);
                _padEnabled = enabled;
                Native.fluid_synth_cc(_synth, PadChannel, 7, Math.Clamp(command.A * 127 / 1000, 0, 127));
                if (!enabled) Native.fluid_synth_all_sounds_off(_synth, PadChannel);
                break;

            case CommandType.Effects:
                _reverbAmount = command.A / 1000f;
                _delayAmount = command.B / 1000f;
                if (_reverbAmount <= 0) ClearReverb();
                if (_delayAmount <= 0) ClearDelay();
                break;

            case CommandType.Panic:
                Native.fluid_synth_all_sounds_off(_synth, -1);
                Native.fluid_synth_all_notes_off(_synth, -1);
                break;
        }
    }

    private void ProcessEffects(float[] left, float[] right, int frames)
    {
        if (_reverbAmount <= 0 && _delayAmount <= 0) return;

        for (int frame = 0; frame < frames; frame++)
        {
            float dryLeft = left[frame];
            float dryRight = right[frame];
            float wetLeft = 0;
            float wetRight = 0;

            if (_reverbAmount > 0)
            {
                for (int i = 0; i < 4; i++)
                {
                    int li = i * 2;
                    int ri = li + 1;
                    float[] l = _combBuffers[li];
                    float[] r = _combBuffers[ri];

                    float delayedL = l[_combPositions[li]];
                    float delayedR = r[_combPositions[ri]];
                    _combDamping[li] = delayedL * 0.72f + _combDamping[li] * 0.28f;
                    _combDamping[ri] = delayedR * 0.72f + _combDamping[ri] * 0.28f;
                    l[_combPositions[li]] = dryLeft * 0.24f + _combDamping[li] * 0.70f;
                    r[_combPositions[ri]] = dryRight * 0.24f + _combDamping[ri] * 0.70f;

                    if (++_combPositions[li] >= l.Length) _combPositions[li] = 0;
                    if (++_combPositions[ri] >= r.Length) _combPositions[ri] = 0;
                    wetLeft += delayedL * 0.25f;
                    wetRight += delayedR * 0.25f;
                }
            }

            float outputLeft = dryLeft + wetLeft * _reverbAmount * 0.85f;
            float outputRight = dryRight + wetRight * _reverbAmount * 0.85f;

            if (_delayAmount > 0)
            {
                float echoLeft = _delayLeft[_delayPosition];
                float echoRight = _delayRight[_delayPosition];
                _delayLeft[_delayPosition] = outputLeft + echoRight * 0.30f;
                _delayRight[_delayPosition] = outputRight + echoLeft * 0.30f;
                if (++_delayPosition >= _delayLeft.Length) _delayPosition = 0;
                outputLeft += echoLeft * _delayAmount * 0.55f;
                outputRight += echoRight * _delayAmount * 0.55f;
            }

            left[frame] = Math.Clamp(outputLeft, -1f, 1f);
            right[frame] = Math.Clamp(outputRight, -1f, 1f);
        }
    }

    private void ClearDelay()
    {
        Array.Clear(_delayLeft);
        Array.Clear(_delayRight);
        _delayPosition = 0;
    }

    private void ClearReverb()
    {
        for (int i = 0; i < _combBuffers.Length; i++)
        {
            Array.Clear(_combBuffers[i]);
            _combPositions[i] = 0;
            _combDamping[i] = 0;
        }
    }

    private static int Clamp7(int value) => Math.Clamp(value, 0, 127);
    private static int ClampChannel(int channel) => Math.Clamp(channel, 0, 15);

    public void Dispose()
    {
        lock (_renderGate)
        {
            if (_synth != IntPtr.Zero)
            {
                Native.delete_fluid_synth(_synth);
                _synth = IntPtr.Zero;
            }
            if (_settings != IntPtr.Zero)
            {
                Native.delete_fluid_settings(_settings);
                _settings = IntPtr.Zero;
            }
        }
    }
}
