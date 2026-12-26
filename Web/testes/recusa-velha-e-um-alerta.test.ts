/**
 * O erro de formulário que não mente nem se repete: a recusa anterior não volta quando o envio se perde, só a caixa é
 * alerta quando há caixa, e a região enviada não some com a lista fora do ar. Dados sintéticos.
 */
import { readdirSync, readFileSync } from "node:fs";
import { act, createElement, Fragment, type ComponentType } from "react";
import { renderToStaticMarkup } from "react-dom/server";
import { createMemoryRouter, Outlet, RouterProvider, useActionData } from "react-router";
import { afterEach, describe, expect, it, vi } from "vitest";

import { ComCaixa, ErroDoCampo, ErroGeral } from "../app/componentes/erro-de-formulario";
import { focarNoPrimeiroErro } from "../app/componentes/foco-no-erro";
import { AvisoSemInternet, segurarQuedaDaRede } from "../app/pwa/sem-internet";
import CadastroDaCasa, { handle as doCadastroDaCasa } from "../app/rotas/contratante/cadastro-casa";
import * as publicarVaga from "../app/rotas/contratante/publicar-vaga";
import * as cadastroDoProfissional from "../app/rotas/profissional/cadastro";
import { VAZIO } from "../app/servidor/profissional/cadastro";
import { textos } from "../app/textos/pt-BR";
import { criarJanela, No } from "./dom-minimo";

vi.mock("../app/servidor/deste-ambiente", () => ({ apiDoUsuario: () => null }));
vi.mock("cloudflare:workers", () => ({ env: {} }));
const PublicarVaga = publicarVaga.default;
const CadastroDoProfissional = cadastroDoProfissional.default;

const t = textos.contratanteCadastro;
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

describe("a rede cai no envio seguinte a uma recusa", () => {
  it("cadastro da casa: a recusa anterior sai, e o que foi preenchido fica", async () => {
    const { raiz, corpo } = await navegador();
    const enviar = vi.fn<() => unknown>(() => {
      throw new TypeError("Failed to fetch");
    });
    enviar.mockImplementationOnce(() => recusada);
    const loaderData = { perfilProfissional: false, regioes: ["Plano Piloto"] };
    function Tela() {
      return createElement(CadastroDaCasa as unknown as ComponentType<Record<string, unknown>>, { loaderData, actionData: useActionData() });
    }
    const roteador = createMemoryRouter([
      {
        path: "/",
        middleware: [segurarQuedaDaRede as never],
        element: createElement(Fragment, null, createElement(AvisoSemInternet), createElement(Outlet)),
        children: [{ index: true, handle: doCadastroDaCasa, loader: () => null, action: () => enviar(), element: createElement(Tela) }],
      },
    ]);
    await act(async () => raiz.render(createElement(RouterProvider, { router: roteador })));
    desmontar = async () => {
      await act(async () => raiz.unmount());
      roteador.dispose();
    };
    const mandar = () =>
      act(async () => {
        await roteador.navigate("/?index", { formMethod: "post", formData: new FormData() });
        await vi.waitFor(() => expect(roteador.state.navigation.state).toBe("idle"));
      });
    await mandar();
    expect(corpo.textContent).toContain(t.naoCadastrada);
    await mandar();
    expect(corpo.textContent).toContain(textos.pwa.semInternet.rede_caiu);
    expect(corpo.textContent).not.toContain(t.naoCadastrada);
    expect(corpo.textContent).not.toContain(t.erros.documentoNaoAceito);
    expect(roteador.state.actionData?.["0-0"]).toEqual({ valores });
  });

  it("só o cadastro da casa tira a recusa: nas outras telas a queda devolve a resposta inteira, como antes", () => {
    const rotas = new URL("../app/rotas/", import.meta.url);
    const comLimpeza = readdirSync(rotas, { recursive: true, encoding: "utf8" }).filter((arquivo) => /\.tsx?$/.test(arquivo) && readFileSync(new URL(arquivo, rotas), "utf8").includes("semRecusa"));
    expect(comLimpeza).toEqual(["contratante/cadastro-casa.tsx"]);
  });
});

