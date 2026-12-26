/**
 * Excluir a conta de quem tem "Entrar com a Apple" (App Review 5.1.1(v)): a ida à Apple depois da confirmação e a volta,
 * que só exclui com o `state`, a mesma conta, a mesma sessão e dentro do prazo. Todo envio que exclui (com ou sem Apple)
 * leva a prova da tela em que foi confirmado. Dados sintéticos.
 */
import { createElement, type ComponentType } from "react";
import { renderToStaticMarkup } from "react-dom/server";
import { createStaticHandler, createStaticRouter, RouterContextProvider, StaticRouterProvider } from "react-router";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";

import { contextoDaSessao } from "../app/contexto";
import handleRequest from "../app/entry.server";
import { loader as voltaDaApple } from "../app/rotas/conta/apple-exclusao";
import MinhaConta, { action as excluir, loader as naConta } from "../app/rotas/conta/dados";
import { action as sair } from "../app/rotas/sair";
import { criarAuth } from "../app/servidor/auth";
import { destinoDocumentoPendente } from "../app/servidor/pendencia-documento";
import { contaDados } from "../app/textos/conta-dados";
import { recusa } from "./contratante-apoio";

const mundo = vi.hoisted(() => ({
  servicesId: "br.exemplo.web" as string | null,
  temApple: true as boolean | null,
  funcoes: { POST: vi.fn() },
  identidade: vi.fn(),
  conferir: vi.fn(),
  revogar: vi.fn(),
}));
vi.mock("cloudflare:workers", () => ({ env: { WEB_LIGADA: "1" } }));
vi.mock("../app/servidor/deste-ambiente", () => ({
  appleServicesId: () => mundo.servicesId,
  authDesteAmbiente: () => ({ temIdentidadeApple: mundo.identidade, conferir: mundo.conferir, revogarDispositivos: mundo.revogar, encerrar: async () => ({ ok: true }) }),
  funcoesDoUsuario: () => mundo.funcoes,
}));

const t = contaDados.excluir;
const CODIGO = "c0d1g0-sintetico.0.abcd";
const excluida = () => ({ data: { perfil_removido_em: "x", dados_apagados_ate: "2027-01-02", turnos_cancelados: 0 }, response: new Response(null, { status: 202 }) });

/** Token de acesso sintético: o que importa aqui é o dono (`sub`), a sessão (`session_id`) e a emissão. */
function token(usuario: string, sessao = `sessao-de-${usuario}`, emissao = 1): string {
  const corpo = btoa(JSON.stringify({ sub: usuario, session_id: sessao, iat: emissao }));
  return `cabecalho.${corpo}.assinatura-${usuario}-${sessao}-${emissao}`;
}

type Opcoes = { dados?: Record<string, string>; cookie?: string; usuario?: string | null; sessao?: string; emissao?: number };

