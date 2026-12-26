/**
 * O erro de formulário que não mente nem se repete: a recusa anterior não volta a ser dita quando o envio se perde, só a
 * caixa é alerta quando há caixa, e a região enviada não some com a lista fora do ar. Dados sintéticos.
 */
import { act, createElement, Fragment, type ComponentType } from "react";
import { renderToStaticMarkup } from "react-dom/server";
import { createMemoryRouter, Outlet, RouterProvider, useActionData } from "react-router";
import { afterEach, describe, expect, it, vi } from "vitest";

import { ComCaixa, ErroDoCampo, ErroGeral } from "../app/componentes/erro-de-formulario";
import { focarNoPrimeiroErro } from "../app/componentes/foco-no-erro";
import { AvisoSemInternet, segurarQuedaDaRede } from "../app/pwa/sem-internet";
import * as cadastroDaCasa from "../app/rotas/contratante/cadastro-casa";
import * as publicarVaga from "../app/rotas/contratante/publicar-vaga";
import * as vagaDaCasa from "../app/rotas/contratante/vaga";
import * as cadastroDoProfissional from "../app/rotas/profissional/cadastro";
import { VAZIO } from "../app/servidor/profissional/cadastro";
import { envioEmDuvida } from "../app/textos/envio-em-duvida";
import { duvidaNaCasa } from "../app/textos/envio-em-duvida-casa";
import { duvidaAoPublicar } from "../app/textos/envio-em-duvida-publicar";
import { profissionalCadastro } from "../app/textos/profissional-cadastro";
import { contratanteCadastro } from "../app/textos/contratante-cadastro";
import { textos } from "../app/textos/pt-BR";
import { criarJanela, FormDoDom, No } from "./dom-minimo";

vi.mock("../app/servidor/deste-ambiente", () => ({ apiDoUsuario: () => null }));
vi.mock("cloudflare:workers", () => ({ env: {} }));
const CadastroDaCasa = cadastroDaCasa.default;
const PublicarVaga = publicarVaga.default;
const VagaDaCasa = vagaDaCasa.default;
const CadastroDoProfissional = cadastroDoProfissional.default;

const t = contratanteCadastro;
const valores = { nome: "Bar Sintético", documento: "12345678000190", tipo: "food_service", endereco: "Rua Sintética, 1", regiao_administrativa: "Plano Piloto", latitude: "-15.794229", longitude: "-47.882166" };
const recusada = { erros: { geral: t.erros.documentoNaoAceito, documento: t.erros.documentoNaoAceitoNoCampo }, valores, recusa: "com_suporte" };

let desmontar = async () => {};
afterEach(async () => {
  await desmontar();
  desmontar = async () => {};
  vi.unstubAllGlobals();
  vi.restoreAllMocks();
});

async function navegador() {
  const { janela, documento, corpo } = criarJanela("https://frilabr.com/app/casa/cadastro", () => {});
  vi.stubGlobal("window", janela);
  vi.stubGlobal("document", documento);
  vi.stubGlobal("IS_REACT_ACT_ENVIRONMENT", true);
  // Sem `oninput`, o React acha que o navegador não tem o evento `input`.
  Object.assign(documento, { oninput: null });
  vi.stubGlobal("HTMLIFrameElement", janela.HTMLIFrameElement);
  const { createRoot } = await import("react-dom/client");
  return { raiz: createRoot(corpo as unknown as Element), corpo };
}

function tela(actionData: unknown, regioes = ["Plano Piloto"]): string {
  const elemento = createElement(CadastroDaCasa as unknown as ComponentType<Record<string, unknown>>, { loaderData: { perfilProfissional: false, regioes }, actionData });
  const roteador = createMemoryRouter([{ path: "/", element: elemento }]);
  const html = renderToStaticMarkup(createElement(RouterProvider, { router: roteador }));
  roteador.dispose();
  return html;
}

