/**
 * Mudar as regiões de um perfil que já existe: o servidor web relê antes de gravar, não apaga o que mudou em outro
 * aparelho, e lista vazia ou região que saiu do catálogo só saem confirmadas. Dados sintéticos.
 */
import { createElement } from "react";
import { renderToStaticMarkup } from "react-dom/server";
import { createMemoryRouter, RouterProvider } from "react-router";
import { beforeEach, describe, expect, it, vi } from "vitest";

import Regioes, { action as salvarRegioes, loader as lerRegioesDaTela } from "../app/rotas/profissional/regioes";
import { profissionalEditar as textos } from "../app/textos/profissional-editar";
import { argumentos, ok, recusa, semResposta } from "./contratante-apoio";

const api = vi.hoisted(() => ({ GET: vi.fn(), POST: vi.fn() }));
vi.mock("../app/servidor/deste-ambiente", () => ({ apiDoUsuario: () => api }));

const catalogo = [
  { id: 1, numero: "I", nome: "Plano Piloto" },
  { id: 2, numero: "II", nome: "Gama" },
  { id: 3, numero: "III", nome: "Taguatinga" },
];
let perfil: Record<string, unknown>;

beforeEach(() => {
  perfil = { funcoes: [], regioes: [catalogo[0]], atende_todo_df: false, servicos: [] };
  api.GET.mockReset().mockImplementation(async (caminho: string) => ok(caminho === "/regiao_administrativa" ? catalogo : perfil));
  api.POST.mockReset().mockResolvedValue(ok({}));
});

type Carregar = typeof lerRegioesDaTela;
const carregar = async <Lido,>(loader: Carregar, caminho: string) => (await (loader as (args: never) => Promise<unknown>)(argumentos(caminho))) as Lido;
/** O sucesso sai por redirecionamento 303; o resto é o retorno da ação. */
const enviar = async (action: typeof salvarRegioes, caminho: string, pares: Array<[string, string]>) => {
  try {
    return (await (action as (args: never) => Promise<unknown>)(argumentos(caminho, pares as never))) as Record<string, unknown>;
  } catch (saida) {
    if (saida instanceof Response) return { redirect: saida.headers.get("Location"), status: saida.status };
    throw saida;
  }
};
const enviados = () => api.POST.mock.calls.map(([caminho, { body }]) => [caminho, body]);

type LidoDasRegioes = { lido: string; salvas: { todoDF: boolean; ids: number[] } };
const lidoDasRegioes = async () => (await carregar<LidoDasRegioes>(lerRegioesDaTela, "/perfil/regioes")).lido;

