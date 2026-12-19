/**
 * Excluir a conta de quem tem "Entrar com a Apple" (App Review 5.1.1(v)): a ida à Apple depois da confirmação e a volta,
 * que só exclui com o `state` e a mesma conta. Dados sintéticos.
 */
import { createElement, type ComponentType } from "react";
import { renderToStaticMarkup } from "react-dom/server";
import { createStaticHandler, createStaticRouter, RouterContextProvider, StaticRouterProvider } from "react-router";
import { beforeEach, describe, expect, it, vi } from "vitest";

import { contextoDaSessao } from "../app/contexto";
import { loader as voltaDaApple } from "../app/rotas/conta/apple-exclusao";
import MinhaConta, { action as excluir, loader as naConta } from "../app/rotas/conta/dados";
import { criarAuth } from "../app/servidor/auth";
import { politicaDeConteudo } from "../app/servidor/cabecalhos";
import { destinoDocumentoPendente } from "../app/servidor/pendencia-documento";
import { textos } from "../app/textos/pt-BR";
import { recusa } from "./contratante-apoio";

const mundo = vi.hoisted(() => ({
  servicesId: "br.exemplo.web" as string | null,
  temApple: true as boolean | null,
  funcoes: { POST: vi.fn() },
  identidade: vi.fn(),
}));
vi.mock("cloudflare:workers", () => ({ env: { WEB_LIGADA: "1" } }));
vi.mock("../app/servidor/deste-ambiente", () => ({
  appleServicesId: () => mundo.servicesId,
  authDesteAmbiente: () => ({ temIdentidadeApple: mundo.identidade }),
  funcoesDoUsuario: () => mundo.funcoes,
}));

const t = textos.contaDados.excluir;
const CODIGO = "c0d1g0-sintetico.0.abcd";
const excluida = () => ({ data: { perfil_removido_em: "x", dados_apagados_ate: "2027-01-02", turnos_cancelados: 0 }, response: new Response(null, { status: 202 }) });

function argumentos(caminho: string, opcoes: { dados?: Record<string, string>; cookie?: string; usuario?: string | null } = {}) {
  const context = new RouterContextProvider();
  const usuario = opcoes.usuario === undefined ? "u1" : opcoes.usuario;
  if (usuario) context.set(contextoDaSessao, { acesso: "sintetico", usuarioId: usuario, email: "pessoa@example.com", visitante: null });
  const headers = new Headers({ Origin: "https://frilabr.com" });
  if (opcoes.cookie) headers.set("Cookie", opcoes.cookie);
  const request = new Request(`https://frilabr.com/app${caminho}`, {
    method: opcoes.dados ? "POST" : "GET",
    headers,
    body: opcoes.dados ? new URLSearchParams(opcoes.dados) : undefined,
  });
  return { request, context, params: {}, url: new URL(request.url), matches: [] } as never;
}

/** A resposta devolvida ou lançada pela rota. */
async function resposta(promessa: Promise<unknown>): Promise<Response> {
  try {
    const valor = await promessa;
    if (valor instanceof Response) return valor;
    throw new Error(`esperava uma resposta, veio ${JSON.stringify(valor)}`);
  } catch (lancado) {
    if (lancado instanceof Response) return lancado;
    throw lancado;
  }
}

/** Confirma a exclusão e devolve o que a volta precisa: o `state` e o cookie gravado. */
async function ida() {
  const r = await resposta(excluir(argumentos("/conta", { dados: { ciente: "sim" } })));
  const destino = new URL(r.headers.get("Location") ?? "");
  const linha = r.headers.getSetCookie()[0] ?? "";
  return { r, destino, linha, cookie: linha.split(";")[0] ?? "", state: destino.searchParams.get("state") ?? "" };
}

const voltar = (consulta: string, opcoes: Parameters<typeof argumentos>[1] = {}) =>
  resposta(voltaDaApple(argumentos(`/conta/apple-exclusao${consulta}`, opcoes)));

const PEDIDO_GASTO = "__Host-frila-apple-exclusao=; Path=/; Max-Age=0; HttpOnly; SameSite=Lax; Secure";

beforeEach(() => {
  mundo.servicesId = "br.exemplo.web";
  mundo.temApple = true;
  mundo.identidade.mockReset().mockImplementation(async () => mundo.temApple);
  mundo.funcoes.POST.mockReset().mockImplementation(async () => excluida());
});

