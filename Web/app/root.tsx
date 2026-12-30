import { env } from "cloudflare:workers";
import { useEffect } from "react";
import { isRouteErrorResponse, Links, Meta, Outlet, Scripts, ScrollRestoration, useHref, useLocation, useRouteLoaderData, type ShouldRevalidateFunctionArgs } from "react-router";

import type { Route } from "./+types/root";
import "./app.css";
import "./navegadores.css";
import { Carregando } from "./componentes/carregando";
import { TentarDeNovo } from "./componentes/tentar-de-novo";
import fonteDoTitulo from "./marca/fontes/ProdigySans-Bold.woff2?url";
import { AvisoDoNavegadorEmbutido } from "./pwa/aviso-do-navegador-embutido";
import { comecarNoNavegador } from "./pwa/navegador";
import { useDestinoDepoisDaRecarga } from "./pwa/pedaco-sumido";
import { contextoDaSessao, contextoDoAuth } from "./contexto";
import { AvisoSemInternet, ehQuedaDaRede, segurarQuedaDaRede } from "./pwa/sem-internet";
import { AvisoDeInformacaoAntiga, ConteudoDaTela } from "./componentes/aviso-de-informacao-antiga";
import { segurarReleitura } from "./pwa/se-atualiza";
import { avisarFimDaSessao } from "./pwa/sessao-nas-abas";
import { useContaDaAba } from "./pwa/conta-da-aba";
import { AvisoDaContaAberta } from "./componentes/aviso-da-conta-aberta";
import { ContaDaTelaQueGrava } from "./componentes/conta-da-tela-que-grava";
import { fraseDaConta } from "./conta-da-tela";
import "./letra-grande.css";
import "./botao-desligado.css";
import { lerAparencia } from "./servidor/aparencia";
import { paginaForaDaSessao, rotaDe } from "./servidor/fora-da-sessao";
import { middlewareDeSessao } from "./servidor/middleware-de-sessao";
import { BASE } from "./servidor/porteiro";
import { lerConfigDoPush } from "./servidor/push";
import { textos } from "./textos/pt-BR";

// Ativos de marca (app/marca/LEIAME.md). Os arquivos ficam em public/app e são servidos em /app.
const IMAGEM_DE_COMPARTILHAMENTO = "https://frilabr.com/app/og-1200x630.png";

// A sessão é decidida aqui, uma vez por pedido, para todas as rotas.
export const middleware: Route.MiddlewareFunction[] = [middlewareDeSessao];

// Só no navegador: envio que cai no meio não derruba a tela.
// A de dentro primeiro: a releitura automática que falha não chega à faixa da internet.
export const clientMiddleware: Route.ClientMiddlewareFunction[] = [segurarQuedaDaRede, segurarReleitura];

export function loader({ request, context }: Route.LoaderArgs) {
  // O resumo da conta da sessão: a aba o guarda e o manda em cada envio. Com a hora da leitura, ela o anuncia às outras.
  const { conta, lidaEm } = context.get(contextoDaSessao) ?? {};
  // Página sem sessão: as outras abas deste navegador precisam saber que ela acabou. O Auth fora do ar não prova isso, e
  // a tela de "sem conexão" é guardada na instalação, então não diz como a sessão está agora.
  // A página que não olha a sessão também não afirma nada sobre ela, nem limpa a assinatura dos avisos.
  const foraDaSessao = paginaForaDaSessao(request);
  const acabou = !foraDaSessao && !context.get(contextoDaSessao) && context.get(contextoDoAuth) !== "indisponivel" && !new URL(request.url).pathname.endsWith("/sem-conexao");
  // O e-mail só vai na tela que grava na conta sem dizer qual.
  const contaDaRota = fraseDaConta(rotaDe(request).slice(BASE.length)) ? context.get(contextoDaSessao)?.email : undefined;
  // Sem os avisos configurados, o navegador não pergunta nem guarda nada sobre eles.
  return { ...(conta ? { conta, contaEm: lidaEm } : {}), ...(contaDaRota ? { contaDaRota } : {}), aparencia: lerAparencia(request), ...(acabou ? { semSessao: true as const } : {}), ...(foraDaSessao ? { foraDaSessao } : {}), ...(lerConfigDoPush(env) ? { avisos: true as const } : {}) };
}

/** A conta da tela vem do carregamento da raiz: chegando por um link a uma tela que a diz, ela é relida. */
export function shouldRevalidate({ nextUrl, defaultShouldRevalidate }: ShouldRevalidateFunctionArgs) {
  return defaultShouldRevalidate || fraseDaConta(nextUrl.pathname.slice(BASE.length)) !== undefined;
}

