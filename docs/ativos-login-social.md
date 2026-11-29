# Ativos de login social

Origem do G (consulta em 29/11/2026):
[Diretrizes oficiais Google](https://developers.google.com/identity/branding-guidelines),
link “Google G icon”: <https://developers.google.com/static/identity/images/g-logo.png>.
O PNG original (200 × 204) é copiado sem transformação nas três plataformas.
A apresentação preserva a proporção, usa fundo branco e não aplica tint, recorte ou filtro.
A imagem é decorativa: o nome acessível vem do título do botão.
As cores do provedor ficam separadas da paleta Frila e mantêm contraste no tema escuro.
A tipografia existente do Frila foi preservada: este recorte de símbolos não
implementa a Google Sans citada nas diretrizes atuais nem declara certificação
integral de branding pelo provedor.

No iOS, a Apple usa `ASAuthorizationAppleIDButton(type: .continue)`, com título e
símbolo fornecidos pelo sistema. O toque encaminha à mesma ação existente, sem
outro fluxo de autorização. A altura acompanha Dynamic Type; ambos os botões têm
o mesmo mínimo. A mudança de tema recria o controle com o estilo correto.

## Apple em Web e Android — somente local

O JP autorizou o uso local e informou aceite da EA1677 em 29/11/2026.
Origem única: `/Users/jotape/Documents/Frila-arte-apple-siwa/`, variantes
`Sign in with Apple - Logo Only/SVG/Logo - SIWA - Logo-only - Black.svg`
e `White.svg` (56 × 56). Web: cópias integrais dos SVGs. Android:
transposição para VectorDrawable preservando viewport, retângulo, caminho,
preenchimentos e margem interna. Sem recorte, tint ou distorção.

Imagem e título formam um conjunto centralizado. Fonte, peso, tamanho e cantos
seguem o Google de cada plataforma. Preto no claro; branco no escuro. A altura
acompanha o texto ampliado. No Android a arte acompanha a altura do controle;
na Web conserva a escala de uma linha quando o título quebra, evitando que a
reserva para a imagem comprima e corte o título. A arte completa é preservada.

**Ressalva HIG:** a [diretriz de botão customizado da Apple](https://developer.apple.com/design/human-interface-guidelines/sign-in-with-apple#Creating-a-custom-Sign-in-with-Apple-button)
permite ajustar fonte e cantos, mas também pede altura da arte igual à do botão
e proporção entre fonte e altura equivalente à do sistema (exemplo: 43%).
Copiar exatamente as métricas atuais do Google não garante essa proporção;
na Web com título em duas linhas a arte também fica menor que o botão.
Este ajuste atende à preferência visual expressa do JP e **não declara
conformidade integral com a HIG**. Não removemos a margem da arte para simular
um símbolo maior. A ressalva precisa acompanhar a revisão antes do envio.

**Não fazer push.** O aceite informado cobre este trabalho local; a decisão
sobre publicar os arquivos continua pendente. O ramo novo parte de `6e5c8681`,
sem o commit intermediário com Left Aligned. O ramo antigo foi preservado.
Relatório e oito capturas: `.maestri/relatorios/logos-social-2026-11-29/apple-centralizado/`
fora deste repositório. Não copiar SVG/VectorDrawable para relatório.

## Verificação visual

As capturas usam dublês locais com login social visível apenas no teste.
Nenhuma flag de ambiente, configuração, contrato, ordem dos provedores ou lógica
de autenticação foi alterada. Os testes existentes de login social continuam
verificando as chaves desligadas e os fluxos originais.
