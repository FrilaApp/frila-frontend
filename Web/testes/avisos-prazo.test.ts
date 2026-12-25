/**
 * A tela /avisos montada de verdade com IndexedDB, Web Locks, PushManager e duas abas compartilhando o navegador.
 * Cobre prazos, estado local como fonte da verdade e todas as 6 cenas da arquitetura local. Dados sintéticos.
 */
import { act, createElement } from "react";
import { createMemoryRouter, Outlet, RouterProvider, useLoaderData } from "react-router";
import { afterEach, beforeEach, expect, it, vi } from "vitest";

import { criarJanela, type No } from "./dom-minimo";

const firebase = vi.hoisted(() => ({ tirarToken: vi.fn<() => Promise<string>>() }));
vi.mock("cloudflare:workers", () => ({ env: {} }));
vi.mock("../app/pwa/token-do-push", () => firebase);
vi.mock("../app/pwa/navegador", () => ({ usePlataforma: () => "outro" }));
vi.mock("../app/servidor/deste-ambiente", () => ({ apiDoUsuario: () => null }));

const DEMOROU = "Não deu para ligar os avisos a tempo. Tente de novo. Se não resolver, confira a internet ou tente mais tarde.";
const FALHOU = "Não deu para ligar os avisos agora. Tente de novo em instantes.";
const DESLIGADOS = "Os avisos estão desligados neste aparelho.";
const DEMOROU_A_DESLIGAR =
  "Não deu para confirmar que os avisos foram desligados, e eles ainda podem chegar. Tente de novo. Se não resolver, bloqueie as notificações do Frila nos ajustes do navegador ou do aparelho.";
const FALHOU_AO_DESLIGAR =
  "Não deu para desligar os avisos, e eles ainda podem chegar. Tente de novo em instantes. Se não resolver, bloqueie as notificações do Frila nos ajustes do navegador ou do aparelho.";
const DESLIGAR = { nome: "Desligar avisos neste aparelho", apagado: false };

const nunca = () => new Promise<never>(() => {});

async function assentar() {
  for (let i = 0; i < 20; i++) await Promise.resolve();
}

function depois<T>() {
  let soltar: (valor: T) => void = () => {};
  const promessa = new Promise<T>((ok) => (soltar = ok));
  return {
    promessa,
    soltar: (valor: T) =>
      act(async () => {
        soltar(valor);
        await assentar();
      }),
  };
}

type RegistroEnvio = { intencao: string; token?: string; marca?: string };

