using NAudio.Midi;
using NAudio.Wave;

namespace KeysWorshipPC;

internal sealed class MainForm : Form
{
    private sealed record DeviceOption(int Id, string Name)
    {
        public override string ToString() => Name;
    }

    private sealed record InstrumentPreset(string Name, int SoundFont, int Program, string Description);
    private sealed record DrumKitPreset(string Name, int Program, string Description);
    private sealed record DrumPad(string Name, int Note, Color Accent);

    private static readonly Color WindowColor = Color.FromArgb(14, 17, 22);
    private static readonly Color PanelColor = Color.FromArgb(21, 27, 36);
    private static readonly Color TileColor = Color.FromArgb(32, 41, 54);
    private static readonly Color TextMuted = Color.FromArgb(138, 148, 163);
    private static readonly Color Accent = Color.FromArgb(61, 123, 255);

    private readonly ComboBox _audioDevices = new();
    private readonly ComboBox _midiDevices = new();
    private readonly ComboBox _latency = new();
    private readonly TrackBar _masterVolume = new();
    private readonly Label _statusLabel = new();
    private readonly Label _gridTitle = new();
    private readonly Label _gridSubtitle = new();
    private readonly Button _drumPresetButton = new();
    private readonly Button _recordButton = new();
    private readonly Button _keyboardModeButton = new();
    private readonly Button _drumModeButton = new();
    private readonly TableLayoutPanel _grid = new();

    private FluidSynthEngine? _engine;
    private SynthWaveProvider? _provider;
    private WaveOutEvent? _waveOut;
    private MidiIn? _midiIn;
    private volatile bool _drumMode;
    private bool _showDrumPresetLibrary;
    private bool _uiReady;
    private bool _recording;
    private int _selectedInstrument;
    private int _selectedDrumKit;
    private int _desiredLatency = 70;
    private bool _padEnabled;
    private int _padVolume = 45;
    private int _reverb = 0;
    private int _delay = 0;

    private readonly InstrumentPreset[] _instruments =
    {
        new("KAWAI GRAND", 1, 0, "Piano Kawai de cauda"),
        new("PIANO GRAND", 0, 0, "Piano acústico"),
        new("PIANO BRILHANTE", 0, 1, "Piano brilhante"),
        new("PIANO ELÉTRICO", 0, 4, "Electric piano"),
        new("E-PIANO DX", 0, 5, "Piano elétrico digital"),
        new("CELESTA", 0, 8, "Timbre cristalino"),
        new("ÓRGÃO DRAWBAR", 0, 16, "Órgão drawbar"),
        new("ÓRGÃO DE IGREJA", 0, 19, "Órgão de tubos"),
        new("VIOLÃO", 0, 24, "Violão acústico"),
        new("GUITARRA CLEAN", 0, 27, "Guitarra limpa"),
        new("BAIXO", 0, 32, "Baixo acústico"),
        new("CORDAS", 0, 48, "Seção de cordas"),
        new("ENSEMBLE", 0, 49, "Cordas em conjunto"),
        new("CHOIR", 0, 91, "Coro atmosférico"),
        new("WARM PAD", 0, 89, "Pad de fundo"),
        new("SYNTH PAD", 0, 90, "Textura sintetizada")
    };

    private readonly DrumKitPreset[] _drumKits =
    {
        new("ACÚSTICA", 0, "Bateria tradicional"),
        new("ROOM", 8, "Som de sala"),
        new("POWER", 16, "Bumbo e caixa encorpados"),
        new("ELETRÔNICA", 24, "Kit eletrônico"),
        new("TRAP 808", 25, "Timbres eletrônicos graves"),
        new("JAZZ", 32, "Bateria suave de jazz"),
        new("BRUSH", 40, "Textura de escovinhas"),
        new("ORQUESTRA", 48, "Percussão orquestral"),
        new("EFEITOS", 56, "Sons especiais")
    };

