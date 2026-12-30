/**
 * O que cada carregador diz da própria leitura: uma falha passageira em qualquer consulta é `incompleta`; a recusa (401,
 * 403, 404) é `recusada`, e a da lista de candidatos é a recusa da vaga. Saída de verdade, com o servidor de mentira só
 * nas respostas. Dados sintéticos.
 */
import { beforeEach, describe, expect, it, vi } from "vitest";

import { criarApiDoUsuario } from "../app/servidor/saida-rest";
import { loader as candidaturas } from "../app/rotas/profissional/candidaturas";
import { loader as chamadasRecebidas } from "../app/rotas/profissional/chamadas";
import { loader as chamadasDaCasa } from "../app/rotas/contratante/chamadas";
import { loader as painelDaCasa } from "../app/rotas/contratante/painel";
import { loader as turnoDaCasaLoader } from "../app/rotas/contratante/turno/detalhe";
import { loader as vagaDaCasa } from "../app/rotas/contratante/vaga";
import { argumentos } from "./contratante-apoio";

const respostas = vi.hoisted(() => ({ atual: {} as Record<string, [number, unknown]>, demora: {} as Record<string, number>, semFim: {} as Record<string, number> }));
vi.mock("cloudflare:workers", () => ({ env: {}, waitUntil: () => undefined }));
vi.mock("../app/servidor/deste-ambiente", async (original) => ({
  ...(await original<object>()),
  pararDeProcurarLigado: () => true,
  apiDoUsuario: (sessao: never) =>
    criarApiDoUsuario({ url: "https://exemplo.supabase.co", chavePublicavel: "publica" }, sessao, {
      chaves: {},
      fetch: async (pedido: Request) => {
        const endereco = new URL(pedido.url);
        const nome = endereco.pathname.split("/").at(-1) ?? "";
        // As abertas e a página seguinte das chamadas respondem à parte, quando o teste pede.
        const parte = endereco.searchParams.get("estado") === "aberta" ? `${nome}:abertas` : endereco.searchParams.has("cursor") ? `${nome}:seguinte` : nome;
        const rpc = parte in respostas.atual ? parte : nome;
        // Os cabeçalhos chegam, e o corpo nunca termina.
        const semFim = respostas.semFim[nome];
        if (semFim) return new Response(new ReadableStream({ start: () => undefined }), { status: semFim });
        if (respostas.demora[rpc]) await new Promise((seguir) => setTimeout(seguir, respostas.demora[rpc]));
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
  respostas.demora = {};
  respostas.semFim = {};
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
    ["turno da casa", turnoDaCasaLoader as never, "meus_turnos"],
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

const TURNO = "0a1b2c3d-0000-4000-8000-0000000000c1";
const turnoDaCasa: [number, unknown] = [200, [{ id: TURNO, posicao_id: "p", estado: "confirmada", verificacao: "pendente", valor_acordado_centavos: 15000, a_caminho_em: null, checkin_em: null, checkout_em: null, pode_avaliar: false, avaliacao: null, contraparte: { id: "q", nome: "Bia Sintética" }, vaga: { id: VAGA, funcao: "Garçom", inicio_em: "2099-03-20T18:00:00Z", fim_em: "2099-03-20T23:00:00Z" } }]];
const chamada = { id: "0a1b2c3d-0000-4000-8000-0000000000e1", vaga_id: VAGA, estabelecimento_id: CASA, estado: "aberta", outra_parte: { id: "q", nome: "Bia Sintética" }, funcao: { id: "f", nome: "Garçom" }, inicio_em: "2099-03-20T18:00:00Z", fim_em: "2099-03-20T23:00:00Z", expira_em: "2099-03-19T12:00:00Z", valor_centavos: 15000, motivo_recusa: null };
const configuracao: [number, unknown] = [200, { recursos: { aceite_do_bloqueio: true } }];
const lerTurno = () => ler(turnoDaCasaLoader as never, { turnoId: TURNO }) as Promise<Lido & { turno?: { cancelamentoNaoConferido?: boolean } | null }>;

describe("o painel diz que a casa não é mais da pessoa", () => {
  it("chamadas, já na primeira abertura: a lista que respondeu antes não sai", async () => {
    respostas.atual.minhas_chamadas = [200, { itens: [chamada], proximo_cursor: null }];
    respostas.atual.painel_estabelecimento = [403, { code: "sem_permissao" }];
    const lido = await ler(chamadasDaCasa as never);
    expect(lido).toMatchObject({ estado: "sem_permissao", recusada: true, itens: [] });
    expect(JSON.stringify(lido)).not.toContain("Bia Sintética");
    expect(JSON.stringify(lido)).not.toContain("Bar Sintético");
  });

  it("chamadas, com o painel em 401: vai para a entrada, como no painel e na vaga", async () => {
    respostas.atual.minhas_chamadas = [200, { itens: [chamada], proximo_cursor: null }];
    respostas.atual.painel_estabelecimento = [401, { code: "PGRST303" }];
    const saida = await ler(chamadasDaCasa as never).catch((resposta: unknown) => resposta);
    expect((saida as Response).headers?.get("Location")).toBe("/entrar");
  });

  it("turno: o que a lista de turnos trouxe antes não sai", async () => {
    respostas.atual.meus_turnos = turnoDaCasa;
    respostas.atual.configuracao_do_app = configuracao;
    respostas.atual.painel_estabelecimento = [403, { code: "sem_permissao" }];
    expect(await lerTurno()).toMatchObject({ estado: "sem_permissao", recusada: true, turno: null });
  });
});

describe("a mesma conta perde o acesso entre uma leitura e a outra", () => {
  it("turno: primeiro o turno com a configuração em 404, depois a lista em 401", async () => {
    respostas.atual.meus_turnos = turnoDaCasa;
    respostas.atual.configuracao_do_app = [404, {}];
    expect(await lerTurno()).toMatchObject({ estado: "ok", recusada: true, turno: { id: TURNO } });
    respostas.atual.meus_turnos = [401, { code: "PGRST303" }];
    expect(await lerTurno()).toMatchObject({ recusada: true, turno: null });
  });
});

describe("desistir de esperar conta como falha", () => {
  it("configuração que responde bem depois do prazo: a leitura é incompleta, e a falha total seguinte também", async () => {
    vi.useFakeTimers();
    respostas.atual.meus_turnos = turnoDaCasa;
    respostas.atual.configuracao_do_app = configuracao;
    respostas.demora.configuracao_do_app = 2_500;
    const lenta = lerTurno();
    await vi.advanceTimersByTimeAsync(3_000);
    expect(await lenta).toMatchObject({ estado: "ok", incompleta: true, turno: { cancelamentoNaoConferido: true } });
    respostas.demora = {};
    respostas.atual = { meus_estabelecimentos: [500, {}] };
    expect(await lerTurno()).toMatchObject({ estado: "indisponivel", incompleta: true });
    vi.useRealTimers();
  });

  it("prazo que estoura no meio do corpo também", async () => {
    const sessao = { acesso: "sintetico", visitante: null } as { acesso: string; visitante: null; falhaPassageira?: boolean };
    const corpo = new ReadableStream({ start: (c) => c.error(new DOMException("estourou", "TimeoutError")) });
    const api = criarApiDoUsuario({ url: "https://exemplo.supabase.co", chavePublicavel: "publica" }, sessao as never, { chaves: {}, fetch: (async () => new Response(corpo, { status: 200 })) as never });
    await expect(api.GET("/rpc/meus_turnos")).rejects.toThrow();
    expect(sessao.falhaPassageira).toBe(true);
  });
});

describe("recurso desligado não é acesso negado", () => {
  it("o código próprio dele é leitura completa; qualquer outro 403 é recusa", async () => {
    respostas.atual.minhas_chamadas = [403, { code: "sem_permissao", details: "recurso_desligado" }];
    const desligado = await ler(chamadasRecebidas as never);
    expect(desligado).toMatchObject({ estado: "recurso_desligado" });
    expect([desligado.recusada, desligado.incompleta]).toEqual([undefined, undefined]);
    for (const corpo of [{ code: "sem_permissao" }, { code: "sem_permissao", details: "conta_suspensa" }, { code: "outro", details: "recurso_desligado" }]) {
      respostas.atual.minhas_chamadas = [403, corpo];
      expect(await ler(chamadasRecebidas as never)).toMatchObject({ recusada: true });
    }
  });
});

const porChamada: [number, unknown] = [200, { estabelecimento_id: CASA, checkins_pendentes: [], vagas: [{ vaga: { ...vaga, origem: "chamada_direta" }, modo: "urgencia", estado: "publicada", oculta: false, alerta_vaga_vazia: false, candidatos_pendentes: 0, posicoes: [{ id: "p", estado: "aberta", profissional: null, turno_id: null, verificacao: null, em_atraso: false, a_caminho_em: null }] }] }];
const semPermissao: [number, unknown] = [403, { code: "sem_permissao", details: "conta_suspensa" }];

describe("a recusa numa consulta secundária marca a leitura inteira", () => {
  it("só nas chamadas abertas", async () => {
    respostas.atual.minhas_chamadas = [200, { itens: [chamada], proximo_cursor: null }];
    respostas.atual["minhas_chamadas:abertas"] = semPermissao;
    expect(await ler(chamadasDaCasa as never)).toMatchObject({ recusada: true });
  });

  it("só na página seguinte das chamadas, no painel", async () => {
    respostas.atual.painel_estabelecimento = porChamada;
    respostas.atual.minhas_chamadas = [200, { itens: [], proximo_cursor: "mais" }];
    respostas.atual["minhas_chamadas:abertas"] = [200, { itens: [], proximo_cursor: null }];
    respostas.atual["minhas_chamadas:seguinte"] = semPermissao;
    expect(await ler(painelDaCasa as never)).toMatchObject({ estado: "ok", recusada: true });
  });

  it("401 no painel do turno", async () => {
    respostas.atual.meus_turnos = turnoDaCasa;
    respostas.atual.configuracao_do_app = configuracao;
    respostas.atual.painel_estabelecimento = [401, { code: "PGRST303" }];
    expect(await lerTurno()).toMatchObject({ recusada: true });
  });

  it("401 nos turnos de uma candidatura aceita", async () => {
    respostas.atual.minhas_candidaturas = [200, [{ id: "c", estado: "aceita", turno_id: TURNO, vaga }]];
    respostas.atual.meus_turnos = [401, { code: "PGRST303" }];
    expect(await ler(candidaturas as never)).toMatchObject({ recusada: true });
  });
});

describe("a recusa vale assim que o status chega", () => {
  const pedir = async (resposta: Response) => {
    const sessao = { acesso: "sintetico", visitante: null } as { acesso: string; visitante: null; recusas?: number };
    const api = criarApiDoUsuario({ url: "https://exemplo.supabase.co", chavePublicavel: "publica" }, sessao as never, { chaves: {}, fetch: (async () => resposta) as never });
    await api.GET("/rpc/meus_turnos").catch(() => undefined);
    return sessao.recusas ?? 0;
  };
  const interrompido = () => new ReadableStream({ start: (c) => c.error(new DOMException("estourou", "TimeoutError")) });

  it.each([401, 403, 404])("%i com o corpo interrompido é recusa", async (status) => {
    expect(await pedir(new Response(interrompido(), { status }))).toBe(1);
  });

  it.each([
    ["o desligado responde antes", 0, 10],
    ["o interrompido responde antes", 10, 0],
  ])("duas consultas no mesmo pedido, um 403 desligado e um 401 interrompido (%s): fica uma recusa", async (_caso, desligadoEm, interrompidoEm) => {
    const sessao = { acesso: "sintetico", visitante: null } as { acesso: string; visitante: null; recusas?: number };
    const buscar = async (pedido: Request) => {
      const desligado = pedido.url.includes("minhas_chamadas");
      await new Promise((seguir) => setTimeout(seguir, desligado ? desligadoEm : interrompidoEm));
      return desligado ? Response.json({ code: "sem_permissao", details: "recurso_desligado" }, { status: 403 }) : new Response(interrompido(), { status: 401 });
    };
    const api = criarApiDoUsuario({ url: "https://exemplo.supabase.co", chavePublicavel: "publica" }, sessao as never, { chaves: {}, fetch: buscar as never });
    await Promise.allSettled([api.GET("/rpc/minhas_chamadas", { params: { query: {} } }), api.GET("/rpc/meus_turnos")]);
    expect(sessao.recusas).toBe(1);
  });

  it("o recurso desligado, com o corpo inteiro e o código próprio, não é", async () => {
    expect(await pedir(Response.json({ code: "sem_permissao", details: "recurso_desligado" }, { status: 403 }))).toBe(0);
  });

  it("na configuração, a recusa cujo corpo não chega nos dois segundos já conta", async () => {
    vi.useFakeTimers();
    respostas.atual.meus_turnos = turnoDaCasa;
    respostas.semFim.configuracao_do_app = 403;
    const lenta = lerTurno();
    await vi.advanceTimersByTimeAsync(3_500);
    expect(await lenta).toMatchObject({ recusada: true, incompleta: true });
    vi.useRealTimers();
  });
});
