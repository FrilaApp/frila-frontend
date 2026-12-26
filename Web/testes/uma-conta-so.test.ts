/**
 * Uma conta só para "é o mesmo pedido?": o aviso aparece se, e só se, há uma tentativa sem resposta diferente do que
 * seria enviado agora; a que ganhou resposta sai da lista. Dados sintéticos.
 */
import { act, createElement, type ComponentType } from "react";
import { renderToStaticMarkup } from "react-dom/server";
import { createMemoryRouter, RouterProvider } from "react-router";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";

import { identidadeDaChamada, identidadeDoSuporte, lerChamadaIncerta } from "../app/identidade-do-envio";
import * as busca from "../app/rotas/contratante/busca";
import * as telaDaEscala from "../app/rotas/contratante/publicar-escala";
import * as telaDaVaga from "../app/rotas/contratante/publicar-vaga";
import * as suporte from "../app/rotas/suporte";
import { ITEM_VAZIO } from "../app/servidor/contratante/escala";
import { envioEmDuvida } from "../app/textos/envio-em-duvida";
import { duvidaNaCasa } from "../app/textos/envio-em-duvida-casa";
import { duvidaNaConta } from "../app/textos/envio-em-duvida-pessoa";
import { duvidaAoPublicar } from "../app/textos/envio-em-duvida-publicar";
import { argumentos, CASA, CHAVE, GARCOM, ok, recusa, semResposta } from "./contratante-apoio";
import { No } from "./dom-minimo";
import { abrir, fecharTela } from "./queda-apoio";

const api = vi.hoisted(() => ({ GET: vi.fn(), POST: vi.fn() }));
vi.mock("../app/servidor/deste-ambiente", () => ({ apiDoUsuario: () => api, valorParaCompararLigado: () => false }));
vi.mock("cloudflare:workers", () => ({ env: {} }));

const MARIA = "5d1c2b3a-4e5f-4a6b-8c7d-9e0f1a2b3c4d";
const JOAO = "6e2d3c4b-5f6a-4b7c-9d8e-0f1a2b3c4d5e";
const CHAVE_MARIA = "7b84c3e2-8e3b-4f9e-a0e2-1a2b3c4d5e6f";
const CHAVE_JOAO = "8c95d4f3-9f4c-4a0f-b1f3-2b3c4d5e6f7a";
const casa = { id: CASA, nome: "Bar Sintético", endereco: "Rua 1", regiao: "Plano Piloto" };
const cadastro = { id: CASA, nome: "Bar Sintético", tipo: "food_service", endereco: "Rua Sintética, 1", regiao_administrativa: "Plano Piloto", ponto: { latitude: -15.7942, longitude: -47.8822 }, papel: "administrador" };
const vaga = { casa: CASA, chave: CHAVE, funcao_id: GARCOM, dia: "2026-11-23", inicio: "18:00", fim: "23:00", valor: "150", posicoes: "1", modo: "urgencia", responsavel_local: "Pessoa Sintética" };

beforeEach(() => {
  vi.useFakeTimers({ toFake: ["Date"] });
  vi.setSystemTime(new Date("2026-11-20T12:00:00.000Z"));
  api.GET.mockReset().mockResolvedValue(ok(cadastro));
  api.POST.mockReset();
});
afterEach(async () => {
  vi.useRealTimers();
  await fecharTela();
});

/** O `FormData` de um formulário do DOM mínimo: o que o navegador faria com `new FormData(form)`, nos `input`. */
class FormDoDom extends FormData {
  constructor(formulario?: unknown) {
    super();
    if (!(formulario instanceof No)) return;
    for (const no of formulario.todos("INPUT")) {
      const campo = no as No & { value?: string; checked?: boolean; name?: string; type?: string };
      const nome = no.getAttribute("name") ?? campo.name;
      const tipo = no.getAttribute("type") ?? campo.type;
      if (nome && !((tipo === "radio" || tipo === "checkbox") && !campo.checked)) this.append(nome, String(campo.value ?? ""));
    }
  }
}
const formData = (campos: Record<string, string>) => {
  const dados = new FormData();
  for (const [nome, valor] of Object.entries(campos)) dados.set(nome, valor);
  return dados;
};
function desenhar(tela: unknown, loaderData: unknown, actionData: unknown) {
  const elemento = createElement(tela as ComponentType<Record<string, unknown>>, { loaderData, actionData });
  const roteador = createMemoryRouter([{ path: "*", element: elemento }], { initialEntries: ["/tela?casa=c1"] });
  const pagina = renderToStaticMarkup(createElement(RouterProvider, { router: roteador }));
  roteador.dispose();
  return pagina;
}