/** A tela de verdade, com o `handle` dela: o primeiro envio é recusado, e o seguinte cai. */
async function recusaEQueda(Tela: unknown, handle: unknown, loaderData: unknown, resposta: object) {
  const { raiz, corpo } = await navegador();
  const enviar = vi.fn<() => unknown>(() => {
    throw new TypeError("Failed to fetch");
  });
  enviar.mockImplementationOnce(() => resposta);
  function ComResposta() {
    return createElement(Tela as ComponentType<Record<string, unknown>>, { loaderData, actionData: useActionData() });
  }
  const roteador = createMemoryRouter([
    {
      path: "/",
      middleware: [segurarQuedaDaRede as never],
      errorElement: createElement("p", null, "A TELA CAIU"),
      element: createElement(Fragment, null, createElement(AvisoSemInternet), createElement(Outlet)),
      children: [{ index: true, handle, loader: () => null, action: () => enviar(), element: createElement(ComResposta) }],
    },
  ]);
  await act(async () => raiz.render(createElement(RouterProvider, { router: roteador })));
  desmontar = async () => {
    await act(async () => raiz.unmount());
    roteador.dispose();
  };
  const mandar = () =>
    act(async () => {
      await roteador.navigate("/?index", { formMethod: "post", formData: new FormData() });
      await vi.waitFor(() => expect(roteador.state.navigation.state).toBe("idle"));
    });
  const campo = (nome: string) => {
    const achado = corpo.todos("INPUT").find((el) => (el.getAttribute("name") ?? (el as unknown as { name?: string }).name) === nome);
    if (!achado) throw new Error(`sem o campo ${nome}`);
    return achado as No & { value: string };
  };
  return { corpo, mandar, campo, resposta: () => roteador.state.actionData?.["0-0"] };
}

describe("nas outras telas, recusa, correção e queda: nada some nem cai", () => {
  it("publicar vaga", async () => {
    const valoresDaVaga = { funcao_id: "f1", dia: "2027-01-10", inicio: "18:00", fim: "23:00", valor: "0", posicoes: "1", modo: "urgencia", responsavel_local: "Pessoa Sintética", traje: "", observacoes: "", inclui_refeicao: false, inclui_transporte: false, exige_material_proprio: false };
    const tv = textos.contratante.publicar;
    const recusa = { erros: { valor: tv.erros.valor }, valores: valoresDaVaga, chave: "chave-1" };
    const loaderData = { casa: { id: "c1", nome: "Bar Sintético", endereco: "Rua 1", regiao: "Plano Piloto" }, grupos: [{ categoria: "Salão", funcoes: [{ id: "f1", nome: "Garçom" }] }], funcoesIndisponiveis: false, chave: "chave-0", paraComparar: null, dataMinima: "2027-01-01", dataMaxima: "2027-03-01" };
    const tela = await recusaEQueda(PublicarVaga, (publicarVaga as { handle?: unknown }).handle, loaderData, recusa);
    await tela.mandar();
    const antes = tela.campo("valor");
    antes.value = "150";
    await tela.mandar();
    expect(tela.corpo.textContent).toContain(textos.pwa.semInternet.rede_caiu);
    expect(tela.corpo.textContent).not.toContain("A TELA CAIU");
    expect(tela.resposta()).toEqual(recusa);
    expect(tela.campo("valor")).toBe(antes);
    expect(antes.value).toBe("150");
  });

  it("cadastro do profissional, no passo dos horários: a grade não remonta", async () => {
    const tp = textos.profissionalCadastro;
    const garcom = "365ace5a-c202-4969-ad70-7f3f4dfa57a3";
    const recusa = { passo: "horarios", erro: tp.erros.horarioIgual, valores: { ...VAZIO, funcoes: [garcom], ponto_regiao: "3", janelas: ["1-08:00-12:00"], novo_horario: { dias: ["5"], inicio: "18:00", fim: "18:00" } } };
    const loaderData = { situacao: "pode_criar", funcoes: [{ categoria: "Salão", funcoes: [{ id: garcom, nome: "Garçom" }] }], regioes: [{ id: 3, nome: "Taguatinga", comCentro: true }] };
    const tela = await recusaEQueda(CadastroDoProfissional, (cadastroDoProfissional as { handle?: unknown }).handle, loaderData, recusa);
    await tela.mandar();
    const antes = tela.campo("fim");
    antes.value = "22:00";
    await tela.mandar();
    expect(tela.corpo.textContent).toContain(textos.pwa.semInternet.rede_caiu);
    expect(tela.corpo.textContent).not.toContain("A TELA CAIU");
    expect(tela.resposta()).toEqual(recusa);
    expect(tela.corpo.textContent).toContain("Segunda-feira: 08:00 até 12:00");
    expect(tela.campo("fim")).toBe(antes);
    expect(antes.value).toBe("22:00");
  });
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
