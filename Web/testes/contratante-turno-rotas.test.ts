import { createElement } from "react";
import { renderToStaticMarkup } from "react-dom/server";
import { createRoutesStub, RouterContextProvider } from "react-router";
import { beforeEach, describe, expect, it, vi } from "vitest";

import { contextoDaSessao } from "../app/contexto";
import TurnoDaCasa, { action as agirNoTurno, loader as carregarTurno } from "../app/rotas/contratante/turno/detalhe";
import TurnosDaCasa, { loader as carregarLista } from "../app/rotas/contratante/turno/lista";

const CASA_A = "1c2d3e4f-5a6b-4c7d-8e9f-0a1b2c3d4e5f";
const CASA_B = "2c2d3e4f-5a6b-4c7d-8e9f-0a1b2c3d4e5f";
const TURNO_ID = "9a8b7c6d-5e4f-4a3b-8c2d-1e0f0b8a7c6d";
const POSICAO_ID = "0b8a7c6d-5e4f-4a3b-8c2d-1e0f9a8b7c6d";
const minutosAtras = (m: number) => new Date(Date.now() - m * 60_000).toISOString();

const turno = (mudancas: Record<string, unknown> = {}) => ({
  id: TURNO_ID,
  posicao_id: POSICAO_ID,
  vaga: { id: "v1", funcao: "Garçom", local: "Asa Norte", regiao_administrativa: "Plano Piloto", inicio_em: minutosAtras(20), fim_em: minutosAtras(-60), valor_centavos: 15000 },
  contraparte: { id: "p1", tipo: "profissional", nome: "Pessoa Sintética", reputacao: {} },
  a_caminho_em: null,
  checkin_em: null,
  checkin_tipo: null,
  checkin_distancia_m: null,
  checkin_confirmado_em: null,
  checkout_em: null,
  checkout_distancia_m: null,
  verificacao: "pendente",
  valor_acordado_centavos: 15000,
  pode_avaliar: false,
  estado: "confirmada",
  ...mudancas,
});

const api = vi.hoisted(() => ({ GET: vi.fn(), POST: vi.fn() }));
const chave = vi.hoisted(() => ({ ligada: true }));
vi.mock("../app/servidor/deste-ambiente", () => ({ pararDeProcurarLigado: () => false, apiDoUsuario: () => api,  }));
// O recurso do servidor que liga o cancelamento de um profissional só (testes/aceite-do-bloqueio.test.ts lê a resposta).
vi.mock("../app/servidor/configuracao", async (original) => ({ ...(await original<object>()), aceiteDoBloqueioLigado: async () => chave.ligada }));
const resposta = (status: number, corpo: unknown) =>
  status < 300 ? { data: corpo, response: new Response(null, { status }) } : { error: corpo, response: new Response(null, { status }) };
const casas = [
  { id: CASA_A, nome: "Bar Sintético", papel: "operador" },
  { id: CASA_B, nome: "Buffet Sintético", papel: "administrador" },
];
/** O servidor de mentira: as casas e os turnos de cada uma. */
function servidor(turnosPorCasa: Record<string, unknown[]>) {
  api.GET.mockImplementation(async (caminho: string, opcoes?: { params?: { query?: { estabelecimento_id?: string } } }) =>
    caminho === "/rpc/meus_estabelecimentos" ? resposta(200, casas) : resposta(200, turnosPorCasa[opcoes?.params?.query?.estabelecimento_id ?? ""] ?? []),
  );
}
const argumentos = (endereco: string, dados: Record<string, string> | null = null, logado = true) => {
  const context = new RouterContextProvider();
  context.set(contextoDaSessao, logado ? { acesso: "token-sintetico", usuarioId: "u1", email: "c@example.com", visitante: null } : null);
  const url = `https://frilabr.com/app${endereco}`;
  const request = dados
    ? new Request(url, { method: "POST", headers: { Origin: "https://frilabr.com" }, body: new URLSearchParams(dados) })
    : new Request(url);
  return { request, context, params: { turnoId: TURNO_ID }, url: new URL(url), matches: [] } as never;
};

