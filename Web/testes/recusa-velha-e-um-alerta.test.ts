/**
 * O erro de formulário que não mente nem se repete: a recusa anterior não volta quando o envio se perde, só a caixa é
 * alerta quando há caixa, e a região enviada não some com a lista fora do ar. Dados sintéticos.
 */
import { readFileSync } from "node:fs";
import { act, createElement, Fragment, type ComponentType } from "react";
import { renderToStaticMarkup } from "react-dom/server";
import { createMemoryRouter, Outlet, RouterProvider, useActionData } from "react-router";
import { afterEach, describe, expect, it, vi } from "vitest";

import { ComCaixa, ErroDoCampo, ErroGeral } from "../app/componentes/erro-de-formulario";
import { focarNoPrimeiroErro } from "../app/componentes/foco-no-erro";
import { semARecusa } from "../app/pwa/sem-recusa";
import { AvisoSemInternet, segurarQuedaDaRede } from "../app/pwa/sem-internet";
import CadastroDaCasa, { handle as doCadastroDaCasa } from "../app/rotas/contratante/cadastro-casa";
import { textos } from "../app/textos/pt-BR";
import { criarJanela, No } from "./dom-minimo";

vi.mock("../app/servidor/deste-ambiente", () => ({ apiDoUsuario: () => null }));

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

  it("a limpeza guarda o que não é recusa: valores, chave, passo, e na busca a lista", () => {
    expect(semARecusa({ erros: { geral: "x" }, valores, chave: "k" })).toEqual({ valores, chave: "k" });
    expect(semARecusa({ resultado: "indisponivel", campo: "apresentacao", valores: { a: 1 } })).toEqual({ valores: { a: 1 } });
    expect(semARecusa({ erro: "x", onde: "cancelar", motivo: "m" })).toEqual({ onde: "cancelar", motivo: "m" });
    // Sem mais nada, não há resposta: um objeto vazio faria a tela de preferências dizer "salvas".
    expect(semARecusa({ erro: "indisponivel" })).toBeUndefined();
    expect(semARecusa(undefined)).toBeUndefined();
    const lista = {
      estado: "ok",
      aviso: "x",
      errosDosTermos: { recado: true },
      cartoes: [
        { id: "a", situacao: { tipo: "falha", motivo: "indisponivel" } },
        { id: "b", situacao: { tipo: "vaga_aberta_sem_termos" } },
        { id: "c", situacao: { tipo: "enviada" } },
        { id: "d" },
      ],
    };
    expect(semARecusa(lista)).toEqual({ estado: "ok", errosDosTermos: {}, cartoes: [{ id: "a" }, { id: "b" }, { id: "c", situacao: { tipo: "enviada" } }, { id: "d" }] });
  });

  it.each([
    "cadastro", "convite", "suporte", "definir-senha",
    "conta/dados", "conta/documento", "conta/suspensa",
    "contratante/cadastro-casa", "contratante/publicar-vaga", "contratante/publicar-escala", "contratante/busca", "contratante/vaga", "contratante/chamadas", "contratante/equipe", "contratante/membros", "contratante/turno/detalhe",
    "profissional/perfil", "profissional/cadastro", "profissional/foto-de-perfil", "profissional/por-que-recebo-vagas", "profissional/preferencias",
  ])("a tela %s usa a limpeza", (rota) => {
    expect(readFileSync(new URL(`../app/rotas/${rota}.tsx`, import.meta.url), "utf8")).toContain("export const handle = { semRecusa: semARecusa };");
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
