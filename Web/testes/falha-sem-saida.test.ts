/**
 * "Tentar de novo" só aparece quando ler de novo pode dar certo. Cada tela passa pelo próprio carregamento, com o cliente
 * da API de verdade; só o servidor é de mentira e recusa a leitura principal dela. Dados sintéticos.
 */
import { createElement, type ComponentType } from "react";
import { renderToStaticMarkup } from "react-dom/server";
import { createRoutesStub, RouterContextProvider } from "react-router";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";

import { contextoDaSessao } from "../app/contexto";
import * as suspensa from "../app/rotas/conta/suspensa";
import * as relatorio from "../app/rotas/conta/relatorio";
import * as cadastro from "../app/rotas/cadastro";
import * as chamadasDaCasa from "../app/rotas/contratante/chamadas";
import * as equipe from "../app/rotas/contratante/equipe";
import * as membros from "../app/rotas/contratante/membros";
import * as bloqueadosDaCasa from "../app/rotas/contratante/moderacao/bloqueados";
import * as painel from "../app/rotas/contratante/painel";
import * as perfilDoProfissional from "../app/rotas/contratante/profissional";
import * as turnoDaCasa from "../app/rotas/contratante/turno/detalhe";
import * as turnosDaCasa from "../app/rotas/contratante/turno/lista";
import * as vagaDaCasa from "../app/rotas/contratante/vaga";
import * as inicio from "../app/rotas/inicio";
import * as bloqueados from "../app/rotas/profissional/bloqueados";
import * as candidaturas from "../app/rotas/profissional/candidaturas";
import * as chamada from "../app/rotas/profissional/chamada";
import * as chamadas from "../app/rotas/profissional/chamadas";
import * as foto from "../app/rotas/profissional/foto-de-perfil";
import * as perfil from "../app/rotas/profissional/perfil";
import * as porQueRecebo from "../app/rotas/profissional/por-que-recebo-vagas";
import * as preferencias from "../app/rotas/profissional/preferencias";
import * as turno from "../app/rotas/profissional/turno";
import * as turnos from "../app/rotas/profissional/turnos";
import * as vaga from "../app/rotas/profissional/vaga";
import * as vagas from "../app/rotas/profissional/vagas";
import * as vagaPublica from "../app/rotas/publico/vaga";
import * as suporte from "../app/rotas/suporte";
import * as entrar from "../app/rotas/entrar";
import * as cadastroDaCasa from "../app/rotas/contratante/cadastro-casa";
import * as profissionaisDaCasa from "../app/rotas/contratante/profissionais";
import * as publicarVaga from "../app/rotas/contratante/publicar-vaga";
import * as busca from "../app/rotas/contratante/busca";
import * as cadastroProfissional from "../app/rotas/profissional/cadastro";
import { middlewareDeSessao } from "../app/servidor/middleware-de-sessao";
import { falhaAoLer } from "../app/textos/falha-ao-ler";
import { textos } from "../app/textos/pt-BR";

vi.mock("cloudflare:workers", () => ({
  env: { SUPABASE_URL: "https://servidor.test", SUPABASE_CHAVE_PUBLICAVEL: "sb_publishable_sintetica", WEB_LIGADA: "1", PROFISSIONAIS_DA_CASA: "ligado", CANCELAR_CONVITE: "ligado", FOTO_ENVIAR: "ligado" },
}));

