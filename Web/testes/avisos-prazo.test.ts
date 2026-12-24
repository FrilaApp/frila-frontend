/** A tela de avisos montada de verdade, com o Firebase ou o servidor sem responder: ligar e desligar têm fim, e dá para tentar de novo. Dados sintéticos. */
import { act, createElement } from "react";
import { createMemoryRouter, RouterProvider } from "react-router";
import { afterEach, beforeEach, expect, it, vi } from "vitest";

import Avisos from "../app/rotas/avisos";
import { criarJanela, type No } from "./dom-minimo";

const firebase = vi.hoisted(() => ({ tirarToken: vi.fn<() => Promise<string>>(), apagarToken: vi.fn<() => Promise<void>>() }));
vi.mock("cloudflare:workers", () => ({ env: {} }));
vi.mock("../app/pwa/token-do-push", () => firebase);
vi.mock("../app/pwa/navegador", () => ({ usePlataforma: () => "outro" }));
vi.mock("../app/servidor/deste-ambiente", () => ({ apiDoUsuario: () => null }));

// Frase final do Design, inteira: não muda sozinha.
const DEMOROU = "Não deu para ligar os avisos a tempo. Tente de novo. Se não resolver, confira a internet ou tente mais tarde.";
const nunca = () => new Promise<never>(() => {});
const enviados: string[] = [];
let responder: () => Promise<unknown> = async () => ({ ok: true });
let desmontar = () => {};

beforeEach(() => {
  vi.useFakeTimers({ toFake: ["setTimeout", "clearTimeout"] });
  firebase.tirarToken.mockReset();
  firebase.apagarToken.mockReset().mockResolvedValue(undefined);
  enviados.length = 0;
  responder = async () => ({ ok: true });
});
afterEach(() => {
  desmontar();
  vi.useRealTimers();
  vi.unstubAllGlobals();
});

async function montar({ registrado = false, permissao = "granted" as NotificationPermission, pedir = async () => "granted" } = {}) {
  const { janela, documento, corpo } = criarJanela("https://frilabr.com/app/avisos", vi.fn());
  const Notification = { permission: permissao, requestPermission: async () => ((Notification.permission = (await pedir()) as NotificationPermission), Notification.permission) };
  Object.assign(janela, { PushManager: {}, Notification });
  for (const [nome, valor] of Object.entries({ window: janela, document: documento, navigator: { serviceWorker: {}, userAgent: "Chrome" }, Notification, HTMLIFrameElement: janela.HTMLIFrameElement, IS_REACT_ACT_ENVIRONMENT: true })) vi.stubGlobal(nome, valor);
  const { createRoot } = await import("react-dom/client");
  const loaderData = { config: { apiKey: "a", projectId: "b", messagingSenderId: "c", appId: "d" }, registrado };
  const action = async ({ request }: { request: Request }) => {
    const formulario = await request.formData();
    enviados.push(String(formulario.get("token_fcm") ?? formulario.get("intencao")));
    return responder();
  };
  const roteador = createMemoryRouter([{ path: "/", element: createElement(Avisos as never, { loaderData } as never), action }]);
  const raiz = createRoot(corpo as never);
  await act(async () => raiz.render(createElement(RouterProvider, { router: roteador })));
  desmontar = () => {
    act(() => raiz.unmount());
    roteador.dispose();
    desmontar = () => {};
  };
  const botao = () => corpo.todos("BUTTON")[0] as No & { disabled?: boolean };
  const avisos = () => {
    const comAlerta = (no: No): string[] => [...(no.getAttribute("role") === "alert" ? [no.textContent] : []), ...no.childNodes.flatMap(comAlerta)];
    return comAlerta(corpo);
  };
  return {
    botao: () => ({ nome: botao().textContent, apagado: botao().hasAttribute("disabled") || botao().disabled === true }),
    avisos,
    tocar: () =>
      act(async () => {
        const evento = new Event("click", { bubbles: true });
        Object.defineProperty(evento, "target", { value: botao() });
        corpo.dispatchEvent(evento);
      }),
    passar: (ms: number) => act(async () => void (await vi.advanceTimersByTimeAsync(ms))),
  };
}

it("o Firebase não responde: aos 20 segundos, diz o que houve e oferece tentar de novo", async () => {
  firebase.tirarToken.mockImplementation(nunca);
  const tela = await montar();
  expect(tela.botao()).toEqual({ nome: "Ligar avisos", apagado: false });
  await tela.tocar();
  await tela.passar(19_900);
  expect(tela.botao()).toEqual({ nome: "Ligando…", apagado: true });
  expect(tela.avisos()).toEqual([]);
  await tela.passar(100);
  expect(tela.botao()).toEqual({ nome: "Tentar de novo", apagado: false });
  expect(tela.avisos()).toEqual([DEMOROU]);
  // De novo: o aviso some enquanto tenta, e agora dá certo.
  firebase.tirarToken.mockResolvedValue("token-novo");
  await tela.tocar();
  expect(enviados).toEqual(["token-novo"]);
  expect(tela.avisos()).toEqual([]);
});

