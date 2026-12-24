/**
 * Entrada direta pelo Google: ida sem o endereço do Supabase, volta por POST e conclusão com a sessão à vista.
 * Passa pelo porteiro, pelo middleware de sessão e pelas rotas de verdade. Sem rede: o Supabase é sintético e recusa
 * `id_token` repetido, como a `autenticar-social`. Dados sintéticos.
 */
import { createHash } from "node:crypto";
import { createStaticHandler, RouterContextProvider } from "react-router";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";

import { loader as entrarLoader } from "../app/rotas/entrar";
import { loader as idaLoader } from "../app/rotas/entrar-google";
import { action as voltaAction, loader as voltaLoader } from "../app/rotas/entrar-google-retorno";
import { clienteDoGoogleDireto } from "../app/servidor/ambiente";
import { idTokenServe, iguaisEmTempoConstante } from "../app/servidor/google-direto";
import { middlewareDeSessao } from "../app/servidor/middleware-de-sessao";
import { respostaAntesDoApp } from "../app/servidor/porteiro";
import textoDoWrangler from "../wrangler.jsonc?raw";

const CLIENT_ID = "123-sintetico.apps.googleusercontent.com";
const SUPABASE = "https://exemplo.supabase.co";
const EMAIL = "pessoa.sintetica@example.com";
const ORIGEM = "https://frilabr.com";
const RETORNO = "/app/entrar/google/retorno";
const TRANSACAO = "__Host-frila-google-direto";
const RECIBO = "__Host-frila-google-recibo";

const mundo = vi.hoisted(() => ({ env: {} as Record<string, string | undefined> }));
vi.mock("cloudflare:workers", () => ({ env: mundo.env }));

const b64 = (dados: unknown) => Buffer.from(JSON.stringify(dados)).toString("base64url");
const jwt = (dados: unknown) => `${b64({ alg: "RS256" })}.${b64(dados)}.YXNzaW5hdHVyYQ`;
const agora = () => Math.floor(Date.now() / 1000);
const sessaoDe = (usuario: string) => ({
  access_token: jwt({ sub: usuario, exp: agora() + 3600 }),
  refresh_token: `renovacao-${usuario}`,
  token_type: "bearer",
  expires_in: 3600,
});

let entradas: Record<string, unknown>[] = [];
let consumidos = new Set<string>();
let falha: { status: number; code: string } | null = null;
let senhaPendente = false;
let authFora = false;
let espioes: ReturnType<typeof vi.spyOn>[] = [];

beforeEach(() => {
  Object.assign(mundo.env, {
    AMBIENTE: "dev",
    SUPABASE_URL: SUPABASE,
    SUPABASE_CHAVE_PUBLICAVEL: "sb_publishable_sintetica",
    GOOGLE_ENTRAR: "ligado",
    GOOGLE_DIRETO_CLIENT_ID: CLIENT_ID,
  });
  entradas = [];
  consumidos = new Set();
  falha = null;
  senhaPendente = false;
  authFora = false;
  vi.stubGlobal("fetch", async (entrada: RequestInfo | URL, inicio?: RequestInit) => {
    const pedido = new Request(entrada, inicio);
    if (pedido.url === `${SUPABASE}/auth/v1/user`) return new Response("{}", { status: authFora ? 503 : 200 });
    if (pedido.url !== `${SUPABASE}/functions/v1/autenticar-social`) throw new Error(`pedido inesperado: ${pedido.url}`);
    const corpo = (await pedido.json()) as Record<string, unknown>;
    entradas.push(corpo);
    if (falha) return Response.json({ code: falha.code, msg: EMAIL }, { status: falha.status });
    const token = String(corpo.id_token);
    if (consumidos.has(token)) return Response.json({ code: "token_ja_usado" }, { status: 409 });
    consumidos.add(token);
    return Response.json({ sessao: sessaoDe("quem-entrou"), provedor: "google", precisa_definir_senha: senhaPendente });
  });
  espioes = (["log", "info", "warn", "error", "debug"] as const).map((n) => vi.spyOn(console, n).mockImplementation(() => undefined));
});

afterEach(() => {
  for (const espiao of espioes) {
    expect(espiao).not.toHaveBeenCalled();
    espiao.mockRestore();
  }
  vi.unstubAllGlobals();
});

