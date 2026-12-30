/**
 * O envio confere a conta da tela. Todo `POST` de quem está na sessão leva o resumo da conta que a tela mostrava; se não
 * for o dela, nada roda e a página vem de novo. Middleware de verdade; Auth e servidor de mentira. Dados sintéticos.
 */
import type { RouteConfigEntry } from "@react-router/dev/routes";
import { createElement, type ComponentType } from "react";
import { renderToStaticMarkup } from "react-dom/server";
import { createRoutesStub, RouterContextProvider } from "react-router";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";

import { CAMPO_DA_CONTA, DO_SERVIDOR } from "../app/conta-da-tela";
import rotas from "../app/routes";
import { ISENTAS, marcarFormularios } from "../app/servidor/conta-da-tela";
import { contextoDaSessao } from "../app/contexto";
import { action as registro } from "../app/rotas/avisos-registro";
import Raiz, { loader as carregarRaiz, shouldRevalidate as raizRele } from "../app/root";
import TelaDaContaAberta, { loader as carregarContaAberta } from "../app/rotas/conta-mudou";
import { action as enviarFotoPelaTela } from "../app/rotas/profissional/foto-de-perfil";
import { LIMITE_DO_PEDIDO } from "../app/servidor/profissional/foto";
import { middlewareDeSessao } from "../app/servidor/middleware-de-sessao";
import { marcaDaConta } from "../app/servidor/push";
import { contaDaTela as t } from "../app/textos/conta-da-tela";

const mundo = vi.hoisted(() => ({ env: { SUPABASE_URL: "https://servidor.test", SUPABASE_CHAVE_PUBLICAVEL: "sb_publishable_sintetica", WEB_LIGADA: "1" } as Record<string, string>, faltaDocumento: false }));
vi.mock("cloudflare:workers", () => ({ env: mundo.env, waitUntil: () => undefined }));

