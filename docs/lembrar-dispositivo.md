# Aparência de “Lembrar este dispositivo”

Pedido do JP de 29/11/2026: o controle usa o laranja de ação da marca, mantendo
posição, texto, valor inicial desmarcado e envio existente. Este ajuste não muda
os 30 dias, a confirmação manual do código pelo botão Entrar ou a autenticação.

- **Web:** o mesmo `input type="checkbox"`, nome `lembrar_dispositivo` e valor
  `sim`, dentro do mesmo rótulo. O desenho usa preenchimento `--cor-acao`, marca
  `--cor-sobre-acao` e contorno `--cor-acao-pressionada`. Continua funcionando sem
  JavaScript; Tab, Espaço, foco visível e envio de formulário permanecem nativos.
  Em cores forçadas, o desenho volta ao controle do navegador.
- **Android:** o `Checkbox` Material 3 e a linha `toggleable` existentes continuam
  responsáveis por desenho, animação e semântica. Preenchimento `cores.acao`, marca
  `cores.sobreAcao`, contorno marcado `cores.acaoPressionada` e desmarcado
  `cores.tintaSuave`; cores desabilitadas permanecem as do Material.
- **iOS:** continua sendo um `Toggle` com estilo de chave do sistema. Só este
  controle usa `.toggleStyle(.switch).tint(FrilaCor.acao)`; isso evita que o estilo
  global `.frila` substitua a ação por preto no tema claro. O estilo global e as
  outras chaves não mudam. O `Toggle` fica dentro de `FrilaGrupoDeLinhas`, sobre
  `FrilaCor.superficie` (`#FFFFFF` no claro, `#171717` no escuro). A animação
  continua nativa.

## Movimento

A Web anima cor/contorno e opacidade em **120 ms ease-out**, referência de
`FrilaMovimento.transicaoDeEstado`. A escala leve da marca (0,85 → 1) existe só em
`prefers-reduced-motion: no-preference`; com Reduzir Movimento todas as transições
ficam imediatas. Sem mola.

O [fonte da versão Material 3 1.3.2 usada pelo projeto](https://dl.google.com/dl/android/maven2/androidx/compose/material3/material3-android/1.3.2/material3-android-1.3.2-sources.jar)
(`Checkbox.kt`) define `BoxInDuration = 50`, `BoxOutDuration = 100` e
`CheckAnimationDuration = 100` ms. Mantemos essas transições nativas de 50/100 ms,
sem acrescentar outra animação. No iOS não impomos duração ou mola ao Toggle.

## Contraste

Cálculo sRGB/WCAG: `(LmaisClara + 0,05) / (LmaisEscura + 0,05)`, com luminância
linearizada. Fundos de referência: claro `#F9F6F4`, escuro `#111111`.
As representações OKLCH da Web convertem para os mesmos valores sRGB de 8 bits.

| Par | Claro | Escuro |
|---|---:|---:|
| Preenchimento `#F46700` contra fundo | 2,88:1 | 6,10:1 |
| Contorno `#DD5C00` contra fundo | 3,48:1 | 5,04:1 |
| Marca/branco `#FFFFFF` contra preenchimento | 3,09:1 | 3,09:1 |

O laranja sozinho fica abaixo de 3:1 no fundo claro; a borda mais escura mantém
o limite do checkbox distinguível na Web e no Android. A marca branca também
supera 3:1 contra o preenchimento.

**Chave iOS atual:** o botão branco contra o trilho laranja tem 3,09:1. Dentro
de `FrilaGrupoDeLinhas`, o trilho `#F46700` contra a superfície clara `#FFFFFF`
também tem **3,09:1**. A referência é a superfície do grupo, não o fundo externo
`#F9F6F4` nem o `#F9F7F5` amostrado em capturas da composição anterior.
Mantivemos a chave nativa, sem borda própria nem declaração de conformidade
global de acessibilidade. O estado também é comunicado por posição e pela
semântica nativa. Estes valores são cálculos das cores de referência do código;
não representam nova captura ou auditoria visual executada nesta atualização.