describe("excluir com Apple: a ida", () => {
  it("depois da confirmação, vai à Apple com state novo, preso em cookie HttpOnly de vida curta; nada é excluído", async () => {
    const { r, destino, linha, state } = await ida();
    expect(r.status).toBe(302);
    expect(destino.origin + destino.pathname).toBe("https://appleid.apple.com/auth/authorize");
    expect(Object.fromEntries(destino.searchParams)).toEqual({
      client_id: "br.exemplo.web",
      redirect_uri: "https://frilabr.com/app/conta/apple-exclusao",
      response_type: "code",
      response_mode: "query",
      state,
    });
    expect(linha).toBe(`__Host-frila-apple-exclusao=${state}.u1; Path=/; Max-Age=600; HttpOnly; SameSite=Lax; Secure`);
    expect((await ida()).state).not.toBe(state);
    expect(mundo.funcoes.POST).not.toHaveBeenCalled();
  });

  it("sem a ciência marcada não vai à Apple", async () => {
    expect(await excluir(argumentos("/conta", { dados: {} }))).toEqual({ falha: "sem_confirmacao" });
    expect(mundo.identidade).not.toHaveBeenCalled();
  });

  it("sem identidade apple, exclui direto e sem os campos da Apple", async () => {
    mundo.temApple = false;
    const r = await resposta(excluir(argumentos("/conta", { dados: { ciente: "sim" } })));
    expect(r.headers.get("Location")).toBe("/entrar");
    expect(mundo.funcoes.POST).toHaveBeenCalledWith("/excluir-conta", expect.objectContaining({ body: { confirmar: true } }));
  });

  it("sem o Services ID (Prod hoje), nem pergunta ao Auth", async () => {
    mundo.servicesId = null;
    const r = await resposta(excluir(argumentos("/conta", { dados: { ciente: "sim" } })));
    expect(r.headers.get("Location")).toBe("/entrar");
    expect(mundo.identidade).not.toHaveBeenCalled();
    expect(mundo.funcoes.POST).toHaveBeenCalledWith("/excluir-conta", expect.objectContaining({ body: { confirmar: true } }));
  });

  it("Auth fora: não dá para saber, então não exclui", async () => {
    mundo.temApple = null;
    expect(await excluir(argumentos("/conta", { dados: { ciente: "sim" } }))).toEqual({ falha: "indisponivel" });
    expect(mundo.funcoes.POST).not.toHaveBeenCalled();
  });

  it("\"Excluir mesmo assim\" exclui sem a Apple, ainda exigindo a ciência", async () => {
    expect(await excluir(argumentos("/conta", { dados: { apple: "pular" } }))).toEqual({ falha: "sem_confirmacao" });
    const r = await resposta(excluir(argumentos("/conta", { dados: { ciente: "sim", apple: "pular" } })));
    expect(r.headers.get("Location")).toBe("/entrar");
    expect(mundo.identidade).not.toHaveBeenCalled();
    expect(mundo.funcoes.POST).toHaveBeenCalledWith("/excluir-conta", expect.objectContaining({ body: { confirmar: true } }));
  });
});