/** A tela de verdade, com o `handle` dela: o primeiro envio é recusado, e o seguinte cai. */
/** `espera`: a ação leva uma volta do laço, e a tela desenha o envio no ar, como no navegador. */
async function recusaEQueda(Tela: unknown, handle: unknown, loaderData: unknown, resposta?: object, espera = false) {
  const { raiz, corpo } = await navegador();
  const enviar = vi.fn<() => unknown>(() => {
    throw new TypeError("Failed to fetch");
  });
  // Sem `resposta`, já o primeiro envio cai.
  if (resposta) enviar.mockImplementationOnce(() => resposta);
  function ComResposta() {
    return createElement(Tela as ComponentType<Record<string, unknown>>, { loaderData, actionData: useActionData() });
  }
  // Com `espera`, a ação fica presa até o teste soltar, sem relógio: a tela desenha o envio no ar.
  let presa: Promise<void> | undefined;
  const roteador = createMemoryRouter([
    {
      path: "/",
      middleware: [segurarQuedaDaRede as never],
      errorElement: createElement("p", null, "A TELA CAIU"),
      element: createElement(Fragment, null, createElement(AvisoSemInternet), createElement(Outlet)),
      children: [{ index: true, handle, loader: () => null, action: async () => (await presa, enviar()), element: createElement(ComResposta) }],
    },
  ]);
  await act(async () => raiz.render(createElement(RouterProvider, { router: roteador })));
  desmontar = async () => {
    await act(async () => raiz.unmount());
    roteador.dispose();
  };
  const mandar = async () => {
    if (!espera) {
      await act(async () => {
        await roteador.navigate("/?index", { formMethod: "post", formData: new FormData() });
        await vi.waitFor(() => expect(roteador.state.navigation.state).toBe("idle"));
      });
      return;
    }
    let fim: Promise<unknown> = Promise.resolve();
    let soltar = () => {};
    presa = new Promise<void>((ok) => (soltar = ok));
    await act(async () => {
      fim = roteador.navigate("/?index", { formMethod: "post", formData: new FormData() });
    });
    await act(async () => {
      soltar();
      await fim;
      await vi.waitFor(() => expect(roteador.state.navigation.state).toBe("idle"));
    });
  };
  const campo = (nome: string) => {
    const achado = corpo.todos("INPUT").find((el) => (el.getAttribute("name") ?? (el as unknown as { name?: string }).name) === nome);
    if (!achado) throw new Error(`sem o campo ${nome}`);
    return achado as No & { value: string };
  };
  return { corpo, mandar, campo, resposta: () => roteador.state.actionData?.["0-0"] };
}

/** A rede caiu, a tela continua de pé e a caixa diz onde conferir. */
function emDuvida(tela: { corpo: No }, onde: string) {
  expect(tela.corpo.textContent).toContain(textos.pwa.semInternet.rede_caiu);
  expect(tela.corpo.textContent).not.toContain("A TELA CAIU");
  expect(tela.corpo.textContent).toContain(envioEmDuvida.titulo);
  expect(tela.corpo.textContent).toContain(onde);
}

