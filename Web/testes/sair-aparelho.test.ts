/** Depois do Sair com o aparelho fora da conta: a entrada cancela a assinatura do navegador, calada. Dados sintéticos. */
import { act, createElement } from "react";
import { createMemoryRouter, RouterContextProvider, RouterProvider } from "react-router";
import { afterEach, expect, it, vi } from "vitest";

import Entrar, { loader } from "../app/rotas/entrar";
import { criarJanela } from "./dom-minimo";

vi.mock("cloudflare:workers", () => ({ env: {} }));

let desmontar = () => {};
afterEach(() => {
  desmontar();
  vi.unstubAllGlobals();
});

async function ler(cookie: string) {
  const request = new Request("https://frilabr.com/app/entrar", { headers: { Cookie: cookie } });
  const lido = (await loader({ request, context: new RouterContextProvider() } as never)) as { data?: object; init?: { headers?: HeadersInit } };
  return lido.init ? { dados: lido.data as object, cookies: new Headers(lido.init.headers).getSetCookie() } : { dados: lido as object, cookies: [] };
}

const MARCA = "marca-teste-1234";

it("o recado do Sair é lido uma vez só; sem ele, a entrada não mexe na assinatura", async () => {
  const com = await ler(`frila_aparelho_solto=${MARCA}`);
  expect(com.dados).toMatchObject({ aparelhoSolto: MARCA });
  expect(com.dados).not.toHaveProperty("excluida");
  expect(com.cookies).toHaveLength(1);
  expect(com.cookies[0]).toMatch(/^frila_aparelho_solto=; Path=\/app; Max-Age=0/);
  // Sessão vencida com os avisos ligados: o registro está lá, e ninguém pediu para parar.
  expect((await ler("frila_aparelho=fcm-token_de:teste-com-mais-de-vinte")).dados).not.toHaveProperty("aparelhoSolto");
});

async function entrar(dados: object, serviceWorker: object | undefined) {
  const { janela, documento, corpo } = criarJanela("https://frilabr.com/app/entrar", vi.fn());
  const navegador = serviceWorker ? { serviceWorker, userAgent: "Chrome" } : { userAgent: "Chrome" };
  for (const [nome, valor] of Object.entries({ window: janela, document: documento, navigator: navegador, HTMLIFrameElement: janela.HTMLIFrameElement, IS_REACT_ACT_ENVIRONMENT: true })) vi.stubGlobal(nome, valor);
  const { createRoot } = await import("react-dom/client");
  const enviados: Array<{ busca: string; marca: FormDataEntryValue | null }> = [];
  const Tela = () => createElement(Entrar as never, { loaderData: dados } as never);
  const roteador = createMemoryRouter(
    [
      { path: "/entrar", Component: Tela, HydrateFallback: () => null },
      { path: "/sair", action: async ({ request }) => (enviados.push({ busca: new URL(request.url).search, marca: (await request.formData()).get("marca") }), null) },
    ],
    { initialEntries: ["/entrar"] },
  );
  const raiz = createRoot(corpo as never);
  await act(async () => raiz.render(createElement(RouterProvider, { router: roteador })));
  desmontar = () => {
    act(() => raiz.unmount());
    roteador.dispose();
    desmontar = () => {};
  };
  return { enviados, texto: corpo.textContent };
}
const comAssinatura = (unsubscribe: () => Promise<boolean>) => ({ getRegistration: async () => ({ pushManager: { getSubscription: async () => ({ unsubscribe }) } }) });

it("cancela a assinatura e só então esquece o registro; a tela é a mesma de sempre", async () => {
  const cancelar = vi.fn(async () => true);
  const comum = await entrar({}, comAssinatura(cancelar));
  expect(cancelar).not.toHaveBeenCalled();
  desmontar();
  const { enviados, texto } = await entrar({ aparelhoSolto: MARCA }, comAssinatura(cancelar));
  expect(cancelar).toHaveBeenCalledTimes(1);
  expect(enviados).toEqual([{ busca: "?aparelho=solto", marca: MARCA }]);
  expect(texto).toBe(comum.texto);
});

it("o navegador não cancela ou falha: o registro fica", async () => {
  for (const cancelar of [async () => false, () => Promise.reject(new Error("x"))]) {
    expect((await entrar({ aparelhoSolto: MARCA }, comAssinatura(cancelar))).enviados).toEqual([]);
    desmontar();
  }
});

it("sem assinatura ou sem suporte, nada mais chega: esquece o registro", async () => {
  for (const sw of [{ getRegistration: async () => undefined }, { getRegistration: async () => ({ pushManager: { getSubscription: async () => null } }) }, undefined]) {
    expect((await entrar({ aparelhoSolto: MARCA }, sw)).enviados).toEqual([{ busca: "?aparelho=solto", marca: MARCA }]);
    desmontar();
  }
});
