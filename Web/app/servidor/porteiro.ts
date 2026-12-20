/**
 * O que o Worker responde antes de entregar o pedido ao React Router.
 *
 * - Pedido que muda dado (POST e afins) só passa se veio de uma página do próprio endereço (cabeçalho `Origin`).
 *   Com o cookie `SameSite=Lax`, é a defesa contra pedido forjado por outro site (CSRF).
 *   Uma exceção, só com a entrada direta do Google ligada: o POST da volta, que vem do Google. Ali a defesa é o
 *   `state` preso ao cookie da transação (`google-direto.ts`).
 * - Em produção, GET/HEAD do callback Android por HTTP sobe para HTTPS sem a query. Nos demais caminhos,
 *   o redirecionamento mantém a URL para evitar enviar páginas ou cookies sem criptografia (achado A1 do Juiz).
 * - A web mora em /app. Pedido fora de /app vai para /app/.
 * - Com a chave desligada, só existem a página inicial (ela mostra "em breve"), a
 *   rota de saúde, a página "sem conexão", o texto neutro do push e o retorno informativo do Android.
 */
import { CAMINHO_CALLBACK_ANDROID, respostaCallbackAndroid } from "./callback-android";

export const BASE = "/app";
/** Pedidos de dados da página inicial (o React Router v8 pede `/app.data` ou `/app/_.data` ao navegar sem recarregar). */
const DADOS_DO_INICIO = new Set([`${BASE}.data`, `${BASE}/_.data`]);
// A página "sem conexão" e o texto neutro do push ficam abertos: o service worker os guarda ao instalar, com a chave
// ligada ou desligada. Nenhum dos dois tem dado de ninguém.
const SEMPRE_ABERTOS = new Set([BASE, `${BASE}/`, `${BASE}/saude`, `${BASE}/sem-conexao`, `${BASE}/avisos/texto-neutro`, ...DADOS_DO_INICIO]);
const RETORNO_DO_GOOGLE = `${BASE}/entrar/google/retorno`;
const METODOS_QUE_SO_LEEM = new Set(["GET", "HEAD", "OPTIONS"]);

export function respostaAntesDoApp(request: Request, opcoes: { webLigada: boolean; exigirHttps?: boolean; googleDireto?: boolean }): Response | null {
  const url = new URL(request.url);
  // Atende no Worker, antes do Router, para evitar middleware de sessão e qualquer
  // serialização da URL original. O upgrade HTTPS usa apenas a rota fixa.
  if (url.pathname === CAMINHO_CALLBACK_ANDROID || url.pathname === `${CAMINHO_CALLBACK_ANDROID}/`) {
    const destino = opcoes.exigirHttps && url.protocol === "http:"
      ? new URL(CAMINHO_CALLBACK_ANDROID, url.origin)
      : undefined;
    if (destino) destino.protocol = "https:";
    return respostaCallbackAndroid(request.method, opcoes.webLigada, destino?.href);
  }
  if (opcoes.exigirHttps && url.protocol === "http:") {
    url.protocol = "https:";
    return new Response(null, { status: 301, headers: { Location: url.toString(), "Cache-Control": "no-store" } });
  }
  const caminho = url.pathname;
  const dentroDaBase = caminho === BASE || caminho.startsWith(`${BASE}/`) || DADOS_DO_INICIO.has(caminho);

  const voltaDoGoogle = opcoes.googleDireto === true && request.method === "POST" && caminho === RETORNO_DO_GOOGLE;
  if (!voltaDoGoogle && !METODOS_QUE_SO_LEEM.has(request.method.toUpperCase()) && request.headers.get("Origin") !== url.origin) {
    return new Response(null, { status: 403, headers: { "Cache-Control": "no-store" } });
  }

  if (!dentroDaBase) {
    return redirecionar(url, `${BASE}/`);
  }
  if (opcoes.webLigada) {
    return null;
  }

  return SEMPRE_ABERTOS.has(caminho) ? null : redirecionar(url, `${BASE}/`);
}

function redirecionar(url: URL, caminho: string): Response {
  return new Response(null, {
    status: 302,
    headers: { Location: new URL(caminho, url.origin).toString(), "Cache-Control": "no-store" },
  });
}
