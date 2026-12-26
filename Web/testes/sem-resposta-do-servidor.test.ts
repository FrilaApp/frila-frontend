/**
 * Só nega o que tem código de recusa. Quando o servidor não responde (prazo, conexão, 502, 504), o pedido saiu e pode ter
 * sido gravado: a resposta de cada envio vai marcada `duvida`. Recusa com código e envio que nem saiu não vão. Dados sintéticos.
 */
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";

import { action as chamadasDaCasa } from "../app/rotas/contratante/chamadas";
import { action as denunciarPelaCasa } from "../app/rotas/contratante/moderacao/denunciar";
import { action as desbloquearPelaCasa } from "../app/rotas/contratante/moderacao/bloqueados";
import { action as equipe } from "../app/rotas/contratante/equipe";
import { action as membros } from "../app/rotas/contratante/membros";
import { action as publicarEscala } from "../app/rotas/contratante/publicar-escala";
import { action as publicarVaga } from "../app/rotas/contratante/publicar-vaga";
import { action as turnoDaCasa } from "../app/rotas/contratante/turno/detalhe";
import { action as vagaDaCasa } from "../app/rotas/contratante/vaga";
import { action as chamada } from "../app/rotas/profissional/chamada";
import { action as denunciarPeloProfissional } from "../app/rotas/profissional/denunciar";
import { action as foto } from "../app/rotas/profissional/foto-de-perfil";
import { action as porQueRecebo } from "../app/rotas/profissional/por-que-recebo-vagas";
import { action as turno } from "../app/rotas/profissional/turno";
import { action as vaga } from "../app/rotas/profissional/vaga";
import { argumentos, CASA, CHAVE, GARCOM, ok, recusa } from "./contratante-apoio";

const api = vi.hoisted(() => ({ GET: vi.fn(), POST: vi.fn() }));
vi.mock("../app/servidor/deste-ambiente", () => ({
  apiDoUsuario: () => api,
  valorParaCompararLigado: () => false,
  pararDeProcurarLigado: () => true,
  avisoDoBloqueioLigado: () => true,
  fotoEnviarLigado: () => true,
  fotoDesteAmbiente: () => ({ api }),
}));
vi.mock("../app/servidor/eventos", () => ({ registrarEvento: () => {} }));

const ID = "b027f000-0000-4000-8000-0000000000e1";
const cadastro = { id: CASA, nome: "Bar Sintético", tipo: "food_service", endereco: "Rua Sintética, 1", regiao_administrativa: "Plano Piloto", ponto: { latitude: -15.7942, longitude: -47.8822 }, papel: "administrador" };

const quando = { dia: "2026-11-23", inicio: "18:00", fim: "23:00" };
const termos = { funcao_id: GARCOM, ...quando, valor: "150", posicoes: "1", modo: "urgencia", responsavel_local: "Pessoa Sintética" };
const escala = {
  casa: CASA,
  chave: CHAVE,
  itens: "1",
  nome: "Festa Sintética",
  data: quando.dia,
  intencao: "publicar",
  ...Object.fromEntries(Object.entries(termos).map(([campo, valor]) => [`vagas.0.${campo}`, valor])),
};

type Acao = (args: never) => Promise<unknown>;
/** `nome`, a ação, o que o formulário leva e, quando há, o que vem do endereço. */
type Envio = [string, Acao, Record<string, string>, Record<string, string>?];