describe("1: a dúvida é da intenção que caiu, não da resposta anterior", () => {
  const publicacao = { casa, grupos: [], funcoesIndisponiveis: false, chave: CHAVE, paraComparar: null, dataMinima: "2026-11-20", dataMaxima: "2027-02-01" };
  const adicionou = { erros: { evento: {}, itens: [{}, {}] }, valores: { nome: "", data: "", itens: [ITEM_VAZIO, ITEM_VAZIO] }, chave: CHAVE, versao: "v1" };

  it("escala: adicionar respondeu, a conexão cai ao remover, e ninguém manda conferir publicação", async () => {
    const tela = await abrir(telaDaEscala, publicacao, [adicionou]);
    await tela.mandar({ intencao: "adicionar" });
    await tela.mandar({ intencao: "remover:0" });
    expect(tela.texto()).not.toContain(duvidaAoPublicar.escala);
    expect(tela.texto()).not.toContain(envioEmDuvida.titulo);
  });

  it("busca: a conexão cai ao buscar de novo, e ninguém manda conferir chamada", async () => {
    const loaderData = { casa, grupos: [], regioes: [], vaga: null, avisoDaVaga: null, catalogoIndisponivel: false, paraComparar: null, dataMinima: "2026-11-20", dataMaxima: "2027-02-01" };
    const filtros = { casa: CASA, funcao_id: GARCOM, regiao_id: "", dia: "", inicio: "", fim: "" };
    const tela = await abrir(busca, loaderData, [{ estado: "erro", filtros, falha: "indisponivel" }]);
    await tela.mandar({ intencao: "buscar" });
    await tela.mandar({ intencao: "buscar" });
    expect(tela.texto()).not.toContain(duvidaNaCasa.busca);
  });
});

describe("2: a tentativa que ganhou resposta sai da lista", () => {
  const publicar = (campos: Record<string, string>) => telaDaVaga.action(argumentos("/painel/publicar", { ...vaga, ...campos })) as Promise<{ incertas?: string[] }>;

  it("vaga: A sem resposta, A de novo recusada com clareza, e a lista esvazia", async () => {
    api.POST.mockResolvedValue(semResposta(504));
    const primeira = await publicar({});
    expect(primeira.incertas).toHaveLength(1);
    api.POST.mockResolvedValue(recusa(422, "campo_invalido", "valor_centavos"));
    const segunda = await publicar({ incertas: JSON.stringify(primeira.incertas) });
    expect(segunda.incertas).toBeUndefined();
  });

  it("vaga: outra recusada com clareza não tira a que segue sem resposta", async () => {
    api.POST.mockResolvedValue(semResposta(504));
    const primeira = await publicar({});
    api.POST.mockResolvedValue(recusa(422, "campo_invalido", "valor_centavos"));
    const outra = await publicar({ incertas: JSON.stringify(primeira.incertas), valor: "200" });
    expect(outra.incertas).toEqual(primeira.incertas);
  });

  it("na tela, depois da resposta, mudar o formulário não acusa mais duplicação", async () => {
    const loaderData = { estado: "ok", turno: { id: "t1", funcao: "Garçom", outraParte: "Bar Sintético", horario: "domingo", local: "Rua 1" }, casa: null, chave: CHAVE };
    const incerta = identidadeDoSuporte("t1", formData({ categoria: "atraso" }));
    const tela = await abrir(suporte, loaderData, [
      { resultado: "indisponivel", chave: CHAVE, incertas: [incerta], duvida: true },
      { resultado: "limite", chave: CHAVE },
    ]);
    vi.stubGlobal("FormData", FormDoDom);
    await tela.mandar({ categoria: "atraso" });
    await tela.mandar({ categoria: "atraso" });
    const props = Object.entries(tela.todos("FORM")[0] as No).find(([nome]) => nome.startsWith("__reactProps"))?.[1] as { onChange: () => void };
    for (const no of tela.todos("INPUT")) if ((no as No & { value: string }).value === "endereco") Object.assign(no, { checked: true });
    await act(async () => props.onChange());
    expect(tela.texto()).not.toContain(duvidaNaConta.suporteMudou);
  });

  it("no suporte, o turno faz parte do pedido", () => {
    const campos = formData({ categoria: "atraso" });
    expect(identidadeDoSuporte("t1", campos)).not.toBe(identidadeDoSuporte("t2", campos));
  });
});

