/**
 * Os avisos no navegador, regra a regra: a tela montada de verdade sobre um navegador de mentira (assinatura, trava entre
 * abas, service worker) que fala com as rotas reais e um pote de cookies. Dados sintéticos.
 */
import { act, createElement, type ComponentType } from "react";
import { createMemoryRouter, Outlet, RouterContextProvider, RouterProvider, useLoaderData } from "react-router";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";

import { contextoDaSessao, contextoDoAuth } from "../app/contexto";
import { conferir, desligar, ligar, limpar, limparAoSair } from "../app/pwa/assinatura";
import App, { loader as carregarRaiz } from "../app/root";
import Avisos, { loader as carregarAvisos } from "../app/rotas/avisos";
import { action as registrar, loader as consultar } from "../app/rotas/avisos-registro";
import Entrar from "../app/rotas/entrar";
import { action as sair } from "../app/rotas/sair";
import { lerAparelhos, marcaDaConta } from "../app/servidor/push";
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
  assinatura: null as { numero: number; endpoint: string; unsubscribe: () => Promise<boolean> } | null,
  assinaturas: 0,
  recusaCancelar: false,
  rodada: 0,
  /** O token demora até o teste soltar. */
  demoraDoToken: Promise.resolve() as Promise<void>,
  tokensPedidos: 0,
  semRede: false,
  /** O tempo que a tela leva para reler os dados dela. */
  demoraDaTela: Promise.resolve() as Promise<void>,
  /** O navegador não deixa ler a assinatura. */
  semLeitura: false,
  /** Consultas à rota de registro (quem está na sessão), as que caem pelo número e quanto demoram. */
  consultas: 0,
  consultasQueCaem: [] as number[],
  demoraDaConsulta: Promise.resolve() as Promise<void>,
  /** O que a web mandou à rota de registro. */
  envios: [] as string[],
  avisos: [] as { aberto: boolean; close: () => void }[],
  pote: new Map<string, string>(),
}));

