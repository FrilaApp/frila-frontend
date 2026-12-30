import { createElement } from "react";
import { renderToStaticMarkup } from "react-dom/server";
import { createStaticHandler, createStaticRouter, RouterContextProvider, StaticRouterProvider } from "react-router";
import { beforeEach, afterEach, describe, expect, it, vi } from "vitest";
import { contextoDaSessao } from "../app/contexto";
import Entrar, { action as entrar, loader as carregarEntrada } from "../app/rotas/entrar";
import Documento, { action as informar, loader as carregarDocumento } from "../app/rotas/conta/documento";
import { action as contestar } from "../app/rotas/conta/suspensa";
import { action as cadastrar } from "../app/rotas/cadastro";
import { action as recuperar } from "../app/rotas/recuperar-senha";
import { authDesteAmbiente } from "../app/servidor/deste-ambiente";
import { middlewareDeSessao } from "../app/servidor/middleware-de-sessao";
import { textos } from "../app/textos/pt-BR";
import { VERSAO_DOS_TERMOS } from "../app/versao";

import { marcaDaConta } from "../app/servidor/push";
const mundo = vi.hoisted(() => ({
  env: { SUPABASE_URL: "https://sintetico.test", SUPABASE_CHAVE_PUBLICAVEL: "sb_publishable_sintetica", LOGIN_DOCUMENTO: undefined as string | undefined },
  pedidos: [] as { url: string; corpo: Record<string, unknown> | null }[],
  authStatus: 401, authCorpo: { code: "credenciais_invalidas" } as Record<string, unknown>,
  falta: true, perfil: "profissional", contaStatus: 200, documentoStatus: 200, documentoCode: "", documentoDetails: undefined as string | undefined, turnos: [] as unknown[],
}));
vi.mock("cloudflare:workers", () => ({ env: mundo.env, waitUntil: () => undefined }));
vi.mock("../app/servidor/eventos", () => ({ registrarEvento: vi.fn() }));
const sessao = { acesso: "token-sintetico", usuarioId: "u1", email: "pessoa@example.test", visitante: null };
// A tela diz de qual conta é, como a web manda em todo envio de quem está logado.
const CONTA = await marcaDaConta("u1");
vi.mock("../app/servidor/sessao", async (original) => ({
  ...await original<typeof import("../app/servidor/sessao")>(),
  resolverSessao: async () => ({ sessao, cookies: [], auth: "valida" }),
}));

beforeEach(() => {
  mundo.env.LOGIN_DOCUMENTO = undefined; mundo.pedidos = []; mundo.authStatus = 401;
  mundo.authCorpo = { code: "credenciais_invalidas" }; mundo.falta = true; mundo.perfil = "profissional";
  mundo.contaStatus = 200; mundo.documentoStatus = 200; mundo.documentoCode = ""; mundo.documentoDetails = undefined; mundo.turnos = [];
  vi.stubGlobal("fetch", async (input: RequestInfo | URL, init?: RequestInit) => {
    const req = new Request(input, init);
    const corpo = await req.json().catch(() => null) as Record<string, unknown> | null;
    mundo.pedidos.push({ url: req.url, corpo });
    const path = new URL(req.url).pathname;
    if (path.includes("autenticar-senha")) return Response.json(mundo.authCorpo, { status: mundo.authStatus });
    if (path.endsWith("minha_conta") || path.endsWith("criar_conta")) return Response.json({ perfil: mundo.perfil, nome: "Pessoa Sintética", falta_documento: mundo.falta }, { status: mundo.contaStatus });
    if (path.endsWith("informar_documento")) {
      if (mundo.documentoStatus === 200) mundo.falta = false;
      return Response.json(mundo.documentoStatus === 200 ? { falta_documento: false } : { code: mundo.documentoCode, details: mundo.documentoDetails }, { status: mundo.documentoStatus });
    }
    if (path.endsWith("contestar_suspensao")) return Response.json({ ocorrencia_id: "11111111-1111-4111-8111-111111111111", prazo_resposta_ate: "2026-12-21" });
    if (path.endsWith("meus_turnos")) return Response.json(mundo.turnos);
    if (path.includes("confirmar-dispositivo-otp")) return Response.json({ code: "codigo_invalido" }, { status: 401 });
    return Response.json({});
  });
});
afterEach(() => vi.unstubAllGlobals());
function args(campos: Record<string, string> = {}, caminho = "/app/entrar", autenticado = false) {
  const context = new RouterContextProvider();
  if (autenticado) context.set(contextoDaSessao, sessao);
  return { context, params: {}, request: new Request(`https://frila.test${caminho}`, { method: "POST", body: new URLSearchParams(autenticado ? { ...campos, de_conta: CONTA } : campos) }) } as never;
}
async function capturar(pedido: () => unknown): Promise<unknown> {
  try { return await pedido(); } catch (res) { if (res instanceof Response) return res; throw res; }
}
async function tela(componente: typeof Entrar | typeof Documento, loaderData: unknown, actionData?: unknown) {
  const rotas = [{ path: "/", loader: () => loaderData, Component: () => componente === Entrar ? createElement(Entrar, { loaderData, actionData } as never) : createElement(Documento, { loaderData, actionData } as never) }];
  const handler = createStaticHandler(rotas);
  const context = await handler.query(new Request("https://frila.test/"));
  if (context instanceof Response) throw new Error("redirect inesperado na renderização");
  return renderToStaticMarkup(createElement(StaticRouterProvider, { router: createStaticRouter(handler.dataRoutes, context), context, hydrate: false }));
}

