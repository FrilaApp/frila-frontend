/**
 * Toda falha de leitura tem saída e diz do que se trata: "Tentar de novo" na própria tela, a frase do assunto certo, um
 * sinal de que está carregando e, sem internet, o texto de sem internet. Dados sintéticos.
 */
import { act, createElement, type ComponentType } from "react";
import { renderToStaticMarkup } from "react-dom/server";
import { createMemoryRouter, createRoutesStub, Outlet, RouterProvider } from "react-router";
import { describe, expect, it, vi } from "vitest";

import { Carregando } from "../app/componentes/carregando";
import { ErrorBoundary } from "../app/root";
import { paginaSemConexao } from "../app/servidor/sem-conexao";
import Suspensa from "../app/rotas/conta/suspensa";
import Bloqueios from "../app/rotas/contratante/moderacao/bloqueados";
import ChamadasDaCasa from "../app/rotas/contratante/chamadas";
import Equipe from "../app/rotas/contratante/equipe";
import Painel from "../app/rotas/contratante/painel";
import PerfilDoProfissional from "../app/rotas/contratante/profissional";
import TurnoDaCasa from "../app/rotas/contratante/turno/detalhe";
import TurnosDaCasa from "../app/rotas/contratante/turno/lista";
import VagaDaCasa from "../app/rotas/contratante/vaga";
import Cadastro from "../app/rotas/cadastro";
import Membros from "../app/rotas/contratante/membros";
import Inicio from "../app/rotas/inicio";
import Bloqueados from "../app/rotas/profissional/bloqueados";
import Candidaturas from "../app/rotas/profissional/candidaturas";
import Chamada from "../app/rotas/profissional/chamada";
import Chamadas from "../app/rotas/profissional/chamadas";
import FotoDePerfil from "../app/rotas/profissional/foto-de-perfil";
import Perfil from "../app/rotas/profissional/perfil";
import PorQueRecebo from "../app/rotas/profissional/por-que-recebo-vagas";
import Preferencias from "../app/rotas/profissional/preferencias";
import Turno from "../app/rotas/profissional/turno";
import Turnos from "../app/rotas/profissional/turnos";
import Vaga from "../app/rotas/profissional/vaga";
import Vagas from "../app/rotas/profissional/vagas";
import VagaPublica from "../app/rotas/publico/vaga";
import Suporte from "../app/rotas/suporte";
import { textos } from "../app/textos/pt-BR";
import { criarJanela } from "./dom-minimo";

vi.mock("cloudflare:workers", () => ({ env: {} }));

function desenhar(Tela: unknown, loaderData: unknown) {
  const Stub = createRoutesStub([{ path: "*", Component: () => createElement(Tela as ComponentType<Record<string, unknown>>, { loaderData }) }]);
  return renderToStaticMarkup(createElement(Stub, { initialEntries: ["/aqui?casa=1"] }));
}
const DE_NOVO = /<a[^>]*href="\/aqui\?casa=1"[^>]*>Tentar de novo<\/a>/;
const falha = { estado: "indisponivel" };
const casa = { id: "c1", nome: "Bar Sintético" };

describe("toda tela que não conseguiu ler oferece ler de novo", () => {
  it.each([
    ["início, sem a conta", Inicio, { webLigada: true, entrou: { email: "pessoa@exemplo.com.br", conta: falha }, sairFalhou: false, termosPendentes: false }],
    ["vagas", Vagas, { ...falha, vagas: [], filtros: {}, funcoes: [], regioes: [] }],
    ["vaga", Vaga, { ...falha, vaga: null, candidatura: null }],
    ["turnos", Turnos, { ...falha, turnos: [] }],
    ["turno", Turno, { ...falha, turno: null }],
    ["candidaturas", Candidaturas, { ...falha, candidaturas: [] }],
    ["chamadas", Chamadas, { ...falha, chamadas: [], proximoCursor: null }],
    ["chamada", Chamada, { ...falha, chamada: null }],
    ["perfil", Perfil, { ...falha, perfil: null, linkDaAppStore: null }],
    ["preferências", Preferencias, { ...falha, preferencias: null, velha: false }],
    ["por que recebo vagas", PorQueRecebo, { ...falha, criterios: null, aviso: null }],
    ["foto de perfil", FotoDePerfil, falha],
    ["bloqueados", Bloqueados, { ...falha, bloqueios: [] }],
    ["bloqueios", Bloqueios, { ...falha, bloqueios: [] }],
    ["painel", Painel, falha],
    ["vaga da casa", VagaDaCasa, { ...falha, casaId: "c1" }],
    ["chamadas da casa", ChamadasDaCasa, { ...falha, casa, itens: [], proximoCursor: null }],
    ["equipe", Equipe, { ...falha, casa, casaId: "c1", itens: [], membros: [] }],
    ["perfil de profissional", PerfilDoProfissional, { ...falha, volta: "/casa/busca", perfil: null }],
    ["turnos da casa", TurnosDaCasa, { ...falha, turnos: [], casa, outrasCasas: [] }],
    ["turno da casa", TurnoDaCasa, { ...falha, casaId: "c1", turno: null }],
    ["vaga pública", VagaPublica, { ...falha, vaga: null, entrou: false }],
    ["suporte", Suporte, falha],
    ["conta suspensa", Suspensa, falha],
    ["cadastro, sem a conta", Cadastro, { indisponivel: true, email: "pessoa@exemplo.com.br", documentoLigado: false, termosVersao: "2099-01-01" }],
    ["pessoas da casa", Membros, { casa, membros: [], estado: "indisponivel", convites: { estado: "ok", lista: [] } }],
    ["convites da casa", Membros, { casa, membros: [], estado: "ok", convites: { estado: "indisponivel", lista: [] } }],
  ])("%s", (_qual, Tela, loaderData) => {
    expect(desenhar(Tela, loaderData)).toMatch(DE_NOVO);
  });

  it("o que não é falha de leitura não ganha o botão", () => {
    for (const estado of ["perfil_incompativel", "conta_suspensa"]) {
      expect(desenhar(Turnos, { estado, turnos: [] })).not.toContain("Tentar de novo");
    }
  });
});