const CASA = "0a1b2c3d-0000-4000-8000-000000000001";
const ID = "0a1b2c3d-0000-4000-8000-0000000000b1";
const CASO = {
  suspensa: [403, { code: "sem_permissao", details: "conta_suspensa" }],
  desligado: [403, { code: "sem_permissao", details: "recurso_desligado" }],
  semDetalhe: [403, { code: "sem_permissao" }],
  incompativel: [422, { code: "perfil_incompativel" }],
  falha: [500, { message: "falha sintetica" }],
  sessao: [401, { code: "nao_autenticado" }],
} as const;
const casa = { id: CASA, nome: "Bar Sintético", tipo: "food_service", endereco: "Rua 1", regiao_administrativa: "Plano Piloto", ponto: { latitude: -15.8, longitude: -48 }, papel: "administrador" };
// Datas longe no futuro: a vaga por chamada ainda pode ser chamada.
const INICIO = "2099-03-20T18:00:00Z";
const FIM = "2099-03-20T23:00:00Z";
const funcao = { id: ID, nome: "Garçom", categoria: "Salão" };
const vagaDoPainel = { id: ID, funcao: "Garçom", local: "Rua 1", regiao_administrativa: "Plano Piloto", inicio_em: INICIO, fim_em: FIM, valor_centavos: 15000, origem: "chamada_direta" };
/** O que as leituras respondem quando dão certo: o bastante para as telas fazerem também as leituras que vêm depois. */
const DADOS: Record<string, unknown> = {
  minha_conta: { nome: "Pessoa Sintética", perfil: "profissional", termos_versao: "2099-01-01" },
  configuracao_do_app: { recursos: { chamada_direta: true, busca_profissionais: true, perfil_profissional: true, foto_de_perfil: true } },
  meus_estabelecimentos: [casa],
  meu_estabelecimento: casa,
  membros_do_estabelecimento: [],
  convites_do_estabelecimento: [],
  meu_perfil_detalhado: { funcoes: [], regioes: [], atende_todo_df: true, reputacao: {}, preferencia_chamadas: {} },
  meu_perfil_profissional: { funcoes: [] },
  minhas_midias: [],
  painel_estabelecimento: { estabelecimento_id: CASA, checkins_pendentes: [], vagas: [{ vaga: vagaDoPainel, modo: "urgencia", estado: "publicada", oculta: false, alerta_vaga_vazia: false, candidatos_pendentes: 0, posicoes: [{ id: ID, estado: "aberta", profissional: null, turno_id: null, verificacao: null, em_atraso: false, a_caminho_em: null }] }] },
  minhas_chamadas: { itens: [], proximo_cursor: null },
  detalhe_vaga: { id: ID, funcao, estabelecimento: casa, inicio_em: INICIO, fim_em: FIM, valor_centavos: 15000, local: "Rua 1", regiao_administrativa: "Plano Piloto", inclusos: {}, modo: "urgencia", posicoes_abertas: 1, origem: "urgencia", estado: "publicada" },
  minhas_candidaturas: [{ id: ID, estado: "aceita", turno_id: ID, criada_em: INICIO, vaga: { id: ID, funcao: "Garçom", regiao_administrativa: "Plano Piloto", inicio_em: INICIO, fim_em: FIM, valor_centavos: 15000 } }],
  meus_turnos: [],
  equipe_de_confianca: [],
  listar_bloqueios: [],
  funcao: [funcao],
  vagas_abertas: [],
  regiao_administrativa: [{ id: 1, numero: "I", nome: "Plano Piloto" }],
};

/** Cada leitura em `falhas` responde com a recusa dada; `"rede"` é a que não chega a responder. */
function servidorComFalhas(falhas: Record<string, keyof typeof CASO | "rede">) {
  vi.stubGlobal("fetch", async (entrada: Request | string | URL) => {
    const endereco = new URL(entrada instanceof Request ? entrada.url : String(entrada));
    const nome = endereco.pathname.replace("/rest/v1/rpc/", "").replace("/rest/v1/", "");
    const caso = falhas[nome];
    if (caso === "rede") throw new TypeError("fetch failed");
    if (caso) return Response.json(CASO[caso][1], { status: CASO[caso][0] });
    return nome in DADOS ? Response.json(DADOS[nome]) : Response.json({ code: "PGRST202" }, { status: 404 });
  });
}
const servidorQueRecusa = (funcao: string, caso: keyof typeof CASO) => servidorComFalhas({ [funcao]: caso });
afterEach(() => vi.unstubAllGlobals());

type Rota = { loader: (args: never) => Promise<unknown>; default: unknown };

/** Carrega e desenha a tela, como o servidor faz. `null` quando o carregamento manda para outro endereço. */
async function abrir(rota: unknown, caminho: string, params: Record<string, string>) {
  const { loader, default: Tela } = rota as Rota;
  const context = new RouterContextProvider();
  context.set(contextoDaSessao, { acesso: "a.b.c", usuarioId: "u1", email: "pessoa@exemplo.com.br", visitante: null });
  const request = new Request(`https://frilabr.com/app${caminho}`);
  let loaderData: unknown;
  try {
    loaderData = await loader({ request, context, params, url: new URL(request.url) } as never);
  } catch (lancado) {
    if (lancado instanceof Response) return { para: lancado.headers.get("Location"), html: null };
    throw lancado;
  }
  if ((loaderData as { type?: string }).type === "DataWithResponseInit") loaderData = (loaderData as { data: unknown }).data;
  const Stub = createRoutesStub([{ id: "tela", path: "*", Component: () => createElement(Tela as ComponentType<Record<string, unknown>>, { loaderData, params }) }]);
  return { para: null, html: renderToStaticMarkup(createElement(Stub, { initialEntries: [caminho], hydrationData: { loaderData: { tela: loaderData } } })) };
}

