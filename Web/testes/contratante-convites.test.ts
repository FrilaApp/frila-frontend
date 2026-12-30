import { readFileSync } from "node:fs";
import { createElement, type ComponentType } from "react";
import { renderToStaticMarkup } from "react-dom/server";
import { createMemoryRouter, RouterProvider } from "react-router";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";

import MembrosDaCasa, * as membros from "../app/rotas/contratante/membros";
import { duvidaNaCasa } from "../app/textos/envio-em-duvida-casa";
import { contratanteMembros } from "../app/textos/contratante-membros";
import { argumentos, CASA, ok, OUTRA_CASA, recusa, redirecionamento, semResposta } from "./contratante-apoio";
import { abrir, fecharTela } from "./queda-apoio";

const api = vi.hoisted(() => ({ GET: vi.fn(), POST: vi.fn() }));
const chave = vi.hoisted(() => ({ ligada: true }));
vi.mock("../app/servidor/deste-ambiente", () => ({ apiDoUsuario: () => api, cancelarConviteLigado: () => chave.ligada }));

const { action, loader } = membros;
const t = contratanteMembros;
const CONVITE = "b027f000-0000-4000-8000-0000000000e1";
const convite = { convite_id: CONVITE, email: "convidada@example.com", papel: "operador", criado_em: "2026-12-20T13:00:00Z", expira_em: "2026-12-27T13:00:00Z" };
const pedido = (extra: Record<string, string> = {}) => argumentos("/casa/membros", { intencao: "cancelar_convite", casa: CASA, convite_id: CONVITE, confirmado: "sim", ...extra });
const chamadasDaLista = () => api.GET.mock.calls.filter(([caminho]) => caminho === "/rpc/convites_do_estabelecimento");

function servidor(convites: unknown = ok([convite]), papel = "administrador") {
  api.GET.mockImplementation(async (caminho: string) =>
    caminho === "/rpc/meus_estabelecimentos" ? ok([{ id: CASA, nome: "Casa Sintética", papel }]) : caminho === "/rpc/convites_do_estabelecimento" ? convites : ok([]),
  );
}

async function tela(actionData?: unknown, busca = "") {
  const loaderData = await loader(argumentos(`/casa/membros${busca}`));
  const Tela = MembrosDaCasa as unknown as ComponentType<Record<string, unknown>>;
  const rota = createMemoryRouter([{ path: "/", element: createElement(Tela, { loaderData, actionData }), action: () => null }]);
  return renderToStaticMarkup(createElement(RouterProvider, { router: rota }));
}

beforeEach(() => {
  api.GET.mockReset();
  api.POST.mockReset();
  chave.ligada = true;
  servidor();
});

describe("convites pendentes: a lista", () => {
  it("mostra e-mail, papel, criado em, vale até e o cancelar com confirmação", async () => {
    servidor(ok([{ ...convite, token: "nao-devolver" }]));
    const html = await tela();
    expect(chamadasDaLista()[0]?.[1]).toMatchObject({ params: { query: { estabelecimento_id: CASA } }, signal: expect.any(AbortSignal) });
    for (const trecho of [t.convites.titulo, "convidada@example.com", t.papeis.operador, "Criado em 20/12", "Vale até 27/12", t.convites.confirmar]) expect(html).toContain(trecho);
    expect(html).toMatch(/<input[^>]*type="checkbox"[^>]*required/);
    expect(JSON.stringify(await loader(argumentos("/casa/membros")))).not.toContain("nao-devolver");
  });

  it("lista vazia não é erro", async () => {
    servidor(ok([]));
    const html = await tela();
    expect(html).toContain(t.convites.vazia);
    expect(html).not.toContain('role="alert"');
    expect(html).not.toContain(t.convites.indisponivel);
  });

  it("com a chave desligada, não há pedido novo nem seção, e o cancelar não sai", async () => {
    chave.ligada = false;
    const html = await tela();
    expect(html).not.toContain(t.convites.titulo);
    expect(chamadasDaLista()).toHaveLength(0);
    expect(await action(pedido())).toMatchObject({ falha: "indisponivel" });
    expect(api.POST).not.toHaveBeenCalled();
  });

  it("operador não pede nem vê", async () => {
    servidor(ok([convite]), "operador");
    expect(await tela()).not.toContain(t.convites.titulo);
    expect(chamadasDaLista()).toHaveLength(0);
  });

  it("servidor sem a função: a tela de sempre, sem erro", async () => {
    servidor(recusa(404, "PGRST202"));
    const html = await tela();
    expect(html).not.toContain(t.convites.titulo);
    expect(html).not.toContain('role="alert"');
    expect(html).toContain(t.convidar);
  });

  it("leitura que falha diz que não leu, e não que está vazia", async () => {
    servidor(semResposta(503));
    const html = await tela();
    expect(html).toContain(t.convites.indisponivel);
    expect(html).not.toContain(t.convites.vazia);
  });
});

