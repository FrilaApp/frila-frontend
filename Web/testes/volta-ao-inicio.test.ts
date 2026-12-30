/**
 * Voltar ao início com um recado no endereço ("?sair=falhou"). No pedido de dados, o `/app` chegava repetido ao
 * navegador: "/app/app?sair=falhou", "Página não encontrada". Aqui roda o servidor do React Router de verdade, com o
 * `/app` na frente. Dados sintéticos.
 */
import { readdirSync, readFileSync } from "node:fs";
import { createRequestHandler, UNSAFE_withComponentProps, UNSAFE_withErrorBoundaryProps } from "react-router";
import { beforeEach, describe, expect, it, vi } from "vitest";

import * as entry from "../app/entry.server";
import * as root from "../app/root";
import * as aceitarTermos from "../app/rotas/aceitar-termos";
import * as sair from "../app/rotas/sair";
import { cookiesDaSessao } from "../app/servidor/sessao";
import { VERSAO_DOS_TERMOS } from "../app/versao";

import { marcaDaConta } from "../app/servidor/push";
vi.mock("cloudflare:workers", () => ({ env: { WEB_LIGADA: "1", AMBIENTE: "dev", SUPABASE_URL: "https://sintetico.supabase.co", SUPABASE_CHAVE_PUBLICAVEL: "sb_publishable_sintetica" } }));

const ORIGEM = "https://frilabr.com";
const token = `a.${btoa(JSON.stringify({ sub: "11111111-1111-4111-8111-111111111111", exp: Math.floor(Date.now() / 1000) + 3600 }))}.assinatura`;
const cookie = cookiesDaSessao({ access_token: token, refresh_token: "r-sintetico", expires_in: 3600, token_type: "bearer" }, true).map((linha) => linha.split(";")[0]).join("; ");

// O Auth confere a sessão e não consegue encerrá-la; o aceite dos termos falha.
beforeEach(() => {
  vi.stubGlobal("fetch", async (entrada: string | URL | Request, init?: RequestInit) => {
    const caminho = new URL(new Request(entrada, init).url).pathname;
    return new Response(null, { status: caminho.endsWith("/user") ? 200 : 500 });
  });
});

const rotas = {
  sair: { id: "sair", parentId: "root", path: "sair", module: sair },
  termos: { id: "termos", parentId: "root", path: "aceitar-termos", module: aceitarTermos },
} as Record<string, { id: string; parentId?: string; path: string; module: Record<string, unknown> }>;
Object.assign(rotas, { root: { id: "root", path: "", module: { ...root, default: UNSAFE_withComponentProps(root.default), ErrorBoundary: UNSAFE_withErrorBoundaryProps(root.ErrorBoundary) } } });
const manifesto = Object.fromEntries(Object.entries(rotas).map(([id, rota]) => [id, { id, parentId: rota.parentId, path: rota.path, module: `/app/${id}.js`, imports: [], css: [], hasLoader: Boolean(rota.module.loader), hasAction: Boolean(rota.module.action), hasErrorBoundary: Boolean(rota.module.ErrorBoundary) }]));
const atender = createRequestHandler({ entry: { module: entry }, routes: rotas, assets: { version: "teste", url: "/app/manifest.js", routes: manifesto, entry: { module: "/app/entry.js", imports: [] } }, basename: "/app", publicPath: "/app/", assetsBuildDirectory: "", future: {}, ssr: true, isSpaMode: false, prerender: [], routeDiscovery: { mode: "initial", manifestPath: "/__manifest" } } as never, "test");