beforeEach(() => {
  chave.ligada = true;
  api.GET.mockReset();
  api.POST.mockReset();
});

describe("turnos da casa (lista)", () => {
  it("sem sessão, manda entrar sem consultar o servidor", async () => {
    await expect(carregarLista(argumentos("/casa/turnos", null, false))).rejects.toHaveProperty("status", 302);
    await expect(carregarTurno(argumentos(`/casa/turnos/${TURNO_ID}`, null, false))).rejects.toHaveProperty("status", 302);
    await expect(agirNoTurno(argumentos(`/casa/turnos/${TURNO_ID}`, { intencao: "codigo", turno_id: TURNO_ID }, false))).rejects.toHaveProperty("status", 302);
    expect(api.GET).not.toHaveBeenCalled();
    expect(api.POST).not.toHaveBeenCalled();
  });

  it("conta de profissional recebe o aviso, sem pedir turnos", async () => {
    api.GET.mockResolvedValue(resposta(422, { code: "perfil_incompativel" }));
    expect(await carregarLista(argumentos("/casa/turnos"))).toMatchObject({ estado: "perfil_incompativel", turnos: [] });
    expect(api.GET).toHaveBeenCalledTimes(1);
  });

  it("mostra a casa do endereço e oferece as outras; não devolve token", async () => {
    servidor({ [CASA_B]: [turno()] });
    const dados = (await carregarLista(argumentos(`/casa/turnos?casa=${CASA_B}`))) as {
      casa: { nome: string };
      outrasCasas: Array<{ id: string }>;
      turnos: Array<{ profissional: string; chegada: string }>;
    };
    expect(dados.casa.nome).toBe("Buffet Sintético");
    expect(dados.outrasCasas.map((casa) => casa.id)).toEqual([CASA_A]);
    expect(dados.turnos).toEqual([expect.objectContaining({ profissional: "Pessoa Sintética", chegada: "aguardando" })]);
    expect(JSON.stringify(dados)).not.toContain("token-sintetico");
  });
});

