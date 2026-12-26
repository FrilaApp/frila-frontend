/**
 * Os avisos no navegador, regra a regra: a tela montada de verdade sobre um navegador de mentira (assinatura, trava entre
 * abas, service worker) que fala com as rotas reais e um pote de cookies. Dados sintéticos.
 */
import { act, createElement, type ComponentType } from "react";
import { createMemoryRouter, Outlet, RouterContextProvider, RouterProvider, useLoaderData } from "react-router";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";

import { contextoDaSessao, contextoDoAuth } from "../app/contexto";
import { limpar, limparAoSair } from "../app/pwa/assinatura";
import App from "../app/root";
import Avisos from "../app/rotas/avisos";
import { action as registrar, loader as consultar } from "../app/rotas/avisos-registro";
import Entrar from "../app/rotas/entrar";
import { action as sair } from "../app/rotas/sair";
import { lerAparelhos } from "../app/servidor/push";
import { textos } from "../app/textos/pt-BR";
import { criarJanela, No } from "./dom-minimo";

const mundo = vi.hoisted(() => ({
  conta: "conta-a" as string | null,
  authForaDoAr: false,
  /** token → conta, como o servidor do Frila guarda. */
  donos: new Map<string, string>(),
  pedidos: [] as string[],
  registro: "ok" as "ok" | "falha" | Promise<void>,
  remocaoFalha: false,
  assinatura: null as { numero: number; unsubscribe: () => Promise<boolean> } | null,
  assinaturas: 0,
  recusaCancelar: false,
  rodada: 0,
  avisos: [] as { aberto: boolean; close: () => void }[],
  pote: new Map<string, string>(),
}));

vi.mock("cloudflare:workers", () => ({ env: {} }));
vi.mock("../app/pwa/token-do-push", () => ({
  tirarToken: async () => {
    mundo.assinatura ??= novaAssinatura();
    return tokenDaVez();
  },
}));
vi.mock("../app/servidor/deste-ambiente", () => ({
  apiDoUsuario: (sessao: { usuarioId: string }) => ({
    POST: async (caminho: string, { body }: { body: { token_fcm: string } }) => {
      const operacao = caminho.split("/").pop();
      mundo.pedidos.push(`${operacao} ${sessao.usuarioId}`);
      const falha = { response: { status: 503 } };
      if (operacao === "registrar_dispositivo") {
        if (mundo.registro === "falha") return falha;
        await mundo.registro;
        mundo.donos.set(body.token_fcm, sessao.usuarioId);
        return { data: { vinculo_id: "v-1" }, response: { status: 200 } };
      }
      if (mundo.remocaoFalha) return falha;
      const era = mundo.donos.get(body.token_fcm) === sessao.usuarioId;
      if (era) mundo.donos.delete(body.token_fcm);
      return { data: { removido: era }, response: { status: 200 } };
    },
  }),
  authDesteAmbiente: () => ({ encerrar: async () => ({ ok: true }) }),
  appleEntrarLigado: () => false,
  googleLigadoNesteAmbiente: () => false,
  emailsDeDemonstracao: () => [],
  lerEsperaOtpDiretoDesteAmbiente: async () => undefined,
}));

const t = textos.pwa.avisos;
const CONFIG = { apiKey: "a", projectId: "b", messagingSenderId: "c", appId: "d" };
const tokenDaVez = () => `token-sintetico-da-assinatura-${mundo.assinatura?.numero}-${mundo.rodada}`;
function novaAssinatura() {
  return {
    numero: ++mundo.assinaturas,
    unsubscribe: async () => {
      if (mundo.recusaCancelar) return false;
      mundo.assinatura = null;
      return true;
    },
  };
}
const aviso = () => {
  const novo = { aberto: true, close: () => void (novo.aberto = false) };
  mundo.avisos.push(novo);
};

const cookies = () => [...mundo.pote].map(([nome, valor]) => `${nome}=${valor}`).join("; ");
function guardar(linhas: string[]) {
  for (const linha of linhas) {
    const [par = ""] = linha.split(";");
    const corte = par.indexOf("=");
    if (linha.includes("Max-Age=0")) mundo.pote.delete(par.slice(0, corte));
    else mundo.pote.set(par.slice(0, corte), par.slice(corte + 1));
  }
}
const aparelhosNoPote = () => [...mundo.pote.keys()].filter((nome) => nome.startsWith("frila_aparelho"));