/** O Worker sem a casca: porteiro (com a mesma conta do `workers/app.ts`) e depois o roteador, com o middleware da raiz. */
async function worker(request: Request): Promise<Response> {
  const antes = respostaAntesDoApp(request, {
    webLigada: true,
    exigirHttps: mundo.env.AMBIENTE === "producao",
    googleDireto: clienteDoGoogleDireto(mundo.env) !== null,
  });
  if (antes) return antes;
  const roteador = createStaticHandler(
    [
      {
        id: "raiz",
        middleware: [middlewareDeSessao as never],
        children: [
          { id: "ida", path: "entrar/google", loader: idaLoader as never },
          { id: "volta", path: "entrar/google/retorno", loader: voltaLoader as never, action: voltaAction as never },
        ],
      },
    ],
    { basename: "/app" },
  );
  const resposta: unknown = await roteador.queryRoute(request, {
    requestContext: new RouterContextProvider(),
    generateMiddlewareResponse: async (consultar) => (await consultar(request)) as Response,
  });
  return resposta as Response;
}

/** Navegador mínimo: guarda cookies e só manda os `SameSite=None` quando o POST vem de outro site. */
class Navegador {
  cookies = new Map<string, { valor: string; none: boolean }>();

  sessao(usuario: string) {
    this.cookies.set("__Host-frila-acesso", { valor: sessaoDe(usuario).access_token, none: false });
    this.cookies.set("__Host-frila-renovacao", { valor: `renovacao-${usuario}`, none: false });
  }
  get quemEstaDentro() {
    return this.cookies.get("__Host-frila-renovacao")?.valor.replace("renovacao-", "") ?? null;
  }
  async pedir(caminho: string, envio?: { corpo: string; origem?: string; tipo?: string }) {
    const cookies = [...this.cookies].filter(([, c]) => !envio || c.none).map(([nome, c]) => `${nome}=${c.valor}`);
    const headers = new Headers(cookies.length ? { Cookie: cookies.join("; ") } : {});
    if (envio) {
      headers.set("Content-Type", envio.tipo ?? "application/x-www-form-urlencoded");
      headers.set("Origin", envio.origem ?? "https://accounts.google.com");
    }
    const resposta = await worker(new Request(`${ORIGEM}${caminho}`, { method: envio ? "POST" : "GET", headers, body: envio?.corpo }));
    for (const linha of resposta.headers.getSetCookie()) {
      const [par = "", ...atributos] = linha.split("; ");
      const nome = par.slice(0, par.indexOf("="));
      if (atributos.includes("Max-Age=0")) this.cookies.delete(nome);
      else this.cookies.set(nome, { valor: par.slice(nome.length + 1), none: atributos.includes("SameSite=None") });
    }
    return resposta;
  }
  /** Passo 1 e o que o Google devolveria. `mudar` troca o conteúdo do token. */
  async ida(mudar: Record<string, unknown> = {}) {
    const resposta = await this.pedir("/app/entrar/google");
    const google = new URL(resposta.headers.get("Location") ?? "");
    const state = google.searchParams.get("state") ?? "";
    const idToken = jwt({
      iss: "https://accounts.google.com",
      aud: CLIENT_ID,
      azp: CLIENT_ID,
      sub: "google-1",
      email: EMAIL,
      email_verified: true,
      nonce: google.searchParams.get("nonce"),
      exp: agora() + 3600,
      ...mudar,
    });
    return { resposta, google, state, idToken, corpo: new URLSearchParams({ state, id_token: idToken }).toString() };
  }
  async voltar(corpo: string) {
    const recebido = await this.pedir(RETORNO, { corpo });
    if (recebido.headers.get("Location") !== RETORNO) return recebido;
    return this.pedir(RETORNO);
  }
}

const destino = (resposta: Response) => resposta.headers.get("Location");