describe("APP-01..08: documento nas rotas Web", () => {
  it.each([undefined, "1", "true", "LIGADO", "desligado"])("flag ausente ou valor %s mantém OFF, inclusive POST direto", async (flag) => {
    mundo.env.LOGIN_DOCUMENTO = flag;
    expect(authDesteAmbiente()?.documentoLigado).toBe(false);
    const html = await tela(Entrar, carregarEntrada(args()));
    expect(html).toContain('type="email"'); expect(html).not.toContain("CPF/CNPJ");
    expect(await entrar(args({ email: "11144477735", senha: "sintetica" }))).toMatchObject({ erro: "email_invalido" });
    expect((await capturar(() => informar(args({ documento: "11144477735" }, "/app/conta/documento", true))) as Response).status).toBe(302);
    expect(mundo.pedidos).toHaveLength(0);
  });

  it("APP-06: flag exata ON mostra campo de texto/username sem domínio; documento alfanumérico normalizado", async () => {
    mundo.env.LOGIN_DOCUMENTO = "ligado";
    const html = await tela(Entrar, carregarEntrada(args()));
    expect(html).toContain('placeholder="CPF/CNPJ ou e-mail"'); expect(html).toContain('type="text"'); expect(html).toMatch(/autoComplete="username"/i);
    const resultado = await entrar(args({ email: "12.abc.345/01de-35", senha: "sintetica" }));
    expect(mundo.pedidos[0]?.corpo).toMatchObject({ identificador: "12ABC34501DE35" });
    expect(mundo.pedidos[0]?.corpo).not.toHaveProperty("email");
    expect(JSON.stringify(resultado)).not.toContain("12ABC"); expect(JSON.stringify(resultado)).not.toContain("01de");
  });

  it("APP-08: inexistente/senha errada/empate: mesma resposta neutra e aviso fixo", async () => {
    mundo.env.LOGIN_DOCUMENTO = "ligado";
    const resultados = [];
    for (const caso of ["inexistente", "senha_errada", "empate"]) {
      mundo.authCorpo = { code: "credenciais_invalidas", detalhe_interno: caso, email: "nao-revelar@example.test" };
      const resultado = await entrar(args({ email: "111.444.777-35", senha: "sintetica" }));
      resultados.push(resultado);
      const html = await tela(Entrar, carregarEntrada(args()), resultado);
      expect(html).toContain(textos.documento.avisoEmail);
      expect(html).not.toContain("nao-revelar"); expect(html).not.toContain("11144477735");
    }
    expect(resultados[0]).toEqual(resultados[1]); expect(resultados[1]).toEqual(resultados[2]);
  });

  it("APP-07: OTP/recuperação nunca recebem documento; e-mail preserva login legado", async () => {
    mundo.env.LOGIN_DOCUMENTO = "ligado";
    await entrar(args({ email: "11144477735", intencao: "pedir" }));
    await recuperar(args({ email: "11144477735" }, "/app/recuperar-senha"));
    expect(mundo.pedidos).toHaveLength(0);
    await entrar(args({ email: "pessoa@example.test", senha: "sintetica" }));
    expect(mundo.pedidos[0]?.corpo).toHaveProperty("email", "pessoa@example.test");
    expect(mundo.pedidos[0]?.corpo).not.toHaveProperty("identificador");
  });

  it("OTP de dispositivo após documento confirma desafio sem expor e-mail ou pedir documento de novo", async () => {
    mundo.env.LOGIN_DOCUMENTO = "ligado"; mundo.authStatus = 200;
    mundo.authCorpo = { status: "desafio_otp", desafio_id: "11111111-1111-4111-8111-111111111111" };
    const resultado = await entrar(args({ email: "11144477735", senha: "sintetica" }));
    expect(resultado).toMatchObject({ passo: "desafio", email: "", porDocumento: true });
    const html = await tela(Entrar, carregarEntrada(args()), resultado);
    expect(html).toContain(textos.documento.codigoEnviado); expect(html).not.toContain("11144477735");
    await entrar(args({ email: "", intencao: "confirmar_desafio", desafio_id: "11111111-1111-4111-8111-111111111111", codigo: "123456" }));
    expect(mundo.pedidos[1]?.url).toContain("confirmar-dispositivo-otp");
    expect(mundo.pedidos[1]?.corpo).not.toHaveProperty("email");
  });

  it("cadastro profissional exige CPF; flag OFF envia apenas campos legados", async () => {
    const campos = { perfil: "profissional", nome: "Pessoa Sintética", nascimento: "1990-01-01", aceite: "sim", termos_versao: VERSAO_DOS_TERMOS };
    mundo.env.LOGIN_DOCUMENTO = "ligado";
    expect(await cadastrar(args(campos, "/app/cadastro", true))).toMatchObject({ erros: { documento: expect.any(String) } });
    expect(mundo.pedidos).toHaveLength(0);
    await capturar(() => cadastrar(args({ ...campos, documento: "111.444.777-35" }, "/app/cadastro", true)));
    expect(mundo.pedidos[0]?.corpo).toMatchObject({ documento: "11144477735", plataforma: "web", versao_app: "1.0.0" });
    mundo.env.LOGIN_DOCUMENTO = undefined; mundo.pedidos = [];
    await capturar(() => cadastrar(args(campos, "/app/cadastro", true)));
    expect(mundo.pedidos[0]?.corpo).not.toHaveProperty("documento");
    expect(mundo.pedidos[0]?.corpo).not.toHaveProperty("plataforma");
  });

  it("APP-02/04/05: tela obrigatória, sair/excluir, conflito com suporte e sucesso persistido", async () => {
    mundo.env.LOGIN_DOCUMENTO = "ligado";
    const dados = await carregarDocumento(args({}, "/app/conta/documento", true));
    const html = await tela(Documento, dados);
    expect(html).toContain('action="/sair"'); expect(html).toContain('href="/conta"'); expect(html).not.toMatch(/pular|adiar/i);
    mundo.documentoStatus = 409; mundo.documentoCode = "documento_ja_em_uso";
    const resultado = await informar(args({ documento: "11144477735" }, "/app/conta/documento", true));
    const conflito = await tela(Documento, dados, resultado);
    expect(conflito).toContain("mailto:suporte@frilabr.com"); expect(conflito).not.toContain("11144477735");
    mundo.documentoStatus = 200;
    expect((await capturar(() => informar(args({ documento: "11144477735" }, "/app/conta/documento", true))) as Response).status).toBe(302);
    expect(mundo.falta).toBe(false);
    expect((await capturar(() => carregarDocumento(args({}, "/app/conta/documento", true))) as Response).headers.get("Location")).toBe("/");
  });

  it.each([
    ["contratante", "Informe seu CPF. Se você vai cadastrar uma casa, pode informar o CNPJ dela. Se foi convidado para uma casa, use o seu CPF.", "CPF ou CNPJ",
      "Este documento já está em uso. Se você foi convidado para uma casa, informe o seu CPF pessoal. Se acha que é engano, fale com suporte@frilabr.com."],
    ["profissional", "Precisamos do documento da sua conta para continuar. Profissional informa CPF; contratante pode informar CPF ou CNPJ.", "CPF (obrigatório para profissional)",
      "Este documento já está em uso. Se acha que é engano, fale com suporte@frilabr.com."],
  ])("texto da tela obrigatória e do 409 para %s", async (perfil, apoio, rotulo, emUso) => {
    mundo.env.LOGIN_DOCUMENTO = "ligado"; mundo.perfil = perfil;
    const dados = await carregarDocumento(args({}, "/app/conta/documento", true));
    const html = await tela(Documento, dados);
    expect(html).toContain("Informe seu documento"); expect(html).toContain(apoio); expect(html).toContain(rotulo);
    mundo.documentoStatus = 409; mundo.documentoCode = "documento_ja_em_uso";
    const conflito = await tela(Documento, dados, await informar(args({ documento: "11144477735" }, "/app/conta/documento", true)));
    expect(conflito).toContain(emUso); expect(conflito).toContain("mailto:suporte@frilabr.com");
  });

  it("429 limite_excedido ao informar documento mostra espera de uma hora com link do suporte", async () => {
    mundo.env.LOGIN_DOCUMENTO = "ligado";
    const dados = await carregarDocumento(args({}, "/app/conta/documento", true));
    const html = await tela(Documento, dados, { erro: "limite_excedido" });
    expect(html).toContain("Você tentou muitas vezes. Espere uma hora e tente de novo.");
    expect(html).not.toContain("Não foi possível salvar o documento agora.");
    expect(html).toContain("mailto:suporte@frilabr.com");
  });

  it("middleware cobra logo após checkout e flag OFF não consulta minha_conta", async () => {
    mundo.env.LOGIN_DOCUMENTO = "ligado";
    const id = "11111111-1111-4111-8111-111111111111";
    const emAndamento = { id, estado: "confirmada", checkin_em: "sintetico", checkout_em: null, vaga: { inicio_em: new Date().toISOString(), fim_em: new Date(Date.now() + 3600_000).toISOString() } };
    mundo.turnos = [emAndamento];
    const response = await middlewareDeSessao(args({ intencao: "encerrar" }, `/app/turnos/${id}`, true), async () => {
      mundo.turnos = [{ ...emAndamento, checkout_em: "sintetico" }]; return new Response("ok");
    });
    if (!(response instanceof Response)) throw new Error("esperava resposta HTTP");
    expect(response.status).toBe(302); expect(response.headers.get("Location")).toBe("https://frila.test/app/conta/documento");
    mundo.env.LOGIN_DOCUMENTO = undefined; mundo.pedidos = [];
    const semFlag = await middlewareDeSessao(args({}, "/app/vagas", true), async () => new Response("ok"));
    if (!(semFlag instanceof Response)) throw new Error("esperava resposta HTTP");
    expect(semFlag.status).toBe(200);
    expect(mundo.pedidos).toHaveLength(0);
  });
});


