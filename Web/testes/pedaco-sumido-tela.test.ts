/** O gancho de verdade, com roteador e DOM mínimo: o que ele guarda enquanto a tela troca e o que faz depois da recarga. */
import { act, createElement } from "react";
import { createMemoryRouter, Outlet, RouterProvider } from "react-router";
import { afterEach, describe, expect, it, vi } from "vitest";

import { useDestinoDepoisDaRecarga } from "../app/pwa/pedaco-sumido";
import { criarJanela } from "./dom-minimo";

const DESTINO = "frila-destino";
let desmontar = async () => {};

afterEach(async () => {
  await desmontar();
  desmontar = async () => {};
  vi.restoreAllMocks();
  vi.unstubAllGlobals();
});

function Raiz() {
  useDestinoDepoisDaRecarga();
  return createElement(Outlet);
}

/**
 * Abre a aba em `em`. `caixa` é o `sessionStorage`, que sobrevive à recarga. Rota em `presas` fica carregando para
 * sempre, como a tela cujo pedaço sumiu antes de o roteador recarregar.
 */
async function abrirAba(caixa: Map<string, string>, tipo: "navigate" | "reload", presas: string[] = [], em = "/turno") {
  await desmontar();
  const { janela, documento, corpo } = criarJanela(`https://frilabr.com/app${em}`, () => {});
  Object.assign(janela, {
    sessionStorage: {
      getItem: (chave: string) => caixa.get(chave) ?? null,
      setItem: (chave: string, valor: string) => void caixa.set(chave, valor),
      removeItem: (chave: string) => void caixa.delete(chave),
    },
  });
  vi.stubGlobal("window", janela);
  vi.stubGlobal("document", documento);
  vi.stubGlobal("IS_REACT_ACT_ENVIRONMENT", true);
  vi.stubGlobal("HTMLIFrameElement", janela.HTMLIFrameElement);
  vi.spyOn(performance, "getEntriesByType").mockReturnValue([{ type: tipo }] as never);

  const esperar = (caminho: string) => (presas.includes(caminho) ? new Promise<null>(() => {}) : Promise.resolve(null));
  const roteador = createMemoryRouter(
    [
      {
        path: "/",
        element: createElement(Raiz),
        children: ["turno", "casa/equipe", "bloqueados"].map((path) => ({
          path,
          loader: () => esperar(`/${path}`),
          action: () => esperar(`/${path}`),
          element: createElement("p", null, path),
        })),
      },
    ],
    { initialEntries: [em] },
  );
  const { createRoot } = await import("react-dom/client");
  const raiz = createRoot(corpo as unknown as Element);
  await act(async () => raiz.render(createElement(RouterProvider, { router: roteador })));
  desmontar = async () => {
    await act(async () => raiz.unmount());
    roteador.dispose();
  };
  return {
    ir: (para: string, envio = false) =>
      act(async () => {
        const formData = new FormData();
        formData.set("casa", "segunda");
        void roteador.navigate(para, envio ? { formMethod: "post", formData } : {});
      }),
    onde: () => roteador.state.navigation.location?.pathname ?? roteador.state.location.pathname,
  };
}

describe("a recarga no meio de uma troca de tela", () => {
  it("troca comum: vai ao destino depois de recarregar", async () => {
    const caixa = new Map<string, string>();
    const antes = await abrirAba(caixa, "navigate", ["/bloqueados"]);
    await antes.ir("/bloqueados");
    expect((await abrirAba(caixa, "reload")).onde()).toBe("/bloqueados");
  });

  it("envio pendente: a recarga não leva a lugar nenhum, porque o corpo se perdeu", async () => {
    const caixa = new Map<string, string>();
    const antes = await abrirAba(caixa, "navigate", ["/casa/equipe"]);
    await antes.ir("/casa/equipe", true);
    expect(caixa.has(DESTINO)).toBe(false);
    expect((await abrirAba(caixa, "reload")).onde()).toBe("/turno");
  });

  it("um envio que começa apaga o destino de uma troca que ficou no meio", async () => {
    const caixa = new Map<string, string>();
    const aba = await abrirAba(caixa, "navigate", ["/bloqueados", "/casa/equipe"]);
    await aba.ir("/bloqueados");
    expect(caixa.has(DESTINO)).toBe(true);
    await aba.ir("/casa/equipe", true);
    expect(caixa.has(DESTINO)).toBe(false);
  });

  it("falha que demora mais de 30 s não gera segunda ida", async () => {
    const relogio = vi.spyOn(Date, "now").mockReturnValue(1_000_000);
    const caixa = new Map<string, string>();
    const antes = await abrirAba(caixa, "navigate", ["/bloqueados"]);
    await antes.ir("/bloqueados");
    const primeira = await abrirAba(caixa, "reload", ["/bloqueados"]);
    expect(primeira.onde()).toBe("/bloqueados");
    // O destino da ida é regravado 40 s depois da marca, como num redirecionamento lento, e a falha vem em seguida.
    caixa.set(DESTINO, JSON.stringify({ de: "/turno", para: "/bloqueados", quando: 1_040_000 }));
    relogio.mockReturnValue(1_041_000);
    expect((await abrirAba(caixa, "reload")).onde()).toBe("/turno");
  });

  it("depois de uma troca que dá certo, o mesmo destino volta a valer", async () => {
    const caixa = new Map<string, string>();
    const antes = await abrirAba(caixa, "navigate", ["/bloqueados"]);
    await antes.ir("/bloqueados");
    const depois = await abrirAba(caixa, "reload");
    expect(depois.onde()).toBe("/bloqueados");
    const outra = await abrirAba(caixa, "navigate", ["/bloqueados"]);
    await outra.ir("/bloqueados");
    expect((await abrirAba(caixa, "reload")).onde()).toBe("/bloqueados");
  });
});