describe("ida ao Google", () => {
  it("vai do nosso endereço direto ao Google, só com openid email, sem falar com o Supabase", async () => {
    const { resposta, google } = await new Navegador().ida();
    expect(resposta.status).toBe(302);
    expect(resposta.headers.get("Cache-Control")).toBe("no-store");
    expect(google.origin + google.pathname).toBe("https://accounts.google.com/o/oauth2/v2/auth");
    expect(Object.fromEntries(google.searchParams)).toEqual({
      client_id: CLIENT_ID,
      redirect_uri: `${ORIGEM}${RETORNO}`,
      response_type: "id_token",
      response_mode: "form_post",
      scope: "openid email",
      state: expect.stringMatching(/^[\w-]{43}$/) as string,
      nonce: expect.stringMatching(/^[0-9a-f]{64}$/) as string,
      prompt: "select_account",
    });
    expect(google.href).not.toContain("supabase");
    expect(entradas).toEqual([]);
  });

  it("prende state e nonce a um cookie __Host- HttpOnly; o Google só recebe o SHA-256 do nonce", async () => {
    const navegador = new Navegador();
    const { resposta, google } = await navegador.ida();
    const linhas = resposta.headers.getSetCookie();
    expect(linhas).toHaveLength(1);
    expect(linhas[0]).toMatch(/^__Host-frila-google-direto=[\w-]{43}\.[\w-]{43}; Path=\/; Max-Age=600; HttpOnly; Secure; SameSite=None$/);
    const [state, nonce = ""] = (navegador.cookies.get(TRANSACAO)?.valor ?? "").split(".");
    expect(google.searchParams.get("state")).toBe(state);
    expect(google.searchParams.get("nonce")).toBe(createHash("sha256").update(nonce).digest("hex"));
    expect(google.href).not.toContain(nonce);
  });

  it("cada ida sorteia valores novos", async () => {
    const [a, b] = [await new Navegador().ida(), await new Navegador().ida()];
    expect(a.state).not.toBe(b.state);
    expect(a.google.searchParams.get("nonce")).not.toBe(b.google.searchParams.get("nonce"));
  });

  it("quem já está dentro não vai ao Google", async () => {
    const navegador = new Navegador();
    navegador.sessao("ana");
    expect(destino(await navegador.pedir("/app/entrar/google"))).toBe("/app");
  });
});

describe("volta do Google", () => {
  it("entra sem nome nem foto: entrega id_token e nonce original à autenticar-social e grava a sessão", async () => {
    const navegador = new Navegador();
    const { idToken, corpo } = await navegador.ida();
    const nonce = navegador.cookies.get(TRANSACAO)?.valor.split(".")[1];

    const recebido = await navegador.pedir(RETORNO, { corpo });
    expect(recebido.status).toBe(303);
    expect(destino(recebido)).toBe(RETORNO);
    expect(entradas).toEqual([]);
    expect(recebido.headers.getSetCookie().find((c) => c.startsWith(`${RECIBO}=`))).toMatch(/; Max-Age=60; HttpOnly; Secure; SameSite=Lax$/);

    const fim = await navegador.pedir(RETORNO);
    expect(entradas).toEqual([{ provedor: "google", plataforma: "web", fluxo: "id_token", id_token: idToken, nonce }]);
    expect(destino(fim)).toBe("/app");
    expect(navegador.quemEstaDentro).toBe("quem-entrou");
    expect(fim.headers.getSetCookie().find((c) => c.startsWith("__Host-frila-acesso="))).toContain("SameSite=Lax");
    expect([...navegador.cookies.keys()].filter((nome) => nome.includes("google"))).toEqual([]);
  });

  it("nada de token, nonce, state ou e-mail no endereço nem no corpo das respostas", async () => {
    const navegador = new Navegador();
    const { state, idToken, corpo } = await navegador.ida();
    const nonce = navegador.cookies.get(TRANSACAO)?.valor.split(".")[1] ?? "";
    for (const resposta of [await navegador.pedir(RETORNO, { corpo }), await navegador.pedir(RETORNO)]) {
      const visivel = `${destino(resposta)} ${await resposta.text()}`;
      for (const segredo of [state, nonce, idToken, EMAIL]) expect(visivel).not.toContain(segredo);
      expect(resposta.headers.get("Cache-Control")).toBe("no-store");
      expect(resposta.headers.get("Referrer-Policy")).toBe("no-referrer");
    }
  });

  it("senha pendente leva a definir a senha", async () => {
    senhaPendente = true;
    const navegador = new Navegador();
    expect(destino(await navegador.voltar((await navegador.ida()).corpo))).toBe("/app/definir-senha?origem=pendente");
  });

  it("cancelamento e erro do Google usam as mensagens de hoje e encerram a transação", async () => {
    for (const [erro, motivo] of [["access_denied", "google_cancelado"], ["server_error", "google_recusado"]]) {
      const navegador = new Navegador();
      const { state } = await navegador.ida();
      const resposta = await navegador.voltar(new URLSearchParams({ state, error: erro ?? "", error_description: EMAIL }).toString());
      expect(destino(resposta)).toBe(`/app/entrar?erro=${motivo}`);
      expect(navegador.cookies.size).toBe(0);
    }
    expect(entradas).toEqual([]);
  });

  it.each([
    [409, "conflito_identidade", "conflito_identidade"],
    [401, "credenciais_invalidas", "google_recusado"],
    [429, "limite_excedido", "limite"],
    [503, "indisponivel", "indisponivel"],
  ])("recusa %s do servidor (%s) vira %s, sem sessão", async (status, code, motivo) => {
    falha = { status, code };
    const navegador = new Navegador();
    expect(destino(await navegador.voltar((await navegador.ida()).corpo))).toBe(`/app/entrar?erro=${motivo}`);
    expect(navegador.cookies.size).toBe(0);
  });
});

