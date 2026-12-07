# Keys Worship — checklist das 47 melhorias

> Status do código: implementado e compilado no CI. A validação física final ainda depende do SMK-37 Pro e das saídas de áudio do usuário.

## Palco e fluxo ao vivo
- [x] 01. Tela PALCO dedicada para operação ao vivo.
- [x] 02. PALCO integrado à navegação principal.
- [x] 03. Indicador de estado do motor de áudio.
- [x] 04. Indicador de conexão MIDI do SMK.
- [x] 05. Indicador da rota de áudio e backend ativo.
- [x] 06. Exibição do timbre e perfil ativos.
- [x] 07. Exibição e persistência da música selecionada.
- [x] 08. Controle rápido Master na tela PALCO.
- [x] 09. Controle rápido da camada Ambiente.
- [x] 10. Controle rápido de Reverb.
- [x] 11. Controle rápido de Delay.
- [x] 12. Botão PANIC para liberar notas e samples ativos.

## Setlist e cenas
- [x] 13. Setlist persistente para repertório ao vivo.
- [x] 14. Captura de uma cena completa ao adicionar música.
- [x] 15. Cena salva inclui timbre, mixer, kit, pack de pads, níveis, efeitos e performance.
- [x] 16. Reordenação de músicas na setlist.
- [x] 17. Renomeação de músicas.
- [x] 18. Remoção de músicas com limpeza de cenas órfãs.
- [x] 19. Importação de setlists em JSON.
- [x] 20. Exportação de setlists em JSON.
- [x] 21. Setlist exportada inclui snapshots completos das cenas.
- [x] 22. Restauração da música selecionada ao importar setlist.
- [x] 23. Exibição de BPM e estado dos efeitos por música.
- [x] 24. Proteção contra excluir timbres usados pela setlist.

## Biblioteca de timbres
- [x] 25. Exportação da biblioteca de timbres personalizados.
- [x] 26. Importação e mesclagem de bibliotecas de timbres.
- [x] 27. Snapshots internos de setlist ocultos da biblioteca comum.
- [x] 28. Persistência dos novos parâmetros de efeitos por preset.

## Teclado e MIDI físico
- [x] 29. Monitor visual de 37 teclas para o SMK.
- [x] 30. Destaque visual das notas recebidas pelo MIDI físico.
- [x] 31. Ajuste automático da faixa visual quando notas saem da região atual.
- [x] 32. Toque na tela desativado por padrão; teclado visual funciona como monitor.
- [x] 33. MIDI Learn para botões físicos de performance, sem presumir CC.
- [x] 34. Ações aprendíveis: ARP, Note Repeat, Scale, Chord, Latch, PANIC e FX.
- [x] 35. Detecção de borda de pressionamento para evitar múltiplos toggles.
- [x] 36. Exclusividade de mapeamento entre pads, knobs, faders, botões e rodas.
- [x] 37. Ação para redefinir aprendizados físicos.

## Controles e motor de áudio
- [x] 38. Fader 1 dedicado ao Master.
- [x] 39. Fader 2 dedicado à camada Ambiente.
- [x] 40. Fader 3 dedicado ao Reverb.
- [x] 41. Fader 4 dedicado ao Delay.
- [x] 42. Soft Takeover nos faders e knobs para evitar saltos após troca de cena.
- [x] 43. ARP/Repeat com eventos de nota agendados pelo relógio de frames do áudio.
- [x] 44. Note-On e Note-Off agendados como par na mesma referência de frames.
- [x] 45. Tokens de geração e PANIC invalidam liberações atrasadas e eventos pendentes.
- [x] 46. Trocas de ARP/Repeat liberam vozes diretas e agendadas antes de mudar o modo.
- [x] 47. Aftertouch MIDI Polyphonic Key Pressure (0xA0) e Channel Pressure (0xD0) encaminhados ao barramento correto do sintetizador..

## Melhorias adicionais já integradas
- Tap Tempo com mediana de vários toques e reancoragem do relógio.
- Delay manual ou sincronizado ao BPM, com divisão rítmica.
- EQ de três bandas com valores em dB, Chorus estéreo e compressor Master.
- Parâmetros de FX, kit, pack de pads e modo de bateria incluídos nos presets e nas cenas.
- Samples de pads em estéreo, com interpolação de taxa de amostragem, fades anti-click e resposta à velocidade.
- Polifonia FluidSynth ajustada para 96 vozes por instância, buscando equilíbrio de sustain e CPU móvel.
- Serviço Android em primeiro plano para melhorar a continuidade da sessão ao alternar aplicativos.
- Sessão de áudio pode ser encerrada explicitamente; sair da tela não dispara PANIC automático.
- Diagnóstico exibe FX, delay sincronizado e relógio de frames.

## Validação física ainda necessária
- Confirmar no SMK-37 Pro os CC/notas reais enviados por cada fader, knob e botão.
- Testar speaker, P2, USB-C e saída externa/P10 com o equipamento disponível.
- Testar ARP, Repeat, notas sustentadas, aftertouch, PANIC, troca de cena e alternância de aplicativos durante execução.
- Testar samples estéreo e sensibilidade de velocity no aparelho real.
- Validar o protocolo RGB separado no firmware V016 do SMK-37 Pro antes de considerar os efeitos físicos aprovados.
- Conferir os três efeitos RGB, cinco níveis de velocidade, início automático, reconexão USB e pausa enquanto teclas/pads físicos estiverem pressionados.

A compilação automatizada valida sintaxe, integração Kotlin/C++, Manifest e montagem do projeto; ela não substitui os testes de áudio e MIDI no hardware físico.
