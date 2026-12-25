import { readFileSync } from "node:fs";
import { RouterContextProvider } from "react-router";
import { beforeEach, describe, expect, it, vi } from "vitest";

import { contextoDaSessao, contextoDoAuth } from "../app/contexto";
import { estadoDosAvisos, navegadorSuportaPush } from "../app/pwa/avisos";
import { action as avisos } from "../app/rotas/avisos";
import { loader as carregarEntrar } from "../app/rotas/entrar";
import { action as sair } from "../app/rotas/sair";
import { criarApi } from "../app/servidor/api";
import { cookieDoAparelho, cookiesDoRegistroDoAparelho, lerConfigDoPush, lerTokenDoAparelho, registrarAparelho, situacaoDoAparelho, tokenValido } from "../app/servidor/push";

const ambiente = { url: "https://exemplo.supabase.co", chavePublicavel: "sb_publishable_teste" };
const TOKEN = "fcm-token_de:teste-com-mais-de-vinte";

/** API e Auth simulados: guardam os pedidos e respondem o que o teste mandar. */
const simulado = vi.hoisted(() => ({
  pedidos: [] as Request[],
  responder: (() => Response.json({})) as (pedido: Request) => Response,
  encerrar: async () => ({ ok: true }),
}));
vi.mock("cloudflare:workers", () => ({ env: {} }));
vi.mock("../app/servidor/deste-ambiente", async (importOriginal) => ({
  ...(await importOriginal<typeof import("../app/servidor/deste-ambiente")>()),
  apiDoUsuario: () =>
    criarApi(ambiente, {
      token: "t",
      fetch: async (entrada, inicio) => {
        const pedido: Request = new Request(entrada, inicio);
        simulado.pedidos.push(pedido.clone() as Request);
        return simulado.responder(pedido);
      },
    }),
  authDesteAmbiente: () => ({ encerrar: simulado.encerrar }),
}));

beforeEach(() => {
  simulado.pedidos.length = 0;
  simulado.responder = () => Response.json({});
  simulado.encerrar = async () => ({ ok: true });
});

function juntarCookies(linhas: string[]): string {
  return linhas.map((linha) => linha.split(";")[0] ?? "").join("; ");
}

function contexto(usuarioId = "u-1") {
  const ctx = new RouterContextProvider();
  ctx.set(contextoDaSessao, { acesso: "acesso", usuarioId, email: "pessoa@exemplo.com" } as never);
  ctx.set(contextoDoAuth, "ok" as never);
  return ctx;
}

const envio = (caminho: string, corpo: Record<string, string>, cookie = "") =>
  new Request(`https://frilabr.com/app/${caminho}`, {
    method: "POST",
    headers: { Origin: "https://frilabr.com", ...(cookie ? { Cookie: cookie } : {}) },
    body: new URLSearchParams(corpo),
  });

async function resultado(promessa: Promise<unknown>): Promise<{ dados: unknown; cabecalhos: Headers }> {
  try {
    const valor = (await promessa) as { data?: unknown; init?: { headers?: HeadersInit } } | Response;
    if (valor instanceof Response) return { dados: null, cabecalhos: valor.headers };
    // `data()` do React Router guarda o corpo e o init.
    if (valor && typeof valor === "object" && "init" in valor) return { dados: valor.data, cabecalhos: new Headers(valor.init?.headers) };
    return { dados: valor, cabecalhos: new Headers() };
  } catch (erro) {
    if (erro instanceof Response) return { dados: null, cabecalhos: erro.headers };
    throw erro;
  }
}

describe("config do push", () => {
  const completa = {
    FIREBASE_WEB_API_KEY: "a",
    FIREBASE_PROJECT_ID: "b",
    FIREBASE_MESSAGING_SENDER_ID: "c",
    FIREBASE_WEB_APP_ID: "d",
    FIREBASE_VAPID_CHAVE_PUBLICA: "e",
  };

  it("existe com as quatro variáveis do app; faltando uma, o push fica desligado neste ambiente", () => {
    expect(lerConfigDoPush(completa)).toEqual({ apiKey: "a", projectId: "b", messagingSenderId: "c", appId: "d", vapidKey: "e" });
    expect(lerConfigDoPush({ ...completa, FIREBASE_WEB_APP_ID: "" })).toBeNull();
    expect(lerConfigDoPush({})).toBeNull();
  });

  it("a VAPID própria é opcional: sem ela, vale a chave padrão do FCM", () => {
    expect(lerConfigDoPush({ ...completa, FIREBASE_VAPID_CHAVE_PUBLICA: "" })).toEqual({ apiKey: "a", projectId: "b", messagingSenderId: "c", appId: "d" });
  });
});