const cartao = (id: string, chave: string) => ({ id, nome: "Pessoa S.", servico: "Garçom", preco: "R$ 30,00 por hora", regioes: "Atende todo o DF", distancia: "Até 5 km da casa", reputacao: "Sem avaliações ainda", disponivel: false, chave });
const termos = { dia: "2026-12-12", inicio: "18:00", fim: "23:00", valor: "100", responsavel_local: "Gerente Sintético", total: "sim", recado: "" };
const chamar = (quem: string, extra: Record<string, string> = {}) => ({
  casa: CASA, funcao_id: GARCOM, regiao_id: "", intencao: `chamar:${quem}`, proximo_cursor: "",
  cartoes: JSON.stringify([cartao(MARIA, CHAVE_MARIA), cartao(JOAO, CHAVE_JOAO)]),
  ...termos, ...extra,
});
type Lista = { estado: string; incertas?: string[]; cartoes: { id: string; chave: string }[] };
const acaoDaBusca = (campos: Record<string, string>) => busca.action(argumentos("/casa/busca", campos)) as unknown as Promise<Lista>;
const chaveEnviada = () => api.POST.mock.lastCall?.[1].body.chave as string;

describe("3: o destinatário e o valor fazem parte do pedido, e a chave acompanha a tentativa", () => {
  const perfil = {
    id: MARIA, nome: "Maria S.", servico: { funcao: { id: GARCOM, nome: "Garçom", categoria: "Salão" }, unidade: "hora", valor_centavos: 3000, valor_max_centavos: null },
    regioes: [{ id: 1, numero: "I", nome: "Plano Piloto" }], atende_todo_df: false, distancia_faixa: "ate_5_km",
    reputacao: { positivas: 4, total: 5, taxa_comparecimento: 1, turnos_considerados: 5, turnos_realizados: 5 }, disponivel_no_horario: true,
  };
  const semRespostaPara = async (quem: string, extra: Record<string, string> = {}) => {
    api.POST.mockResolvedValue(semResposta(504));
    const volta = await acaoDaBusca(chamar(quem, extra));
    // Sem a entrada na lista, o resto do teste não provaria nada.
    expect(volta.incertas?.length).toBeGreaterThan(0);
    return { volta, chave: chaveEnviada() };
  };

  it("chamar outra pessoa nos mesmos termos é outro pedido, e a primeira continua em dúvida", async () => {
    const ana = await semRespostaPara(MARIA);
    api.POST.mockResolvedValue(ok({}));
    const bia = await acaoDaBusca(chamar(JOAO, { incertas: JSON.stringify(ana.volta.incertas) }));
    expect(chaveEnviada()).not.toBe(ana.chave);
    expect(bia.incertas).toEqual(ana.volta.incertas);
  });

  it("repetir com sucesso tira a chamada da lista", async () => {
    const ana = await semRespostaPara(MARIA);
    api.POST.mockResolvedValue(ok({}));
    const de_novo = await acaoDaBusca(chamar(MARIA, { incertas: JSON.stringify(ana.volta.incertas) }));
    expect(chaveEnviada()).toBe(ana.chave);
    expect(de_novo.incertas).toBeUndefined();
  });

  it("refazer a busca devolve ao cartão a chave da tentativa, e chamar de novo usa a mesma", async () => {
    const ana = await semRespostaPara(MARIA);
    api.POST.mockResolvedValue(ok({ itens: [perfil], proximo_cursor: null }));
    const refeita = await acaoDaBusca({ casa: CASA, funcao_id: GARCOM, regiao_id: "", intencao: "buscar", incertas: JSON.stringify(ana.volta.incertas) });
    expect(refeita.cartoes[0]?.chave).toBe(CHAVE_MARIA);
    expect(refeita.incertas).toEqual(ana.volta.incertas);
    api.POST.mockResolvedValue(semResposta(504));
    await acaoDaBusca(chamar(MARIA, { cartoes: JSON.stringify(refeita.cartoes), incertas: JSON.stringify(refeita.incertas) }));
    expect(chaveEnviada()).toBe(ana.chave);
  });

  it("100 e 100,0 são o mesmo pedido", async () => {
    const primeira = await semRespostaPara(MARIA);
    const segunda = await semRespostaPara(MARIA, { valor: "100,0", incertas: JSON.stringify(primeira.volta.incertas) });
    expect(segunda.chave).toBe(primeira.chave);
    expect(segunda.volta.incertas).toHaveLength(1);
    expect(identidadeDaChamada(formData({ ...termos, casa: CASA, valor: "100,0" }), MARIA, undefined)).toBe(identidadeDaChamada(formData({ ...termos, casa: CASA }), MARIA, undefined));
  });

  it("na tela: a dúvida sobre quem ficou sem resposta continua depois de outra chamada, e o aviso só vem ao mudar", async () => {
    const ana = await semRespostaPara(MARIA);
    const incertas = ana.volta.incertas as string[];
    expect(lerChamadaIncerta(incertas[0] as string)?.quem).toBe(MARIA);
    const loaderData = { casa, grupos: [], regioes: [], vaga: null, avisoDaVaga: null, catalogoIndisponivel: false, paraComparar: null, dataMinima: "2026-11-20", dataMaxima: "2027-02-01" };
    // Busca feita com horário: o dia e as horas da chamada vêm dele.
    const filtros = { funcao_id: GARCOM, regiao_id: "", dia: termos.dia, inicio: termos.inicio, fim: termos.fim };
    const naTela = { estado: "ok", filtros, cartoes: [cartao(MARIA, CHAVE_MARIA), cartao(JOAO, CHAVE_JOAO)], proximoCursor: null, termos: { ...termos, total: false, inclui_refeicao: false, inclui_transporte: false, exige_material_proprio: false }, errosDosTermos: {}, incertas };
    // Depois de chamar outra pessoa com sucesso: a caixa segue, e nada de aviso nos mesmos termos.
    const pagina = desenhar(busca.default, loaderData, naTela);
    expect(pagina).toContain(duvidaNaCasa.busca);
    expect(pagina).not.toContain(duvidaNaCasa.chamadaMudou);

    const tela = await abrir(busca, loaderData, [naTela]);
    vi.stubGlobal("FormData", FormDoDom);
    await tela.mandar({ intencao: "conferir" });
    const nomeDo = (no: No) => no.getAttribute("name") ?? (no as No & { name?: string }).name;
    const formulario = tela.todos("FORM").find((no) => no.todos("INPUT").some((filho) => nomeDo(filho) === "cartoes")) as No;
    const props = Object.entries(formulario).find(([nome]) => nome.startsWith("__reactProps"))?.[1] as { onChange: () => void };
    const valor = formulario.todos("INPUT").find((no) => nomeDo(no) === "valor") as No & { value: string };
    const digitar = async (novo: string) => {
      valor.value = novo;
      await act(async () => props.onChange());
    };
    await digitar("100,0");
    expect(tela.texto()).not.toContain(duvidaNaCasa.chamadaMudou);
    await digitar("200");
    expect(tela.texto()).toContain(duvidaNaCasa.chamadaMudou);
  });
});

it("4: a promessa de não abrir dois chamados vale só sem mudar nada", () => {
  expect(duvidaNaConta.suporte).toContain("sem mudar nada");
});
