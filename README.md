# SMK 37 Pro

Aplicativo Android de instrumentos MIDI para usar o M-VAVE SMK-37 Pro como controlador USB.

## Base técnica

- Kotlin + Jetpack Compose para a interface.
- Android MIDI API para receber eventos do controlador USB.
- Oboe para renderização de áudio PCM com baixa latência.
- FluidSynth para instrumentos sampleados por arquivos SoundFont SF2.
- Reverb, Chorus, Delay estéreo e volume Master em tempo real.
- Seleção automática ou manual de dispositivos de áudio Android.
- Teclado virtual de teste e 16 pads virtuais.
- Biblioteca com 128 programas General MIDI.
- Diagnóstico do sintetizador, MIDI e rota de áudio.

## Timbres

Esta base não inclui SoundFonts de terceiros no APK. Importe um arquivo SF2 que você tenha autorização para utilizar. O app guarda o arquivo no armazenamento privado e restaura o último SoundFont selecionado na próxima abertura. A qualidade e variedade dos timbres dependem do SoundFont carregado.

## Conexão e áudio P2

O controlador envia MIDI pelo USB. O áudio sintetizado pelo app é uma saída separada: para chegar ao conector P2 AUDIO do teclado, o Android precisa enumerar a interface USB Audio do SMK como dispositivo de saída. O app solicita essa rota quando disponível e permite escolher outra saída.

A seleção de uma rota pelo Android não comprova, sozinha, que o som está chegando fisicamente ao P2. Confirme o destino no diagnóstico e teste com o teclado, cabo e aparelho reais.

## RGB físico

A aba RGB oferece pré-visualização e seleção de cores na interface. O envio de comandos SysEx aos LEDs físicos permanece desativado até confirmar o protocolo e a compatibilidade do firmware V016 no equipamento real. Não são enviados comandos RGB não verificados.

## Compilar

Abra a raiz do repositório no Android Studio ou use o workflow **SMK 37 Pro — Android CI**.

Requisitos: JDK 17, Android SDK 35, Android NDK 27.0.12077973 e CMake 3.22.1.

- Push na branch de reconstrução: compila Kotlin e o motor C++ para validar o código; não publica APK intermediário.
- Execução manual do workflow com `build_apk=true`: gera APK debug, verifica o pacote e publica o artefato.

## Testes obrigatórios no hardware

1. Entrada MIDI das teclas, pads, velocity, Note-Off e aftertouch.
2. Saída de áudio USB do SMK e conector P2 AUDIO.
3. Reconexão depois de retirar e recolocar o USB.
4. Reprodução sustentada, troca de timbres e efeitos sem interrupções.
5. Firmware RGB V016 antes de habilitar transmissão física.