const TELAS: Array<[string, unknown, string, string, Record<string, string>?]> = [
  ["início", inicio, "/", "minha_conta"],
  ["vagas", vagas, "/vagas", "vagas_abertas"],
  ["vaga", vaga, `/vagas/${ID}`, "detalhe_vaga", { vagaId: ID }],
  ["meus turnos", turnos, "/turnos", "meus_turnos"],
  ["turno", turno, `/turnos/${ID}`, "meus_turnos", { turnoId: ID }],
  ["candidaturas", candidaturas, "/candidaturas", "minhas_candidaturas"],
  ["chamadas diretas", chamadas, "/chamadas", "minhas_chamadas"],
  ["chamada", chamada, `/chamadas/${ID}`, "detalhe_chamada", { chamadaId: ID }],
  ["meu perfil", perfil, "/perfil", "meu_perfil_detalhado"],
  ["preferências", preferencias, "/preferencias", "meu_perfil_detalhado"],
  ["por que recebo vagas", porQueRecebo, "/por-que-recebo-vagas", "criterios_de_notificacao"],
  ["foto de perfil", foto, "/perfil/foto", "minhas_midias"],
  ["casas bloqueadas", bloqueados, "/bloqueados", "listar_bloqueios"],
  ["painel, as casas", painel, "/painel", "meus_estabelecimentos"],
  ["painel", painel, "/painel", "painel_estabelecimento"],
  ["vaga da casa", vagaDaCasa, `/painel/vagas/${ID}?casa=${CASA}`, "painel_estabelecimento", { vagaId: ID }],
  ["chamadas enviadas", chamadasDaCasa, `/casa/chamadas?casa=${CASA}`, "minhas_chamadas"],
  ["equipe", equipe, `/casa/equipe?casa=${CASA}`, "equipe_de_confianca"],
  ["pessoas da casa", membros, `/casa/membros?casa=${CASA}`, "membros_do_estabelecimento"],
  ["convites da casa", membros, `/casa/membros?casa=${CASA}`, "convites_do_estabelecimento"],
  ["perfil de profissional", perfilDoProfissional, `/casa/profissionais/${ID}`, "perfil_publico", { profissionalId: ID }],
  ["turnos da casa", turnosDaCasa, `/casa/turnos?casa=${CASA}`, "meus_turnos"],
  ["turno da casa", turnoDaCasa, `/casa/turnos/${ID}?casa=${CASA}`, "meus_turnos", { turnoId: ID }],
  ["profissionais bloqueados", bloqueadosDaCasa, "/casa/bloqueados", "listar_bloqueios"],
  ["suporte do turno", suporte, `/suporte/${ID}`, "meus_turnos", { turnoId: ID }],
  ["conta suspensa", suspensa, "/conta/suspensa", "situacao_da_conta"],
  ["relatório dos turnos", relatorio, "/conta/relatorio", "meus_estabelecimentos"],
  ["cadastro", cadastro, "/cadastro", "minha_conta"],
  ["vaga pública", vagaPublica, `/v/${ID}`, "vaga_publica", { vagaId: ID }],
  ["busca pela vaga", busca, `/casa/busca?casa=${CASA}&vaga=${ID}`, "painel_estabelecimento"],
  ["profissionais da casa", profissionaisDaCasa, `/casa/profissionais?casa=${CASA}`, "meus_turnos"],
  ["cadastro do profissional", cadastroProfissional, "/perfil/cadastro", "meu_perfil_profissional"],
];

const BOTAO = textos.pwa.semConexao.tentarDeNovo;
const MANDA_REPETIR = /tente[^<.]*(de novo|novamente)/i;
/** Os destinos dos links "Tentar de novo" da tela. */
const destinosDoBotao = (html: string | null) => [...(html ?? "").matchAll(new RegExp(`<a[^>]*href="([^"]*)"[^>]*>${BOTAO}</a>`, "g"))].map(([, href]) => href?.replaceAll("&amp;", "&"));