describe("excluir com Apple: a volta", () => {
  it("sucesso: manda o código com apple_origem web, apaga os cookies e o código não aparece em resposta nem log", async () => {
    const espioes = (["log", "info", "warn", "error"] as const).map((nivel) => vi.spyOn(console, nivel).mockImplementation(() => {}));
    try {
      const { state, cookie } = await ida();
      const r = await voltar(`?code=${CODIGO}&state=${state}`, { cookie });
      expect(mundo.funcoes.POST).toHaveBeenCalledWith(
        "/excluir-conta",
        expect.objectContaining({ body: { confirmar: true, apple_authorization_code: CODIGO, apple_origem: "web" } }),
      );
      expect(r.status).toBe(302);
      expect(r.headers.get("Location")).toBe("/entrar");
      expect(r.headers.get("Cache-Control")).toBe("no-store");
      expect(r.headers.get("Referrer-Policy")).toBe("no-referrer");
      const cookies = r.headers.getSetCookie();
      expect(cookies).toContain(PEDIDO_GASTO);
      for (const nome of ["__Host-frila-acesso=", "__Host-frila-renovacao=", "frila_aparelho="]) {
        expect(cookies.some((linha) => linha.includes(nome) && linha.includes("Max-Age=0")), nome).toBe(true);
      }
      expect(await r.text()).toBe("");
      expect([...r.headers].join()).not.toContain(CODIGO);
      for (const espiao of espioes) expect(espiao).not.toHaveBeenCalled();
    } finally {
      for (const espiao of espioes) espiao.mockRestore();
    }
  });

  it("cancelado na Apple: volta à conta, gasta o pedido e mantém a sessão", async () => {
    const { state, cookie } = await ida();
    const r = await voltar(`?error=user_cancelled_authorize&state=${state}`, { cookie });
    expect(r.headers.get("Location")).toBe("/conta?apple=cancelada#excluir");
    expect(r.headers.getSetCookie()).toEqual([PEDIDO_GASTO]);
    expect(mundo.funcoes.POST).not.toHaveBeenCalled();
  });

  it.each([
    ["outro erro da Apple", "?error=invalid_request"],
    ["sem código", "?"],
    ["código malformado", "?code=a%20b"],
  ])("%s: não exclui e avisa", async (_caso, consulta) => {
    const { state, cookie } = await ida();
    const r = await voltar(`${consulta}&state=${state}`, { cookie });
    expect(r.headers.get("Location")).toBe("/conta?apple=falhou#excluir");
    expect(mundo.funcoes.POST).not.toHaveBeenCalled();
  });

  it.each([
    ["state errado", `?code=${CODIGO}&state=outro`],
    ["sem state", `?code=${CODIGO}`],
  ])("%s: não exclui nem apaga o pedido em andamento", async (_caso, consulta) => {
    const { cookie } = await ida();
    const r = await voltar(consulta, { cookie });
    expect(r.headers.get("Location")).toBe("/conta?apple=falhou#excluir");
    expect(r.headers.getSetCookie()).toEqual([]);
    expect(mundo.funcoes.POST).not.toHaveBeenCalled();
  });

  it("link de fora, sem confirmação antes (sem cookie): não exclui", async () => {
    const r = await voltar(`?code=${CODIGO}&state=qualquer`);
    expect(r.headers.get("Location")).toBe("/conta?apple=falhou#excluir");
    expect(mundo.funcoes.POST).not.toHaveBeenCalled();
  });

  it("sessão trocada entre a ida e a volta: não exclui a outra conta", async () => {
    const { state, cookie } = await ida();
    const r = await voltar(`?code=${CODIGO}&state=${state}`, { cookie, usuario: "u2" });
    expect(r.headers.get("Location")).toBe("/conta?apple=falhou#excluir");
    expect(r.headers.getSetCookie()).toEqual([PEDIDO_GASTO]);
    expect(mundo.funcoes.POST).not.toHaveBeenCalled();
  });

  it("sessão vencida: manda entrar e não exclui", async () => {
    const { state, cookie } = await ida();
    const r = await voltar(`?code=${CODIGO}&state=${state}`, { cookie, usuario: null });
    expect(r.headers.get("Location")).toBe("/entrar");
    expect(r.headers.getSetCookie()).toEqual([PEDIDO_GASTO]);
    expect(mundo.funcoes.POST).not.toHaveBeenCalled();
  });

  it.each([
    ["servidor fora (500)", async () => recusa(500), "indisponivel"],
    ["servidor sem resposta", async () => Promise.reject(new Error("prazo")), "indisponivel"],
    ["único administrador", async () => recusa(409, "administrador_unico"), "administrador_unico"],
  ])("%s: não apaga a sessão e diz o motivo", async (_caso, falha, motivo) => {
    mundo.funcoes.POST.mockImplementation(falha);
    const { state, cookie } = await ida();
    const r = await voltar(`?code=${CODIGO}&state=${state}`, { cookie });
    expect(r.headers.get("Location")).toBe(`/conta?apple=${motivo}#excluir`);
    expect(r.headers.getSetCookie()).toEqual([PEDIDO_GASTO]);
  });

  it("conta já excluída (401): sai como no sucesso", async () => {
    mundo.funcoes.POST.mockImplementation(async () => recusa(401));
    const { state, cookie } = await ida();
    expect((await voltar(`?code=${CODIGO}&state=${state}`, { cookie })).headers.get("Location")).toBe("/entrar");
  });

  it("sem o Services ID, a rota não existe", async () => {
    mundo.servicesId = null;
    expect((await voltar(`?code=${CODIGO}&state=x`)).status).toBe(404);
    expect(mundo.funcoes.POST).not.toHaveBeenCalled();
  });
});

async function tela(dados: unknown, actionData?: unknown) {
  const Tela = MinhaConta as unknown as ComponentType<never>;
  const handler = createStaticHandler([{ id: "tela", path: "/", loader: () => dados, Component: () => createElement(Tela, { loaderData: dados, actionData } as never) }]);
  const contexto = await handler.query(new Request("https://frilabr.com/"));
  if (contexto instanceof Response) throw contexto;
  const router = createStaticRouter(handler.dataRoutes, contexto);
  return renderToStaticMarkup(createElement(StaticRouterProvider, { router, context: contexto, hydrate: false }));
}