    private readonly DrumPad[] _drumPads =
    {
        new("BUMBO", 36, Color.FromArgb(61, 123, 255)),
        new("CAIXA", 38, Color.FromArgb(255, 159, 67)),
        new("ARO", 37, Color.FromArgb(255, 159, 67)),
        new("CLAP", 39, Color.FromArgb(255, 159, 67)),
        new("CHIMBAL FECHADO", 42, Color.FromArgb(63, 208, 192)),
        new("CHIMBAL ABERTO", 46, Color.FromArgb(63, 208, 192)),
        new("CRASH", 49, Color.FromArgb(176, 116, 255)),
        new("RIDE", 51, Color.FromArgb(176, 116, 255)),
        new("TOM BAIXO", 43, Color.FromArgb(255, 111, 168)),
        new("TOM MÉDIO", 47, Color.FromArgb(255, 111, 168)),
        new("TOM ALTO", 50, Color.FromArgb(255, 111, 168)),
        new("PERCUSSÃO", 54, Color.FromArgb(155, 214, 91)),
        new("COWBELL", 56, Color.FromArgb(155, 214, 91)),
        new("TAMBORIM", 70, Color.FromArgb(155, 214, 91)),
        new("BELL", 53, Color.FromArgb(155, 214, 91)),
        new("SHAKER", 82, Color.FromArgb(155, 214, 91))
    };

    public MainForm()
    {
        Text = "Keys Worship · Desktop";
        StartPosition = FormStartPosition.CenterScreen;
        MinimumSize = new Size(1060, 690);
        Size = new Size(1360, 820);
        BackColor = WindowColor;
        ForeColor = Color.White;
        Font = new Font("Segoe UI", 9.5f);
        KeyPreview = true;

        BuildInterface();
        PopulateDeviceLists();
        _uiReady = true;

        Shown += async (_, _) => await InitializeAudioEngineAsync();
        FormClosing += (_, _) => ShutdownAudio();
    }