/** Para onde a tela manda quando a leitura recusada é a das casas: o painel explica cada caso. Nenhuma outra recusa muda de tela. */
const DESTINO_NA_RECUSA: Record<string, string> = { meus_estabelecimentos: "/painel", meu_estabelecimento: `/painel?casa=${CASA}` };
/** A tela desenhada, ou o texto vazio quando ela manda para o destino esperado daquela leitura. */
async function htmlNaRecusa(rota: unknown, caminho: string, params: Record<string, string>, leitura: string) {
  const { html, para } = await abrir(rota, caminho, params);
  if (html === null) expect(para, leitura).toBe(DESTINO_NA_RECUSA[leitura]);
  else expect(html.length, leitura).toBeGreaterThan(0);
  return html ?? "";
}

describe.each(TELAS)("%s", (_nome, rota, caminho, funcao, params = {}) => {
  // O endereço inteiro, com a casa, a vaga e o que mais a tela pediu: sem isso, ler de novo abriria outra coisa.
  it("falha temporária: oferece ler de novo o mesmo endereço", async () => {
    servidorQueRecusa(funcao, "falha");
    const destinos = destinosDoBotao((await abrir(rota, caminho, params)).html);
    expect(destinos.length).toBeGreaterThan(0);
    for (const destino of destinos) expect(destino).toBe(caminho);
  });

  it("401: ler de novo, ou ir para entrar", async () => {
    servidorQueRecusa(funcao, "sessao");
    const { para, html } = await abrir(rota, caminho, params);
    // A vaga pelo link é lida sem sessão: ali o 401 não é da pessoa, e repetir não muda.
    if (funcao === "vaga_publica") expect(html).not.toContain(BOTAO);
    else expect(para === "/entrar" || html?.includes(BOTAO)).toBe(true);
  });

  it.each(["suspensa", "desligado", "incompativel"] as const)("recusa que repetir não muda (%s): nem o botão nem a frase que manda repetir", async (caso) => {
    servidorQueRecusa(funcao, caso);
    const html = await htmlNaRecusa(rota, caminho, params, funcao);
    expect(html).not.toContain(BOTAO);
    expect(html).not.toMatch(MANDA_REPETIR);
  });
});

describe("chamadas enviadas pela casa: cada recusa diz o que é", () => {
  it.each([
    ["suspensa", textos.pwa.semConexao.tentarDeNovo, "conta_suspensa"],
    ["desligado", textos.pwa.semConexao.tentarDeNovo, "recurso_desligado"],
  ] as const)("%s", async (caso, botao, estado) => {
    servidorQueRecusa("minhas_chamadas", caso);
    const { html } = await abrir(chamadasDaCasa, `/casa/chamadas?casa=${CASA}`, {});
    const frases = (await import("../app/textos/contratante-chamadas")).contratanteChamadas.erros;
    expect(html).toContain(frases[estado]);
    expect(html).not.toContain(frases.carregar);
    expect(html).not.toContain(botao);
  });

  it("perfil que não é de contratante", async () => {
    servidorQueRecusa("minhas_chamadas", "incompativel");
    const { html } = await abrir(chamadasDaCasa, `/casa/chamadas?casa=${CASA}`, {});
    expect(html).toContain(textos.contratante.painel.perfilProfissional);
  });
});

describe("casas e profissionais bloqueados: sessão que o servidor não aceita leva para entrar", () => {
  it.each([
    ["casas bloqueadas", bloqueados, "/bloqueados"],
    ["profissionais bloqueados", bloqueadosDaCasa, "/casa/bloqueados"],
  ])("%s", async (_nome, rota, caminho) => {
    servidorQueRecusa("listar_bloqueios", "sessao");
    expect((await abrir(rota, caminho, {})).para).toBe("/entrar");
  });
});

