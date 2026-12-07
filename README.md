# SMK 37 Pro

Aplicativo Android de instrumentos MIDI para usar o M-VAVE SMK-37 Pro como controlador USB.

## Base técnica incluída

- Kotlin + Jetpack Compose para a interface.
- Android MIDI API para receber eventos do controlador USB.
- Oboe para renderização de áudio PCM.
- FluidSynth para instrumentos por arquivos SoundFont SF2.
- Reverb, Chorus, Delay estéreo e volume Master.
- Seleção automática ou manual de dispositivos de áudio Android.
- Teclado virtual de teste e 16 pads virtuais.
- Catálogo de 128 programas General MIDI.
- Diagnóstico básico do sintetizador, MIDI e rota de áudio.

## Timbres

O APK não embute SoundFonts de terceiros. Para tocar timbres, importe um arquivo SF2 que você tenha autorização para utilizar. O app guarda o arquivo no armazenamento privado e tenta restaurar o último SoundFont selecionado na próxima abertura. A variedade e a qualidade dos instrumentos dependem do arquivo carregado.

## Conexão USB e saída P2

O SMK envia eventos MIDI pelo USB. O som produzido pelo app é uma saída separada. Para o áudio chegar ao conector P2 AUDIO do teclado, o Android precisa reconhecer o SMK como dispositivo USB Audio de saída. O aplicativo solicita essa rota quando ela aparece na lista de dispositivos e permite selecionar uma saída disponível.

A seleção de rota é apenas uma solicitação ao Android; ela não prova que o áudio está chegando fisicamente ao P2. Isso exige teste no aparelho, cabo e teclado reais.

## RGB físico

A tela RGB atual é apenas uma pré-visualização da interface. O controle dos LEDs físicos não está implementado nesta versão porque o protocolo SysEx e a compatibilidade com firmware V016 ainda não foram confirmados no equipamento real.

## Gerar o APK

O workflow **SMK 37 Pro — Android build** roda ao atualizar a branch `smk37-pro-clean`. Ele executa `assembleDebug`, verifica se o APK é um pacote ZIP válido, registra o SHA-256 e publica o artefato **SMK-37-Pro-APK** na execução do GitHub Actions.

O artefato de CI é uma compilação debug, não uma certificação de funcionamento no SMK-37 Pro.

## Testes que ainda dependem do hardware

1. Entrada MIDI das teclas e pads, velocity, Note-Off e aftertouch.
2. Saída de áudio USB do SMK e conector P2 AUDIO.
3. Reconexão depois de retirar e recolocar o USB.
4. Reprodução sustentada, troca de timbres e efeitos sem interrupções.
5. Protocolo RGB V016 antes de implementar transmissão de comandos aos LEDs físicos.

## Requisitos de compilação

- JDK 17
- Android SDK 35
- Android NDK 27.0.12077973
- CMake 3.22.1