describe("tela do turno da casa", () => {
  const carregar = async () =>
    (await carregarTurno(argumentos(`/casa/turnos/${TURNO_ID}?casa=${CASA_A}`))) as {
      turno: { podeVerCodigo: boolean; podeConfirmar: boolean; atraso: { pode: boolean; desdeOAceite?: boolean; semFalta?: boolean } } | null;
      init?: ResponseInit | null;
    };

  it("turno de outra casa responde 404", async () => {
    servidor({ [CASA_B]: [turno()] });
    expect((await carregar()).init?.status).toBe(404);
  });

  it("chegada registrada com a presença em aberto: código e confirmação manual", async () => {
    servidor({ [CASA_A]: [turno({ checkin_em: minutosAtras(2), checkin_tipo: "manual" })] });
    expect((await carregar()).turno).toMatchObject({ podeVerCodigo: true, podeConfirmar: true, atraso: { pode: false } });
  });

  it("reabrir só aparece depois de 15 minutos do início sem check-in", async () => {
    servidor({ [CASA_A]: [turno()] });
    expect((await carregar()).turno).toMatchObject({ podeVerCodigo: false, podeConfirmar: false, atraso: { pode: true } });
    servidor({ [CASA_A]: [turno({ vaga: { ...turno().vaga, inicio_em: minutosAtras(5) } })] });
    expect((await carregar()).turno?.atraso.pode).toBe(false);
    // Aceite depois do início: os 15 minutos contam do aceite.
    servidor({ [CASA_A]: [turno({ confirmado_em: minutosAtras(10) })] });
    expect((await carregar()).turno?.atraso).toMatchObject({ pode: false, desdeOAceite: true, semFalta: true });
  });

  it("o código vem só no corpo da resposta, com a validade do servidor em minutos", async () => {
    api.POST.mockResolvedValueOnce(resposta(200, { turno_id: TURNO_ID, codigo: "482913", expira_em: "x", segundos_restantes: 241 }));
    expect(await agirNoTurno(argumentos(`/casa/turnos/${TURNO_ID}`, { intencao: "codigo", turno_id: TURNO_ID }))).toEqual({ codigo: "482913", minutos: 5 });
    expect(api.POST.mock.calls[0]?.[0]).toBe("/rpc/gerar_codigo_checkin");
    api.POST.mockResolvedValueOnce(resposta(409, { code: "codigo_bloqueado", details: "encerrado" }));
    expect(await agirNoTurno(argumentos(`/casa/turnos/${TURNO_ID}`, { intencao: "codigo", turno_id: TURNO_ID }))).toEqual({ resultado: "codigo_encerrado" });
  });

  it("confirmar a presença e reabrir por atraso pela action", async () => {
    api.POST.mockResolvedValueOnce(resposta(200, { turno_id: TURNO_ID }));
    expect(await agirNoTurno(argumentos(`/casa/turnos/${TURNO_ID}`, { intencao: "confirmar", turno_id: TURNO_ID }))).toEqual({ resultado: "confirmada" });
    expect(api.POST.mock.calls[0]?.[0]).toBe("/rpc/confirmar_checkin_manual");
    api.POST.mockResolvedValueOnce(resposta(200, { posicao_id: POSICAO_ID, falta: true, reaberta: true, nova_posicao_id: null }));
    expect(await agirNoTurno(argumentos(`/casa/turnos/${TURNO_ID}`, { intencao: "reabrir", posicao_id: POSICAO_ID }))).toEqual({ resultado: "reaberta" });
    expect(api.POST.mock.calls[1]?.[1]).toMatchObject({ body: { posicao_id: POSICAO_ID } });
    api.POST.mockResolvedValueOnce(resposta(422, { code: "reabertura_antes_da_tolerancia" }));
    expect(await agirNoTurno(argumentos(`/casa/turnos/${TURNO_ID}`, { intencao: "reabrir", posicao_id: POSICAO_ID }))).toEqual({ resultado: "antes_da_tolerancia" });
  });

  it("sessão vencida no servidor manda entrar de novo", async () => {
    api.POST.mockResolvedValueOnce(resposta(401, { code: "nao_autenticado" }));
    await expect(agirNoTurno(argumentos(`/casa/turnos/${TURNO_ID}`, { intencao: "confirmar", turno_id: TURNO_ID }))).rejects.toHaveProperty("status", 302);
  });
});

describe("avaliar o profissional (C5)", () => {
  const carregar = async () =>
    (await carregarTurno(argumentos(`/casa/turnos/${TURNO_ID}?casa=${CASA_A}`))) as {
      turno: { podeAvaliar: boolean; respostaDada: boolean | null } | null;
    };
  const cumprido = { estado: "cumprida", checkin_em: minutosAtras(90), checkout_em: minutosAtras(5), verificacao: "verificado" };

  it("depois do turno com presença verificada, a pergunta abre; a resposta dada aparece no lugar", async () => {
    servidor({ [CASA_A]: [turno({ ...cumprido, pode_avaliar: true, avaliacao: null })] });
    expect((await carregar()).turno).toMatchObject({ podeAvaliar: true, respostaDada: null });
    servidor({ [CASA_A]: [turno({ ...cumprido, pode_avaliar: false, avaliacao: { turno_id: TURNO_ID, resposta: false, criada_em: "x" } })] });
    expect((await carregar()).turno).toMatchObject({ podeAvaliar: false, respostaDada: false });
  });

  it("servidor anterior sem o campo avaliacao: não afirma que a casa ainda não avaliou", async () => {
    servidor({ [CASA_A]: [turno({ ...cumprido, pode_avaliar: false })] });
    expect((await carregar()).turno).toMatchObject({ podeAvaliar: false, respostaDada: null });
  });

  it("a action manda o turno e a resposta; resposta fora de sim ou não nem sai", async () => {
    api.POST.mockResolvedValueOnce(resposta(200, { turno_id: TURNO_ID, resposta: true, criada_em: "x" }));
    expect(await agirNoTurno(argumentos(`/casa/turnos/${TURNO_ID}`, { intencao: "avaliar", turno_id: TURNO_ID, resposta: "sim" }))).toEqual({ avaliacao: "registrada" });
    expect(api.POST.mock.calls[0]?.[0]).toBe("/rpc/avaliar");
    expect(api.POST.mock.calls[0]?.[1]).toMatchObject({ body: { turno_id: TURNO_ID, resposta: true } });
    api.POST.mockResolvedValueOnce(resposta(409, { code: "avaliacao_ja_registrada" }));
    expect(await agirNoTurno(argumentos(`/casa/turnos/${TURNO_ID}`, { intencao: "avaliar", turno_id: TURNO_ID, resposta: "nao" }))).toEqual({ avaliacao: "ja_registrada" });
    expect(await agirNoTurno(argumentos(`/casa/turnos/${TURNO_ID}`, { intencao: "avaliar", turno_id: TURNO_ID, resposta: "talvez" }))).toEqual({ avaliacao: "indisponivel" });
    expect(api.POST).toHaveBeenCalledTimes(2);
  });
});