describe("regiões", () => {
  const salvar = (pares: Array<[string, string]>) => enviar(salvarRegioes, "/perfil/regioes", pares);

  it("grava o marcado e sai por 303", async () => {
    const lido = await lidoDasRegioes();
    expect(await salvar([["lido", lido], ["regioes", "2"], ["regioes", "3"]])).toEqual({ redirect: "/perfil/regioes?salvo=1", status: 303 });
    expect(enviados()).toEqual([["/rpc/definir_regioes_atendidas", { regioes: [2, 3], atende_todo_df: false }]]);
  });

  it("mudou em outro aparelho: nada vai, o marcado volta, e a segunda gravação vale", async () => {
    const lido = await lidoDasRegioes();
    perfil.regioes = [catalogo[2]];
    const resposta = await salvar([["lido", lido], ["regioes", "2"]]);
    expect(resposta).toMatchObject({ falha: "mudou", marcado: { todoDF: false, ids: [2] } });
    expect(enviados()).toEqual([]);
    expect(await salvar([["lido", resposta.lido as string], ["regioes", "2"]])).toMatchObject({ status: 303 });
  });

  it("nenhuma região só sai confirmada", async () => {
    const lido = await lidoDasRegioes();
    expect(await salvar([["lido", lido]])).toMatchObject({ falha: "confirmar_vazio" });
    expect(enviados()).toEqual([]);
    expect(await salvar([["lido", lido], ["sem_regiao", "sim"]])).toMatchObject({ status: 303 });
    expect(enviados()).toEqual([["/rpc/definir_regioes_atendidas", { regioes: [], atende_todo_df: false }]]);
  });

  it("todo o DF não pede a confirmação", async () => {
    expect(await salvar([["lido", await lidoDasRegioes()], ["atende_todo_df", "sim"]])).toMatchObject({ status: 303 });
    expect(enviados()).toEqual([["/rpc/definir_regioes_atendidas", { regioes: [], atende_todo_df: true }]]);
  });

  it("conflito: o salvo aparece ao lado da marcação, com a escolha", async () => {
    const lido = await lidoDasRegioes();
    perfil.regioes = [catalogo[2]];
    const resposta = await salvar([["lido", lido], ["regioes", "2"]]);
    expect(resposta).toMatchObject({ falha: "mudou", atual: "Taguatinga" });
    const pagina = desenhar(Regioes, await carregar(lerRegioesDaTela, "/perfil/regioes"), resposta);
    for (const pedaco of [textos.salvoAgora, "Taguatinga", textos.regioes.marcacao, "Gama", textos.gravarMinha, textos.ficar, "/perfil/regioes?ficar=1"]) expect(pagina).toContain(pedaco);
  });

  it("região salva que não está mais na lista: aparece, e só sai confirmada", async () => {
    perfil.regioes = [catalogo[0], { id: 9, numero: "IX", nome: "Região Antiga" }];
    const tela = await carregar<{ indisponiveis: string[] }>(lerRegioesDaTela, "/perfil/regioes");
    expect(tela.indisponiveis).toEqual(["Região Antiga"]);
    const pagina = desenhar(Regioes, tela);
    for (const pedaco of ["Região Antiga", textos.regioes.indisponivel, textos.regioes.confirmarIndisponiveis]) expect(pagina).toContain(pedaco);
    const lido = await lidoDasRegioes();
    for (const marcado of [["regioes", "1"], ["atende_todo_df", "sim"]] as Array<[string, string]>) {
      expect(await salvar([["lido", lido], marcado])).toMatchObject({ falha: "confirmar_indisponiveis", indisponiveis: ["Região Antiga"] });
    }
    expect(enviados()).toEqual([]);
    expect(await salvar([["lido", lido], ["regioes", "1"], ["tirar_indisponiveis", "sim"]])).toMatchObject({ status: 303 });
    expect(enviados()).toEqual([["/rpc/definir_regioes_atendidas", { regioes: [1], atende_todo_df: false }]]);
  });

  it("região fora da lista, perfil ou lista sem leitura: nada vai", async () => {
    const lido = await lidoDasRegioes();
    expect(await salvar([["lido", lido], ["regioes", "99"]])).toMatchObject({ falha: "foraDaLista" });
    api.GET.mockResolvedValue(recusa(500));
    expect(await salvar([["lido", lido], ["regioes", "2"]])).toMatchObject({ falha: "indisponivel" });
    expect(enviados()).toEqual([]);
  });

  it("sem resposta do envio: dúvida", async () => {
    api.POST.mockResolvedValue(semResposta());
    expect(await salvar([["lido", await lidoDasRegioes()], ["regioes", "2"]])).toMatchObject({ falha: "indisponivel", duvida: true });
  });

  it("o formulário funciona sem JavaScript: leva a marca do que leu", async () => {
    const pagina = desenhar(Regioes, await carregar(lerRegioesDaTela, "/perfil/regioes"));
    expect(pagina).toContain(`value="${await lidoDasRegioes()}"`);
    expect(pagina).toContain("Atendo todo o DF");
  });
});