/** Estado compartilhado entre abas no mesmo navegador: IDB, trava Web Locks, PushSubscription e notificações visíveis. */
function criarNavegador({ permissao = "granted" as NotificationPermission, pedir = async () => "granted" } = {}) {
  const bancos = new Map<string, Map<string, Map<string, unknown>>>();
  let travaAtual = Promise.resolve();
  let assinatura: { endpoint: string; unsubscribe: () => Promise<boolean> } | null = null;
  let proximoEndpoint = 1;
  const fechadas: string[] = [];
  const notificacoesAbertas = [{ tag: "frila-1", close: () => fechadas.push("frila-1") }];

  const indexedDB = {
    open: (nome: string) => {
      let stores = bancos.get(nome);
      const novo = !stores;
      if (!stores) {
        stores = new Map();
        bancos.set(nome, stores);
      }
      const storesDaBase = stores;
      const banco = {
        objectStoreNames: { contains: (s: string) => storesDaBase.has(s) },
        createObjectStore: (s: string) => {
          const mapa = new Map<string, unknown>();
          storesDaBase.set(s, mapa);
          return mapa;
        },
        close: () => {},
        transaction: (s: string) => {
          let txComplete: (() => void) | undefined;
          const mapa = storesDaBase.get(s) ?? new Map<string, unknown>();
          storesDaBase.set(s, mapa);
          const tx = {
            set oncomplete(fn: () => void) {
              txComplete = fn;
            },
            set onerror(_fn: () => void) {},
            objectStore: () => ({
              get: (chave: string) => {
                const req: Record<string, unknown> = {};
                queueMicrotask(() => {
                  const val = mapa.get(chave);
                  req.result = val ? structuredClone(val) : undefined;
                  (req.onsuccess as (() => void) | undefined)?.();
                });
                return req;
              },
              put: (valor: unknown, chave: string) => {
                const req: Record<string, unknown> = {};
                queueMicrotask(() => {
                  mapa.set(chave, structuredClone(valor));
                  (req.onsuccess as (() => void) | undefined)?.();
                  txComplete?.();
                });
                return req;
              },
            }),
          };
          return tx;
        },
      };
      const req: Record<string, unknown> = { result: banco };
      queueMicrotask(() => {
        if (novo) (req.onupgradeneeded as (() => void) | undefined)?.();
        (req.onsuccess as (() => void) | undefined)?.();
      });
      return req;
    },
  };

  const locks = {
    request: async <T>(_nome: string, cb: () => Promise<T>): Promise<T> => {
      const anterior = travaAtual;
      let liberar!: () => void;
      travaAtual = new Promise<void>((ok) => (liberar = ok));
      await anterior;
      try {
        return await cb();
      } finally {
        liberar();
      }
    },
  };

  let cancelarAssinatura = async (sub: { endpoint: string }) => {
    if (assinatura?.endpoint === sub.endpoint) assinatura = null;
    return true;
  };

  const criarAssinatura = () => {
    const sub = { endpoint: `https://push.exemplo/${proximoEndpoint++}`, unsubscribe: () => cancelarAssinatura(sub) };
    assinatura = sub;
    return sub;
  };

  const registration = {
    pushManager: { getSubscription: async () => assinatura },
    getNotifications: async () => [...notificacoesAbertas],
  };

  const Notification = {
    permission: permissao,
    requestPermission: async () => ((Notification.permission = (await pedir()) as NotificationPermission), Notification.permission),
  };

  return {
    indexedDB,
    locks,
    Notification,
    fechadas,
    criarAssinatura,
    setAssinatura: (sub: { endpoint: string; unsubscribe: () => Promise<boolean> } | null) => {
      assinatura = sub;
    },
    getAssinatura: () => assinatura,
    setCancelarAssinatura: (fn: (sub: { endpoint: string }) => Promise<boolean>) => {
      cancelarAssinatura = fn;
    },
    registration,
    lerIdb: async () => {
      const estado = bancos.get("frila-avisos")?.get("estado")?.get("atual");
      return estado ? (structuredClone(estado) as Record<string, unknown>) : null;
    },
    gravarIdb: async (valor: Record<string, unknown>) => {
      const stores = bancos.get("frila-avisos") ?? new Map();
      bancos.set("frila-avisos", stores);
      const loja = stores.get("estado") ?? new Map();
      stores.set("estado", loja);
      loja.set("atual", structuredClone(valor));
    },
  };
}

const desmontagens: Array<() => void> = [];
let Avisos: unknown;
let acertarAvisosNaEntrada: typeof import("../app/pwa/avisos-local")["acertarAvisosNaEntrada"];

beforeEach(async () => {
  vi.resetModules();
  vi.useFakeTimers({ toFake: ["setTimeout", "clearTimeout"] });
  firebase.tirarToken.mockReset();
  Avisos = (await import("../app/rotas/avisos")).default;
  ({ acertarAvisosNaEntrada } = await import("../app/pwa/avisos-local"));
});

afterEach(() => {
  for (const d of desmontagens.splice(0)) d();
  vi.useRealTimers();
  vi.unstubAllGlobals();
});

