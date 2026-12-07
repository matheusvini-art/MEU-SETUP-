# Keys Worship Next

Projeto Android independente, iniciado sem reutilizar a implementação antiga do aplicativo. O projeto anterior permanece preservado na raiz do repositório e na branch `main`.

## Arquitetura pretendida

- **M-VAVE SMK-37 Pro:** controlador MIDI USB. Eventos Note On/Off, velocity, CC, pitch bend e aftertouch entram pelo Android MIDI API.
- **Motor de instrumentos:** FluidSynth compilado do código-fonte upstream para Android arm64. Os SoundFonts SF2 são importados pelo usuário para o armazenamento privado do app.
- **Áudio:** Oboe fornece a saída PCM de baixa latência. O app enumera dispositivos Android de saída e solicita o dispositivo USB de áudio do SMK quando disponível; o destino do áudio USB é a saída AUDIO P2 do teclado.
- **Efeitos:** Reverb e Chorus do FluidSynth e Delay estéreo processado no callback de áudio, com parâmetros atômicos.
- **RGB:** camada MIDI/SysEx independente. O protocolo de escrita física para firmware V016 ainda deve ser validado no equipamento antes de habilitar transmissões.
- **Diagnóstico:** logs do ciclo de vida do motor, estado nativo, SoundFont, MIDI e rota de saída solicitada.

## Situação do primeiro núcleo

Este commit cria a estrutura independente e o núcleo de áudio/MIDI:

- Android Kotlin + Jetpack Compose.
- Motor C++ baseado em Oboe + FluidSynth.
- Catálogo de 128 programas General MIDI.
- Importação local de arquivos SF2.
- Teclado virtual de teste e 16 pads virtuais.
- Entrada MIDI USB com parsing de mensagens de canal.
- Controle inicial de Reverb, Chorus, Delay e Master.
- Seleção automática/manual de saída de áudio.
- Aba de diagnóstico com relatório copiável.

## Limitações conhecidas do núcleo inicial

- Não inclui ainda SoundFonts distribuídos no APK. A distribuição de cada pack depende de licença e atribuição; por enquanto, o app importa SF2 fornecidos pelo usuário.
- Não declarar saída P2 confirmada apenas porque o dispositivo USB foi enumerado. O roteamento real precisa ser testado com o SMK, Android e cabo usados na prática.
- Os comandos RGB físicos para V016 permanecem bloqueados até a confirmação do protocolo no teclado real.
- Os efeitos avançados e packs específicos ainda precisam ser integrados e validados.
- Build automatizado não equivale a teste físico de áudio, MIDI ou RGB.

## Compilação

Abra a pasta `KeysWorshipNext` no Android Studio ou use o workflow `Keys Worship Next — Android build` no GitHub Actions. O build usa Android Gradle Plugin, Kotlin, Android NDK, CMake, Oboe e FluidSynth upstream.