function contexto() {
  const ctx = new RouterContextProvider();
  ctx.set(contextoDaSessao, (mundo.conta ? { acesso: "acesso", usuarioId: mundo.conta, email: null, visitante: null } : null) as never);
  ctx.set(contextoDoAuth, (mundo.authForaDoAr ? "indisponivel" : mundo.conta ? "ok" : "sem_cookie") as never);
  return ctx;
}

/** Pedidos à rede e à trava que ainda não acabaram. É por eles que o teste espera, e não por um número de voltas. */
let emCurso = 0;

/** O `fetch` do navegador: vai à rota de verdade, com os cookies, e guarda os que voltam. */
async function buscar(endereco: string, envio?: RequestInit) {
  expect(endereco).toBe("/app/avisos/registro");
  const request = new Request(`https://frilabr.com${endereco}`, { ...envio, headers: { Cookie: cookies() } });
  const rota = envio ? registrar : consultar;
  const resposta = (await rota({ request, context: contexto() } as never)) as Response;
  guardar(resposta.headers.getSetCookie());
  return resposta;
}
const contado = async (endereco: string, envio?: RequestInit) => {
  emCurso++;
  try {
    return await buscar(endereco, envio);
  } finally {
    emCurso--;
  }
};

/** A trava entre abas: uma de cada vez, e quem desiste antes da vez sai da fila. */
function travas() {
  let fila: Promise<unknown> = Promise.resolve();
  return {
    request: (_nome: string, opcoes: { signal?: AbortSignal }, fazer: () => Promise<unknown>) =>
      new Promise((ok, falha) => {
        let concedida = false;
        emCurso++;
        opcoes.signal?.addEventListener("abort", () => concedida || falha(new DOMException("desistiu", "AbortError")));
        fila = fila.then(async () => {
          if (!opcoes.signal?.aborted) {
            concedida = true;
            await fazer().then(ok, falha);
          }
          emCurso--;
        });
      }),
  };
}

let janela: ReturnType<typeof criarJanela>["janela"];
let documento: No;
const montadas: (() => void)[] = [];

beforeEach(() => {
  Object.assign(mundo, { conta: "conta-a", authForaDoAr: false, registro: "ok", remocaoFalha: false, assinatura: null, assinaturas: 0, recusaCancelar: false, rodada: 0 });
  mundo.donos.clear();
  mundo.pote.clear();
  mundo.pedidos.length = 0;
  mundo.avisos.length = 0;
  ({ janela, documento } = criarJanela("https://frilabr.com/app/avisos", vi.fn()));
  const Notification = { permission: "granted", requestPermission: async () => "granted" };
  const registro = {
    pushManager: { getSubscription: async () => mundo.assinatura },
    getNotifications: async () => mundo.avisos.filter((a) => a.aberto),
  };
  Object.assign(janela, { PushManager: {}, Notification, matchMedia: () => ({ matches: false }) });
  const navigator = { userAgent: "Chrome", maxTouchPoints: 0, locks: travas(), serviceWorker: { getRegistration: async () => registro, ready: Promise.resolve(registro) } };
  for (const [nome, valor] of Object.entries({ window: janela, document: documento, navigator, Notification, HTMLIFrameElement: janela.HTMLIFrameElement, IS_REACT_ACT_ENVIRONMENT: true, fetch: contado })) {
    vi.stubGlobal(nome, valor);
  }
});
afterEach(async () => {
  vi.useRealTimers();
  // O que um teste deixou a caminho acaba antes de o seguinte começar.
  await fecharAbas();
  vi.unstubAllGlobals();
});

const volta = () => act(async () => void (await new Promise((ok) => setImmediate(ok))));
/** Roda o laço até a condição valer, ou até nada estar em curso por `parado` ms. Máquina lenta não desiste no meio. */
async function esperar(condicao: () => boolean, parado: number) {
  let desde = performance.now();
  // Teto só para um teste preso falhar, em vez de o laço seguir depois de o teste acabar.
  const teto = desde + 4000;
  while (!condicao() && performance.now() - desde < parado && performance.now() < teto) {
    await volta();
    if (emCurso > 0) desde = performance.now();
  }
}
/** Deixa assentar o que está a caminho (resposta, cookies, canal entre abas). */
const assentar = () => esperar(() => false, 50);
async function ate(condicao: () => boolean) {
  await esperar(condicao, 1000);
  expect(condicao()).toBe(true);
}