describe("reabertura por atraso conforme a origem da vaga", () => {
  const REGRA_NORMAL = "Conta como falta para Pessoa Sintética, e a vaga volta a ser oferecida a outros profissionais.";
  const REGRA_DIRETA =
    "Conta como falta para Pessoa Sintética. A posição volta a ficar aberta, mas não é oferecida a outros profissionais: você pode chamar outra pessoa ou publicar para todos.";
  const REABERTA_NORMAL = "Vaga reaberta. A falta foi registrada, e a posição voltou a ser oferecida.";
  const REABERTA_DIRETA = "Vaga reaberta. A falta foi registrada, e a posição ficou aberta só para você chamar outra pessoa ou publicar para todos.";

  /** A tela com o que o loader leu; `origem` ausente é a vaga como o servidor a manda hoje. */
  async function tela(origem: string | undefined, actionData?: unknown, { restam = 240, ...mudancas }: { restam?: number; confirmado_em?: string | null } = {}) {
    const base = turno(mudancas);
    servidor({ [CASA_A]: [{ ...base, vaga: { ...base.vaga, fim_em: minutosAtras(-restam), ...(origem ? { origem } : {}) } }] });
    const loaderData = await carregarTurno(argumentos(`/casa/turnos/${TURNO_ID}`));
    const Stub = createRoutesStub([{ path: "/casa/turnos/t", Component: () => createElement(TurnoDaCasa, { loaderData, actionData } as never) }]);
    return renderToStaticMarkup(createElement(Stub, { initialEntries: ["/casa/turnos/t"] }));
  }

  /** O que a action devolve com os campos escondidos que a própria tela pôs no formulário de reabrir. */
  async function reabrir(html: string, servidorDisse = { falta: true, reaberta: true }) {
    const formulario = html.split("</form>").find((trecho) => trecho.includes('value="reabrir"')) ?? "";
    const campos = Object.fromEntries([...formulario.matchAll(/<input type="hidden" name="([^"]+)" value="([^"]+)"/g)].map((m) => [String(m[1]), String(m[2])]));
    api.POST.mockResolvedValueOnce(resposta(200, { posicao_id: POSICAO_ID, ...servidorDisse, nova_posicao_id: null }));
    return agirNoTurno(argumentos(`/casa/turnos/${TURNO_ID}`, campos));
  }

  it.each([undefined, "publicacao"])("vaga normal (origem %s): pergunta e resultado de sempre", async (origem) => {
    const antes = await tela(origem);
    expect(antes).toContain(REGRA_NORMAL);
    expect(antes).not.toContain(REGRA_DIRETA);
    const depois = await tela(origem, await reabrir(antes));
    expect(depois).toContain(REABERTA_NORMAL);
    expect(depois).not.toContain(REABERTA_DIRETA);
  });

  it("vaga direta: pergunta e resultado sem promessa de oferta", async () => {
    const antes = await tela("chamada_direta");
    expect(antes).toContain(REGRA_DIRETA);
    expect(antes).not.toContain(REGRA_NORMAL);
    const depois = await tela("chamada_direta", await reabrir(antes));
    expect(depois).toContain(REABERTA_DIRETA);
    expect(depois).not.toContain(REABERTA_NORMAL);
  });

  // `inicio_em` é 20 minutos atrás: 22 é o aceite a 2 minutos do início; 35, no limite da Regra 4; 40, antes dele.
  it.each([undefined, "chamada_direta"])("aceite em cima da hora (origem %s): não fala em falta, nem antes nem depois", async (origem) => {
    for (const minutos of [22, 34.9]) {
      const antes = await tela(origem, undefined, { confirmado_em: minutosAtras(minutos) });
      expect(antes).toContain("Pessoa Sintética aceitou em cima da hora, então não conta como falta.");
      expect(antes).not.toContain("Conta como falta");
      const depois = await tela(origem, await reabrir(antes, { falta: false, reaberta: true }), { confirmado_em: minutosAtras(minutos) });
      expect(depois).toMatch(/Vaga reaberta.*Não conta como falta para o profissional\./);
      expect(depois).not.toMatch(/falta foi registrada|Falta registrada/);
    }
    for (const confirmado_em of [minutosAtras(40), null]) expect(await tela(origem, undefined, { confirmado_em })).toContain("Conta como falta para Pessoa Sintética");
  });

  it("na última hora do turno, diz antes do toque que a vaga não reabre", async () => {
    const antes = await tela(undefined, undefined, { restam: 59 });
    expect(antes).toContain("Conta como falta para Pessoa Sintética. Resta menos de 1 hora de turno, então a vaga não reabre.");
    expect(antes).toContain("Encerrar o turno</button>");
    expect(antes).not.toContain("Reabrir");
    expect(await tela(undefined, await reabrir(antes, { falta: true, reaberta: false }), { restam: 59 })).toContain("Falta registrada. Falta menos de 1 hora para o fim do turno, e a vaga não foi reaberta.");
    expect(await tela(undefined, await reabrir(antes, { falta: false, reaberta: false }), { restam: 59 })).toContain("Turno encerrado. Não conta como falta");
  });

  it("a tela diz a falta que o servidor registrou, mesmo que esperasse outra", async () => {
    const depois = await tela(undefined, await reabrir(await tela(undefined), { falta: false, reaberta: true }));
    expect(depois).toContain("Não conta como falta para o profissional.");
    expect(depois).not.toContain(REABERTA_NORMAL);
  });
});

