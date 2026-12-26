/**
 * O servidor devolve o que já gravou a quem repete a chave. Por isso a chave que vai acompanha o conteúdo, e, depois de
 * um envio sem resposta, mudar o formulário é publicar outra coisa: a tela avisa antes, e o sucesso repete que vale
 * conferir a primeira. Dados sintéticos.
 */
import { createElement, type ComponentType } from "react";
import { act } from "react";
import { renderToStaticMarkup } from "react-dom/server";
import { createMemoryRouter, RouterProvider } from "react-router";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";

import Painel from "../app/rotas/contratante/painel";
import * as telaDaEscala from "../app/rotas/contratante/publicar-escala";
import * as telaDaVaga from "../app/rotas/contratante/publicar-vaga";
import * as suporte from "../app/rotas/suporte";
import { identidadeDaVaga } from "../app/identidade-do-envio";
import { envioEmDuvida } from "../app/textos/envio-em-duvida";
import { duvidaNaConta } from "../app/textos/envio-em-duvida-pessoa";
import { duvidaAoPublicar as t } from "../app/textos/envio-em-duvida-publicar";
import { argumentos, CASA, CHAVE, GARCOM, ok, redirecionamento, semResposta } from "./contratante-apoio";
import { No } from "./dom-minimo";
import { abrir, fecharTela } from "./queda-apoio";

const PublicarEscala = telaDaEscala.default;
const publicar = telaDaVaga.action;
const api = vi.hoisted(() => ({ GET: vi.fn(), POST: vi.fn() }));
vi.mock("../app/servidor/deste-ambiente", () => ({ apiDoUsuario: () => api, valorParaCompararLigado: () => false }));
vi.mock("cloudflare:workers", () => ({ env: {} }));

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

describe("publicar a vaga depois de um envio sem resposta", () => {
  const enviar = (campos: Record<string, string>) => publicar(argumentos("/painel/publicar", { ...vaga, ...campos }));
  const chaveEnviada = () => api.POST.mock.lastCall?.[1].body.chave as string;

  /** Um envio que fica sem resposta. Devolve a chave que foi e o que o formulário passa a carregar. */
  async function semConfirmar(campos: Record<string, string> = {}) {
    api.POST.mockResolvedValue(semResposta(504));
    const resposta = await enviar(campos);
    expect(resposta).toMatchObject({ duvida: true, chave: CHAVE });
    return { chave: chaveEnviada(), incertas: JSON.stringify(resposta.incertas) };
  }

  it("igual: a mesma chave, sem duplicar e sem mandar conferir", async () => {
    const primeira = await semConfirmar();
    api.POST.mockResolvedValue(ok({ vaga_id: "v1", posicoes: ["p1"] }));
    const destino = await redirecionamento(enviar({ incertas: primeira.incertas, valor: "150,00" }));
    expect(chaveEnviada()).toBe(primeira.chave);
    expect(destino).toBe(`/painel?casa=${CASA}&publicada=1`);
  });

  it("mudou o que o servidor grava: chave nova, e o Painel repete que vale conferir a primeira", async () => {
    const primeira = await semConfirmar();
    api.POST.mockResolvedValue(ok({ vaga_id: "v2", posicoes: ["p1"] }));
    const destino = await redirecionamento(enviar({ incertas: primeira.incertas, valor: "200" }));
    expect(chaveEnviada()).not.toBe(primeira.chave);
    expect(destino).toBe(`/painel?casa=${CASA}&publicada=1&conferir=1`);
  });

  it("recusa com código não conta como envio sem resposta", async () => {
    api.POST.mockResolvedValue({ error: { code: "codigo_novo" }, response: new Response(null, { status: 422 }) });
    expect(await enviar({})).not.toHaveProperty("incertas");
  });
});

it("a identidade ignora os campos de controle e o jeito de digitar o valor, e pega o resto", () => {
  const identidade = (campos: Record<string, string>) => {
    const formulario = new FormData();
    for (const [nome, valor] of Object.entries(campos)) formulario.set(nome, valor);
    return identidadeDaVaga(formulario);
  };
  const base = { casa: CASA, valor: "1200", observacoes: "Linha um\nLinha dois" };
  expect(identidade({ casa: CASA, valor: "R$ 1.200,00", observacoes: "Linha um\r\nLinha dois ", chave: "x", versao: "y", intencao: "publicar", incertas: "[]" })).toBe(identidade(base));
  expect(identidade({ ...base, valor: "1200,0" })).toBe(identidade(base));
  expect(identidade({ ...base, valor: "1200,50" })).not.toBe(identidade(base));
  expect(identidade({ ...base, traje: "Preto" })).not.toBe(identidade(base));
  expect(identidade({ ...base, casa: "outra" })).not.toBe(identidade(base));
});

function html(Tela: unknown, loaderData: unknown, actionData?: unknown) {
  const elemento = createElement(Tela as ComponentType<Record<string, unknown>>, { loaderData, actionData });
  const roteador = createMemoryRouter([{ path: "*", element: elemento }], { initialEntries: ["/tela?casa=c1"] });
  const pagina = renderToStaticMarkup(createElement(RouterProvider, { router: roteador }));
  roteador.dispose();
  return pagina;
}