async function montarTab(
  nav: ReturnType<typeof criarNavegador>,
  opcoes: {
    registrado?: boolean;
    legado?: boolean;
    trocarConta?: string | null;
    responder?: (envio: RegistroEnvio) => Promise<unknown>;
  } = {},
) {
  const { janela, documento, corpo } = criarJanela("https://frilabr.com/app/avisos", vi.fn());
  Object.assign(janela, { PushManager: {}, Notification: nav.Notification });
  const stubs = {
    window: janela,
    document: documento,
    navigator: {
      serviceWorker: { getRegistration: async () => nav.registration },
      locks: nav.locks,
      userAgent: "Chrome",
    },
    indexedDB: nav.indexedDB,
    Notification: nav.Notification,
    HTMLIFrameElement: janela.HTMLIFrameElement,
    IS_REACT_ACT_ENVIRONMENT: true,
    fetch: vi.fn(async () => Response.json({ ok: true })),
  };
  for (const [k, v] of Object.entries(stubs)) vi.stubGlobal(k, v);

  const { createRoot } = await import("react-dom/client");
  const enviados: RegistroEnvio[] = [];
  let noServidor = opcoes.registrado ?? false;
  let responder = opcoes.responder ?? (async () => ({ ok: true }));

  const loader = () => ({
    config: { apiKey: "a", projectId: "b", messagingSenderId: "c", appId: "d" },
    registrado: noServidor,
    legado: opcoes.legado ?? false,
    trocarConta: opcoes.trocarConta ?? null,
  });

  const action = async ({ request }: { request: Request }) => {
    const f = await request.formData();
    const registro: RegistroEnvio = {
      intencao: String(f.get("intencao") ?? "ligar"),
      ...(f.get("token_fcm") ? { token: String(f.get("token_fcm")) } : {}),
      ...(f.get("marca") ? { marca: String(f.get("marca")) } : {}),
    };
    enviados.push(registro);
    const resp = (await responder(registro)) as { ok?: boolean };
    if (resp?.ok) noServidor = registro.intencao === "ligar";
    return resp;
  };

  const Tela = () => createElement(Avisos as never, { loaderData: useLoaderData() } as never);
  const roteador = createMemoryRouter(
    [{ path: "/", Component: Outlet, HydrateFallback: () => null, children: [{ index: true, Component: () => "Início" }, { path: "avisos", Component: Tela, loader, action }] }],
    { initialEntries: ["/avisos"] },
  );
  const raiz = createRoot(corpo as never);
  await act(async () => {
    raiz.render(createElement(RouterProvider, { router: roteador }));
    await assentar();
  });

  const desmontar = () => {
    act(() => raiz.unmount());
    roteador.dispose();
  };
  desmontagens.push(desmontar);

  const botao = () => corpo.todos("BUTTON")[0] as No & { disabled?: boolean };
  const avisos = () => {
    const comAlerta = (no: No): string[] => [...(no.getAttribute("role") === "alert" ? [no.textContent] : []), ...no.childNodes.flatMap(comAlerta)];
    return comAlerta(corpo);
  };

  return {
    desmontar,
    enviados,
    setResponder: (fn: (envio: RegistroEnvio) => Promise<unknown>) => {
      responder = fn;
    },
    noServidor: () => noServidor,
    texto: () => corpo.textContent,
    ir: (caminho: string) =>
      act(async () => {
        await roteador.navigate(caminho);
        await assentar();
      }),
    botao: () => ({ nome: botao().textContent, apagado: botao().hasAttribute("disabled") || botao().disabled === true }),
    avisos,
    tocar: () =>
      act(async () => {
        const evento = new Event("click", { bubbles: true });
        Object.defineProperty(evento, "target", { value: botao() });
        corpo.dispatchEvent(evento);
        await assentar();
      }),
    passar: (ms: number) =>
      act(async () => {
        await vi.advanceTimersByTimeAsync(ms);
        await assentar();
      }),
  };
}

