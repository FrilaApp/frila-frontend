/**
 * A denúncia sem conta não depende de sessão: quem está com a senha ou o documento pendente também avisa, e a página não
 * lê, não renova e não apaga cookie. Middleware e Auth de verdade, rede de mentira. Dados sintéticos.
 */
import { RouterContextProvider } from "react-router";
import { beforeEach, describe, expect, it, vi } from "vitest";

import { contextoDaSessao } from "../app/contexto";
import { loader as carregarRaiz } from "../app/root";
import { loader as carregarPagina } from "../app/rotas/denunciar-imagem-intima";
import { middlewareDeSessao } from "../app/servidor/middleware-de-sessao";

const env = vi.hoisted(() => ({}) as Record<string, string>);
vi.mock("cloudflare:workers", () => ({ env, waitUntil: () => undefined }));

const UID = "11111111-1111-4111-8111-111111111111";
const jwt = ({ senha = false, vence = 3600 } = {}) =>
  `eyJhbGciOiJub25lIn0.${Buffer.from(JSON.stringify({ sub: UID, exp: Math.floor(Date.now() / 1000) + vence, app_metadata: { precisa_definir_senha: senha } })).toString("base64url")}.assinatura`;

const mundo = { auth: 200, faltaDocumento: false };
const rede = vi.fn(async (entrada: RequestInfo | URL, init?: RequestInit) => {
  const { pathname } = new URL(new Request(entrada, init).url);
  if (pathname.startsWith("/auth/v1/")) return Response.json(mundo.auth === 200 ? { id: UID, email: "p@example.com", access_token: jwt(), refresh_token: "r2", token_type: "bearer", expires_in: 3600 } : { code: "bad_jwt" }, { status: mundo.auth });
  if (pathname.endsWith("/rpc/minha_conta")) return Response.json({ perfil: "contratante", nome: "Pessoa Sintética", falta_documento: mundo.faltaDocumento });
  return Response.json({});
});

beforeEach(() => {
  Object.assign(env, { SUPABASE_URL: "https://sintetico.test", SUPABASE_CHAVE_PUBLICAVEL: "sb_publishable_sintetica", LOGIN_DOCUMENTO: "ligado", DENUNCIA_SEM_CONTA: "ligado", WEB_LIGADA: "1" });
  Object.assign(mundo, { auth: 200, faltaDocumento: false });
  rede.mockClear();
  vi.stubGlobal("fetch", rede);
});

/** Um pedido pelo middleware da raiz. `rota` é o que vem depois dele. */
async function pedir(caminho: string, cookies: string, method = "GET") {
  const request = new Request(`https://frilabr.com${caminho}`, { method, headers: { Cookie: cookies } });
  const context = new RouterContextProvider();
  const argumentos = { request, context, params: {}, url: new URL(request.url) } as never;
  const rota = vi.fn(async () => new Response("a rota"));
  const resposta = (await middlewareDeSessao(argumentos, rota)) as Response;
  return { resposta, rota, context, argumentos };
}

const CASOS = [
  ["com senha pendente", () => `__Host-frila-acesso=${jwt({ senha: true })}`, () => {}],
  ["com documento pendente", () => `__Host-frila-acesso=${jwt()}`, () => (mundo.faltaDocumento = true)],
  ["com o token vencido, a renovar", () => `__Host-frila-acesso=${jwt({ vence: -10 })}; __Host-frila-renovacao=r1`, () => {}],
  ["com a sessão recusada pelo Auth", () => `__Host-frila-acesso=${jwt()}`, () => (mundo.auth = 401)],
] as const;
const PAGINA = ["/app/denunciar-imagem-intima", "/app/denunciar-imagem-intima.data", "/app/denunciar-imagem-intima/", "/app/denunciar-imagem-intima/_.data", "/app/Denunciar-Imagem-Intima"];

describe.each(CASOS)("quem está %s", (_qual, cookies, preparar) => {
  beforeEach(() => void preparar());

  it("nas outras páginas, a sessão age (o caso é de verdade)", async () => {
    const { resposta } = await pedir("/app/v/abc", cookies());
    expect(rede).toHaveBeenCalled();
    expect(resposta.status === 302 || resposta.headers.getSetCookie().length > 0).toBe(true);
  });

  it.each(PAGINA)("em %s, a página abre e o envio entra, sem tocar na sessão", async (caminho) => {
    for (const method of ["GET", "POST"]) {
      const { resposta, rota, context } = await pedir(caminho, cookies(), method);
      expect(rota).toHaveBeenCalledOnce();
      expect(await resposta.text()).toBe("a rota");
      expect(resposta.headers.getSetCookie()).toEqual([]);
      expect(context.get(contextoDaSessao)).toBeNull();
    }
    expect(rede).not.toHaveBeenCalled();
  });

  it("desligada, é 404 também para essa conta", async () => {
    delete env.DENUNCIA_SEM_CONTA;
    const { resposta } = await pedir(PAGINA[0] as string, cookies());
    expect(resposta.status).toBe(200);
    expect(() => carregarPagina()).toThrow(expect.objectContaining({ init: { status: 404 } }));
  });
});

describe("a raiz, na página sem conta", () => {
  it.each(PAGINA)("em %s, não diz às outras abas que a sessão acabou", async (caminho) => {
    const { argumentos } = await pedir(caminho, `__Host-frila-acesso=${jwt()}`);
    const dados = carregarRaiz(argumentos) as Record<string, unknown>;
    expect(dados).not.toHaveProperty("semSessao");
    expect(dados.foraDaSessao).toBe(true);
  });

  it("nas outras, sem cookie, continua dizendo", async () => {
    const { argumentos } = await pedir("/app/entrar", "");
    const dados = carregarRaiz(argumentos) as Record<string, unknown>;
    expect(dados.semSessao).toBe(true);
    expect(dados).not.toHaveProperty("foraDaSessao");
  });
});