// Com mais de uma leitura na tela, a recusa de uma não tira o botão da que só falhou por agora.
describe("recusa e falha passageira no mesmo pedido: dá para tentar de novo", () => {
  const casos: Array<[string, unknown, string, string, string]> = [
    ["pessoas da casa", membros, `/casa/membros?casa=${CASA}`, "membros_do_estabelecimento", "convites_do_estabelecimento"],
    ["casas bloqueadas", bloqueados, "/bloqueados", "listar_bloqueios", "configuracao_do_app"],
    ["foto de perfil", foto, "/perfil/foto", "minhas_midias", "meu_perfil_detalhado"],
  ];
  describe.each(casos)("%s", (_nome, rota, caminho, principal, secundaria) => {
    it.each(["falha", "rede"] as const)("principal fora do ar (%s), secundária recusada", async (passageira) => {
      servidorComFalhas({ [principal]: passageira, [secundaria]: "desligado" });
      expect((await abrir(rota, caminho, {})).html).toContain(BOTAO);
    });
  });

  it.each(["falha", "rede"] as const)("pessoas da casa: a lista recusada e os convites fora do ar (%s) deixam ler os convites de novo", async (passageira) => {
    servidorComFalhas({ membros_do_estabelecimento: "incompativel", convites_do_estabelecimento: passageira });
    expect((await abrir(membros, `/casa/membros?casa=${CASA}`, {})).html).toContain(BOTAO);
  });
});

// Cada leitura de cada tela recusada, uma de cada vez, inclusive as que vêm depois da principal.
describe.each([
  ...TELAS,
  ["publicar vaga", publicarVaga, `/painel/publicar?casa=${CASA}`, "meus_estabelecimentos"],
  ["cadastro da casa", cadastroDaCasa, "/casa/cadastro", "meus_estabelecimentos"],
] as typeof TELAS)("%s, leitura por leitura", (_nome, rota, caminho, _principal, params = {}) => {
  it("recusada sem falha passageira: nem o botão nem a frase que manda repetir", async () => {
    const lidas = new Set<string>();
    const gravar = (falhas: Record<string, keyof typeof CASO>) => {
      servidorComFalhas(falhas);
      const servidor = globalThis.fetch;
      vi.stubGlobal("fetch", (entrada: Request | string | URL) => {
        lidas.add(new URL(entrada instanceof Request ? entrada.url : String(entrada)).pathname.replace("/rest/v1/rpc/", "").replace("/rest/v1/", ""));
        return servidor(entrada as Request);
      });
    };
    gravar({});
    await abrir(rota, caminho, params);
    expect(lidas.size).toBeGreaterThan(0);
    for (const leitura of [...lidas]) {
      for (const caso of ["suspensa", "desligado", "incompativel"] as const) {
        gravar({ [leitura]: caso });
        const html = await htmlNaRecusa(rota, caminho, params, leitura);
        expect(html, `${leitura} ${caso}`).not.toContain(BOTAO);
        expect(html, `${leitura} ${caso}`).not.toMatch(MANDA_REPETIR);
      }
    }
  });
});

// As chamadas são duas consultas à mesma função (as abertas e a lista), lidas depois do painel.
describe.each([
  ["painel", painel, "/painel", {}],
  ["vaga da casa", vagaDaCasa, `/painel/vagas/${ID}?casa=${CASA}`, { vagaId: ID }],
] as const)("%s bom, chamadas sem leitura", (_nome, rota, caminho, params) => {
  function chamadasQueFalham(abertas: keyof typeof CASO, lista: keyof typeof CASO) {
    servidorComFalhas({});
    const servidor = globalThis.fetch;
    vi.stubGlobal("fetch", async (entrada: Request | string | URL) => {
      const endereco = new URL(entrada instanceof Request ? entrada.url : String(entrada));
      if (!endereco.pathname.endsWith("/minhas_chamadas")) return servidor(entrada as Request);
      const caso = endereco.searchParams.get("estado") === "aberta" ? abertas : lista;
      return Response.json(CASO[caso][1], { status: CASO[caso][0] });
    });
  }
  const NAO_CONFERIDAS = "Não deu para conferir as chamadas.";

  it.each([["falha", "falha"], ["suspensa", "falha"], ["falha", "suspensa"], ["incompativel", "falha"]] as const)("abertas %s e lista %s: dá para tentar de novo", async (abertas, lista) => {
    chamadasQueFalham(abertas, lista);
    const { html } = await abrir(rota, caminho, params);
    expect(html).toContain(NAO_CONFERIDAS);
    expect(destinosDoBotao(html)).toContain(caminho);
  });

  it.each(["suspensa", "incompativel"] as const)("as duas recusadas (%s): diz que não conferiu, sem o botão e sem oferecer chamar", async (caso) => {
    chamadasQueFalham(caso, caso);
    const { html } = await abrir(rota, caminho, params);
    expect(html).toContain(NAO_CONFERIDAS);
    expect(html).not.toContain(BOTAO);
    expect(html).not.toMatch(MANDA_REPETIR);
    expect(html).not.toContain("/casa/busca?casa=" + CASA + "&amp;vaga=");
  });
});