it("o Firebase não responde: aos 20 segundos, diz o que houve e oferece tentar de novo", async () => {
  const nav = criarNavegador();
  firebase.tirarToken.mockImplementation(nunca);
  const tela = await montarTab(nav);
  expect(tela.botao()).toEqual({ nome: "Ligar avisos", apagado: false });
  await tela.tocar();
  await tela.passar(19_900);
  expect(tela.botao()).toEqual({ nome: "Ligando…", apagado: true });
  expect(tela.avisos()).toEqual([]);
  await tela.passar(100);
  expect(tela.botao()).toEqual({ nome: "Tentar de novo", apagado: false });
  expect(tela.avisos()).toEqual([DEMOROU]);

  firebase.tirarToken.mockImplementation(async () => {
    nav.criarAssinatura();
    return "token-novo-com-mais-de-vinte";
  });
  await tela.tocar();
  expect(tela.enviados.map((e) => e.token)).toEqual(["token-novo-com-mais-de-vinte"]);
  expect(tela.avisos()).toEqual([]);
});

it("a resposta que chega depois do prazo com tentativa nova em curso não liga nada", async () => {
  const nav = criarNavegador();
  const primeiro = depois<string>();
  firebase.tirarToken.mockReturnValueOnce(primeiro.promessa).mockImplementation(nunca);
  const tela = await montarTab(nav);
  await tela.tocar();
  await tela.passar(20_000);
  await tela.tocar(); // nova geração iniciou
  await primeiro.soltar("token-atrasado-de-outra-geracao");
  expect(tela.enviados).toEqual([]);
  expect(await nav.lerIdb()).toMatchObject({ ligado: false });
});

it("o servidor do Frila confirma depois do prazo sem nova tentativa: os avisos ligam e a frase some", async () => {
  const nav = criarNavegador();
  const srv = depois<{ ok: boolean }>();
  firebase.tirarToken.mockResolvedValue("token-do-teste-valido-123456");
  const tela = await montarTab(nav, { responder: () => srv.promessa });
  await tela.tocar();
  await tela.passar(20_000);
  expect(tela.avisos()).toEqual([DEMOROU]);
  await srv.soltar({ ok: true });
  expect(tela.texto()).toContain("Os avisos estão ligados neste aparelho.");
  expect(tela.avisos()).toEqual([]);
  expect(tela.botao()).toEqual(DESLIGAR);
});

it("o servidor recusa ao ligar: mostra falha clara", async () => {
  const nav = criarNavegador();
  firebase.tirarToken.mockResolvedValue("token-do-teste-valido-123456");
  const tela = await montarTab(nav, { responder: async () => ({ ok: false }) });
  await tela.tocar();
  expect(tela.avisos()).toEqual([FALHOU]);
  expect(tela.botao()).toEqual({ nome: "Ligar avisos", apagado: false });
});

it("a permissão não conta no prazo de 20s", async () => {
  let permitir: (v: string) => void = () => {};
  const nav = criarNavegador({ permissao: "default", pedir: () => new Promise((ok) => (permitir = ok)) });
  firebase.tirarToken.mockImplementation(nunca);
  const tela = await montarTab(nav);
  await tela.tocar();
  await tela.passar(60_000);
  expect(tela.avisos()).toEqual([]);
  await act(async () => {
    permitir("granted");
    await assentar();
  });
  await tela.passar(19_900);
  expect(tela.avisos()).toEqual([]);
  await tela.passar(100);
  expect(tela.avisos()).toEqual([DEMOROU]);
});

it("navegador com erro de cancelamento mantém pendência e não diz que desligou", async () => {
  const nav = criarNavegador();
  nav.criarAssinatura();
  await nav.gravarIdb({ ligado: true, geracao: 1, marca: "m1-existente", pendencia: null, remocaoPendente: null });
  nav.setCancelarAssinatura(async () => false);
  firebase.tirarToken.mockImplementation(nunca);
  const tela = await montarTab(nav, { registrado: true });
  await tela.tocar();
  expect(tela.avisos()).toEqual([FALHOU_AO_DESLIGAR]);
  expect(tela.botao()).toEqual(DESLIGAR);
  expect(tela.texto()).not.toContain(DESLIGADOS);
  expect(await nav.lerIdb()).toMatchObject({ ligado: false, pendencia: "desligar" });
});