    private void BuildInterface()
    {
        var sidebar = new Panel
        {
            Dock = DockStyle.Left,
            Width = 292,
            BackColor = PanelColor,
            Padding = new Padding(18)
        };
        Controls.Add(sidebar);

        var flow = new FlowLayoutPanel
        {
            Dock = DockStyle.Fill,
            FlowDirection = FlowDirection.TopDown,
            WrapContents = false,
            AutoScroll = true,
            BackColor = PanelColor,
            Padding = new Padding(0, 0, 4, 0)
        };
        sidebar.Controls.Add(flow);

        var brand = MakeLabel("KEYS WORSHIP", 16, Color.White, true);
        brand.Margin = new Padding(0, 0, 0, 2);
        flow.Controls.Add(brand);
        var brandSub = MakeLabel("LIVE INSTRUMENT · WINDOWS", 8.5f, TextMuted, true);
        brandSub.Margin = new Padding(0, 0, 0, 14);
        flow.Controls.Add(brandSub);

        var statusPanel = new Panel
        {
            Width = 244,
            Height = 70,
            BackColor = Color.FromArgb(27, 37, 49),
            Padding = new Padding(10),
            Margin = new Padding(0, 0, 0, 12)
        };
        var statusTitle = MakeLabel("STATUS DO SISTEMA", 8.5f, TextMuted, true);
        statusTitle.Dock = DockStyle.Top;
        var status = MakeLabel("Preparando áudio...", 10.5f, Color.White, true);
        status.Dock = DockStyle.Fill;
        status.Name = "statusText";
        _statusLabel.Text = status.Text;
        statusPanel.Controls.Add(status);
        statusPanel.Controls.Add(statusTitle);
        flow.Controls.Add(statusPanel);

        AddSection(flow, "SAÍDA DE ÁUDIO");
        ConfigureCombo(_audioDevices);
        _audioDevices.Width = 244;
        _audioDevices.Height = 34;
        _audioDevices.SelectedIndexChanged += (_, _) =>
        {
            if (_uiReady && _engine != null) RestartAudioOutput();
        };
        flow.Controls.Add(_audioDevices);

        AddSection(flow, "ENTRADA MIDI");
        ConfigureCombo(_midiDevices);
        _midiDevices.Width = 244;
        _midiDevices.Height = 34;
        _midiDevices.SelectedIndexChanged += (_, _) =>
        {
            if (_uiReady) RestartMidiInput();
        };
        flow.Controls.Add(_midiDevices);

        AddSection(flow, "MODO DE EXECUÇÃO");
        var modeRow = new FlowLayoutPanel
        {
            Width = 244,
            Height = 42,
            WrapContents = false,
            Margin = new Padding(0, 0, 0, 4),
            BackColor = PanelColor
        };
        _keyboardModeButton.Text = "TECLADO";
        _drumModeButton.Text = "DRUM PADS";
        StyleButton(_keyboardModeButton, 11);
        StyleButton(_drumModeButton, 11);
        _keyboardModeButton.Width = 118;
        _drumModeButton.Width = 118;
        _keyboardModeButton.Height = 38;
        _drumModeButton.Height = 38;
        _keyboardModeButton.Click += (_, _) => SetMode(false);
        _drumModeButton.Click += (_, _) => SetMode(true);
        modeRow.Controls.Add(_keyboardModeButton);
        modeRow.Controls.Add(_drumModeButton);
        flow.Controls.Add(modeRow);
        UpdateModeButtons();

        AddSection(flow, "VOLUME MASTER");
        _masterVolume.Minimum = 0;
        _masterVolume.Maximum = 150;
        _masterVolume.Value = 80;
        _masterVolume.TickStyle = TickStyle.None;
        _masterVolume.Width = 244;
        _masterVolume.Height = 36;
        _masterVolume.ValueChanged += (_, _) => _engine?.SetMasterGain(_masterVolume.Value / 100f);
        flow.Controls.Add(_masterVolume);

        AddSection(flow, "BUFFER · LATÊNCIA");
        ConfigureCombo(_latency);
        _latency.Width = 244;
        _latency.Items.Add("BAIXA LATÊNCIA · 45 ms");
        _latency.Items.Add("NORMAL · 70 ms");
        _latency.Items.Add("ESTÁVEL · 110 ms");
        _latency.SelectedIndex = 1;
        _latency.SelectedIndexChanged += (_, _) =>
        {
            _desiredLatency = _latency.SelectedIndex switch { 0 => 45, 2 => 110, _ => 70 };
            if (_uiReady && _engine != null) RestartAudioOutput();
        };
        flow.Controls.Add(_latency);

        var effects = MakeActionButton("PAD + EFEITOS", Color.FromArgb(36, 61, 94));
        effects.Width = 244;
        effects.Height = 42;
        effects.Margin = new Padding(0, 10, 0, 7);
        effects.Click += (_, _) => ShowEffectsDialog();
        flow.Controls.Add(effects);

        _recordButton.Text = "●  GRAVAR WAV";
        StyleButton(_recordButton, 11);
        _recordButton.BackColor = Color.FromArgb(36, 84, 61);
        _recordButton.Width = 244;
        _recordButton.Height = 42;
        _recordButton.Click += (_, _) => ToggleRecording();
        flow.Controls.Add(_recordButton);

        var actionRow = new FlowLayoutPanel
        {
            Width = 244,
            Height = 42,
            WrapContents = false,
            Margin = new Padding(0, 7, 0, 0),
            BackColor = PanelColor
        };
        var test = MakeActionButton("TESTAR", TileColor);
        var panic = MakeActionButton("SILENCIAR", Color.FromArgb(84, 38, 45));
        test.Width = 118;
        panic.Width = 118;
        test.Height = panic.Height = 38;
        test.Click += (_, _) => TestAudio();
        panic.Click += (_, _) => _engine?.Panic();
        actionRow.Controls.Add(test);
        actionRow.Controls.Add(panic);
        flow.Controls.Add(actionRow);

        var main = new Panel
        {
            Dock = DockStyle.Fill,
            BackColor = WindowColor,
            Padding = new Padding(18, 14, 18, 16)
        };
        Controls.Add(main);

        var header = new Panel
        {
            Dock = DockStyle.Top,
            Height = 72,
            BackColor = WindowColor
        };
        _gridTitle.Text = "BIBLIOTECA DE SONS";
        _gridTitle.Font = new Font("Segoe UI Semibold", 14, FontStyle.Bold);
        _gridTitle.ForeColor = Color.White;
        _gridTitle.Location = new Point(5, 6);
        _gridTitle.AutoSize = true;

        _gridSubtitle.Text = "Selecione um instrumento para tocar";
        _gridSubtitle.Font = new Font("Segoe UI", 9, FontStyle.Regular);
        _gridSubtitle.ForeColor = TextMuted;
        _gridSubtitle.Location = new Point(6, 34);
        _gridSubtitle.AutoSize = true;

        _drumPresetButton.Text = "DRUM PRESETS";
        StyleButton(_drumPresetButton, 9.5f);
        _drumPresetButton.Width = 150;
        _drumPresetButton.Height = 36;
        _drumPresetButton.Dock = DockStyle.Right;
        _drumPresetButton.Click += (_, _) => ToggleDrumPresetLibrary();

        header.Controls.Add(_gridTitle);
        header.Controls.Add(_gridSubtitle);
        header.Controls.Add(_drumPresetButton);
        main.Controls.Add(_grid);
        main.Controls.Add(header);

        _grid.Dock = DockStyle.Fill;
        _grid.BackColor = PanelColor;
        _grid.Padding = new Padding(10);
        _grid.Margin = new Padding(0);
        _grid.CellBorderStyle = TableLayoutPanelCellBorderStyle.None;
        RenderGrid();
    }