describe("convites pendentes: cancelar", () => {
  it("envia o id do convite, relê a lista e o cancelado sai dela", async () => {
    let lista = [convite];
    api.GET.mockImplementation(async (caminho: string) => caminho === "/rpc/meus_estabelecimentos" ? ok([{ id: CASA, nome: "Casa Sintética", papel: "administrador" }]) : ok(caminho === "/rpc/convites_do_estabelecimento" ? lista : []));
    api.POST.mockImplementation(async () => {
      lista = [];
      return ok({ convite_id: CONVITE, cancelado: true });
    });
    const { context } = argumentos("/casa/membros") as { context: unknown };
    const router = createMemoryRouter([{ id: "membros", path: "/casa/membros", loader: (args) => loader({ ...args, context } as never), action: (args) => action({ ...args, context } as never) }], { initialEntries: [`/casa/membros?casa=${CASA}`] });
    try {
      await vi.waitFor(() => expect(router.state.initialized).toBe(true));
      const formulario = new FormData();
      for (const [nome, valor] of Object.entries({ intencao: "cancelar_convite", casa: CASA, convite_id: CONVITE, confirmado: "sim" })) formulario.set(nome, valor);
      await router.navigate("/casa/membros", { formMethod: "post", formData: formulario });
      expect(api.POST).toHaveBeenCalledExactlyOnceWith("/rpc/cancelar_convite_membro", expect.objectContaining({ body: { convite_id: CONVITE }, signal: expect.any(AbortSignal) }));
      expect(router.state.loaderData.membros).toMatchObject({ convites: { estado: "ok", lista: [] } });
      expect(router.state.actionData?.membros).toEqual({ cancelado: true });
    } finally {
      router.dispose();
    }
  });

  it.each([
    [409, "convite_ja_aceito", "convite_ja_aceito"],
    [409, "convite_expirado", "convite_expirado"],
    [404, "nao_encontrado", "convite_nao_encontrado"],
    [403, "sem_permissao", "so_administrador"],
  ])("recusa %s %s tem texto próprio e não vira dúvida", async (status, codigo, falha) => {
    api.POST.mockResolvedValue(recusa(status, codigo));
    const retorno = await action(pedido());
    expect(retorno).toEqual({ falha, intencao: "cancelar_convite" });
    expect(await tela(retorno)).toContain(t.erros[falha as keyof typeof t.erros]);
  });

  it.each([["sem código", async () => semResposta()], ["rede", async () => Promise.reject(new TypeError("rede"))]])("envio sem resposta (%s) não afirma nada", async (_nome, resposta) => {
    api.POST.mockImplementation(resposta);
    const retorno = await action(pedido());
    expect(retorno).toMatchObject({ duvida: true });
    const html = await tela(retorno);
    expect(html).not.toContain(t.erros.indisponivel);
    expect(html).not.toContain(t.convites.cancelado);
  });

  it("sem confirmação ou com id inválido não envia; 401 manda entrar", async () => {
    expect(await action(pedido({ confirmado: "" }))).toMatchObject({ falha: "confirmacao" });
    expect(await action(pedido({ convite_id: "x" }))).toMatchObject({ falha: "convite_nao_encontrado" });
    expect(api.POST).not.toHaveBeenCalled();
    api.POST.mockResolvedValue(recusa(401));
    expect(await redirecionamento(action(pedido()))).toBe("/entrar");
  });
});