it("Cena 1 (resposta velha com duas abas): resposta tardia de remoção ou registro de A não apaga nem religa B", async () => {
  const nav = criarNavegador();
  nav.criarAssinatura();
  await nav.gravarIdb({ ligado: true, geracao: 1, marca: "marca-a-1234", pendencia: null, remocaoPendente: null });
  firebase.tirarToken.mockImplementation(async () => {
    nav.criarAssinatura();
    return "token-novo-conta-b-123456";
  });

  // Tab A desliga com remoção no servidor presa em voo.
  const remocaoVelha = depois<{ ok: boolean }>();
  const abaA = await montarTab(nav, {
    registrado: true,
    responder: (e) => (e.intencao === "remover_pendente" ? remocaoVelha.promessa : Promise.resolve({ ok: true })),
  });
  await abaA.tocar(); // desliga A: cancela assinatura local e dispara remover_pendente(marca-a-1234)
  expect(abaA.texto()).toContain(DESLIGADOS);
  expect(abaA.enviados.some((e) => e.intencao === "remover_pendente" && e.marca === "marca-a-1234")).toBe(true);

  // Enquanto a resposta de A ainda não chegou, Tab B liga os avisos com marca nova.
  const abaB = await montarTab(nav, { responder: async () => ({ ok: true }) });
  await abaB.tocar();
  const idbAntes = await nav.lerIdb();
  expect(idbAntes).toMatchObject({ ligado: true });
  const marcaB = idbAntes?.marca as string;
  expect(marcaB).toBeTruthy();
  expect(marcaB).not.toBe("marca-a-1234");

  // Resposta velha de A finalmente chega: B segue ligado e com marcaB intocada.
  await remocaoVelha.soltar({ ok: true });
  expect(await nav.lerIdb()).toMatchObject({ ligado: true, marca: marcaB });
  expect(abaB.texto()).toContain("Os avisos estão ligados neste aparelho.");
});

it("Cena 2 (Ligar depois de limpeza pendente): servidor devagar ou pendente nunca trava Ligar novo", async () => {
  const nav = criarNavegador();
  nav.criarAssinatura();
  await nav.gravarIdb({ ligado: true, geracao: 1, marca: "marca-pend-1", pendencia: null, remocaoPendente: null });
  firebase.tirarToken.mockImplementationOnce(nunca).mockImplementation(async () => {
    nav.criarAssinatura();
    return "token-limpo-pos-pendencia";
  });

  const limpeza = depois<{ ok: boolean }>();
  const tela = await montarTab(nav, {
    registrado: true,
    responder: (e) => (e.intencao === "remover_pendente" ? limpeza.promessa : Promise.resolve({ ok: true })),
  });
  await tela.tocar(); // Desligar conclui no navegador imediatamente mesmo com servidor segurando a limpeza.
  expect(tela.texto()).toContain(DESLIGADOS);

  await tela.tocar(); // Ligar imediatamente após a limpeza pendente NÃO espera a remoção velha no servidor!
  expect(tela.texto()).toContain("Os avisos estão ligados neste aparelho.");
  expect(await nav.lerIdb()).toMatchObject({ ligado: true });
});