describe("o que não entra", () => {
  it.each([
    ["aud de outro cliente", { aud: "outro.apps.googleusercontent.com" }],
    ["aud em lista", { aud: [CLIENT_ID, "outro"] }],
    ["azp de outro cliente", { azp: "outro.apps.googleusercontent.com" }],
    ["emissor falso", { iss: "https://accounts.google.com.outro.example" }],
    ["vencido", { exp: 1 }],
    ["sem prazo", { exp: undefined }],
    ["nonce de outro pedido", { nonce: "a".repeat(64) }],
    ["sem nonce", { nonce: undefined }],
  ])("id_token com %s é recusado antes do servidor", async (_nome, mudar) => {
    const navegador = new Navegador();
    expect(destino(await navegador.voltar((await navegador.ida(mudar)).corpo))).toBe("/app/entrar?erro=google_recusado");
    expect(entradas).toEqual([]);
    expect(navegador.cookies.size).toBe(0);
  });

  it("id_token malformado não vira cookie", () => {
    const esperado = { clientId: CLIENT_ID, nonceResumido: "n" };
    const bom = { iss: "accounts.google.com", aud: CLIENT_ID, exp: 100, nonce: "n" };
    expect(idTokenServe(jwt(bom), esperado, 99)).toBe(true);
    expect(idTokenServe(jwt(bom), esperado, 100)).toBe(false);
    for (const ruim of ["", "a.b", "a.b.c", `${jwt(bom)}; Domain=x`, `${jwt(bom)}\r\nX: y`, jwt({ ...bom, hd: "x".repeat(4000) })]) {
      expect(idTokenServe(ruim, esperado, 99)).toBe(false);
    }
  });

  it("sem cookie ou com state errado: recusa, não chama o servidor e não apaga a transação de quem está entrando", async () => {
    const navegador = new Navegador();
    const { idToken, corpo } = await navegador.ida();
    expect(destino(await new Navegador().voltar(corpo))).toBe("/app/entrar?erro=google_recusado");
    for (const forjado of [`state=${"x".repeat(43)}&id_token=${idToken}`, `id_token=${idToken}`, "error=access_denied"]) {
      const resposta = await navegador.voltar(forjado);
      expect(destino(resposta)).toBe("/app/entrar?erro=google_recusado");
      expect(resposta.headers.getSetCookie()).toEqual([]);
    }
    expect(entradas).toEqual([]);
    expect(destino(await navegador.voltar(corpo))).toBe("/app");
  });

  it("o state é comparado por inteiro", () => {
    const state = "s".repeat(43);
    expect(iguaisEmTempoConstante(state, state)).toBe(true);
    for (const outro of ["", "s".repeat(42), "s".repeat(44), `${"s".repeat(42)}x`, `x${"s".repeat(42)}`]) {
      expect(iguaisEmTempoConstante(outro, state), outro).toBe(false);
    }
  });

  it("corpo acima de 8 KB (mesmo sem Content-Length) ou de outro tipo é recusado sem ler o resto", async () => {
    const navegador = new Navegador();
    const { corpo } = await navegador.ida();
    expect(destino(await navegador.pedir(RETORNO, { corpo, tipo: "text/plain" }))).toBe("/app/entrar?erro=google_recusado");
    expect(destino(await navegador.pedir(RETORNO, { corpo: `${corpo}&x=${"a".repeat(9000)}` }))).toBe("/app/entrar?erro=google_recusado");

    let pedacos = 0;
    const semFim = new ReadableStream<Uint8Array>({
      pull(controle) {
        pedacos++;
        controle.enqueue(new Uint8Array(1024).fill(97));
      },
    });
    const resposta = await worker(
      new Request(`${ORIGEM}${RETORNO}`, {
        method: "POST",
        headers: { "Content-Type": "application/x-www-form-urlencoded", Cookie: `${TRANSACAO}=${navegador.cookies.get(TRANSACAO)?.valor}` },
        body: semFim,
        duplex: "half",
      } as RequestInit),
    );
    expect(destino(resposta)).toBe("/app/entrar?erro=google_recusado");
    expect(pedacos).toBeLessThan(15);
    expect(entradas).toEqual([]);
  });
});

