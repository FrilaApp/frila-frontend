/**
 * Mudar regiões e serviços de um perfil que já existe: o servidor web relê antes de gravar, não apaga o que mudou em
 * outro aparelho nem o que não sabe devolver, e lista vazia só sai confirmada. Dados sintéticos.
 */
import { createElement } from "react";
import { renderToStaticMarkup } from "react-dom/server";
import { createMemoryRouter, RouterProvider } from "react-router";
import { beforeEach, describe, expect, it, vi } from "vitest";

import Regioes, { action as salvarRegioes, loader as lerRegioesDaTela } from "../app/rotas/profissional/regioes";
import Servicos, { action as salvarServico, loader as lerServicosDaTela } from "../app/rotas/profissional/servicos";
import { profissionalEditar as textos } from "../app/textos/profissional-editar";
import { argumentos, ok, recusa, semResposta } from "./contratante-apoio";

const api = vi.hoisted(() => ({ GET: vi.fn(), POST: vi.fn() }));
vi.mock("../app/servidor/deste-ambiente", () => ({ apiDoUsuario: () => api }));

const GARCOM = { id: "0a1b2c3d-0000-4000-8000-00000000f001", nome: "Garçom", categoria: "Salão" };
const BUFFET = { id: "0a1b2c3d-0000-4000-8000-00000000f002", nome: "Buffet", categoria: "Cozinha" };
const garcom = { funcao: GARCOM, unidade: "diaria", valor_centavos: 15000, horas_incluidas: 8, inclui: "Uniforme próprio", especialidades: [] };
const buffet = { funcao: BUFFET, unidade: "pacote", valor_centavos: 90000, descricao_pacote: "Buffet para 50 pessoas", especialidades: [] };
const catalogo = [
  { id: 1, numero: "I", nome: "Plano Piloto" },
  { id: 2, numero: "II", nome: "Gama" },
  { id: 3, numero: "III", nome: "Taguatinga" },
];
let perfil: Record<string, unknown>;

beforeEach(() => {
  perfil = { funcoes: [GARCOM, BUFFET], regioes: [catalogo[0]], atende_todo_df: false, servicos: [garcom, buffet] };
  api.GET.mockReset().mockImplementation(async (caminho: string) => ok(caminho === "/regiao_administrativa" ? catalogo : perfil));
  api.POST.mockReset().mockResolvedValue(ok({}));
});

type Carregar = typeof lerServicosDaTela | typeof lerRegioesDaTela;
const carregar = async <Lido,>(loader: Carregar, caminho: string) => (await (loader as (args: never) => Promise<unknown>)(argumentos(caminho))) as Lido;
/** O sucesso sai por redirecionamento 303; o resto é o retorno da ação. */
const enviar = async (action: typeof salvarServico | typeof salvarRegioes, caminho: string, pares: Array<[string, string]>) => {
  try {
    return (await (action as (args: never) => Promise<unknown>)(argumentos(caminho, pares as never))) as Record<string, unknown>;
  } catch (saida) {
    if (saida instanceof Response) return { redirect: saida.headers.get("Location"), status: saida.status };
    throw saida;
  }
};
const enviados = () => api.POST.mock.calls.map(([caminho, { body }]) => [caminho, body]);

type LidoDasRegioes = { lido: string; salvas: { todoDF: boolean; ids: number[] } };
type LidoDosServicos = { funcoes: Array<{ id: string; lido: string }> };
const lidoDasRegioes = async () => (await carregar<LidoDasRegioes>(lerRegioesDaTela, "/perfil/regioes")).lido;
const lidoDe = async (id: string) => (await carregar<LidoDosServicos>(lerServicosDaTela, "/perfil/servicos")).funcoes.find((f) => f.id === id)?.lido ?? "";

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
});

