import { createHash } from "node:crypto";
import { afterEach, describe, expect, it, vi } from "vitest";

import worker from "../workers/app";

const { router } = vi.hoisted(() => ({
  router: vi.fn(() => new Response("resposta do Router", { status: 202 })),
}));
vi.mock("react-router", () => ({ createRequestHandler: () => router }));

const caminho = "/app/auth/callback";
const valores = {
  code: "codigo-ficticio-123",
  tx: "transacao-ficticia-456",
  state: "estado-ficticio-789",
  error: "erro-ficticio-123",
  error_description: '<img src=x onerror="alert(1)"> descrição fictícia',
};
const query = new URLSearchParams(valores).toString();

function pedidoHttp(url: string, opcoes?: RequestInit): Parameters<typeof worker.fetch>[0] {
  // Os testes Node não têm os metadados de borda da Cloudflare. O Worker usa só a API HTTP.
  return new Request(url, opcoes) as Parameters<typeof worker.fetch>[0];
}

function env(webLigada: boolean, ambiente = "dev"): Env {
  return { WEB_LIGADA: webLigada ? "1" : "0", AMBIENTE: ambiente } as Env;
}

function conferirCabecalhos(resposta: Response) {
  expect(resposta.headers.get("Cache-Control")).toBe("no-store");
  expect(resposta.headers.get("Referrer-Policy")).toBe("no-referrer");
  expect(resposta.headers.get("X-Robots-Tag")).toBe("noindex, nofollow");
  expect(resposta.headers.get("X-Content-Type-Options")).toBe("nosniff");
  expect(resposta.headers.has("Set-Cookie")).toBe(false);
}

async function conferirSemEco(resposta: Response) {
  const html = await resposta.text();
  const saida = html + JSON.stringify([...resposta.headers]);
  for (const valor of Object.values(valores)) {
    expect(saida).not.toContain(valor);
    expect(saida).not.toContain(encodeURIComponent(valor));
  }
  for (const campo of Object.keys(valores)) expect(saida).not.toContain(`${campo}=`);
  return html;
}

afterEach(() => {
  vi.unstubAllGlobals();
  vi.clearAllMocks();
});

describe("fallback do App Link Android no Worker", () => {
  it.each([true, false])("atende GET com WEB_LIGADA=%s sem chamar Router, Supabase nem GoTrue", async (webLigada) => {
    const rede = vi.fn();
    vi.stubGlobal("fetch", rede);
    const resposta = await worker.fetch(pedidoHttp(`https://frilabr.com${caminho}?${query}`, {
      headers: { Cookie: "sessao=valor-sintetico" },
    }), env(webLigada));
    expect(resposta.status).toBe(200);
    conferirCabecalhos(resposta);
    expect(resposta.headers.has("Location")).toBe(false);
    const html = await conferirSemEco(resposta);
    const semQuery = await worker.fetch(pedidoHttp(`https://frilabr.com${caminho}`), env(webLigada));
    expect(html).toBe(await semQuery.text());
    expect([...resposta.headers]).toEqual([...semQuery.headers]);
    expect(html).toContain("Continue no Frila no celular");
    expect(html).not.toMatch(/<script\b|\ssrc=/i);
    expect([...html.matchAll(/href="([^"]+)"/g)].map((m) => m[1])).toEqual(webLigada ? ["/app/entrar"] : []);
    const estilo = html.match(/<style>([^<]+)<\/style>/)?.[1] ?? "";
    const hash = createHash("sha256").update(estilo).digest("base64");
    expect(resposta.headers.get("Content-Security-Policy")).toContain(`default-src 'none'; style-src 'sha256-${hash}'`);
    expect(router).not.toHaveBeenCalled();
    expect(rede).not.toHaveBeenCalled();
  });

  it.each(["HEAD", "POST", "OPTIONS"])("trata %s sem corpo nem parâmetros", async (method) => {
    const resposta = await worker.fetch(pedidoHttp(`https://frilabr.com${caminho}/?${query}`, { method }), env(false));
    expect(resposta.status).toBe(method === "HEAD" ? 200 : 405);
    expect(resposta.headers.get("Allow")).toBe(method === "HEAD" ? null : "GET, HEAD");
    conferirCabecalhos(resposta);
    expect(await conferirSemEco(resposta)).toBe("");
    expect(router).not.toHaveBeenCalled();
  });

  it("redireciona HTTP de produção para HTTPS descartando a query inteira", async () => {
    const resposta = await worker.fetch(pedidoHttp(`http://frilabr.com${caminho}?${query}`), env(true, "producao"));
    expect(resposta.status).toBe(301);
    expect(resposta.headers.get("Location")).toBe(`https://frilabr.com${caminho}`);
    conferirCabecalhos(resposta);
    expect(await conferirSemEco(resposta)).toBe("");
    expect(router).not.toHaveBeenCalled();
  });

  it.each(["apple", "apple/retorno", "google", "google/retorno"])("preserva o roteamento de /entrar/%s", async (rota) => {
    const pedido = pedidoHttp(`https://frilabr.com/app/entrar/${rota}?${query}`);
    const ligada = await worker.fetch(pedido, env(true));
    expect(ligada.status).toBe(202);
    expect(router).toHaveBeenCalledExactlyOnceWith(pedido);
    expect(ligada.headers.get("Referrer-Policy")).toBe("strict-origin-when-cross-origin");

    const desligada = await worker.fetch(pedido, env(false));
    expect(desligada.status).toBe(302);
    expect(desligada.headers.get("Location")).toBe("https://frilabr.com/app/");
    expect(router).toHaveBeenCalledTimes(1);
  });
});
