/**
 * A área restrita (`/app/equipe`): escondida de quem não pode vê-la, entrada com código, termo e fila. O servidor é
 * simulado com os exemplos do contrato 0.2.152 (`area-exemplos.json`). Dados sintéticos.
 */
import { readFileSync } from "node:fs";
import { act, createElement, type ComponentType } from "react";
import { renderToStaticMarkup } from "react-dom/server";
import { createMemoryRouter, createRequestHandler, RouterContextProvider, RouterProvider, UNSAFE_withComponentProps, UNSAFE_withErrorBoundaryProps } from "react-router";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";

import TelaDaArea from "../app/area/tela";
import { textosDaArea as t } from "../app/area/textos";
import { contextoDaSessao } from "../app/contexto";
import * as entry from "../app/entry.server";
import * as root from "../app/root";
import { comCabecalhosDeSeguranca } from "../app/servidor/cabecalhos";
import * as entrar from "../app/rotas/entrar";
import routes from "../app/routes";
import * as outras from "../app/rotas/outras";
import { filaNaTela, prazoNaTela } from "../app/servidor/area/fila";
import { voltaParaArea } from "../app/servidor/area/volta";
import { cookiesDaSessao } from "../app/servidor/sessao";
import exemplos from "./area-exemplos.json";
import { abrir, fecharTela } from "./queda-apoio";

import { marcaDaConta } from "../app/servidor/push";
const ambiente = vi.hoisted(() => ({ EQUIPE_AREA: "ligado" as string | undefined }));
vi.mock("cloudflare:workers", () => ({
  env: new Proxy({} as Record<string, unknown>, {
    get: (_, nome) =>
      ({ WEB_LIGADA: "1", AMBIENTE: "dev", SUPABASE_URL: "https://sintetico.supabase.co", SUPABASE_CHAVE_PUBLICAVEL: "sb_publishable_sintetica", EQUIPE_AREA: ambiente.EQUIPE_AREA })[String(nome)],
  }),
}));

type Exemplo = { status: number; corpo: unknown };
const de = (operacao: keyof typeof exemplos, nome: string) => (exemplos[operacao] as unknown as Record<string, Exemplo>)[nome] as Exemplo;
const rotaInexistente = de("entrada", "exemplo");

/** O servidor simulado: uma resposta por operação, e o que foi pedido. `null`: a rede cai. */
let respostas: Record<string, Exemplo | null> = {};
let pedidos: { operacao: string; corpo: unknown; autorizacao: string | null }[] = [];
beforeEach(() => {
  ambiente.EQUIPE_AREA = "ligado";
  respostas = { entrada: de("entrada", "dentro"), fila: de("fila", "com_casos") };
  pedidos = [];
  vi.stubGlobal("fetch", async (entrada: string | URL | Request, init?: RequestInit) => {
    const pedido = new Request(entrada, init);
    const caminho = new URL(pedido.url).pathname;
    // O Auth confere a sessão.
    if (caminho.startsWith("/auth/")) return Response.json({ id: "11111111-1111-4111-8111-111111111111", email: "pessoa@exemplo.invalid" });
    const operacao = caminho.replace("/functions/v1/equipe/", "");
    pedidos.push({ operacao, corpo: await pedido.json().catch(() => null), autorizacao: pedido.headers.get("authorization") });
    const resposta = operacao in respostas ? respostas[operacao] : rotaInexistente;
    if (!resposta) throw new TypeError("rede fora");
    return Response.json(resposta.corpo, { status: resposta.status });
  });
});
afterEach(async () => {
  vi.useRealTimers();
  await fecharTela();
  vi.unstubAllGlobals();
});

function contexto(comSessao = true) {
  const context = new RouterContextProvider();
  if (comSessao) context.set(contextoDaSessao, { acesso: "token-sintetico", usuarioId: "u1", email: "pessoa@exemplo.invalid", visitante: null });
  return context;
}
const argumentos = (context: RouterContextProvider, caminho: string, campos?: Record<string, string>) =>
  ({ context, params: { "*": caminho }, request: new Request(`https://frilabr.com/app/${caminho}`, campos ? { method: "POST", body: new URLSearchParams(campos) } : {}) }) as never;
