/**
 * Mudar horários e ponto de um perfil que já existe: cada tela grava só o campo dela, o que não foi mexido volta igual, e
 * o que mudou em outro aparelho pede escolha. Dados sintéticos.
 */
import { createElement } from "react";
import { renderToStaticMarkup } from "react-dom/server";
import { createMemoryRouter, RouterProvider } from "react-router";
import { beforeEach, describe, expect, it, vi } from "vitest";

import Horarios, { action as salvarHorarios, loader as lerHorarios } from "../app/rotas/profissional/horarios";
import Ponto, { action as salvarPonto, loader as lerPonto } from "../app/rotas/profissional/ponto";
import { centroDaRegiao } from "../app/servidor/profissional/cadastro-centros";
import { profissionalEditar as textos } from "../app/textos/profissional-editar";
import { argumentos, ok, recusa, semResposta } from "./contratante-apoio";

const api = vi.hoisted(() => ({ GET: vi.fn(), POST: vi.fn() }));
vi.mock("../app/servidor/deste-ambiente", () => ({ apiDoUsuario: () => api }));

const catalogo = [
  { id: 1, numero: "I", nome: "Plano Piloto" },
  { id: 2, numero: "II", nome: "Gama" },
];
const janela = (dia_semana: number, hora_inicio: string, hora_fim: string) => ({ dia_semana, hora_inicio, hora_fim });
/** Atravessa a meia-noite, dois períodos no mesmo dia e um horário repetido. */
const grade = [janela(1, "08:00", "12:00"), janela(1, "18:00", "02:00"), janela(5, "18:00", "02:00"), janela(5, "18:00", "02:00")];
let perfil: Record<string, unknown>;

beforeEach(() => {
  perfil = { funcoes: [], servicos: [], regioes: [], atende_todo_df: false, disponibilidades: grade, ponto_base: centroDaRegiao(2) };
  api.GET.mockReset().mockImplementation(async (caminho: string) => ok(caminho === "/regiao_administrativa" ? catalogo : perfil));
  api.POST.mockReset().mockResolvedValue(ok({}));
});

type Pares = Array<[string, string]>;
type Resposta = Record<string, unknown> & { lido: string; janelas: string[] };
const carregar = async <Lido,>(loader: unknown, caminho: string) => (await (loader as (args: never) => Promise<unknown>)(argumentos(caminho))) as Lido;
const enviar = async (action: unknown, caminho: string, pares: Pares) => {
  try {
    return (await (action as (args: never) => Promise<unknown>)(argumentos(caminho, pares as never))) as Resposta;
  } catch (saida) {
    if (saida instanceof Response) return { redirect: saida.headers.get("Location"), status: saida.status } as unknown as Resposta;
    throw saida;
  }
};
const enviados = () => api.POST.mock.calls.map(([caminho, { body }]) => [caminho, body]);
function desenhar(Tela: unknown, loaderData: unknown, actionData?: unknown): string {
  const roteador = createMemoryRouter([{ path: "/", element: createElement(Tela as never, { loaderData, actionData } as never) }]);
  return renderToStaticMarkup(createElement(RouterProvider, { router: roteador }));
}
/** Os campos escondidos que a página leva: é o que o navegador manda sem ninguém mexer. */
const escondidos = (pagina: string): Pares => [...pagina.matchAll(/<input type="hidden" name="([^"]+)" value="([^"]*)"\/>/g)].map(([, nome = "", valor = ""]) => [nome, valor]);

