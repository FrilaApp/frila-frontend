import { act, createElement } from "react";
import { createMemoryRouter, RouterContextProvider, RouterProvider } from "react-router";
import { beforeEach, describe, expect, it, vi } from "vitest";

import { contextoDaSessao, contextoDoAuth } from "../app/contexto";
import { estadoDosAvisos } from "../app/pwa/avisos";
import { action as avisos, loader as carregarAvisos } from "../app/rotas/avisos";
import Entrar, { loader as carregarEntrar } from "../app/rotas/entrar";
import { action as sair } from "../app/rotas/sair";
import { criarApi } from "../app/servidor/api";
import {
  cookieDaMarcaDoAparelho,
  cookieDoAparelho,
  cookieDoAparelhoCancelado,
  lerConfigDoPush,
  lerTokenDoAparelho,
  registrarAparelho,
  tokenValido,
} from "../app/servidor/push";
import { criarJanela } from "./dom-minimo";

const ambiente = { url: "https://exemplo.supabase.co", chavePublicavel: "sb_publishable_teste" };
const TOKEN = "fcm-token_de:teste-com-mais-de-vinte";

/** API e Auth simulados: guardam os pedidos e respondem o que o teste mandar. */
const simulado = vi.hoisted(() => ({
  pedidos: [] as Request[],
  responder: (() => Response.json({})) as (pedido: Request) => Response,
  encerrar: async () => ({ ok: true }),
}));
vi.mock("cloudflare:workers", () => ({ env: {} }));
vi.mock("../app/servidor/deste-ambiente", () => ({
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
  appleEntrarLigado: () => false,
  googleLigadoNesteAmbiente: () => false,
}));

beforeEach(() => {
  simulado.pedidos.length = 0;
  simulado.responder = () => Response.json({});
  simulado.encerrar = async () => ({ ok: true });
});