async function montar(rotas: Parameters<typeof createMemoryRouter>[0]) {
  const { createRoot } = await import("react-dom/client");
  const corpo = (documento as unknown as { createElement: (nome: string) => No }).createElement("div");
  const roteador = createMemoryRouter(rotas);
  const raiz = createRoot(corpo as never);
  await act(async () => raiz.render(createElement(RouterProvider, { router: roteador })));
  montadas.push(() => {
    act(() => raiz.unmount());
    roteador.dispose();
  });
  return corpo;
}

/** Fecha as abas e espera o que elas deixaram a caminho, antes de o cenário mudar. */
async function fecharAbas() {
  montadas.splice(0).forEach((desmontar) => desmontar());
  await assentar();
}

/** Uma aba na tela de avisos. */
async function aba() {
  const Tela = () => createElement(Avisos as ComponentType<Record<string, unknown>>, { loaderData: useLoaderData() });
  const corpo = await montar([{ path: "/", Component: Outlet, HydrateFallback: () => null, children: [{ index: true, Component: Tela, loader: () => ({ config: CONFIG }) }] }]);
  const botoes = () => corpo.todos("BUTTON");
  return {
    texto: () => corpo.textContent,
    botoes: () => botoes().map((botao) => botao.textContent),
    tocar: (nome: string) =>
      act(async () => {
        const botao = botoes().find((b) => b.textContent === nome);
        expect(botao, nome).toBeDefined();
        const evento = new Event("click", { bubbles: true });
        Object.defineProperty(evento, "target", { value: botao });
        corpo.dispatchEvent(evento);
      }),
  };
}

/** Uma aba já com os avisos ligados pela conta da sessão. */
async function ligada() {
  const tela = await aba();
  await ate(() => tela.texto().includes(t.desligados));
  await tela.tocar(t.ligar);
  await ate(() => tela.texto().includes(t.ligados));
  return tela;
}

/** O Sair como o navegador faz: a parte dele primeiro, depois o envio, com o campo só se conferiu. */
async function sairDeVerdade(semAssinatura: boolean) {
  const corpo = new URLSearchParams(semAssinatura ? { sem_assinatura: "sim" } : {});
  const request = new Request("https://frilabr.com/app/sair", { method: "POST", headers: { Cookie: cookies() }, body: corpo });
  const resposta = (await sair({ request, context: contexto() } as never).catch((r: unknown) => r)) as Response;
  guardar(resposta.headers.getSetCookie());
  if (resposta.headers.get("Location") === "/entrar") mundo.conta = null;
  return resposta.headers.get("Location");
}