describe("horários", () => {
  const salvar = (pares: Pares) => enviar(salvarHorarios, "/perfil/horarios", pares);
  const tela = () => carregar<{ janelas: string[]; lido: string }>(lerHorarios, "/perfil/horarios");
  const aberta = async () => escondidos(desenhar(Horarios, await tela()));
  const comoEsta = async (mais: Pares = []): Promise<Pares> => [...(await aberta()), ["intencao", "salvar"], ...mais];

  it("sem mexer, volta idêntico: meia-noite, dois períodos no dia e o repetido; e só a grade vai", async () => {
    expect(await salvar(await comoEsta())).toEqual({ redirect: "/perfil/horarios?salvo=1", status: 303 });
    expect(enviados()).toEqual([["/rpc/atualizar_perfil_profissional", { disponibilidades: grade }]]);
  });

  it("adicionar e remover não gravam; remover um dos repetidos tira só um", async () => {
    const semUm = await salvar([...(await aberta()), ["remover", "3"]]);
    expect(semUm.janelas).toEqual(["1-08:00-12:00", "1-18:00-02:00", "5-18:00-02:00"]);
    const comMais = await salvar([...(await aberta()), ["intencao", "adicionar"], ["dias", "0"], ["inicio", "22:00"], ["fim", "04:00"]]);
    expect(comMais.janelas).toEqual(["1-08:00-12:00", "1-18:00-02:00", "5-18:00-02:00", "5-18:00-02:00", "0-22:00-04:00"]);
    expect(enviados()).toEqual([]);
  });

  it("o horário marcado e não adicionado entra ao salvar", async () => {
    await salvar(await comoEsta([["dias", "0"], ["inicio", "09:00"], ["fim", "10:00"]]));
    expect(enviados()).toEqual([["/rpc/atualizar_perfil_profissional", { disponibilidades: [...grade, janela(0, "09:00", "10:00")] }]]);
  });

  it("horário sem dia, igual ou inválido: diz qual, e nada vai", async () => {
    for (const [mais, problema] of [
      [[["inicio", "09:00"], ["fim", "10:00"]], "sem_dia"],
      [[["dias", "1"], ["inicio", "09:00"], ["fim", "09:00"]], "igual"],
      [[["dias", "1"], ["inicio", "9h"], ["fim", "10:00"]], "invalido"],
    ] as Array<[Pares, string]>) {
      expect(await salvar([...(await aberta()), ["intencao", "adicionar"], ...mais])).toMatchObject({ falha: problema });
    }
    expect(enviados()).toEqual([]);
  });

  it("mudou em outro aparelho: mostra o salvo ao lado, e só grava por cima com a escolha", async () => {
    const antes = await comoEsta();
    perfil.disponibilidades = [janela(2, "10:00", "14:00")];
    const resposta = await salvar(antes);
    expect(resposta).toMatchObject({ falha: "mudou", atual: ["2-10:00-14:00"] });
    expect(enviados()).toEqual([]);
    const pagina = desenhar(Horarios, await tela(), resposta);
    for (const pedaco of [textos.salvoAgora, textos.noFormulario, "Terça-feira: 10:00 até 14:00", textos.gravarMinha, textos.ficar, "/perfil/horarios?ficar=1"]) expect(pagina).toContain(pedaco);
    // Adicionar no meio do conflito não faz a escolha sumir.
    const depois = await salvar([...escondidos(pagina), ["intencao", "adicionar"], ["dias", "0"], ["inicio", "09:00"], ["fim", "10:00"]]);
    expect(depois.atual).toEqual(["2-10:00-14:00"]);
    expect(await salvar([...escondidos(desenhar(Horarios, await tela(), depois)), ["intencao", "salvar"]])).toMatchObject({ status: 303 });
    expect(enviados()).toEqual([["/rpc/atualizar_perfil_profissional", { disponibilidades: [...grade, janela(0, "09:00", "10:00")] }]]);
  });

  it("grade vazia só sai confirmada", async () => {
    const vazia: Pares = [["lido", (await tela()).lido], ["quantas", "0"], ["intencao", "salvar"]];
    expect(await salvar(vazia)).toMatchObject({ falha: "confirmar_vazio" });
    expect(enviados()).toEqual([]);
    expect(await salvar([...vazia, ["sem_horario", "sim"]])).toMatchObject({ status: 303 });
    expect(enviados()).toEqual([["/rpc/atualizar_perfil_profissional", { disponibilidades: [] }]]);
  });

  it.each<[string, (envio: Pares) => Pares]>([
    ["sem uma das janelas", (envio) => envio.filter((par, i) => !(par[0] === "janelas" && i === envio.findIndex(([nome]) => nome === "janelas")))],
    ["sem a contagem", (envio) => envio.filter(([nome]) => nome !== "quantas")],
    ["sem a marca", (envio) => envio.filter(([nome]) => nome !== "lido")],
    ["sem intenção", (envio) => envio.filter(([nome]) => nome !== "intencao")],
    ["com duas intenções", (envio) => [...envio, ["remover", "0"]]],
  ])("envio incompleto, %s: nada vai", async (_caso, estragar) => {
    expect(await salvar(estragar(await comoEsta()))).toMatchObject({ falha: "incompleto" });
    expect(enviados()).toEqual([]);
  });

  it("janela salva que a web não sabe devolver igual: explica, e não grava", async () => {
    const antes = await comoEsta();
    perfil.disponibilidades = [janela(1, "08:00:30", "12:00")];
    expect(await salvar(antes)).toMatchObject({ falha: "impedido" });
    const pagina = desenhar(Horarios, await tela());
    expect(pagina).toContain(textos.horarios.impedido);
    expect(pagina).not.toContain("<form");
    expect(enviados()).toEqual([]);
  });

  it("leitura que falha não grava; envio sem resposta fica em dúvida", async () => {
    const antes = await comoEsta();
    api.POST.mockResolvedValue(semResposta());
    expect(await salvar(antes)).toMatchObject({ falha: "indisponivel", duvida: true });
    api.POST.mockClear();
    api.GET.mockResolvedValue(recusa(500));
    expect(await salvar(antes)).toMatchObject({ falha: "indisponivel" });
    expect(enviados()).toEqual([]);
  });
});

