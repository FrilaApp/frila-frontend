/** D30: "Chamar outra pessoa" para a mesma vaga: a busca leva o `vaga_id`, e nunca os campos do trabalho. Dados sintéticos. */
import { createElement } from "react";
import { renderToStaticMarkup } from "react-dom/server";
import { createMemoryRouter, RouterProvider } from "react-router";
import { beforeEach, expect, it, vi } from "vitest";

import Busca, { action, loader } from "../app/rotas/contratante/busca";
import { caminhoDeVolta } from "../app/servidor/contratante/perfil-profissional";
import { diaEHoraDoFormulario, horarioEmUtc } from "../app/servidor/contratante/publicar-vaga";
import { contratanteBusca } from "../app/textos/contratante-busca";
import { argumentos, CASA, GARCOM, ok, recusa } from "./contratante-apoio";

const api = vi.hoisted(() => ({ GET: vi.fn(), POST: vi.fn() }));
vi.mock("../app/servidor/deste-ambiente", () => ({ apiDoUsuario: () => api }));

const VAGA = "b027f000-0000-4000-8000-0000000000d1";
const MARIA = "5d1c2b3a-4e5f-4a6b-8c7d-9e0f1a2b3c4d";
const cartao = {
  id: MARIA, nome: "Maria S.", servico: { funcao: { id: GARCOM, nome: "Garçom", categoria: "Salão" }, unidade: "a_combinar", valor_centavos: null },
  regioes: [], atende_todo_df: true, distancia_faixa: "ate_5_km", reputacao: { positivas: 0, total: 0 }, disponivel_no_horario: true,
};
const ENDERECO = `/casa/busca?casa=${CASA}&vaga=${VAGA}`;

function servidor(mudancas: object = {}, daVaga: object = {}) {
  const vaga = { id: VAGA, origem: "chamada_direta", funcao: "garçom", local: "Rua 1", regiao_administrativa: "Gama", inicio_em: "2099-11-21T23:00:00Z", fim_em: "2099-11-22T04:00:00Z", valor_centavos: 15000, ...daVaga };
  const respostas: Record<string, unknown> = {
    "/rpc/meus_estabelecimentos": ok([{ id: CASA, nome: "Bar Sintético", papel: "operador" }]),
    "/rpc/painel_estabelecimento": ok({ estabelecimento_id: CASA, checkins_pendentes: [], vagas: [{ vaga, modo: "urgencia", estado: "publicada", oculta: false, alerta_vaga_vazia: false, candidatos_pendentes: 0, posicoes: [], ...mudancas }] }),
    "/funcao": ok([{ id: GARCOM, nome: "Garçom", categoria: "Salão" }]),
    "/regiao_administrativa": ok([{ id: 1, numero: "I", nome: "Plano Piloto" }]),
  };
  api.GET.mockImplementation(async (caminho: string) => respostas[caminho] ?? recusa(500));
  api.POST.mockImplementation(async (caminho: string) => (caminho === "/rpc/buscar_profissionais" ? ok({ itens: [cartao], proximo_cursor: "c2" }) : ok({ chamada: {} })));
}
async function tela(actionData?: unknown, endereco = ENDERECO) {
  const loaderData = await loader(argumentos(endereco));
  const roteador = createMemoryRouter([{ path: "*", element: createElement(Busca as never, { loaderData, actionData } as never) }], { initialEntries: [endereco] });
  const html = renderToStaticMarkup(createElement(RouterProvider, { router: roteador }));
  roteador.dispose();
  return html;
}
beforeEach(() => {
  api.GET.mockReset();
  api.POST.mockReset();
});

it("abre com o serviço e o horário da vaga, e diz para qual vaga é a chamada", async () => {
  servidor();
  const html = await tela();
  expect(html).toMatch(/para esta vaga: garçom · .*21\/11\/2099 · 20:00–01:00/);
  expect(html).toContain(`<option value="${GARCOM}" selected="">`);
  expect(html).toContain('value="2099-11-21"');
  expect(html).toContain('value="20:00"');
  expect(html).toContain('value="01:00"');
});

it("ninguém encontrado: o caminho de volta para a vaga leva a hora dela, para a tela ler só essa vaga", async () => {
  servidor();
  api.POST.mockImplementation(async () => ok({ itens: [], proximo_cursor: null }));
  const lista = await action(argumentos(ENDERECO, { casa: CASA, funcao_id: GARCOM, regiao_id: "", dia: "", inicio: "", fim: "", intencao: "buscar", vaga: VAGA }));
  expect(await tela(lista)).toMatch(new RegExp(`<a[^>]*href="/painel/vagas/${VAGA}\\?casa=${CASA}&amp;inicio=2099-11-21T23%3A00%3A00Z"[^>]*>Publicar vaga para todos</a>`));
});