    private async Task InitializeAudioEngineAsync()
    {
        SetStatus("Carregando SoundFonts e sintetizador...", false);
        try
        {
            string assets = Path.Combine(AppContext.BaseDirectory, "Assets");
            string gm = Path.Combine(assets, "GeneralUser-GS.sf2");
            string kawai = Path.Combine(assets, "KawaiStereoGrand.sf3");

            var engine = await Task.Run(() => new FluidSynthEngine(gm, kawai));
            _engine = engine;
            _provider = new SynthWaveProvider(engine);
            engine.SetMasterGain(_masterVolume.Value / 100f);
            engine.SelectInstrument(_instruments[_selectedInstrument].SoundFont, _instruments[_selectedInstrument].Program);
            engine.SetPad(_padEnabled, _padVolume / 100f);
            engine.SetEffects(_reverb / 100f, _delay / 100f);
            RestartAudioOutput();
            RestartMidiInput();
            SetStatus("Sintetizador pronto · aguardando MIDI", true);
        }
        catch (Exception ex)
        {
            SetStatus("Falha ao iniciar: " + ex.Message, false);
            MessageBox.Show(
                "Não foi possível iniciar o Keys Worship Desktop.\n\n" + ex.Message +
                "\n\nConfira se a pasta Assets e as bibliotecas de áudio estão junto do aplicativo.",
                "Keys Worship Desktop", MessageBoxButtons.OK, MessageBoxIcon.Error);
        }
    }

    private void PopulateDeviceLists()
    {
        _audioDevices.Items.Clear();
        _audioDevices.Items.Add(new DeviceOption(-1, "Padrão do Windows"));
        try
        {
            for (int i = 0; i < WaveOut.DeviceCount; i++)
            {
                string name = WaveOut.GetCapabilities(i).ProductName;
                _audioDevices.Items.Add(new DeviceOption(i, name));
            }
        }
        catch { }
        _audioDevices.SelectedIndex = 0;

        _midiDevices.Items.Clear();
        _midiDevices.Items.Add(new DeviceOption(-1, "Nenhuma entrada MIDI"));
        try
        {
            for (int i = 0; i < MidiIn.NumberOfDevices; i++)
            {
                string name = MidiIn.DeviceInfo(i).ProductName;
                _midiDevices.Items.Add(new DeviceOption(i, name));
            }
        }
        catch { }
        _midiDevices.SelectedIndex = 0;
    }