describe("a frase diz o que não carregou", () => {
  it.each([
    ["os turnos", Turnos, { ...falha, turnos: [] }],
    ["o turno", Turno, { ...falha, turno: null }],
    ["as candidaturas", Candidaturas, { ...falha, candidaturas: [] }],
    ["as chamadas", Chamadas, { ...falha, chamadas: [], proximoCursor: null }],
    ["a chamada", Chamada, { ...falha, chamada: null }],
    ["o seu perfil", Perfil, { ...falha, perfil: null, linkDaAppStore: null }],
    ["as preferências", Preferencias, { ...falha, preferencias: null, velha: false }],
    ["a vaga", Vaga, { ...falha, vaga: null, candidatura: null }],
  ])("%s", (assunto, Tela, loaderData) => {
    const html = desenhar(Tela, loaderData);
    expect(html).toContain(`Não deu para carregar ${assunto} agora. Tente de novo em instantes.`);
    expect(html).not.toContain("carregar as vagas");
  });
});

describe("a tela de erro", () => {
  const erro = (error: unknown) => desenhar(() => createElement(ErrorBoundary as ComponentType<Record<string, unknown>>, { error }), null);

  it("sem internet, diz que é a internet e oferece tentar de novo", () => {
    const html = erro(new TypeError("Failed to fetch"));
    expect(html).toContain(textos.pwa.semConexao.titulo);
    expect(html).toContain(textos.pwa.semConexao.corpo);
    expect(html).toMatch(DE_NOVO);
    expect(html).not.toContain(textos.erro.inesperadoTitulo);
  });

  it("outro erro continua como era, agora com tentar de novo", () => {
    const html = erro(new Error("qualquer"));
    expect(html).toContain(textos.erro.inesperadoTitulo);
    expect(html).toMatch(DE_NOVO);
  });

  it("página que não existe não manda tentar de novo", () => {
    const html = erro({ status: 404, statusText: "", internal: true, data: null });
    expect(html).toContain(textos.erro.naoEncontradoTitulo);
    expect(html).not.toContain("Tentar de novo");
  });
});

it("a página sem conexão tenta de novo a mesma tela, e não o início", async () => {
  expect(await (await paginaSemConexao()).text()).toContain(`<a href="">${textos.pwa.semConexao.tentarDeNovo}</a>`);
});

it("enquanto a próxima tela carrega, há um sinal; depois, some", async () => {
  const { janela, documento, corpo } = criarJanela("https://frilabr.com/app/", () => {});
  vi.stubGlobal("window", janela);
  vi.stubGlobal("document", documento);
  vi.stubGlobal("IS_REACT_ACT_ENVIRONMENT", true);
  vi.stubGlobal("HTMLIFrameElement", janela.HTMLIFrameElement);
  let soltar = () => {};
  const presa = new Promise<void>((resolve) => (soltar = resolve));
  const roteador = createMemoryRouter([
    {
      path: "/",
      element: createElement(() => createElement("div", null, createElement(Carregando), createElement(Outlet))),
      children: [
        { index: true, element: createElement("p", null, "aqui") },
        { path: "lenta", loader: async () => (await presa, null), element: createElement("p", null, "chegou") },
      ],
    },
  ]);
  const { createRoot } = await import("react-dom/client");
  const raiz = createRoot(corpo as unknown as Element);
  await act(async () => raiz.render(createElement(RouterProvider, { router: roteador })));
  expect(corpo.textContent).not.toContain(textos.pwa.carregando);
  await act(async () => void roteador.navigate("/lenta"));
  expect(corpo.textContent).toContain(textos.pwa.carregando);
  await act(async () => soltar());
  expect(corpo.textContent).toContain("chegou");
  expect(corpo.textContent).not.toContain(textos.pwa.carregando);
  await act(async () => raiz.unmount());
  vi.unstubAllGlobals();
});
