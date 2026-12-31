/**
 * Quem confirmou a presença (`checkin_confirmado_por`, contrato 0.2.163). Com a Equipe Frila, cada tela do turno e do
 * histórico diz que foi ela; sem o campo, com outro valor ou com a casa, a frase de antes, sem dizer quem. Dados sintéticos.
 */
import { createElement, type ComponentType } from "react";
import { renderToStaticMarkup } from "react-dom/server";
import { createRoutesStub, RouterContextProvider } from "react-router";
import { afterEach, describe, expect, it, vi } from "vitest";

import { contextoDaSessao } from "../app/contexto";
import * as turnoDaCasa from "../app/rotas/contratante/turno/detalhe";
import * as turnosDaCasa from "../app/rotas/contratante/turno/lista";
import * as vagaDaCasa from "../app/rotas/contratante/vaga";
import * as turno from "../app/rotas/profissional/turno";
import * as turnos from "../app/rotas/profissional/turnos";
import { ENDERECO_QUE_NAO_APARECE } from "../app/servidor/removido";
import { profissionalTurno } from "../app/textos/profissional-turno";

vi.mock("cloudflare:workers", () => ({
  env: { SUPABASE_URL: "https://servidor.test", SUPABASE_CHAVE_PUBLICAVEL: "sb_publishable_sintetica", WEB_LIGADA: "1" },
  waitUntil: () => undefined,
}));

const CASA = "0a1b2c3d-0000-4000-8000-000000000001";
const ID = "0a1b2c3d-0000-4000-8000-0000000000b1";
const casa = { id: CASA, nome: "Bar Sintético", tipo: "food_service", endereco: "Rua 1", regiao_administrativa: "Plano Piloto", ponto: { latitude: -15.8, longitude: -48 }, papel: "administrador" };
const instante = (horas: number) => new Date(Date.now() + horas * 3_600_000).toISOString();
const PELA_EQUIPE = "Presença confirmada pela equipe do Frila.";

function servidor(mudancas: Record<string, unknown>) {
  const vaga = { id: ID, funcao: "Garçom", local: "Rua 1", regiao_administrativa: "Plano Piloto", inicio_em: instante(-1), fim_em: instante(4), valor_centavos: 15000, origem: "urgencia" };
  const meu = { id: ID, posicao_id: "p", valor_acordado_centavos: 15000, estado: "confirmada", pode_avaliar: false, a_caminho_em: null, checkin_em: instante(-1), checkout_em: null, verificacao: "verificado", vaga, contraparte: { id: CASA, nome: "Pessoa Sintética" }, ...mudancas };
  const posicao = { id: ID, estado: "confirmada", profissional: { id: "u2", nome: "Pessoa Sintética", tipo: "profissional", reputacao: {} }, turno_id: ID, verificacao: meu.verificacao, em_atraso: false, a_caminho_em: null, ...("checkin_confirmado_por" in mudancas ? { checkin_confirmado_por: mudancas.checkin_confirmado_por } : {}) };
  const dados: Record<string, unknown> = {
    configuracao_do_app: { recursos: {} },
    meus_estabelecimentos: [casa],
    meu_estabelecimento: casa,
    meus_turnos: [meu],
    painel_estabelecimento: { estabelecimento_id: CASA, checkins_pendentes: [], vagas: [{ vaga, modo: "urgencia", estado: "preenchida", oculta: false, alerta_vaga_vazia: false, candidatos_pendentes: 0, posicoes: [posicao] }] },
    minhas_chamadas: { itens: [], proximo_cursor: null },
  };
  vi.stubGlobal("fetch", async (entrada: Request | string | URL) => {
    const nome = new URL(entrada instanceof Request ? entrada.url : String(entrada)).pathname.replace("/rest/v1/rpc/", "").replace("/rest/v1/", "");
    return nome in dados ? Response.json(dados[nome]) : Response.json({ code: "PGRST202" }, { status: 404 });
  });
}
afterEach(() => vi.unstubAllGlobals());

