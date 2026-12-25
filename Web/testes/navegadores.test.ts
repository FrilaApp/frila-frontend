/**
 * Defeitos que só a web tem, achados na passagem por Chrome, Edge e Safari: o botão que parecia não responder (o aviso
 * ficava fora da tela), o código colado com espaço e a lista de escolha baixinha no Safari do Mac. Dados sintéticos.
 */
import { readFileSync } from "node:fs";
import { act, createElement, type ComponentType } from "react";
import { renderToStaticMarkup } from "react-dom/server";
import { createMemoryRouter, RouterContextProvider, RouterProvider, useActionData, useLoaderData } from "react-router";
import { afterEach, describe, expect, it, vi } from "vitest";

import { contextoDaSessao } from "../app/contexto";
import Cadastro from "../app/rotas/cadastro";
import BuscaDaCasa from "../app/rotas/contratante/busca";
import CadastroDaCasa from "../app/rotas/contratante/cadastro-casa";
import PublicarEscala from "../app/rotas/contratante/publicar-escala";
import PublicarVaga from "../app/rotas/contratante/publicar-vaga";
import { digitoSobrando } from "../app/rotas/passo-codigo-otp";
import DetalheDoTurno, { action as agirNoTurno } from "../app/rotas/profissional/turno";
import { criarJanela, No } from "./dom-minimo";

const { apiFalsa } = vi.hoisted(() => ({ apiFalsa: { POST: vi.fn() } }));
vi.mock("cloudflare:workers", () => ({ env: {} }));
vi.mock("../app/servidor/deste-ambiente", async (original) => ({
  ...(await original<typeof import("../app/servidor/deste-ambiente")>()),
  apiDoUsuario: () => apiFalsa,
}));
vi.mock("../app/servidor/eventos", () => ({ registrarEvento: vi.fn() }));

const CASA = { id: "11111111-1111-4111-8111-111111111111", nome: "Bar Teste", endereco: "Rua 1", regiao: "Plano Piloto" };