it("flag ON: 403 sem_permissao/details conta_suspensa vai à contestação; 403 sem details não redireciona", async () => {
  mundo.env.LOGIN_DOCUMENTO = "ligado"; mundo.documentoStatus = 403; mundo.documentoCode = "sem_permissao"; mundo.documentoDetails = "conta_suspensa";
  const resposta = await capturar(() => informar(args({ documento: "11144477735" }, "/app/conta/documento", true)));
  expect(resposta).toBeInstanceOf(Response);
  expect((resposta as Response).headers.get("Location")).toBe("/conta/suspensa");
  mundo.documentoDetails = undefined;
  expect(await informar(args({ documento: "11144477735" }, "/app/conta/documento", true))).toEqual({ erro: "indisponivel" });
});

it.each(["/app/conta/suspensa", "/app/conta/suspensa.data"])("flag ON: falta_documento não intercepta GET nem POST da contestação em %s", async (caminho) => {
  mundo.env.LOGIN_DOCUMENTO = "ligado";
  const context = new RouterContextProvider(); context.set(contextoDaSessao, sessao);
  const get = { context, params: {}, request: new Request(`https://frila.test${caminho}`) } as never;
  const pagina = await middlewareDeSessao(get, async () => new Response("contestação"));
  expect(pagina).toBeInstanceOf(Response);
  expect((pagina as Response).status).toBe(200);
  expect(mundo.pedidos).toHaveLength(0);
  const post = args({ relato: "Relato sintético para contestação." }, caminho, true);
  const resposta = await middlewareDeSessao(post, async () => new Response(JSON.stringify(await contestar(post))));
  expect(resposta).toBeInstanceOf(Response);
  expect(await (resposta as Response).json()).toEqual({ resultado: "enviada" });
  expect(mundo.pedidos.map((p) => new URL(p.url).pathname)).toEqual(["/rest/v1/rpc/contestar_suspensao"]);
});