describe("'desligados' só quando não há assinatura", () => {
  it("sem assinatura são desligados, mesmo com cookie de registro sobrando", async () => {
    mundo.pote.set("frila_aparelho_velho", "marca.token-sintetico-antigo-sobrando");
    const tela = await aba();
    await ate(() => tela.texto().includes(t.desligados));
    expect(tela.botoes()).toEqual([t.ligar]);
  });

  it("assinatura que o servidor não confirma é dúvida, com tentar de novo e desligar", async () => {
    await ligada();
    mundo.rodada = 1;
    mundo.registro = "falha";
    const outra = await aba();
    await ate(() => outra.texto().includes(t.duvida));
    expect(outra.texto()).not.toContain(t.desligados);
    expect(outra.botoes()).toEqual([t.tentarDeNovo, t.desligar]);
    mundo.registro = "ok";
    await outra.tocar(t.tentarDeNovo);
    await ate(() => outra.texto().includes(t.ligados));
  });

  it("o navegador não cancela: não diz que desligou, continua oferecendo desligar e não conta com o servidor", async () => {
    const tela = await ligada();
    mundo.recusaCancelar = true;
    mundo.pedidos.length = 0;
    await tela.tocar(t.desligar);
    await ate(() => tela.texto().includes(t.falhouDesligar));
    await assentar();
    expect(tela.texto()).not.toContain(t.desligados);
    expect(tela.botoes()).toContain(t.desligar);
    expect(mundo.pedidos).not.toContain("remover_dispositivo conta-a");
  });

  it("desligar cancela, fecha os avisos à vista e avisa o servidor, cuja falha não muda a tela", async () => {
    const tela = await ligada();
    aviso();
    mundo.remocaoFalha = true;
    await tela.tocar(t.desligar);
    await ate(() => tela.texto().includes(t.desligados));
    await assentar();
    expect(mundo.assinatura).toBeNull();
    expect(mundo.avisos.map((a) => a.aberto)).toEqual([false]);
    expect(mundo.pedidos).toContain("remover_dispositivo conta-a");
    expect(aparelhosNoPote()).toEqual([]);
    expect(tela.texto()).toContain(t.desligados);
    expect(tela.texto()).not.toContain(t.falhouDesligar);
  });

  it("o prazo solta a tela sem afirmar nada: com o registro ainda a caminho é dúvida, e a resposta dele vale depois", async () => {
    let soltar = () => {};
    mundo.registro = new Promise<void>((ok) => (soltar = ok));
    const tela = await aba();
    await ate(() => tela.texto().includes(t.desligados));
    vi.useFakeTimers({ toFake: ["setTimeout", "clearTimeout"] });
    await tela.tocar(t.ligar);
    await ate(() => mundo.pedidos.includes("registrar_dispositivo conta-a"));
    await act(async () => void (await vi.advanceTimersByTimeAsync(20_000)));
    expect(tela.texto()).toContain(t.duvida);
    expect(tela.texto()).toContain(t.demorou);
    expect(tela.texto()).not.toContain(t.desligados);
    soltar();
    await ate(() => tela.texto().includes(t.ligados));
    expect(tela.texto()).not.toContain(t.demorou);
  });
});

describe("'ligados' só com o registro confirmado para esta conta", () => {
  it("ligar grava um cookie por registro, com nome que não traz o token", async () => {
    await ligada();
    expect(mundo.donos.get(tokenDaVez())).toBe("conta-a");
    const [nome = ""] = aparelhosNoPote();
    expect(aparelhosNoPote()).toHaveLength(1);
    expect(nome).toMatch(/^frila_aparelho_[0-9a-f-]{36}$/);
    expect(mundo.pote.get(nome)).toContain(tokenDaVez());
    expect(mundo.pote.get(nome)).not.toContain("conta-a");
  });

  it("o registro falha ao ligar: cancela a assinatura e diz que não ligou", async () => {
    mundo.registro = "falha";
    const tela = await aba();
    await ate(() => tela.texto().includes(t.desligados));
    await tela.tocar(t.ligar);
    await ate(() => tela.texto().includes(t.falhou));
    expect(mundo.assinatura).toBeNull();
    expect(tela.texto()).not.toContain(t.ligados);
    expect(tela.texto()).toContain(t.desligados);
  });

  it("o registro falha e o navegador não cancela: fica em dúvida", async () => {
    mundo.registro = "falha";
    mundo.recusaCancelar = true;
    const tela = await aba();
    await ate(() => tela.texto().includes(t.desligados));
    await tela.tocar(t.ligar);
    await ate(() => tela.texto().includes(t.duvida));
    expect(tela.texto()).not.toContain(t.desligados);
    expect(tela.texto()).not.toContain(t.ligados);
  });

  it("assinatura de outra conta é cancelada, sem registrar para quem abriu", async () => {
    await ligada();
    await fecharAbas();
    mundo.conta = "conta-b";
    mundo.pedidos.length = 0;
    const tela = await aba();
    await ate(() => tela.texto().includes(t.desligados));
    expect(tela.texto()).not.toContain(t.ligados);
    expect(mundo.assinatura).toBeNull();
    expect(mundo.pedidos).toEqual([]);
  });

  it("outra conta e o navegador não cancela: dúvida, nunca ligados", async () => {
    await ligada();
    await fecharAbas();
    mundo.conta = "conta-b";
    mundo.recusaCancelar = true;
    const tela = await aba();
    await ate(() => tela.texto().includes(t.duvida));
    expect(tela.texto()).not.toContain(t.ligados);
  });

  it("mesma conta, mesmo token e a renovação falha: continua ligados, e renova uma vez por visita", async () => {
    await ligada();
    await fecharAbas();
    mundo.registro = "falha";
    mundo.pedidos.length = 0;
    const tela = await aba();
    await ate(() => tela.texto().includes(t.ligados));
    act(() => void janela.dispatchEvent(new Event("focus")));
    await assentar();
    expect(tela.texto()).toContain(t.ligados);
    expect(mundo.pedidos).toEqual(["registrar_dispositivo conta-a"]);
  });

  it("o token mudou: só diz ligados depois de registrar o novo, e o cookie velho sai", async () => {
    await ligada();
    await fecharAbas();
    const [velho = ""] = aparelhosNoPote();
    mundo.rodada = 1;
    const tela = await aba();
    await ate(() => tela.texto().includes(t.ligados));
    expect(mundo.donos.get(tokenDaVez())).toBe("conta-a");
    expect(aparelhosNoPote()).toHaveLength(1);
    expect(aparelhosNoPote()).not.toContain(velho);
  });

  it("a remoção de um registro antigo, respondida tarde, não apaga o cookie do novo", async () => {
    await ligada();
    const doAntigo = new Request("https://frilabr.com/app/avisos/registro", { method: "POST", headers: { Cookie: cookies() }, body: new URLSearchParams({ intencao: "desligar" }) });
    const resposta = (await registrar({ request: doAntigo, context: contexto() } as never)) as Response;
    mundo.rodada = 1;
    await buscar("/app/avisos/registro", { method: "POST", body: new URLSearchParams({ intencao: "registrar", token_fcm: tokenDaVez() }) });
    const [novo] = aparelhosNoPote().filter((nome) => mundo.pote.get(nome)?.includes(tokenDaVez()));
    guardar(resposta.headers.getSetCookie());
    expect(aparelhosNoPote()).toEqual([novo]);
  });
});