describe("envio recusado leva ao primeiro erro", () => {
  let desmontar = async () => {};
  afterEach(async () => {
    await desmontar();
    vi.unstubAllGlobals();
    vi.restoreAllMocks();
  });

  /** Monta a tela, envia o formulário com a resposta dada e devolve quem recebeu o foco e a rolagem. */
  async function enviar(tela: unknown, loaderData: unknown, resposta: unknown) {
    const { janela, documento, corpo } = criarJanela("https://frilabr.com/app/tela", () => {});
    vi.stubGlobal("window", janela);
    vi.stubGlobal("document", documento);
    vi.stubGlobal("IS_REACT_ACT_ENVIRONMENT", true);
    const focados: No[] = [];
    const rolados: No[] = [];
    vi.spyOn(No.prototype, "focus").mockImplementation(function (this: No) {
      focados.push(this);
    });
    Object.assign(No.prototype, {
      scrollIntoView(this: No) {
        rolados.push(this);
      },
    });
    const { createRoot } = await import("react-dom/client");
    const roteador = createMemoryRouter(
      [
        {
          id: "tela",
          path: "/tela",
          loader: () => loaderData,
          action: () => resposta,
          Component: () => createElement(tela as ComponentType<never>, { loaderData: useLoaderData(), actionData: useActionData() } as never),
        },
      ],
      { initialEntries: ["/tela"], hydrationData: { loaderData: { tela: loaderData } } },
    );
    const raiz = createRoot(corpo as unknown as Element);
    await act(async () => raiz.render(createElement(RouterProvider, { router: roteador })));
    desmontar = async () => {
      await act(async () => raiz.unmount());
      roteador.dispose();
    };
    expect(focados).toEqual([]);
    await act(async () => roteador.navigate("/tela", { formMethod: "post", formData: new FormData() }));
    expect(rolados).toEqual(focados);
    // O React grava o `name` do <input> como propriedade, e o dos outros campos como atributo.
    return focados.map((no) => (no as No & { name?: string }).name ?? no.getAttribute("name") ?? no.getAttribute("id"));
  }

  const vaga = { funcao_id: "", dia: "", inicio: "", fim: "", valor: "", posicoes: "1", modo: "urgencia", responsavel_local: "", traje: "", observacoes: "" };
  const daVaga = { casa: CASA, grupos: [], funcoesIndisponiveis: false, chave: "c" };

  it("publicar vaga: vai à função, o primeiro campo que falta, e não ao valor", async () => {
    const erros = { valor: "Informe um valor", funcao_id: "Escolha uma função" };
    expect(await enviar(PublicarVaga, daVaga, { erros, valores: vaga, chave: "c" })).toEqual(["funcao_id"]);
  });

  it("publicar vaga: a escolha sem resposta, que só tem aviso, não é pulada pelo campo que vem depois dela", async () => {
    const erros = { modo: "Escolha como preencher", responsavel_local: "Diga quem recebe" };
    expect(await enviar(PublicarVaga, daVaga, { erros, valores: vaga, chave: "c" })).toEqual(["erro-modo"]);
    await desmontar();
    vi.restoreAllMocks();
    expect(await enviar(PublicarVaga, daVaga, { erros: { ...erros, valor: "Informe um valor" }, valores: vaga, chave: "c" })).toEqual(["valor"]);
    await desmontar();
    vi.restoreAllMocks();
    // O aviso geral fica no alto, mas é o último a receber o foco.
    expect(await enviar(PublicarVaga, daVaga, { erros: { ...erros, geral: "Sem servidor" }, valores: vaga, chave: "c" })).toEqual(["erro-modo"]);
  });

  it("publicar vaga: recusa sem campo marcado vai ao aviso", async () => {
    expect(await enviar(PublicarVaga, daVaga, { erros: { geral: "Sem servidor" }, valores: vaga, chave: "c" })).toEqual(["erro-geral"]);
  });

  it("publicar vaga: erro do modo (sem campo marcado) vai ao aviso dele, não ao geral", async () => {
    const erros = { geral: "Confira", modo: "Seleção precisa de antecedência" };
    expect(await enviar(PublicarVaga, daVaga, { erros, valores: vaga, chave: "c" })).toEqual(["erro-modo"]);
  });

  it("escala: o formulário é refeito a cada resposta e o foco vai ao novo", async () => {
    const resposta = { erros: { evento: { nome: "Dê um nome" }, itens: [{}] }, valores: { nome: "", data: "", itens: [vaga] }, chave: "c", versao: "2" };
    expect(await enviar(PublicarEscala, daVaga, resposta)).toEqual(["nome"]);
  });

  it("escala: acrescentar uma vaga, sem erro, não mexe no foco", async () => {
    const resposta = { erros: { evento: {}, itens: [{}, {}] }, valores: { nome: "", data: "", itens: [vaga, vaga] }, chave: "c", versao: "2" };
    expect(await enviar(PublicarEscala, daVaga, resposta)).toEqual([]);
  });

  it("cadastro da casa e da pessoa", async () => {
    const valores = { nome: "", documento: "", tipo: "", endereco: "", regiao_administrativa: "", latitude: "", longitude: "" };
    expect(await enviar(CadastroDaCasa, { perfilProfissional: false, regioes: ["Gama"] }, { erros: { geral: "Confira", documento: "CNPJ" }, valores })).toEqual(["documento"]);
    await desmontar();
    const conta = { documentoLigado: false, email: "a@exemplo.com", indisponivel: false, termosVersao: "1" };
    expect(await enviar(Cadastro, conta, { erros: { nascimento: "Informe" }, valores: { perfil: "", nome: "", nascimento: "" } })).toEqual(["nascimento"]);
  });

  it("chamar da busca sem os termos: vai ao termo que falta; busca que deu certo não mexe no foco", async () => {
    const filtros = { funcao_id: "", regiao_id: "", dia: "", inicio: "", fim: "" };
    const termos = { dia: "", inicio: "", fim: "", valor: "", total: false, responsavel_local: "", inclui_refeicao: false, inclui_transporte: false, exige_material_proprio: false, recado: "" };
    const cartao = { id: CASA.id, chave: CASA.id, nome: "Ana T.", servico: "garçom", preco: "R$ 1", disponivel: false, distancia: "", regioes: "", reputacao: "" };
    const lista = { estado: "ok", filtros, cartoes: [cartao], proximoCursor: null, termos, errosDosTermos: {} };
    const dados = { casa: CASA, grupos: [], regioes: [], catalogoIndisponivel: false };
    expect(await enviar(BuscaDaCasa, dados, lista)).toEqual([]);
    await desmontar();
    expect(await enviar(BuscaDaCasa, dados, { ...lista, errosDosTermos: { valor: true } })).toEqual(["valor"]);
  });
});