describe("token e cookie do aparelho", () => {
  it("só aceita token com cara de token do FCM", () => {
    expect(tokenValido(TOKEN)).toBe(true);
    expect(tokenValido("curto")).toBe(false);
    expect(tokenValido(`${TOKEN}; Path=/`)).toBe(false);
    expect(tokenValido(null)).toBe(false);
  });

  it("o cookie é HttpOnly, só de /app, e some ao desligar", () => {
    const gravado = cookieDoAparelho(TOKEN, true);
    expect(gravado).toContain("HttpOnly");
    expect(gravado).toContain("Path=/app");
    expect(gravado).toContain("Secure");
    expect(cookieDoAparelho(null, true)).toContain("Max-Age=0");
    const pedido = new Request("https://frilabr.com/app/sair", { headers: { Cookie: `x=1; ${gravado.split(";")[0]}` } });
    expect(lerTokenDoAparelho(pedido)).toBe(TOKEN);
  });
});

describe("registrar o aparelho web", () => {
  it("manda plataforma web e a versão da web, e devolve o vínculo", async () => {
    const api = criarApi(ambiente, {
      token: "t",
      fetch: async (entrada, inicio) => {
        simulado.pedidos.push(new Request(entrada, inicio));
        return Response.json({ plataforma: "web", atualizado_em: "2026-11-17T08:00:00Z", vinculo_id: "v-1" });
      },
    });
    expect(await registrarAparelho(api, TOKEN)).toEqual({ ok: true, vinculoId: "v-1" });
    expect(new URL(simulado.pedidos[0]?.url ?? "").pathname).toBe("/rest/v1/rpc/registrar_dispositivo");
    expect(await simulado.pedidos[0]?.json()).toEqual({ token_fcm: TOKEN, plataforma: "web", versao_app: "1.0.0" });
  });

  it("a tela grava o token no cookie HttpOnly e não devolve nada dele", async () => {
    simulado.responder = () => Response.json({ plataforma: "web", atualizado_em: "2026-11-17T08:00:00Z", vinculo_id: "v-1" });
    const { dados, cabecalhos } = await resultado(avisos({ request: envio("avisos", { intencao: "ligar", token_fcm: TOKEN }), context: contexto() } as never));
    expect(dados).toEqual({ ok: true });
    expect(cabecalhos.get("Set-Cookie")).toContain(`frila_aparelho=${TOKEN}`);
  });

  it("token estranho não chega ao servidor", async () => {
    const { dados } = await resultado(avisos({ request: envio("avisos", { intencao: "ligar", token_fcm: "x" }), context: contexto() } as never));
    expect(dados).toEqual({ ok: false });
    expect(simulado.pedidos).toHaveLength(0);
  });

  it("desligar tira o token do servidor e apaga o cookie", async () => {
    const cookie = cookieDoAparelho(TOKEN, true).split(";")[0] ?? "";
    const { cabecalhos } = await resultado(avisos({ request: envio("avisos", { intencao: "desligar" }, cookie), context: contexto() } as never));
    expect(new URL(simulado.pedidos[0]?.url ?? "").pathname).toBe("/rest/v1/rpc/remover_dispositivo");
    expect(await simulado.pedidos[0]?.json()).toEqual({ token_fcm: TOKEN });
    expect(cabecalhos.get("Set-Cookie")).toContain("Max-Age=0");
  });
});