const carregar = (caminho = "equipe", comSessao = true) => outras.loader(argumentos(contexto(comSessao), caminho));
const agir = (campos: Record<string, string>, caminho = "equipe", comSessao = true) => outras.action(argumentos(contexto(comSessao), caminho, campos));
const naoEncontrado = { init: { status: 404 } };
/** A resposta inteira do servidor da web: a raiz, a entrada e a rota do fim, sem as demais. */
async function pagina(caminho: string, comSessao = true, envio?: Record<string, string>, maisCookie = "", { root: raiz, entry: saida, outras: fim } = { root, entry, outras }) {
  const componente = (tela: unknown) => UNSAFE_withComponentProps(tela as never);
  const rotas: Record<string, { id: string; parentId?: string; path: string; module: Record<string, unknown> }> = {
    root: { id: "root", path: "", module: { ...raiz, default: componente(raiz.default), ErrorBoundary: UNSAFE_withErrorBoundaryProps(raiz.ErrorBoundary) } },
    entrar: { id: "entrar", parentId: "root", path: "entrar", module: { ...entrar, default: componente(entrar.default) } },
    outras: { id: "outras", parentId: "root", path: "*", module: { ...fim, default: componente(fim.default) } },
  };
  const manifesto = Object.fromEntries(Object.entries(rotas).map(([id, rota]) => [id, { id, parentId: rota.parentId, path: rota.path, module: `/app/${id}.js`, imports: [], css: [], hasLoader: Boolean(rota.module.loader), hasAction: Boolean(rota.module.action), hasErrorBoundary: Boolean(rota.module.ErrorBoundary) }]));
  const atender = createRequestHandler({ entry: { module: saida }, routes: rotas, assets: { version: "teste", url: "/app/manifest.js", routes: manifesto, entry: { module: "/app/entry.js", imports: [] } }, basename: "/app", publicPath: "/app/", assetsBuildDirectory: "", future: {}, ssr: true, isSpaMode: false, prerender: [], routeDiscovery: { mode: "initial", manifestPath: "/__manifest" } } as never, "test");
  const cookie = cookiesDaSessao({ access_token: `a.${btoa(JSON.stringify({ sub: "11111111-1111-4111-8111-111111111111", exp: Math.floor(Date.now() / 1000) + 3600 }))}.b`, refresh_token: "r", expires_in: 3600, token_type: "bearer" }, true).map((linha) => linha.split(";")[0]).join("; ");
  const resposta = await atender(new Request(`https://frilabr.com/app/${caminho}`, { headers: { ...(comSessao ? { Cookie: [cookie, maisCookie].filter(Boolean).join("; ") } : {}), ...(envio ? { Origin: "https://frilabr.com" } : {}) }, ...(envio ? { method: "POST", body: new URLSearchParams(comSessao ? { ...envio, de_conta: await marcaDaConta("11111111-1111-4111-8111-111111111111") } : envio) } : {}) }));
  // Fora o nonce, que muda a cada pedido, e o próprio endereço.
  const corpo = (await resposta.text()).replace(/nonce(=|":\s*)\\?"[A-Za-z0-9+/=]+\\?"/g, "nonce").replaceAll(caminho, "ENDERECO");
  return { status: resposta.status, cabecalhos: [...resposta.headers].filter(([nome]) => nome !== "content-security-policy"), corpo };
}
const operacoes = () => pedidos.map((p) => p.operacao);

describe("para quem não pode ver, a área não existe", () => {
  const recusas: [string, () => void, string, boolean][] = [
    ["desligada", () => (ambiente.EQUIPE_AREA = undefined), "equipe", true],
    ["com outro valor na chave", () => (ambiente.EQUIPE_AREA = "1"), "equipe", true],
    ["sem ter entrado", () => {}, "equipe", false],
    ["fora da lista", () => (respostas.entrada = rotaInexistente), "equipe", true],
    ["com o servidor sem responder", () => (respostas.entrada = null), "equipe", true],
    ["com o servidor em erro", () => (respostas.entrada = { status: 503, corpo: { code: "indisponivel" } }), "equipe", true],
    ["outro endereço", () => {}, "qualquer-coisa", true],
    ["embaixo dela", () => {}, "equipe/outra", true],
    ["um caso, sem ter entrado", () => {}, "equipe/3e94a1b6-7c21-4d0a-9b8e-2a51c0f4d7e1", false],
    ["um caso, fora da lista", () => (respostas.entrada = rotaInexistente), "equipe/3e94a1b6-7c21-4d0a-9b8e-2a51c0f4d7e1", true],
    ["embaixo de um caso", () => {}, "equipe/3e94a1b6-7c21-4d0a-9b8e-2a51c0f4d7e1/passar", true],
    ["a aba Responder, sem ter entrado", () => {}, "equipe/responder", false],
    ["a aba Responder, fora da lista", () => (respostas.entrada = rotaInexistente), "equipe/responder", true],
    ["um item de Responder, fora da lista", () => (respostas.entrada = rotaInexistente), "equipe/responder/3e94a1b6-7c21-4d0a-9b8e-2a51c0f4d7e1", true],
    ["embaixo de um item", () => {}, "equipe/responder/3e94a1b6-7c21-4d0a-9b8e-2a51c0f4d7e1/enviar", true],
  ];

  it.each(recusas)("%s: 404 para ver e para enviar", async (_caso, preparar, caminho, comSessao) => {
    preparar();
    await expect(carregar(caminho, comSessao)).rejects.toMatchObject(naoEncontrado);
    await expect(agir({ intencao: "pedir_codigo" }, caminho, comSessao)).rejects.toMatchObject(naoEncontrado);
    expect(operacoes().filter((operacao) => operacao !== "entrada")).toEqual([]);
  });

  it("desligada ou sem sessão, nada é perguntado ao servidor", async () => {
    ambiente.EQUIPE_AREA = undefined;
    await expect(carregar()).rejects.toMatchObject(naoEncontrado);
    ambiente.EQUIPE_AREA = "ligado";
    await expect(carregar("equipe", false)).rejects.toMatchObject(naoEncontrado);
    expect(pedidos).toEqual([]);
  });

  it("a página é a mesma, byte a byte, de um endereço que não existe", async () => {
    // Cada página leva a hora em que a sessão foi lida: com o relógio parado, o resto tem de ser igual.
    vi.useFakeTimers({ toFake: ["Date"] });
    respostas.entrada = rotaInexistente;
    const recusada = await pagina("equipe");
    const inexistente = await pagina("endereco-que-nao-existe");
    expect(recusada.status).toBe(404);
    expect(recusada).toEqual(inexistente);
    expect(recusada.corpo).not.toMatch(/equipe|Área/i);
  });

  it.each([
    ["o pedido de dados", "equipe.data", "endereco-que-nao-existe.data", undefined],
    ["o envio", "equipe", "endereco-que-nao-existe", { intencao: "pedir_codigo" }],
    ["o envio por dados, num caso", "equipe/3e94a1b6-7c21-4d0a-9b8e-2a51c0f4d7e1.data", "endereco-que-nao-existe.data", { intencao: "assumir" }],
  ])("fora da lista, %s responde como o de um endereço que não existe", async (_caso, daArea, outro, envio) => {
    // Cada página leva a hora em que a sessão foi lida: com o relógio parado, o resto tem de ser igual.
    vi.useFakeTimers({ toFake: ["Date"] });
    respostas.entrada = rotaInexistente;
    const recusada = await pagina(daArea, true, envio);
    expect(recusada.status).toBe(404);
    expect(recusada).toEqual(await pagina(outro, true, envio));
    expect(operacoes()).toEqual(["entrada"]);
  });

  it("a fila, um caso e os pedidos de dados deles não são guardados pelo navegador", async () => {
    respostas.caso = de("caso", "comigo_de_turno");
    for (const caminho of ["equipe", "equipe.data", "equipe/3e94a1b6-7c21-4d0a-9b8e-2a51c0f4d7e1", "equipe/3e94a1b6-7c21-4d0a-9b8e-2a51c0f4d7e1.data"]) {
      const resposta = await pagina(caminho);
      // Como o Worker entrega: a resposta passa pela mesma função dele, que só respeita o cache que a rota definir.
      const entregue = comCabecalhosDeSeguranca(new Response(null, { status: resposta.status, headers: resposta.cabecalhos }));
      expect([caminho, entregue.status, entregue.headers.get("cache-control")]).toEqual([caminho, 200, "private, no-store"]);
    }
  });

  it.each([
    ["sem sessão", false, 200],
    ["com conta comum", true, 302],
  ])("a entrada com a volta responde igual com a área ligada ou desligada: %s", async (_caso, comSessao, status) => {
    respostas.entrada = rotaInexistente;
    const pedir = () => pagina("entrar?volta=%2Fequipe", comSessao);
    const ligada = await pedir();
    ambiente.EQUIPE_AREA = undefined;
    const desligada = await pedir();
    expect(ligada.status).toBe(status);
    expect(ligada).toEqual(desligada);
    // Depois da entrada, a conta comum chega ao mesmo 404 nos dois casos.
    expect((await pagina("equipe", comSessao)).status).toBe(404);
  });

  it("é a última rota, e não há link para ela fora da própria área", () => {
    expect(JSON.stringify(routes.at(-1))).toContain('"path":"*"');
    const fontes = import.meta.glob<string>("../app/**/*.{ts,tsx}", { query: "?raw", import: "default", eager: true });
    const comLink = Object.entries(fontes)
      .filter(([, fonte]) => /(to|href|action)=\{?["'`]\/(app\/)?equipe/.test(fonte))
      .map(([arquivo]) => arquivo);
    expect(comLink).toEqual(["../app/area/caso.tsx", "../app/area/responder.tsx", "../app/area/tela.tsx"]);
  });

  it("a volta depois de entrar vale só para este endereço, sem olhar a chave", () => {
    const volta = (valor: string) => voltaParaArea(new Request(`https://frilabr.com/app/entrar?volta=${encodeURIComponent(valor)}`));
    expect(volta("/equipe")).toBe("/equipe");
    for (const outro of ["/equipe/x", "//equipe", "https://fora.test/equipe", "/painel", ""]) expect(volta(outro), outro).toBeNull();
    ambiente.EQUIPE_AREA = undefined;
    expect(volta("/equipe")).toBe("/equipe");
  });
});

describe("entrada", () => {
  it("cada estado do servidor leva à sua tela, com o título da área e sem nome nem motivo nele", async () => {
    const titulo = "Área da equipe · Frila";
    respostas.entrada = de("entrada", "precisa_de_codigo");
    expect(await carregar()).toEqual({ titulo, tela: "codigo", reenviar: 0 });
    respostas.entrada = de("entrada", "texto_novo");
    expect(await carregar()).toEqual({ titulo, tela: "termo", versao: "2027-01-15" });
    expect(operacoes()).toEqual(["entrada", "entrada"]);
    respostas.entrada = de("entrada", "dentro");
    expect(await carregar()).toMatchObject({ titulo, tela: "fila" });
    expect(outras.meta({ loaderData: { titulo } } as never)).toEqual([{ title: titulo }, { name: "robots", content: "noindex" }]);
    expect(outras.meta({ loaderData: undefined } as never)).toEqual([]);
    expect(pedidos.every((p) => p.autorizacao === "Bearer token-sintetico")).toBe(true);
  });

  it.each([
    ["enviado", de("codigo", "enviado"), { passo: "digitar" }],
    ["pedidos demais", de("codigo", "limite_excedido"), { erro: "limite" }],
    ["o e-mail não saiu (503 do servidor, que já desfez o código)", de("codigo", "indisponivel"), { erro: "nao_saiu" }],
    ["504 de intermediário com código", { status: 504, corpo: { code: "PGRST003", message: "timeout" } }, { erro: "sem_resposta" }],
    ["sem resposta", null, { erro: "sem_resposta" }],
    ["porteiro em 502", { status: 502, corpo: "" }, { erro: "sem_resposta" }],
  ])("pedir o código: %s", async (_caso, resposta, esperado) => {
    respostas.codigo = resposta;
    expect(await agir({ intencao: "pedir_codigo" })).toEqual(esperado);
  });

  it.each([
    ["certo", "123456", de("codigo/confirmar", "entrou"), {}],
    ["errado", "000000", de("codigo/confirmar", "codigo_invalido"), { passo: "digitar", erro: "codigo_errado" }],
    ["tentativas demais", "000000", de("codigo/confirmar", "limite_excedido"), { passo: "digitar", erro: "limite" }],
    ["sem resposta", "000000", null, { passo: "digitar", erro: "sem_resposta" }],
  ])("código %s", async (_caso, codigo, resposta, esperado) => {
    respostas["codigo/confirmar"] = resposta;
    expect(await agir({ intencao: "confirmar_codigo", codigo })).toEqual(esperado);
    expect(pedidos.at(-1)?.corpo).toEqual({ codigo });
  });

  it("código com menos de 6 números nem sai", async () => {
    expect(await agir({ intencao: "confirmar_codigo", codigo: "12 34" })).toEqual({ passo: "digitar", erro: "codigo_errado" });
    expect(operacoes()).toEqual(["entrada"]);
  });

  it("o termo só vai marcado, e manda só a versão que a tela mostrou", async () => {
    expect(await agir({ intencao: "aceitar_termo", versao: "2026-12-26" })).toEqual({ erro: "marque" });
    respostas.termo = de("termo", "aceito");
    expect(await agir({ intencao: "aceitar_termo", versao: "2026-12-26", li: "sim" })).toEqual({});
    expect(pedidos.at(-1)?.corpo).toEqual({ termo_versao: "2026-12-26" });
    respostas.termo = de("termo", "campo_invalido");
    expect(await agir({ intencao: "aceitar_termo", versao: "2020-01-01", li: "sim" })).toEqual({ erro: "mudou" });
    respostas.termo = null;
    expect(await agir({ intencao: "aceitar_termo", versao: "2026-12-26", li: "sim" })).toEqual({ erro: "sem_resposta" });
  });

  it("sair só diz que saiu quando o servidor confirma", async () => {
    respostas.sair = de("sair", "saiu");
    expect(await agir({ intencao: "sair" })).toEqual({ saiu: true });
    respostas.sair = null;
    expect(await agir({ intencao: "sair" })).toEqual({ erro: "sair_sem_resposta" });
  });

  it("continuar aqui só conta como atividade", async () => {
    expect(await agir({ intencao: "continuar" })).toEqual({});
    expect(operacoes()).toEqual(["entrada"]);
  });
});

/** 26/12 às 14:30 em Brasília, a hora dos exemplos. */
const AGORA = new Date("2026-12-26T17:30:00Z");

describe("fila", () => {
  const fila = () => filaNaTela(de("fila", "com_casos").corpo as never, AGORA);

  it("agrupa como o desenho: prazo no fim, sem ninguém, com o prazo em palavras e quem está com o caso", () => {
    const vista = fila();
    expect(vista.atualizadoAs).toBe("14:30");
    expect(vista.grupos.map((g) => [g.nome, g.linhas.map((l) => l.protocolo)])).toEqual([
      ["Prazo no fim", ["3E94A1B6"]],
      ["Sem ninguém", ["4F0D22B8", "5D09E3C6"]],
    ]);
    const [noFim] = vista.grupos[0]?.linhas ?? [];
    expect(noFim).toMatchObject({ motivo: "Risco à segurança", urgente: true, quem: "Com Davi desde 13:20", ultimaHora: true, foto: false });
    expect(noFim?.prazo).toEqual({ texto: "Decidir até hoje, 15:20", venceu: false, resto: "faltam 50 min", porLei: null });
    const [discriminacao, contestacao] = vista.grupos[1]?.linhas ?? [];
    expect(discriminacao).toMatchObject({ quem: null, urgente: true });
    expect(discriminacao?.prazo).toMatchObject({ texto: "Decidir até amanhã, 08:05", resto: "faltam 17 h 35" });
    expect(contestacao).toMatchObject({ motivo: "Contestação de suspensão", urgente: false, quem: "Você decidiu. Outra pessoa revê" });
    expect(contestacao?.prazo).toEqual({ texto: "Responder até quarta, 30/12", venceu: false, resto: null, porLei: null });
  });

  it("prazo vencido, prazo por lei e singular", () => {
    const prazo = (decidir_ate: string, extra: object = {}) => prazoNaTela({ decidir_ate, vencido: false, tipo: "denuncia", prazo_por_lei_horas: null, ...extra }, AGORA);
    expect(prazo("2026-12-26T14:20:00Z", { vencido: true })).toEqual({ texto: "Venceu hoje, 11:20", venceu: true, resto: "há 3 h 10", porLei: null });
    expect(prazo("2026-12-26T19:20:00Z", { prazo_por_lei_horas: 6 })).toMatchObject({ resto: "faltam 1 h 50", porLei: "Prazo de 6 horas, por lei" });
    expect(prazo("2026-12-26T18:30:00Z").resto).toBe("falta 1 h");
    expect(prazo("2026-12-28").texto).toBe("Decidir até segunda, 28/12");
    expect(prazo("2026-12-27").texto).toBe("Decidir até amanhã");
  });

  it("vazia, sem resposta e entrada que venceu no meio", async () => {
    respostas.fila = de("fila", "vazia");
    expect(await carregar()).toMatchObject({ tela: "fila", fila: { grupos: [] } });
    respostas.fila = null;
    expect(await carregar()).toMatchObject({ tela: "fila", fila: null });
    respostas.fila = de("fila", "precisa_codigo");
    expect(await carregar()).toMatchObject({ tela: "codigo", reenviar: 0 });
    respostas.fila = de("fila", "termo_pendente");
    expect(await carregar()).toMatchObject({ tela: "termo" });
    respostas.fila = rotaInexistente;
    await expect(carregar()).rejects.toMatchObject(naoEncontrado);
  });
});

const Area = ({ loaderData, actionData }: { loaderData: never; actionData: never }) => createElement(TelaDaArea, { dados: loaderData, resposta: actionData });
function html(dados: object, resposta?: object) {
  const elemento = createElement(TelaDaArea as ComponentType<Record<string, unknown>>, { dados, resposta });
  const roteador = createMemoryRouter([{ path: "*", element: elemento }], { initialEntries: ["/equipe"] });
  const pagina = renderToStaticMarkup(createElement(RouterProvider, { router: roteador }));
  roteador.dispose();
  return pagina;
}
const titulo = t.tituloDaAba;

describe("telas", () => {
  it("entrada: pedir, digitar, errado, sem resposta e saiu", () => {
    const pedir = html({ titulo, tela: "codigo", reenviar: 0 });
    for (const texto of [t.pedir.titulo, t.pedir.corpo, t.pedir.vale, t.pedir.botao, t.voltarAoInicio]) expect(pedir).toContain(texto);
    expect(pedir).not.toContain(t.sairDaArea);
    const digitar = html({ titulo, tela: "codigo", reenviar: 48 });
    for (const texto of [t.digitar.titulo, t.digitar.campo, t.digitar.botao, "Reenviar código em 0:48"]) expect(digitar).toContain(texto);
    expect(html({ titulo, tela: "codigo", reenviar: 0 }, { passo: "digitar", erro: "codigo_errado" })).toContain(t.digitar.errado);
    const semResposta = html({ titulo, tela: "codigo", reenviar: 0 }, { erro: "sem_resposta" });
    for (const texto of [t.pedir.falhouTitulo, t.pedir.semResposta, t.pedir.botao]) expect(semResposta).toContain(texto);
    expect(html({ titulo, tela: "codigo", reenviar: 0 }, { saiu: true })).toContain(t.saiu.titulo);
  });

  it("entrada: o e-mail não saiu, sem espera e com espera", () => {
    const sem = html({ titulo, tela: "codigo", reenviar: 0 }, { erro: "nao_saiu" });
    for (const texto of [t.pedir.falhouTitulo, t.pedir.naoSaiu, t.pedir.botao]) expect(sem).toContain(texto);
    // Com espera, o servidor não desfez o código: a pessoa segue em digitar, com o que houve e sem "enviamos".
    const com = html({ titulo, tela: "codigo", reenviar: 48 }, { erro: "nao_saiu" });
    for (const texto of [t.pedir.naoSaiu, t.digitar.campo, "Reenviar código em 0:48"]) expect(com).toContain(texto);
    expect(com).not.toContain(t.digitar.corpo);
  });

  it("entrada com espera: a falta de resposta do pedido não fala da confirmação", () => {
    const pedido = html({ titulo, tela: "codigo", reenviar: 48 }, { erro: "sem_resposta" });
    expect(pedido).toContain(t.pedir.semResposta);
    expect(pedido).not.toContain(t.digitar.semResposta);
    expect(pedido).not.toContain(t.digitar.corpo);
    const confirmacao = html({ titulo, tela: "codigo", reenviar: 48 }, { passo: "digitar", erro: "sem_resposta" });
    for (const texto of [t.digitar.semResposta, t.digitar.corpo]) expect(confirmacao).toContain(texto);
    expect(confirmacao).not.toContain(t.pedir.semResposta);
  });

  it("termo: o texto inteiro, a caixa e o aviso de marcar; versão que a página não tem não se aceita", () => {
    const termo = html({ titulo, tela: "termo", versao: t.termo.versao }, { erro: "marque" });
    for (const texto of [t.termo.titulo, t.termo.texto, t.termo.caixa, t.termo.marque, t.termo.botao, t.termo.agoraNao]) expect(termo).toContain(texto);
    const novo = html({ titulo, tela: "termo", versao: "2027-01-15" });
    expect(novo).toContain(t.termo.mudou);
    expect(novo).not.toContain(t.termo.botao);
  });

  it("fila: linhas sem relato nem nome de casa, aviso do roteiro próprio e erro que não diz que está vazia", () => {
    const vista = filaNaTela({ ...(de("fila", "com_casos").corpo as object), existe_caso_com_roteiro_proprio: true } as never, AGORA);
    const pagina = html({ titulo, tela: "fila", fila: vista });
    for (const texto of [t.fila.titulo, t.sairDaArea, "3E94A1B6", "Prazo no fim", t.fila.ultimaHora, t.fila.roteiroProprio, t.fila.urgente]) expect(pagina).toContain(texto);
    const erro = html({ titulo, tela: "fila", fila: null });
    expect(erro).toContain(t.fila.erroTitulo);
    expect(erro).not.toContain(t.fila.vazia);
  });
});

it("aos 25 minutos parada avisa; aos 30 fecha e tira tudo da tela", async () => {
  vi.useFakeTimers({ shouldAdvanceTime: true });
  const vista = filaNaTela(de("fila", "com_casos").corpo as never, AGORA);
  const tela = await abrir({ default: Area }, { titulo, tela: "fila", fila: vista });
  const passar = (minutos: number) => act(() => vi.advanceTimersByTimeAsync(minutos * 60_000));
  await passar(24);
  expect(tela.texto()).not.toContain(t.cincoMinutos.titulo);
  await passar(1);
  expect(tela.texto()).toContain(t.cincoMinutos.titulo);
  expect(tela.botoes()).toContain(t.cincoMinutos.botao);
  await passar(5);
  expect(tela.texto()).toContain(t.fechou.titulo);
  expect(tela.texto()).not.toContain("3E94A1B6");
  expect(tela.botoes()).toEqual([t.pedir.botao]);
  // Nada saiu sozinho para o servidor.
  expect(pedidos).toEqual([]);
});

describe("a chave EQUIPE_AREA", () => {
  it("no wrangler.jsonc: ligada no teste e ausente em producao", () => {
    const semComentarios = readFileSync(new URL("../wrangler.jsonc", import.meta.url), "utf8").replace(/^\/\*[\s\S]*?\*\//, "").replace(/^\s*\/\/.*$/gm, "");
    const config = JSON.parse(semComentarios) as { vars: Record<string, string>; env: { producao: { vars: Record<string, string> } } };
    expect(config.vars.EQUIPE_AREA).toBe("ligado");
    expect(config.env.producao.vars).not.toHaveProperty("EQUIPE_AREA");
  });
});

/** Sem JavaScript a resposta é a página inteira, com os dados dentro dela: o que foi escrito não pode sobrar em nenhum lugar. */
describe("ação sobre um caso que não deu para ler", () => {
  const ID = "3e94a1b6-7c21-4d0a-9b8e-2a51c0f4d7e1";
  const MARCA = "FraseQueNaoPodeSobrar";
  const escrito = { versao: "8", o_que: "vaga", regra: "discriminacao", frase: `${MARCA} e mais um pouco` };
  const comigo = () => de("caso", "comigo_de_vaga");
  const previa = { status: 200, corpo: { confirmacao: "c1", o_que: "vaga", vaga: { id: "v-1", funcao: "Garçom", inicio: "2026-12-29T21:00:00Z", confirmados: 0, candidaturas_pendentes: 0 }, envio: "a_mao", emails: [] } };
  const mudou = { status: 409, corpo: { code: "previa_mudou" } };
  const CAMINHOS: [string, Record<string, Exemplo | null>, Record<string, string>][] = [
    ["conferir", { "caso/ocultar/conferir": previa }, { intencao: "conferir_ocultar", ...escrito }],
    ["mudar", {}, { intencao: "abrir_ocultar", ...escrito }],
    ["erro de campo", {}, { intencao: "conferir_ocultar", ...escrito, regra: "" }],
    ["recusa", { "caso/ocultar": mudou }, { intencao: "ocultar", confirmacao: "c1", ...escrito }],
    ["releitura", { "caso/ocultar": null }, { intencao: "ocultar", confirmacao: "c1", ...escrito }],
    ["reexibir", {}, { intencao: "abrir_reexibir", versao: "8", vaga: "v-1", o_que: "vaga", por_que: escrito.frase }],
    ["reexibir sem resposta", { "caso/reexibir": null }, { intencao: "reexibir", confirmacao: "c1", versao: "8", vaga: "v-1", o_que: "vaga", por_que: escrito.frase }],
    ["separar", {}, { intencao: "abrir_separar", versao: "8", o_que_viu: escrito.frase }],
    ["encerrar: mudar", {}, { intencao: "abrir_encerrar", versao: "8", conclusao: "descumpriu", frase: escrito.frase }],
    ["encerrar: erro de campo", {}, { intencao: "conferir_encerrar", versao: "8", frase: escrito.frase }],
  ];

  it.each(CAMINHOS)("%s: com o caso comigo a página leva o que foi escrito; sem leitura, não leva", async (_caminho, mais, envio) => {
    Object.assign(respostas, mais, { caso: comigo() });
    expect((await pagina(`equipe/${ID}`, true, envio)).corpo).toContain(MARCA);
    respostas.caso = null;
    const semLeitura = await pagina(`equipe/${ID}`, true, envio);
    // Confirmou sem resposta e não dá para ler: dúvida, em outra página. Nos demais passos, a mesma página, sem o texto.
    expect(semLeitura.status).toBe(Object.values(mais).includes(null) ? 302 : 200);
    expect(semLeitura.corpo).not.toContain(MARCA);
  });
});

describe("a dúvida do separar, no endereço", () => {
  const ler = async (cookie: string) => {
    const request = new Request("https://frilabr.com/app/equipe?aviso=separar-em-duvida", { headers: cookie ? { Cookie: cookie } : {} });
    return (await outras.loader({ context: contexto(), params: { "*": "equipe" }, request } as never)) as unknown as { data: object; init: { headers: Record<string, string> } };
  };

  it.each([
    ["sem cookie nenhum (endereço forjado)", ""],
    ["com o cookie de um separado", "__Host-frila-passado=2-1140"],
    ["com o cookie de um passado", "__Host-frila-passado=1"],
  ])("%s, mostra sempre a dúvida e apaga o cookie", async (_caso, cookie) => {
    const lida = await ler(cookie);
    expect(lida.data).toEqual({ titulo, tela: "separar_em_duvida" });
    expect(lida.init.headers["Set-Cookie"]).toContain("__Host-frila-passado=; ");
    expect(lida.init.headers["Set-Cookie"]).toContain("Max-Age=0");
  });
});

describe("o caso encerrado", () => {
  it.each([
    ["a resposta saindo", "E-na_fila-1302", "na_fila", false],
    ["sem envio pelo Frila", "E-a_mao-1302", "a_mao", true],
    ["com o envio falhado", "E-falhou-1302", "falhou", true],
  ] as const)("a fila diz a hora e %s", async (_caso, valor, situacao, destaque) => {
    const request = new Request("https://frilabr.com/app/equipe", { headers: { Cookie: `__Host-frila-passado=${valor}` } });
    const lida = (await outras.loader({ context: contexto(), params: { "*": "equipe" }, request } as never)) as unknown as { data: object; init: { headers: Record<string, string> } };
    expect(lida.data).toMatchObject({ tela: "fila", encerrado: { hora: "13:02", situacao } });
    expect(lida.init.headers["Set-Cookie"]).toContain("Max-Age=0");
    const fila = html(lida.data);
    expect(fila).toContain("Caso encerrado às 13:02");
    expect(fila).toContain(t.acoes.respostaDepois[situacao]);
    expect(fila.includes('class="erro-geral"')).toBe(destaque);
  });

  it("em dúvida, o endereço da fila mostra a tela neutra, sem nada do caso", async () => {
    respostas.caso = de("caso", "comigo_de_vaga");
    const seguinte = await pagina("equipe?aviso=encerrar-em-duvida", true, undefined, "__Host-frila-passado=E-na_fila-1302");
    expect(seguinte.corpo).toContain(t.acoes.encerrarDuvida.titulo);
    expect(seguinte.corpo).not.toContain("Caso encerrado às");
    expect(seguinte.corpo).not.toContain((de("caso", "comigo_de_vaga").corpo as { protocolo_curto: string }).protocolo_curto);
  });
});

describe("a dúvida vence o código, o termo e o sucesso de outra aba", () => {
  const AVISOS = ["assumir", "passar", "ocultar", "reexibir", "separar", "encerrar", "informacao", "marcacao"].flatMap((acao) => ["precisa_codigo", "termo_pendente"].map((falta) => [acao, falta] as const));

  const ID = "3e94a1b6-7c21-4d0a-9b8e-2a51c0f4d7e1";
  const MARCA = "FraseQueNaoPodeSobrar";

  it.each(AVISOS)("%s, com %s: a tela neutra primeiro, e a entrada depois", async (acao, falta) => {
    respostas.entrada = de("entrada", falta === "precisa_codigo" ? "precisa_de_codigo" : "texto_novo");
    const request = new Request(`https://frilabr.com/app/equipe?aviso=${acao}-em-duvida`, { headers: { Cookie: "__Host-frila-passado=2-1140" } });
    const lida = (await outras.loader({ context: contexto(), params: { "*": "equipe" }, request } as never)) as unknown as { data: object; init: { headers: Record<string, string> } };
    expect(lida.data).toEqual({ titulo, tela: `${acao}_em_duvida` });
    expect(lida.init.headers["Set-Cookie"]).toContain("Max-Age=0");
    // Dali, a fila abre na entrada.
    await expect(carregar()).resolves.toMatchObject({ tela: falta === "precisa_codigo" ? "codigo" : "termo" });
  });

  it("sem JavaScript, o motivo de outra conclusão não chega à conferência", async () => {
    respostas.caso = de("caso", "comigo_de_turno");
    const motivo = `${MARCA} a vaga pede experiência, e isso é permitido`;
    const passo = await pagina(`equipe/${ID}`, true, { intencao: "abrir_encerrar", conclusao: "nao_descumpriu", frase: motivo });
    expect(passo.corpo).toContain('<input type="hidden" name="conclusao_antes" value="nao_descumpriu"/>');
    expect(passo.corpo).toContain(`<input type="hidden" name="frase_antes" value="${motivo}"/>`);
    const trocada = await pagina(`equipe/${ID}`, true, { intencao: "conferir_encerrar", versao: "8", conclusao: "nao_confirmado", frase: motivo, conclusao_antes: "nao_descumpriu", frase_antes: motivo });
    expect(trocada.status).toBe(200);
    expect(trocada.corpo).toContain(t.acoes.motivoApagado);
    // Só o que vai dentro da página desenhada: os dados dela repetem o resto.
    expect(trocada.corpo.slice(0, trocada.corpo.indexOf("<script"))).not.toContain(motivo);
    expect(operacoes()).not.toContain("caso/encerrar/conferir");
  });
});

describe("sem JavaScript, a tela grande também aparece", () => {
  /** O React separa em pedaço escondido o que passa de uns 12 kB, e quem o mostra é um script. */
  const RELATO = "Frase longa do relato de teste. ".repeat(900);

  it.each([
    ["um caso com relato longo", "equipe/3e94a1b6-7c21-4d0a-9b8e-2a51c0f4d7e1", () => (respostas.caso = { status: 200, corpo: { ...(de("caso", "comigo_de_turno").corpo as object), relato: RELATO } }), "Frase longa do relato de teste."],
    ["a fila cheia", "equipe", () => (respostas.fila = { status: 200, corpo: { ...(de("fila", "com_casos").corpo as object), casos: Array.from({ length: 60 }, (_, n) => ({ ...(de("fila", "com_casos").corpo as { casos: object[] }).casos[0], id: `3e94a1b6-7c21-4d0a-9b8e-2a51c0f4d${String(n).padStart(3, "0")}` })) } }), "Fila"],
    ["a lista de Responder cheia", "equipe/responder", () => (respostas.responder = { status: 200, corpo: { atualizado_em: "2026-12-26T15:00:00Z", itens: Array.from({ length: 60 }, (_, n) => ({ id: `3e94a1b6-7c21-4d0a-9b8e-2a51c0f4d${String(n).padStart(3, "0")}`, protocolo_curto: "3E94A1B6", motivo: "assedio", responder_ate: "2027-01-04", vencido: false, encerrado_por: "Bruno", encerrado_em: "2026-12-26T14:00:00Z", situacao: "falta" })) } }), "ainda não recebeu resposta"],
  ])("%s vem no lugar, e não escondida à espera de script", async (_qual, caminho, preparar, trecho) => {
    preparar();
    const { status, corpo } = await pagina(caminho);
    expect(status).toBe(200);
    expect(corpo).not.toMatch(/<div hidden(="")? id="S:/);
    expect(corpo.slice(0, corpo.indexOf("<script"))).toContain(trecho);
  });
});

describe("o pedaço da área não carrega no Worker", () => {
  const ID = "3e94a1b6-7c21-4d0a-9b8e-2a51c0f4d7e1";
  const RELATO = "RelatoQueNaoPodeAparecer";
  afterEach(() => {
    vi.doUnmock("../app/area/tela");
    vi.resetModules();
    vi.restoreAllMocks();
  });
  /** O servidor da web inteiro, com o pedaço da área trocado. O lazy guarda o resultado: cada teste carrega o seu. */
  async function comPedaco(pedaco: () => Promise<never>) {
    vi.resetModules();
    vi.doMock("../app/area/tela", pedaco);
    // O prazo da resposta, encurtado para o teste não esperar os segundos de verdade.
    const prazo = AbortSignal.timeout.bind(AbortSignal);
    vi.spyOn(AbortSignal, "timeout").mockImplementation((ms) => prazo(ms === entry.streamTimeout + 1000 ? 300 : ms));
    vi.spyOn(console, "error").mockImplementation(() => {});
    return { root: await import("../app/root"), entry: await import("../app/entry.server"), outras: await import("../app/rotas/outras") };
  }
  const antesDosScripts = (corpo: string) => corpo.slice(0, corpo.indexOf("<script"));

  it.each([
    ["rejeita", () => Promise.reject(new Error("o pedaço não veio"))],
    ["não termina no prazo", () => new Promise<never>(() => {})],
  ])("%s: a página diz que não abriu, com status 500, sem nada do caso", async (_como, pedaco) => {
    respostas.caso = { status: 200, corpo: { ...(de("caso", "comigo_de_turno").corpo as object), relato: RELATO } };
    const modulos = await comPedaco(pedaco);
    for (const [caminho, recarrega] of [[`equipe/${ID}`, `/app/equipe/${ID}`], ["equipe?aviso=separar-em-duvida", "/app/equipe?aviso=separar-em-duvida"]] as const) {
      const { status, corpo } = await pagina(caminho, true, undefined, "", modulos);
      // \`pagina\` troca o próprio endereço por ENDERECO.
      const visivel = antesDosScripts(corpo);
      expect(status).toBe(500);
      expect(visivel).toContain("Não deu para abrir esta página.");
      expect(visivel).toContain("Área da equipe");
      expect(visivel).toMatch(new RegExp(`<a [^>]*href="(${recarrega.replace(/[?]/g, "\\?")}|/app/ENDERECO)"[^>]*>Recarregar</a>`));
      expect(visivel).not.toContain(RELATO);
    }
  });

  it("quem é de fora continua no 404 de sempre, sem o aviso", async () => {
    respostas.entrada = rotaInexistente;
    const modulos = await comPedaco(() => Promise.reject(new Error("o pedaço não veio")));
    const { status, corpo } = await pagina("equipe", true, undefined, "", modulos);
    expect(status).toBe(404);
    expect(corpo).not.toMatch(/Não deu para abrir|Área da equipe/);
  });

  it("no navegador o espaço fica vazio enquanto o pedaço chega: a frase não pisca", async () => {
    const modulos = await comPedaco(() => new Promise<never>(() => {}));
    const desenhar = () => renderToStaticMarkup(createElement(modulos.outras.default as unknown as ComponentType<Record<string, unknown>>, { loaderData: { titulo, tela: "fila" } }));
    vi.stubGlobal("window", {});
    expect(desenhar()).not.toContain("Não deu para abrir");
  });
});

describe("o caso separado", () => {
  it.each([
    ["com o conteúdo fora do ar", "2-1140", false],
    ["sem nada sair do ar", "3-1140", true],
  ])("a fila diz a hora, uma vez só, %s", async (_caso, valor, nadaSaiu) => {
    const context = contexto();
    const request = new Request("https://frilabr.com/app/equipe", { headers: { Cookie: `__Host-frila-passado=${valor}` } });
    const lida = (await outras.loader({ context, params: { "*": "equipe" }, request } as never)) as unknown as { data: object; init: { headers: Record<string, string> } };
    expect(lida.data).toMatchObject({ tela: "fila", separado: { hora: "11:40", oculto: !nadaSaiu } });
    expect(lida.init.headers["Set-Cookie"]).toContain("Max-Age=0");
    const fila = html(lida.data);
    expect(fila).toContain("Caso separado às 11:40");
    expect(fila.includes(t.acoes.nadaSaiu)).toBe(nadaSaiu);
  });
});

describe("separar sem resposta", () => {
  const ID = "3e94a1b6-7c21-4d0a-9b8e-2a51c0f4d7e1";
  const MARCA = "FraseQueNaoPodeSobrar";

  it("nem a resposta do envio nem a página seguinte trazem o caso ou a frase", async () => {
    const comigo = de("caso", "comigo_de_vaga").corpo as { relato: string; protocolo_curto: string };
    respostas.caso = de("caso", "comigo_de_vaga");
    respostas["caso/separar"] = null;
    // Separado, o caso não abre mais.
    respostas.caso = de("caso", "caso_nao_encontrado");
    const envio = await pagina(`equipe/${ID}`, true, { intencao: "separar", confirmacao: "c1", versao: "8", o_que_viu: `${MARCA} e mais`, palavra: "SEPARAR" });
    expect(envio.status).toBe(302);
    const destino = envio.cabecalhos.find(([nome]) => nome === "location")?.[1] ?? "";
    expect(destino).toBe("/app/equipe?aviso=separar-em-duvida");
    pedidos = [];
    // Com o sucesso de outra aba chegando no meio, a dúvida continua dúvida.
    const seguinte = await pagina(destino.replace("/app/", ""), true, undefined, "__Host-frila-passado=2-1140");
    expect(seguinte.status).toBe(200);
    expect(seguinte.corpo).toContain(t.acoes.separarDuvida.titulo);
    for (const doCaso of [MARCA, comigo.relato, comigo.protocolo_curto]) expect(envio.corpo + seguinte.corpo, doCaso).not.toContain(doCaso);
    expect(operacoes()).not.toContain("caso");
  });
});

/** O cookie do aviso vem do navegador: o que não for hora de relógio e situação conhecida não afirma nada. */
describe("aviso da fila com cookie torto", () => {
  const ler = async (valor: string) => {
    const request = new Request("https://frilabr.com/app/equipe", { headers: { Cookie: `__Host-frila-passado=${valor}` } });
    return (await outras.loader({ context: contexto(), params: { "*": "equipe" }, request } as never)) as unknown as { data?: Record<string, unknown>; init?: { headers: Record<string, string> } };
  };

  it.each([
    ...["2-", "3-", "E-na_fila-", "R-saindo-", "C-mantida-falhou-"].flatMap((antes) => ["9961", "2400", "1260"].map((quando) => `${antes}${quando}`)),
    "E-qualquer-1320",
    "E-toString-1320",
    "C-reativada-qualquer-1320",
    "C-mantida-constructor-1320",
    "C-apagada-falhou-1320",
    "R-outra-1320",
    "4-1320",
    "1-1320",
    "E-na_fila-132",
    "C-mantida-falhou-1320-x",
    // A sobra antes da hora passa pela hora: quem barra é a conta das partes.
    "C-mantida-falhou-x-1320",
    "E-na_fila-x-1320",
    "xyz",
  ])("%s: nenhum aviso, a fila abre, e o cookie é apagado", async (valor) => {
    const lida = await ler(valor);
    expect(lida.data).toMatchObject({ tela: "fila" });
    for (const aviso of ["passado", "separado", "encerrado", "decidido", "respondido"]) expect(lida.data).not.toHaveProperty(aviso);
    expect(lida.init?.headers["Set-Cookie"]).toContain("Max-Age=0");
  });

  it.each([
    ["2-0000", "separado", { hora: "00:00", oculto: true }],
    ["3-2359", "separado", { hora: "23:59", oculto: false }],
    ["E-sem-0000", "encerrado", { hora: "00:00", situacao: null }],
    ["E-cancelado-2359", "encerrado", { hora: "23:59", situacao: "cancelado" }],
    ["C-reativada-sem-0000", "decidido", { tipo: "reativada", hora: "00:00", situacao: null }],
    ["C-mantida-sem_confirmacao-2359", "decidido", { tipo: "mantida", hora: "23:59", situacao: "sem_confirmacao" }],
  ])("%s continua valendo", async (valor, aviso, esperado) => {
    const lida = await ler(valor);
    expect(lida.data?.[aviso]).toEqual(esperado);
  });
});