describe("cancelar só este profissional", () => {
  const daqui = (horas: number) => minutosAtras(-60 * horas);
  const futuro = (mudancas: object = {}) => turno({ vaga: { ...turno().vaga, inicio_em: daqui(30), fim_em: daqui(34) }, ...mudancas });
  const podeCancelar = async (item: unknown) => {
    servidor({ [CASA_A]: [item] });
    return ((await carregarTurno(argumentos(`/casa/turnos/${TURNO_ID}?casa=${CASA_A}`))) as { turno: { podeCancelar: boolean } }).turno.podeCancelar;
  };

  it("aparece só antes do início, sem chegada, no turno confirmado e com a chave ligada", async () => {
    expect(await podeCancelar(futuro())).toBe(true);
    expect(await podeCancelar(turno())).toBe(false);
    expect(await podeCancelar(futuro({ checkin_em: minutosAtras(1) }))).toBe(false);
    expect(await podeCancelar(futuro({ estado: "cancelada" }))).toBe(false);
    chave.ligada = false;
    expect(await podeCancelar(futuro())).toBe(false);
  });

  const cancelar = (motivo: string) => agirNoTurno(argumentos(`/casa/turnos/${TURNO_ID}?casa=${CASA_A}`, { intencao: "cancelar", posicao_id: POSICAO_ID, motivo }));

  it("cancela a posição desta pessoa, e não a vaga", async () => {
    api.POST.mockResolvedValue(resposta(200, { falta: false }));
    expect(await cancelar(" Mudou a escala ")).toEqual({ cancelamento: "cancelado" });
    expect(api.POST).toHaveBeenCalledExactlyOnceWith("/rpc/cancelar_posicao", expect.objectContaining({ body: { posicao_id: POSICAO_ID, motivo: "Mudou a escala" } }));
  });

  it("com a chave desligada, o envio feito à mão não cancela nada", async () => {
    chave.ligada = false;
    api.POST.mockResolvedValue(resposta(200, { falta: false }));
    expect(await cancelar("Mudou a escala")).toEqual({ cancelamento: "indisponivel" });
    expect(api.POST).not.toHaveBeenCalled();
  });

  it.each([
    [422, { code: "campo_invalido", details: "motivo" }, { cancelamento: "motivo_recusado", motivo: "Mudou a escala" }],
    [409, { code: "posicao_nao_cancelavel" }, { cancelamento: "nao_cancelavel" }],
    [403, { code: "sem_permissao" }, { cancelamento: "sem_permissao" }],
    [404, { code: "nao_encontrado" }, { cancelamento: "nao_encontrada" }],
    [403, {}, { cancelamento: "sem_permissao", duvida: true }],
    [500, {}, { cancelamento: "indisponivel", duvida: true }],
  ])("recusa %i do servidor vira a frase certa", async (status, corpo, esperado) => {
    api.POST.mockResolvedValue(resposta(status, corpo));
    expect(await cancelar("Mudou a escala")).toEqual(esperado);
  });

  it("motivo curto nem vai ao servidor; sessão vencida manda entrar", async () => {
    expect(await cancelar(" a ")).toEqual({ cancelamento: "motivo_curto", motivo: " a " });
    expect(api.POST).not.toHaveBeenCalled();
    api.POST.mockResolvedValue(resposta(401, {}));
    await expect(cancelar("Mudou a escala")).rejects.toHaveProperty("status", 302);
  });
});