describe("ponto de partida", () => {
  const salvar = (pares: Pares) => enviar(salvarPonto, "/perfil/ponto", pares);
  const tela = () => carregar<{ atual: string; lido: string }>(lerPonto, "/perfil/ponto");
  const trocar = async (regiao: string, lido?: string): Promise<Pares> => [["lido", lido ?? (await tela()).lido], ["intencao", "salvar"], ["ponto_regiao", regiao]];

  it("diz o salvo pela Região, sem coordenada", async () => {
    expect((await tela()).atual).toBe("Centro de Gama");
    perfil.ponto_base = { latitude: (centroDaRegiao(2)?.latitude ?? 0) + 0.004, longitude: centroDaRegiao(2)?.longitude ?? 0 };
    const perto = await tela();
    expect(perto.atual).toBe(textos.ponto.pertoDe.replace("{regiao}", "Gama"));
    perfil.ponto_base = { latitude: -23.5, longitude: -46.6 };
    expect((await tela()).atual).toBe(textos.ponto.outro);
    const pagina = desenhar(Ponto, perto);
    expect(pagina).toContain(textos.ponto.trocar);
    expect(JSON.stringify(perto) + pagina).not.toMatch(/-1[56]\.\d|-4[78]\.\d/);
  });

  it("escolher uma Região manda só o ponto, no centro dela", async () => {
    expect(await salvar(await trocar("1"))).toEqual({ redirect: "/perfil/ponto?salvo=1", status: 303 });
    expect(enviados()).toEqual([["/rpc/atualizar_perfil_profissional", { ponto_base: centroDaRegiao(1) }]]);
  });

  it("manter o salvo não grava nada", async () => {
    expect(await salvar(await trocar(""))).toMatchObject({ falha: "escolha" });
    expect(enviados()).toEqual([]);
  });

  it("mudou em outro aparelho: mostra os dois e pede a escolha", async () => {
    const lido = (await tela()).lido;
    perfil.ponto_base = centroDaRegiao(1);
    const resposta = await salvar(await trocar("2", lido));
    expect(resposta).toMatchObject({ falha: "mudou", atual: "Centro de Plano Piloto" });
    const pagina = desenhar(Ponto, await tela(), resposta);
    for (const pedaco of ["Centro de Plano Piloto", "Centro de Gama", textos.gravarMinha, textos.ficar, "/perfil/ponto?ficar=1"]) expect(pagina).toContain(pedaco);
    expect(enviados()).toEqual([]);
    expect(await salvar(await trocar("2", resposta.lido))).toMatchObject({ status: 303 });
  });

  it("envio incompleto ou Região fora da lista: nada vai", async () => {
    const lido = (await tela()).lido;
    expect(await salvar([["lido", lido], ["intencao", "salvar"]])).toMatchObject({ falha: "incompleto" });
    expect(await salvar([["intencao", "salvar"], ["ponto_regiao", "1"]])).toMatchObject({ falha: "incompleto" });
    expect(await salvar(await trocar("99", lido))).toMatchObject({ falha: "foraDaLista" });
    expect(enviados()).toEqual([]);
  });
});
