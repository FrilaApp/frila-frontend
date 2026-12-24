/** A tela de avisos montada de verdade, com o Firebase ou o servidor sem responder: ligar e desligar têm fim, e dá para tentar de novo. Dados sintéticos. */
import { act, createElement } from "react";
import { createMemoryRouter, RouterProvider, useLoaderData } from "react-router";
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
  // O que o servidor sabe deste navegador: a tela relê depois de cada envio.
  let noServidor = registrado;
  const loader = () => ({ config: { apiKey: "a", projectId: "b", messagingSenderId: "c", appId: "d" }, registrado: noServidor });
  const action = async ({ request }: { request: Request }) => {
    const formulario = await request.formData();
    const desligar = formulario.get("intencao") === "desligar";
    enviados.push(desligar ? "desligar" : String(formulario.get("token_fcm")));
    const resposta = await responder();
    if ((resposta as { ok: boolean }).ok) noServidor = !desligar;
    return resposta;
  };
  const Tela = () => createElement(Avisos as never, { loaderData: useLoaderData() } as never);
  const roteador = createMemoryRouter([{ path: "/", Component: Tela, loader, action, HydrateFallback: () => null }]);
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
    texto: () => corpo.textContent,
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

/** Passa do prazo com o servidor ainda sem responder ao primeiro envio; devolve como responder a ele. */
async function primeiroEnvioPendente() {
  let chegar: (resposta: { ok: boolean }) => void = () => {};
  firebase.tirarToken.mockResolvedValue("primeiro");
  responder = () => new Promise((ok) => (chegar = ok));
  const tela = await montar();
  await tela.tocar();
  await tela.passar(20_000);
  expect(tela.avisos()).toEqual([DEMOROU]);
  return { tela, chegar: (resposta: { ok: boolean }) => act(async () => chegar(resposta)) };
}

it("o servidor confirma depois do prazo: os avisos estão ligados de verdade, e a frase do prazo some", async () => {
  const { tela, chegar } = await primeiroEnvioPendente();
  await chegar({ ok: true });
  expect(tela.texto()).toContain("Os avisos estão ligados neste aparelho.");
  expect(tela.avisos()).toEqual([]);
  expect(tela.botao()).toEqual({ nome: "Desligar avisos neste aparelho", apagado: false });
});

it("o servidor recusa depois do prazo: continua a frase do prazo", async () => {
  const { tela, chegar } = await primeiroEnvioPendente();
  await chegar({ ok: false });
  expect(tela.avisos()).toEqual([DEMOROU]);
  expect(tela.botao()).toEqual({ nome: "Tentar de novo", apagado: false });
});

it("tentar de novo com o primeiro envio pendente: a recusa do primeiro não mexe na segunda tentativa nem no prazo dela", async () => {
  const { tela, chegar } = await primeiroEnvioPendente();
  firebase.tirarToken.mockImplementation(nunca);
  await tela.tocar();
  await tela.passar(5_000);
  await chegar({ ok: false });
  expect(tela.botao()).toEqual({ nome: "Ligando…", apagado: true });
  expect(tela.avisos()).toEqual([]);
  await tela.passar(14_900);
  expect(tela.botao().nome).toBe("Ligando…");
  await tela.passar(100);
  expect(tela.botao()).toEqual({ nome: "Tentar de novo", apagado: false });
  expect(tela.avisos()).toEqual([DEMOROU]);
});