const OUTRO = "b027f000-0000-4000-8000-0000000000e2";

describe("convites pendentes: o cancelar confere antes de agir", () => {
  const casas = [{ id: CASA, nome: "Casa Sintética", papel: "administrador" }, { id: OUTRA_CASA, nome: "Outra Sintética", papel: "administrador" }];
  const mundo = (porCasa: Record<string, unknown[]>, lista: unknown[] = casas) =>
    api.GET.mockImplementation(async (caminho: string, opcoes?: { params: { query: { estabelecimento_id: string } } }) =>
      caminho === "/rpc/meus_estabelecimentos" ? ok(lista) : ok(porCasa[opcoes?.params.query.estabelecimento_id ?? ""] ?? []),
    );

  it.each([
    ["casa que não é uuid", { casa: "x&cancelado=1" }, "convite_nao_encontrado"],
    ["casa que não é da conta", { casa: "b027f000-0000-4000-8000-0000000000c9" }, "convite_nao_encontrado"],
    ["convite de outra casa da conta", { casa: OUTRA_CASA }, "convite_nao_encontrado"],
  ])("%s: nada é enviado", async (_nome, extra, falha) => {
    mundo({ [CASA]: [convite] });
    expect(await action(pedido(extra))).toMatchObject({ falha });
    expect(api.POST).not.toHaveBeenCalled();
  });

  it("500 não prova que o convite continua de pé: fica em dúvida", async () => {
    api.POST.mockResolvedValue(recusa(500, "x"));
    expect(await action(pedido())).toEqual({ falha: "indisponivel", intencao: "cancelar_convite", duvida: true });
  });

  it("casa em que é operador: nada é enviado", async () => {
    mundo({ [CASA]: [convite] }, [{ id: CASA, nome: "Casa Sintética", papel: "operador" }]);
    expect(await action(pedido())).toMatchObject({ falha: "so_administrador" });
    expect(api.POST).not.toHaveBeenCalled();
  });

  it("aceito nesse meio-tempo (já fora de qualquer lista): o servidor diz, e a mensagem chega", async () => {
    mundo({});
    api.POST.mockResolvedValue(recusa(409, "convite_ja_aceito"));
    expect(await action(pedido())).toMatchObject({ falha: "convite_ja_aceito" });
  });

  it.each([
    [recusa(422, "perfil_incompativel"), "perfil_incompativel"],
    [recusa(403, "sem_permissao"), "so_administrador"],
    [recusa(403, "sem_permissao", "conta_suspensa"), "conta_suspensa"],
    [recusa(422, "campo_invalido"), "indisponivel"],
  ])("recusa do servidor com texto do que houve (%#)", async (resposta, falha) => {
    api.POST.mockResolvedValue(resposta);
    const retorno = await action(pedido());
    expect(retorno).toMatchObject({ falha });
    expect(await tela(retorno)).toContain(t.erros[falha as keyof typeof t.erros]);
  });

  it("429 na leitura não some com a seção: diz para tentar de novo", async () => {
    servidor(recusa(429, "limite_excedido"));
    expect(await tela()).toContain(t.convites.indisponivel);
    servidor(recusa(403, "sem_permissao"));
    expect(await tela()).not.toContain(t.convites.titulo);
  });

  it("sem JavaScript, a dúvida do cancelamento fala dos pendentes", async () => {
    api.POST.mockResolvedValue(semResposta());
    const html = await tela(await action(pedido()));
    expect(html).toContain(duvidaNaCasa.cancelarConvite);
    expect(html).not.toContain(duvidaNaCasa.membros);
  });

  it("o parâmetro no endereço sozinho não anuncia cancelamento, ligada ou desligada", async () => {
    expect(await tela(undefined, "?cancelado=1")).not.toContain(t.convites.cancelado);
    chave.ligada = false;
    expect(await tela(undefined, "?cancelado=1")).not.toContain(t.convites.cancelado);
  });
});