    private void RestartAudioOutput()
    {
        if (_engine == null || _provider == null) return;

        try
        {
            _waveOut?.Stop();
            _waveOut?.Dispose();
            var option = _audioDevices.SelectedItem as DeviceOption ?? new DeviceOption(-1, "Padrão do Windows");
            _waveOut = new WaveOutEvent
            {
                DeviceNumber = option.Id,
                DesiredLatency = _desiredLatency,
                NumberOfBuffers = 3
            };
            _waveOut.Init(_provider);
            _waveOut.Play();
            SetStatus("Áudio ativo · " + option.Name, true);
        }
        catch (Exception ex)
        {
            SetStatus("Falha na saída de áudio: " + ex.Message, false);
        }
    }

    private void RestartMidiInput()
    {
        try
        {
            if (_midiIn != null)
            {
                _midiIn.Stop();
                _midiIn.Dispose();
                _midiIn = null;
            }

            var option = _midiDevices.SelectedItem as DeviceOption;
            if (option == null || option.Id < 0 || _engine == null) return;

            _midiIn = new MidiIn(option.Id);
            _midiIn.MessageReceived += OnMidiMessage;
            _midiIn.ErrorReceived += (_, _) => SetStatus("A entrada MIDI informou um erro", false);
            _midiIn.Start();
            SetStatus("MIDI conectado · " + option.Name, true);
        }
        catch (Exception ex)
        {
            SetStatus("Não foi possível abrir MIDI: " + ex.Message, false);
        }
    }

    private void OnMidiMessage(object? sender, MidiInMessageEventArgs e)
    {
        var engine = _engine;
        if (engine == null) return;

        int raw = e.RawMessage;
        int status = raw & 0xFF;
        int command = status & 0xF0;
        int channel = status & 0x0F;
        int data1 = (raw >> 8) & 0x7F;
        int data2 = (raw >> 16) & 0x7F;
        int targetChannel = _drumMode ? 9 : channel;

        switch (command)
        {
            case 0x90:
                if (data2 == 0) engine.NoteOff(targetChannel, data1);
                else engine.NoteOn(targetChannel, data1, data2);
                break;
            case 0x80:
                engine.NoteOff(targetChannel, data1);
                break;
            case 0xB0:
                engine.ControlChange(targetChannel, data1, data2);
                break;
            case 0xE0:
                engine.PitchBend(targetChannel, data1 | (data2 << 7));
                break;
        }
    }

    private void SetMode(bool drums)
    {
        _drumMode = drums;
        _showDrumPresetLibrary = drums;
        _engine?.Panic();
        if (drums) _engine?.SelectDrumKit(_drumKits[_selectedDrumKit].Program);
        else
        {
            var preset = _instruments[_selectedInstrument];
            _engine?.SelectInstrument(preset.SoundFont, preset.Program);
        }

        UpdateModeButtons();
        UpdateGridHeader();
        RenderGrid();
    }

    private void UpdateModeButtons()
    {
        _keyboardModeButton.BackColor = !_drumMode ? Accent : TileColor;
        _drumModeButton.BackColor = _drumMode ? Accent : TileColor;
    }

    private void ToggleDrumPresetLibrary()
    {
        if (!_drumMode)
        {
            SetMode(true);
            return;
        }

        _showDrumPresetLibrary = !_showDrumPresetLibrary;
        UpdateGridHeader();
        RenderGrid();
    }