describe("recibo adulterado entre a volta e a conclusão", () => {
  /** Faz a ida e a volta, e troca o recibo que o navegador guardou. */
  async function comReciboTrocado(trocar: (nonce: string, idToken: string) => string | Promise<string>) {
    const navegador = new Navegador();
    const { corpo } = await navegador.ida();
    await navegador.pedir(RETORNO, { corpo });
    const [nonce = "", ...token] = (navegador.cookies.get(RECIBO)?.valor ?? "").split(".");
    expect(token).toHaveLength(3);
    navegador.cookies.set(RECIBO, { valor: await trocar(nonce, token.join(".")), none: false });
    return navegador;
  }
  const trocarConteudo = (idToken: string, mudar: Record<string, unknown>) => {
    const [cabecalho, conteudo = "", assinatura] = idToken.split(".");
    const dados = JSON.parse(Buffer.from(conteudo, "base64url").toString()) as Record<string, unknown>;
    return [cabecalho, b64({ ...dados, ...mudar }), assinatura].join(".");
  };

  const semServidor: [string, (nonce: string, idToken: string) => string | Promise<string>][] = [
    ["token de outro pedido", async (nonce) => `${nonce}.${(await new Navegador().ida()).idToken}`],
    ["token de outro cliente", (nonce, token) => `${nonce}.${trocarConteudo(token, { aud: "outro.apps.googleusercontent.com" })}`],
    ["nonce de outro pedido", (_nonce, token) => `${"n".repeat(43)}.${token}`],
    ["nonce fora do formato", (_nonce, token) => `curto.${token}`],
    ["recibo cortado ao meio", (nonce, token) => `${nonce}.${token}`.slice(0, 120)],
    ["recibo sem a assinatura", (nonce, token) => `${nonce}.${token.split(".").slice(0, 2).join(".")}`],
    ["recibo só com o nonce", (nonce) => nonce],
  ];

  it.each(semServidor)("%s: recusa sem chamar o servidor e sem criar sessão", async (_nome, trocar) => {
    const navegador = await comReciboTrocado(trocar);
    expect(destino(await navegador.pedir(RETORNO))).toBe("/app/entrar?erro=google_recusado");
    expect(entradas).toEqual([]);
    expect(navegador.cookies.size).toBe(0);
  });

  // Com `iss`, `aud`, `exp` e `nonce` certos, só a assinatura denuncia a troca, e quem a confere é o Supabase.
  const soOServidorSabe: typeof semServidor = [
    ["outra pessoa no token", (nonce, token) => `${nonce}.${trocarConteudo(token, { sub: "google-2", email: "outra@example.com" })}`],
    ["assinatura cortada", (nonce, token) => `${nonce}.${token.slice(0, -3)}`],
  ];

  it.each(soOServidorSabe)("%s: o servidor recusa e nenhuma sessão nasce", async (_nome, trocar) => {
    falha = { status: 401, code: "credenciais_invalidas" };
    const navegador = await comReciboTrocado(trocar);
    expect(destino(await navegador.pedir(RETORNO))).toBe("/app/entrar?erro=google_recusado");
    expect(entradas).toHaveLength(1);
    expect(navegador.cookies.size).toBe(0);
  });

  it.each([...semServidor, ...soOServidorSabe])("%s: com a Ana dentro, a sessão dela não muda", async (_nome, trocar) => {
    const navegador = await comReciboTrocado(trocar);
    navegador.sessao("ana");
    const antes = navegador.cookies.get("__Host-frila-acesso")?.valor;
    const resposta = await navegador.pedir(RETORNO);
    expect(destino(resposta)).toBe("/app");
    expect(resposta.headers.getSetCookie().filter((linha) => /frila-(acesso|renovacao)=/.test(linha))).toEqual([]);
    expect(navegador.cookies.get("__Host-frila-acesso")?.valor).toBe(antes);
    expect(navegador.quemEstaDentro).toBe("ana");
    expect(navegador.cookies.has(RECIBO)).toBe(false);
    expect(entradas).toEqual([]);
  });
});

