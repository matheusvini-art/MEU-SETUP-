# Integração documentada — M-VAVE SMK-37 Pro

## Limites da documentação

O manual do SMK-37 Pro descreve conectores, funções de controle e fluxo USB, mas não publica os descritores USB completos, o mapa MIDI de todas as configurações ou o protocolo interno completo de firmware. O aplicativo detecta os endpoints em tempo de execução e usa MIDI Learn para os controles reconfiguráveis; não assume IDs USB, CCs ou SysEx universais.

## Caminho físico e áudio

- USB-C fornece dados ao host. No Android, a interface MIDI e a interface USB Audio são enumeradas separadamente.
- MIDI transporta eventos das teclas, pads e controles; MIDI não transporta o áudio sintetizado pelo Keys Worship.
- O áudio produzido pelo sintetizador do app é enviado ao endpoint USB Audio do SMK. O manual informa que o áudio do host pode sair pelo conector AUDIO P2 de 3,5 mm do teclado.
- O conector MIDI OUT P2 de 3,5 mm é distinto do conector AUDIO P2. O app não trata MIDI OUT como saída de áudio.
- A fonte sonora interna do SMK e o áudio USB recebido do host são caminhos diferentes no instrumento.

## Eventos MIDI

- Note-On inicia a nota; velocity é preservada e aplicada à curva configurada.
- Note-Off libera a nota original, inclusive quando a transposição ou oitava mudam depois do início.
- Os canais padrão usados pelo app são canal 1 para instrumento melódico e canal 10 para pads/bateria. MIDI Suite pode alterar os canais; o usuário deve conferir a configuração real quando mudar o perfil do controlador.
- CC e Pitch Bend são encaminhados ao sintetizador ou aos controles aprendidos.
- Polyphonic Key Pressure (status 0xA0) e Channel Pressure (status 0xD0) são encaminhados ao sintetizador como aftertouch. A pressão por nota usa a nota transformada ou mapeada do controlador.
- Não há uma tabela fixa de CC para knobs/faders, pois MIDI Suite permite personalizar mensagens. O MIDI Learn do app continua sendo o caminho de configuração.
- RGB físico usa uma porta MIDI/SysEx separada e opcional. A galeria experimental oferece onda arco-íris, perseguição e respiração nos 16 LEDs; cada efeito atualiza um ou dois pads por ciclo, preservando o intervalo conservador entre componentes de cor.
- A fila RGB cede prioridade quando há teclas/pads físicos pressionados e também é interrompida quando o app vai para segundo plano. A velocidade percebida depende do tempo de resposta do firmware.
- O protocolo RGB reverso foi verificado no Pro stock v15. A confirmação V016 é separada e precisa ser feita no próprio SMK-37 Pro; não há afirmação de compatibilidade V016 antes desse teste. As cores podem não persistir após desligar o teclado.

## Gerenciamento de rotas e reconexão

- O app observa eventos MIDI e eventos de dispositivos de áudio separadamente.
- Ao conectar, reenumera endpoints, abre a porta MIDI e solicita o endpoint USB Audio para o motor de áudio.
- No AAudio, consulta o ID ativo do stream depois de abrir o destino. Um stream desconectado é fechado e reaberto fora da thread de callback.
- No fallback AudioTrack, setPreferredDevice é tratado como preferência solicitada. O app consulta routedDevice e acompanha eventos de roteamento para distinguir a saída pedida da rota efetiva.
- Ao remover o SMK, o app descarta IDs antigos e retorna à rota automática do Android. Ao reconectar, tenta novamente MIDI e áudio sem reiniciar a Activity ou o processo.
- Ao retornar do segundo plano, o app reenumera dispositivos e reconcilia a rota.
- Se o Android/driver não informar a rota real, o app não declara o P2 como confirmado: o diagnóstico informa que a rota ainda não foi confirmada.

## Validação obrigatória em hardware

A compilação valida integração de código, não o comportamento elétrico/físico. Validar no conjunto real (modelo do tablet/celular, cabo USB-C/OTG, SMK-37 Pro, firmware e cabo P2):

1. Abrir o app com o SMK conectado e confirmar a entrada MIDI e a saída USB Audio.
2. Tocar uma tecla e confirmar Note-On/Note-Off, velocity e áudio no P2.
3. Tocar um pad e confirmar canal/mapeamento e resposta à velocity; testar aftertouch quando o perfil MIDI emitir 0xA0 ou 0xD0.
4. Desconectar o USB durante a execução e confirmar que a saída do Android volta sem encerrar o app.
5. Reconectar sem reiniciar o celular/tablet e confirmar que MIDI e áudio retornam.
6. Repetir o ciclo com o app em segundo plano e ao voltar para ele.
7. Conferir no diagnóstico os IDs solicitados e os dispositivos efetivamente roteados.
8. No primeiro uso dos efeitos RGB, confirmar o teste V016 no app; validar onda arco-íris, perseguição, respiração, velocidade e pausa da fila enquanto uma nota física está pressionada.

O fabricante não documenta todos os descritores USB nem todos os mapeamentos possíveis; não inventar esses detalhes. O teste físico final continua necessário em cada combinação de hardware.

## Automação de compilação

O workflow Android do repositório remonta o projeto a partir dos arquivos de origem, copia os overrides Kotlin/C++ e compila o APK. O resultado da compilação automatizada é separado da validação física de áudio e MIDI no SMK-37 Pro.