const worker = vi.hoisted(() => ({ env: {} as Record<string, string> }));
const COM_AVISOS = { FIREBASE_WEB_API_KEY: "a", FIREBASE_PROJECT_ID: "b", FIREBASE_MESSAGING_SENDER_ID: "c", FIREBASE_WEB_APP_ID: "d" };
vi.mock("cloudflare:workers", () => worker);
vi.mock("../app/pwa/token-do-push", () => ({
  tirarToken: async () => {
    mundo.assinatura ??= novaAssinatura();
    mundo.tokensPedidos++;
    await mundo.demoraDoToken;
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
const tokenDaVez = () => `token-sintetico-da-assinatura-${mundo.assinatura?.numero}-${mundo.rodada}`;
function novaAssinatura() {
  const numero = ++mundo.assinaturas;
  return {
    numero,
    endpoint: `https://push.sintetico/${numero}`,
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
    if (envio) mundo.envios.push((envio.body as URLSearchParams).get("intencao") ?? "");
    const numero = envio ? 0 : ++mundo.consultas;
    if (mundo.semRede || mundo.consultasQueCaem.includes(numero)) throw new TypeError("Failed to fetch");
    if (!envio) await mundo.demoraDaConsulta;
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
/** O que ficou no `localStorage` do navegador de teste. */
const guardado = new Map<string, string>();
let roteadorDaAba: ReturnType<typeof createMemoryRouter>;
let documento: No;
const montadas: (() => void)[] = [];

beforeEach(() => {
  Object.assign(mundo, { conta: "conta-a", authForaDoAr: false, registro: "ok", remocaoFalha: false, assinatura: null, recusaCancelar: false, rodada: 0, demoraDoToken: Promise.resolve(), tokensPedidos: 0, semRede: false, semLeitura: false, consultas: 0, consultasQueCaem: [], demoraDaConsulta: Promise.resolve(), demoraDaTela: Promise.resolve() });
  mundo.envios.length = 0;
  emCurso = 0;
  mundo.donos.clear();
  mundo.pote.clear();
  mundo.pedidos.length = 0;
  mundo.avisos.length = 0;
  ({ janela, documento } = criarJanela("https://frilabr.com/app/avisos", vi.fn()));
  const Notification = { permission: "granted", requestPermission: async () => "granted" };
  const registro = {
    pushManager: {
      getSubscription: async () => {
        if (mundo.semLeitura) throw new Error("sem leitura");
        return mundo.assinatura;
      },
    },
    getNotifications: async () => mundo.avisos.filter((a) => a.aberto),
  };
  Object.assign(janela, { PushManager: {}, Notification, matchMedia: () => ({ matches: false }) });
  guardado.clear();
  worker.env = { ...COM_AVISOS };
  vi.stubGlobal("localStorage", {
    getItem: (chave: string) => guardado.get(chave) ?? null,
    setItem: (chave: string, valor: string) => void guardado.set(chave, valor),
    removeItem: (chave: string) => void guardado.delete(chave),
  });
  // No navegador, `visibilitychange` nasce no documento e sobe até a janela; o DOM de teste não faz essa subida.
  (documento as unknown as EventTarget).addEventListener("visibilitychange", () => janela.dispatchEvent(new Event("visibilitychange")));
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
  // Estourar o teto é falha: algo ficou preso, e seguir calado provaria o que não aconteceu.
  if (performance.now() >= teto) throw new Error("o que estava a caminho não acabou em 4 s");
}
/** Deixa assentar o que está a caminho (resposta, cookies, canal entre abas). */
const assentar = () => esperar(() => false, 50);
async function ate(condicao: () => boolean) {
  await esperar(condicao, 1000);
  expect(condicao()).toBe(true);
}

async function montar(rotas: Parameters<typeof createMemoryRouter>[0], inicio = "/") {
  const { createRoot } = await import("react-dom/client");
  const corpo = (documento as unknown as { createElement: (nome: string) => No }).createElement("div");
  const roteador = createMemoryRouter(rotas, { initialEntries: [inicio] });
  roteadorDaAba = roteador;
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

/** O evento como o navegador o dispara: `visibilitychange` no documento, os outros na janela. */
const disparar = (evento: string) => act(async () => void (evento === "visibilitychange" ? (documento as unknown as EventTarget) : janela).dispatchEvent(new Event(evento)));

/** A web aberta num endereço, com a raiz de verdade: é ela que limpa o que sobrou. */
const abrirAWeb = (endereco: "/" | "/entrar") =>
  montar(
    [
      {
        id: "root",
        path: "/",
        Component: App,
        HydrateFallback: () => null,
        // Os mesmos campos da raiz de verdade: a sessão, e se o servidor tem os avisos do navegador.
        loader: () => ({ aparencia: "claro", ...(mundo.conta ? {} : { semSessao: true }), ...(worker.env.FIREBASE_WEB_APP_ID ? { avisos: true } : {}) }),
        children: [{ path: "entrar", Component: () => createElement(Entrar as ComponentType<Record<string, unknown>>, { loaderData: {} }) }],
      },
    ],
    endereco,
  );

/** Uma aba na tela de avisos. */
async function aba() {
  const Tela = () => createElement(Avisos as ComponentType<Record<string, unknown>>, { loaderData: useLoaderData() });
  const corpo = await montar([{ path: "/", Component: Outlet, HydrateFallback: () => null, children: [{ index: true, Component: Tela, loader: async () => (await mundo.demoraDaTela, carregarAvisos({ context: contexto(), request: new Request("https://frilabr.com/app/avisos") } as never)) }] }]);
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
    await buscar("/app/avisos/registro", { method: "POST", body: new URLSearchParams({ intencao: "registrar", marca: await marcaDaConta("conta-a"), token_fcm: tokenDaVez() }) });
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
    const limpeza = limpar();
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
    await abrirAWeb("/entrar");
    await ate(() => mundo.assinatura === null);
  });

  it("B entra sem passar pela tela de Entrar: a web aberta com sessão cancela a assinatura de A", async () => {
    await ligada();
    await fecharAbas();
    mundo.conta = "conta-b";
    await abrirAWeb("/");
    await ate(() => mundo.assinatura === null);
  });

  it("com sessão da própria conta, nada é cancelado; a tela de Entrar não toca; Auth fora do ar não prova saída", async () => {
    await ligada();
    await limpar();
    await limpar();
    mundo.authForaDoAr = true;
    mundo.conta = null;
    await limpar();
    await limpar();
    expect(mundo.assinatura).not.toBeNull();
  });
});

describe("o pedido leva a conta que a tela mostrava", () => {
  /** Segura o token; devolve como esperar o pedido dele, trocar a sessão para B e soltar. */
  function tokenDemorado() {
    let soltar = () => {};
    mundo.demoraDoToken = new Promise<void>((ok) => (soltar = ok));
    const antes = mundo.tokensPedidos;
    return async () => {
      await ate(() => mundo.tokensPedidos > antes);
      mundo.conta = "conta-b";
      mundo.pedidos.length = 0;
      mundo.envios.length = 0;
      soltar();
      await assentar();
    };
  }
  const nadaParaB = (tela: Awaited<ReturnType<typeof aba>>) => {
    expect(mundo.pedidos).not.toContain("registrar_dispositivo conta-b");
    expect([...mundo.donos.values()]).not.toContain("conta-b");
    expect(mundo.assinatura).toBeNull();
    expect(tela.texto()).not.toContain(t.ligados);
    expect(tela.texto()).toContain(t.desligados);
  };

  it("A toca Ligar, o token demora e B entra: nada é registrado para B", async () => {
    const tela = await aba();
    await ate(() => tela.texto().includes(t.desligados));
    const entraB = tokenDemorado();
    await tela.tocar(t.ligar);
    await entraB();
    // A aba confere antes de enviar: o token da conta antiga nem sai do navegador.
    expect(mundo.envios).not.toContain("registrar");
    expect(mundo.pedidos).toEqual([]);
    expect(aparelhosNoPote()).toEqual([]);
    nadaParaB(tela);
  });

  it("B ligou neste navegador: a aba de A não segue 'ligados' enquanto relê os dados dela", async () => {
    const tela = await ligada();
    let soltar = () => {};
    mundo.demoraDaTela = new Promise<void>((ok) => (soltar = ok));
    mundo.conta = "conta-b";
    await buscar("/app/avisos/registro", { method: "POST", body: new URLSearchParams({ intencao: "registrar", marca: await marcaDaConta("conta-b"), token_fcm: tokenDaVez() }) });
    const deB = mundo.assinatura;
    await act(async () => void janela.dispatchEvent(new Event("focus")));
    await assentar();
    expect(tela.texto()).not.toContain(t.ligados);
    expect(mundo.assinatura).toBe(deB);
    soltar();
    await ate(() => tela.texto().includes(t.ligados));
  });

  it("o mesmo na renovação: entre abrir a tela de A e registrar, B entra", async () => {
    await ligada();
    await fecharAbas();
    const entraB = tokenDemorado();
    const tela = await aba();
    await entraB();
    nadaParaB(tela);
  });

  it("sem a tela para reler, o que a aba de A criou não fica para B", async () => {
    mundo.conta = "conta-b";
    expect(await ligar({ apiKey: "a", projectId: "b", messagingSenderId: "c", appId: "d" }, await marcaDaConta("conta-a"))).toBe("outra_conta");
    expect(mundo.assinatura).toBeNull();
    expect(mundo.pedidos).toEqual([]);
  });

  it("o Worker recusa o pedido com a marca de outra conta, sem registrar nem gravar cookie", async () => {
    for (const intencao of ["registrar", "conferir"]) {
      const request = new Request("https://frilabr.com/app/avisos/registro", { method: "POST", body: new URLSearchParams({ intencao, marca: await marcaDaConta("conta-a"), token_fcm: "token-sintetico-de-uma-aba-antiga" }) });
      mundo.conta = "conta-b";
      const resposta = (await registrar({ request, context: contexto() } as never)) as Response;
      expect(await resposta.json()).toEqual({ estado: "outra_conta" });
      expect(resposta.headers.getSetCookie()).toEqual([]);
    }
    expect(mundo.pedidos).toEqual([]);
  });

  it("a aba velha de A não desfaz o que B ligou neste navegador", async () => {
    const velha = await aba();
    await ate(() => velha.texto().includes(t.desligados));
    mundo.conta = "conta-b";
    // B liga em outra aba; a de A não fica sabendo.
    mundo.assinatura = novaAssinatura();
    await buscar("/app/avisos/registro", { method: "POST", body: new URLSearchParams({ intencao: "registrar", marca: await marcaDaConta("conta-b"), token_fcm: tokenDaVez() }) });
    const deB = mundo.assinatura;
    await velha.tocar(t.ligar);
    await assentar();
    expect(mundo.assinatura).toBe(deB);
    expect(mundo.donos.get(tokenDaVez())).toBe("conta-b");
  });
});

describe("a confirmação vale só para aquela assinatura", () => {
  const focar = () => act(async () => void janela.dispatchEvent(new Event("focus")));

  it("sem rede é dúvida, mesmo com a mesma assinatura, e volta a ligados quando a rede volta", async () => {
    const tela = await ligada();
    mundo.semRede = true;
    await focar();
    await assentar();
    expect(tela.texto()).toContain(t.duvida);
    expect(tela.texto()).not.toContain(t.ligados);
    expect(mundo.assinatura).not.toBeNull();
    mundo.semRede = false;
    await act(async () => void janela.dispatchEvent(new Event("online")));
    await ate(() => tela.texto().includes(t.ligados));
  });

  it("sem conseguir ler a assinatura, não continua afirmando ligados", async () => {
    const tela = await ligada();
    mundo.semLeitura = true;
    await tela.tocar(t.desligar);
    await assentar();
    // Logo depois do toque, antes de qualquer releitura.
    expect(tela.texto()).toContain(t.duvida);
    expect(tela.texto()).not.toContain(t.ligados);
    mundo.semLeitura = false;
    expect(tela.texto()).toContain(t.falhouDesligar);
    mundo.semLeitura = true;
    await focar();
    await assentar();
    expect(tela.texto()).toContain(t.duvida);
    expect(tela.texto()).not.toContain(t.ligados);
    // Ao abrir a tela sem leitura, também é dúvida, e não "Conferindo" para sempre.
    const nova = await aba();
    await ate(() => nova.texto().includes(t.duvida));
    mundo.semLeitura = false;
  });

  it("sem rede e com outra assinatura, que esta aba não confirmou, é dúvida", async () => {
    const tela = await ligada();
    mundo.semRede = true;
    mundo.assinatura = novaAssinatura();
    await focar();
    await assentar();
    expect(tela.texto()).toContain(t.duvida);
    expect(tela.texto()).not.toContain(t.ligados);
  });
});

describe("limites", () => {
  const enviar = async (token: string) => {
    const request = new Request("https://frilabr.com/app/avisos/registro", { method: "POST", body: new URLSearchParams({ intencao: "registrar", marca: await marcaDaConta("conta-a"), token_fcm: token }) });
    return (await registrar({ request, context: contexto() } as never)) as Response;
  };

  it("token que não cabe no cookie não é registrado: não deu para ligar", async () => {
    const resposta = await enviar("a".repeat(3901));
    expect(await resposta.json()).toEqual({ estado: "duvida" });
    expect(resposta.headers.getSetCookie()).toEqual([]);
    expect(mundo.pedidos).toEqual([]);
    const [cookie = ""] = (await enviar("a".repeat(3900))).headers.getSetCookie();
    expect(cookie.split(";")[0]?.length).toBeLessThanOrEqual(4096);
  });

  it("cookies plantados não viram muitas chamadas de remoção, e o registro da conta está entre os removidos", async () => {
    await ligada();
    await fecharAbas();
    const doRegistro = mundo.assinatura ? tokenDaVez() : "";
    // Os plantados vêm antes no cabeçalho, como os de um caminho mais longo.
    const verdadeiros = [...mundo.pote];
    mundo.pote.clear();
    for (let i = 0; i < 30; i++) mundo.pote.set(`frila_aparelho_plantado${i}`, `marca.token-sintetico-plantado-numero-${i}`);
    for (const [nome, valor] of verdadeiros) mundo.pote.set(nome, valor);
    mundo.pedidos.length = 0;
    expect(await sairDeVerdade(false)).toBe("/entrar");
    expect(mundo.pedidos.length).toBeLessThanOrEqual(5);
    expect(mundo.donos.has(doRegistro)).toBe(false);
  });
});

describe("a limpeza ao abrir a web", () => {
  it.each(["focus", "online", "visibilitychange"])("que falhou na primeira vez se repete quando chega %s", async (evento) => {
    await ligada();
    await fecharAbas();
    mundo.conta = "conta-b";
    mundo.semRede = true;
    await abrirAWeb("/");
    await assentar();
    expect(mundo.assinatura).not.toBeNull();
    mundo.semRede = false;
    await disparar(evento);
    await ate(() => mundo.assinatura === null);
  });
});

/**
 * A regra: só o "não é", dito pelo servidor, tira uma assinatura que já existia. "Não sei" nunca tira e nunca diz ligados
 * nem desligados. O que a própria operação criou, ela pode desfazer. Desligar é o pedido da pessoa e tira sempre.
 */
describe("as três respostas do servidor × cada ação", () => {
  const CONFIG = { apiKey: "a", projectId: "b", messagingSenderId: "c", appId: "d" };
  type Resposta = "desta" | "nao" | "nao_sei";
  type Acao = "ligar" | "renovar" | "abrir" | "entrar" | "desligar";
  const fazer: Record<Acao, () => Promise<unknown>> = {
    ligar: async () => ligar(CONFIG, await marcaDaConta("conta-a")),
    renovar: async () => conferir(CONFIG, "registrar", await marcaDaConta("conta-a")),
    abrir: () => abrirAWeb("/").then(assentar),
    entrar: () => abrirAWeb("/entrar").then(assentar),
    desligar: async () => desligar(await marcaDaConta("conta-a")),
  };

  it.each<[Acao, Resposta, "já havia" | "não havia", "fica" | "não sobra", string | undefined]>([
    ["ligar", "desta", "já havia", "fica", "ligado"],
    ["ligar", "nao", "já havia", "não sobra", "outra_conta"],
    ["ligar", "nao_sei", "já havia", "fica", "duvida"],
    ["ligar", "desta", "não havia", "fica", "ligado"],
    ["ligar", "nao", "não havia", "não sobra", "outra_conta"],
    ["ligar", "nao_sei", "não havia", "não sobra", "desligado"],
    ["renovar", "desta", "já havia", "fica", "ligado"],
    ["renovar", "nao", "já havia", "não sobra", "outra_conta"],
    ["renovar", "nao_sei", "já havia", "fica", "duvida"],
    ["abrir", "desta", "já havia", "fica", undefined],
    ["abrir", "nao", "já havia", "não sobra", undefined],
    ["abrir", "nao_sei", "já havia", "fica", undefined],
    ["entrar", "desta", "já havia", "fica", undefined],
    ["entrar", "nao", "já havia", "não sobra", undefined],
    ["entrar", "nao_sei", "já havia", "fica", undefined],
    ["desligar", "desta", "já havia", "não sobra", "desligado"],
    ["desligar", "nao", "já havia", "não sobra", "desligado"],
    ["desligar", "nao_sei", "já havia", "não sobra", "desligado"],
  ])("%s, servidor diz %s, assinatura %s: %s", async (acao, resposta, antes, depois, situacao) => {
    if (antes === "já havia") {
      await ligada();
      await fecharAbas();
    }
    // "Não é": na tela de Entrar ninguém está na sessão; nas outras, quem está é B, sem registro neste navegador.
    if (resposta === "nao") mundo.conta = acao === "entrar" ? null : "conta-b";
    if (resposta === "nao_sei") mundo.semRede = true;
    const retorno = await fazer[acao]();
    await assentar();
    expect(mundo.assinatura === null ? "não sobra" : "fica").toBe(depois);
    if (situacao) expect(retorno).toBe(situacao);
  });
});

describe("os quatro casos da revisão", () => {
  it("aba velha de A: B já ligou, a 1ª consulta confirma B e a 2ª cai: a assinatura de B fica", async () => {
    const velha = await aba();
    await ate(() => velha.texto().includes(t.desligados));
    mundo.conta = "conta-b";
    mundo.assinatura = novaAssinatura();
    await buscar("/app/avisos/registro", { method: "POST", body: new URLSearchParams({ intencao: "registrar", marca: await marcaDaConta("conta-b"), token_fcm: tokenDaVez() }) });
    const deB = mundo.assinatura;
    mundo.consultasQueCaem = [mundo.consultas + 2];
    await velha.tocar(t.ligar);
    await assentar();
    expect(mundo.assinatura).toBe(deB);
  });

  it.each(["focus", "online", "visibilitychange"])("a sessão de A venceu, a consulta da tela de Entrar falha: tenta de novo quando chega %s", async (evento) => {
    await ligada();
    await fecharAbas();
    mundo.conta = null;
    mundo.semRede = true;
    await abrirAWeb("/entrar");
    await assentar();
    expect(mundo.assinatura).not.toBeNull();
    mundo.semRede = false;
    await disparar(evento);
    await ate(() => mundo.assinatura === null);
  });

  it.each(["a web aberta", "a tela de avisos"])("dez focos durante uma consulta lenta, em %s: uma em curso e no máximo uma pendente", async (onde) => {
    await ligada();
    await fecharAbas();
    const tela = onde === "a tela de avisos" ? await aba() : null;
    if (tela) await ate(() => tela.texto().includes(t.ligados));
    // A abertura da web renova o registro uma vez, com as consultas dela; a conta aqui é só a dos focos, depois disso.
    if (!tela) {
      await abrirAWeb("/");
      await assentar();
    }
    let soltar = () => {};
    mundo.demoraDaConsulta = new Promise<void>((ok) => (soltar = ok));
    // Na tela, cada releitura faz duas consultas e um envio "conferir"; na limpeza, uma consulta só.
    const feitas = () => (tela ? mundo.envios.filter((envio) => envio === "conferir").length : mundo.consultas);
    const antes = feitas();
    for (let i = 0; i < 10; i++) await disparar(!tela && i % 2 ? "visibilitychange" : "focus");
    for (let i = 0; i < 40; i++) await volta();
    soltar();
    await assentar();
    expect(feitas() - antes).toBeGreaterThanOrEqual(1);
    expect(feitas() - antes).toBeLessThanOrEqual(2);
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
    const limpeza = limpar();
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
    expect(await (await buscar("/app/avisos/registro")).json()).toMatchObject({ dono: "nao" });
    mundo.pedidos.length = 0;
    expect(await sairDeVerdade(false)).toBe("/entrar");
    expect(mundo.pedidos).toEqual(["remover_dispositivo conta-a"]);
    expect(aparelhosNoPote()).toEqual([]);
  });
});

describe("ao abrir a web logada e ao entrar, o registro se renova sem novo pedido de permissão", () => {
  const registros = () => mundo.pedidos.filter((pedido) => pedido.startsWith("registrar_dispositivo"));
  const pedirPermissao = vi.fn(async () => "granted");
  beforeEach(() => {
    pedirPermissao.mockClear();
    (Notification as unknown as { requestPermission: unknown }).requestPermission = pedirPermissao;
  });
  /** Liga pela tela, fecha as abas e zera o que o servidor viu. */
  async function ligouEFechou() {
    await ligada();
    await fecharAbas();
    mundo.pedidos.length = 0;
  }
  async function saiu() {
    await ligouEFechou();
    await limparAoSair();
    await sairDeVerdade(true);
    expect(mundo.assinatura).toBeNull();
    mundo.pedidos.length = 0;
  }

  it("com a assinatura da própria conta, abrir a web manda o registro de novo", async () => {
    await ligouEFechou();
    await abrirAWeb("/");
    await ate(() => registros().length === 1);
    expect(registros()).toEqual(["registrar_dispositivo conta-a"]);
    expect(pedirPermissao).not.toHaveBeenCalled();
  });

  it("quem ligou antes desta mudança, sem a preferência guardada, também renova", async () => {
    await ligouEFechou();
    guardado.clear();
    await abrirAWeb("/");
    await ate(() => registros().length === 1);
  });

  it("depois do Sair, a mesma conta entra e volta a receber sem tocar em nada", async () => {
    await saiu();
    await abrirAWeb("/entrar");
    await assentar();
    expect(registros()).toEqual([]);
    mundo.conta = "conta-a";
    await act(async () => void roteadorDaAba.revalidate());
    // O fim é a resposta chegar com o cookie do registro, e não o servidor receber o pedido.
    await ate(() => aparelhosNoPote().length === 1);
    expect(registros()).toEqual(["registrar_dispositivo conta-a"]);
    expect(mundo.assinatura).not.toBeNull();
    expect(mundo.donos.get(tokenDaVez())).toBe("conta-a");
    expect(pedirPermissao).not.toHaveBeenCalled();
  });

  it("outra conta no mesmo navegador não passa a receber porque a primeira tinha ligado", async () => {
    await saiu();
    const antes = mundo.tokensPedidos;
    mundo.conta = "conta-b";
    await abrirAWeb("/");
    await assentar();
    expect(registros()).toEqual([]);
    expect(mundo.assinatura).toBeNull();
    expect(mundo.tokensPedidos).toBe(antes);
  });

  it("quem desligou não é religado, mesmo que o servidor não tenha sabido", async () => {
    await ligouEFechou();
    mundo.semRede = true;
    await desligar(await marcaDaConta("conta-a"));
    mundo.semRede = false;
    const antes = mundo.tokensPedidos;
    await abrirAWeb("/");
    await assentar();
    expect(mundo.assinatura).toBeNull();
    expect(mundo.tokensPedidos).toBe(antes);
    expect(registros()).toEqual([]);
  });

  it.each(["default", "denied"])("com a permissão em %s, nada é pedido nem registrado", async (permissao) => {
    await saiu();
    (Notification as unknown as { permission: string }).permission = permissao;
    mundo.conta = "conta-a";
    const antes = mundo.tokensPedidos;
    await abrirAWeb("/");
    await assentar();
    expect(registros()).toEqual([]);
    expect(mundo.tokensPedidos).toBe(antes);
    expect(pedirPermissao).not.toHaveBeenCalled();
  });

  it("quem nunca ligou neste navegador não ganha assinatura, mesmo com a permissão dada", async () => {
    await abrirAWeb("/");
    await assentar();
    expect(mundo.assinatura).toBeNull();
    expect(mundo.tokensPedidos).toBe(0);
  });

  it("sem sessão não há registro", async () => {
    await saiu();
    await abrirAWeb("/");
    await assentar();
    expect(registros()).toEqual([]);
    expect(mundo.assinatura).toBeNull();
  });

  it("se o registro falha, a assinatura recém-feita não fica, e a próxima abertura tenta de novo", async () => {
    await saiu();
    mundo.conta = "conta-a";
    mundo.registro = "falha";
    await abrirAWeb("/");
    await ate(() => registros().length === 1);
    await assentar();
    expect(mundo.assinatura).toBeNull();
    await fecharAbas();
    mundo.registro = "ok";
    await abrirAWeb("/");
    await ate(() => mundo.assinatura !== null && registros().length === 2);
  });
});

describe("o que o navegador guarda de quem ligou", () => {
  const valor = () => [...guardado.values()].join(" ");

  it("é um resumo com um sorteio deste navegador: sem o id e sem a marca da conta, e diferente a cada vez", async () => {
    await ligada();
    await ate(() => guardado.size === 1);
    const primeiro = valor();
    expect(primeiro).not.toContain("conta-a");
    expect(primeiro).not.toContain(await marcaDaConta("conta-a"));
    expect(Object.keys(JSON.parse(primeiro)).sort()).toEqual(["resumo", "sorteio"]);
    await fecharAbas();
    await abrirAWeb("/");
    await ate(() => valor() !== primeiro);
  });

  it("some quando a conta é excluída; no Sair, fica", async () => {
    await ligada();
    await fecharAbas();
    await limparAoSair();
    await sairDeVerdade(true);
    expect(guardado.size).toBe(1);
    const Tela = () => createElement(Entrar as ComponentType<Record<string, unknown>>, { loaderData: { excluida: 0 } });
    await montar([{ path: "/entrar", Component: Tela }], "/entrar");
    await ate(() => guardado.size === 0);
  });

  it.each([["nunca ligou", false], ["tinha ligado", true]])("sem os avisos no servidor, quem %s não gera pedido nem gravação", async (_quem, ligou) => {
    if (ligou) {
      await ligada();
      await fecharAbas();
      await limparAoSair();
      await sairDeVerdade(true);
      mundo.conta = "conta-a";
    }
    worker.env = {};
    mundo.pedidos.length = 0;
    const antes = { consultas: mundo.consultas, tokens: mundo.tokensPedidos, guardado: valor() };
    await abrirAWeb("/");
    await assentar();
    expect({ consultas: mundo.consultas, tokens: mundo.tokensPedidos, guardado: valor() }).toEqual(antes);
    expect(mundo.pedidos).toEqual([]);
    expect(mundo.assinatura).toBeNull();
  });

  it("a raiz só diz que há avisos quando o servidor os tem configurados", async () => {
    const raiz = () => carregarRaiz({ request: new Request("https://frilabr.com/app/"), context: contexto() } as never) as { avisos?: boolean };
    expect(raiz().avisos).toBe(true);
    worker.env = {};
    expect(raiz()).not.toHaveProperty("avisos");
  });
});

it("a frase do Sair só aparece com os avisos ligados neste aparelho: nem antes de ligar, nem depois de desligar", async () => {
  const frase = "Se você sair, os avisos param e voltam quando você entrar de novo. Para parar de vez, desligue aqui.";
  const tela = await aba();
  await ate(() => tela.texto().includes(t.desligados));
  expect(tela.texto()).not.toContain(frase);
  await tela.tocar(t.ligar);
  await ate(() => tela.texto().includes(t.ligados));
  expect(tela.texto()).toContain(frase);
  await tela.tocar(t.desligar);
  await ate(() => tela.texto().includes(t.desligados));
  expect(tela.texto()).not.toContain(frase);
});

it("com os avisos desligados no servidor, a aba aberta antes não registra o aparelho", async () => {
  const tela = await aba();
  await ate(() => tela.texto().includes(t.desligados));
  worker.env = {};
  mundo.pedidos.length = 0;
  await tela.tocar(t.ligar);
  await assentar();
  expect(mundo.pedidos).toEqual([]);
  expect(mundo.assinatura).toBeNull();
  expect(tela.texto()).not.toContain(t.ligados);
});