describe("excluir com Apple: a página da conta", () => {
  const PULAR = /<button(?=[^>]*name="apple")(?=[^>]*value="pular")/;

  it("o loader só reconhece os motivos conhecidos e diz se a conta usa a Apple", async () => {
    expect(await naConta(argumentos("/conta?apple=cancelada"))).toMatchObject({ voltaDaApple: "cancelada", comApple: true });
    expect(await naConta(argumentos("/conta?apple=toString"))).toMatchObject({ voltaDaApple: null });
    mundo.temApple = null;
    expect(await naConta(argumentos("/conta"))).toMatchObject({ voltaDaApple: null, comApple: false });
  });

  it("quem aperta Voltar na tela da Apple vê como excluir mesmo assim (só a própria conta)", async () => {
    const { cookie } = await ida();
    expect(await naConta(argumentos("/conta", { cookie }))).toMatchObject({ voltaDaApple: "falhou" });
    expect(await naConta(argumentos("/conta", { cookie, usuario: "u2" }))).toMatchObject({ voltaDaApple: null });
    expect(await naConta(argumentos("/conta"))).toMatchObject({ voltaDaApple: null });
    mundo.servicesId = null;
    expect(await naConta(argumentos("/conta", { cookie }))).toMatchObject({ voltaDaApple: null });
  });

  it("excluir mesmo assim depois do Voltar também apaga o pedido em aberto", async () => {
    const { cookie } = await ida();
    const r = await resposta(excluir(argumentos("/conta", { dados: { ciente: "sim", apple: "pular" }, cookie })));
    expect(r.headers.getSetCookie()).toContain(PEDIDO_GASTO);
  });

  it("sem Apple: a página é a de sempre", async () => {
    const pagina = await tela({ exportar: null, voltaDaApple: null, comApple: false });
    expect(pagina).toContain(t.botao);
    expect(pagina).not.toContain(t.passaPelaApple);
    expect(pagina).not.toMatch(PULAR);
  });

  it("com Apple: avisa antes de confirmar", async () => {
    const pagina = await tela({ exportar: null, voltaDaApple: null, comApple: true });
    expect(pagina).toContain(t.passaPelaApple);
    expect(pagina).not.toMatch(PULAR);
  });

  it("voltou sem excluir: diz o que houve, oferece tentar de novo e excluir mesmo assim", async () => {
    const pagina = await tela({ exportar: null, voltaDaApple: "cancelada", comApple: true });
    expect(pagina).toContain(t.voltaDaApple.cancelada);
    expect(pagina).toContain(t.tentarComApple);
    expect(pagina).toMatch(PULAR);
    expect(pagina).toContain(t.excluirMesmoAssim);
  });

  it("único administrador: só o erro, sem \"mesmo assim\"", async () => {
    const pagina = await tela({ exportar: null, voltaDaApple: "administrador_unico", comApple: true });
    expect(pagina).toContain(t.voltaDaApple.administrador_unico);
    expect(pagina).not.toMatch(PULAR);
  });
});

describe("excluir com Apple: o que sustenta o fluxo", () => {
  const AMBIENTE = { url: "https://exemplo.supabase.co", chavePublicavel: "sb_publishable_sintetica" };
  const com = (buscar: () => Promise<Response>) => criarAuth(AMBIENTE, { fetch: buscar as unknown as typeof fetch });
  const usuario = (identities: unknown) => async () => new Response(JSON.stringify({ id: "u1", identities }), { status: 200 });

  it("a identidade apple vem das identities do Auth; falha é \"não sei\"", async () => {
    expect(await com(usuario([{ provider: "email" }, { provider: "apple" }])).temIdentidadeApple("x")).toBe(true);
    expect(await com(usuario([{ provider: "google" }])).temIdentidadeApple("x")).toBe(false);
    expect(await com(usuario(undefined)).temIdentidadeApple("x")).toBe(false);
    expect(await com(async () => new Response(null, { status: 500 })).temIdentidadeApple("x")).toBeNull();
    expect(await com(async () => Promise.reject(new Error("rede"))).temIdentidadeApple("x")).toBeNull();
  });

  it("a CSP deixa o envio sem JavaScript seguir só até a Apple", () => {
    expect(politicaDeConteudo("n")).toContain("form-action 'self' https://appleid.apple.com;");
  });

  it("documento pendente não desvia a volta (o código se perderia)", async () => {
    expect(await destinoDocumentoPendente(null, "/app/conta/apple-exclusao")).toBeNull();
  });

  it("só o DEV tem o Services ID: em produção, a exclusão segue direta", async () => {
    const { readFileSync } = await import("node:fs");
    const bruto = readFileSync(new URL("../wrangler.jsonc", import.meta.url), "utf8");
    const config = JSON.parse(bruto.replace(/\/\*[\s\S]*?\*\/|^\s*\/\/.*$/gm, "")) as { vars: Record<string, string>; env: { producao: { vars: Record<string, string> } } };
    expect(config.vars.APPLE_SERVICES_ID).toBeTruthy();
    expect(Object.keys(config.env.producao.vars)).not.toContain("APPLE_SERVICES_ID");
  });
});
