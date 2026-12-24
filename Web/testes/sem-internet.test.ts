/** Envio sem internet (D05): a tela e o que foi escrito ficam, com um aviso no lugar de "Algo deu errado". */
import { readFileSync } from "node:fs";
import { act, createElement, Fragment, useEffect } from "react";
import { createMemoryRouter, data, Outlet, RouterProvider, useNavigation } from "react-router";
import { afterEach, describe, expect, it, vi } from "vitest";

import { AvisoSemInternet, barrarEnvioSemInternet, ehQuedaDaRede, segurarQuedaDaRede } from "../app/pwa/sem-internet";
import { textos } from "../app/textos/pt-BR";
import { criarJanela } from "./dom-minimo";

const t = textos.pwa.semInternet;
let desmontar = async () => {};
afterEach(async () => {
  await desmontar();
  desmontar = async () => {};
  vi.unstubAllGlobals();
});

it("reconhece a queda da rede em cada navegador, e não engole erro de programação", () => {
  for (const frase of ["Failed to fetch", "Load failed", "NetworkError when attempting to fetch resource.", "The network connection was lost."]) expect(ehQuedaDaRede(new TypeError(frase)), frase).toBe(true);
  // Como o React Router do app entrega o erro do envio.
  expect(ehQuedaDaRede(data(new TypeError("Failed to fetch"), undefined))).toBe(true);
  for (const erro of [data({ erros: {} }), new TypeError("x is not a function"), new Error("Failed to fetch"), new Response(null, { status: 500 }), undefined]) expect(ehQuedaDaRede(erro)).toBe(false);
});

it("sem internet, o envio é barrado antes do React; com internet, passa e o aviso some", () => {
  const janela = new EventTarget() as unknown as Window;
  let ligada = false;
  const avisar = vi.fn();
  const desligar = barrarEnvioSemInternet(janela, () => ligada, avisar);
  const enviar = () => {
    const evento = new Event("submit", { cancelable: true, bubbles: true });
    const parar = vi.spyOn(evento, "stopPropagation");
    janela.dispatchEvent(evento);
    return { barrado: evento.defaultPrevented, parou: parar.mock.calls.length > 0 };
  };
  expect(enviar()).toEqual({ barrado: true, parou: true });
  expect(avisar).toHaveBeenLastCalledWith("sem_internet");
  ligada = true;
  expect(enviar()).toEqual({ barrado: false, parou: false });
  expect(avisar).toHaveBeenLastCalledWith(null);
  desligar();
  ligada = false;
  expect(enviar()).toEqual({ barrado: false, parou: false });
});

describe("a rede cai com o envio no ar", () => {
  async function abrir(action: () => unknown) {
    const { janela, documento, corpo } = criarJanela("https://frilabr.com/app/perfil", () => {});
    vi.stubGlobal("window", janela);
    vi.stubGlobal("document", documento);
    vi.stubGlobal("IS_REACT_ACT_ENVIRONMENT", true);
    const montou = vi.fn();
    const loader = vi.fn(() => ({ ok: true }));
    function Formulario() {
      const estado = useNavigation().state;
      useEffect(() => montou(), []);
      return createElement("p", null, `formulário ${estado}`);
    }
    const { createRoot } = await import("react-dom/client");
    const roteador = createMemoryRouter(
      [
        {
          path: "/",
          middleware: [segurarQuedaDaRede as never],
          errorElement: createElement("p", null, "ERRO"),
          element: createElement(Fragment, null, createElement(AvisoSemInternet), createElement(Outlet)),
          children: [{ path: "perfil", loader, action, element: createElement(Formulario) }],
        },
      ],
      { initialEntries: ["/perfil?casa=1"], hydrationData: { loaderData: {} } },
    );
    const raiz = createRoot(corpo as unknown as Element);
    await act(async () => raiz.render(createElement(RouterProvider, { router: roteador })));
    await act(async () => vi.waitFor(() => expect(corpo.textContent).toContain("formulário idle")));
    desmontar = async () => {
      await act(async () => raiz.unmount());
      roteador.dispose();
    };
    const buscas = loader.mock.calls.length;
    const resolvido = vi.fn();
    await act(async () => {
      void roteador.navigate("/perfil?casa=1", { formMethod: "post", formData: new FormData() }).then(resolvido);
      await vi.waitFor(() => expect(resolvido).toHaveBeenCalled(), { timeout: 3000 });
      await vi.waitFor(() => expect(roteador.state.navigation.state).toBe("idle"));
    });
    return { texto: corpo.textContent, montagens: montou.mock.calls.length, buscasDepois: loader.mock.calls.length - buscas, endereco: roteador.state.location };
  }

  it("a tela não é trocada nem remontada, nada é buscado de novo, e o aviso não promete que nada chegou", async () => {
    const depois = await abrir(() => {
      throw new TypeError("Failed to fetch");
    });
    expect(depois).toMatchObject({ montagens: 1, buscasDepois: 0, endereco: { pathname: "/perfil", search: "?casa=1" } });
    expect(depois.texto).toBe(`${t.rede_caiu}formulário idle`);
  });

  it("outro erro segue para a tela de erro, e envio que deu certo não avisa nada", async () => {
    const erro = vi.spyOn(console, "error").mockImplementation(() => {});
    expect((await abrir(() => { throw new TypeError("x is not a function"); })).texto).toBe("ERRO");
    erro.mockRestore();
    await desmontar();
    expect((await abrir(() => ({ feito: true }))).texto).toBe("formulário idle");
  });
});

it("está ligado na raiz, para todas as telas", () => {
  const raiz = readFileSync(new URL("../app/root.tsx", import.meta.url), "utf8");
  expect(raiz).toMatch(/clientMiddleware[^=]*= \[segurarQuedaDaRede\]/);
  expect(raiz).toContain("<AvisoSemInternet />");
});
