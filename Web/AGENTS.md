# AGENTS.md: a web do Frila (`Web/`)

Web do Frila em `frilabr.com/app`: React Router v8 (modo framework) num único Worker da Cloudflare, TypeScript estrito.
Vale o `AGENTS.md` da raiz; aqui fica só o que é da web. O que construir e em que ordem: `docs/paridade.md`.

## Rodar e testar (a partir de `Web/`)
```bash
npm ci                 # instala (versões exatas, pelo lockfile)
npm run dev            # servidor local em http://localhost:5173/app/
npm run conferir       # contrato + lint + tipos + testes + build + orçamento + fumaça: o gate local (a CI roda o mesmo)
scripts/gerar-dev-vars.sh   # uma vez: cria o .dev.vars (ignorado pelo git) com o Supabase de dev
node scripts/prova-da-entrada.mjs <endereço> <arquivo do e-mail> <arquivo do código>   # entrada de ponta a ponta no dev
```

**Conferido em 24/12/2026:** `npm ci`, `npm run conferir`, `npm run dev` e `scripts/gerar-dev-vars.sh` rodaram com saída 0. **Não conferidos nesse dia:** `node scripts/prova-da-entrada.mjs` (parou no passo do código: a conta de demonstração precisa estar na lista `EMAILS_DE_DEMONSTRACAO` do Worker), `scripts/contrato-traz.sh` (regrava o espelho do contrato) e `npm install --save-exact` (acrescenta dependência).

## Regras que o agente erra sem ler
- **React Router v8:** tudo vem de `react-router`. `react-router-dom` e `@remix-run/*` não existem mais (o lint barra).
  Não use `json()` nem `defer()`: o loader devolve o objeto direto. A documentação da versão instalada está em
  `node_modules/react-router/docs/`: leia antes de usar API de que não tem certeza.
- **Contrato:** `contrato/openapi.yaml` é espelho de `frila-docs/api/openapi.yaml`. Não edite: mudança de
  contrato nasce lá, depois backend, depois clientes. Para atualizar: `scripts/contrato-traz.sh <arquivo>`. Os tipos
  (`app/contrato/tipos.gerado.ts`) saem do espelho em `npm run tipos` e não entram no git.
- **Supabase só pelo servidor**, com `criarApi` (`app/servidor/api.ts`), tipado pelo contrato. O navegador nunca chama
  o Supabase direto. Toda chamada tem prazo e um estado para a falha (veja `app/servidor/configuracao.ts`).
- **Tudo debaixo de `/app`** (`basename` no `react-router.config.ts`). Link interno é relativo à base: `<Link to="/">`.
  Na tela de erro, use `<a href>` (a navegação sem recarregar não existe com a chave desligada).
- **Variáveis do Worker:** `import { env } from "cloudflare:workers"`, só em código de servidor (loader, action, `app/servidor/`).
- **Sessão:** o middleware da raiz decide a sessão uma vez por pedido; loader e action leem com
  `context.get(contextoDaSessao)` (`app/contexto.ts`) e falam com o servidor do Frila por `apiDoUsuario(sessao.acesso)`.
  Nunca devolva `sessao.acesso` no loader: o que o loader devolve vai para o navegador.
- **Envio (POST e afins)** só passa com `Origin` do próprio endereço (o porteiro barra o resto): use `<Form>`.
- **Sessão só no servidor:** cookie `HttpOnly` gravado pelo Worker. Token nunca vai para o JavaScript da página, nem
  `localStorage`. Não use `@supabase/ssr`. Nunca `service_role`.
- **CSP com nonce** (`app/entry.server.tsx`, `app/servidor/cabecalhos.ts`): nada de `<script>` ou `<style>` embutido
  sem nonce, nada de `style=""` no JSX, nada de script de terceiro. Precisa abrir a política? Mude lá, com teste.
- **Textos só em `app/textos/`.** Nenhum texto visível direto no JSX. O que entra em `pt-BR.ts` vai na primeira carga de toda rota; texto de uma área só fica no arquivo dela, e a tela importa direto.
- **Regra de negócio fica no servidor do Frila.** A web mostra o que o servidor decide.
- **Tela provisória** leva o comentário `// TELA PROVISÓRIA: substituir pelo desenho final` e usa só os tokens de
  `app/app.css`. Quem pegou o cartão da tela decide o desenho.
- **Marca:** cor, fonte e ativos vêm do time de marca (`app/marca/LEIAME.md`); texto de página pública vem do
  marketing. A web encaixa: não desenha ativo, não escolhe cor e não escreve texto de marketing.
- **Sala limpa:** nada de código, texto, imagem, cor, nome ou dado de outros produtos.
- **Custo zero:** plano grátis da Cloudflare. Página pública pronta de antemão, servidor mínimo, nada de serviço pago.
- **Dependência nova:** versão exata (`npm install --save-exact`), citada no PR. Não crie `.npmrc` (a guarda de segredos barra). Endereço e chave do Supabase não entram no repositório
  (`.dev.vars` local, variáveis do Worker no painel).
- **Chave `WEB_LIGADA`:** fora de `"1"`, só a página "em breve" existe. Em produção ela está em `"1"` (`wrangler.jsonc`), e a web está no ar desde novembro de 2026. Mudar a chave em produção é publicar, e publicar só com ordem (`docs/publicacao.md`).