it("Cena 3 (cancelamento que termina tarde): sem deleteToken, assinatura antiga que resolve tarde nunca derruba a nova", async () => {
  const nav = criarNavegador();
  const sub1 = nav.criarAssinatura();
  const sub2 = { endpoint: "https://push.exemplo/sub2", unsubscribe: vi.fn(async () => true) };
  await nav.gravarIdb({ ligado: true, geracao: 1, marca: "marca-sub-1", pendencia: null, remocaoPendente: null });

  const unsub1 = depois<boolean>();
  nav.setCancelarAssinatura(async (sub) => {
    if (sub.endpoint === sub1.endpoint) return unsub1.promessa;
    return true;
  });
  firebase.tirarToken.mockImplementation(nunca);

  const tela = await montarTab(nav, { registrado: true });
  await tela.tocar(); // Desligar trava na assinatura capturada sub1
  await tela.passar(20_000);
  expect(tela.avisos()).toEqual([DEMOROU_A_DESLIGAR]);

  // Suponha que outra geração assumiu com sub2 ativa antes do cancelamento velho resolver:
  nav.setAssinatura(sub2);
  await nav.gravarIdb({ ligado: true, geracao: 9, marca: "marca-sub-2", pendencia: null, remocaoPendente: null });

  // sub1 finalmente resolve tarde: NÃO mexe na geração 9 e NÃO chama sub2.unsubscribe()!
  nav.setAssinatura(sub2);
  await unsub1.soltar(true);
  expect(sub2.unsubscribe).not.toHaveBeenCalled();
  expect(await nav.lerIdb()).toMatchObject({ ligado: true, geracao: 9, marca: "marca-sub-2" });
});

it("Cena 4 (outra aba renovando durante o Desligar): renovação nunca religa nem atropela o Desligar", async () => {
  const nav = criarNavegador();
  nav.criarAssinatura();
  await nav.gravarIdb({ ligado: true, geracao: 1, marca: "marca-renovar-1", pendencia: null, remocaoPendente: null });

  const tokenAtrasado = depois<string>();
  firebase.tirarToken.mockReturnValue(tokenAtrasado.promessa);

  // Tab B abre com avisos ligados e dispara renovação silenciosa em voo.
  const abaB = await montarTab(nav, { registrado: true });
  expect(firebase.tirarToken).toHaveBeenCalledTimes(1);

  // Tab A toca em Desligar antes de a renovação terminar.
  const abaA = await montarTab(nav, { registrado: true });
  await abaA.tocar();
  expect(abaA.texto()).toContain(DESLIGADOS);
  expect(nav.fechadas).toEqual(["frila-1"]);

  // Renovação de B volta depois do Desligar: vê geração invalidada e NÃO envia nem religa.
  await tokenAtrasado.soltar("token-renovacao-atrasada-123");
  expect(abaB.enviados.filter((e) => e.intencao === "ligar")).toEqual([]);
  expect(await nav.lerIdb()).toMatchObject({ ligado: false });
});

it("Cena 5 (registro que grava depois da remoção): estado local fica desligado e agenda remoção da marca atrasada", async () => {
  const nav = criarNavegador();
  nav.criarAssinatura();
  await nav.gravarIdb({ ligado: true, geracao: 1, marca: "marca-cena-5", pendencia: null, remocaoPendente: null });
  firebase.tirarToken.mockImplementation(async () => "token-renovacao-lento-que-grava-por-ultimo");

  const registroLento = depois<{ ok: boolean }>();
  const abaB = await montarTab(nav, {
    registrado: true,
    responder: (e) => (e.intencao === "ligar" ? registroLento.promessa : Promise.resolve({ ok: true })),
  });
  const enviouRegistro = abaB.enviados.find((e) => e.intencao === "ligar" && e.marca === "marca-cena-5");
  expect(enviouRegistro).toBeTruthy();

  // Tab A toca em Desligar com a renovação ainda presa no servidor; remoção no servidor acaba antes.
  const abaA = await montarTab(nav, { registrado: true });
  expect(abaA.botao().nome).toBe("Desligar avisos neste aparelho");
  await abaA.tocar();
  expect(abaA.texto()).toContain(DESLIGADOS);
  expect(abaA.enviados.some((e) => e.intencao === "remover_pendente" && e.marca === "marca-cena-5")).toBe(true);

  // Agora o registrar_dispositivo lento da Tab B retorna 200 OK por último!
  await registroLento.soltar({ ok: true });
  // Estado local permanece desligado e Tab B dispara remover_pendente exatamente dessa marca.
  expect(await nav.lerIdb()).toMatchObject({ ligado: false });
  expect(abaB.enviados.some((e) => e.intencao === "remover_pendente" && e.marca === "marca-cena-5")).toBe(true);
});