async function abrir(rota: unknown, caminho: string, params: Record<string, string>) {
  const { loader, default: Tela } = rota as { loader: (args: never) => Promise<unknown>; default: unknown };
  const context = new RouterContextProvider();
  context.set(contextoDaSessao, { acesso: "a.b.c", usuarioId: "u1", email: "pessoa@exemplo.com.br", visitante: null });
  const request = new Request(`https://frilabr.com/app${caminho}`);
  const loaderData = await loader({ request, context, params, url: new URL(request.url) } as never);
  const Stub = createRoutesStub([{ id: "tela", path: "*", Component: () => createElement(Tela as ComponentType<Record<string, unknown>>, { loaderData, params }) }]);
  return renderToStaticMarkup(createElement(Stub, { initialEntries: [caminho], hydrationData: { loaderData: { tela: loaderData } } })).replace(/<[^>]+>/g, "\n");
}

/** Cada tela, com a frase neutra que ela já dizia de uma presença confirmada. */
const TELAS: Array<[string, unknown, string, Record<string, string>, string]> = [
  ["turno do profissional", turno, `/turnos/${ID}`, { turnoId: ID }, "Presença confirmada."],
  ["histórico do profissional", turnos, "/turnos", {}, "Presença registrada."],
  ["turno da casa", turnoDaCasa, `/casa/turnos/${ID}?casa=${CASA}`, { turnoId: ID }, "Presença verificada."],
  ["histórico da casa", turnosDaCasa, `/casa/turnos?casa=${CASA}`, {}, "Presença verificada."],
  ["vaga no painel da casa", vagaDaCasa, `/painel/vagas/${ID}?casa=${CASA}`, { vagaId: ID }, "Presença confirmada"],
];

describe.each(TELAS)("%s", (_nome, rota, caminho, params, neutra) => {
  it("confirmada pela Equipe Frila: diz que foi ela, uma vez, e não dá a entender que foi a casa", async () => {
    servidor({ checkin_confirmado_por: "equipe_frila" });
    const pagina = await abrir(rota, caminho, params);
    expect(pagina.split("\n").filter((linha) => linha.includes("equipe do Frila"))).toHaveLength(1);
    expect(pagina).toContain(PELA_EQUIPE.slice(0, -1));
    // A frase neutra não sobra ao lado (no painel ela é o começo da outra).
    expect(pagina.replaceAll(PELA_EQUIPE.slice(0, -1), "")).not.toContain(neutra);
    expect(pagina).not.toMatch(/casa (já )?confirmou|pela casa/i);
  });

  it.each<[string, Record<string, unknown>]>([
    ["a casa", { checkin_confirmado_por: "estabelecimento" }],
    ["sem o campo", {}],
    ["nulo", { checkin_confirmado_por: null }],
    ["valor que a web não conhece", { checkin_confirmado_por: "outro_valor" }],
  ])("%s: a frase neutra, sem dizer quem", async (_caso, mudancas) => {
    servidor(mudancas);
    const pagina = await abrir(rota, caminho, params);
    expect(pagina).toContain(neutra);
    expect(pagina).not.toContain("equipe do Frila");
    expect(pagina).not.toContain("outro_valor");
  });
});

describe("depois da saída registrada", () => {
  it.each(TELAS.slice(0, 4))("%s: continua dizendo que foi a equipe", async (_nome, rota, caminho, params) => {
    servidor({ checkin_confirmado_por: "equipe_frila", estado: "cumprida", checkout_em: instante(0) });
    expect(await abrir(rota, caminho, params)).toContain(PELA_EQUIPE.slice(0, -1));
  });
});

describe("turno do profissional confirmado pela equipe, com e sem endereço à vista", () => {
  const vaga = (local: string) => ({ id: ID, funcao: "Garçom", local, regiao_administrativa: "Plano Piloto", inicio_em: instante(-1), fim_em: instante(4), valor_centavos: 15000, origem: "urgencia" });
  it.each([["com endereço", "Rua 1", true], ["sem endereço", ENDERECO_QUE_NAO_APARECE, false]])("%s: diz que foi a equipe, e a frase sobre localização segue o endereço", async (_caso, local, avisaDaLocalizacao) => {
    servidor({ checkin_confirmado_por: "equipe_frila", vaga: vaga(local) });
    const pagina = await abrir(turno, `/turnos/${ID}`, { turnoId: ID });
    expect(pagina.split("\n").filter((linha) => linha.includes("equipe do Frila"))).toHaveLength(1);
    expect(pagina.includes(profissionalTurno.sobreALocalizacao)).toBe(avisaDaLocalizacao);
  });
});
