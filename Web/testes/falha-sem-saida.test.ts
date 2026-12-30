/**
 * "Tentar de novo" só aparece quando ler de novo pode dar certo. Cada tela passa pelo próprio carregamento, com o cliente
 * da API de verdade; só o servidor é de mentira e recusa a leitura principal dela. Dados sintéticos.
 */
import { createElement, type ComponentType } from "react";
import { renderToStaticMarkup } from "react-dom/server";
import { createRoutesStub, RouterContextProvider } from "react-router";
import { afterEach, describe, expect, it, vi } from "vitest";

import { contextoDaSessao } from "../app/contexto";
import * as suspensa from "../app/rotas/conta/suspensa";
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
import { textos } from "../app/textos/pt-BR";

vi.mock("cloudflare:workers", () => ({
  env: { SUPABASE_URL: "https://servidor.test", SUPABASE_CHAVE_PUBLICAVEL: "sb_publishable_sintetica", WEB_LIGADA: "1", PROFISSIONAIS_DA_CASA: "ligado", CANCELAR_CONVITE: "ligado", FOTO_ENVIAR: "ligado" },
}));

const CASA = "0a1b2c3d-0000-4000-8000-000000000001";
const ID = "0a1b2c3d-0000-4000-8000-0000000000b1";
const CASO = {
  suspensa: [403, { code: "sem_permissao", details: "conta_suspensa" }],
  desligado: [403, { code: "sem_permissao", details: "recurso_desligado" }],
  incompativel: [422, { code: "perfil_incompativel" }],
  falha: [500, { message: "falha sintetica" }],
  sessao: [401, { code: "nao_autenticado" }],
} as const;
const casa = { id: CASA, nome: "Bar Sintético", tipo: "food_service", endereco: "Rua 1", regiao_administrativa: "Plano Piloto", ponto: { latitude: -15.8, longitude: -48 }, papel: "administrador" };
/** O que as leituras que não são a principal respondem. */
const DADOS: Record<string, unknown> = {
  minha_conta: { nome: "Pessoa Sintética", perfil: "profissional", termos_versao: "2099-01-01" },
  configuracao_do_app: { recursos: { chamada_direta: true, busca_profissionais: true, perfil_profissional: true, foto_de_perfil: true } },
  meus_estabelecimentos: [casa],
  meu_estabelecimento: casa,
  membros_do_estabelecimento: [],
  convites_do_estabelecimento: [],
  meu_perfil_detalhado: { funcoes: [], regioes: [], atende_todo_df: true, reputacao: {}, preferencia_chamadas: {} },
  minhas_midias: [],
  painel_estabelecimento: { estabelecimento_id: CASA, checkins_pendentes: [], vagas: [] },
  minhas_chamadas: { itens: [], proximo_cursor: null },
  funcao: [],
  regiao_administrativa: [],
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
  ["cadastro", cadastro, "/cadastro", "minha_conta"],
  ["vaga pública", vagaPublica, `/v/${ID}`, "vaga_publica", { vagaId: ID }],
];

const BOTAO = textos.pwa.semConexao.tentarDeNovo;
const MANDA_REPETIR = /tente[^<.]*(de novo|novamente)/i;

describe.each(TELAS)("%s", (_nome, rota, caminho, funcao, params = {}) => {
  it("falha temporária: oferece ler de novo", async () => {
    servidorQueRecusa(funcao, "falha");
    expect((await abrir(rota, caminho, params)).html).toContain(BOTAO);
  });

  it.each(["suspensa", "desligado", "incompativel"] as const)("recusa que repetir não muda (%s): nem o botão nem a frase que manda repetir", async (caso) => {
    servidorQueRecusa(funcao, caso);
    const html = (await abrir(rota, caminho, params)).html ?? "";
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
