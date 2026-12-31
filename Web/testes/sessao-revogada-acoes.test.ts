/**
 * YzW5Am3U (Web): sessão revogada / HTTP 401 e refresh recusado durante sair, sair de todos e trocar senha.
 * Em cada caminho, prova retorno à entrada, cookies de sessão limpos e ausência de mensagem técnica.
 * Dados 100% sintéticos e rede mocada (zero credencial real, zero rede real).
 */
import { createElement } from "react";
import { renderToStaticMarkup } from "react-dom/server";
import { createMemoryRouter, RouterContextProvider, RouterProvider } from "react-router";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";

import { action as agirNaConta } from "../app/rotas/conta/dados";
import { action as definirSenhaAction } from "../app/rotas/definir-senha";
import Entrar, { loader as carregarEntrada } from "../app/rotas/entrar";
import { action as sairAction } from "../app/rotas/sair";
import { CAMPO_DA_CONTA } from "../app/conta-da-tela";
import { CAMPO_SEM_ASSINATURA } from "../app/pwa/avisos";
import { middlewareDeSessao } from "../app/servidor/middleware-de-sessao";
import { cookieDoRegistro, marcaDaConta } from "../app/servidor/push";
import { textos } from "../app/textos/pt-BR";

vi.mock("cloudflare:workers", () => ({
  env: {
    WEB_LIGADA: "1",
    SUPABASE_URL: "https://sintetico.supabase.invalid",
    SUPABASE_CHAVE_PUBLICAVEL: "sb_publishable_sintetica_teste",
  },
}));

function base64Url(obj: object): string {
  return Buffer.from(JSON.stringify(obj)).toString("base64url");
}

const USUARIO_ID = "11111111-1111-4111-8111-111111111111";

function jwtSintetico(opcoes: { expEmSegundos: number; precisaDefinirSenha?: boolean }): string {
  const header = base64Url({ alg: "HS256", typ: "JWT" });
  const payload = base64Url({
    sub: USUARIO_ID,
    email: "sintetico@exemplo.invalid",
    exp: opcoes.expEmSegundos,
    app_metadata: opcoes.precisaDefinirSenha !== undefined ? { precisa_definir_senha: opcoes.precisaDefinirSenha } : {},
  });
  return `${header}.${payload}.assinatura-sintetica`;
}

function urlDe(input: RequestInfo | URL): string {
  return input instanceof Request ? input.url : String(input);
}

const AGORA_S = Math.floor(Date.now() / 1000);
const TOKEN_VALIDO = jwtSintetico({ expEmSegundos: AGORA_S + 3600, precisaDefinirSenha: false });
const TOKEN_PENDENTE = jwtSintetico({ expEmSegundos: AGORA_S + 3600, precisaDefinirSenha: true });
const TOKEN_VENCIDO = jwtSintetico({ expEmSegundos: AGORA_S - 60, precisaDefinirSenha: false });
const REFRESH_SINTETICO = "refresh-sintetico-teste";
const TOKEN_PUSH_SINTETICO = "fcm_token_sintetico_1234567890";

const TERMOS_TECNICOS = /\b(401|403|404|500|unauthorized|forbidden|jwt|session_not_found|sessao_invalida|error_code|typeerror|exception|stack)\b/i;

const fetchMock = vi.fn();

beforeEach(() => {
  fetchMock.mockReset();
  vi.stubGlobal("fetch", fetchMock);
});

afterEach(() => {
  vi.unstubAllGlobals();
});

function jsonResponse(status: number, body: unknown): Response {
  return new Response(JSON.stringify(body), {
    status,
    headers: { "Content-Type": "application/json" },
  });
}

