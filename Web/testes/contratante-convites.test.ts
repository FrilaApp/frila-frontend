import { readFileSync } from "node:fs";
import { createElement, type ComponentType } from "react";
import { renderToStaticMarkup } from "react-dom/server";
import { createMemoryRouter, RouterProvider } from "react-router";
import { beforeEach, describe, expect, it, vi } from "vitest";

import MembrosDaCasa, { action, loader } from "../app/rotas/contratante/membros";
import { textos } from "../app/textos/pt-BR";
import { argumentos, CASA, ok, recusa, redirecionamento, semResposta } from "./contratante-apoio";

const api = vi.hoisted(() => ({ GET: vi.fn(), POST: vi.fn() }));
const chave = vi.hoisted(() => ({ ligada: true }));
vi.mock("../app/servidor/deste-ambiente", () => ({ apiDoUsuario: () => api, cancelarConviteLigado: () => chave.ligada }));

const t = textos.contratanteMembros;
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
      expect(router.state.loaderData.membros).toMatchObject({ convites: { estado: "ok", lista: [] }, aviso: t.convites.cancelado });
    } finally {
      router.dispose();
    }
  });

  it.each([
    [409, "convite_ja_aceito", "convite_ja_aceito"],
    [409, "convite_expirado", "convite_expirado"],
    [404, "nao_encontrado", "convite_nao_encontrado"],
    [403, "sem_permissao", "so_administrador"],
    [500, "x", "indisponivel"],
  ])("recusa %s %s tem texto próprio e não vira dúvida", async (status, codigo, falha) => {
    api.POST.mockResolvedValue(recusa(status, codigo));
    const retorno = await action(pedido());
    expect(retorno).toEqual({ falha });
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

describe("a chave CANCELAR_CONVITE", () => {
  it("no wrangler.jsonc: ligada no teste e ausente em producao", () => {
    const semComentarios = readFileSync(new URL("../wrangler.jsonc", import.meta.url), "utf8").replace(/^\/\*[\s\S]*?\*\//, "").replace(/^\s*\/\/.*$/gm, "");
    const config = JSON.parse(semComentarios) as { vars: Record<string, string>; env: { producao: { vars: Record<string, string> } } };
    expect(config.vars.CANCELAR_CONVITE).toBe("ligado");
    expect(config.env.producao.vars).not.toHaveProperty("CANCELAR_CONVITE");
  });
});