export const links: Route.LinksFunction = () => [
  { rel: "icon", href: "/app/favicon.svg", type: "image/svg+xml" },
  { rel: "icon", href: "/app/favicon-32.png", sizes: "32x32", type: "image/png" },
  { rel: "apple-touch-icon", href: "/app/apple-touch-icon-180.png" },
  { rel: "manifest", href: "/app/site.webmanifest" },
  { rel: "preload", href: fonteDoTitulo, as: "font", type: "font/woff2", crossOrigin: "anonymous" },
];

export function Layout({ children }: { children: React.ReactNode }) {
  const dados = useRouteLoaderData<typeof loader>("root");
  return (
    <html lang="pt-BR" data-aparencia={dados?.aparencia ?? "claro"}>
      <head>
        <meta charSet="utf-8" />
        <meta name="viewport" content="width=device-width, initial-scale=1" />
        <meta name="theme-color" content="#F46700" />
        <meta property="og:site_name" content={textos.marca} />
        <meta property="og:image" content={IMAGEM_DE_COMPARTILHAMENTO} />
        <meta property="og:image:width" content="1200" />
        <meta property="og:image:height" content="630" />
        <meta property="og:image:alt" content={textos.imagemDeCompartilhamento} />
        <meta name="twitter:card" content="summary_large_image" />
        <Meta />
        <Links />
      </head>
      <body>
        {children}
        <ScrollRestoration />
        <Scripts />
      </body>
    </html>
  );
}

export default function App() {
  // Service worker e pedido de instalação (fase 4): só no navegador, uma vez.
  useEffect(() => comecarNoNavegador(), []);
  useDestinoDepoisDaRecarga();
  const dados = useRouteLoaderData<typeof loader>("root");
  useContaDaAba(dados?.conta, dados?.contaEm);
  useEffect(() => {
    if (dados?.semSessao) avisarFimDaSessao();
  }, [dados]);
  // Assinatura de avisos que não é de quem está na sessão sai ao abrir a web logada e na tela de Entrar; sem resposta do
  // servidor, fica, e a pergunta se repete no foco, na volta da rede e quando a página volta à vista.
  const emEntrar = useLocation().pathname === "/entrar";
  useEffect(() => {
    if (dados?.foraDaSessao || (dados?.semSessao && !emEntrar)) return;
    const limpar = () => void import("./pwa/assinatura").then((modulo) => modulo.limpar()).catch(() => {});
    const quando = ["focus", "online", "visibilitychange"]; // o último: no app instalado, o foco pode não disparar
    limpar();
    quando.forEach((evento) => window.addEventListener(evento, limpar));
    return () => quando.forEach((evento) => window.removeEventListener(evento, limpar));
  }, [dados?.foraDaSessao, dados?.semSessao, emEntrar]);
  // Quem ligou os avisos neste navegador continua recebendo: o registro é renovado ao abrir a web logada e ao entrar.
  const renovarAvisos = dados?.avisos === true && !dados.semSessao && !dados.foraDaSessao;
  useEffect(() => {
    if (!renovarAvisos) return;
    void import("./pwa/assinatura").then((modulo) => modulo.manter()).catch(() => {});
  }, [renovarAvisos]);
  return (
    <>
      <AvisoSemInternet />
      <AvisoDoNavegadorEmbutido />
      <AvisoDaContaAberta temConta={dados?.conta !== undefined} />
      <ContaDaTelaQueGrava email={dados?.contaDaRota} />
      <ConteudoDaTela>
        <Outlet />
      </ConteudoDaTela>
      <AvisoDeInformacaoAntiga />
      <Carregando />
    </>
  );
}

// TELA PROVISÓRIA: substituir pelo high-fi do Fabrício
export function ErrorBoundary({ error }: Route.ErrorBoundaryProps) {
  const naoEncontrado = isRouteErrorResponse(error) && error.status === 404;
  // Abrir outra tela sem internet cai aqui: a frase diz que foi a internet, e não um defeito.
  const semInternet = ehQuedaDaRede(error);
  const titulo = naoEncontrado ? textos.erro.naoEncontradoTitulo : semInternet ? textos.pwa.semConexao.titulo : textos.erro.inesperadoTitulo;
  const corpo = naoEncontrado ? textos.erro.naoEncontradoCorpo : semInternet ? textos.pwa.semConexao.corpo : textos.erro.inesperadoCorpo;
  // Link comum (recarrega a página): funciona mesmo com a chave desligada, quando só o início existe.
  const inicio = useHref("/");

  return (
    <main className="mx-auto flex min-h-dvh max-w-xl flex-col justify-center gap-4 p-6">
      <title>{titulo}</title>
      <h1 className="font-titulo text-3xl font-bold">{titulo}</h1>
      <p className="text-tinta-suave">{corpo}</p>
      {naoEncontrado ? null : <TentarDeNovo />}
      <p>
        <a href={inicio} className="font-semibold underline underline-offset-4">
          {textos.erro.voltarAoInicio}
        </a>
      </p>
    </main>
  );
}