const daVaga = { casa: CASA, chave: CHAVE };
const ENVIOS: Envio[] = [
  ["candidatar", vaga as Acao, { intencao: "candidatar" }, { vagaId: ID }],
  ["retirar candidatura", vaga as Acao, { intencao: "retirar", candidatura_id: ID }, { vagaId: ID }],
  ["aceitar chamada", chamada as Acao, { resposta: "aceitar" }, { chamadaId: ID }],
  ["recusar chamada", chamada as Acao, { resposta: "recusar" }, { chamadaId: ID }],
  ["avisar que está a caminho", turno as Acao, { intencao: "a_caminho", turno_id: ID }],
  ["marcar chegada", turno as Acao, { intencao: "chegar", turno_id: ID, sem_localizacao: "sim" }],
  ["validar o código", turno as Acao, { intencao: "validar", turno_id: ID, codigo: "123456" }],
  ["encerrar", turno as Acao, { intencao: "encerrar", turno_id: ID, sem_localizacao: "sim" }],
  ["desistir", turno as Acao, { intencao: "desistir", posicao_id: ID, motivo: "Motivo sintético" }],
  ["avaliar a casa", turno as Acao, { intencao: "avaliar", turno_id: ID, resposta: "sim" }],
  ["avaliar o profissional", turnoDaCasa as Acao, { intencao: "avaliar", turno_id: ID, resposta: "sim" }],
  ["cancelar o turno", turnoDaCasa as Acao, { intencao: "cancelar", turno_id: ID, posicao_id: ID, motivo: "Motivo sintético" }],
  ["reabrir por atraso", turnoDaCasa as Acao, { intencao: "reabrir", turno_id: ID, posicao_id: ID }],
  ["confirmar a presença", turnoDaCasa as Acao, { intencao: "confirmar", turno_id: ID }],
  ["cancelar a vaga", vagaDaCasa as Acao, { ...daVaga, intencao: "cancelar", motivo: "Motivo sintético" }, { vagaId: ID }],
  ["parar de procurar", vagaDaCasa as Acao, { ...daVaga, intencao: "parar" }, { vagaId: ID }],
  ["abrir a chamada a todos", vagaDaCasa as Acao, { ...daVaga, intencao: "publicar" }, { vagaId: ID }],
  ["repetir a vaga", vagaDaCasa as Acao, { ...daVaga, intencao: "repetir", ...quando }, { vagaId: ID }],
  ["publicar os lugares restantes", vagaDaCasa as Acao, { ...daVaga, intencao: "restantes" }, { vagaId: ID }],
  ["escolher candidato", vagaDaCasa as Acao, { ...daVaga, intencao: "escolher", candidatura_id: ID }, { vagaId: ID }],
  ["cancelar chamada", chamadasDaCasa as Acao, { casa: CASA, intencao: "cancelar", chamada_id: ID }],
  ["publicar da chamada", chamadasDaCasa as Acao, { casa: CASA, intencao: "publicar", vaga_id: ID, chave: CHAVE }],
  ["publicar vaga", publicarVaga as Acao, { casa: CASA, chave: CHAVE, ...termos }],
  ["publicar escala", publicarEscala as Acao, escala],
  ["denunciar um estabelecimento", denunciarPeloProfissional as Acao, { alvo: ID, chave: CHAVE, motivo: "outro", relato: "Relato sintético" }],
  ["denunciar um profissional", denunciarPelaCasa as Acao, { alvo: ID, chave: CHAVE, motivo: "outro", relato: "Relato sintético" }],
  ["bloquear", denunciarPeloProfissional as Acao, { alvo: ID, chave: CHAVE, intencao: "bloquear" }],
  ["desbloquear", desbloquearPelaCasa as Acao, { alvo: ID }],
  ["pôr na equipe", equipe as Acao, { casa: CASA, intencao: "incluir", profissional_id: ID }],
  ["tirar da equipe", equipe as Acao, { casa: CASA, intencao: "remover", profissional_id: ID }],
  ["convidar", membros as Acao, { casa: CASA, intencao: "convidar", email: "pessoa@exemplo.invalid", papel: "operador" }],
  ["remover uma pessoa da casa", membros as Acao, { casa: CASA, intencao: "remover", confirmado: "sim", membro_id: ID }],
  ["transferir a administração", membros as Acao, { casa: CASA, intencao: "transferir", confirmado: "sim", membro_id: ID }],
  ["sair da equipe", porQueRecebo as Acao, { intencao: "sair", estabelecimento_id: ID }],
  ["pedir revisão do despacho", porQueRecebo as Acao, { relato: "Relato sintético do pedido" }],
  ["remover a foto", foto as Acao, { intencao: "remover" }],
];

const SEM_RESPOSTA: [string, () => Promise<unknown>][] = [
  ["prazo estourado", () => Promise.reject(new DOMException("prazo", "TimeoutError"))],
  ["conexão que caiu", () => Promise.reject(new TypeError("fetch failed"))],
  ["500 sem código", () => Promise.resolve({ error: {}, response: new Response(null, { status: 500 }) })],
  ["502 sem código", () => Promise.resolve({ error: "Bad Gateway", response: new Response(null, { status: 502 }) })],
  ["504 sem código", () => Promise.resolve({ error: "", response: new Response(null, { status: 504 }) })],
];

