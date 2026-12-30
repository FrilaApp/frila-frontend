/**
 * O envio confere a conta da tela. Todo `POST` de quem está na sessão leva o resumo da conta que a tela mostrava; se não
 * for o dela, nada roda e a página vem de novo. Middleware de verdade; Auth e servidor de mentira. Dados sintéticos.
 */
import type { RouteConfigEntry } from "@react-router/dev/routes";
import { RouterContextProvider } from "react-router";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";

import { CAMPO_DA_CONTA, DO_SERVIDOR } from "../app/conta-da-tela";
import rotas from "../app/routes";
import { ISENTAS, marcarFormularios } from "../app/servidor/conta-da-tela";
import { contextoDaSessao } from "../app/contexto";
import { action as registro } from "../app/rotas/avisos-registro";
import { middlewareDeSessao } from "../app/servidor/middleware-de-sessao";
import { marcaDaConta } from "../app/servidor/push";

vi.mock("cloudflare:workers", () => ({ env: { SUPABASE_URL: "https://servidor.test", SUPABASE_CHAVE_PUBLICAVEL: "sb_publishable_sintetica", WEB_LIGADA: "1" }, waitUntil: () => undefined }));

const b64 = (o: unknown) => btoa(JSON.stringify(o)).replace(/\+/g, "-").replace(/\//g, "_").replace(/=+$/, "");
const tokenDe = (sub: string, n = 0) => `${b64({ alg: "x" })}.${b64({ sub, n, email: `${sub}@exemplo.com.br`, exp: Math.floor(Date.now() / 1000) + 3600 })}.x`;
const cookiesDe = (sub: string) => `__Host-frila-acesso=${tokenDe(sub)}; __Host-frila-renovacao=r`;
const DA_SESSAO = await marcaDaConta("conta-b");
const DE_OUTRA = await marcaDaConta("conta-a");
const CODIGO = "a".repeat(64);
const ID = "0a1b2c3d-0000-4000-8000-000000000001";

const pedidosAoServidor: string[] = [];
beforeEach(() => {
  pedidosAoServidor.length = 0;
  vi.stubGlobal("fetch", async (entrada: Request | string | URL) => {
    const caminho = new URL(entrada instanceof Request ? entrada.url : String(entrada)).pathname;
    if (caminho === "/auth/v1/user") return Response.json({ id: "conta-b", email: "conta-b@exemplo.com.br", app_metadata: {} });
    if (caminho === "/auth/v1/token") return Response.json({ access_token: tokenDe("conta-b", 1), refresh_token: "renovacao-nova", token_type: "bearer", expires_in: 3600 });
    pedidosAoServidor.push(caminho);
    return Response.json({});
  });
});
afterEach(() => vi.unstubAllGlobals());

/** Passa o envio pelo middleware. `acao` é o que a rota receberia; sem ela ser chamada, nada foi feito. */
async function enviar(caminho: string, corpo: BodyInit | undefined, opcoes: { cookies?: string; cabecalhos?: Record<string, string>; acao?: (request: Request) => Promise<Response> } = {}) {
  const context = new RouterContextProvider();
  const request = new Request(`https://frilabr.com${caminho}`, { method: "POST", headers: { Cookie: opcoes.cookies ?? cookiesDe("conta-b"), ...opcoes.cabecalhos }, ...(corpo === undefined ? {} : { body: corpo }) });
  let agiu = false;
  const resposta = (await middlewareDeSessao({ request, context, params: {}, url: new URL(request.url) } as never, async () => {
    agiu = true;
    return opcoes.acao ? opcoes.acao(request) : new Response("feito");
  })) as Response;
  return { agiu, resposta, para: resposta.headers.get("Location")?.replace("https://frilabr.com", "") ?? null };
}
const campos = (conta: string | null, outros: Record<string, string> = {}) => new URLSearchParams({ ...outros, ...(conta === null ? {} : { [CAMPO_DA_CONTA]: conta }) });

// As rotas com envio saem do próprio `routes.ts`: rota nova entra aqui sozinha.
const modulos = import.meta.glob<{ action?: unknown }>("../app/rotas/**/*.{ts,tsx}", { eager: true });
function comEnvio(lista: RouteConfigEntry[], prefixo = ""): string[] {
  return lista.flatMap((rota) => {
    const caminho = [prefixo, rota.path ?? ""].filter(Boolean).join("/");
    const modulo = modulos[`../app/${rota.file}`];
    expect(modulo, rota.file).toBeDefined();
    return [...(modulo?.action ? [`/${caminho.replace("*", "equipe").replace(/:\w+/g, ID)}`] : []), ...comEnvio(rota.children ?? [], caminho)];
  });
}
const COM_ENVIO = comEnvio(rotas as RouteConfigEntry[]);
/** A lista das isentas, escrita de novo aqui: tirar uma rota da conferência pede mudar o teste. */
const ISENTAS_ESPERADAS = ["/avisos/registro", "/criar-conta", "/denunciar-imagem-intima", "/entrar", "/entrar/google/retorno", "/recuperar-senha"];
const CONFEREM = COM_ENVIO.filter((rota) => !ISENTAS_ESPERADAS.includes(rota));

it("as isentas são exatamente estas, e a varredura enxerga as rotas com envio", () => {
  expect([...ISENTAS].sort()).toEqual(ISENTAS_ESPERADAS);
  expect(CONFEREM.length).toBeGreaterThan(30);
  for (const rota of ["/definir-senha", "/sair", "/aceitar-termos", "/convite", "/cadastro", "/conta", "/conta/meus-dados", "/conta/relatorio/arquivo", "/equipe", "/perfil/foto"]) expect(CONFEREM).toContain(rota);
});

/** O mesmo endereço como o roteador o aceita: por dados (com JavaScript), com barra no fim e em maiúsculas. */
const formas = (rota: string) => [`/app${rota}`, `/app${rota}.data`, `/app${rota}/`, `/app${rota.toUpperCase()}`];

describe.each(CONFEREM)("%s", (rota) => {
  it.each([["de outra conta", DE_OUTRA], ["sem o campo", null]] as const)("envio %s: nada é feito, e a página vem de novo com o aviso", async (_caso, conta) => {
    for (const caminho of formas(rota)) {
      const { agiu, resposta, para } = await enviar(caminho, campos(conta, { token: CODIGO }));
      expect(agiu, caminho).toBe(false);
      expect(resposta.status, caminho).toBe(303);
      expect(resposta.headers.get("X-Remix-Reload-Document"), caminho).toBe("true");
      expect(para, caminho).toBe(rota === "/convite" ? `/app/convite?conta=mudou#${CODIGO}` : "/app/?conta=mudou");
    }
    expect(pedidosAoServidor).toEqual([]);
  });

  it("envio com a conta da sessão: segue para a ação", async () => {
    for (const caminho of formas(rota)) expect((await enviar(caminho, campos(DA_SESSAO))).agiu, caminho).toBe(true);
  });
});

it.each([...ISENTAS])("%s segue sem o campo", async (rota) => {
  expect((await enviar(`/app${rota}`, campos(null))).agiu).toBe(true);
});

describe("o que a conferência não pode estragar", () => {
  it("a ação ainda lê o corpo inteiro, por texto e com arquivo", async () => {
    const arquivo = new Uint8Array(300_000).map((_, i) => i % 251);
    const formulario = new FormData();
    formulario.set(CAMPO_DA_CONTA, DA_SESSAO);
    formulario.set("intencao", "enviar");
    formulario.set("foto", new Blob([arquivo], { type: "image/jpeg" }), "foto.jpg");
    let lido: FormData | undefined;
    const acao = async (request: Request) => ((lido = await request.formData()), new Response("feito"));
    expect((await enviar("/app/perfil/foto", formulario, { acao })).agiu).toBe(true);
    expect(lido?.get("intencao")).toBe("enviar");
    expect(new Uint8Array(await (lido?.get("foto") as Blob).arrayBuffer())).toEqual(arquivo);

    expect((await enviar("/app/preferencias", campos(DA_SESSAO, { antecedencia: "24" }), { acao })).agiu).toBe(true);
    expect(lido?.get("antecedencia")).toBe("24");
  });

  it("corpo acima do teto, ilegível ou com o campo repetido: nada é feito", async () => {
    const grande = campos(DA_SESSAO, { texto: "x".repeat(6 * 1024 * 1024) });
    expect((await enviar("/app/perfil", grande)).agiu).toBe(false);
    expect((await enviar("/app/perfil", "isto não é um formulário", { cabecalhos: { "Content-Type": "application/json" } })).agiu).toBe(false);
    const repetido = campos(DA_SESSAO);
    repetido.append(CAMPO_DA_CONTA, DE_OUTRA);
    expect((await enviar("/app/perfil", repetido)).agiu).toBe(false);
    expect((await enviar("/app/sair", undefined)).agiu).toBe(false);
  });

  it("com o token renovado neste pedido: a mesma conta segue, e a recusa leva os cookies novos", async () => {
    // Só a renovação: o acesso venceu, e o Auth devolve um token novo da mesma conta.
    const cookies = "__Host-frila-renovacao=r";
    const segue = await enviar("/app/perfil", campos(DA_SESSAO), { cookies });
    expect(segue.agiu).toBe(true);
    const recusa = await enviar("/app/perfil", campos(DE_OUTRA), { cookies });
    expect(recusa.agiu).toBe(false);
    expect(recusa.resposta.headers.getSetCookie().join()).toContain("__Host-frila-renovacao=renovacao-nova");
    expect(recusa.resposta.headers.getSetCookie().join()).not.toContain("Max-Age=0");
  });

  it("o convite só devolve ao endereço um código com o formato certo", async () => {
    expect((await enviar("/app/convite", campos(DE_OUTRA, { token: "a\r\nSet-Cookie: x=1" }))).para).toBe("/app/convite?conta=mudou");
  });

  it("quem não entrou não passa por esta conferência", async () => {
    expect((await enviar("/app/entrar", campos(null), { cookies: "" })).agiu).toBe(true);
    expect((await enviar("/app/perfil", campos(null), { cookies: "" })).agiu).toBe(true);
  });
});

describe("o servidor escreve a conta em cada formulário de envio do HTML", () => {
  const escritos: Array<{ seletor: string; html: string }> = [];
  beforeEach(() => {
    escritos.length = 0;
    vi.stubGlobal(
      "HTMLRewriter",
      class {
        private regra: { seletor: string; html: string } = { seletor: "", html: "" };
        on(seletor: string, ouvinte: { element: (e: { append: (html: string) => void }) => void }) {
          ouvinte.element({ append: (html) => (this.regra = { seletor, html }) });
          return this;
        }
        transform(resposta: Response) {
          escritos.push(this.regra);
          return resposta;
        }
      },
    );
  });
  const pagina = (tipo = "text/html; charset=utf-8") => new Response("<form method=post></form>", { headers: { "Content-Type": tipo } });
  const pedido = (caminho: string) => new Request(`https://frilabr.com/app${caminho}`);

  it("um campo escondido, com a marca do servidor, só nos formulários de POST", () => {
    marcarFormularios(pedido("/perfil"), pagina(), DA_SESSAO);
    expect(escritos).toEqual([{ seletor: 'form[method="post" i]', html: `<input type="hidden" name="${CAMPO_DA_CONTA}" value="${DA_SESSAO}" ${DO_SERVIDOR}="">` }]);
  });

  it.each([
    ["sem sessão", "/perfil", undefined, "text/html"],
    ["a página sem conexão, que fica guardada no aparelho", "/sem-conexao", DA_SESSAO, "text/html"],
    ["o que não é HTML", "/conta/meus-dados", DA_SESSAO, "application/json"],
  ] as const)("nada %s", (_caso, caminho, conta, tipo) => {
    marcarFormularios(pedido(caminho), pagina(tipo), conta);
    expect(escritos).toEqual([]);
  });

  it("a página de quem está logado sai marcada pelo middleware", async () => {
    const context = new RouterContextProvider();
    const request = new Request("https://frilabr.com/app/perfil", { headers: { Cookie: cookiesDe("conta-b") } });
    await middlewareDeSessao({ request, context, params: {}, url: new URL(request.url) } as never, async () => pagina());
    expect(escritos.map(({ html }) => html.includes(`value="${DA_SESSAO}"`))).toEqual([true]);
  });
});

it("desligar os avisos pela tela de outra conta não desliga o registro de quem está na sessão", async () => {
  const pedir = async (marca: string | null) => {
    const context = new RouterContextProvider();
    context.set(contextoDaSessao, { acesso: "a.b.c", usuarioId: "conta-b", email: null, visitante: null });
    const request = new Request("https://frilabr.com/app/avisos/registro", { method: "POST", body: new URLSearchParams({ intencao: "desligar", ...(marca ? { marca } : {}) }) });
    return (await (await registro({ request, context, params: {} } as never) as Response).json()) as { estado: string };
  };
  expect((await pedir(DE_OUTRA)).estado).toBe("outra_conta");
  expect((await pedir(null)).estado).toBe("outra_conta");
  expect((await pedir(DA_SESSAO)).estado).toBe("desligado");
});