describe("código do turno colado", () => {
  const TURNO = "9a8b7c6d-5e4f-4a3b-8c2d-1e0f0b8a7c6d";
  const turno = { id: TURNO, precisaDoCodigo: true, ponto: null, respostaDada: null };

  it("o campo não corta o texto colado antes da limpeza", () => {
    const tela = createElement(DetalheDoTurno as unknown as ComponentType<never>, { loaderData: { estado: "ok", turno } } as never);
    const roteador = createMemoryRouter([{ path: "/", element: tela }]);
    const campo = /<input id="codigo"[^>]*>/.exec(renderToStaticMarkup(createElement(RouterProvider, { router: roteador })))?.[0] ?? "";
    roteador.dispose();
    expect(campo).not.toMatch(/maxlength/i);
    const formato = new RegExp(`^(?:${/pattern="([^"]*)"/.exec(campo)?.[1]})$`, "v");
    for (const colado of ["482913", "482 913", " 482913", "482-913"]) expect(formato.test(colado)).toBe(true);
    for (const torto of ["48291", "4829137", ""]) expect(formato.test(torto)).toBe(false);
  });

  it.each(["482 913", " 482913\n", "482-913"])("sem JavaScript, o servidor também limpa %j", async (colado) => {
    apiFalsa.POST.mockResolvedValue({ data: { verificacao: "verificado" }, response: new Response() });
    const corpo = new FormData();
    for (const [nome, valor] of Object.entries({ intencao: "validar", turno_id: TURNO, codigo: colado })) corpo.set(nome, valor);
    const context = new RouterContextProvider();
    context.set(contextoDaSessao, { acesso: "token", email: "a@exemplo.com" } as never);
    await agirNoTurno({ context, request: new Request("https://frilabr.com/app/turnos/x", { method: "POST", body: corpo }), params: {} } as never);
    expect(apiFalsa.POST.mock.lastCall?.[1].body.codigo).toBe("482913");
  });
});

it("a lista de escolha tem altura própria: o Safari do Mac ignora min-height nela", () => {
  const ler = (arquivo: string) => readFileSync(new URL(`../app/${arquivo}`, import.meta.url), "utf8");
  expect(ler("navegadores.css")).toMatch(/select\s*\{[^}]*\bheight:\s*3rem/);
  expect(ler("root.tsx")).toContain('import "./navegadores.css"');
});

it("código do turno: com os 6 números, mais um dígito no meio não empurra o último para fora", () => {
  const campo = (value: string, selectionStart: number, selectionEnd = selectionStart) => ({ value, selectionStart, selectionEnd });
  expect(digitoSobrando(campo("482913", 3), "7")).toBe(true);
  expect(digitoSobrando(campo("482913", 6), "7")).toBe(true);
  // Trocar um número selecionado, completar o que falta e colar o código inteiro continuam valendo.
  expect(digitoSobrando(campo("482913", 2, 3), "7")).toBe(false);
  expect(digitoSobrando(campo("48291", 3), "7")).toBe(false);
  expect(digitoSobrando(campo("482913", 3), "123456")).toBe(false);
});