describe("uso único", () => {
  it("repetir o mesmo POST no navegador é recusado: o cookie já foi apagado", async () => {
    const navegador = new Navegador();
    const { corpo } = await navegador.ida();
    await navegador.voltar(corpo);
    const repetido = await navegador.pedir(RETORNO, { corpo });
    expect(destino(repetido)).toBe("/app/entrar?erro=google_recusado");
    expect(entradas).toHaveLength(1);
    expect(navegador.quemEstaDentro).toBe("quem-entrou");
  });

  it("repetir com uma cópia do cookie chega ao servidor, que recusa o id_token já usado: nenhuma sessão nova", async () => {
    const navegador = new Navegador();
    const { corpo } = await navegador.ida();
    const copia = new Navegador();
    copia.cookies = new Map(navegador.cookies);
    expect(destino(await navegador.voltar(corpo))).toBe("/app");

    const repetido = await copia.voltar(corpo);
    expect(entradas).toHaveLength(2);
    expect(destino(repetido)).toBe("/app/entrar?erro=google_recusado");
    expect(copia.cookies.size).toBe(0);
  });
});

describe("a sessão aberta de outra pessoa não é trocada (login CSRF)", () => {
  it("outro site manda o id_token do atacante ao navegador da Ana, que não pediu entrada: o state barra", async () => {
    const atacante = await new Navegador().ida();
    const ana = new Navegador();
    ana.sessao("ana");
    const resposta = await ana.pedir(RETORNO, { corpo: atacante.corpo, origem: "https://outro.example" });
    expect(destino(resposta)).toBe("/app/entrar?erro=google_recusado");
    expect(resposta.headers.getSetCookie()).toEqual([]);
    expect(ana.quemEstaDentro).toBe("ana");
    expect(entradas).toEqual([]);
  });

  it("a Ana entrou por outra aba enquanto a volta do Google estava a caminho: a sessão dela fica", async () => {
    const navegador = new Navegador();
    const { corpo } = await navegador.ida();
    navegador.sessao("ana");
    const fim = await navegador.voltar(corpo);
    expect(destino(fim)).toBe("/app");
    expect(navegador.quemEstaDentro).toBe("ana");
    expect(entradas).toEqual([]);
    expect(navegador.cookies.has(RECIBO)).toBe(false);
  });

  it("há sessão, mas o Auth não respondeu se ela vale: não troca às cegas", async () => {
    const navegador = new Navegador();
    const { corpo } = await navegador.ida();
    navegador.sessao("ana");
    authFora = true;
    expect(destino(await navegador.voltar(corpo))).toBe("/app/entrar?erro=indisponivel");
    expect(navegador.quemEstaDentro).toBe("ana");
    expect(entradas).toEqual([]);
  });
});