describe("A sai e B entra no mesmo navegador: nada de A chega a B", () => {
  it("Sair com a trava livre: cancela, fecha os avisos, tira o aparelho de A e B começa desligada", async () => {
    await ligada();
    await fecharAbas();
    aviso();
    const conferiu = await limparAoSair();
    expect(conferiu).toBe(true);
    expect(mundo.assinatura).toBeNull();
    expect(mundo.avisos.map((a) => a.aberto)).toEqual([false]);
    expect(await sairDeVerdade(conferiu)).toBe("/entrar");
    mundo.conta = "conta-b";
    const tela = await aba();
    await ate(() => tela.texto().includes(t.desligados));
    expect([...mundo.donos.values()]).toEqual([]);
    expect(aparelhosNoPote()).toEqual([]);
  });

  it("trava presa por 2 s: o Sair vai sem o campo, o servidor exige a remoção e a tela de Entrar cancela na vez dela", async () => {
    await ligada();
    await fecharAbas();
    let soltar: (() => void) | null = null;
    void navigator.locks.request("frila-avisos", {}, () => new Promise<void>((ok) => (soltar = ok)));
    await ate(() => soltar !== null);
    vi.useFakeTimers({ toFake: ["setTimeout", "clearTimeout"] });
    let conferiu: boolean | undefined;
    void limparAoSair().then((valor) => (conferiu = valor));
    await vi.advanceTimersByTimeAsync(2000);
    expect(conferiu).toBe(false);
    expect(mundo.assinatura).not.toBeNull();
    // Sem o campo vale o A4: a remoção que falha segura o Sair.
    mundo.remocaoFalha = true;
    expect(await sairDeVerdade(false)).toMatch(/\/app\/\?sair=falhou$/);
    expect(mundo.conta).toBe("conta-a");
    mundo.remocaoFalha = false;
    expect(await sairDeVerdade(false)).toBe("/entrar");
    const limpeza = limpar("entrar");
    (soltar as unknown as () => void)();
    await limpeza;
    expect(mundo.assinatura).toBeNull();
    expect([...mundo.donos.values()]).toEqual([]);
  });

  it("o navegador não cancela: o Sair não leva o campo", async () => {
    await ligada();
    mundo.recusaCancelar = true;
    expect(await limparAoSair()).toBe(false);
  });

  it("com o campo, a remoção que falha não segura o Sair, e os cookies saem", async () => {
    await ligada();
    mundo.remocaoFalha = true;
    mundo.pedidos.length = 0;
    expect(await sairDeVerdade(true)).toBe("/entrar");
    expect(mundo.pedidos).toEqual(["remover_dispositivo conta-a"]);
    expect(aparelhosNoPote()).toEqual([]);
  });

  it("a sessão de A venceu sem Sair: a tela de Entrar cancela o que sobrou", async () => {
    await ligada();
    await fecharAbas();
    mundo.conta = null;
    await montar([{ path: "/", Component: () => createElement(Entrar as ComponentType<Record<string, unknown>>, { loaderData: {} }) }]);
    await ate(() => mundo.assinatura === null);
  });

  it("B entra sem passar pela tela de Entrar: a web aberta com sessão cancela a assinatura de A", async () => {
    await ligada();
    await fecharAbas();
    mundo.conta = "conta-b";
    await montar([{ id: "root", path: "/", Component: App, HydrateFallback: () => null, loader: () => ({ aparencia: "claro" }) }]);
    await ate(() => mundo.assinatura === null);
  });

  it("com sessão da própria conta, nada é cancelado; a tela de Entrar não toca; Auth fora do ar não prova saída", async () => {
    await ligada();
    await limpar("abrir");
    await limpar("entrar");
    mundo.authForaDoAr = true;
    mundo.conta = null;
    await limpar("entrar");
    await limpar("abrir");
    expect(mundo.assinatura).not.toBeNull();
  });
});

