/**
 * O que cada carregador diz da própria leitura: uma falha passageira em qualquer consulta é `incompleta`; a recusa (401,
 * 403, 404) é `recusada`, e a da lista de candidatos é a recusa da vaga. Saída de verdade, com o servidor de mentira só
 * nas respostas. Dados sintéticos.
 */
import { beforeEach, describe, expect, it, vi } from "vitest";

import { criarApiDoUsuario } from "../app/servidor/saida-rest";
import { loader as candidaturas } from "../app/rotas/profissional/candidaturas";
import { loader as chamadasDaCasa } from "../app/rotas/contratante/chamadas";
import { loader as painelDaCasa } from "../app/rotas/contratante/painel";
import { loader as turnoDaCasa } from "../app/rotas/contratante/turno/detalhe";
import { loader as vagaDaCasa } from "../app/rotas/contratante/vaga";
import { argumentos } from "./contratante-apoio";

const respostas = vi.hoisted(() => ({ atual: {} as Record<string, [number, unknown]> }));
vi.mock("cloudflare:workers", () => ({ env: {}, waitUntil: () => undefined }));
vi.mock("../app/servidor/deste-ambiente", async (original) => ({
  ...(await original<object>()),
  apiDoUsuario: (sessao: never) =>
    criarApiDoUsuario({ url: "https://exemplo.supabase.co", chavePublicavel: "publica" }, sessao, {
      chaves: {},
      fetch: async (pedido: Request) => {
        const rpc = new URL(pedido.url).pathname.split("/").at(-1) ?? "";
        const [status, corpo] = respostas.atual[rpc] ?? [500, {}];
        return Response.json(corpo, { status });
      },
    } as never),
}));

const CASA = "0a1b2c3d-0000-4000-8000-000000000001";
const VAGA = "0a1b2c3d-0000-4000-8000-0000000000b1";
const casas: [number, unknown] = [200, [{ id: CASA, nome: "Bar Sintético", papel: "administrador" }]];
const vaga = { id: VAGA, funcao: "Garçom", local: "Rua 1", regiao_administrativa: "Gama", inicio_em: "2099-03-20T18:00:00Z", fim_em: "2099-03-20T23:00:00Z", valor_centavos: 15000, origem: "publicacao" };
const painel: [number, unknown] = [200, { estabelecimento_id: CASA, checkins_pendentes: [], vagas: [{ vaga, modo: "selecao", estado: "publicada", oculta: false, alerta_vaga_vazia: false, candidatos_pendentes: 1, posicoes: [{ id: "p", estado: "aberta", profissional: null, turno_id: null, verificacao: null, em_atraso: false, a_caminho_em: null }] }] }];
type Lido = { estado?: string; incompleta?: boolean; recusada?: boolean };

const ler = async (carregar: (args: never) => Promise<unknown>, params: Record<string, string> = {}) => {
  const resultado = (await carregar({ ...(argumentos(`/x?casa=${CASA}`) as object), params } as never)) as { data?: Lido } & Lido;
  return resultado.data ?? resultado;
};

beforeEach(() => {
  respostas.atual = { meus_estabelecimentos: casas, painel_estabelecimento: painel, candidatos_da_vaga: [200, []], minhas_chamadas: [200, { itens: [], proximo_cursor: null }] };
});

describe("painel bom, e depois a lista de candidatos", () => {
  it("veio: a leitura é completa", async () => {
    const lido = await ler(vagaDaCasa as never, { vagaId: VAGA });
    expect(lido).toMatchObject({ estado: "ok" });
    expect([lido.incompleta, lido.recusada]).toEqual([undefined, undefined]);
  });

  it.each([
    [403, "sem_permissao"],
    [404, "nao_encontrada"],
  ])("responde %i: é a recusa da vaga, e não candidatos que faltaram", async (status, estado) => {
    respostas.atual.candidatos_da_vaga = [status, { code: "x" }];
    const lido = await ler(vagaDaCasa as never, { vagaId: VAGA });
    expect(lido).toMatchObject({ estado, recusada: true });
    expect(lido.incompleta).toBeUndefined();
    expect(lido).not.toHaveProperty("candidatos");
  });

  it("falha por agora: a leitura é incompleta", async () => {
    respostas.atual.candidatos_da_vaga = [503, {}];
    expect(await ler(vagaDaCasa as never, { vagaId: VAGA })).toMatchObject({ estado: "ok", incompleta: true });
  });
});

describe("as outras telas dizem o mesmo", () => {
  it.each<[string, (args: never) => Promise<unknown>, string]>([
    ["painel", painelDaCasa as never, "painel_estabelecimento"],
    ["chamadas da casa", chamadasDaCasa as never, "painel_estabelecimento"],
    ["turno da casa", turnoDaCasa as never, "meus_turnos"],
    ["candidaturas", candidaturas as never, "minhas_candidaturas"],
  ])("%s: falha por agora é incompleta; recusa é recusada", async (_tela, carregar, rpc) => {
    respostas.atual[rpc] = [500, {}];
    expect(await ler(carregar, { turnoId: "t" })).toMatchObject({ incompleta: true });
    respostas.atual[rpc] = [403, { code: "sem_permissao" }];
    const recusado = await ler(carregar, { turnoId: "t" });
    expect(recusado).toMatchObject({ recusada: true });
    expect(recusado.incompleta).toBeUndefined();
  });
});
