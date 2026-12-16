import { textos } from "../textos/pt-BR";

export const CAMINHO_CALLBACK_ANDROID = "/app/auth/callback";

// TELA PROVISÓRIA: substituir pelo high-fi do Fabrício
// A mesma tipografia de sistema e composição da página sem conexão, sem carregar recursos.
const ESTILO =
  "body{margin:0;font-family:system-ui,-apple-system,sans-serif;line-height:1.5;color-scheme:light dark}" +
  "main{max-width:36rem;min-height:100dvh;margin:0 auto;padding:1.5rem;box-sizing:border-box;display:flex;flex-direction:column;justify-content:center;gap:1rem}" +
  "h1{margin:0;font-size:1.875rem}p{margin:0}a{display:inline-flex;min-height:3rem;align-items:center;font-weight:700}";

export function respostaCallbackAndroid(metodo: string, webLigada: boolean, destinoHttps?: string): Response {
  const headers = new Headers({
    "Cache-Control": "no-store",
    "Referrer-Policy": "no-referrer",
    "X-Robots-Tag": "noindex, nofollow",
  });
  if (metodo !== "GET" && metodo !== "HEAD") {
    headers.set("Allow", "GET, HEAD");
    return new Response(null, { status: 405, headers });
  }
  if (destinoHttps !== undefined) {
    headers.set("Location", destinoHttps);
    return new Response(null, { status: 301, headers });
  }

  headers.set("Content-Type", "text/html; charset=utf-8");
  // O teste confere o hash contra o estilo entregue.
  headers.set("Content-Security-Policy", `default-src 'none'; style-src 'sha256-yUqMwo0ImYTtcR1ox12brL832jE+Jq1tDCcyFj5+Hic='; base-uri 'none'; form-action 'none'; frame-ancestors 'none'`);

  // O documento usa apenas textos fixos do catálogo. A transação pertence ao aparelho.
  const t = textos.callbackAndroid;
  const html =
    '<!doctype html><html lang="pt-BR"><head><meta charset="utf-8">' +
    '<meta name="viewport" content="width=device-width, initial-scale=1">' +
    `<title>${t.tituloDaAba}</title><style>${ESTILO}</style></head>` +
    `<body><main><p>${textos.marca}</p><h1>${t.titulo}</h1><p>${t.corpo}</p><p>${t.voltar}</p>` +
    (webLigada ? `<p><a href="/app/entrar">${t.entrarNaWeb}</a></p>` : "") +
    "</main></body></html>";
  return new Response(metodo === "HEAD" ? null : html, { headers });
}