describe("desligar com o servidor fora do ar", () => {
  it("não diz que desligou, e guarda o registro deste navegador para tentar de novo", async () => {
    simulado.responder = () => Response.json({ code: "x" }, { status: 503 });
    const cookie = cookieDoAparelho(TOKEN, true).split(";")[0] ?? "";
    const { dados, cabecalhos } = await resultado(avisos({ request: envio("avisos", { intencao: "desligar" }, cookie), context: contexto() } as never));
    expect(dados).toEqual({ ok: false });
    expect(cabecalhos.getSetCookie()).toEqual([]);
  });

  it("o servidor não achou o aparelho nesta conta: ainda confirma e marca o cancelamento local", async () => {
    simulado.responder = () => Response.json({ removido: false });
    const cookie = cookieDoAparelho(TOKEN, true).split(";")[0] ?? "";
    const com = await resultado(avisos({ request: envio("avisos", { intencao: "desligar" }, cookie), context: contexto() } as never));
    expect(com.dados).toEqual({ ok: true });
    expect(com.cabecalhos.get("Set-Cookie")).toContain("Max-Age=0");
  });

  it("remoção pendente por marca velha não toca no cookie de uma marca nova já gravada por cima", async () => {
    const cookiesB = await cookiesDoRegistroDoAparelho({ token: TOKEN, marca: "marca-conta-b", usuarioId: "u-b", seguro: true });
    const { dados, cabecalhos } = await resultado(
      avisos({ request: envio("avisos", { intencao: "remover_pendente", marca: "marca-conta-a" }, juntarCookies(cookiesB)), context: contexto("u-b") } as never),
    );
    expect(dados).toEqual({ ok: true });
    expect(simulado.pedidos).toHaveLength(0);
    expect(cabecalhos.getSetCookie()).toEqual([]);
  });

  it("sair com marca emite apenas marcador de cancelamento e limpeza na entrada, sem apagar cookie novo", async () => {
    const cookiesA = await cookiesDoRegistroDoAparelho({ token: TOKEN, marca: "marca-conta-a", usuarioId: "u-a", seguro: true });
    const { cabecalhos } = await resultado(sair({ request: envio("sair", {}, juntarCookies(cookiesA)), context: contexto("u-a") } as never));
    expect(cabecalhos.get("Location")).toBe("/entrar");
    const definidos = cabecalhos.getSetCookie();
    expect(definidos.some((l) => l.startsWith("frila_aparelho_cancelado=marca-conta-a"))).toBe(true);
    expect(definidos.some((l) => l.startsWith("frila_aparelho_solto=marca-conta-a"))).toBe(true);
    expect(definidos.some((l) => l.startsWith("frila_aparelho=;"))).toBe(false);

    const ctxAnonimo = new RouterContextProvider();
    const entrarRes = await resultado(
      Promise.resolve(
        carregarEntrar({
          request: new Request("https://frilabr.com/app/entrar", { headers: { Cookie: "frila_aparelho_solto=marca-conta-a" } }),
          context: ctxAnonimo,
        } as never),
      ),
    );
    expect(entrarRes.dados).toMatchObject({ soltarAvisos: "marca-conta-a" });
    expect(entrarRes.cabecalhos.get("Set-Cookie")).toContain("frila_aparelho_solto=; Path=/; Max-Age=0");
  });

  it("troca de conta sem sair: servidor detecta que a marca pertence a outra conta", async () => {
    const cookiesA = await cookiesDoRegistroDoAparelho({ token: TOKEN, marca: "marca-conta-a", usuarioId: "u-a", seguro: true });
    const cookieHeader = juntarCookies(cookiesA);
    const mesma = await situacaoDoAparelho(new Request("https://frilabr.com/app/", { headers: { Cookie: cookieHeader } }), "u-a");
    expect(mesma).toMatchObject({ ativo: true, trocarConta: false, marca: "marca-conta-a" });
    const outra = await situacaoDoAparelho(new Request("https://frilabr.com/app/", { headers: { Cookie: cookieHeader } }), "u-b");
    expect(outra).toMatchObject({ ativo: false, trocarConta: true, marca: "marca-conta-a" });
  });

  it("sem registro neste navegador, já está desligado", async () => {
    const { dados } = await resultado(avisos({ request: envio("avisos", { intencao: "desligar" }), context: contexto() } as never));
    expect(dados).toEqual({ ok: true });
    expect(simulado.pedidos).toHaveLength(0);
  });
});

describe("sair tira o aparelho web da conta (RN15)", () => {
  it("com avisos ligados: remover_dispositivo antes de encerrar, e o cookie do aparelho some", async () => {
    const cookie = cookieDoAparelho(TOKEN, true).split(";")[0] ?? "";
    const { cabecalhos } = await resultado(sair({ request: envio("sair", {}, cookie), context: contexto() } as never));
    expect(new URL(simulado.pedidos[0]?.url ?? "").pathname).toBe("/rest/v1/rpc/remover_dispositivo");
    expect(cabecalhos.get("Location")).toBe("/entrar");
    expect(cabecalhos.getSetCookie().some((linha) => linha.startsWith("frila_aparelho=;") && linha.includes("Max-Age=0"))).toBe(true);
  });

  it("o aparelho não estava nesta conta: sai do mesmo jeito", async () => {
    simulado.responder = () => Response.json({ removido: false });
    const cookie = cookieDoAparelho(TOKEN, true).split(";")[0] ?? "";
    const { cabecalhos } = await resultado(sair({ request: envio("sair", {}, cookie), context: contexto() } as never));
    expect(cabecalhos.get("Location")).toBe("/entrar");
  });

  it("sem avisos ligados: nada muda no sair", async () => {
    const { cabecalhos } = await resultado(sair({ request: envio("sair", {}), context: contexto() } as never));
    expect(simulado.pedidos).toHaveLength(0);
    expect(cabecalhos.getSetCookie()).toHaveLength(2);
  });
});

