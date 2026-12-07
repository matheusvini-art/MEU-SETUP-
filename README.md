# SMK 37 Pro

Aplicativo Android de instrumentos MIDI para usar o M-VAVE SMK-37 Pro como controlador USB.

## Base técnica incluída

- Kotlin + Jetpack Compose para a interface.
- Android MIDI API para receber eventos do controlador USB.
- Oboe para renderização de áudio PCM.
- FluidSynth para instrumentos por arquivos SoundFont SF2.
- Banco GeneralUser GS integrado como timbre inicial (General MIDI, pianos, teclas, baixos, cordas, metais e outros sons).
- Reverb, Chorus, Delay estéreo e volume Master.
- Seleção automática ou manual de dispositivos de áudio Android.
- Teclado virtual de teste e 16 pads virtuais.
- Catálogo de 127 timbres musicais General MIDI.
- Diagnóstico básico do sintetizador, MIDI e rota de áudio.

## Timbres e licença

O workflow baixa uma versão fixada do GeneralUser GS, de S. Christian Collins, e a inclui no APK junto com o arquivo de licença do autor. O banco upstream informa 261 presets e 13 kits de bateria; a interface atual lista 127 timbres musicais General MIDI e usa o canal MIDI 10 para os pads. A seleção dos bancos extras de bateria ainda não está exposta na interface.

O app copia o SoundFont integrado para o armazenamento privado e o carrega automaticamente na primeira abertura. Também é possível importar outros arquivos SF2 que você tenha autorização para usar. Créditos e licença do SoundFont ficam incluídos em `app/src/main/assets/GeneralUser-GS-LICENSE.txt`.

Fonte e documentação do autor: https://github.com/mrbumpy409/GeneralUser-GS

## Conexão USB e saída P2

O SMK envia eventos MIDI pelo USB. O som produzido pelo app é uma saída separada. Para o áudio chegar ao conector P2 AUDIO do teclado, o Android precisa reconhecer o SMK como dispositivo USB Audio de saída. O aplicativo solicita essa rota quando ela aparece na lista de dispositivos e permite selecionar uma saída disponível.

A seleção de rota é apenas uma solicitação ao Android; ela não prova que o áudio está chegando fisicamente ao P2. Isso exige teste no aparelho, cabo e teclado reais.

## RGB físico e MIDI Learn

A tela RGB permite selecionar a cor de cada pad e escolher os modos Estático, Reativo, Onda, Rainbow e Pulso BPM. O envio físico usa uma fila MIDI/SysEx serializada, com 105 ms entre componentes R/G/B e substituição de cores antigas ainda pendentes.

**Compatibilidade:** o formato SysEx foi observado por engenharia reversa em um SMK-37 Pro stock v15. Não é protocolo oficial da M-VAVE. A compatibilidade com V016, Elite e BLE MIDI deve ser confirmada no teclado real. Faça primeiro o teste de uma cor estática; as animações físicas são mais lentas que a prévia da tela e podem ser voláteis após desligar o teclado.

A aba **Controles** oferece MIDI Learn para associar mensagens CC, Note-On ou Program Change a Volume Master, Reverb, Chorus, Delay, próximo/anterior timbre e Panic. Os mapeamentos são salvos localmente.

## Gerar o APK

O workflow **SMK 37 Pro — Android build** roda ao atualizar a branch `smk37-pro-clean`. Ele baixa o banco integrado, executa `assembleDebug`, verifica o pacote, registra o SHA-256 e publica o artefato **SMK-37-Pro-APK** na execução do GitHub Actions.

O artefato de CI é uma compilação debug, não uma certificação de funcionamento no SMK-37 Pro.

## Testes que ainda dependem do hardware

1. Entrada MIDI das teclas e pads, velocity, Note-Off e aftertouch.
2. Saída de áudio USB do SMK e conector P2 AUDIO.
3. Reconexão depois de retirar e recolocar o USB.
4. Reprodução sustentada, troca de timbres e efeitos sem interrupções.
5. Protocolo RGB V016 antes de implementar transmissão de comandos aos LEDs físicos.
6. Seleção de bancos alternativos de bateria da GeneralUser GS pela interface.

## Requisitos de compilação

- JDK 17
- Android SDK 35
- Android NDK 27.0.12077973
- CMake 3.22.1
