/** "Profissionais" da casa: a caixa de busca é sempre igual à lista, e casa que não é da conta avisa. Dados sintéticos. */
import { act, createElement } from "react";
import { createMemoryRouter, RouterProvider, useLoaderData } from "react-router";
import { afterEach, beforeEach, expect, it, vi } from "vitest";

import Tela, { loader } from "../app/rotas/contratante/profissionais";
import TurnosDaCasa, { loader as carregarTurnos } from "../app/rotas/contratante/turno/lista";
import { contratanteProfissionais } from "../app/textos/contratante-profissionais";
import { contratanteTurno } from "../app/textos/contratante-turno";
import { argumentos, CASA, ok, OUTRA_CASA } from "./contratante-apoio";
import { criarJanela, No } from "./dom-minimo";

const api = vi.hoisted(() => ({ GET: vi.fn(), POST: vi.fn() }));
vi.mock("../app/servidor/deste-ambiente", () => ({ apiDoUsuario: () => api, profissionaisDaCasaLigado: () => true }));

const horas = (n: number) => new Date(Date.now() + n * 3_600_000).toISOString();
const turno = (n: number, nome: string, inicio = horas(-30), estado = "cumprida") => ({
  id: `t${n}`, posicao_id: `p${n}`, estado, checkin_em: null, checkout_em: null, a_caminho_em: null, verificacao: "pendente", avaliacao: null, cancelamento: null,
  vaga: { id: `v${n}`, funcao: "garçom", inicio_em: inicio, fim_em: new Date(Date.parse(inicio) + 5 * 3_600_000).toISOString() },
  contraparte: { id: `5d1c2b3a-4e5f-4a6b-8c7d-00000000000${n}`, nome },
});
const TURNOS: Record<string, unknown[]> = { [CASA]: [turno(1, "Éder Fictício"), turno(2, "Ana Fictícia")], [OUTRA_CASA]: [turno(3, "Bia Fictícia"), turno(4, "Caio Fictício")] };

let desmontar = async () => {};
beforeEach(() => {
  api.GET.mockReset().mockImplementation(async (rota: string, opcoes?: { params?: { query?: { estabelecimento_id?: string } } }) =>
    rota === "/rpc/meus_estabelecimentos"
      ? ok([{ id: CASA, nome: "Bar Fictício", papel: "operador" }, { id: OUTRA_CASA, nome: "Buffet Fictício", papel: "operador" }])
      : ok(rota === "/rpc/meus_turnos" ? TURNOS[opcoes?.params?.query?.estabelecimento_id ?? ""] : []),
  );
});
afterEach(async () => {
  await desmontar();
  vi.unstubAllGlobals();
});

async function abrir(endereco: string, tela: unknown = Tela, carregar: unknown = loader) {
  const { janela, documento, corpo } = criarJanela("https://frilabr.com/app/casa/profissionais", () => {});
  vi.stubGlobal("window", janela);
  vi.stubGlobal("document", documento);
  vi.stubGlobal("IS_REACT_ACT_ENVIRONMENT", true);
  // O React lê as opções de um <select>; o DOM mínimo não as tem.
  if (!("options" in No.prototype)) Object.defineProperty(No.prototype, "options", { configurable: true, get(this: No) { return this.todos("OPTION"); } });
  const { createRoot } = await import("react-dom/client");
  const roteador = createMemoryRouter(
    [{ path: "*", loader: ({ request }) => (carregar as (a: never) => Promise<unknown>)(argumentos(new URL(request.url).pathname + new URL(request.url).search)), HydrateFallback: () => null, Component: () => createElement(tela as never, { loaderData: useLoaderData() } as never) }],
    { initialEntries: [endereco] },
  );
  const raiz = createRoot(corpo as unknown as Element);
  await act(async () => raiz.render(createElement(RouterProvider, { router: roteador })));
  await act(async () => vi.waitFor(() => expect(roteador.state.navigation.state === "idle" && roteador.state.initialized).toBe(true)));
  desmontar = async () => {
    await act(async () => raiz.unmount());
    roteador.dispose();
  };
  const ir = (para: string | number) =>
    act(async () => {
      await (typeof para === "number" ? roteador.navigate(para) : roteador.navigate(para));
      await vi.waitFor(() => expect(roteador.state.navigation.state).toBe("idle"));
    });
  const caixa = () => corpo.todos("INPUT").find((no) => (no as No & { name?: string }).name === "nome") as No & { value: string };
  /** Os nomes que a lista mostra, nos cartões. */
  const nomes = () => corpo.todos("H2").map((no) => no.textContent);
  return { ir, caixa, nomes, texto: () => corpo.textContent };
}
const daCasa = (casa: string, nome = "") => `/casa/profissionais?casa=${casa}${nome ? `&nome=${nome}` : ""}`;

it("filtrar e trocar de casa: a caixa esvazia junto com o filtro", async () => {
  const { ir, caixa, nomes } = await abrir(daCasa(CASA));
  caixa().value = "eder"; // a pessoa digitou e filtrou
  await ir(daCasa(CASA, "eder"));
  expect([caixa().value, nomes()]).toEqual(["eder", ["Éder Fictício"]]);
  await ir(daCasa(OUTRA_CASA));
  expect(nomes()).toEqual(["Bia Fictícia", "Caio Fictício"]);
  expect(caixa().value).toBe("");
});

it("filtrar também na outra casa e voltar: a caixa mostra o texto da primeira", async () => {
  const { ir, caixa, nomes } = await abrir(daCasa(CASA, "eder"));
  await ir(daCasa(OUTRA_CASA));
  caixa().value = "caio";
  await ir(daCasa(OUTRA_CASA, "caio"));
  await ir(-2);
  expect([caixa().value, nomes()]).toEqual(["eder", ["Éder Fictício"]]);
});

it("voltar para a primeira casa sem filtro: a caixa fica vazia, como a lista inteira", async () => {
  const { ir, caixa, nomes } = await abrir(daCasa(CASA));
  await ir(daCasa(OUTRA_CASA));
  caixa().value = "caio";
  await ir(daCasa(OUTRA_CASA, "caio"));
  await ir(-2);
  expect([caixa().value, nomes()]).toEqual(["", ["Ana Fictícia", "Éder Fictício"]]);
});

it("casa que não é da conta: avisa qual está mostrando; sem casa no endereço, ou com uma da conta, não", async () => {
  const aviso = contratanteProfissionais.casaNaoEncontrada.replace("{casa}", "Bar Fictício");
  for (const [endereco, avisa] of [[daCasa("b027f000-0000-4000-8000-0000000000ff"), true], ["/casa/profissionais", false], [daCasa(OUTRA_CASA), false]] as const) {
    const { texto } = await abrir(endereco);
    expect(texto().includes(aviso), endereco).toBe(avisa);
    await desmontar();
  }
  desmontar = async () => {};
});

it("na lista de turnos da casa, o turno que está acontecendo diz Em andamento", async () => {
  TURNOS[OUTRA_CASA] = [turno(5, "Duda Fictícia", horas(-1), "confirmada"), turno(6, "Eva Fictícia", horas(3), "confirmada")];
  const { texto } = await abrir(`/casa/turnos?casa=${OUTRA_CASA}`, TurnosDaCasa, carregarTurnos);
  const [duda, eva] = texto().split("Eva Fictícia");
  expect(duda).toContain(contratanteTurno.lista.emAndamento);
  expect(eva).not.toContain(contratanteTurno.lista.emAndamento);
  expect(eva).toContain(contratanteTurno.estado.confirmada);
});