describe("serviços", () => {
  const salvar = (pares: Array<[string, string]>) => enviar(salvarServico, "/perfil/servicos", pares);
  const diaria = (funcao: string, lido: string, valor = "180"): Array<[string, string]> => [["intencao", "salvar"], ["funcao_id", funcao], ["lido", lido], ["unidade", "diaria"], ["valor", valor], ["horas", "8"]];
  const tirar = (funcao: string, lido: string): Array<[string, string]> => [["intencao", "tirar"], ["funcao_id", funcao], ["lido", lido]];

  it("muda um e devolve o outro como está, com o que a web não mostra", async () => {
    expect(await salvar(diaria(GARCOM.id, await lidoDe(GARCOM.id)))).toEqual({ redirect: "/perfil/servicos?salvo=salvar", status: 303 });
    expect(enviados()).toEqual([["/rpc/definir_servicos", { servicos: [
      { funcao_id: GARCOM.id, unidade: "diaria", valor_centavos: 18000, horas_incluidas: 8, inclui: "Uniforme próprio" },
      { funcao_id: BUFFET.id, unidade: "pacote", valor_centavos: 90000, descricao_pacote: "Buffet para 50 pessoas" },
    ] }]]);
  });

  it("o serviço mudou em outro aparelho: nada vai, e o digitado volta", async () => {
    const lido = await lidoDe(GARCOM.id);
    perfil.servicos = [{ ...garcom, valor_centavos: 17000 }, buffet];
    expect(await salvar(diaria(GARCOM.id, lido))).toMatchObject({ falha: "mudou", funcaoId: GARCOM.id, campos: { valor: "180" } });
    expect(enviados()).toEqual([]);
  });

  it("pacote sem a descrição na leitura (em análise): a lista não é salva, e a tela não oferece", async () => {
    const lido = await lidoDe(GARCOM.id);
    perfil.servicos = [garcom, { ...buffet, descricao_pacote: undefined }];
    expect(await salvar(diaria(GARCOM.id, lido))).toMatchObject({ falha: "impedido" });
    expect(await salvar(tirar(GARCOM.id, lido))).toMatchObject({ falha: "impedido" });
    expect(enviados()).toEqual([]);
    const tela = await carregar<{ impedimento: unknown }>(lerServicosDaTela, "/perfil/servicos");
    expect(tela.impedimento).toEqual({ funcao: "Buffet", motivo: "pacote_sem_descricao" });
    const pagina = desenhar(Servicos, tela);
    expect(pagina).toContain(textos.servicos.pacoteSemDescricao.replace("{funcao}", "Buffet"));
    expect(pagina).not.toContain("<form");
  });

  it("tirar um dos dois manda só o outro", async () => {
    expect(await salvar(tirar(GARCOM.id, await lidoDe(GARCOM.id)))).toEqual({ redirect: "/perfil/servicos?salvo=tirar", status: 303 });
    expect(enviados()).toEqual([["/rpc/definir_servicos", { servicos: [{ funcao_id: BUFFET.id, unidade: "pacote", valor_centavos: 90000, descricao_pacote: "Buffet para 50 pessoas" }] }]]);
  });

  it("o último só sai confirmado", async () => {
    perfil.servicos = [garcom];
    const lido = await lidoDe(GARCOM.id);
    expect(await salvar(tirar(GARCOM.id, lido))).toMatchObject({ falha: "confirmar_ultimo" });
    expect(enviados()).toEqual([]);
    expect(await salvar([...tirar(GARCOM.id, lido), ["ultimo", "sim"]])).toMatchObject({ status: 303 });
    expect(enviados()).toEqual([["/rpc/definir_servicos", { servicos: [] }]]);
  });

  it("campo errado, função que não é da pessoa e leitura que falha: nada vai", async () => {
    const lido = await lidoDe(GARCOM.id);
    expect(await salvar(diaria(GARCOM.id, lido, "5"))).toMatchObject({ falha: "campo", campo: "valor", campos: { valor: "5" } });
    expect(await salvar(diaria("0a1b2c3d-0000-4000-8000-00000000f009", "novo"))).toMatchObject({ falha: "indisponivel" });
    api.GET.mockResolvedValue(recusa(500));
    expect(await salvar(diaria(GARCOM.id, lido))).toMatchObject({ falha: "indisponivel" });
    expect(enviados()).toEqual([]);
  });

  it("o décimo primeiro serviço não sai", async () => {
    const funcoes = Array.from({ length: 11 }, (_, i) => ({ id: `0a1b2c3d-0000-4000-8000-0000000001${String(i).padStart(2, "0")}`, nome: `Função ${i}`, categoria: "Salão" }));
    perfil = { ...perfil, funcoes, servicos: funcoes.slice(0, 10).map((funcao) => ({ ...garcom, funcao })) };
    expect(await salvar(diaria(funcoes[10]?.id ?? "", "novo"))).toMatchObject({ falha: "muitos" });
    expect(enviados()).toEqual([]);
  });

  it("texto do pacote recusado pelo servidor vira aviso no campo", async () => {
    api.POST.mockResolvedValue(recusa(422, "campo_invalido", "descricao_pacote"));
    expect(await salvar([["intencao", "salvar"], ["funcao_id", BUFFET.id], ["lido", await lidoDe(BUFFET.id)], ["unidade", "pacote"], ["valor", "900"], ["pacote", "Buffet completo"]])).toMatchObject({ falha: "campo", campo: "pacoteRecusado" });
  });

  it("a faixa da diária avisa e não impede", async () => {
    perfil.servicos = [{ ...garcom, valor_centavos: 3000 }];
    const tela = await carregar(lerServicosDaTela, "/perfil/servicos");
    expect(desenhar(Servicos, tela)).toContain(textos.servicos.valorBaixo);
    expect(await salvar(diaria(GARCOM.id, await lidoDe(GARCOM.id), "2500"))).toMatchObject({ status: 303 });
  });

  it("cada formulário funciona sem JavaScript: envia para a própria tela, com a marca do que leu", async () => {
    const pagina = desenhar(Servicos, await carregar(lerServicosDaTela, "/perfil/servicos"));
    expect(pagina.match(/<form/g)).toHaveLength(4); // salvar e tirar, nas duas funções
    expect(pagina).toContain(`value="${await lidoDe(GARCOM.id)}"`);
    const regioes = desenhar(Regioes, await carregar(lerRegioesDaTela, "/perfil/regioes"));
    expect(regioes).toContain(`value="${await lidoDasRegioes()}"`);
    expect(regioes).toContain("Atendo todo o DF");
  });
});

function desenhar(Tela: unknown, loaderData: unknown): string {
  const roteador = createMemoryRouter([{ path: "/", element: createElement(Tela as never, { loaderData } as never) }]);
  return renderToStaticMarkup(createElement(RouterProvider, { router: roteador }));
}