    private void RenderGrid()
    {
        bool presetLibrary = _drumMode && _showDrumPresetLibrary;
        int columns = presetLibrary ? 3 : 4;
        int rows = presetLibrary ? 3 : 4;

        _grid.SuspendLayout();
        _grid.Controls.Clear();
        _grid.ColumnStyles.Clear();
        _grid.RowStyles.Clear();
        _grid.ColumnCount = columns;
        _grid.RowCount = rows;

        for (int i = 0; i < columns; i++)
            _grid.ColumnStyles.Add(new ColumnStyle(SizeType.Percent, 100f / columns));
        for (int i = 0; i < rows; i++)
            _grid.RowStyles.Add(new RowStyle(SizeType.Percent, 100f / rows));

        for (int row = 0; row < rows; row++)
        {
            for (int column = 0; column < columns; column++)
            {
                int index = row * columns + column;
                Button button;

                if (presetLibrary)
                {
                    DrumKitPreset kit = _drumKits[index];
                    bool selected = index == _selectedDrumKit;
                    button = CreateGridButton(kit.Name + Environment.NewLine + kit.Description,
                        selected ? Color.FromArgb(36, 61, 94) : TileColor,
                        selected ? Accent : Color.FromArgb(48, 59, 74));
                    button.Click += (_, _) => ChooseDrumKit(index);
                }
                else if (_drumMode)
                {
                    DrumPad pad = _drumPads[index];
                    button = CreateGridButton(pad.Name, TileColor, pad.Accent);
                    button.Click += (_, _) => PlayDrumPad(pad.Note);
                }
                else
                {
                    InstrumentPreset preset = _instruments[index];
                    bool selected = index == _selectedInstrument;
                    button = CreateGridButton(preset.Name + Environment.NewLine + preset.Description,
                        selected ? presetColor : TileColor,
                        selected ? presetColor : Color.FromArgb(48, 59, 74));
                    button.ForeColor = selected ? Color.FromArgb(12, 18, 27) : Color.White;
                    button.Click += (_, _) => ChooseInstrument(index);
                }

                _grid.Controls.Add(button, column, row);
            }
        }

        _grid.ResumeLayout();
        UpdateGridHeader();
    }

    private static readonly Color presetColor = Color.FromArgb(107, 170, 255);

    private Button CreateGridButton(string text, Color background, Color border)
    {
        var button = new Button
        {
            Text = text,
            Dock = DockStyle.Fill,
            Margin = new Padding(7),
            BackColor = background,
            ForeColor = Color.White,
            Font = new Font("Segoe UI Semibold", 11, FontStyle.Bold),
            TextAlign = ContentAlignment.MiddleCenter,
            FlatStyle = FlatStyle.Flat,
            UseVisualStyleBackColor = false,
            Padding = new Padding(7)
        };
        button.FlatAppearance.BorderSize = 1;
        button.FlatAppearance.BorderColor = border;
        button.FlatAppearance.MouseOverBackColor = Color.FromArgb(44, 59, 79);
        return button;
    }

    private void ChooseInstrument(int index)
    {
        _selectedInstrument = index;
        var preset = _instruments[index];
        _engine?.Panic();
        _engine?.SelectInstrument(preset.SoundFont, preset.Program);
        RenderGrid();
        SetStatus("Instrumento selecionado · " + preset.Name, true);
    }

    private void ChooseDrumKit(int index)
    {
        _selectedDrumKit = index;
        var kit = _drumKits[index];
        _engine?.Panic();
        _engine?.SelectDrumKit(kit.Program);
        _showDrumPresetLibrary = false;
        RenderGrid();
        SetStatus("Preset de bateria carregado · " + kit.Name, true);
    }

    private void PlayDrumPad(int note)
    {
        var engine = _engine;
        if (engine == null) return;
        engine.NoteOn(9, note, 120);
        _ = Task.Run(async () =>
        {
            await Task.Delay(180);
            engine.NoteOff(9, note);
        });
    }

    private void TestAudio()
    {
        var engine = _engine;
        if (engine == null) return;
        engine.NoteOn(0, 60, 100);
        _ = Task.Run(async () =>
        {
            await Task.Delay(350);
            engine.NoteOff(0, 60);
        });
    }