it("a resposta que chega depois do prazo não liga nada por conta própria", async () => {
  let chegar: (token: string) => void = () => {};
  firebase.tirarToken.mockImplementation(() => new Promise((ok) => (chegar = ok)));
  const tela = await montar();
  await tela.tocar();
  await tela.passar(20_000);
  await act(async () => chegar("token-atrasado"));
  expect(enviados).toEqual([]);
  expect(tela.avisos()).toEqual([DEMOROU]);
});

it("o servidor do Frila não responde ao registro: o mesmo prazo vale", async () => {
  firebase.tirarToken.mockResolvedValue("token");
  responder = nunca;
  const tela = await montar();
  await tela.tocar();
  expect(enviados).toEqual(["token"]);
  await tela.passar(20_000);
  expect(tela.botao()).toEqual({ nome: "Tentar de novo", apagado: false });
  expect(tela.avisos()).toEqual([DEMOROU]);
});

it("o tempo que a pessoa leva para responder à permissão não conta no prazo", async () => {
  let permitir: (resposta: string) => void = () => {};
  firebase.tirarToken.mockImplementation(nunca);
  const tela = await montar({ permissao: "default", pedir: () => new Promise((ok) => (permitir = ok)) });
  await tela.tocar();
  await tela.passar(60_000);
  expect(tela.avisos()).toEqual([]);
  await act(async () => permitir("granted"));
  await tela.passar(19_900);
  expect(tela.avisos()).toEqual([]);
  await tela.passar(100);
  expect(tela.avisos()).toEqual([DEMOROU]);
});

it("deu certo a tempo: nenhum aviso depois", async () => {
  firebase.tirarToken.mockResolvedValue("token");
  const tela = await montar();
  await tela.tocar();
  await tela.passar(60_000);
  expect(tela.avisos()).toEqual([]);
});

it("com os avisos já ligados, a renovação que não responde não segura o botão de desligar nem diz que não ligou", async () => {
  firebase.tirarToken.mockImplementation(nunca);
  const tela = await montar({ registrado: true });
  expect(tela.botao()).toEqual({ nome: "Desligar avisos neste aparelho", apagado: false });
  await tela.passar(20_000);
  expect(tela.botao()).toEqual({ nome: "Desligar avisos neste aparelho", apagado: false });
  expect(tela.avisos()).toEqual([]);
});

const DEMOROU_A_DESLIGAR = "Não deu para desligar os avisos a tempo. Tente de novo. Se não resolver, confira a internet ou tente mais tarde.";

it("desligar vale com o Firebase calado: o servidor é avisado na hora, sem esperar por ele", async () => {
  firebase.tirarToken.mockImplementation(nunca);
  firebase.apagarToken.mockImplementation(nunca);
  const tela = await montar({ registrado: true });
  await tela.tocar();
  expect(enviados).toEqual(["desligar"]);
  expect(firebase.apagarToken).toHaveBeenCalledTimes(1);
  expect(tela.botao().apagado).toBe(false);
  await tela.passar(60_000);
  expect(tela.avisos()).toEqual([]);
});

it("a renovação que responde depois de desligar não liga de novo", async () => {
  let chegar: (token: string) => void = () => {};
  firebase.tirarToken.mockImplementation(() => new Promise((ok) => (chegar = ok)));
  const tela = await montar({ registrado: true });
  await tela.tocar();
  await act(async () => chegar("token-atrasado"));
  expect(enviados).toEqual(["desligar"]);
});

it("o servidor não confirma o desligar: aos 20 segundos diz o que houve, e tentar de novo desliga", async () => {
  firebase.tirarToken.mockImplementation(nunca);
  const tela = await montar({ registrado: true });
  responder = nunca;
  await tela.tocar();
  await tela.passar(19_900);
  expect(tela.botao()).toEqual({ nome: "Desligando…", apagado: true });
  expect(tela.avisos()).toEqual([]);
  await tela.passar(100);
  expect(tela.botao()).toEqual({ nome: "Tentar de novo", apagado: false });
  expect(tela.avisos()).toEqual([DEMOROU_A_DESLIGAR]);
  responder = async () => ({ ok: true });
  await tela.tocar();
  expect(enviados).toEqual(["desligar", "desligar"]);
  expect(tela.avisos()).toEqual([]);
});

it("o servidor recusa o desligar: a tela diz, e não fala em ligar", async () => {
  firebase.tirarToken.mockImplementation(nunca);
  const tela = await montar({ registrado: true });
  responder = async () => ({ ok: false });
  await tela.tocar();
  expect(tela.avisos()).toEqual(["Não deu para desligar os avisos agora. Tente de novo em instantes."]);
  expect(tela.botao()).toEqual({ nome: "Tentar de novo", apagado: false });
});

it("o Firebase recusa apagar o token: desligar vale do mesmo jeito", async () => {
  firebase.tirarToken.mockImplementation(nunca);
  firebase.apagarToken.mockRejectedValue(new Error("fora do ar"));
  const tela = await montar({ registrado: true });
  await tela.tocar();
  expect(enviados).toEqual(["desligar"]);
  expect(tela.avisos()).toEqual([]);
});
