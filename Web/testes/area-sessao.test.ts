/** 5: a sessão do Frila que acaba em outra aba fecha a área, sem a área aparecer nas outras telas. */
import { act, createElement } from "react";
import { createMemoryRouter, RouterContextProvider, RouterProvider } from "react-router";
import { afterEach, describe, expect, it, vi } from "vitest";

import { contextoDaSessao, contextoDoAuth } from "../app/contexto";
import { CANAL_DA_SESSAO } from "../app/pwa/sessao-nas-abas";
import * as root from "../app/root";
import { criarJanela } from "./dom-minimo";

vi.mock("cloudflare:workers", () => ({ env: { AMBIENTE: "dev" } }));
vi.mock("../app/pwa/navegador", () => ({ comecarNoNavegador: () => {} }));
vi.mock("../app/pwa/aviso-do-navegador-embutido", () => ({ AvisoDoNavegadorEmbutido: () => null }));

const sessao = { acesso: "token-sintetico", usuarioId: "u1", email: "pessoa@exemplo.invalid", visitante: null };
function carregar(caminho: string, comSessao: boolean, auth: "ok" | "recusou" | "indisponivel" | "sem_cookie") {
  const context = new RouterContextProvider();
  if (comSessao) context.set(contextoDaSessao, sessao);
  context.set(contextoDoAuth, auth);
  return root.loader({ context, params: {}, request: new Request(`https://frilabr.com/app/${caminho}`) } as never);
}

afterEach(() => vi.unstubAllGlobals());

describe("a raiz diz quando a página não tem sessão", () => {
  it.each([
    ["ninguém entrou", "", false, "sem_cookie", true],
    ["a sessão foi recusada", "entrar", false, "recusou", true],
    ["há sessão", "", true, "ok", undefined],
    ["o Auth não respondeu", "", false, "indisponivel", undefined],
    ["a tela de sem conexão, guardada na instalação", "sem-conexao", false, "sem_cookie", undefined],
  ] as const)("%s", (_caso, caminho, comSessao, auth, esperado) => {
    expect((carregar(caminho, comSessao, auth) as { semSessao?: true }).semSessao).toBe(esperado);
  });
});

describe("a página sem sessão avisa as outras abas", () => {
  async function abrir(dados: object) {
    const passou: [string, unknown][] = [];
    class Canal {
      constructor(readonly nome: string) {}
      postMessage(aviso: unknown) {
        passou.push([this.nome, aviso]);
      }
      close() {}
    }
    const { janela, documento, corpo } = criarJanela("https://frilabr.com/app/entrar", () => {});
    Object.assign(documento, { oninput: null });
    vi.stubGlobal("window", janela);
    vi.stubGlobal("document", documento);
    vi.stubGlobal("HTMLIFrameElement", janela.HTMLIFrameElement);
    vi.stubGlobal("IS_REACT_ACT_ENVIRONMENT", true);
    vi.stubGlobal("BroadcastChannel", Canal);
    const roteador = createMemoryRouter([{ id: "root", path: "/", loader: () => dados, element: createElement(root.default), hydrateFallbackElement: createElement("p") }]);
    const { createRoot } = await import("react-dom/client");
    const raiz = createRoot(corpo as unknown as Element);
    await act(async () => raiz.render(createElement(RouterProvider, { router: roteador })));
    await act(async () => {
      await new Promise((seguir) => setTimeout(seguir, 10));
    });
    await act(async () => raiz.unmount());
    roteador.dispose();
    return passou;
  }

  it("sem sessão, pelo canal de nome neutro, só a saída", async () => {
    expect(await abrir({ aparencia: "claro", semSessao: true })).toEqual([[CANAL_DA_SESSAO, "saiu"]]);
    expect(CANAL_DA_SESSAO).not.toMatch(/equipe|area/i);
  });

  it("com sessão, nada", async () => {
    expect(await abrir({ aparencia: "claro" })).toEqual([]);
  });
});