async function enviarPeloMiddleware(
  rota: (args: never) => unknown,
  caminho: string,
  opcoes: {
    cookies: string;
    dados?: Record<string, string>;
  },
): Promise<Response> {
  const corpo = new URLSearchParams({ [CAMPO_DA_CONTA]: await marcaDaConta(USUARIO_ID), ...(opcoes.dados ?? {}) });
  const request = new Request(`https://frilabr.com/app${caminho}`, {
    method: "POST",
    headers: { Cookie: opcoes.cookies },
    body: corpo,
  });
  const args = { request, context: new RouterContextProvider(), params: {}, url: new URL(request.url) } as never;
  return (await middlewareDeSessao(args, async () => {
    try {
      return (await rota(args)) as Response;
    } catch (jogado) {
      return jogado as Response;
    }
  })) as Response;
}

async function renderizarEntrada(location: string): Promise<string> {
  const request = new Request(`https://frilabr.com/app${location}`);
  const loaderData = await carregarEntrada({ request, context: new RouterContextProvider(), params: {}, url: new URL(request.url) } as never);
  const roteador = createMemoryRouter([{ path: "/", element: createElement(Entrar as never, { loaderData } as never) }]);
  const html = renderToStaticMarkup(createElement(RouterProvider, { router: roteador }));
  roteador.dispose();
  return html;
}

async function provarVoltaLimpaParaEntrada(
  resposta: Response,
  esperado: { location: "/entrar" | "/entrar?sessao=envio"; limpaDispositivo?: boolean; limpaAparelho?: boolean },
) {
  expect(resposta.status).toBe(302);
  const location = resposta.headers.get("Location");
  expect(location).toBe(esperado.location);

  const setCookies = resposta.headers.getSetCookie();
  expect(setCookies.some((c) => c.startsWith("__Host-frila-acesso=;") && c.includes("Max-Age=0"))).toBe(true);
  expect(setCookies.some((c) => c.startsWith("__Host-frila-renovacao=;") && c.includes("Max-Age=0"))).toBe(true);
  if (esperado.limpaDispositivo) {
    expect(setCookies.some((c) => c.startsWith("__Host-frila-dispositivo=;") && c.includes("Max-Age=0"))).toBe(true);
  }
  if (esperado.limpaAparelho) {
    expect(setCookies.some((c) => c.startsWith("frila_aparelho=;") && c.includes("Max-Age=0"))).toBe(true);
  }

  const html = await renderizarEntrada(esperado.location);
  expect(html).not.toMatch(TERMOS_TECNICOS);
  if (esperado.location === "/entrar?sessao=envio") {
    expect(html).toContain(textos.entrar.sessaoAcabou.envio);
  } else {
    expect(html).not.toContain('role="status"');
    expect(html).not.toContain('role="alert"');
  }
}