/** Os padrões de rota do Worker em produção, lidos do `wrangler.jsonc`. */
const PADROES = (() => {
  const fonte = readFileSync(new URL("../wrangler.jsonc", import.meta.url), "utf8");
  const semComentarios = fonte.replace(/("(?:[^"\\]|\\.)*")|\/\/[^\n]*|\/\*[\s\S]*?\*\//g, (_, texto: string | undefined) => texto ?? "");
  return (JSON.parse(semComentarios) as { env: { producao: { routes: { pattern: string }[] } } }).env.producao.routes.map(({ pattern }) => pattern);
})();
/** Como a Cloudflare casa: o endereço inteiro, com os parâmetros; `*` no fim vale qualquer resto. */
const chegaAoWorker = (endereco: URL) => {
  const inteiro = `${endereco.host}${endereco.pathname}${endereco.search}`;
  return PADROES.some((padrao) => (padrao.endsWith("*") ? inteiro.startsWith(padrao.slice(0, -1)) : inteiro === padrao));
};
/** O pedido de dados que o React Router faz de um endereço. */
const pedidoDeDados = (endereco: URL) => {
  const dados = new URL(endereco);
  dados.pathname += dados.pathname.endsWith("/") ? "_.data" : ".data";
  return dados;
};

const enviar = async (caminho: string, campos: Record<string, string> = {}) =>
  atender(new Request(`${ORIGEM}/app/${caminho}`, { method: "POST", headers: { Cookie: cookie, Origin: ORIGEM }, body: new URLSearchParams({ ...campos, de_conta: await marcaDaConta("11111111-1111-4111-8111-111111111111") }) }));

describe.each([
  ["o Sair que falha", "sair", {}, "sair=falhou"],
  ["o aceite de uma versão velha dos termos", "aceitar-termos", { termos_versao: "0000-00-00" }, "termos=mudou"],
  ["o aceite dos termos que falha", "aceitar-termos", { termos_versao: VERSAO_DOS_TERMOS }, "termos=falhou"],
])("%s volta ao início", (_nome, caminho, campos, recado) => {
  it("com JavaScript (pedido de dados): o navegador carrega a página inteira, num endereço que chega ao Worker", async () => {
    const resposta = await enviar(`${caminho}.data`, campos);
    const corpo = await resposta.text();
    expect(resposta.headers.get("X-Remix-Reload-Document")).toBe("true");
    // Caminho que começa em "/" seria carregado como está, na raiz do site: o destino vai completo.
    expect(corpo).not.toMatch(/"\/[^"]*=/);
    const destino = new URL(/"(https:[^"]*)"/.exec(corpo)?.[1] ?? "about:blank");
    expect(destino.href).toBe(`${ORIGEM}/app/?${recado}`);
    expect(chegaAoWorker(destino)).toBe(true);
    // Se a página pedir os dados de novo, esse pedido também chega.
    expect(chegaAoWorker(pedidoDeDados(destino))).toBe(true);
    expect(chegaAoWorker(new URL(`${ORIGEM}/app/${caminho}.data`))).toBe(true);
  });

  it("sem JavaScript: o endereço é o início, com o recado", async () => {
    const resposta = await enviar(caminho, campos);
    const destino = new URL(resposta.headers.get("Location") ?? "", ORIGEM);
    expect([resposta.status, destino.pathname + destino.search]).toEqual([302, `/app/?${recado}`]);
    expect(chegaAoWorker(destino)).toBe(true);
  });
});

it("os três padrões de produção não casam com o início com parâmetro sem a barra", () => {
  expect(PADROES).toEqual(["frilabr.com/app", "frilabr.com/app/*", "frilabr.com/app.data"]);
  for (const endereco of ["/app?sair=falhou", "/app.data?sair=falhou", "/apps", "/"]) expect(chegaAoWorker(new URL(endereco, ORIGEM)), endereco).toBe(false);
  for (const endereco of ["/app", "/app.data", "/app/", "/app/?sair=falhou", "/app/_.data?sair=falhou"]) expect(chegaAoWorker(new URL(endereco, ORIGEM)), endereco).toBe(true);
});

it("nenhum redirecionamento novo para o início com recado usa o caminho solto", () => {
  const app = new URL("../app/", import.meta.url);
  const soltos = readdirSync(app, { recursive: true, encoding: "utf8" })
    .filter((arquivo) => /\.tsx?$/.test(arquivo))
    .filter((arquivo) => /redirect(Document)?\([^;]*["'`]\/[?#]/.test(readFileSync(new URL(arquivo, app), "utf8")));
  expect(soltos).toEqual([]);
});
