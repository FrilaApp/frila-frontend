/**
 * Só nega o que tem recusa comprovada: um código que a própria operação devolve, abaixo de 500. O resto (prazo, conexão,
 * 5xx mesmo com código, código desconhecido, corpo de intermediário, sucesso sem corpo) pode ter sido gravado: a resposta
 * de cada envio vai marcada `duvida`. Envio que nem saiu não vai. Dados sintéticos.
 */
import { readFileSync } from "node:fs";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";

import { action as busca } from "../app/rotas/contratante/busca";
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
import { argumentos, CASA, CHAVE, GARCOM, ok, recusa, semResposta } from "./contratante-apoio";

const api = vi.hoisted(() => ({ GET: vi.fn(), POST: vi.fn() }));
const ambiente = vi.hoisted(() => ({ semConfiguracao: false }));
vi.mock("../app/servidor/deste-ambiente", () => ({
  vagaNaDenunciaLigada: () => false,
  apiDoUsuario: () => (ambiente.semConfiguracao ? null : api),
  valorParaCompararLigado: () => false,
  pararDeProcurarLigado: () => true,
  fotoEnviarLigado: () => true,
  fotoDesteAmbiente: () => (ambiente.semConfiguracao ? null : { api }),
}));
// Com o recurso do bloqueio ligado, a casa pode cancelar um profissional só.
vi.mock("../app/servidor/configuracao", async (original) => ({ ...(await original<object>()), aceiteDoBloqueioLigado: async () => true }));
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
  ["remover a foto", foto as Acao, { intencao: "remover", mostradas: ID }],
];

const SEM_RESPOSTA: [string, () => Promise<unknown>][] = [
  ["prazo estourado", () => Promise.reject(new DOMException("prazo", "TimeoutError"))],
  ["conexão que caiu", () => Promise.reject(new TypeError("fetch failed"))],
  ["500 sem código", () => Promise.resolve(semResposta(500))],
  ["502 sem código", () => Promise.resolve({ error: "Bad Gateway", response: new Response(null, { status: 502 }) })],
  ["504 sem código", () => Promise.resolve({ error: "", response: new Response(null, { status: 504 }) })],
  ["sucesso sem corpo", () => Promise.resolve(ok(undefined))],
  ["504 de intermediário com código", () => Promise.resolve(recusa(504, "PGRST003"))],
  ["429 sem código", () => Promise.resolve({ error: "Too Many Requests", response: new Response(null, { status: 429 }) })],
  ["403 de intermediário", () => Promise.resolve({ error: { message: "blocked" }, response: new Response(null, { status: 403 }) })],
];