const b64 = (o: unknown) => btoa(JSON.stringify(o)).replace(/\+/g, "-").replace(/\//g, "_").replace(/=+$/, "");
const tokenDe = (sub: string, n = 0, app_metadata: object = {}) => `${b64({ alg: "x" })}.${b64({ sub, n, email: `${sub}@exemplo.com.br`, exp: Math.floor(Date.now() / 1000) + 3600, app_metadata })}.x`;
const cookiesDe = (sub: string) => `__Host-frila-acesso=${tokenDe(sub)}; __Host-frila-renovacao=r`;
const DA_SESSAO = await marcaDaConta("conta-b");
const DE_OUTRA = await marcaDaConta("conta-a");
const ID = "0a1b2c3d-0000-4000-8000-000000000001";

const pedidosAoServidor: string[] = [];
beforeEach(() => {
  pedidosAoServidor.length = 0;
  vi.stubGlobal("fetch", async (entrada: Request | string | URL) => {
    const caminho = new URL(entrada instanceof Request ? entrada.url : String(entrada)).pathname;
    if (caminho === "/auth/v1/user") return Response.json({ id: "conta-b", email: "conta-b@exemplo.com.br", app_metadata: {} });
    if (caminho === "/auth/v1/token") return Response.json({ access_token: tokenDe("conta-b", 1), refresh_token: "renovacao-nova", token_type: "bearer", expires_in: 3600 });
    if (caminho.endsWith("/minha_conta")) return Response.json({ perfil: "contratante", nome: "Pessoa Sintética", falta_documento: mundo.faltaDocumento });
    pedidosAoServidor.push(caminho);
    return Response.json({});
  });
});
afterEach(() => vi.unstubAllGlobals());

/** Passa o envio pelo middleware. `acao` é o que a rota receberia; sem ela ser chamada, nada foi feito. */
async function enviar(caminho: string, corpo: BodyInit | undefined, opcoes: { metodo?: string; cookies?: string; cabecalhos?: Record<string, string>; acao?: (request: Request, context: RouterContextProvider) => Promise<Response> } = {}) {
  const context = new RouterContextProvider();
  const request = new Request(`https://frilabr.com${caminho}`, { method: opcoes.metodo ?? "POST", headers: { Cookie: opcoes.cookies ?? cookiesDe("conta-b"), ...opcoes.cabecalhos }, ...(corpo === undefined ? {} : { body: corpo }) });
  let agiu = false;
  const resposta = (await middlewareDeSessao({ request, context, params: {}, url: new URL(request.url) } as never, async () => {
    agiu = true;
    return opcoes.acao ? opcoes.acao(request, context) : new Response("feito");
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
  it.each([["de outra conta", DE_OUTRA, "envio=1&outra=1"], ["sem o campo", null, "envio=1"]] as const)("envio %s: nada é feito, e vem a página da conta aberta", async (_caso, conta, destino) => {
    for (const caminho of formas(rota)) {
      const { agiu, resposta, para } = await enviar(caminho, campos(conta, { token: "a".repeat(64) }));
      expect(agiu, caminho).toBe(false);
      expect(resposta.status, caminho).toBe(303);
      expect(resposta.headers.get("X-Remix-Reload-Document"), caminho).toBe("true");
      expect(para, caminho).toBe(`/app/conta-mudou?${destino}${rota === "/convite" ? "&convite=1" : ""}`);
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
    const recusado = await enviar("/app/perfil", grande);
    expect(recusado.agiu).toBe(false);
    expect(recusado.para).toBe("/app/conta-mudou?envio=1");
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

  it.each(["PUT", "PATCH", "DELETE"])("%s também é envio", async (metodo) => {
    expect((await enviar("/app/perfil", campos(DE_OUTRA), { metodo })).agiu).toBe(false);
    expect((await enviar("/app/perfil", campos(DA_SESSAO), { metodo })).agiu).toBe(true);
  });

  it("foto acima do limite: quem responde é a ação da foto, dizendo que é o tamanho, sem gravar nada", async () => {
    const formulario = new FormData();
    formulario.set(CAMPO_DA_CONTA, DA_SESSAO);
    formulario.set("intencao", "enviar");
    formulario.set("foto", new Blob([new Uint8Array(LIMITE_DO_PEDIDO + 1)], { type: "image/jpeg" }), "foto.jpg");
    let retorno: unknown;
    const acao = async (request: Request, context: RouterContextProvider) => ((retorno = await enviarFotoPelaTela({ request, context, params: {} } as never)), new Response("feito"));
    mundo.env.FOTO_ENVIAR = "ligado";
    expect((await enviar("/app/perfil/foto", formulario, { acao })).agiu).toBe(true);
    delete mundo.env.FOTO_ENVIAR;
    expect(retorno).toMatchObject({ falha: "grande" });
    expect(pedidosAoServidor).toEqual([]);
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

/** O GET que o navegador faz depois do 303, pelo documento ou por dados. */
async function abrir(caminho: string, cookies: string) {
  const context = new RouterContextProvider();
  const request = new Request(`https://frilabr.com${caminho}`, { headers: { Cookie: cookies } });
  let chegou = false;
  const resposta = (await middlewareDeSessao({ request, context, params: {}, url: new URL(request.url) } as never, async () => ((chegou = true), new Response("tela")))) as Response;
  return { chegou, context, para: resposta.headers.get("Location")?.replace("https://frilabr.com", "") ?? null };
}

// A conta aberta ainda tem o que resolver: as guardas levam para lá, mas não antes de a pessoa ver de quem é a conta.
describe.each([
  ["com a senha por definir", { precisa_definir_senha: true }, false, "/app/definir-senha?origem=pendente"],
  ["com o documento por informar", {}, true, "/app/conta/documento"],
] as const)("conta %s", (_caso, metadados, faltaDocumento, guarda) => {
  const cookies = `__Host-frila-acesso=${tokenDe("conta-b", 0, metadados)}; __Host-frila-renovacao=r`;
  beforeEach(() => {
    mundo.env.LOGIN_DOCUMENTO = "ligado";
    mundo.faltaDocumento = faltaDocumento;
  });
  afterEach(() => {
    delete mundo.env.LOGIN_DOCUMENTO;
    mundo.faltaDocumento = false;
  });

  it.each(["", ".data"])("a recusa chega à página da conta, por documento ou por dados (%s), e não à guarda", async (dados) => {
    const recusa = await enviar(`/app/definir-senha${dados}`, campos(DE_OUTRA), { cookies });
    expect(recusa.agiu).toBe(false);
    expect(recusa.para).toBe("/app/conta-mudou?envio=1&outra=1");
    for (const caminho of ["/app/conta-mudou?envio=1&outra=1", "/app/conta-mudou.data?envio=1&outra=1"]) {
      const pagina = await abrir(caminho, cookies);
      expect(pagina.para, caminho).toBeNull();
      expect(pagina.chegou, caminho).toBe(true);
    }
  });

  it("dali, “Continuar” vai uma vez à guarda e para nela, e “Sair” é aceito", async () => {
    // Controle: fora da página da conta, a guarda age.
    expect((await abrir("/app/", cookies)).para).toBe(guarda);
    expect((await abrir(guarda, cookies)).para).toBeNull();
    expect((await enviar("/app/sair", campos(DA_SESSAO), { cookies })).agiu).toBe(true);
  });
});

describe("a página da conta aberta", () => {
  async function desenhar(busca: string) {
    const pagina = await abrir(`/app/conta-mudou${busca}`, cookiesDe("conta-b"));
    const loaderData = carregarContaAberta({ context: pagina.context, request: new Request(`https://frilabr.com/app/conta-mudou${busca}`), params: {} } as never);
    const Stub = createRoutesStub([{ path: "*", Component: () => createElement(TelaDaContaAberta as ComponentType<Record<string, unknown>>, { loaderData }) }]);
    return renderToStaticMarkup(createElement(Stub, { initialEntries: ["/conta-mudou"] }));
  }

  it("diz de quem é a conta aberta, com Continuar e Sair", async () => {
    const html = await desenhar("?envio=1&outra=1");
    expect(html).toContain("conta-b@exemplo.com.br");
    expect(html).toContain(t.tituloOutra);
    expect(html).toContain(t.nadaFoiEnviado);
    expect(html).toContain(t.continuar);
    expect(html).toContain('action="/sair"');
    expect(html).not.toContain(t.abraOConvite);
  });

  it("só diz que nada foi enviado depois de um envio, e que é outra conta quando sabe", async () => {
    expect(await desenhar("?outra=1&convite=1")).not.toContain(t.nadaFoiEnviado);
    expect(await desenhar("?outra=1&convite=1")).toContain(t.abraOConvite);
    expect(await desenhar("?envio=1")).not.toContain(t.tituloOutra);
    expect(await desenhar("")).toContain(t.tituloAberta);
  });

  it("sem sessão, manda entrar", () => {
    expect(() => carregarContaAberta({ context: new RouterContextProvider(), request: new Request("https://frilabr.com/app/conta-mudou"), params: {} } as never)).toThrow();
  });
});

// A hora que a aba anuncia às outras é a da leitura da sessão, e não a de quando a resposta ficou pronta.
it("a raiz devolve, junto do resumo da conta, a hora em que o servidor leu a sessão", async () => {
  const relogio = vi.spyOn(Date, "now").mockReturnValue(1_800_000_000_000);
  const pagina = await abrir("/app/perfil", cookiesDe("conta-b"));
  relogio.mockReturnValue(1_800_000_005_000);
  const raiz = (context: RouterContextProvider) => carregarRaiz({ context, request: new Request("https://frilabr.com/app/perfil"), params: {} } as never) as { conta?: string; contaEm?: number };
  expect(raiz(pagina.context)).toMatchObject({ conta: DA_SESSAO, contaEm: 1_800_000_000_000 });
  const semSessao = await abrir("/app/perfil", "");
  expect(raiz(semSessao.context)).not.toHaveProperty("contaEm");
  relogio.mockRestore();
});

// Telas que gravam na conta sem dizer qual: a raiz diz, no HTML do servidor, sem esperar o JavaScript.
describe("a conta nas telas que gravam nela", () => {
  async function raiz(caminho: string, cookies = cookiesDe("conta-b")) {
    const pagina = await abrir(caminho, cookies);
    return carregarRaiz({ context: pagina.context, request: new Request(`https://frilabr.com${caminho}`), params: {} } as never) as { contaDaRota?: string };
  }
  async function documento(caminho: string, tela: string) {
    const loaderData = await raiz(`/app/${tela}`);
    const Stub = createRoutesStub([{ id: "root", path: "/", Component: Raiz as ComponentType, children: [{ path: caminho, Component: () => createElement("main", null, "tela") }] }]);
    return renderToStaticMarkup(createElement(Stub, { initialEntries: [`/${caminho}`], hydrationData: { loaderData: { root: loaderData } } }));
  }

  it.each(["/app/definir-senha", "/app/definir-senha.data?origem=pendente", "/app/Definir-Senha/", "/app/convite"])("%s: a raiz leva o e-mail da sessão", async (caminho) => {
    expect((await raiz(caminho)).contaDaRota).toBe("conta-b@exemplo.com.br");
  });

  it.each(["/app/", "/app/perfil", "/app/conta", "/app/conta-mudou"])("%s: não leva", async (caminho) => {
    expect(await raiz(caminho)).not.toHaveProperty("contaDaRota");
  });

  it("sem sessão, não leva", async () => {
    expect(await raiz("/app/convite", "")).not.toHaveProperty("contaDaRota");
  });

  it.each([["definir-senha", t.definindoASenha], ["convite", t.aceitandoOConvite]])("%s: o HTML do servidor já diz a conta, acima da tela", async (tela, frase) => {
    const html = await documento(tela, tela);
    expect(html).toContain("conta-b@exemplo.com.br");
    expect(html.indexOf(frase)).toBeGreaterThan(-1);
    expect(html.indexOf(frase)).toBeLessThan(html.indexOf("<main"));
  });

  it("o e-mail que veio com uma tela não aparece em outra", async () => {
    expect(await documento("perfil", "definir-senha")).not.toContain("conta-b@exemplo.com.br");
  });

  it("chegando a essas telas por um link de dentro do app, a raiz relê", () => {
    const chega = (tela: string) => raizRele({ nextUrl: new URL(`https://frilabr.com/app/${tela}`), defaultShouldRevalidate: false } as never);
    expect([chega("definir-senha"), chega("convite"), chega("perfil")]).toEqual([true, true, false]);
  });
});