describe("YzW5Am3U (Web): sessão revogada / HTTP 401 e refresh recusado", () => {
  describe("Sair (/sair)", () => {
    it("sessão revogada no middleware (401 em /auth/v1/user) volta para /entrar com cookies limpos e sem erro técnico", async () => {
      fetchMock.mockImplementation(async (input: RequestInfo | URL) => {
        const url = urlDe(input);
        if (url.endsWith("/auth/v1/user")) return jsonResponse(401, { error_code: "session_not_found", msg: "Session not found" });
        throw new Error(`Chamada inesperada: ${url}`);
      });

      const resposta = await enviarPeloMiddleware(sairAction as never, "/sair", {
        cookies: `__Host-frila-acesso=${TOKEN_VALIDO}; __Host-frila-renovacao=${REFRESH_SINTETICO}`,
      });
      await provarVoltaLimpaParaEntrada(resposta, { location: "/entrar" });
    });

    it("refresh recusado no middleware (401 em /auth/v1/token) volta para /entrar com cookies limpos e sem erro técnico", async () => {
      fetchMock.mockImplementation(async (input: RequestInfo | URL) => {
        const url = urlDe(input);
        if (url.includes("/auth/v1/token?grant_type=refresh_token")) {
          return jsonResponse(401, { error: "invalid_grant", error_description: "Refresh Token Not Found" });
        }
        throw new Error(`Chamada inesperada: ${url}`);
      });

      const resposta = await enviarPeloMiddleware(sairAction as never, "/sair", {
        cookies: `__Host-frila-acesso=${TOKEN_VENCIDO}; __Host-frila-renovacao=${REFRESH_SINTETICO}`,
      });
      await provarVoltaLimpaParaEntrada(resposta, { location: "/entrar" });
    });

    it("HTTP 401 em /auth/v1/logout volta para /entrar com cookies limpos e sem erro técnico", async () => {
      fetchMock.mockImplementation(async (input: RequestInfo | URL) => {
        const url = urlDe(input);
        if (url.endsWith("/auth/v1/user")) return jsonResponse(200, { id: "11111111-1111-4111-8111-111111111111" });
        if (url.includes("/auth/v1/logout")) return jsonResponse(401, { error_code: "session_not_found" });
        throw new Error(`Chamada inesperada: ${url}`);
      });

      const resposta = await enviarPeloMiddleware(sairAction as never, "/sair", {
        cookies: `__Host-frila-acesso=${TOKEN_VALIDO}; __Host-frila-renovacao=${REFRESH_SINTETICO}`,
      });
      await provarVoltaLimpaParaEntrada(resposta, { location: "/entrar" });
    });

    it("(a) push 401 isolado sem sem_assinatura com Auth ainda ativo NÃO conclui saída, não chama logout e mantém sair=falhou", async () => {
      let chamouLogout = 0;
      fetchMock.mockImplementation(async (input: RequestInfo | URL) => {
        const url = urlDe(input);
        if (url.endsWith("/auth/v1/user")) return jsonResponse(200, { id: USUARIO_ID });
        if (url.endsWith("/rpc/remover_dispositivo")) return jsonResponse(401, { code: "PGRST301", message: "JWT expired" });
        if (url.includes("/auth/v1/logout")) {
          chamouLogout++;
          return new Response(null, { status: 204 });
        }
        throw new Error(`Chamada inesperada: ${url}`);
      });

      const resposta = await enviarPeloMiddleware(sairAction as never, "/sair", {
        cookies: `__Host-frila-acesso=${TOKEN_VALIDO}; __Host-frila-renovacao=${REFRESH_SINTETICO}; frila_aparelho=${TOKEN_PUSH_SINTETICO}`,
      });
      expect(chamouLogout).toBe(0);
      expect(resposta.status).toBe(302);
      expect(resposta.headers.get("Location")).toContain("sair=falhou");
      expect(resposta.headers.getSetCookie().some((c) => c.startsWith("__Host-frila-acesso=;"))).toBe(false);
      expect(resposta.headers.getSetCookie().some((c) => c.startsWith("frila_aparelho="))).toBe(false);
    });

    it("HTTP 401 em /rpc/remover_dispositivo seguido de HTTP 500 na conferência do Auth NÃO limpa sessão e mantém sair=falhou", async () => {
      let chamadasUser = 0;
      fetchMock.mockImplementation(async (input: RequestInfo | URL) => {
        const url = urlDe(input);
        if (url.endsWith("/auth/v1/user")) {
          chamadasUser++;
          return chamadasUser === 1 ? jsonResponse(200, { id: USUARIO_ID }) : jsonResponse(500, { msg: "auth error" });
        }
        if (url.endsWith("/rpc/remover_dispositivo")) return jsonResponse(401, { code: "PGRST301", message: "JWT expired" });
        throw new Error(`Chamada inesperada: ${url}`);
      });

      const resposta = await enviarPeloMiddleware(sairAction as never, "/sair", {
        cookies: `__Host-frila-acesso=${TOKEN_VALIDO}; __Host-frila-renovacao=${REFRESH_SINTETICO}; frila_aparelho=${TOKEN_PUSH_SINTETICO}`,
      });
      expect(chamadasUser).toBe(2);
      expect(resposta.status).toBe(302);
      expect(resposta.headers.get("Location")).toContain("sair=falhou");
      expect(resposta.headers.getSetCookie().some((c) => c.startsWith("__Host-frila-acesso=;"))).toBe(false);
    });

    it("lote misto (401 + 500/null) em /rpc/remover_dispositivo não mascara falha transitória e mantém sair=falhou", async () => {
      const marca = await marcaDaConta(USUARIO_ID);
      const token1 = "fcm_token_lote_misto_111111111111";
      const token2 = "fcm_token_lote_misto_222222222222";
      const cookie1 = (await cookieDoRegistro(token1, marca, true)).split(";")[0];
      const cookie2 = (await cookieDoRegistro(token2, marca, true)).split(";")[0];

      fetchMock.mockImplementation(async (input: RequestInfo | URL, init?: RequestInit) => {
        const url = urlDe(input);
        if (url.endsWith("/auth/v1/user")) return jsonResponse(200, { id: USUARIO_ID });
        if (url.endsWith("/rpc/remover_dispositivo")) {
          const corpo = input instanceof Request ? await input.clone().text() : String(init?.body ?? "");
          if (corpo.includes(token1)) return jsonResponse(401, { code: "PGRST301" });
          return jsonResponse(500, { message: "transient error" });
        }
        throw new Error(`Chamada inesperada: ${url}`);
      });

      const resposta = await enviarPeloMiddleware(sairAction as never, "/sair", {
        cookies: `__Host-frila-acesso=${TOKEN_VALIDO}; __Host-frila-renovacao=${REFRESH_SINTETICO}; ${cookie1}; ${cookie2}`,
      });
      expect(resposta.status).toBe(302);
      expect(resposta.headers.get("Location")).toContain("sair=falhou");
    });

    it("(b) lote misto (removido + 401) sem sem_assinatura com Auth ainda ativo NÃO conclui saída e mantém sair=falhou", async () => {
      const marca = await marcaDaConta(USUARIO_ID);
      const tokenConfirmado = "fcm_token_confirmado_111111111111";
      const token401 = "fcm_token_nao_confirmado_22222222";
      const parConfirmado = (await cookieDoRegistro(tokenConfirmado, marca, true)).split(";")[0] ?? "";
      const par401 = (await cookieDoRegistro(token401, marca, true)).split(";")[0] ?? "";

      fetchMock.mockImplementation(async (input: RequestInfo | URL, init?: RequestInit) => {
        const url = urlDe(input);
        if (url.endsWith("/auth/v1/user")) return jsonResponse(200, { id: USUARIO_ID });
        if (url.endsWith("/rpc/remover_dispositivo")) {
          const corpo = input instanceof Request ? await input.clone().text() : String(init?.body ?? "");
          if (corpo.includes(tokenConfirmado)) return jsonResponse(200, { removido: true });
          return jsonResponse(401, { code: "PGRST301" });
        }
        throw new Error(`Chamada inesperada: ${url}`);
      });

      const resposta = await enviarPeloMiddleware(sairAction as never, "/sair", {
        cookies: `__Host-frila-acesso=${TOKEN_VALIDO}; __Host-frila-renovacao=${REFRESH_SINTETICO}; ${parConfirmado}; ${par401}`,
      });
      expect(resposta.status).toBe(302);
      expect(resposta.headers.get("Location")).toContain("sair=falhou");
      expect(resposta.headers.getSetCookie().some((c) => c.startsWith("__Host-frila-acesso=;"))).toBe(false);
    });

    it("(d) push 401 + Auth 401/404 confirmando sessão já inexistente limpa sessão, apaga só push confirmado e vai para /entrar", async () => {
      const marca = await marcaDaConta(USUARIO_ID);
      const tokenConfirmado = "fcm_token_confirmado_333333333333";
      const token401 = "fcm_token_nao_confirmado_44444444";
      const parConfirmado = (await cookieDoRegistro(tokenConfirmado, marca, true)).split(";")[0] ?? "";
      const par401 = (await cookieDoRegistro(token401, marca, true)).split(";")[0] ?? "";
      const nomeConfirmado = parConfirmado.split("=")[0] ?? "";
      const nome401 = par401.split("=")[0] ?? "";
      let chamadasUser = 0;

      fetchMock.mockImplementation(async (input: RequestInfo | URL, init?: RequestInit) => {
        const url = urlDe(input);
        if (url.endsWith("/auth/v1/user")) {
          chamadasUser++;
          return chamadasUser === 1
            ? jsonResponse(200, { id: USUARIO_ID })
            : jsonResponse(404, { error_code: "session_not_found" });
        }
        if (url.endsWith("/rpc/remover_dispositivo")) {
          const corpo = input instanceof Request ? await input.clone().text() : String(init?.body ?? "");
          if (corpo.includes(tokenConfirmado)) return jsonResponse(200, { removido: true });
          return jsonResponse(401, { code: "PGRST301" });
        }
        throw new Error(`Chamada inesperada: ${url}`);
      });

      const resposta = await enviarPeloMiddleware(sairAction as never, "/sair", {
        cookies: `__Host-frila-acesso=${TOKEN_VALIDO}; __Host-frila-renovacao=${REFRESH_SINTETICO}; ${parConfirmado}; ${par401}`,
      });
      expect(chamadasUser).toBe(2);
      await provarVoltaLimpaParaEntrada(resposta, { location: "/entrar" });
      const setCookies = resposta.headers.getSetCookie();
      expect(setCookies.some((c) => c.startsWith(`${nomeConfirmado}=;`) && c.includes("Max-Age=0"))).toBe(true);
      expect(setCookies.some((c) => c.startsWith(`${nome401}=`))).toBe(false);
    });

    it("(c) com sem_assinatura=sim (cancelamento confirmado) e 401 no push, Auth 204 conclui saída e limpa sessão + aparelho", async () => {
      let chamouLogout = 0;
      fetchMock.mockImplementation(async (input: RequestInfo | URL) => {
        const url = urlDe(input);
        if (url.endsWith("/auth/v1/user")) return jsonResponse(200, { id: USUARIO_ID });
        if (url.endsWith("/rpc/remover_dispositivo")) return jsonResponse(401, { code: "PGRST301" });
        if (url.includes("/auth/v1/logout")) {
          chamouLogout++;
          return new Response(null, { status: 204 });
        }
        throw new Error(`Chamada inesperada: ${url}`);
      });

      const resposta = await enviarPeloMiddleware(sairAction as never, "/sair", {
        cookies: `__Host-frila-acesso=${TOKEN_VALIDO}; __Host-frila-renovacao=${REFRESH_SINTETICO}; frila_aparelho=${TOKEN_PUSH_SINTETICO}`,
        dados: { [CAMPO_SEM_ASSINATURA]: "sim" },
      });
      expect(chamouLogout).toBe(1);
      await provarVoltaLimpaParaEntrada(resposta, { location: "/entrar", limpaAparelho: true });
    });

    it("remoção confirmada do push (200) + Auth 204 conclui saída normal limpando sessão e aparelho", async () => {
      let chamouLogout = 0;
      fetchMock.mockImplementation(async (input: RequestInfo | URL) => {
        const url = urlDe(input);
        if (url.endsWith("/auth/v1/user")) return jsonResponse(200, { id: USUARIO_ID });
        if (url.endsWith("/rpc/remover_dispositivo")) return jsonResponse(200, { removido: true });
        if (url.includes("/auth/v1/logout")) {
          chamouLogout++;
          return new Response(null, { status: 204 });
        }
        throw new Error(`Chamada inesperada: ${url}`);
      });

      const resposta = await enviarPeloMiddleware(sairAction as never, "/sair", {
        cookies: `__Host-frila-acesso=${TOKEN_VALIDO}; __Host-frila-renovacao=${REFRESH_SINTETICO}; frila_aparelho=${TOKEN_PUSH_SINTETICO}`,
      });
      expect(chamouLogout).toBe(1);
      await provarVoltaLimpaParaEntrada(resposta, { location: "/entrar", limpaAparelho: true });
    });

    it("HTTP 500 em /rpc/remover_dispositivo preserva proteção contra falha passageira (sair=falhou)", async () => {
      fetchMock.mockImplementation(async (input: RequestInfo | URL) => {
        const url = urlDe(input);
        if (url.endsWith("/auth/v1/user")) return jsonResponse(200, { id: "11111111-1111-4111-8111-111111111111" });
        if (url.endsWith("/rpc/remover_dispositivo")) return jsonResponse(500, { message: "internal error" });
        throw new Error(`Chamada inesperada: ${url}`);
      });

      const resposta = await enviarPeloMiddleware(sairAction as never, "/sair", {
        cookies: `__Host-frila-acesso=${TOKEN_VALIDO}; __Host-frila-renovacao=${REFRESH_SINTETICO}; frila_aparelho=${TOKEN_PUSH_SINTETICO}`,
      });
      expect(resposta.status).toBe(302);
      expect(resposta.headers.get("Location")).toContain("sair=falhou");
    });
  });

  describe("Sair de todos (/conta intencao=revogar_dispositivos)", () => {
    it("sessão revogada no middleware (401 em /auth/v1/user) volta para /entrar com cookies limpos e aviso humano", async () => {
      fetchMock.mockImplementation(async (input: RequestInfo | URL) => {
        const url = urlDe(input);
        if (url.endsWith("/auth/v1/user")) return jsonResponse(401, { error_code: "session_not_found" });
        throw new Error(`Chamada inesperada: ${url}`);
      });

      const resposta = await enviarPeloMiddleware(agirNaConta as never, "/conta", {
        cookies: `__Host-frila-acesso=${TOKEN_VALIDO}; __Host-frila-renovacao=${REFRESH_SINTETICO}`,
        dados: { intencao: "revogar_dispositivos" },
      });
      await provarVoltaLimpaParaEntrada(resposta, { location: "/entrar?sessao=envio" });
    });

    it("refresh recusado no middleware (401 em /auth/v1/token) volta para /entrar com cookies limpos e aviso humano", async () => {
      fetchMock.mockImplementation(async (input: RequestInfo | URL) => {
        const url = urlDe(input);
        if (url.includes("/auth/v1/token?grant_type=refresh_token")) return jsonResponse(401, { error: "invalid_grant" });
        throw new Error(`Chamada inesperada: ${url}`);
      });

      const resposta = await enviarPeloMiddleware(agirNaConta as never, "/conta", {
        cookies: `__Host-frila-acesso=${TOKEN_VENCIDO}; __Host-frila-renovacao=${REFRESH_SINTETICO}`,
        dados: { intencao: "revogar_dispositivos" },
      });
      await provarVoltaLimpaParaEntrada(resposta, { location: "/entrar?sessao=envio" });
    });

    it("HTTP 401 em /functions/v1/revogar-dispositivos volta para /entrar limpando sessão, dispositivo e aparelhos sem erro técnico", async () => {
      fetchMock.mockImplementation(async (input: RequestInfo | URL) => {
        const url = urlDe(input);
        if (url.endsWith("/auth/v1/user")) return jsonResponse(200, { id: "11111111-1111-4111-8111-111111111111" });
        if (url.endsWith("/functions/v1/revogar-dispositivos")) return jsonResponse(401, { code: "nao_autenticado", message: "Unauthorized" });
        throw new Error(`Chamada inesperada: ${url}`);
      });

      const resposta = await enviarPeloMiddleware(agirNaConta as never, "/conta", {
        cookies: `__Host-frila-acesso=${TOKEN_VALIDO}; __Host-frila-renovacao=${REFRESH_SINTETICO}; __Host-frila-dispositivo=disp-sintetico; frila_aparelho=${TOKEN_PUSH_SINTETICO}`,
        dados: { intencao: "revogar_dispositivos" },
      });
      await provarVoltaLimpaParaEntrada(resposta, { location: "/entrar", limpaDispositivo: true, limpaAparelho: true });
    });
  });

  describe("Trocar senha (/definir-senha)", () => {
    const dadosSenha = { origem: "alteracao", senha: "NovaSenhaForte!2026", confirmacao: "NovaSenhaForte!2026" };

    it("sessão revogada no middleware (401 em /auth/v1/user) volta para /entrar com cookies limpos e aviso humano", async () => {
      fetchMock.mockImplementation(async (input: RequestInfo | URL) => {
        const url = urlDe(input);
        if (url.endsWith("/auth/v1/user")) return jsonResponse(401, { error_code: "session_not_found" });
        throw new Error(`Chamada inesperada: ${url}`);
      });

      const resposta = await enviarPeloMiddleware(definirSenhaAction as never, "/definir-senha", {
        cookies: `__Host-frila-acesso=${TOKEN_VALIDO}; __Host-frila-renovacao=${REFRESH_SINTETICO}`,
        dados: dadosSenha,
      });
      await provarVoltaLimpaParaEntrada(resposta, { location: "/entrar?sessao=envio" });
    });

    it("refresh recusado no middleware (401 em /auth/v1/token) volta para /entrar com cookies limpos e aviso humano", async () => {
      fetchMock.mockImplementation(async (input: RequestInfo | URL) => {
        const url = urlDe(input);
        if (url.includes("/auth/v1/token?grant_type=refresh_token")) return jsonResponse(401, { error: "invalid_grant" });
        throw new Error(`Chamada inesperada: ${url}`);
      });

      const resposta = await enviarPeloMiddleware(definirSenhaAction as never, "/definir-senha", {
        cookies: `__Host-frila-acesso=${TOKEN_VENCIDO}; __Host-frila-renovacao=${REFRESH_SINTETICO}`,
        dados: dadosSenha,
      });
      await provarVoltaLimpaParaEntrada(resposta, { location: "/entrar?sessao=envio" });
    });

    it("HTTP 401 em /functions/v1/definir-senha volta para /entrar com cookies limpos e sem erro técnico", async () => {
      fetchMock.mockImplementation(async (input: RequestInfo | URL) => {
        const url = urlDe(input);
        if (url.endsWith("/auth/v1/user")) return jsonResponse(200, { id: "11111111-1111-4111-8111-111111111111" });
        if (url.endsWith("/functions/v1/definir-senha")) return jsonResponse(401, { code: "nao_autenticado", message: "JWT revoked" });
        throw new Error(`Chamada inesperada: ${url}`);
      });

      const resposta = await enviarPeloMiddleware(definirSenhaAction as never, "/definir-senha", {
        cookies: `__Host-frila-acesso=${TOKEN_VALIDO}; __Host-frila-renovacao=${REFRESH_SINTETICO}`,
        dados: dadosSenha,
      });
      await provarVoltaLimpaParaEntrada(resposta, { location: "/entrar" });
    });

    it("refresh recusado após gravar senha (401 em /auth/v1/token via sessaoDepoisDaSenha) volta para /entrar com cookies limpos e sem erro técnico", async () => {
      fetchMock.mockImplementation(async (input: RequestInfo | URL) => {
        const url = urlDe(input);
        if (url.endsWith("/auth/v1/user")) return jsonResponse(200, { id: "11111111-1111-4111-8111-111111111111" });
        if (url.endsWith("/functions/v1/definir-senha")) return jsonResponse(200, { ok: true, sessao: null });
        if (url.includes("/auth/v1/token?grant_type=refresh_token")) return jsonResponse(401, { error: "invalid_grant" });
        throw new Error(`Chamada inesperada: ${url}`);
      });

      const resposta = await enviarPeloMiddleware(definirSenhaAction as never, "/definir-senha", {
        cookies: `__Host-frila-acesso=${TOKEN_PENDENTE}; __Host-frila-renovacao=${REFRESH_SINTETICO}`,
        dados: { origem: "pendente", senha: "NovaSenhaForte!2026", confirmacao: "NovaSenhaForte!2026" },
      });
      await provarVoltaLimpaParaEntrada(resposta, { location: "/entrar" });
    });
  });
});