it("tentar de novo e o primeiro envio dá certo: ligou, e a segunda tentativa acaba sem frase nem novo envio", async () => {
  const { tela, chegar } = await primeiroEnvioPendente();
  let token: (valor: string) => void = () => {};
  firebase.tirarToken.mockImplementation(() => new Promise((ok) => (token = ok)));
  await tela.tocar();
  await chegar({ ok: true });
  expect(tela.botao()).toEqual({ nome: "Desligar avisos neste aparelho", apagado: false });
  await act(async () => token("segundo"));
  await tela.passar(60_000);
  expect(tela.avisos()).toEqual([]);
  expect(enviados).toEqual(["primeiro"]);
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

// Frases finais do Design, inteiras: dizem que os avisos ainda podem chegar e dão uma saída que não depende do Frila.
const DEMOROU_A_DESLIGAR = "Não deu para confirmar que os avisos foram desligados, e eles ainda podem chegar. Tente de novo. Se não resolver, bloqueie as notificações do Frila nos ajustes do navegador ou do aparelho.";
const FALHOU_AO_DESLIGAR = "Não deu para desligar os avisos, e eles ainda podem chegar. Tente de novo em instantes. Se não resolver, bloqueie as notificações do Frila nos ajustes do navegador ou do aparelho.";
/** Depois da falha, o botão guarda o nome: "Tentar de novo", embaixo de "Os avisos estão ligados", não diz tentar o quê. */
const DESLIGAR = { nome: "Desligar avisos neste aparelho", apagado: false };

it("desligar vale com o Firebase calado: o servidor é avisado na hora, sem esperar por ele", async () => {
  firebase.tirarToken.mockImplementation(nunca);
  firebase.apagarToken.mockImplementation(nunca);
  const tela = await montar({ registrado: true });
  await tela.tocar();
  expect(enviados).toEqual(["desligar"]);
  expect(firebase.apagarToken).toHaveBeenCalledTimes(1);
  expect(tela.texto()).toContain("Os avisos estão desligados neste aparelho.");
  expect(tela.botao()).toEqual({ nome: "Ligar avisos", apagado: false });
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

it("a renovação que responde com o desligar ainda a caminho não passa por cima dele", async () => {
  let chegar: (token: string) => void = () => {};
  firebase.tirarToken.mockImplementation(() => new Promise((ok) => (chegar = ok)));
  const tela = await montar({ registrado: true });
  responder = nunca;
  await tela.tocar();
  await act(async () => chegar("token-atrasado"));
  expect(enviados).toEqual(["desligar"]);
  expect(tela.botao()).toEqual({ nome: "Desligando…", apagado: true });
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
  expect(tela.botao()).toEqual(DESLIGAR);
  expect(tela.avisos()).toEqual([DEMOROU_A_DESLIGAR]);
  responder = async () => ({ ok: true });
  await tela.tocar();
  expect(enviados).toEqual(["desligar", "desligar"]);
  expect(tela.avisos()).toEqual([]);
});

it("o servidor confirma o desligar depois do prazo: desligado, sem a frase; se recusa, a frase fica", async () => {
  for (const ok of [true, false]) {
    firebase.tirarToken.mockImplementation(nunca);
    const tela = await montar({ registrado: true });
    let chegar: (resposta: { ok: boolean }) => void = () => {};
    responder = () => new Promise((seguir) => (chegar = seguir));
    await tela.tocar();
    await tela.passar(20_000);
    await act(async () => chegar({ ok }));
    expect(tela.avisos()).toEqual(ok ? [] : [DEMOROU_A_DESLIGAR]);
    expect(tela.botao()).toEqual(ok ? { nome: "Ligar avisos", apagado: false } : DESLIGAR);
    desmontar();
  }
});

it("o servidor recusa o desligar: a tela diz, e não fala em ligar", async () => {
  firebase.tirarToken.mockImplementation(nunca);
  const tela = await montar({ registrado: true });
  responder = async () => ({ ok: false });
  await tela.tocar();
  expect(tela.avisos()).toEqual([FALHOU_AO_DESLIGAR]);
  expect(tela.botao()).toEqual(DESLIGAR);
});

it("o Firebase recusa apagar o token: desligar vale do mesmo jeito", async () => {
  firebase.tirarToken.mockImplementation(nunca);
  firebase.apagarToken.mockRejectedValue(new Error("fora do ar"));
  const tela = await montar({ registrado: true });
  await tela.tocar();
  expect(enviados).toEqual(["desligar"]);
  expect(tela.avisos()).toEqual([]);
});
