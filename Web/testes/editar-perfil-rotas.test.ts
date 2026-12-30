/**
 * Mudar regiões e serviços de um perfil que já existe: o servidor web relê antes de gravar, não apaga o que mudou em
 * outro aparelho nem o que não sabe devolver, e lista vazia só sai confirmada. Dados sintéticos.
 */
import { act, createElement } from "react";
import { renderToStaticMarkup } from "react-dom/server";
import { createMemoryRouter, redirect, RouterProvider, useActionData, useLoaderData } from "react-router";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";

import Regioes, { action as salvarRegioes, loader as lerRegioesDaTela } from "../app/rotas/profissional/regioes";
import Servicos, { action as salvarServico, loader as lerServicosDaTela } from "../app/rotas/profissional/servicos";
import { profissionalEditar as textos } from "../app/textos/profissional-editar";
import { argumentos, ok, recusa, semResposta } from "./contratante-apoio";
import { criarJanela } from "./dom-minimo";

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
});

describe("serviços", () => {
  const salvar = (pares: Array<[string, string]>) => enviar(salvarServico, "/perfil/servicos", pares);
  const diaria = (funcao: string, lido: string, valor = "180"): Array<[string, string]> => [["intencao", "salvar"], ["funcao_id", funcao], ["lido", lido], ["unidade", "diaria"], ["valor", valor], ["valor_max", ""], ["horas", "8"]];
  const tirar = (funcao: string, lido: string): Array<[string, string]> => [["intencao", "tirar"], ["funcao_id", funcao], ["lido", lido]];

  const pacote = (lido: string, valor: string, texto: string): Array<[string, string]> => [["intencao", "salvar"], ["funcao_id", BUFFET.id], ["lido", lido], ["unidade", "pacote"], ["valor", valor], ["valor_max", ""], ["pacote", texto]];
  const desenharCom = async (actionData: unknown) => desenhar(Servicos, await carregar(lerServicosDaTela, "/perfil/servicos"), actionData);

  it("conflito: o salvo aparece ao lado do digitado, e só grava por cima do que foi mostrado", async () => {
    const lido = await lidoDe(BUFFET.id);
    perfil.servicos = [garcom, { ...buffet, descricao_pacote: "Buffet para 80 pessoas" }];
    const primeira = await salvar(pacote(lido, "950", "Buffet para 50 pessoas"));
    expect(primeira).toMatchObject({ falha: "mudou", atual: { campos: { valor: "900", pacote: "Buffet para 80 pessoas" } } });
    const pagina = await desenharCom(primeira);
    for (const pedaco of [textos.salvoAgora, textos.noFormulario, "Buffet para 80 pessoas", "950", textos.gravarMinha, textos.ficar, `/perfil/servicos?funcao=${BUFFET.id}`]) expect(pagina).toContain(pedaco);
    // Mudou de novo antes da escolha: conflito outra vez.
    perfil.servicos = [garcom, { ...buffet, descricao_pacote: "Buffet para 90 pessoas" }];
    const segunda = await salvar(pacote(primeira.lido as string, "950", "Buffet para 50 pessoas"));
    expect(segunda).toMatchObject({ falha: "mudou" });
    expect(enviados()).toEqual([]);
    expect(await salvar(pacote(segunda.lido as string, "950", "Buffet para 50 pessoas"))).toMatchObject({ status: 303 });
  });

  it("tirar em conflito: mostra o que está salvo, também o que a web não edita, antes de tirar", async () => {
    const lido = await lidoDe(GARCOM.id);
    perfil.servicos = [{ ...garcom, inclui: "Avental e abridor" }, buffet];
    const resposta = await salvar(tirar(GARCOM.id, lido));
    expect(resposta).toMatchObject({ falha: "mudou", intencao: "tirar" });
    expect(enviados()).toEqual([]);
    const pagina = await desenharCom(resposta);
    for (const pedaco of ["Avental e abridor", textos.servicos.tirarMesmo, textos.ficar]) expect(pagina).toContain(pedaco);
  });

  it("serviço que saiu em outro aparelho: diz que saiu, e oferecer de novo é escolha", async () => {
    const lido = await lidoDe(GARCOM.id);
    perfil.servicos = [buffet];
    const resposta = await salvar(diaria(GARCOM.id, lido));
    expect(resposta).toMatchObject({ falha: "mudou", atual: null, lido: "novo" });
    const pagina = await desenharCom(resposta);
    for (const pedaco of [textos.servicos.saiu, textos.servicos.oferecerDeNovo, textos.servicos.ficarSem]) expect(pagina).toContain(pedaco);
    expect(enviados()).toEqual([]);
  });

  it("descrição não mexida volta idêntica, com as quebras e os espaços das pontas; mexida, sem as sobras", async () => {
    const original = "\n Jantar\r\npara 50 pessoas ";
    perfil.servicos = [{ ...buffet, descricao_pacote: original }];
    await salvar(pacote(await lidoDe(BUFFET.id), "950", "\r\n Jantar\r\npara 50 pessoas "));
    await salvar(pacote(await lidoDe(BUFFET.id), "950", " Jantar\r\npara 80 pessoas  "));
    expect(enviados().map(([, corpo]) => (corpo as { servicos: Array<{ descricao_pacote: string }> }).servicos[0]?.descricao_pacote)).toEqual([original, "Jantar\npara 80 pessoas"]);
    // Várias linhas, e a quebra do começo não se perde ao desenhar.
    expect(await desenharCom(undefined)).toMatch(/<textarea[^>]*name="pacote"[^>]*>\n\n Jantar/);
  });

  it("a descrição é contada como o banco conta: por caractere, e não por unidade do navegador", async () => {
    const lido = await lidoDe(BUFFET.id);
    expect(await salvar(pacote(lido, "950", "🎉".repeat(121)))).toMatchObject({ falha: "campo", campo: "pacote" });
    expect(await salvar(pacote(lido, "950", "🎉".repeat(120)))).toMatchObject({ status: 303 });
  });

  it.each<[string, (envio: Array<[string, string]>) => Array<[string, string]>]>([
    ["sem o campo do máximo", (envio) => envio.filter(([nome]) => nome !== "valor_max")],
    ["sem a unidade", (envio) => envio.filter(([nome]) => nome !== "unidade")],
    ["sem a intenção", (envio) => envio.filter(([nome]) => nome !== "intencao")],
    ["com duas intenções", (envio) => [...envio, ["intencao", "tirar"]]],
    ["com um campo repetido", (envio) => [...envio, ["valor", "10"]]],
  ])("envio incompleto, %s: nada vai", async (_caso, estragar) => {
    expect(await salvar(estragar(diaria(GARCOM.id, await lidoDe(GARCOM.id))))).toMatchObject({ falha: "incompleto" });
    expect(enviados()).toEqual([]);
  });

  it("muda um e devolve o outro como está, com o que a web não mostra", async () => {
    expect(await salvar(diaria(GARCOM.id, await lidoDe(GARCOM.id)))).toEqual({ redirect: `/perfil/servicos?salvo=salvar&funcao=${GARCOM.id}`, status: 303 });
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
    expect(await salvar(tirar(GARCOM.id, await lidoDe(GARCOM.id)))).toEqual({ redirect: `/perfil/servicos?salvo=tirar&funcao=${GARCOM.id}`, status: 303 });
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
    expect(await salvar(pacote(await lidoDe(BUFFET.id), "900", "Buffet completo"))).toMatchObject({ falha: "campo", campo: "pacoteRecusado" });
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

function desenhar(Tela: unknown, loaderData: unknown, actionData?: unknown): string {
  const roteador = createMemoryRouter([{ path: "/", element: createElement(Tela as never, { loaderData, actionData } as never) }]);
  return renderToStaticMarkup(createElement(RouterProvider, { router: roteador }));
}

describe("o que foi digitado em outro cartão", () => {
  afterEach(() => vi.unstubAllGlobals());

  it("salvar um serviço monta de novo só o cartão dele", async () => {
    const { janela, documento, corpo } = criarJanela("https://frilabr.com/app/perfil/servicos", () => {});
    Object.assign(documento, { oninput: null });
    vi.stubGlobal("window", janela);
    vi.stubGlobal("document", documento);
    vi.stubGlobal("HTMLIFrameElement", janela.HTMLIFrameElement);
    vi.stubGlobal("IS_REACT_ACT_ENVIRONMENT", true);
    const lida = await carregar<Record<string, unknown>>(lerServicosDaTela, "/perfil/servicos");
    function Tela() {
      return createElement(Servicos as never, { loaderData: useLoaderData(), actionData: useActionData() } as never);
    }
    const roteador = createMemoryRouter(
      [{ path: "/perfil/servicos", element: createElement(Tela), loader: ({ request }) => ({ ...lida, salvo: new URL(request.url).searchParams.get("salvo"), funcao: new URL(request.url).searchParams.get("funcao") }), action: () => redirect("/") }],
      { initialEntries: ["/perfil/servicos"] },
    );
    const { createRoot } = await import("react-dom/client");
    const raiz = createRoot(corpo as unknown as Element);
    await act(async () => raiz.render(createElement(RouterProvider, { router: roteador })));
    const formularios = () => corpo.todos("FORM");
    const [doGarcom, , doBuffet] = formularios();
    await act(async () => void (await roteador.navigate(`/perfil/servicos?salvo=salvar&funcao=${GARCOM.id}`)));
    const depois = formularios();
    expect([depois[0] === doGarcom, depois[2] === doBuffet]).toEqual([false, true]);
    await act(async () => raiz.unmount());
    roteador.dispose();
  });
});