it("busca, mostra só o recado, e a chamada vai pelo vaga_id, sem os campos do trabalho", async () => {
  servidor();
  const filtros = { casa: CASA, funcao_id: GARCOM, regiao_id: "", dia: "", inicio: "", fim: "" };
  const lista = await action(argumentos(ENDERECO, { ...filtros, intencao: "buscar", vaga: VAGA }));
  if (lista.estado !== "ok") throw new Error("esperava a lista");
  const html = await tela(lista);
  expect(html).toContain('name="recado"');
  expect(html).not.toMatch(/name="(valor|total|responsavel_local|inclui_refeicao)"/);
  // A página seguinte continua chamando para a mesma vaga.
  expect(html.match(new RegExp(`name="vaga" value="${VAGA}"`, "g"))).toHaveLength(2);

  const depois = await action(argumentos(ENDERECO, { ...filtros, intencao: `chamar:${MARIA}`, cartoes: JSON.stringify(lista.cartoes), recado: "Venha de preto" }));
  expect(depois).toMatchObject({ cartoes: [{ situacao: { tipo: "enviada" } }] });
  expect(api.POST).toHaveBeenLastCalledWith("/rpc/chamar_profissional", expect.objectContaining({
    body: { chave: expect.stringMatching(/^[0-9a-f-]{36}$/), profissional_id: MARIA, estabelecimento_id: CASA, vaga_id: VAGA, recado: "Venha de preto" },
  }));
});

it.each([
  ["já preenchida", { estado: "preenchida" }, {}],
  ["anunciada para todos", {}, { origem: "publicacao" }],
  ["que começa em menos de 2 horas", {}, { inicio_em: new Date(Date.now() + 60 * 60_000).toISOString() }],
])("vaga %s: a busca comum abre dizendo que uma chamada dali cria outra vaga", async (_caso, mudancas, daVaga) => {
  servidor(mudancas, daVaga);
  const html = await tela();
  expect(html).not.toContain("para esta vaga");
  expect(html).not.toContain('name="vaga"');
  expect(html).toContain(contratanteBusca.chamada.vagaNaoAceita);
});

it("sem a vaga no endereço, não lê o painel", async () => {
  servidor();
  await tela(undefined, `/casa/busca?casa=${CASA}`);
  expect(api.GET.mock.calls.map(([caminho]) => caminho)).not.toContain("/rpc/painel_estabelecimento");
});

it("dia e hora do formulário desfazem o horário em UTC, também quando o turno vira a noite", () => {
  const utc = horarioEmUtc("2026-12-31", "22:00", "02:30");
  expect(diaEHoraDoFormulario(utc?.inicio_em ?? "")).toEqual({ dia: "2026-12-31", hora: "22:00" });
  expect(diaEHoraDoFormulario(utc?.fim_em ?? "")).toEqual({ dia: "2027-01-01", hora: "02:30" });
});

const FILTROS = { casa: CASA, funcao_id: GARCOM, regiao_id: "", dia: "", inicio: "", fim: "", intencao: "buscar" };

it("denunciar e voltar continua na mesma vaga; na busca comum, volta para a comum", async () => {
  servidor();
  const voltas = async (endereco: string, extra: object) => {
    const html = await tela(await action(argumentos(endereco, { ...FILTROS, ...extra })), endereco);
    return decodeURIComponent(/volta=([^"&]*)/.exec(html)?.[1] ?? "");
  };
  expect(await voltas(ENDERECO, { vaga: VAGA })).toBe(ENDERECO);
  expect(caminhoDeVolta(ENDERECO)).toBe(ENDERECO);
  expect(await voltas(`/casa/busca?casa=${CASA}`, {})).toBe(`/casa/busca?casa=${CASA}`);
});

it("sem conseguir ler a vaga: erro e tentar de novo, nunca a busca comum", async () => {
  servidor();
  const resto = api.GET.getMockImplementation();
  api.GET.mockImplementation(async (caminho: string) => (caminho === "/rpc/painel_estabelecimento" ? recusa(500) : resto?.(caminho)));
  const html = await tela();
  expect(html).toContain(contratanteBusca.chamada.vagaSemLer);
  expect(html).not.toContain('name="funcao_id"');
  // O link traz a casa e a vaga: seguido depois que a leitura volta, abre a busca daquela vaga, e não a comum.
  const destino = /<a[^>]*href="([^"]*)"[^>]*>Tentar de novo<\/a>/.exec(html)?.[1]?.replaceAll("&amp;", "&") ?? "";
  expect(destino).toBe(ENDERECO);
  servidor();
  const depois = await tela(undefined, destino);
  expect(depois).toContain("para esta vaga");
  expect(depois).not.toContain(contratanteBusca.chamada.vagaSemLer);
  api.GET.mockImplementation(async (caminho: string) => (caminho === "/rpc/painel_estabelecimento" ? recusa(500) : resto?.(caminho)));

  // A leitura caiu depois da busca: a lista fica, só com o recado, e cada chamada segue pelo vaga_id.
  const lista = await action(argumentos(ENDERECO, { ...FILTROS, vaga: VAGA }));
  const comLista = await tela(lista);
  expect(comLista).toContain(`value="chamar:${MARIA}"`);
  expect(comLista).toContain(VAGA);
  expect(comLista).not.toMatch(/name="(valor|cursor)"/);
});
