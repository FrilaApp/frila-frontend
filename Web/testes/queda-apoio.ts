/** A tela de verdade, com o middleware de verdade que segura a queda da rede. Usado pelos testes de dúvida. */
import { act, createElement, Fragment, type ComponentType } from "react";
import { createMemoryRouter, Outlet, RouterProvider, useActionData } from "react-router";
import { expect, vi } from "vitest";

import { AvisoSemInternet, segurarQuedaDaRede } from "../app/pwa/sem-internet";
import { criarJanela, No } from "./dom-minimo";

let desmontar = async () => {};
/** Para o `afterEach` de quem usa. */
export async function fecharTela() {
  await desmontar();
  desmontar = async () => {};
  vi.unstubAllGlobals();
}

export type Rota = { default: unknown; handle?: unknown };

/** A tela aberta. Cada `mandar` envia os campos; `respostas` são as dos primeiros envios, e do seguinte em diante a rede cai. */
export async function abrir(rota: Rota, loaderData: unknown, respostas: (object | null)[] = [], { naHora = false } = {}) {
  const { janela, documento, corpo } = criarJanela("https://frilabr.com/app/tela", () => {});
  vi.stubGlobal("window", janela);
  vi.stubGlobal("document", documento);
  vi.stubGlobal("IS_REACT_ACT_ENVIRONMENT", true);
  Object.assign(documento, { oninput: null });
  vi.stubGlobal("HTMLIFrameElement", janela.HTMLIFrameElement);
  const enviar = vi.fn<() => unknown>(() => {
    throw new TypeError("Failed to fetch");
  });
  // `null` numa posição: aquele envio também cai.
  for (const resposta of respostas) {
    enviar.mockImplementationOnce(() => {
      if (resposta === null) throw new TypeError("Failed to fetch");
      return resposta;
    });
  }
  const Tela = rota.default as ComponentType<Record<string, unknown>>;
  const ComResposta = () => createElement(Tela, { loaderData, actionData: useActionData() });
  const roteador = createMemoryRouter([
    {
      path: "/",
      middleware: [segurarQuedaDaRede as never],
      errorElement: createElement("p", null, "A TELA CAIU"),
      element: createElement(Fragment, null, createElement(AvisoSemInternet), createElement(Outlet)),
      children: [
        {
          index: true,
          handle: rota.handle,
          loader: () => null,
          // Uma volta do laço: a tela desenha o envio no ar, como no navegador. Com `naHora`, cai antes de qualquer desenho.
          action: async () => {
            if (!naHora) await new Promise((seguir) => setTimeout(seguir, 5));
            return enviar();
          },
          element: createElement(ComResposta),
        },
      ],
    },
  ]);
  const { createRoot } = await import("react-dom/client");
  const raiz = createRoot(corpo as unknown as Element);
  await act(async () => raiz.render(createElement(RouterProvider, { router: roteador })));
  desmontar = async () => {
    await act(async () => raiz.unmount());
    roteador.dispose();
  };
  const mandar = async (campos: Record<string, string> = {}) => {
    const formData = new FormData();
    for (const [nome, valor] of Object.entries(campos)) formData.set(nome, valor);
    let fim: Promise<unknown> = Promise.resolve();
    await act(async () => {
      fim = roteador.navigate("/?index", { formMethod: "post", formData });
      // No mesmo `act`, o React não chega a desenhar o envio no ar.
      if (naHora) await fim;
    });
    await act(async () => {
      await fim;
      await vi.waitFor(() => expect(roteador.state.navigation.state).toBe("idle"));
    });
  };
  const texto = () => corpo.textContent;
  const nomeDo = (el: No) => el.getAttribute("name") ?? (el as unknown as { name?: string }).name;
  /** Digita no campo como a pessoa: o DOM mínimo não dispara eventos, então chama o `onChange` que o React pôs nele. */
  const digitar = async (no: No, valor: string) => {
    const props = Object.entries(no).find(([nome]) => nome.startsWith("__reactProps"))?.[1] as { onChange?: (evento: unknown) => void } | undefined;
    if (!props?.onChange) throw new Error("o campo não acompanha o que é digitado");
    (no as No & { value: string }).value = valor;
    await act(async () => props.onChange?.({ target: { value: valor } }));
  };
  return {
    mandar,
    digitar,
    todos: (nome: string) => corpo.todos(nome),
    radio: (valor: string) => corpo.todos("INPUT").find((el) => nomeDo(el) === "motivo" && (el as No & { value: string }).value === valor),
    texto,
    campo: (nome: string) => [...corpo.todos("INPUT"), ...corpo.todos("TEXTAREA")].find((el) => nomeDo(el) === nome) as (No & { value: string }) | undefined,
    botoes: () => corpo.todos("BUTTON").map((el) => el.textContent),
    links: () => corpo.todos("A").map((el) => [el.textContent, el.getAttribute("href")]),
    linhas: () => corpo.todos("LI").map((el) => el.textContent),
  };
}