it("Cena 6 (troca de conta sem Sair): invalida geração anterior e assinatura antes de renovar", async () => {
  const nav = criarNavegador();
  nav.criarAssinatura();
  await nav.gravarIdb({ ligado: true, geracao: 4, marca: "marca-conta-a", pendencia: null, remocaoPendente: null });
  firebase.tirarToken.mockImplementation(async () => {
    nav.criarAssinatura();
    return "token-nao-deve-ser-tirado";
  });

  // Conta B entra sem Sair: loader sinaliza trocarConta = "marca-conta-a".
  const tela = await montarTab(nav, { registrado: false, trocarConta: "marca-conta-a" });
  expect(firebase.tirarToken).not.toHaveBeenCalled();
  expect(nav.getAssinatura()).toBeNull();
  expect(await nav.lerIdb()).toMatchObject({ ligado: false, pendencia: null });
  expect(tela.texto()).toContain(DESLIGADOS);
  expect(tela.botao()).toEqual({ nome: "Ligar avisos", apagado: false });
});

it("migração de usuário legado: primeira entrada com assinatura ativa inicializa IDB em ligado=true uma vez só", async () => {
  const nav = criarNavegador();
  nav.criarAssinatura();
  const fetchSpy = vi.fn(async () => Response.json({ ok: true }));
  vi.stubGlobal("navigator", { serviceWorker: { getRegistration: async () => nav.registration }, locks: nav.locks });
  vi.stubGlobal("window", { PushManager: {}, Notification: nav.Notification });
  vi.stubGlobal("Notification", nav.Notification);
  vi.stubGlobal("indexedDB", nav.indexedDB);
  vi.stubGlobal("fetch", fetchSpy);

  const migrado = await acertarAvisosNaEntrada({ migrarLegado: true });
  expect(migrado).toMatchObject({ ligado: true, geracao: 1, marca: null, pendencia: null, legadoInicializado: true });

  // Se a pessoa desligar depois, voltar com cookie legado não reabilita sozinho.
  await nav.gravarIdb({ ligado: false, geracao: 2, marca: null, pendencia: null, remocaoPendente: null, legadoInicializado: true });
  const depoisDeDesligar = await acertarAvisosNaEntrada({ migrarLegado: true });
  expect(depoisDeDesligar).toMatchObject({ ligado: false, geracao: 2 });
});

it("corrida entre abas ao desligar: segunda aba libera o botão como 'Ligar avisos' quando outra aba conclui antes", async () => {
  const nav = criarNavegador();
  const cancelarPreso = depois<boolean>();
  nav.registration.pushManager.getSubscription = async () => ({ unsubscribe: () => cancelarPreso.promessa }) as never;
  await nav.gravarIdb({ ligado: true, geracao: 1, marca: "marca-corrida", pendencia: null, remocaoPendente: null });

  const tela = await montarTab(nav, { registrado: true });
  await tela.tocar();
  expect(tela.botao()).toEqual({ nome: "Desligando…", apagado: true });

  // Enquanto esta aba ainda espera unsubscribe(), outra aba já concluiu a mesma geração no IndexedDB.
  await nav.gravarIdb({ ligado: false, geracao: 2, marca: null, pendencia: null, remocaoPendente: null });
  nav.registration.pushManager.getSubscription = async () => null;
  await cancelarPreso.soltar(true);
  await tela.passar(0);

  expect(tela.texto()).toContain(DESLIGADOS);
  expect(tela.botao()).toEqual({ nome: "Ligar avisos", apagado: false });
});