describe("duas abas", () => {
  it("liga numa e desliga na outra: nenhuma fica em 'ligados' falso", async () => {
    const primeira = await aba();
    const segunda = await aba();
    await ate(() => primeira.texto().includes(t.desligados) && segunda.texto().includes(t.desligados));
    await primeira.tocar(t.ligar);
    await ate(() => primeira.texto().includes(t.ligados) && segunda.texto().includes(t.ligados));
    await segunda.tocar(t.desligar);
    await ate(() => segunda.texto().includes(t.desligados) && primeira.texto().includes(t.desligados));
    await assentar();
    expect(primeira.texto()).not.toContain(t.ligados);
    expect(mundo.assinatura).toBeNull();
  });

  it("a limpeza de uma aba espera o ligar da outra acabar, e não desfaz o que ela ligou", async () => {
    let soltar = () => {};
    mundo.registro = new Promise<void>((ok) => (soltar = ok));
    const tela = await aba();
    await ate(() => tela.texto().includes(t.desligados));
    await tela.tocar(t.ligar);
    await ate(() => mundo.pedidos.includes("registrar_dispositivo conta-a"));
    const limpeza = limpar("abrir");
    for (let i = 0; i < 40; i++) await volta();
    expect(mundo.assinatura).not.toBeNull();
    soltar();
    await limpeza;
    await ate(() => tela.texto().includes(t.ligados));
    expect(mundo.assinatura).not.toBeNull();
  });

  it("o navegador que não cancela não faz as abas tentarem sem parar", async () => {
    await ligada();
    await fecharAbas();
    mundo.conta = "conta-b";
    let tentativas = 0;
    Object.assign(mundo.assinatura ?? {}, { unsubscribe: async () => (tentativas++, false) });
    await aba();
    await aba();
    await assentar();
    await assentar();
    expect(tentativas).toBeLessThanOrEqual(2);
  });
});

describe("o nome antigo do cookie (transição)", () => {
  const pedido = (cookie: string) => new Request("https://frilabr.com/app/sair", { headers: { Cookie: cookie } });

  it("é lido para o Sair remover o aparelho, e nunca vale como registro de uma conta", async () => {
    const token = "token-sintetico-do-nome-antigo";
    expect(lerAparelhos(pedido(`frila_aparelho=${token}`))).toEqual([{ nome: "frila_aparelho", marca: "", token }]);
    mundo.pote.set("frila_aparelho", token);
    expect(await (await buscar("/app/avisos/registro")).json()).toEqual({ sessao: "sim", meu: false });
    mundo.pedidos.length = 0;
    expect(await sairDeVerdade(false)).toBe("/entrar");
    expect(mundo.pedidos).toEqual(["remover_dispositivo conta-a"]);
    expect(aparelhosNoPote()).toEqual([]);
  });
});