describe("o que a tela de avisos mostra", () => {
  const base = { temConfig: true, suporta: true, plataforma: "outro" as const, permissao: "default" as NotificationPermission, registrado: false };

  it("cada caso no seu estado", () => {
    expect(estadoDosAvisos({ ...base, temConfig: false })).toBe("sem_config");
    expect(estadoDosAvisos({ ...base, plataforma: "embutido" })).toBe("embutido");
    expect(estadoDosAvisos({ ...base, plataforma: "iphone", suporta: false })).toBe("iphone_sem_instalar");
    expect(estadoDosAvisos({ ...base, plataforma: "instalada" })).toBe("desligado");
    expect(estadoDosAvisos({ ...base, suporta: false })).toBe("sem_suporte");
    expect(estadoDosAvisos({ ...base, permissao: "denied" })).toBe("negado");
    expect(estadoDosAvisos({ ...base, permissao: "granted" })).toBe("desligado");
    expect(estadoDosAvisos({ ...base, permissao: "granted", registrado: true })).toBe("ligado");
    expect(estadoDosAvisos({ ...base, permissao: "granted", registrado: false, pendencia: "desligar" })).toBe("ligado");
  });

  it("navegador sem Web Locks ou IndexedDB não oferece Ligar", () => {
    vi.stubGlobal("navigator", { serviceWorker: {} });
    vi.stubGlobal("window", { PushManager: {}, Notification: {} });
    vi.stubGlobal("indexedDB", undefined);
    expect(navegadorSuportaPush()).toBe(false);
    vi.unstubAllGlobals();
  });
});

describe("entrega no service worker (sw.js) obedece o estado local no IndexedDB", () => {
  it("desligado por padrão e bloqueia quando geração é invalidada; só exibe com ligado=true e geração>0", async () => {
    const codigo = readFileSync(new URL("../public/app/sw.js", import.meta.url), "utf8");
    const estadoBanco: { atual: unknown } = { atual: undefined };
    const idb = {
      open: () => {
        const banco = {
          objectStoreNames: { contains: () => true },
          createObjectStore: () => ({}),
          close: () => {},
          transaction: () => ({
            objectStore: () => ({
              get: () => {
                const req: Record<string, unknown> = {};
                queueMicrotask(() => {
                  req.result = estadoBanco.atual;
                  (req.onsuccess as (() => void) | undefined)?.();
                });
                return req;
              },
            }),
          }),
        };
        const req: Record<string, unknown> = { result: banco };
        queueMicrotask(() => (req.onsuccess as (() => void) | undefined)?.());
        return req;
      },
    };
    const ouvintes: Record<string, (e: unknown) => void> = {};
    const mostrar = vi.fn(async () => {});
    const selfStub = {
      indexedDB: idb,
      addEventListener: (tipo: string, fn: (e: unknown) => void) => {
        ouvintes[tipo] = fn;
      },
      registration: { showNotification: mostrar },
      clients: { matchAll: async () => [], openWindow: async () => null },
    };
    const cachesStub = {
      match: async () => Response.json({ titulo: "Frila", corpo: "Confira." }),
    };
    new Function("self", "caches", "fetch", "Request", "Response", codigo)(selfStub, cachesStub, fetch, Request, Response);

    const disparar = async () => {
      const esperas: Promise<unknown>[] = [];
      ouvintes.push?.({ data: { json: () => ({ data: { tipo: "vaga_nova" } }) }, waitUntil: (p: Promise<unknown>) => esperas.push(p) });
      await Promise.all(esperas);
    };

    await disparar();
    expect(mostrar).not.toHaveBeenCalled();

    estadoBanco.atual = { ligado: true, geracao: 1 };
    await disparar();
    expect(mostrar).toHaveBeenCalledTimes(1);

    estadoBanco.atual = { ligado: false, geracao: 2 };
    await disparar();
    expect(mostrar).toHaveBeenCalledTimes(1);
  });
});