// "Tentar de novo" carrega o documento outra vez: o middleware confere a sessão, e quem decide é ele.
describe("leitura que responde 401 com a sessão aceita", () => {
  const b64 = (o: unknown) => btoa(JSON.stringify(o)).replace(/\+/g, "-").replace(/\//g, "_").replace(/=+$/, "");
  const jwt = `${b64({ alg: "x" })}.${b64({ sub: "u1", email: "pessoa@exemplo.com.br", exp: Math.floor(Date.now() / 1000) + 3600 })}.x`;
  const COOKIES = `__Host-frila-acesso=${jwt}; __Host-frila-renovacao=r`;

  function servidor(sessaoBoa: boolean, falhas: Record<string, keyof typeof CASO> = {}) {
    servidorComFalhas(falhas);
    const rest = globalThis.fetch;
    vi.stubGlobal("fetch", async (entrada: Request | string | URL, inicio?: RequestInit) => {
      const endereco = new URL(entrada instanceof Request ? entrada.url : String(entrada));
      if (endereco.pathname === "/auth/v1/user") return sessaoBoa ? Response.json({ id: "u1", email: "pessoa@exemplo.com.br", app_metadata: {} }) : Response.json({ code: 401, error_code: "bad_jwt" }, { status: 401 });
      if (endereco.pathname === "/auth/v1/token") return Response.json({ code: 400, error_code: "refresh_token_not_found" }, { status: 400 });
      return rest(entrada as Request, inicio);
    });
  }

  /** O pedido do documento inteiro, como o do link: passa pelo middleware e pelo carregamento da rota. */
  async function carregar(rota: unknown, caminho: string, params: Record<string, string>, cookies: string) {
    const context = new RouterContextProvider();
    const request = new Request(`https://frilabr.com/app${caminho}`, { headers: cookies ? { Cookie: cookies } : {} });
    let html: string | null = null;
    const resposta = (await middlewareDeSessao({ request, context, params, url: new URL(request.url) } as never, async () => {
      const { loader, default: Tela } = rota as Rota;
      try {
        const loaderData = await loader({ request, context, params, url: new URL(request.url) } as never);
        const Stub = createRoutesStub([{ id: "tela", path: "*", Component: () => createElement(Tela as ComponentType<Record<string, unknown>>, { loaderData, params }) }]);
        html = renderToStaticMarkup(createElement(Stub, { initialEntries: [caminho], hydrationData: { loaderData: { tela: loaderData } } }));
        return new Response("tela");
      } catch (lancado) {
        if (lancado instanceof Response) return lancado;
        throw lancado;
      }
    })) as Response;
    return { para: resposta.headers.get("Location"), cookies: resposta.headers.getSetCookie().join(), html: html as string | null };
  }

  it.each([
    ["chamadas diretas", chamadas, "/chamadas", {}, "minhas_chamadas"],
    ["chamada", chamada, `/chamadas/${ID}`, { chamadaId: ID }, "detalhe_chamada"],
    ["chamadas enviadas", chamadasDaCasa, `/casa/chamadas?casa=${CASA}`, {}, "minhas_chamadas"],
    ["meus turnos", turnos, "/turnos", {}, "meus_turnos"],
  ] as const)("%s: mostra o botão; o toque vai a entrar se a sessão acabou, sem laço, e mostra a tela se ela vale", async (_nome, rota, caminho, params, leitura) => {
    servidor(true, { [leitura]: "sessao" });
    const primeira = await carregar(rota, caminho, params, COOKIES);
    expect(primeira.para).toBeNull();
    expect(primeira.cookies).not.toContain("Max-Age=0");
    expect(primeira.html).toContain(`href="${caminho.replaceAll("&", "&amp;")}"`);
    expect(primeira.html).toContain(BOTAO);

    // O toque, com a sessão que o Auth já não aceita nem renova.
    servidor(false, { [leitura]: "sessao" });
    const acabou = await carregar(rota, caminho, params, COOKIES);
    expect(acabou.para).toBe("/entrar");
    expect(acabou.cookies).toContain("Max-Age=0");
    // Sem os cookies, a entrada fica onde está.
    expect((await carregar(entrar, "/entrar", {}, "")).para).toBeNull();

    // O toque, com a sessão boa e a leitura de volta.
    servidor(true);
    const boa = await carregar(rota, caminho, params, COOKIES);
    expect(boa.para).toBeNull();
    expect(boa.html).not.toContain(BOTAO);
  });
});

// O cancelar só é lido num turno que ainda não começou: sem um, a volta das telas não chega à configuração.
describe("turno da casa que ainda se cancela, com a configuração recusada", () => {
  const caminho = `/casa/turnos/${ID}?casa=${CASA}`;
  const turno = { id: ID, posicao_id: ID, estado: "confirmada", verificacao: "pendente", valor_acordado_centavos: 15000, pode_avaliar: false, a_caminho_em: null, checkin_em: null, checkout_em: null, contraparte: { id: ID, nome: "Pessoa Sintética" }, vaga: vagaDoPainel };
  beforeEach(() => void (DADOS.meus_turnos = [turno]));
  afterEach(() => void (DADOS.meus_turnos = []));

  it.each(["suspensa", "desligado", "incompativel"] as const)("%s: diz que não conferiu, sem o botão de repetir", async (caso) => {
    servidorQueRecusa("configuracao_do_app", caso);
    const { html } = await abrir(turnoDaCasa, caminho, { turnoId: ID });
    expect(html).toContain(falhaAoLer.cancelarTurno);
    expect(html).not.toContain(BOTAO);
  });

  it.each(["falha", "rede"] as const)("%s: oferece ler de novo", async (caso) => {
    servidorComFalhas({ configuracao_do_app: caso });
    const { html } = await abrir(turnoDaCasa, caminho, { turnoId: ID });
    expect(html).toContain(falhaAoLer.cancelarTurno);
    expect(html).toContain(BOTAO);
  });
});

// Recusa por outro motivo não é sair da casa: só o 403 sem `details` quer dizer isso (contrato).
describe("a frase diz o que foi recusado", () => {
  const LEITURAS: Array<[string, unknown, string, string, Record<string, string>?]> = [
    ["painel", painel, "/painel", "painel_estabelecimento"],
    ["vaga da casa", vagaDaCasa, `/painel/vagas/${ID}?casa=${CASA}`, "painel_estabelecimento", { vagaId: ID }],
    ["turnos da casa", turnosDaCasa, `/casa/turnos?casa=${CASA}`, "meus_turnos"],
    ["turno da casa", turnoDaCasa, `/casa/turnos/${ID}?casa=${CASA}`, "meus_turnos", { turnoId: ID }],
  ];
  const SAIU = /faz(?:em)? (?:mais )?parte/;

  describe.each(LEITURAS)("%s", (_nome, rota, caminho, leitura, params = {}) => {
    it("conta suspensa: diz que está suspensa, e não que saiu da casa", async () => {
      servidorQueRecusa(leitura, "suspensa");
      const { html } = await abrir(rota, caminho, params);
      expect(html).toContain("suspensa");
      expect(html).not.toMatch(SAIU);
    });

    it("recurso desligado: não diz que saiu da casa", async () => {
      servidorQueRecusa(leitura, "desligado");
      expect((await abrir(rota, caminho, params)).html).not.toMatch(SAIU);
    });

    it("sem motivo na recusa: é de quem não faz parte da casa", async () => {
      servidorQueRecusa(leitura, "semDetalhe");
      expect((await abrir(rota, caminho, params)).html).toMatch(SAIU);
    });
  });

  it.each([["casas bloqueadas", bloqueados, "/bloqueados"], ["profissionais bloqueados", bloqueadosDaCasa, "/casa/bloqueados"]] as const)("%s: a lista que não carregou não fala em envio", async (_nome, rota, caminho) => {
    servidorQueRecusa("listar_bloqueios", "falha");
    const { html } = await abrir(rota, caminho, {});
    expect(html).toContain(falhaAoLer.bloqueios);
    expect(html).not.toContain("para enviar");
    expect(html).toContain(BOTAO);
  });
});
