// Depois de um aviso, a página volta com o que a pessoa mandou: os dois dias, o formato e a casa, levados no endereço.
import { act, createElement, type ComponentType } from "react";
import { renderToStaticMarkup } from "react-dom/server";
import { createMemoryRouter, createRoutesStub, RouterProvider, useLoaderData } from "react-router";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";

import Relatorio, { loader } from "../app/rotas/conta/relatorio";
import { action as baixar } from "../app/rotas/conta/relatorio-arquivo";
import { relatorioTurnos } from "../app/textos/relatorio-turnos";
import { argumentos, CASA, ok, recusa, redirecionamento } from "./contratante-apoio";
import { criarJanela, No } from "./dom-minimo";

const funcoes = vi.hoisted(() => ({ POST: vi.fn() }));
const api = vi.hoisted(() => ({ GET: vi.fn() }));
vi.mock("../app/servidor/deste-ambiente", () => ({ funcoesDoUsuario: () => funcoes, apiDoUsuario: () => api }));

const OUTRA = "22222222-2222-4222-8222-222222222222";
const MANDADO = { de: "2026-11-02", ate: "2026-11-09", formato: "csv", casa: OUTRA };

beforeEach(() => {
  funcoes.POST.mockReset();
  api.GET.mockReset().mockResolvedValue(ok([{ id: CASA, nome: "Bar Sintético", papel: "operador" }, { id: OUTRA, nome: "Café Sintético", papel: "operador" }]));
});
afterEach(() => vi.unstubAllGlobals());

const PADRAO = () => loader(argumentos("/conta/relatorio"));
const volta = (pedido: Record<string, string>) => redirecionamento(baixar(argumentos("/conta/relatorio/arquivo", pedido)));

async function pagina(endereco: string) {
  const loaderData = await loader(argumentos(endereco));
  const Stub = createRoutesStub([{ path: "*", Component: () => createElement(Relatorio as ComponentType<Record<string, unknown>>, { loaderData }) }]);
  return renderToStaticMarkup(createElement(Stub, { initialEntries: ["/conta/relatorio"] }));
}

/** O que o formulário mostra num HTML pronto, que é o que vale sem JavaScript. */
function mostrado(html: string) {
  const campo = (nome: string) => html.match(new RegExp(`<input[^>]*name="${nome}"[^>]*>`))?.[0] ?? "";
  const valor = (nome: string) => campo(nome).match(/value="([^"]*)"/)?.[1];
  const marcado = [...html.matchAll(/<input[^>]*name="formato"[^>]*>/g)].map((m) => m[0]).find((input) => / checked=""/.test(input));
  return {
    de: valor("de"),
    ate: valor("ate"),
    formato: marcado?.match(/value="([^"]*)"/)?.[1],
    casa: html.match(/<option value="([^"]*)" selected="">/)?.[1],
  };
}

