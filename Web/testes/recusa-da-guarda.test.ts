/**
 * A guarda de autenticação do servidor roda antes de toda função. A recusa dela é certa (nada foi gravado) e leva à tela
 * que resolve. Middleware e cliente da API de verdade; só o Auth e o servidor são de mentira. Dados sintéticos.
 */
import { execFileSync } from "node:child_process";
import { existsSync } from "node:fs";
import { fileURLToPath } from "node:url";
import { RouterContextProvider } from "react-router";
import { beforeEach, describe, expect, it, vi } from "vitest";

import { contextoDaSessao } from "../app/contexto";
import { action as entrar } from "../app/rotas/entrar";
import { middlewareDeSessao } from "../app/servidor/middleware-de-sessao";
import { criarApiDoUsuario } from "../app/servidor/saida-rest";
import { semConclusao } from "../app/servidor/sem-resposta";

const auth = vi.hoisted(() => ({ conferir: vi.fn(), renovar: vi.fn(), autenticarSenha: vi.fn(), confirmarDispositivoOtp: vi.fn(), documentoLigado: false }));
const ambiente = vi.hoisted(() => ({ apiDoUsuario: (() => ({})) as (sessao: never) => unknown }));
vi.mock("../app/servidor/deste-ambiente", () => ({ authDesteAmbiente: () => auth, apiDoUsuario: (sessao: never) => ambiente.apiDoUsuario(sessao), emailsDeDemonstracao: () => new Set<string>() }));