/** A resposta da ação: o objeto, ou o que veio dentro de `data()`. */
async function enviar([, acao, formulario, params = {}]: Envio): Promise<Record<string, unknown>> {
  const pedido = argumentos("/tela", formulario) as Record<string, unknown>;
  const resposta = (await acao({ ...pedido, params } as never)) as { data?: Record<string, unknown>; init?: unknown };
  return "init" in resposta && resposta.data ? resposta.data : (resposta as Record<string, unknown>);
}

beforeEach(() => {
  vi.useFakeTimers({ toFake: ["Date"] });
  vi.setSystemTime(new Date("2026-11-20T12:00:00.000Z"));
  api.GET.mockReset();
  api.POST.mockReset();
  const leituras: Record<string, unknown> = { "/rpc/meu_estabelecimento": ok(cadastro), "/rpc/minhas_midias": ok([{ id: ID, tipo: "foto_perfil", estado: "publicada" }]) };
  api.GET.mockImplementation(async (caminho: string) => leituras[caminho] ?? recusa(500));
});
afterEach(() => {
  vi.useRealTimers();
});

describe.each(ENVIOS)("%s", (...envio) => {
  it.each(SEM_RESPOSTA)("com %s, não nega: fica em dúvida", async (_, falha) => {
    api.POST.mockImplementation(falha);
    expect(await enviar(envio as Envio)).toMatchObject({ duvida: true });
    expect(api.POST).toHaveBeenCalled();
  });

  it("com recusa que tem código, não há dúvida", async () => {
    api.POST.mockResolvedValue(recusa(403, "sem_permissao", "conta_suspensa"));
    const resposta = await enviar(envio as Envio);
    expect(api.POST).toHaveBeenCalled();
    expect(resposta.duvida).toBeUndefined();
  });
});

/** Envio torto, que não chega ao servidor: não há o que conferir. */
const NEM_SAIU: Envio[] = [
  ["resposta que não é aceitar nem recusar", chamada as Acao, { resposta: "talvez" }, { chamadaId: ID }],
  ["avaliação sem sim nem não, do profissional", turno as Acao, { intencao: "avaliar", turno_id: ID }],
  ["avaliação sem sim nem não, da casa", turnoDaCasa as Acao, { intencao: "avaliar", turno_id: ID }],
  ["intenção que o turno não tem", turnoDaCasa as Acao, { intencao: "outra", turno_id: ID }],
  ["intenção que as chamadas não têm", chamadasDaCasa as Acao, { casa: CASA, intencao: "outra" }],
  ["intenção que a equipe não tem", equipe as Acao, { casa: CASA, intencao: "outra" }],
  ["intenção que os membros não têm", membros as Acao, { casa: CASA, intencao: "outra" }],
  ["remoção sem confirmar", membros as Acao, { casa: CASA, intencao: "remover", membro_id: ID }],
];

it.each(NEM_SAIU)("%s: nada sai e não há dúvida", async (...envio) => {
  const resposta = await enviar(envio as Envio);
  expect(api.POST).not.toHaveBeenCalled();
  expect(resposta.duvida).toBeUndefined();
});

it("denúncia que foi, com o bloqueio sem resposta: o protocolo fica e a tela não põe a denúncia em dúvida", async () => {
  api.POST.mockImplementation(async (caminho: string) => {
    if (caminho === "/rpc/denunciar") return ok({ ocorrencia_id: "0a1b2c3d-0000-4000-8000-000000000000", prazo_resposta_ate: null });
    throw new TypeError("fetch failed");
  });
  const resposta = await enviar(["", denunciarPeloProfissional as Acao, { alvo: ID, chave: CHAVE, motivo: "outro", relato: "Relato sintético", bloquear: "sim" }]);
  expect(resposta).toMatchObject({ protocolo: "0A1B2C3D", bloqueioPendente: true });
  expect(resposta.duvida).toBeUndefined();
});