describe("recusa, correção e queda: a recusa não se repete, e nada some nem cai", () => {
  it("cadastro da casa", async () => {
    const tela = await recusaEQueda(CadastroDaCasa, cadastroDaCasa.handle, { perfilProfissional: false, regioes: ["Plano Piloto"] }, recusada);
    await tela.mandar();
    expect(tela.corpo.textContent).toContain(t.naoCadastrada);
    const antes = tela.campo("nome");
    antes.value = "Bar Corrigido";
    await tela.mandar();
    emDuvida(tela, duvidaNaCasa.cadastro);
    expect(tela.corpo.textContent).not.toContain(t.naoCadastrada);
    expect(tela.corpo.textContent).not.toContain(t.erros.documentoNaoAceito);
    expect(tela.resposta()).toEqual({ ...recusada, duvida: true });
    expect(tela.campo("nome")).toBe(antes);
    expect(antes.value).toBe("Bar Corrigido");
  });

  it("cadastro da casa, já no primeiro envio: a caixa leva ao Painel, e o que foi preenchido fica", async () => {
    const tela = await recusaEQueda(CadastroDaCasa, cadastroDaCasa.handle, { perfilProfissional: false, regioes: ["Plano Piloto"] });
    const antes = tela.campo("nome");
    antes.value = "Bar Escrito";
    await tela.mandar();
    emDuvida(tela, duvidaNaCasa.cadastro);
    expect(tela.corpo.todos("A").find((el) => el.textContent === envioEmDuvida.painel)?.getAttribute("href")).toBe("/painel");
    expect(tela.resposta()).toEqual({ duvida: true });
    expect(tela.campo("nome")).toBe(antes);
    expect(antes.value).toBe("Bar Escrito");
  });

  it("publicar vaga", async () => {
    const valoresDaVaga = { funcao_id: "f1", dia: "2027-01-10", inicio: "18:00", fim: "23:00", valor: "0", posicoes: "1", modo: "urgencia", responsavel_local: "Pessoa Sintética", traje: "", observacoes: "", inclui_refeicao: false, inclui_transporte: false, exige_material_proprio: false };
    const tv = textos.contratante.publicar;
    const recusa = { erros: { valor: tv.erros.valor }, valores: valoresDaVaga, chave: "chave-1" };
    const loaderData = { casa: { id: "c1", nome: "Bar Sintético", endereco: "Rua 1", regiao: "Plano Piloto" }, grupos: [{ categoria: "Salão", funcoes: [{ id: "f1", nome: "Garçom" }] }], funcoesIndisponiveis: false, chave: "chave-0", paraComparar: null, dataMinima: "2027-01-01", dataMaxima: "2027-03-01" };
    const tela = await recusaEQueda(PublicarVaga, (publicarVaga as { handle?: unknown }).handle, loaderData, recusa);
    // A queda na hora também fica registrada, e a tela passa a comparar o formulário com o que caiu.
    vi.stubGlobal("FormData", FormDoDom);
    await tela.mandar();
    const antes = tela.campo("valor");
    antes.value = "150";
    await tela.mandar();
    emDuvida(tela, duvidaAoPublicar.vaga);
    expect(tela.corpo.textContent).not.toContain(tv.erros.valor);
    expect(tela.resposta()).toEqual({ ...recusa, duvida: true });
    expect(tela.campo("valor")).toBe(antes);
    expect(antes.value).toBe("150");
  });

  it("cadastro do profissional, no passo dos horários: a grade não remonta", async () => {
    const tp = profissionalCadastro;
    const garcom = "365ace5a-c202-4969-ad70-7f3f4dfa57a3";
    const recusa = { passo: "horarios", erro: tp.erros.horarioIgual, valores: { ...VAZIO, funcoes: [garcom], ponto_regiao: "3", janelas: ["1-08:00-12:00"], novo_horario: { dias: ["5"], inicio: "18:00", fim: "18:00" } } };
    const loaderData = { situacao: "pode_criar", funcoes: [{ categoria: "Salão", funcoes: [{ id: garcom, nome: "Garçom" }] }], regioes: [{ id: 3, nome: "Taguatinga", comCentro: true }] };
    const tela = await recusaEQueda(CadastroDoProfissional, (cadastroDoProfissional as { handle?: unknown }).handle, loaderData, recusa, true);
    await tela.mandar();
    const antes = tela.campo("fim");
    antes.value = "22:00";
    await tela.mandar();
    // Passo que não grava: a faixa diz que o envio não chegou, sem caixa, e a recusa de antes não se repete.
    expect(tela.corpo.textContent).toContain(textos.pwa.semInternet.rede_caiu);
    expect(tela.corpo.textContent).not.toContain(envioEmDuvida.titulo);
    expect(tela.corpo.textContent).not.toContain(tp.erros.horarioIgual);
    expect(tela.resposta()).toEqual({ ...recusa, duvida: true, semCaixa: true });
    expect(tela.corpo.textContent).toContain("Segunda-feira: 08:00 até 12:00");
    expect(tela.campo("fim")).toBe(antes);
    expect(antes.value).toBe("22:00");
  });
});