/** Todos os códigos que o contrato lista, com o status de cada um (a tabela de erros e os exemplos das respostas). */
const DO_CONTRATO = (() => {
  const contrato = readFileSync(new URL("../contrato/openapi.yaml", import.meta.url), "utf8");
  const pares = new Map<string, number>();
  for (const [, status = "", celula = ""] of contrato.matchAll(/^\s*\| (\d{3}) \| (`[^|]*)\|/gm)) {
    // "`sem_permissao` + `recurso_desligado`": o primeiro é o código; o que vem depois do + é o detalhe.
    for (const [, codigo = ""] of (celula.split("+")[0] ?? "").matchAll(/`([A-Za-z0-9_]+)`/g)) pares.set(codigo, Number(status));
  }
  for (const [, codigo = ""] of contrato.matchAll(/^\s+code: ([A-Za-z0-9_]+)\s*$/gm)) if (!pares.has(codigo)) pares.set(codigo, 422);
  return [...pares].map(([codigo, status]): [string, number] => [codigo, status]);
})();
// O servidor devolve e o contrato da web não põe na tabela: os da guarda, os dos convites e da equipe da casa, e os da área.
const FORA_DA_TABELA = ["senha_pendente", "dispositivo_nao_verificado", "convite_invalido", "convite_ja_aceito", "convite_expirado", "ultimo_administrador", "PGRST202", "PGRST303", "acao_nao_cabe", "automatico_pendente", "conta_ativa", "conta_excluida", "conta_ja_ativa", "conteudo_em_denuncia", "falta_exige_medida", "ja_oculto", "ja_respondida", "justificativa_insuficiente", "motivo_revela", "nao_oculto", "previa_mudou", "sem_medida", "vaga_nao_se_oculta"];
const RECUSAS: [string, number][] = [...DO_CONTRATO.filter(([, status]) => status < 500), ...FORA_DA_TABELA.map((codigo): [string, number] => [codigo, 422])];
/** Não provam nada: código que ninguém conhece, e 5xx mesmo com código conhecido (prazo do intermediário depois de gravar). */
const SEM_PROVA: [string, number][] = [
  ...[400, 403, 404, 408, 409, 422, 429, 500, 503].map((status): [string, number] => [`codigo_novo_${status}`, status]),
  ["indisponivel", 503],
  ["campo_invalido", 504],
  ["limite_excedido", 502],
];

/** A resposta da ação: o objeto, o que veio dentro de `data()`, ou o redirecionamento (que não marca nada). */
async function enviar([, acao, formulario, params = {}]: Envio): Promise<Record<string, unknown>> {
  const pedido = argumentos("/tela", formulario) as Record<string, unknown>;
  try {
    const resposta = (await acao({ ...pedido, params } as never)) as { data?: Record<string, unknown>; init?: unknown };
    return "init" in resposta && resposta.data ? resposta.data : (resposta as Record<string, unknown>);
  } catch (redirecionamento) {
    if (redirecionamento instanceof Response) return { redirecionou: true };
    throw redirecionamento;
  }
}

beforeEach(() => {
  vi.useFakeTimers({ toFake: ["Date"] });
  vi.setSystemTime(new Date("2026-11-20T12:00:00.000Z"));
  ambiente.semConfiguracao = false;
  api.GET.mockReset();
  api.POST.mockReset();
  const leituras: Record<string, unknown> = { "/rpc/meu_estabelecimento": ok(cadastro), "/rpc/minhas_midias": ok([{ id: ID, tipo: "foto_perfil", estado: "publicada" }]), "/rpc/meus_turnos": ok([{ id: ID, checkin_em: null, verificacao: "pendente" }]) };
  api.GET.mockImplementation(async (caminho: string) => leituras[caminho] ?? recusa(500));
});
afterEach(() => {
  vi.useRealTimers();
});

it("a lista de códigos vem do contrato", () => {
  const codigos = new Map(DO_CONTRATO);
  expect(codigos.size).toBeGreaterThan(60);
  expect([codigos.get("checkin_ja_confirmado"), codigos.get("nao_encontrado"), codigos.get("limite_de_chamadas"), codigos.get("PGRST301")]).toEqual([409, 404, 422, 401]);
});

describe.each(ENVIOS)("%s", (...envio) => {
  it.each(SEM_RESPOSTA)("com %s, não nega: fica em dúvida", async (caso, falha) => {
    // Sair da equipe responde sem corpo quando dá certo.
    if (envio[0] === "sair da equipe" && caso === "sucesso sem corpo") return;
    api.POST.mockImplementation(falha);
    expect(await enviar(envio as Envio)).toMatchObject({ duvida: true });
    expect(api.POST).toHaveBeenCalled();
  });

  it("com recusa comprovada, nunca há dúvida", async () => {
    const emDuvida: string[] = [];
    for (const [codigo, status] of RECUSAS) {
      api.POST.mockClear();
      api.POST.mockResolvedValue(recusa(status, codigo));
      if ((await enviar(envio as Envio)).duvida) emDuvida.push(`${status} ${codigo}`);
      expect(api.POST, codigo).toHaveBeenCalled();
    }
    expect(emDuvida).toEqual([]);
  });

  it("com 5xx ou código que ninguém conhece, fica em dúvida", async () => {
    const negados: string[] = [];
    for (const [codigo, status] of SEM_PROVA) {
      api.POST.mockResolvedValue(recusa(status, codigo));
      const resposta = await enviar(envio as Envio);
      // Quem sai da tela (sessão, redirecionamento) não mostra frase nenhuma.
      if (!resposta.duvida && !resposta.redirecionou) negados.push(`${status} ${codigo}`);
    }
    expect(negados).toEqual([]);
  });

  it("sem configuração, o pedido nem sai e não há dúvida", async () => {
    ambiente.semConfiguracao = true;
    expect((await enviar(envio as Envio)).duvida).toBeUndefined();
    expect(api.POST).not.toHaveBeenCalled();
  });
});

/** A busca marca dentro do cartão: "incerto" é a dúvida dela. */
describe("chamar da busca", () => {
  const PESSOA = "5d1c2b3a-4e5f-4a6b-8c7d-9e0f1a2b3c4d";
  const cartao = { id: PESSOA, nome: "Pessoa S.", servico: "Garçom", preco: "", regioes: "", distancia: "", reputacao: "", disponivel: true, chave: CHAVE };
  const chamar = async () => {
    const resposta = await enviar(["", busca as Acao, { casa: CASA, funcao_id: GARCOM, intencao: `chamar:${PESSOA}`, cartoes: JSON.stringify([cartao]), ...quando, valor: "150", responsavel_local: "Pessoa Sintética", total: "sim" }]);
    return (resposta.cartoes as { situacao?: { motivo?: string } }[] | undefined)?.[0]?.situacao?.motivo;
  };

  it.each(SEM_RESPOSTA)("com %s, o envio fica incerto", async (_, falha) => {
    api.POST.mockImplementation(falha);
    expect(await chamar()).toBe("incerto");
  });

  it("com recusa comprovada, nunca fica incerto", async () => {
    const incertos: string[] = [];
    for (const [codigo, status] of RECUSAS) {
      api.POST.mockResolvedValue(recusa(status, codigo));
      if ((await chamar()) === "incerto") incertos.push(`${status} ${codigo}`);
    }
    expect(incertos).toEqual([]);
  });

  it("com 5xx ou código que ninguém conhece, fica incerto", async () => {
    const certos: string[] = [];
    for (const [codigo, status] of SEM_PROVA) {
      api.POST.mockResolvedValue(recusa(status, codigo));
      if ((await chamar()) !== "incerto") certos.push(`${status} ${codigo}`);
    }
    expect(certos).toEqual([]);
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
