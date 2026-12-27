/**
 * As páginas que abrem sem conta abrem também para quem entrou e ainda tem a senha ou o documento pendente; as que pedem
 * conta continuam levando à etapa. Middleware e Auth de verdade, rede de mentira. Dados sintéticos.
 */
import { RouterContextProvider } from "react-router";
import { beforeEach, describe, expect, it, vi } from "vitest";

import { contextoDaSessao } from "../app/contexto";
import { middlewareDeSessao } from "../app/servidor/middleware-de-sessao";

const env = vi.hoisted(() => ({}) as Record<string, string>);
vi.mock("cloudflare:workers", () => ({ env, waitUntil: () => undefined }));

const UID = "11111111-1111-4111-8111-111111111111";
const jwt = ({ senha = false, vence = 3600 } = {}) =>
  `eyJhbGciOiJub25lIn0.${Buffer.from(JSON.stringify({ sub: UID, exp: Math.floor(Date.now() / 1000) + vence, app_metadata: { precisa_definir_senha: senha } })).toString("base64url")}.assinatura`;
let faltaDocumento = false;
const rede = vi.fn(async (entrada: RequestInfo | URL, init?: RequestInit) => {
  const { pathname } = new URL(new Request(entrada, init).url);
  if (pathname.startsWith("/auth/v1/")) return Response.json({ id: UID, email: "p@example.com", access_token: jwt(), refresh_token: "r2", token_type: "bearer", expires_in: 3600 });
  if (pathname.endsWith("/rpc/minha_conta")) return Response.json({ perfil: "contratante", nome: "Pessoa Sintética", falta_documento: faltaDocumento });
  return Response.json({});
});

beforeEach(() => {
  Object.assign(env, { SUPABASE_URL: "https://sintetico.test", SUPABASE_CHAVE_PUBLICAVEL: "sb_publishable_sintetica", LOGIN_DOCUMENTO: "ligado", WEB_LIGADA: "1" });
  faltaDocumento = false;
  rede.mockClear();
  vi.stubGlobal("fetch", rede);
});

async function pedir(caminho: string, cookies: string) {
  const request = new Request(`https://frilabr.com/app${caminho}`, { headers: { Cookie: cookies } });
  const context = new RouterContextProvider();
  const resposta = (await middlewareDeSessao({ request, context, params: {}, url: new URL(request.url) } as never, async () => new Response("a página"))) as Response;
  return { resposta, context };
}

const PUBLICAS = ["/v/0b8a7c6d-5e4f-4a3b-8c2d-1e0f9a8b7c6d", "/como-funciona/casa", "/como-funciona/profissional", "/perguntas", "/sitemap.xml", "/instalar", "/avisos/texto-neutro"];
const DE_CONTA = ["", "/vagas", "/vagas/0b8a7c6d-5e4f-4a3b-8c2d-1e0f9a8b7c6d", "/turnos", "/painel", "/perfil", "/entrar", "/criar-conta", "/avisos", "/aviso", "/perguntas-de-outra-coisa", "/v", "/v/abc/editar"];
const PENDENCIAS = [
  ["senha pendente", () => `__Host-frila-acesso=${jwt({ senha: true })}`, () => {}, "/app/definir-senha?origem=pendente"],
  ["documento pendente", () => `__Host-frila-acesso=${jwt()}`, () => (faltaDocumento = true), "/app/conta/documento"],
] as const;

describe.each(PENDENCIAS)("com %s", (_qual, cookies, preparar, destino) => {
  beforeEach(() => void preparar());

  it.each(PUBLICAS.flatMap((caminho) => [caminho, `${caminho}.data`, `${caminho}/`]))("%s abre, com a sessão de quem entrou", async (caminho) => {
    const { resposta, context } = await pedir(caminho, cookies());
    expect(resposta.headers.get("Location")).toBeNull();
    expect(await resposta.text()).toBe("a página");
    expect(context.get(contextoDaSessao)?.usuarioId).toBe(UID);
  });

  it.each(DE_CONTA)("%s continua levando à etapa", async (caminho) => {
    const { resposta } = await pedir(caminho, cookies());
    expect(resposta.status).toBe(302);
    expect(resposta.headers.get("Location")).toBe(`https://frilabr.com${destino}`);
  });
});

it("na página pública, o token vencido é renovado e o cookie novo vai na resposta", async () => {
  const { resposta } = await pedir("/perguntas", `__Host-frila-acesso=${jwt({ vence: -10 })}; __Host-frila-renovacao=r1`);
  expect(resposta.headers.getSetCookie().join()).toContain("__Host-frila-acesso=");
});