const b64 = (o: unknown) => btoa(JSON.stringify(o)).replace(/\+/g, "-").replace(/\//g, "_").replace(/=+$/, "");
const jwt = `${b64({ alg: "x" })}.${b64({ sub: "u1", email: "ana@frila.test", exp: Math.floor(Date.now() / 1000) + 3600, app_metadata: {} })}.x`;

/** Um pedido em que a rota envia uma função ao servidor e ele responde com `status` e `code`. */
async function pedir(caminho: string, metodo: "GET" | "POST", status: number, code: string) {
  const context = new RouterContextProvider();
  const request = new Request(`https://frilabr.com/app${caminho}`, { method: metodo, headers: { Cookie: `__Host-frila-acesso=${jwt}; __Host-frila-renovacao=r; __Host-frila-dispositivo=lembrado` } });
  const resposta = (await middlewareDeSessao({ request, context, params: {}, url: new URL(request.url) } as never, async () => {
    const api = criarApiDoUsuario({ url: "https://servidor.test", chavePublicavel: "sintetica" }, context.get(contextoDaSessao) ?? { acesso: "", visitante: null }, {
      chaves: {},
      fetch: async () => Response.json({ code, message: code, details: null, hint: null }, { status }),
    });
    await api.POST("/rpc/definir_preferencia_chamadas", { body: { antecedencia_minima_h: 6 } });
    return new Response("tela");
  })) as Response;
  return { para: resposta.headers.get("Location")?.replace("https://frilabr.com/app", "") ?? null, cookies: resposta.headers.getSetCookie() };
}

beforeEach(() => {
  auth.conferir.mockReset().mockResolvedValue({ ok: true });
  auth.documentoLigado = false;
});

describe("para onde a recusa da guarda leva", () => {
  it("senha pendente: à tela de definir a senha, sem perder a sessão", async () => {
    const saida = await pedir("/preferencias", "POST", 403, "senha_pendente");
    expect(saida.para).toBe("/definir-senha?origem=pendente");
    expect(saida.cookies.join()).not.toContain("Max-Age=0");
    // Na própria tela da senha não há volta sem fim.
    expect((await pedir("/definir-senha", "POST", 403, "senha_pendente")).para).toBeNull();
  });

  it("aparelho não verificado: a sessão da web sai e a pessoa entra de novo, com o aparelho lembrado intacto", async () => {
    for (const [metodo, destino] of [["GET", "/entrar"], ["POST", "/entrar?sessao=envio"]] as const) {
      const saida = await pedir("/preferencias", metodo, 401, "dispositivo_nao_verificado");
      expect(saida.para).toBe(destino);
      for (const nome of ["__Host-frila-acesso=;", "__Host-frila-renovacao=;"]) expect(saida.cookies.some((c) => c.startsWith(nome) && c.includes("Max-Age=0"))).toBe(true);
      expect(saida.cookies.join()).not.toContain("__Host-frila-dispositivo");
    }
  });

  it("outra recusa fica com a tela que a pediu", async () => {
    expect((await pedir("/preferencias", "POST", 403, "sem_permissao")).para).toBeNull();
    expect((await pedir("/preferencias", "POST", 401, "nao_autenticado")).para).toBeNull();
  });

  it("sessão que o servidor não aceita, numa leitura: sai da web e vai entrar, com o aparelho lembrado intacto", async () => {
    const saida = await pedir("/preferencias", "GET", 401, "nao_autenticado");
    expect(saida.para).toBe("/entrar");
    for (const nome of ["__Host-frila-acesso=;", "__Host-frila-renovacao=;"]) expect(saida.cookies.some((c) => c.startsWith(nome) && c.includes("Max-Age=0"))).toBe(true);
    expect(saida.cookies.join()).not.toContain("__Host-frila-dispositivo");
    expect((await pedir("/preferencias", "GET", 403, "sem_permissao")).para).toBeNull();
  });
});

// Com o documento ligado, o porteiro lê a conta antes da action, ainda com a sessão antiga, e essa leitura pode ser
// recusada. A entrada que dá certo grava a sessão nova, e é ela que vale.
describe("a sessão nova vence a recusa da antiga", () => {
  const nova = { access_token: "novo", refresh_token: "renovacao-nova", token_type: "bearer", expires_in: 3600 };

  async function enviar(campos: Record<string, string>, status: number, code: string) {
    auth.documentoLigado = true;
    ambiente.apiDoUsuario = (sessao) => criarApiDoUsuario({ url: "https://servidor.test", chavePublicavel: "sintetica" }, sessao, { chaves: {}, fetch: async () => Response.json({ code, message: code }, { status }) });
    const context = new RouterContextProvider();
    const request = new Request("https://frilabr.com/app/entrar", { method: "POST", headers: { Cookie: `__Host-frila-acesso=${jwt}; __Host-frila-renovacao=r` }, body: new URLSearchParams(campos) });
    const resposta = (await middlewareDeSessao({ request, context, params: {}, url: new URL(request.url) } as never, async () => {
      try {
        await entrar({ request, context, params: {} } as never);
        return new Response("tela");
      } catch (saida) {
        if (saida instanceof Response) return saida;
        throw saida;
      }
    })) as Response;
    expect(context.get(contextoDaSessao)?.recusaDaGuarda, "a leitura com a sessão antiga foi mesmo recusada").toBe(code);
    return { para: resposta.headers.get("Location"), cookies: resposta.headers.getSetCookie() };
  }

  const ENTRADAS: [string, Record<string, string>][] = [
    ["por senha", { email: "pessoa@exemplo.invalid", senha: "senha-sintetica" }],
    ["pelo código do aparelho", { intencao: "confirmar_desafio", email: "pessoa@exemplo.invalid", desafio_id: "d1", codigo: "123456" }],
  ];

  beforeEach(() => {
    auth.autenticarSenha.mockReset().mockResolvedValue({ ok: true, status: "autenticado", sessao: nova, precisaDefinirSenha: false });
    auth.confirmarDispositivoOtp.mockReset().mockResolvedValue({ ok: true, sessao: nova, precisaDefinirSenha: false });
  });

  it.each(ENTRADAS)("entrada %s: os cookies novos ficam, e ninguém é mandado entrar de novo", async (_como, campos) => {
    for (const [status, code] of [[401, "dispositivo_nao_verificado"], [403, "senha_pendente"]] as const) {
      const saida = await enviar(campos, status, code);
      expect(saida.para).toBe("/");
      expect(saida.cookies.some((c) => c.startsWith("__Host-frila-acesso=novo"))).toBe(true);
      expect(saida.cookies.filter((c) => c.includes("Max-Age=0"))).toEqual([]);
    }
  });
});

// A lista vem do próprio servidor quando o `frila-backend` está ao lado; sem ele (a CI da web), o caso é pulado.
const BACKEND = [process.env.FRILA_BACKEND, ...["../../../frila-backend", "../../../../frila-backend"].map((caminho) => fileURLToPath(new URL(caminho, import.meta.url)))].find(
  (pasta) => pasta && existsSync(`${pasta}/supabase/migrations`),
);

describe.skipIf(!BACKEND)("a guarda do servidor", () => {
  it("toda recusa dela conta como certa: uma nova não escapa", () => {
    const git = (...args: string[]) => execFileSync("git", ["-C", BACKEND ?? "", ...args], { encoding: "utf8", maxBuffer: 20_000_000 });
    const marca = "create or replace function requisicao.conferir_limite";
    const ultima = git("grep", "-l", marca, "origin/develop", "--", "supabase/migrations").trim().split("\n").sort().at(-1) ?? "";
    const corpo = git("show", ultima).split(marca)[1]?.split("\nend $$;")[0] ?? "";
    const recusas = [...corpo.matchAll(/erro\((\d{3}),\s*'([a-z_]+)'/g)].map(([, status, codigo]) => ({ status: Number(status), codigo: codigo ?? "" }));
    expect(recusas.length).toBeGreaterThanOrEqual(4);
    expect(recusas.filter(({ status, codigo }) => semConclusao(new Response(null, { status }), undefined, { code: codigo }))).toEqual([]);
  });
});
