/** A tela de verdade, com o middleware de verdade que segura a queda da rede. Usado pelos testes de dúvida. */
import { act, createElement, Fragment, type ComponentType } from "react";
import { createMemoryRouter, Outlet, RouterProvider, useActionData, useLoaderData } from "react-router";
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
export async function abrir(rota: Rota, loaderData: unknown, respostas: (object | null)[] = [], { naHora = false, releituras }: { naHora?: boolean; releituras?: (object | null)[] } = {}) {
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
  // Com `releituras`, os dados da página são os do roteador: cada leitura devolve a próxima da lista, e a que falta (ou é
  // `null`) cai.
  const ComResposta = () => {
    const lidos = useLoaderData();
    return createElement(Tela, { loaderData: releituras ? lidos : loaderData, actionData: useActionData() });
  };
  // A ação fica presa até o teste soltar: a tela desenha o envio no ar sem depender de relógio.
  let presa: Promise<void> | undefined;
  const roteador = createMemoryRouter([
    {
      path: "/",
      middleware: [segurarQuedaDaRede as never],
      errorElement: createElement("p", null, "A TELA CAIU"),
      element: createElement(Fragment, null, createElement(AvisoSemInternet), createElement(Outlet)),
      children: [
        {
          id: "tela",
          index: true,
          handle: rota.handle,
          loader: () => {
            if (!releituras) return null;
            const lida = releituras.shift();
            if (!lida) throw new TypeError("Failed to fetch");
            return lida;
          },
          action: async () => {
            await presa;
            return enviar();
          },
          element: createElement(ComResposta),
        },
      ],
    },
  ], releituras ? { hydrationData: { loaderData: { tela: loaderData } } } : undefined);
  const { createRoot } = await import("react-dom/client");
  const raiz = createRoot(corpo as unknown as Element);
  await act(async () => raiz.render(createElement(RouterProvider, { router: roteador })));
  desmontar = async () => {
    await act(async () => raiz.unmount());
    roteador.dispose();
  };
  /** Com `naHora`, o envio cai antes de a tela desenhar qualquer coisa. */
  const mandar = async (campos: Record<string, string> = {}, como: { naHora?: boolean } = {}) => {
    const logo = como.naHora ?? naHora;
    let soltar = () => {};
    presa = logo ? undefined : new Promise<void>((ok) => (soltar = ok));
    const formData = new FormData();
    for (const [nome, valor] of Object.entries(campos)) formData.set(nome, valor);
    let fim: Promise<unknown> = Promise.resolve();
    await act(async () => {
      fim = roteador.navigate("/?index", { formMethod: "post", formData });
      // No mesmo `act`, o React não chega a desenhar o envio no ar.
      if (logo) await fim;
    });
    await act(async () => {
      soltar();
      await fim;
      await vi.waitFor(() => expect(roteador.state.navigation.state).toBe("idle"));
    });
  };
  /** Toca num botão que não envia formulário: o DOM mínimo não dispara eventos, então chama o `onClick` do React. */
  const tocar = async (rotulo: string) => {
    const botao = corpo.todos("BUTTON").find((el) => el.textContent === rotulo);
    const props = Object.entries(botao ?? {}).find(([nome]) => nome.startsWith("__reactProps"))?.[1] as { onClick?: () => unknown } | undefined;
    if (!props?.onClick) throw new Error(`sem botão "${rotulo}" para tocar`);
    await act(async () => {
      await props.onClick?.();
      await vi.waitFor(() => expect(roteador.state.revalidation).toBe("idle"));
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
    tocar,
    todos: (nome: string) => corpo.todos(nome),
    radio: (valor: string) => corpo.todos("INPUT").find((el) => nomeDo(el) === "motivo" && (el as No & { value: string }).value === valor),
    texto,
    campo: (nome: string) => [...corpo.todos("INPUT"), ...corpo.todos("TEXTAREA")].find((el) => nomeDo(el) === nome) as (No & { value: string }) | undefined,
    botoes: () => corpo.todos("BUTTON").map((el) => el.textContent),
    links: () => corpo.todos("A").map((el) => [el.textContent, el.getAttribute("href")]),
    linhas: () => corpo.todos("LI").map((el) => el.textContent),
  };
}