it("as telas de sucesso repetem em uma linha que vale conferir a primeira", () => {
  const painel = { estado: "ok", casa: { id: CASA, nome: "Bar Sintético" }, outrasCasas: [], grupos: [], porChamada: {}, checkinsPendentes: 0, publicada: true, abertas: "", profissionaisLigado: false };
  expect(html(Painel, { ...painel, conferir: true })).toContain(t.confiraVaga);
  expect(html(Painel, { ...painel, conferir: false })).not.toContain(t.confiraVaga);
  const escala = { casa: { id: CASA, nome: "Bar Sintético", endereco: "Rua 1", regiao: "Plano Piloto" }, grupos: [] };
  expect(html(PublicarEscala, escala, { publicada: 2, casaId: CASA, conferir: true })).toContain(t.confiraEscala);
  expect(html(PublicarEscala, escala, { publicada: 2, casaId: CASA })).not.toContain(t.confiraEscala);
});

/** O `FormData` de um formulário do DOM mínimo: o que o navegador faria com `new FormData(form)`. */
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

it("no suporte, mudar o assunto depois da dúvida avisa antes de enviar", async () => {
  const loaderData = { estado: "ok", turno: { id: "t1", funcao: "Garçom", outraParte: "Bar Sintético", horario: "domingo", local: "Rua 1" }, casa: null, chave: CHAVE };
  const incertas = [JSON.stringify(["suporte", "t1", "atraso"])];
  const tela = await abrir(suporte, loaderData, [{ resultado: "indisponivel", chave: CHAVE, incertas, duvida: true }]);
  vi.stubGlobal("FormData", FormDoDom);
  // O envio leva o que a pessoa escolheu, como no navegador.
  await tela.mandar({ categoria: "atraso" });
  const radio = (valor: string) => tela.todos("INPUT").find((no) => (no as No & { value: string }).value === valor) as No & { checked: boolean };
  const formulario = tela.todos("FORM")[0] as No;
  const props = Object.entries(formulario).find(([nome]) => nome.startsWith("__reactProps"))?.[1] as { onChange: () => void };
  const escolher = async (valor: string) => {
    for (const no of tela.todos("INPUT")) if ((no as No & { value: string }).value !== CHAVE) Object.assign(no, { checked: false });
    radio(valor).checked = true;
    await act(async () => props.onChange());
  };
  await escolher("atraso");
  expect(tela.texto()).not.toContain(duvidaNaConta.suporteMudou);
  await escolher("endereco");
  expect(tela.texto()).toContain(duvidaNaConta.suporteMudou);
  await escolher("atraso");
  expect(tela.texto()).not.toContain(duvidaNaConta.suporteMudou);
});

// A conexão que cai no primeiro envio também deixa dúvida: sem isso não havia caixa, nem aviso antes de enviar outra coisa.
describe("o primeiro envio que cai", () => {
  const casa = { id: CASA, nome: "Bar Sintético", endereco: "Rua 1", regiao: "Plano Piloto" };
  const publicacao = { casa, grupos: [], funcoesIndisponiveis: false, chave: CHAVE, paraComparar: null, dataMinima: "2026-11-20", dataMaxima: "2027-02-01" };

  it.each([
    ["publicar a vaga", telaDaVaga, {} as Record<string, string>, t.vaga],
    ["publicar a escala", telaDaEscala, { intencao: "publicar" } as Record<string, string>, t.escala],
  ])("%s: mostra a caixa de onde conferir", async (_caso, modulo, campos, frase) => {
    const tela = await abrir(modulo, publicacao);
    vi.stubGlobal("FormData", FormDoDom);
    await tela.mandar(campos);
    expect(tela.texto()).toContain(envioEmDuvida.titulo);
    expect(tela.texto()).toContain(frase);
  });

  it.each(["adicionar", "remover:0"])("na escala, %s não grava nada, e a queda não manda conferir o Painel", async (intencao) => {
    const tela = await abrir(telaDaEscala, publicacao);
    vi.stubGlobal("FormData", FormDoDom);
    await tela.mandar({ intencao });
    expect(tela.texto()).not.toContain(t.escala);
  });

  it("no suporte, mostra a caixa e avisa antes de enviar outro assunto", async () => {
    const loaderData = { estado: "ok", turno: { id: "t1", funcao: "Garçom", outraParte: "Bar Sintético", horario: "domingo", local: "Rua 1" }, casa: null, chave: CHAVE };
    const tela = await abrir(suporte, loaderData);
    vi.stubGlobal("FormData", FormDoDom);
    await tela.mandar();
    expect(tela.texto()).toContain(duvidaNaConta.suporte);
    const props = Object.entries(tela.todos("FORM")[0] as No).find(([nome]) => nome.startsWith("__reactProps"))?.[1] as { onChange: () => void };
    for (const no of tela.todos("INPUT")) if ((no as No & { value: string }).value === "endereco") Object.assign(no, { checked: true });
    await act(async () => props.onChange());
    expect(tela.texto()).toContain(duvidaNaConta.suporteMudou);
  });
});