function contexto() {
  const ctx = new RouterContextProvider();
  ctx.set(contextoDaSessao, { acesso: "acesso", usuarioId: "u-1", email: "pessoa@exemplo.com" } as never);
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

  it("o servidor não achou o aparelho nesta conta (ele pode ser da anterior): só diz que desligou com o token apagado no Firebase", async () => {
    simulado.responder = () => Response.json({ removido: false });
    const cookie = cookieDoAparelho(TOKEN, true).split(";")[0] ?? "";
    const desligar = (mais: Record<string, string>) => resultado(avisos({ request: envio("avisos", { intencao: "desligar", ...mais }, cookie), context: contexto() } as never));
    const sem = await desligar({});
    expect(sem.dados).toEqual({ ok: false, motivo: "sem_vinculo" });
    expect(sem.cabecalhos.getSetCookie()).toEqual([]);
    const com = await desligar({ token_apagado: "sim" });
    expect(com.dados).toEqual({ ok: true });
    expect(com.cabecalhos.get("Set-Cookie")).toContain("Max-Age=0");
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

  it("o aparelho não estava nesta conta: sai do mesmo jeito, guarda o registro e deixa o recado para a entrada", async () => {
    simulado.responder = () => Response.json({ removido: false });
    const cookie = cookieDoAparelho(TOKEN, true).split(";")[0] ?? "";
    const { cabecalhos } = await resultado(sair({ request: envio("sair", {}, cookie), context: contexto() } as never));
    expect(cabecalhos.get("Location")).toBe("/entrar");
    const linhas = cabecalhos.getSetCookie();
    expect(linhas).toHaveLength(4);
    expect(linhas.some((linha) => linha.startsWith("frila_aparelho="))).toBe(false);
    expect(linhas.some((linha) => /^frila_aparelho_marca=[^;]+/.test(linha))).toBe(true);
    expect(linhas.at(-1)).toMatch(/^frila_aparelho_solto=[^;]+; Path=\/app; Max-Age=120; HttpOnly/);
  });

  it("sessão já vencida: o servidor não foi avisado, então o registro fica e a entrada recebe o recado", async () => {
    const cookie = cookieDoAparelho(TOKEN, true).split(";")[0] ?? "";
    const semSessao = new RouterContextProvider();
    semSessao.set(contextoDaSessao, null as never);
    semSessao.set(contextoDoAuth, "recusou" as never);
    const { cabecalhos } = await resultado(sair({ request: envio("sair", {}, cookie), context: semSessao } as never));
    expect(cabecalhos.get("Location")).toBe("/entrar");
    expect(cabecalhos.getSetCookie().some((linha) => linha.startsWith("frila_aparelho="))).toBe(false);
    expect(cabecalhos.getSetCookie().some((linha) => /^frila_aparelho_solto=[^;]+/.test(linha))).toBe(true);
  });

  it("a entrada cancelou a assinatura: marca só aquele registro como cancelado, sem apagar um registro mais novo", async () => {
    simulado.encerrar = async () => Promise.reject(new Error("não era para encerrar"));
    const marca = "marca-registro-A";
    const cookies = `${cookieDoAparelho(TOKEN, true).split(";")[0]}; ${cookieDaMarcaDoAparelho(marca, true).split(";")[0]}`;
    const { cabecalhos } = await resultado(sair({ request: envio("sair?aparelho=solto", { marca }, cookies), context: contexto() } as never));
    expect(cabecalhos.getSetCookie()).toEqual([cookieDoAparelhoCancelado(marca, true)]);
    expect(simulado.pedidos).toHaveLength(0);
    const pedidoDepois = new Request("https://frilabr.com/app/avisos", {
      headers: { Cookie: `${cookies}; ${cookieDoAparelhoCancelado(marca, true).split(";")[0]}` },
    });
    expect(lerTokenDoAparelho(pedidoDepois)).toBeNull();
    // Com outro registro mais novo (outra marca), o pedido velho não marca nada.
    const outro = await resultado(sair({ request: envio("sair?aparelho=solto", { marca: "marca-velha-1" }, cookies), context: contexto() } as never));
    expect(outro.cabecalhos.getSetCookie()).toEqual([]);
  });

  it("sem avisos ligados: nada muda no sair", async () => {
    const { cabecalhos } = await resultado(sair({ request: envio("sair", {}), context: contexto() } as never));
    expect(simulado.pedidos).toHaveLength(0);
    expect(cabecalhos.getSetCookie()).toHaveLength(2);
  });

  it("duas abas: resposta atrasada da limpeza da conta A (mesmo já em voo) não apaga o registro novo da conta B", async () => {
    const TOKEN_A = "fcm-token_conta_A:com-mais-de-vinte";
    const TOKEN_B = "fcm-token_conta_B:com-mais-de-vinte";

    // Pote de cookies compartilhado do navegador (Path=/app, com Max-Age=0 apagando).
    const pote = new Map<string, string>();
    const aplicarCookies = (cabecalhos: Headers) => {
      for (const linha of cabecalhos.getSetCookie()) {
        const [par = "", ...atributos] = linha.split(";").map((p) => p.trim());
        const corte = par.indexOf("=");
        if (corte <= 0) continue;
        const nome = par.slice(0, corte);
        const valor = par.slice(corte + 1);
        if (atributos.some((a) => /^max-age=0$/i.test(a)) || valor === "") pote.delete(nome);
        else pote.set(nome, valor);
      }
    };
    const cabecalhoCookie = () => [...pote.entries()].map(([n, v]) => `${n}=${v}`).join("; ");

    // 1. Conta A registra avisos neste navegador.
    simulado.responder = () => Response.json({ plataforma: "web", atualizado_em: "2026-11-17T08:00:00Z", vinculo_id: "v-A" });
    aplicarCookies((await resultado(avisos({ request: envio("avisos", { intencao: "ligar", token_fcm: TOKEN_A }, cabecalhoCookie()), context: contexto() } as never))).cabecalhos);
    expect(pote.get("frila_aparelho")).toBe(TOKEN_A);

    // 2. Conta A sai na aba 1 com aparelho fora da conta (sem_vinculo): recebe o recado para a entrada.
    simulado.responder = () => Response.json({ removido: false });
    aplicarCookies((await resultado(sair({ request: envio("sair", {}, cabecalhoCookie()), context: contexto() } as never))).cabecalhos);

    // 3. Aba 1 abre /entrar, cancela a assinatura antiga e dispara POST /sair?aparelho=solto,
    // mas a resposta HTTP fica atrasada em voo enquanto a aba 2 age.
    const lidoEntrar = (await carregarEntrar({ request: new Request("https://frilabr.com/app/entrar", { headers: { Cookie: cabecalhoCookie() } }), context: new RouterContextProvider() } as never)) as {
      data?: object;
      init?: { headers?: HeadersInit };
    };
    aplicarCookies(new Headers(lidoEntrar.init?.headers));

    const { janela, documento, corpo } = criarJanela("https://frilabr.com/app/entrar", vi.fn());
    const sw = { getRegistration: async () => ({ pushManager: { getSubscription: async () => ({ unsubscribe: async () => true }) } }) };
    for (const [nome, valor] of Object.entries({ window: janela, document: documento, navigator: { serviceWorker: sw, userAgent: "Chrome" }, HTMLIFrameElement: janela.HTMLIFrameElement, IS_REACT_ACT_ENVIRONMENT: true })) {
      vi.stubGlobal(nome, valor);
    }

    let respostaEmVoo: Headers | null = null;
    const { createRoot } = await import("react-dom/client");
    const Tela = () => createElement(Entrar as never, { loaderData: lidoEntrar.data ?? lidoEntrar } as never);
    const roteador = createMemoryRouter(
      [
        { path: "/entrar", Component: Tela, HydrateFallback: () => null },
        {
          path: "/sair",
          action: async ({ request }) => {
            const url = new URL(request.url);
            const corpoTexto = await request.text();
            const pedidoReal = new Request(`https://frilabr.com/app/sair${url.search}`, {
              method: "POST",
              headers: { Origin: "https://frilabr.com", ...(cabecalhoCookie() ? { Cookie: cabecalhoCookie() } : {}), ...(corpoTexto ? { "Content-Type": request.headers.get("Content-Type") ?? "application/x-www-form-urlencoded" } : {}) },
              body: corpoTexto || undefined,
            });
            respostaEmVoo = (await resultado(sair({ request: pedidoReal, context: contexto() } as never))).cabecalhos;
            return null;
          },
        },
      ],
      { initialEntries: ["/entrar"] },
    );
    const raiz = createRoot(corpo as never);
    try {
      await act(async () => raiz.render(createElement(RouterProvider, { router: roteador })));
      expect(respostaEmVoo).not.toBeNull();

      // 4. Antes de a resposta velha chegar, na aba 2 a conta B entra e liga os avisos (token novo).
      simulado.responder = () => Response.json({ plataforma: "web", atualizado_em: "2026-11-17T08:01:00Z", vinculo_id: "v-B" });
      aplicarCookies((await resultado(avisos({ request: envio("avisos", { intencao: "ligar", token_fcm: TOKEN_B }, cabecalhoCookie()), context: contexto() } as never))).cabecalhos);

      // 5. A resposta velha da aba 1 finalmente chega ao navegador.
      if (!respostaEmVoo) throw new Error("sem resposta em voo");
      aplicarCookies(respostaEmVoo);

      // 6. Conta B sai: o servidor TEM de receber remover_dispositivo com TOKEN_B.
      simulado.pedidos.length = 0;
      simulado.responder = () => Response.json({ removido: true });
      aplicarCookies((await resultado(sair({ request: envio("sair", {}, cabecalhoCookie()), context: contexto() } as never))).cabecalhos);
      expect(simulado.pedidos).toHaveLength(1);
      expect(await simulado.pedidos[0]?.json()).toEqual({ token_fcm: TOKEN_B });

      // 7. Conta C abre /avisos e vê desligados.
      const loaderC = (await carregarAvisos({ request: new Request("https://frilabr.com/app/avisos", { headers: { Cookie: cabecalhoCookie() } }), context: contexto() } as never)) as {
        registrado: boolean;
      };
      expect(loaderC.registrado).toBe(false);
    } finally {
      act(() => raiz.unmount());
      roteador.dispose();
      vi.unstubAllGlobals();
    }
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
  });
});