describe("turno cancelado, do lado da casa", () => {
  async function telas(mudancas: Record<string, unknown>) {
    servidor({ [CASA_A]: [turno({ estado: "cancelada", ...mudancas })] });
    const ficha = await carregarTurno(argumentos(`/casa/turnos/${TURNO_ID}`));
    const lista = await carregarLista(argumentos("/casa/turnos"));
    const html = (Componente: unknown, loaderData: unknown) => {
      const Stub = createRoutesStub([{ path: "/", Component: () => createElement(Componente as never, { loaderData } as never) }]);
      return renderToStaticMarkup(createElement(Stub, { initialEntries: ["/"] }));
    };
    return [html(TurnoDaCasa, ficha), html(TurnosDaCasa, lista)];
  }

  it.each([
    ["sem chegada", {}],
    ["a caminho", { a_caminho_em: minutosAtras(30) }],
    ["chegada sem confirmar", { checkin_em: minutosAtras(10), checkin_tipo: "manual" }],
  ])("%s: não diz o que a casa ainda esperaria, nem chama a pessoa de confirmada", async (_nome, mudancas) => {
    for (const html of await telas(mudancas)) {
      expect(html).toContain("Cancelado");
      expect(html).not.toContain("check-in");
      expect(html).not.toContain("a caminho");
      expect(html).not.toContain("Falta confirmar");
      expect(html).not.toContain("Profissional confirmado");
      expect(html).not.toContain(">Chegada<");
    }
  });

  it("o que já foi registrado continua à vista, e o turno que vale segue como antes", async () => {
    for (const html of await telas({ verificacao: "verificado", checkin_em: minutosAtras(10) })) expect(html).toContain("Presença verificada.");
    const [ficha] = await telas({ estado: "confirmada" });
    expect(ficha).toContain("Profissional confirmado");
    expect(ficha).toContain("Ainda não fez o check-in.");
  });
});