    private void UpdateGridHeader()
    {
        if (_drumMode && _showDrumPresetLibrary)
        {
            _gridTitle.Text = "PRESETS DE DRUMS";
            _gridSubtitle.Text = "Escolha um kit para carregar nos 16 pads";
            _drumPresetButton.Text = "VOLTAR AOS PADS";
        }
        else if (_drumMode)
        {
            _gridTitle.Text = "DRUM PADS";
            _gridSubtitle.Text = "Kit " + _drumKits[_selectedDrumKit].Name + " · toque para disparar";
            _drumPresetButton.Text = "TROCAR PRESET";
        }
        else
        {
            _gridTitle.Text = "BIBLIOTECA DE SONS";
            _gridSubtitle.Text = "Selecione um instrumento para tocar";
            _drumPresetButton.Text = "DRUM PRESETS";
        }
    }

    private void ShowEffectsDialog()
    {
        if (_engine == null) return;

        using var dialog = new Form
        {
            Text = "Pad & Efeitos",
            StartPosition = FormStartPosition.CenterParent,
            FormBorderStyle = FormBorderStyle.FixedDialog,
            MaximizeBox = false,
            MinimizeBox = false,
            ShowInTaskbar = false,
            ClientSize = new Size(430, 350),
            BackColor = PanelColor,
            ForeColor = Color.White,
            Font = Font
        };

        var title = MakeLabel("AMBIÊNCIA E TEXTURAS", 13, Color.White, true);
        title.Location = new Point(22, 18);
        dialog.Controls.Add(title);

        var pad = new CheckBox
        {
            Text = "CAMADA PAD DE FUNDO",
            Checked = _padEnabled,
            ForeColor = Color.White,
            BackColor = PanelColor,
            AutoSize = true,
            Font = new Font("Segoe UI Semibold", 10, FontStyle.Bold),
            Location = new Point(22, 58)
        };
        pad.CheckedChanged += (_, _) =>
        {
            _padEnabled = pad.Checked;
            _engine.SetPad(_padEnabled, _padVolume / 100f);
        };
        dialog.Controls.Add(pad);

        AddEffectSlider(dialog, "VOLUME DO PAD", _padVolume, 96, value =>
        {
            _padVolume = value;
            _engine.SetPad(_padEnabled, _padVolume / 100f);
        });

        AddEffectSlider(dialog, "REVERB · AMBIÊNCIA", _reverb, 170, value =>
        {
            _reverb = value;
            _engine.SetEffects(_reverb / 100f, _delay / 100f);
        });

        AddEffectSlider(dialog, "DELAY · REPETIÇÃO", _delay, 244, value =>
        {
            _delay = value;
            _engine.SetEffects(_reverb / 100f, _delay / 100f);
        });

        var close = MakeActionButton("FECHAR", Accent);
        close.Size = new Size(110, 34);
        close.Location = new Point(292, 300);
        close.Click += (_, _) => dialog.Close();
        dialog.Controls.Add(close);

        dialog.ShowDialog(this);
    }

    private void AddEffectSlider(Form dialog, string title, int initial, int top, Action<int> changed)
    {
        var caption = MakeLabel(title, 9.5f, Color.White, true);
        caption.Location = new Point(22, top);
        caption.AutoSize = true;
        dialog.Controls.Add(caption);

        var valueLabel = MakeLabel(initial + "%", 9, TextMuted, true);
        valueLabel.Location = new Point(365, top);
        valueLabel.AutoSize = true;
        dialog.Controls.Add(valueLabel);

        var track = new TrackBar
        {
            Minimum = 0,
            Maximum = 100,
            Value = Math.Clamp(initial, 0, 100),
            TickStyle = TickStyle.None,
            Width = 380,
            Height = 42,
            Location = new Point(18, top + 17),
            BackColor = PanelColor
        };
        track.ValueChanged += (_, _) =>
        {
            valueLabel.Text = track.Value + "%";
            changed(track.Value);
        };
        dialog.Controls.Add(track);
    }

