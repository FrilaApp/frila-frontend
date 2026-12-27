import { textos } from "../textos/pt-BR";

/**
 * A página "sem conexão" (item 1.10). O service worker (`public/app/sw.js`) guarda esta resposta ao instalar e a mostra
 * quando uma navegação em /app fica sem rede. Por isso ela se basta: sem arquivo de fora e sem dado de ninguém. O estilo
 * e o script são os embutidos abaixo, liberados na CSP pelo hash (sem `unsafe-inline`). Mudou esta página, suba o nome do
 * cache em `sw.js`: só assim o aparelho busca a versão nova.
 */
// TELA PROVISÓRIA: substituir pelo high-fi do Fabrício
const ESTILO =
  // Claro e escuro são os do app (marca/tokens.css e app.css).
  "body{margin:0;font-family:system-ui,-apple-system,sans-serif;line-height:1.5;background:#F9F6F4;color:#111111}" +
  'html[data-aparencia="escuro"]{color-scheme:dark}html[data-aparencia="escuro"] body{background:#111111;color:#FFFFFF}' +
  "main{max-width:36rem;min-height:100dvh;margin:0 auto;padding:1.5rem;display:flex;flex-direction:column;justify-content:center;gap:1rem}" +
  "h1{margin:0;font-size:1.875rem}p{margin:0}a{display:inline-flex;min-height:3rem;align-items:center;font-weight:700;color:inherit}";

// A aparência é escolha da pessoa no app (cookie `frila-aparencia`), e a página é guardada uma vez só: quem lê a escolha é
// este script, na hora em que ela aparece. Sem JavaScript, fica clara.
const SCRIPT = 'if(/(^|; )frila-aparencia=escuro(;|$)/.test(document.cookie))document.documentElement.dataset.aparencia="escuro"';

function escapar(texto: string): string {
  return texto.replace(/&/g, "&amp;").replace(/</g, "&lt;").replace(/>/g, "&gt;").replace(/"/g, "&quot;");
}

async function hashDe(embutido: string): Promise<string> {
  const resumo = await crypto.subtle.digest("SHA-256", new TextEncoder().encode(embutido));
  return btoa(String.fromCharCode(...new Uint8Array(resumo)));
}

export async function paginaSemConexao(): Promise<Response> {
  const t = textos.pwa.semConexao;
  const html =
    '<!doctype html><html lang="pt-BR"><head><meta charset="utf-8">' +
    '<meta name="viewport" content="width=device-width, initial-scale=1"><meta name="robots" content="noindex">' +
    `<title>${escapar(t.tituloDaAba)}</title><style>${ESTILO}</style><script>${SCRIPT}</script></head>` +
    `<body><main><p>${escapar(textos.marca)}</p><h1>${escapar(t.titulo)}</h1><p>${escapar(t.corpo)}</p>` +
    `<p><a href="/app/">${escapar(t.tentarDeNovo)}</a></p></main></body></html>`;
  return new Response(html, {
    headers: {
      "Content-Type": "text/html; charset=utf-8",
      "Content-Security-Policy": `default-src 'none'; style-src 'sha256-${await hashDe(ESTILO)}'; script-src 'sha256-${await hashDe(SCRIPT)}'; base-uri 'none'; form-action 'none'; frame-ancestors 'none'`,
      "Cache-Control": "no-cache",
    },
  });
}