it.each(["repetir", "restantes", "publicar"])("republicar recusado (%s): o foco vai à recusa", async (onde) => {
  const focados: string[] = [];
  vi.spyOn(No.prototype, "focus").mockImplementation(function (this: No) {
    focados.push(this.textContent);
  });
  const vaga = { id: "v1", funcao: "Garçom", dia: "domingo", horario: "18:00 às 23:00", valor: "R$ 150,00", soPorChamada: onde === "publicar", rotulo: "publicada", modo: "urgencia", local: "Rua 1", regiao: "Plano Piloto", naoOferecida: false, ocupadas: 0, posicoes: 1, buscaEncerrada: false, estado: "publicada", oculta: false, alertaVagaVazia: false, lista: [], saida: null, republicavelEmUrgencia: onde === "restantes" ? 1 : 0 };
  const porChamada = onde === "publicar" ? { podePublicar: true, podeChamar: false } : null;
  const loaderData = { estado: "ok", casaId: "c1", vaga, porChamada, candidatos: null, candidatosIndisponiveis: false, escolhido: false, turnoEscolhido: null, cancelada: false, podeCancelar: false, podeParar: false, chaves: { repetir: "r0", restantes: "s0", publicar: "p0" }, dataMinima: "2027-01-01", dataMaxima: "2027-03-01" };
  const tela = await recusaEQueda(VagaDaCasa, undefined, loaderData, { erro: "Recusa sintética.", onde });
  await tela.mandar();
  expect(focados.at(-1)).toContain("Recusa sintética.");
});

describe("um alerta só por recusa", () => {
  it("com a caixa, o texto do campo não é um segundo alerta e continua ligado ao campo", () => {
    const html = tela(recusada);
    expect(html.match(/role="alert"/g)).toHaveLength(1);
    expect(html).toMatch(/<p id="erro-documento" data-erro="campo" class="erro-campo"/);
    expect(html).toMatch(/<input(?=[^>]*name="documento")[^>]*aria-describedby="erro-documento ajuda-documento"/);
  });

  it("o erro do ponto também se liga ao grupo dele", () => {
    const html = tela({ erros: { geral: t.erros.temErro, ponto: t.erros.sem_ponto }, valores: { ...valores, latitude: "", longitude: "" } });
    expect(html.match(/role="alert"/g)).toHaveLength(1);
    expect(html).toMatch(/<fieldset[^>]*aria-describedby="erro-ponto ajuda-ponto"/);
    expect(html).toMatch(/<p id="erro-ponto" data-erro="campo" class="erro-campo"/);
  });

  it("sem caixa, o erro do campo continua avisando", () => {
    expect(renderToStaticMarkup(createElement(ErroDoCampo, { id: "erro-x" }, "Falta."))).toContain('role="alert"');
  });

  it("o foco ainda acha o erro de um campo que não se marca (uma escolha), antes da caixa", async () => {
    const { raiz, corpo } = await navegador();
    const focados: string[] = [];
    vi.spyOn(No.prototype, "focus").mockImplementation(function (this: No) {
      focados.push(this.getAttribute("id") ?? "");
    });
    await act(async () =>
      raiz.render(
        createElement("form", null, createElement(ErroGeral, { id: "erro-geral" }, "Confira."), createElement(ComCaixa, { value: true }, createElement(ErroDoCampo, { id: "erro-modo" }, "Escolha."))),
      ),
    );
    desmontar = async () => act(async () => raiz.unmount());
    focarNoPrimeiroErro(corpo as unknown as { querySelector: No["querySelector"] } as never);
    expect(focados).toEqual(["erro-modo"]);
  });
});

it("a lista de regiões fora do ar, no envio e na releitura, não apaga a região enviada", () => {
  const html = tela({ erros: { geral: t.erros.indisponivel }, valores }, []);
  expect(html).toMatch(/<select name="regiao_administrativa"[^>]*>.*<option value="Plano Piloto" selected="">Plano Piloto<\/option><\/select>/);
});