describe("convites pendentes: o link guardado na tela montada", () => {
  afterEach(fecharTela);
  const casa = { id: CASA, nome: "Casa Sintética", administrador: true };
  const dados = { casa, membros: [], estado: "ok", aviso: null, convites: { estado: "ok", lista: [convite] } };
  const conviteA = { conviteId: CONVITE, link: "https://frilabr.com/app/convite#aaaa", ate: "27/12, 10:00", email: "convidada@example.com", papel: "operador" };
  const gerarA = { intencao: "convidar", email: "convidada@example.com", papel: "operador" };
  const cancelar = (id = CONVITE) => ({ intencao: "cancelar_convite", casa: CASA, convite_id: id, confirmado: "sim" });
  const gerarB = { intencao: "convidar", email: "outra@example.com", papel: "operador" };
  const semConclusao = { falha: "indisponivel", intencao: "cancelar_convite", duvida: true };

  it.each([
    ["deu certo", { cancelado: true }, {}],
    ["ficou sem resposta", semConclusao, {}],
    ["caiu a rede", null, {}],
    ["caiu a rede na hora", null, { naHora: true }],
  ])("cancelar A %s e convidar B com queda: o link de A não volta", async (_nome, resposta, como) => {
    const aberta = await abrir(membros, dados, [conviteA, resposta]);
    await aberta.mandar(gerarA);
    expect(aberta.todos("TEXTAREA")).toHaveLength(1);
    await aberta.mandar(cancelar(), como);
    expect(aberta.todos("TEXTAREA")).toHaveLength(0);
    await aberta.mandar(gerarB);
    expect(aberta.texto()).toContain(duvidaNaCasa.convidar);
    expect(aberta.todos("TEXTAREA")).toHaveLength(0);
  });

  it.each([
    ["caiu a rede", {}],
    ["caiu a rede na hora", { naHora: true }],
  ])("cancelamento que %s: a lista passa por desatualizada, sem cancelar, com consultar de novo", async (_nome, como) => {
    const aberta = await abrir(membros, dados, []);
    await aberta.mandar(cancelar(), como);
    const confere = () => {
      expect(aberta.texto()).toContain(duvidaNaCasa.cancelarConvite);
      expect(aberta.texto()).toContain("convidada@example.com");
      expect(aberta.texto()).toContain(t.convites.desatualizada);
      expect(aberta.texto()).not.toContain(t.convites.cancelar);
      expect(aberta.botoes()).toContain(t.convites.consultar);
    };
    confere();
    // Outro envio que também cai não relê a lista: ela continua desatualizada.
    await aberta.mandar(gerarB);
    expect(aberta.texto()).not.toContain(t.convites.cancelar);
    expect(aberta.texto()).toContain(t.convites.desatualizada);
  });

  it("cancelou e só a releitura caiu: diz que cancelou, e o convite da lista velha não tem cancelar", async () => {
    const aberta = await abrir(membros, dados, [{ cancelado: true }], { releituras: [] });
    await aberta.mandar(cancelar());
    expect(aberta.texto()).toContain(t.convites.cancelado);
    expect(aberta.texto()).toContain(t.convites.desatualizada);
    expect(aberta.texto()).not.toContain(t.convites.cancelar);
    expect(aberta.botoes()).toContain(t.convites.consultar);
  });

  it("gerou e só a releitura caiu: não diz que não há convite pendente", async () => {
    const semPendentes = { ...dados, convites: { estado: "ok", lista: [] } };
    const aberta = await abrir(membros, semPendentes, [conviteA], { releituras: [] });
    await aberta.mandar(gerarA);
    expect(aberta.todos("TEXTAREA")).toHaveLength(1);
    expect(aberta.texto()).not.toContain(t.convites.vazia);
    expect(aberta.texto()).toContain(t.convites.desatualizada);
    expect(aberta.botoes()).toContain(t.convites.consultar);
  });

  it("gerar que cai no caminho também não diz que não há convite pendente", async () => {
    const aberta = await abrir(membros, { ...dados, convites: { estado: "ok", lista: [] } }, []);
    await aberta.mandar(gerarA);
    expect(aberta.texto()).not.toContain(t.convites.vazia);
    expect(aberta.texto()).toContain(t.convites.desatualizada);
  });

  const relidos = { ...dados, convites: { estado: "ok", lista: [convite] } };
  const emDia = (aberta: Awaited<ReturnType<typeof abrir>>) => {
    expect(aberta.texto()).not.toContain(t.convites.desatualizada);
    expect(aberta.botoes()).not.toContain(t.convites.consultar);
    expect(aberta.texto()).toContain(t.convites.cancelar);
  };

  it("consultar de novo que dá certo tira a marca, e o link recém-gerado continua na tela", async () => {
    // A releitura do envio cai, a primeira pedida no botão também, e a segunda dá certo.
    const aberta = await abrir(membros, dados, [conviteA], { releituras: [null, null, relidos] });
    await aberta.mandar(gerarA);
    expect(aberta.texto()).toContain(t.convites.desatualizada);
    await aberta.tocar(t.convites.consultar);
    expect(aberta.texto()).toContain(t.convites.desatualizada);
    expect(aberta.todos("TEXTAREA")).toHaveLength(1);
    await aberta.tocar(t.convites.consultar);
    emDia(aberta);
    expect(aberta.todos("TEXTAREA")).toHaveLength(1);
    expect(aberta.texto()).not.toContain(duvidaNaCasa.conviteAnterior.slice(0, 30));
  });

  it("depois de um cancelamento que caiu, consultar de novo que dá certo tira a marca; que cai, não", async () => {
    const aberta = await abrir(membros, dados, [], { releituras: [null, relidos] });
    await aberta.mandar(cancelar());
    await aberta.tocar(t.convites.consultar);
    expect(aberta.texto()).toContain(t.convites.desatualizada);
    expect(aberta.texto()).not.toContain(t.convites.cancelar);
    await aberta.tocar(t.convites.consultar);
    emDia(aberta);
  });

  it("o servidor respondeu sem concluir: a lista foi relida, e o cancelar continua", async () => {
    const aberta = await abrir(membros, dados, [semConclusao]);
    await aberta.mandar(cancelar());
    expect(aberta.texto()).toContain(t.convites.cancelar);
    expect(aberta.texto()).not.toContain(t.convites.desatualizada);
  });

  it("cancelar outro convite não tira o link de A", async () => {
    const aberta = await abrir(membros, dados, [conviteA, semConclusao]);
    await aberta.mandar(gerarA);
    await aberta.mandar(cancelar(OUTRO));
    await aberta.mandar(gerarB);
    expect(aberta.todos("TEXTAREA")).toHaveLength(1);
  });

  it("o aviso de cancelado sai quando outra ação responde erro", async () => {
    const aberta = await abrir(membros, dados, [{ cancelado: true }, { falha: "convite_ja_aceito", intencao: "cancelar_convite" }]);
    await aberta.mandar(cancelar());
    expect(aberta.texto()).toContain(t.convites.cancelado);
    await aberta.mandar(cancelar(OUTRO));
    expect(aberta.texto()).toContain(t.erros.convite_ja_aceito);
    expect(aberta.texto()).not.toContain(t.convites.cancelado);
  });
});

describe("a chave CANCELAR_CONVITE", () => {
  it("no wrangler.jsonc: ligada no teste e ausente em producao", () => {
    const semComentarios = readFileSync(new URL("../wrangler.jsonc", import.meta.url), "utf8").replace(/^\/\*[\s\S]*?\*\//, "").replace(/^\s*\/\/.*$/gm, "");
    const config = JSON.parse(semComentarios) as { vars: Record<string, string>; env: { producao: { vars: Record<string, string> } } };
    expect(config.vars.CANCELAR_CONVITE).toBe("ligado");
    expect(config.env.producao.vars).not.toHaveProperty("CANCELAR_CONVITE");
  });
});
