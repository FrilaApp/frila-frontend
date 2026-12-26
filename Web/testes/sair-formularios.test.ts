/**
 * Os seis formulários de "Sair" da web, montados de verdade: cada um leva o campo só depois de o navegador conferir que
 * não sobrou assinatura, e nenhum vem com ele no HTML do servidor. Dados sintéticos.
 */
import { act, createElement, type ComponentType, type ReactNode } from "react";
import { renderToStaticMarkup } from "react-dom/server";
import { createMemoryRouter, RouterProvider } from "react-router";
import { afterEach, describe, expect, it, vi } from "vitest";

import { EnvioEmDuvida } from "../app/componentes/envio-em-duvida";
import Cadastro from "../app/rotas/cadastro";
import MinhaConta from "../app/rotas/conta/dados";
import Documento from "../app/rotas/conta/documento";
import Inicio from "../app/rotas/inicio";
import { criarJanela, FormDoDom, No } from "./dom-minimo";

const navegador = vi.hoisted(() => ({ limparAoSair: vi.fn<() => Promise<boolean>>() }));
vi.mock("cloudflare:workers", () => ({ env: {} }));
vi.mock("../app/pwa/assinatura", () => navegador);

const tela = (componente: unknown, props: Record<string, unknown>) => () => createElement(componente as ComponentType<Record<string, unknown>>, props);
const entrou = { email: "pessoa@exemplo.com", conta: { estado: "ok", nome: "Pessoa Sintética", perfil: "contratante" } };

const FORMULARIOS: [string, () => ReactNode][] = [
  ["início, com o Sair que falhou e sem sessão", tela(Inicio, { loaderData: { webLigada: true, entrou: null, sairFalhou: true } })],
  ["início, no menu de quem entrou", tela(Inicio, { loaderData: { webLigada: true, entrou, sairFalhou: false, termosPendentes: false } })],
  ["cadastro, sair e usar outro e-mail", tela(Cadastro, { loaderData: { email: "pessoa@exemplo.com", termosVersao: "2026-01-01", indisponivel: false, documentoLigado: false } })],
  ["caixa de envio em dúvida", tela(EnvioEmDuvida, { resposta: { duvida: true }, frase: "Confira.", para: "sair" })],
  ["minha conta", tela(MinhaConta, { loaderData: { voltaDaApple: null, comApple: false, sessaoMudou: false, tela: "prova", exportar: null } })],
  ["documento pendente", tela(Documento, { loaderData: { profissional: false, indisponivel: false } })],
];

let desmontar = () => {};
afterEach(() => {
  desmontar();
  desmontar = () => {};
  vi.unstubAllGlobals();
});

const rotas = (Tela: () => ReactNode, enviados: string[][] = []) => [
  { path: "/", Component: Tela as ComponentType },
  {
    path: "/sair",
    action: async ({ request }: { request: Request }) => {
      enviados.push([...(await request.formData()).keys()]);
      return null;
    },
    Component: () => "saiu",
  },
];

/** Monta a tela, envia o formulário que vai a `/sair` e devolve os campos que chegaram. */
async function enviar(Tela: () => ReactNode): Promise<string[][]> {
  const { janela, documento, corpo } = criarJanela("https://frilabr.com/app/", vi.fn());
  Object.assign(janela, { matchMedia: () => ({ matches: false }) });
  for (const [nome, valor] of Object.entries({ window: janela, document: documento, HTMLIFrameElement: janela.HTMLIFrameElement, FormData: FormDoDom, IS_REACT_ACT_ENVIRONMENT: true })) {
    vi.stubGlobal(nome, valor);
  }
  const { createRoot } = await import("react-dom/client");
  const enviados: string[][] = [];
  const roteador = createMemoryRouter(rotas(Tela, enviados));
  const raiz = createRoot(corpo as never);
  await act(async () => raiz.render(createElement(RouterProvider, { router: roteador })));
  desmontar = () => {
    act(() => raiz.unmount());
    roteador.dispose();
  };
  const formulario = corpo.todos("FORM").find((no: No) => no.getAttribute("action") === "/sair");
  expect(formulario).toBeDefined();
  await act(async () => {
    const evento = new Event("submit", { bubbles: true, cancelable: true });
    Object.defineProperty(evento, "target", { value: formulario });
    corpo.dispatchEvent(evento);
  });
  await act(async () => void (await vi.waitFor(() => expect(enviados).toHaveLength(1))));
  return enviados;
}

describe.each(FORMULARIOS)("Sair: %s", (_nome, Tela) => {
  it("o HTML do servidor manda para /sair sem o campo", () => {
    const roteador = createMemoryRouter(rotas(Tela));
    const html = renderToStaticMarkup(createElement(RouterProvider, { router: roteador }));
    roteador.dispose();
    expect(html).toContain('action="/sair"');
    expect(html).not.toContain("sem_assinatura");
  });

  it("com a assinatura conferida, o envio leva o campo", async () => {
    navegador.limparAoSair.mockReset().mockResolvedValue(true);
    expect(await enviar(Tela)).toEqual([["sem_assinatura"]]);
    expect(navegador.limparAoSair).toHaveBeenCalledOnce();
  });

  it("sem conferir (trava presa ou cancelamento que falhou), o envio vai sem o campo", async () => {
    navegador.limparAoSair.mockReset().mockResolvedValue(false);
    expect(await enviar(Tela)).toEqual([[]]);
    navegador.limparAoSair.mockReset().mockRejectedValue(new Error("o pedaço não carregou"));
    desmontar();
    expect(await enviar(Tela)).toEqual([[]]);
  });
});