describe("relatório dos turnos: depois de um aviso, volta o que a pessoa mandou", () => {
  it.each([
    ["sem turnos no período", () => funcoes.POST.mockResolvedValue({ data: undefined, response: new Response(null, { status: 204 }) }), MANDADO, "vazio"],
    ["período longo demais", () => funcoes.POST.mockResolvedValue(recusa(422, "intervalo_maximo_excedido")), { ...MANDADO, de: "2026-09-01" }, "intervalo"],
    ["datas trocadas", () => funcoes.POST.mockResolvedValue(recusa(422, "campo_invalido")), { ...MANDADO, de: "2026-11-09", ate: "2026-11-02" }, "datas"],
    ["saiu da casa", () => funcoes.POST.mockResolvedValue(recusa(403, "sem_permissao")), MANDADO, "sem_permissao"],
    ["serviço fora", () => funcoes.POST.mockRejectedValue(new TypeError("fetch failed")), MANDADO, "indisponivel"],
  ] as const)("%s", async (_caso, preparar, pedido, erro) => {
    preparar();
    const endereco = await volta(pedido);
    expect(endereco).toBe(`/conta/relatorio?erro=${erro}&casa=${pedido.casa}&de=${pedido.de}&ate=${pedido.ate}&formato=${pedido.formato}`);
    const html = await pagina(endereco);
    expect(html).toContain(relatorioTurnos.erros[erro]);
    expect(mostrado(html)).toEqual({ de: pedido.de, ate: pedido.ate, formato: pedido.formato, casa: pedido.casa });
  });

  it("sem aviso, a página continua com os dias padrão e o PDF", async () => {
    const { de, ate } = await PADRAO();
    expect(mostrado(await pagina("/conta/relatorio"))).toEqual({ de, ate, formato: "pdf", casa: CASA });
  });

  it("para o endereço só vão dia que existe no calendário e formato conhecido", async () => {
    expect(await volta({ de: "texto que a pessoa mandou", ate: "2026-11-09", formato: "xls", casa: OUTRA })).toBe(`/conta/relatorio?erro=datas&casa=${OUTRA}&ate=2026-11-09`);
    expect(await volta({ de: "2026-02-31", ate: "2026-13-01", formato: "csv&erro=vazio", casa: "outra coisa" })).toBe("/conta/relatorio?erro=datas");
    expect(funcoes.POST).not.toHaveBeenCalled();
  });

  it.each([
    "de=2026-02-31&ate=2026-13-01&formato=xls",
    "de=%3Cscript%3E&ate=02%2F11%2F2026&formato=PDF",
    "de=&ate=2026-11-09T10:00&formato=",
    "de=2026-04-31&ate=+2026-11-09&formato=constructor",
  ])("valor estranho no endereço é ignorado: %s", async (busca) => {
    const { de, ate } = await PADRAO();
    const html = await pagina(`/conta/relatorio?${busca}`);
    expect(mostrado(html)).toEqual({ de, ate, formato: "pdf", casa: CASA });
    expect(html).not.toContain("<script>");
  });

  it("com o endereço trocado sem recarregar, os campos passam a mostrar o endereço novo", async () => {
    const { janela, documento, corpo } = criarJanela("https://frilabr.com/app/conta/relatorio", () => {});
    Object.assign(documento, { oninput: null });
    vi.stubGlobal("window", janela);
    vi.stubGlobal("document", documento);
    vi.stubGlobal("HTMLIFrameElement", janela.HTMLIFrameElement);
    vi.stubGlobal("IS_REACT_ACT_ENVIRONMENT", true);
    const Tela = () => createElement(Relatorio as never, { loaderData: useLoaderData() });
    const router = createMemoryRouter(
      [{ path: "/conta/relatorio", loader: ({ request }) => loader(argumentos(`/conta/relatorio${new URL(request.url).search}`)), Component: Tela, HydrateFallback: () => null }],
      { initialEntries: ["/conta/relatorio"] },
    );
    const { createRoot } = await import("react-dom/client");
    const raiz = createRoot(corpo as unknown as Element);
    await act(async () => raiz.render(createElement(RouterProvider, { router })));
    for (let v = 0; v < 500 && corpo.todos("FORM").length === 0; v += 1) await act(async () => void (await new Promise((pronto) => setTimeout(pronto, 10))));

    type Campo = No & { name?: string; value?: string; checked?: boolean };
    const campos = (nome: string) => corpo.todos("INPUT").filter((no) => (no.getAttribute("name") ?? (no as Campo).name) === nome) as Campo[];
    const marcado = () => campos("formato").filter((campo) => campo.checked).map((campo) => campo.value);
    const escolhida = () => (corpo.todos("OPTION") as Array<No & { selected?: boolean }>).filter((opcao) => opcao.selected).map((opcao) => opcao.getAttribute("value"));
    expect(marcado()).toEqual(["pdf"]);
    expect(escolhida()).toEqual([CASA]);
    // A pessoa mexe nos campos, e só depois o endereço muda.
    for (const campo of campos("de")) campo.value = "2026-10-01";
    await act(async () => router.navigate(`/conta/relatorio?erro=vazio&casa=${OUTRA}&de=2026-11-02&ate=2026-11-09&formato=csv`));
    expect([campos("de")[0]?.value, campos("ate")[0]?.value]).toEqual(["2026-11-02", "2026-11-09"]);
    expect(marcado()).toEqual(["csv"]);
    expect(escolhida()).toEqual([OUTRA]);
    await act(async () => raiz.unmount());
    router.dispose();
  });
});