describe("só no ambiente de teste", () => {
  it("a exceção do porteiro vale só para POST nesse caminho exato e com a variável ligada", () => {
    const passa = (caminho: string, method = "POST", googleDireto = true) =>
      respostaAntesDoApp(new Request(`${ORIGEM}${caminho}`, { method, headers: { Origin: "https://accounts.google.com" } }), {
        webLigada: true,
        googleDireto,
      }) === null;
    expect(passa(RETORNO)).toBe(true);
    expect(passa(RETORNO, "POST", false)).toBe(false);
    for (const method of ["PUT", "PATCH", "DELETE"]) expect(passa(RETORNO, method), method).toBe(false);
    for (const caminho of [`${RETORNO}/`, `${RETORNO}.data`, `${RETORNO}/x`, "/app/entrar/google", "/app/entrar/apple/retorno", "/app/entrar", "/app/sair"]) {
      expect(passa(caminho), caminho).toBe(false);
    }
  });

  function carregarProducao() {
    const config = JSON.parse(textoDoWrangler.replace(/^\s*\/\/.*$/gm, "").replace(/\/\*[\s\S]*?\*\//g, "")) as {
      vars: Record<string, string>;
      env: { producao: { vars: Record<string, string> } };
    };
    expect(clienteDoGoogleDireto(config.vars)).toBe(config.vars.GOOGLE_DIRETO_CLIENT_ID);
    const producao = config.env.producao.vars;
    expect(Object.keys(producao).filter((nome) => nome.startsWith("GOOGLE"))).toEqual(["GOOGLE_DIRETO_CLIENT_ID", "GOOGLE_ENTRAR"]);
    expect(producao.GOOGLE_DIRETO_CLIENT_ID).not.toBe(config.vars.GOOGLE_DIRETO_CLIENT_ID);

    for (const nome of Object.keys(mundo.env)) if (!nome.startsWith("SUPABASE")) mundo.env[nome] = undefined;
    Object.assign(mundo.env, producao);
    return producao;
  }

  it("com as variáveis de produção do wrangler.jsonc, o botão aparece e vai direto ao Google, voltando ao domínio do Frila", async () => {
    const producao = carregarProducao();
    expect(clienteDoGoogleDireto(mundo.env)).toBe(producao.GOOGLE_DIRETO_CLIENT_ID);
    const context = new RouterContextProvider();
    const tela = (await entrarLoader({ request: new Request(`${ORIGEM}/app/entrar`), context } as never)) as { googleLigado: boolean };
    expect(tela.googleLigado).toBe(true);
    const { google } = await new Navegador().ida();
    expect(google.origin + google.pathname).toBe("https://accounts.google.com/o/oauth2/v2/auth");
    expect(google.searchParams.get("client_id")).toBe(producao.GOOGLE_DIRETO_CLIENT_ID);
    expect(google.searchParams.get("redirect_uri")).toBe("https://frilabr.com/app/entrar/google/retorno");
    expect(entradas).toEqual([]);
  });

  it("sem GOOGLE_ENTRAR, como para desligar: botão escondido, ida 404 e volta recusada", async () => {
    carregarProducao();
    mundo.env.GOOGLE_ENTRAR = undefined;
    expect(clienteDoGoogleDireto(mundo.env)).toBeNull();
    const context = new RouterContextProvider();
    const tela = (await entrarLoader({ request: new Request(`${ORIGEM}/app/entrar`), context } as never)) as { googleLigado: boolean };
    expect(tela.googleLigado).toBe(false);

    const navegador = new Navegador();
    expect((await navegador.pedir("/app/entrar/google")).status).toBe(404);
    expect((await navegador.pedir(RETORNO)).status).toBe(404);
    for (const origem of ["https://accounts.google.com", "null"]) {
      expect((await navegador.pedir(RETORNO, { corpo: "state=x&id_token=a.b.c", origem })).status).toBe(403);
    }
    // Mesmo um envio que passe pelo porteiro (mesma origem) não encontra a rota.
    expect((await navegador.pedir(RETORNO, { corpo: "state=x&id_token=a.b.c", origem: ORIGEM })).status).toBe(404);
    expect(entradas).toEqual([]);
  });

  it("a variável sozinha não liga nada, nem um valor que não é client_id", () => {
    expect(clienteDoGoogleDireto({ GOOGLE_DIRETO_CLIENT_ID: CLIENT_ID })).toBeNull();
    expect(clienteDoGoogleDireto({ GOOGLE_ENTRAR: "ligado" })).toBeNull();
    expect(clienteDoGoogleDireto({ GOOGLE_ENTRAR: "ligado", GOOGLE_DIRETO_CLIENT_ID: "qualquer" })).toBeNull();
  });
});
