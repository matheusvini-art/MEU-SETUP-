# Keys Worship Synth Edition

Aplicativo Android de sintetizador para teclado MIDI, com teclado virtual multitoque e operação sem controlador físico.

## O que esta versão entrega

- Síntese local por FluidSynth com seleção automática entre AAudio e AudioTrack, com SoundFonts integrados.
- Teclado MIDI USB e teclado virtual multitoque.
- Perfis independentes para **Igreja · Ao vivo** e **Casa · Estudo**.
- Biblioteca **Meus Timbres** por perfil: salvar, carregar, renomear e excluir combinações de instrumento, volume e efeitos.
- 16 pads configuráveis, com escolha de som, importação de áudio, nome e cor.
- Reverb, delay, camada de ambiente e controles MIDI K1–K8.
- Gravação WAV do áudio produzido pelo sintetizador.
- Seleção de saída e modo de compatibilidade SHARED/EXCLUSIVE.
- Diagnóstico do áudio com relatório copiável (modelo do aparelho, versão Android, motor, callbacks, rota, dispositivos de saída, MIDI e uso de memória).
- Monitoramento do AudioTrack com tentativas limitadas de recuperação automática quando o fluxo ou os callbacks param.
- Gerenciamento de foco de áudio: reduz ou silencia o sintetizador quando outro aplicativo assume o áudio e restaura o volume ao recuperar o foco.
- Fallback em tempo de execução: se os callbacks AAudio ficarem sem progresso por verificações consecutivas, o app migra para AudioTrack, restaura o timbre, efeitos, volume e samples persistidos.
- Limite global de 48 MiB para samples de pads nativos, com rejeição segura quando a memória reservada estiver cheia.
- Importação de samples serializada e tratamento específico de falta de memória, com limite de arquivo importado de 50 MB.
- Reconexão automática de dispositivos MIDI e reavaliação das saídas de áudio quando acessórios são conectados ou removidos.
- Painel Live Performance.

## Primeiros passos

1. Instale o APK em um aparelho Android compatível.
2. Abra o aplicativo e leia a ajuda inicial.
3. Conecte um teclado MIDI por USB/OTG ou use o teclado virtual.
4. Comece com **Automático · SMK P2 quando conectado** em **SAÍDA**. Quando o SMK-37 Pro estiver conectado, o aplicativo prioriza a saída USB de áudio do teclado, que alimenta o conector P2; sem o SMK, usa a rota padrão do Android.
5. Toque em **TESTAR**. No seletor de saída, o destino identificado como **Saída AUDIO do SMK · P2 3,5 mm** representa o conector P2 do teclado.
6. Escolha um timbre, ajuste os efeitos e salve sua combinação em **MEUS TIMBRES**.

## Arquitetura do SMK-37 Pro

O SMK-37 Pro é tratado como controlador MIDI e interface de áudio USB independente. Pelo USB-C, o Android pode enumerar a interface MIDI e a saída USB Audio separadamente: o MIDI transporta mensagens de teclas, pads, knobs, faders e rodas; o áudio sintetizado pelo Keys Worship segue pela saída USB Audio do SMK até o conector AUDIO P2 de 3,5 mm. O conector MIDI OUT de 3,5 mm é outro caminho físico e não deve ser confundido com o P2 de áudio.

O caminho de tecla preserva Note-On, velocity e Note-Off; Pitch Bend e CC são encaminhados como controles; Polyphonic Key Pressure (0xA0) e Channel Pressure (0xD0) são encaminhados como aftertouch. O canal MIDI 1 é o padrão melódico e o canal 10 é o padrão para pads/bateria. MIDI Suite pode personalizar canais e mensagens; por isso o app mantém MIDI Learn e não presume uma tabela fixa de CC para knobs e faders.

A saída P2 recebe o áudio USB enviado pelo host. A fonte sonora interna do SMK e o áudio recebido do aplicativo são caminhos diferentes. O diagnóstico do app distingue preferência de saída e rota efetiva: setPreferredDevice é tratado como solicitação, enquanto routedDevice e o callback de roteamento confirmam o destino real do AudioTrack quando o Android fornece essa informação.

Ao remover o USB, o app descarta os IDs antigos e retorna à rota automática do Android; ao reconectar, enumera MIDI e áudio novamente sem exigir reinício do processo. As animações RGB fluidas permanecem no app; a sincronização física envia cores-base estáticas para evitar congestionamento MIDI.

## Compatibilidade de áudio

A arquitetura não presume que tablet e celular precisem de motores diferentes. Em qualquer formato de aparelho, o aplicativo tenta primeiro AAudio (PCM Float/PCM 16-bit, compartilhado/exclusivo e alternativas de desempenho). Após iniciar, verifica se os callbacks estão realmente processando áudio. Se a abertura falhar ou os callbacks não começarem, reinicializa o mesmo FluidSynth usando AudioTrack PCM16 pelo mixer de mídia do Android. A rota automática segue uma prioridade explícita: se o Android expuser a saída USB de áudio do **SMK-37 Pro**, o aplicativo solicita esse dispositivo para enviar o som ao **P2 do teclado**; se o SMK não estiver conectado, usa a rota padrão do Android. A escolha manual permanece disponível para outros destinos.

O funcionamento de USB-C, adaptadores P2/DAC, interfaces, Bluetooth e saídas do teclado depende do hardware, do firmware, do driver e da versão do Android. Nenhum aplicativo consegue garantir todos os acessórios em todos os aparelhos sem validação física de cada combinação. Para uso ao vivo, teste o conjunto real de telefone/tablet, controlador, adaptador e fone antes de uma apresentação.

Quando AAudio funciona, é preferido para reduzir latência. AudioTrack é o fallback de compatibilidade, usando o mixer de mídia do Android. A escolha é automática e independe de celular/tablet.

## Dados e gravações

As configurações, timbres salvos e samples personalizados são mantidos localmente no aparelho. A gravação WAV registra o áudio produzido pelo sintetizador, não o microfone. Os samples importados permanecem no armazenamento privado do aplicativo e são separados entre os dois perfis.

## Distribuição

O workflow do GitHub gera um APK **debug**, adequado para instalação e testes diretos. Para publicação na Google Play ou distribuição de uma versão de produção, configure uma chave de assinatura de release, revise a ficha da loja e a política de privacidade, e execute testes em aparelhos físicos. O sucesso da compilação não substitui a validação de áudio em cada modelo.

## Verificação de build

Cada execução do workflow valida a estrutura do APK e inclui um arquivo `SHA256SUMS.txt` no artefato para conferir a integridade do pacote.