function argumentos(caminho: string, opcoes: Opcoes = {}) {
  const context = new RouterContextProvider();
  const usuario = opcoes.usuario === undefined ? "u1" : opcoes.usuario;
  if (usuario) context.set(contextoDaSessao, { acesso: token(usuario, opcoes.sessao, opcoes.emissao), usuarioId: usuario, email: "pessoa@example.com", visitante: null });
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

/** A prova que a tela da conta põe no formulário, para quem a abriu. */
async function provaDaTela(quem: Opcoes = {}): Promise<string> {
  const dados = (await naConta(argumentos("/conta", { usuario: quem.usuario, sessao: quem.sessao, emissao: quem.emissao }))) as { tela?: string };
  return dados.tela ?? "";
}

/** Envia o formulário da tela aberta por `tela`, com a sessão que o navegador tiver em `agora`. */
async function enviar(campos: Record<string, string>, agora: Opcoes = {}, tela: Opcoes = agora) {
  return excluir(argumentos("/conta", { ...agora, dados: { ...campos, tela: await provaDaTela(tela) } }));
}

/** Confirma a exclusão e devolve o que a volta precisa: o `state` e o cookie gravado. */
async function ida(quem: Opcoes = {}) {
  const r = await resposta(enviar({ ciente: "sim" }, quem));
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
  mundo.conferir.mockReset().mockImplementation(async () => ({ ok: true }));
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
    expect(linha).toMatch(new RegExp(`^__Host-frila-apple-exclusao=${state}\\.\\d+\\.[0-9a-f]{64}; Path=/; Max-Age=600; HttpOnly; SameSite=Lax; Secure$`));
    expect((await ida()).state).not.toBe(state);
    expect(mundo.funcoes.POST).not.toHaveBeenCalled();
  });

  it("sem a ciência marcada não vai à Apple", async () => {
    expect(await excluir(argumentos("/conta", { dados: {} }))).toEqual({ falha: "sem_confirmacao" });
    expect(mundo.identidade).not.toHaveBeenCalled();
    expect(mundo.funcoes.POST).not.toHaveBeenCalled();
  });

  it("sem identidade apple, exclui direto e sem os campos da Apple", async () => {
    mundo.temApple = false;
    const r = await resposta(enviar({ ciente: "sim" }));
    expect(r.headers.get("Location")).toBe("/entrar");
    expect(mundo.funcoes.POST).toHaveBeenCalledWith("/excluir-conta", expect.objectContaining({ body: { confirmar: true } }));
  });

  it("sem o Services ID (Prod hoje), nem pergunta ao Auth", async () => {
    mundo.servicesId = null;
    const r = await resposta(enviar({ ciente: "sim" }));
    expect(r.headers.get("Location")).toBe("/entrar");
    expect(mundo.identidade).not.toHaveBeenCalled();
    expect(mundo.funcoes.POST).toHaveBeenCalledWith("/excluir-conta", expect.objectContaining({ body: { confirmar: true } }));
  });

  it("Auth fora: não dá para saber, então não exclui", async () => {
    mundo.temApple = null;
    expect(await enviar({ ciente: "sim" })).toEqual({ falha: "indisponivel" });
    expect(mundo.funcoes.POST).not.toHaveBeenCalled();
  });

  it("\"Excluir mesmo assim\" exclui sem a Apple, ainda exigindo a ciência", async () => {
    expect(await enviar({ apple: "pular" })).toEqual({ falha: "sem_confirmacao" });
    const tela = await provaDaTela();
    mundo.identidade.mockClear();
    const r = await resposta(excluir(argumentos("/conta", { dados: { ciente: "sim", apple: "pular", tela } })));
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
  ])("%s: não exclui e o pedido morre na volta", async (_caso, consulta) => {
    const { cookie } = await ida();
    const r = await voltar(consulta, { cookie });
    expect(r.headers.get("Location")).toBe("/conta?apple=nao_confirmada#excluir");
    expect(r.headers.getSetCookie()).toEqual([PEDIDO_GASTO]);
    expect(mundo.funcoes.POST).not.toHaveBeenCalled();
  });

  it("link de fora, sem confirmação antes (sem cookie): não exclui", async () => {
    const r = await voltar(`?code=${CODIGO}&state=qualquer`);
    expect(r.headers.get("Location")).toBe("/conta?apple=nao_confirmada#excluir");
    expect(mundo.funcoes.POST).not.toHaveBeenCalled();
  });

  it("sessão trocada entre a ida e a volta: não exclui a outra conta", async () => {
    const { state, cookie } = await ida();
    const r = await voltar(`?code=${CODIGO}&state=${state}`, { cookie, usuario: "u2" });
    expect(r.headers.get("Location")).toBe("/conta?apple=nao_confirmada#excluir");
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
    // Sem resposta, a web espera o servidor acabar antes de conferir a conta: aqui essa espera passa na hora.
    const relogio = setTimeout;
    const espera = vi.spyOn(globalThis, "setTimeout").mockImplementation(((seguir: () => void, ms = 0) => relogio(seguir, ms > 5000 ? 0 : ms)) as typeof setTimeout);
    const r = await voltar(`?code=${CODIGO}&state=${state}`, { cookie }).finally(() => espera.mockRestore());
    expect(r.headers.get("Location")).toBe(`/conta?apple=${motivo}#excluir`);
    expect(r.headers.getSetCookie()).toEqual([PEDIDO_GASTO]);
  });

  it("401: conta já excluída sai como no sucesso; conta de pé volta com o erro, sem sair", async () => {
    mundo.funcoes.POST.mockImplementation(async () => recusa(401));
    const [primeira, segunda] = [await ida(), await ida()];
    const daVolta = await voltar(`?code=${CODIGO}&state=${primeira.state}`, { cookie: primeira.cookie });
    expect(daVolta.headers.get("Location")).toBe("/conta?apple=indisponivel#excluir");
    expect(daVolta.headers.getSetCookie()).toEqual([PEDIDO_GASTO]);
    mundo.conferir.mockResolvedValue({ ok: false, motivo: "recusada", contaApagada: true });
    expect((await voltar(`?code=${CODIGO}&state=${segunda.state}`, { cookie: segunda.cookie })).headers.get("Location")).toBe("/entrar");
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

  it("quem aperta Voltar na tela da Apple vê como excluir mesmo assim, e o pedido morre ali", async () => {
    const { cookie, state } = await ida();
    const r = await resposta(naConta(argumentos("/conta", { cookie })));
    // A volta pode estar em andamento em outra aba: a tela não afirma que a conta continua.
    expect(r.headers.get("Location")).toBe("/conta?apple=nao_confirmada#excluir");
    expect(r.headers.getSetCookie()).toEqual([PEDIDO_GASTO]);
    expect(await naConta(argumentos("/conta?apple=nao_confirmada"))).toMatchObject({ voltaDaApple: "nao_confirmada" });
    // O navegador obedeceu ao Set-Cookie: a Apple que ainda responder não exclui mais nada.
    expect((await voltar(`?code=${CODIGO}&state=${state}`)).headers.get("Location")).toBe("/conta?apple=nao_confirmada#excluir");
    expect(mundo.funcoes.POST).not.toHaveBeenCalled();
  });

  it("pedido em aberto de outra conta: apaga sem dizer nada a quem está aqui", async () => {
    const { cookie } = await ida();
    const r = await resposta(naConta(argumentos("/conta", { cookie, usuario: "u2" })));
    expect(r.headers.get("Location")).toBe("/conta");
    expect(r.headers.getSetCookie()).toEqual([PEDIDO_GASTO]);
  });

  it("sem o Services ID, ?apple=cancelada não muda nada na tela", async () => {
    mundo.servicesId = null;
    expect(await naConta(argumentos("/conta?apple=cancelada"))).toEqual(await naConta(argumentos("/conta")));
    expect(await naConta(argumentos("/conta?apple=cancelada"))).toMatchObject({ voltaDaApple: null, comApple: false });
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

  async function formActionDe(caminho: string, rota: string): Promise<string | undefined> {
    vi.stubEnv("PROD", true);
    try {
      const contexto = { staticHandlerContext: { matches: [{ route: { id: "root" } }, { route: { id: rota } }] } };
      const pedido = new Request(`https://frilabr.com${caminho}`, { method: "HEAD" });
      const r = await handleRequest(pedido, 200, new Headers(), contexto as never);
      return r.headers.get("Content-Security-Policy")?.split("; ").find((diretiva) => diretiva.startsWith("form-action"));
    } finally {
      vi.unstubAllEnvs();
    }
  }

  it("a CSP libera a Apple no form-action só na página da exclusão, e só com o Services ID", async () => {
    expect(await formActionDe("/app/conta", "rotas/conta/dados")).toBe("form-action 'self' https://appleid.apple.com");
    expect(await formActionDe("/app/conta/aparencia", "rotas/conta/aparencia")).toBe("form-action 'self'");
    expect(await formActionDe("/app/entrar", "rotas/entrar")).toBe("form-action 'self'");
    mundo.servicesId = null;
    expect(await formActionDe("/app/conta", "rotas/conta/dados")).toBe("form-action 'self'");
  });

  it("documento pendente não desvia a volta (o código se perderia)", async () => {
    expect(await destinoDocumentoPendente(null, "/app/conta/apple-exclusao")).toBeNull();
  });

  it("DEV e produção têm o Services ID; em produção isso não mostra botão de entrada", async () => {
    const { readFileSync } = await import("node:fs");
    const bruto = readFileSync(new URL("../wrangler.jsonc", import.meta.url), "utf8");
    const config = JSON.parse(bruto.replace(/\/\*[\s\S]*?\*\/|^\s*\/\/.*$/gm, "")) as { vars: Record<string, string>; env: { producao: { vars: Record<string, string> } } };
    expect(config.vars.APPLE_SERVICES_ID).toBeTruthy();
    expect(config.env.producao.vars.APPLE_SERVICES_ID).toBe("com.frila.org.app.web");
    expect(Object.keys(config.env.producao.vars)).not.toContain("APPLE_ENTRAR");
  });
});

const PARA_RECARREGAR = "/conta?sessao=mudou#excluir";

describe("excluir: a prova da conta e da sessão em que a tela foi montada", () => {
  const A: Opcoes = { usuario: "u1", sessao: "a1" };

  it.each([
    ["formulário direto, sem Apple", { ciente: "sim" }, false],
    ["\"Excluir mesmo assim\"", { ciente: "sim", apple: "pular" }, true],
    ["botão que vai à Apple", { ciente: "sim" }, true],
  ])("%s: aberto em A e enviado com B não exclui B; recarrega e avisa", async (_caso, campos, temApple) => {
    mundo.temApple = temApple;
    const r = await resposta(enviar(campos, { usuario: "u2", sessao: "b1" }, A));
    expect(r.headers.get("Location")).toBe(PARA_RECARREGAR);
    expect(r.headers.getSetCookie()).toEqual([]);
    expect(mundo.funcoes.POST).not.toHaveBeenCalled();
  });

  it.each([
    ["sem Apple", { ciente: "sim" }],
    ["\"Excluir mesmo assim\"", { ciente: "sim", apple: "pular" }],
  ])("%s: tela de antes de sair (A1) não vale depois de entrar de novo (A2)", async (_caso, campos) => {
    mundo.temApple = false;
    const r = await resposta(enviar(campos, { usuario: "u1", sessao: "a2" }, A));
    expect(r.headers.get("Location")).toBe(PARA_RECARREGAR);
    expect(mundo.funcoes.POST).not.toHaveBeenCalled();
  });

  it.each([
    ["sem prova", ""],
    ["prova inventada", "0".repeat(64)],
  ])("%s: não exclui", async (_caso, tela) => {
    const r = await resposta(excluir(argumentos("/conta", { ...A, dados: { ciente: "sim", apple: "pular", tela } })));
    expect(r.headers.get("Location")).toBe(PARA_RECARREGAR);
    expect(mundo.funcoes.POST).not.toHaveBeenCalled();
  });

  it("token renovado com a tela aberta: recarrega em vez de excluir, e o envio seguinte vale", async () => {
    mundo.temApple = false;
    const renovada = { ...A, emissao: 2 };
    expect((await resposta(enviar({ ciente: "sim" }, renovada, A))).headers.get("Location")).toBe(PARA_RECARREGAR);
    expect(mundo.funcoes.POST).not.toHaveBeenCalled();
    expect((await resposta(enviar({ ciente: "sim" }, renovada))).headers.get("Location")).toBe("/entrar");
    expect(mundo.funcoes.POST).toHaveBeenCalledTimes(1);
  });

  it("a tela avisa, pede a confirmação de novo e não mostra o token", async () => {
    const dados = await naConta(argumentos("/conta?sessao=mudou", A));
    expect(JSON.stringify(dados)).not.toContain(token("u1", "a1"));
    const pagina = await tela(dados);
    expect(pagina).toContain("a conta ou a sessão neste navegador mudou");
    // Fala só da conta desta tela: a outra, onde o formulário foi aberto, pode já ter sido excluída.
    expect(pagina).toContain("Esta conta não foi excluída");
    expect(pagina).not.toContain("Nada foi excluído");
    expect(pagina).toMatch(/<input type="hidden" name="tela" value="[0-9a-f]{64}"/);
  });
});

describe("excluir com Apple: o pedido é da sessão e vence", () => {
  const A1: Opcoes = { usuario: "u1", sessao: "a1" };
  const volta = (state: string) => `?code=${CODIGO}&state=${state}`;

  afterEach(() => vi.useRealTimers());

  it("A1, sair, A2: o pedido de A1 não exclui A2", async () => {
    const { state, cookie } = await ida(A1);
    const r = await voltar(volta(state), { cookie, usuario: "u1", sessao: "a2" });
    expect(r.headers.get("Location")).toBe("/conta?apple=nao_confirmada#excluir");
    expect(r.headers.getSetCookie()).toEqual([PEDIDO_GASTO]);
    expect(mundo.funcoes.POST).not.toHaveBeenCalled();
  });

  it("sair da conta apaga o pedido", async () => {
    const { cookie } = await ida(A1);
    const r = await resposta(sair(argumentos("/sair", { ...A1, cookie, dados: {} })));
    expect(r.headers.getSetCookie()).toContain(PEDIDO_GASTO);
  });

  it("encerrar os dispositivos apaga o pedido", async () => {
    const { cookie } = await ida(A1);
    mundo.revogar.mockResolvedValue({ ok: true });
    const r = await resposta(excluir(argumentos("/conta", { ...A1, cookie, dados: { intencao: "revogar_dispositivos" } })));
    expect(r.headers.getSetCookie()).toContain(PEDIDO_GASTO);
  });

  it("vale 10 minutos, conferidos no servidor", async () => {
    vi.useFakeTimers({ toFake: ["Date"] });
    vi.setSystemTime(new Date("2026-12-19T12:00:00Z"));
    const noPrazo = await ida(A1);
    vi.setSystemTime(new Date("2026-12-19T12:09:59Z"));
    expect((await voltar(volta(noPrazo.state), { ...A1, cookie: noPrazo.cookie })).headers.get("Location")).toBe("/entrar");

    vi.setSystemTime(new Date("2026-12-19T12:00:00Z"));
    const vencido = await ida(A1);
    mundo.funcoes.POST.mockClear();
    vi.setSystemTime(new Date("2026-12-19T12:10:01Z"));
    const r = await voltar(volta(vencido.state), { ...A1, cookie: vencido.cookie });
    expect(r.headers.get("Location")).toBe("/conta?apple=nao_confirmada#excluir");
    expect(r.headers.getSetCookie()).toEqual([PEDIDO_GASTO]);
    expect(mundo.funcoes.POST).not.toHaveBeenCalled();
  });

  it("validade esticada no cookie quebra a assinatura", async () => {
    const { state, cookie } = await ida(A1);
    const esticado = cookie.replace(/\.(\d+)\./, (_tudo, validade: string) => `.${Number(validade) + 3600}.`);
    expect(esticado).not.toBe(cookie);
    expect((await voltar(volta(state), { ...A1, cookie: esticado })).headers.get("Location")).toBe("/conta?apple=nao_confirmada#excluir");
    expect(mundo.funcoes.POST).not.toHaveBeenCalled();
  });

  it("cancelado e depois a volta de sucesso repetida: o navegador já não tem o pedido", async () => {
    const { state, cookie } = await ida(A1);
    const cancelado = await voltar(`?error=user_cancelled_authorize&state=${state}`, { ...A1, cookie });
    expect(cancelado.headers.getSetCookie()).toEqual([PEDIDO_GASTO]);
    expect((await voltar(volta(state), A1)).headers.get("Location")).toBe("/conta?apple=nao_confirmada#excluir");
    expect(mundo.funcoes.POST).not.toHaveBeenCalled();
  });

  it("falhou e recarregou o endereço da volta: não exclui na segunda", async () => {
    mundo.funcoes.POST.mockImplementation(async () => recusa(500));
    const { state, cookie } = await ida(A1);
    await voltar(volta(state), { ...A1, cookie });
    expect((await voltar(volta(state), A1)).headers.get("Location")).toBe("/conta?apple=nao_confirmada#excluir");
    expect(mundo.funcoes.POST).toHaveBeenCalledTimes(1);
  });

  it.each([
    ["repetida, com a primeira ainda em andamento", 0],
    ["vencida", 11 * 60 * 1000],
  ])("volta %s: a tela não garante que a conta não foi excluída", async (_caso, depois) => {
    vi.useFakeTimers({ toFake: ["Date"] });
    const { state, cookie } = await ida(A1);
    vi.setSystemTime(Date.now() + depois);
    // Repetida: o cookie do pedido já saiu do navegador. Vencida: ele vem, fora do prazo.
    const r = await voltar(volta(state), { ...A1, cookie: depois ? cookie : undefined });
    const destino = new URL(r.headers.get("Location") ?? "", "https://frilabr.com");
    const pagina = await tela(await naConta(argumentos(`/conta${destino.search}`, A1)));
    expect(pagina).toContain(t.voltaDaApple.nao_confirmada);
    expect(pagina).not.toMatch(/não foi excluída/i);
  });

  /**
   * O `excluir-conta` de verdade: com dois pedidos juntos, um apaga a credencial e responde 202; o outro não a acha
   * mais na Admin API e responde 502. Daí em diante o Auth não acha mais o usuário.
   */
  function servidorComDoisJuntos() {
    let excluidas = 0;
    let soltar = () => {};
    const osDoisChegaram = new Promise<void>((resolver) => (soltar = resolver));
    let chegadas = 0;
    mundo.funcoes.POST.mockImplementation(async () => {
      const primeiro = ++chegadas === 1;
      if (chegadas === 2) soltar();
      await osDoisChegaram;
      if (!primeiro) return recusa(502, "erro_interno");
      excluidas += 1;
      return excluida();
    });
    mundo.conferir.mockImplementation(async () => (excluidas ? { ok: false, motivo: "recusada", contaApagada: true } : { ok: true }));
    return { excluidas: () => excluidas };
  }

  it("duas voltas ao mesmo tempo: uma exclusão só, e as duas terminam na entrada", async () => {
    const { state, cookie } = await ida(A1);
    const servidor = servidorComDoisJuntos();
    const duas = await Promise.all([voltar(volta(state), { ...A1, cookie }), voltar(volta(state), { ...A1, cookie })]);
    expect(servidor.excluidas()).toBe(1);
    for (const r of duas) {
      expect(r.status).toBe(302);
      expect(r.headers.get("Location")).toBe("/entrar");
      expect(r.headers.getSetCookie()).toContain(PEDIDO_GASTO);
      expect(r.headers.getSetCookie().some((linha) => linha.startsWith("__Host-frila-acesso=;"))).toBe(true);
    }
  });

  it("dois envios diretos ao mesmo tempo: os dois terminam na entrada", async () => {
    mundo.temApple = false;
    const prova = await provaDaTela(A1);
    const servidor = servidorComDoisJuntos();
    const dados = { ciente: "sim", tela: prova };
    const duas = await Promise.all([1, 2].map(() => resposta(excluir(argumentos("/conta", { ...A1, dados })))));
    expect(servidor.excluidas()).toBe(1);
    expect(duas.map((r) => r.headers.get("Location"))).toEqual(["/entrar", "/entrar"]);
  });

  it("sessão derrubada em outra aba, conta de pé: não diz que excluiu nem apaga o aparelho lembrado e os avisos", async () => {
    mundo.funcoes.POST.mockImplementation(async () => recusa(401));
    mundo.conferir.mockResolvedValue({ ok: false, motivo: "recusada" });
    const { state, cookie } = await ida(A1);
    const daApple = await voltar(volta(state), { ...A1, cookie });
    expect(daApple.headers.get("Location")).toBe("/conta?apple=nao_confirmada#excluir");
    expect(daApple.headers.getSetCookie()).toEqual([PEDIDO_GASTO]);
    mundo.temApple = false;
    const direto = await excluir(argumentos("/conta", { ...A1, dados: { ciente: "sim", tela: await provaDaTela(A1) } }));
    expect(direto).toEqual({ falha: "nao_confirmada" });
  });

  it("502 com a sessão ainda viva continua sendo falha", async () => {
    mundo.funcoes.POST.mockImplementation(async () => recusa(502, "erro_interno"));
    const { state, cookie } = await ida(A1);
    const r = await voltar(volta(state), { ...A1, cookie });
    expect(r.headers.get("Location")).toBe("/conta?apple=indisponivel#excluir");
  });

  it("a segunda volta, depois de o Auth já recusar a sessão, vai para a entrada", async () => {
    const { state, cookie } = await ida(A1);
    const r = await voltar(volta(state), { cookie, usuario: null });
    expect(r.headers.get("Location")).toBe("/entrar");
    expect(mundo.funcoes.POST).not.toHaveBeenCalled();
  });
});