    private void ToggleRecording()
    {
        if (_provider == null) return;

        if (_recording)
        {
            try
            {
                _provider.StopRecording();
                _recording = false;
                _recordButton.Text = "●  GRAVAR WAV";
                _recordButton.BackColor = Color.FromArgb(36, 84, 61);
                SetStatus("Gravação WAV finalizada", true);
            }
            catch (Exception ex)
            {
                SetStatus("Erro ao finalizar gravação: " + ex.Message, false);
            }
            return;
        }

        using var dialog = new SaveFileDialog
        {
            Filter = "Arquivo WAV (*.wav)|*.wav",
            FileName = "KeysWorship_" + DateTime.Now.ToString("yyyyMMdd_HHmmss") + ".wav",
            Title = "Salvar gravação"
        };
        if (dialog.ShowDialog(this) != DialogResult.OK) return;

        try
        {
            _provider.StartRecording(dialog.FileName);
            _recording = true;
            _recordButton.Text = "■  PARAR GRAVAÇÃO";
            _recordButton.BackColor = Color.FromArgb(122, 37, 43);
            SetStatus("Gravando saída do instrumento · WAV", true);
        }
        catch (Exception ex)
        {
            SetStatus("Não foi possível gravar: " + ex.Message, false);
        }
    }

    private void ShutdownAudio()
    {
        try { _midiIn?.Stop(); } catch { }
        _midiIn?.Dispose();
        _midiIn = null;

        try { _waveOut?.Stop(); } catch { }
        _waveOut?.Dispose();
        _waveOut = null;

        try { _provider?.Dispose(); } catch { }
        _provider = null;

        _engine?.Dispose();
        _engine = null;
    }

    private void SetStatus(string message, bool good)
    {
        if (IsDisposed) return;
        if (InvokeRequired)
        {
            try { BeginInvoke(new Action(() => SetStatus(message, good))); } catch { }
            return;
        }

        _statusLabel.Text = message;
        _statusLabel.ForeColor = good ? Color.FromArgb(61, 220, 132) : Color.FromArgb(255, 190, 92);

        foreach (Control control in Controls)
        {
            if (control is Panel sidebar)
            {
                foreach (Control child in sidebar.Controls)
                {
                    if (child is FlowLayoutPanel flow)
                    {
                        foreach (Control item in flow.Controls)
                        {
                            if (item is Panel panel)
                            {
                                foreach (Control nested in panel.Controls)
                                    if (nested.Name == "statusText") nested.Text = message;
                            }
                        }
                    }
                }
            }
        }
    }

    private static void AddSection(FlowLayoutPanel flow, string text)
    {
        var label = MakeLabel(text, 8.5f, TextMuted, true);
        label.Margin = new Padding(0, 10, 0, 5);
        flow.Controls.Add(label);
    }

    private static Label MakeLabel(string text, float size, Color color, bool bold)
    {
        return new Label
        {
            Text = text,
            AutoSize = true,
            ForeColor = color,
            BackColor = Color.Transparent,
            Font = new Font("Segoe UI", size, bold ? FontStyle.Bold : FontStyle.Regular)
        };
    }

    private static void ConfigureCombo(ComboBox combo)
    {
        combo.DropDownStyle = ComboBoxStyle.DropDownList;
        combo.BackColor = TileColor;
        combo.ForeColor = Color.White;
        combo.FlatStyle = FlatStyle.Flat;
        combo.Font = new Font("Segoe UI", 9);
        combo.Margin = new Padding(0, 0, 0, 4);
    }

    private static Button MakeActionButton(string text, Color color)
    {
        var button = new Button { Text = text, BackColor = color };
        StyleButton(button, 10);
        return button;
    }

    private static void StyleButton(Button button, float size)
    {
        button.FlatStyle = FlatStyle.Flat;
        button.FlatAppearance.BorderSize = 0;
        button.UseVisualStyleBackColor = false;
        button.ForeColor = Color.White;
        button.Font = new Font("Segoe UI Semibold", size, FontStyle.Bold);
        button.Cursor = Cursors.Hand;
        button.Margin = new Padding(0, 0, 6, 0);
    }
}