function desenhar(Tela: unknown, loaderData: unknown, actionData?: unknown): string {
  const roteador = createMemoryRouter([{ path: "/", element: createElement(Tela as never, { loaderData, actionData } as never) }]);
  return renderToStaticMarkup(createElement(RouterProvider, { router: roteador }));
}

describe("regiões: a confirmação vale para as regiões que a tela mostrou", () => {
  const salvar = (pares: Array<[string, string]>) => enviar(salvarRegioes, "/perfil/regioes", pares);
  /** As regiões que a lista de hoje não tem: o catálogo muda, o perfil não. */
  const fora = (...ids: number[]) => api.GET.mockImplementation(async (caminho: string) => ok(caminho === "/regiao_administrativa" ? catalogo.filter(({ id }) => !ids.includes(id)) : perfil));
  beforeEach(() => {
    perfil.regioes = [catalogo[0], catalogo[1]];
  });

  it("o sim dado para uma região não vale para outra", async () => {
    const lido = await lidoDasRegioes();
    fora(1);
    const primeira = await salvar([["lido", lido], ["regioes", "2"], ["regioes", "3"]]);
    expect(primeira).toMatchObject({ falha: "confirmar_indisponiveis", indisponiveis: ["Plano Piloto"] });
    // A primeira volta à lista e a segunda sai, com o perfil igual.
    fora(2);
    const segunda = await salvar([["lido", primeira.lido as string], ["regioes", "3"], ["tirar_indisponiveis", "sim"]]);
    expect(segunda).toMatchObject({ falha: "confirmar_indisponiveis", indisponiveis: ["Gama"] });
    expect(enviados()).toEqual([]);
    expect(await salvar([["lido", segunda.lido as string], ["regioes", "3"], ["tirar_indisponiveis", "sim"]])).toMatchObject({ status: 303 });
  });

  it("no conflito, a resposta diz as regiões fora da lista de agora e pede o sim de novo", async () => {
    fora(1);
    const lido = await lidoDasRegioes();
    perfil.regioes = [catalogo[0], catalogo[1], catalogo[2]];
    fora(1, 3);
    const conflito = await salvar([["lido", lido], ["regioes", "2"], ["tirar_indisponiveis", "sim"]]);
    expect(conflito).toMatchObject({ falha: "mudou", indisponiveis: ["Plano Piloto", "Taguatinga"] });
    // A marca do perfil já é a de agora; sem o sim para as duas, nada vai.
    expect(await salvar([["lido", conflito.lido as string], ["regioes", "2"]])).toMatchObject({ falha: "confirmar_indisponiveis", indisponiveis: ["Plano Piloto", "Taguatinga"] });
    expect(enviados()).toEqual([]);
  });

  it("região que voltou à lista: ganha caixa marcada antes de qualquer gravação", async () => {
    fora(1);
    const lido = await lidoDasRegioes();
    fora();
    const resposta = await salvar([["lido", lido], ["regioes", "2"]]);
    expect(resposta).toMatchObject({ falha: "listaMudou", indisponiveis: [], marcado: { ids: [2, 1] }, catalogo: [{ id: 1 }, { id: 2 }, { id: 3 }] });
    expect(enviados()).toEqual([]);
    expect(await salvar([["lido", resposta.lido as string], ["regioes", "1"], ["regioes", "2"]])).toMatchObject({ status: 303 });
    expect(enviados()).toEqual([["/rpc/definir_regioes_atendidas", { regioes: [1, 2], atende_todo_df: false }]]);
  });

  it("região que voltou junto com um conflito também ganha caixa", async () => {
    fora(1);
    const lido = await lidoDasRegioes();
    perfil.regioes = [catalogo[0], catalogo[2]];
    fora();
    expect(await salvar([["lido", lido], ["regioes", "2"]])).toMatchObject({ falha: "mudou", marcado: { ids: [2, 1] }, catalogo: [{ id: 1 }, { id: 2 }, { id: 3 }] });
  });
});
