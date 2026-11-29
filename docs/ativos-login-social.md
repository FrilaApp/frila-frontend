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

## Pendência Apple em Web e Android

[Apple HIG](https://developer.apple.com/design/human-interface-guidelines/sign-in-with-apple)
exige o logo de [Apple Design Resources](https://developer.apple.com/design/resources/).
O [pacote oficial](https://devimages-cdn.apple.com/design/resources/download/Logo-Sign-in-with-Apple.dmg)
foi baixado, mas exige aceite da **Developer Artwork License Agreement for Sign in with Apple**
(EA1677, 30/01/2020) na montagem. A tentativa com stdin fechado terminou com
`hdiutil: attach canceled` (exit 1). Nenhum aceite foi feito; nenhum logo foi extraído.
O texto da licença foi registrado no relatório local para decisão do JP.
Por orientação expressa da Marika, esses dois botões Apple permanecem sem logo
neste Draft. Não usar SF Symbols, Unicode ou um desenho como substituto.

## Verificação visual

As capturas usam dublês locais com login social visível apenas no teste.
Nenhuma flag de ambiente, configuração, contrato, ordem dos provedores ou lógica
de autenticação foi alterada. Os testes existentes de login social continuam
verificando as chaves desligadas e os fluxos originais.
