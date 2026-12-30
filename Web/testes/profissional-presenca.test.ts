import { createElement, type ComponentType } from "react";
import { renderToStaticMarkup } from "react-dom/server";
import { createMemoryRouter, RouterContextProvider, RouterProvider } from "react-router";
import { beforeEach, describe, expect, it, vi } from "vitest";

import { contextoDaSessao } from "../app/contexto";
import { distanciaEmMetros } from "../app/rotas/profissional/localizacao";
import DetalheDoTurno, { action as agirNoTurno, loader as carregarTurno } from "../app/rotas/profissional/turno";
import { criarApi } from "../app/servidor/api";
import { distanciaDoFormulario, marcarChegada, marcarSaida, validarCodigo } from "../app/servidor/profissional/presenca";
import { profissionalTurno } from "../app/textos/profissional-turno";

const ambiente = { url: "https://exemplo.supabase.co", chavePublicavel: "sb_publishable_teste" };
const TURNO_ID = "9a8b7c6d-5e4f-4a3b-8c2d-1e0f0b8a7c6d";
const registro = (verificacao: string) => ({ turno_id: TURNO_ID, tipo: "manual", verificacao, registrado_em: "x", distancia_m: 30 });

function apiQueResponde(resposta: () => Response | Promise<Response>) {
  const pedidos: Request[] = [];
  const api = criarApi(ambiente, {
    token: "token-do-usuario",
    fetch: async (entrada, inicio) => {
      pedidos.push(new Request(entrada, inicio));
      return resposta();
    },
  });
  return { api, pedidos };
}
const recusa = (status: number, code: string, details: string | null = null) => () =>
  Response.json({ code, message: code, details, hint: null }, { status });

describe("presença (servidor)", () => {
  it("chegada: manda só turno, distância e a hora do servidor; nada de sinais nem coordenada", async () => {
    const { api, pedidos } = apiQueResponde(() => Response.json({ ...registro("pendente"), codigo_exigido: true, codigo_disponivel: true }));
    const antes = Date.now();
    expect(await marcarChegada(api, TURNO_ID, 30)).toEqual({ ok: true, verificado: false });
    const corpo = (await pedidos[0]?.json()) as Record<string, unknown>;
    expect(Object.keys(corpo).sort()).toEqual(["distancia_m", "registrado_em", "turno_id"]);
    expect(corpo.distancia_m).toBe(30);
    expect(Date.parse(String(corpo.registrado_em))).toBeGreaterThanOrEqual(antes - 1000);
    expect(new URL(pedidos[0]?.url ?? "").pathname).toBe("/rest/v1/rpc/fazer_checkin");
  });

  it("sem posição, a distância vai nula (o servidor decide)", async () => {
    const { api, pedidos } = apiQueResponde(() => Response.json(registro("pendente")));
    await marcarChegada(api, TURNO_ID, null);
    expect(((await pedidos[0]?.json()) as { distancia_m: unknown }).distancia_m).toBeNull();
  });

  it("código: valida com a distância; presença verificada", async () => {
    const { api, pedidos } = apiQueResponde(() => Response.json(registro("verificado")));
    expect(await validarCodigo(api, TURNO_ID, "482913", 20)).toEqual({ ok: true, verificado: true });
    expect(await pedidos[0]?.json()).toEqual({ turno_id: TURNO_ID, codigo: "482913", distancia_m: 20 });
  });

  it("código torto nem sai", async () => {
    const { api, pedidos } = apiQueResponde(() => Response.json({}));
    expect(await validarCodigo(api, TURNO_ID, "12ab", 20)).toEqual({ ok: false, motivo: "codigo_invalido" });
    expect(pedidos).toHaveLength(0);
  });

  it("traduz cada recusa do contrato", async () => {
    const casos: Array<[() => Response, string]> = [
      [recusa(422, "sem_localizacao"), "sem_localizacao"],
      [recusa(422, "fora_do_raio"), "fora_do_raio"],
      [recusa(422, "codigo_invalido"), "codigo_invalido"],
      [recusa(409, "codigo_bloqueado"), "codigo_bloqueado"],
      [recusa(422, "fora_da_janela"), "fora_da_janela"],
      [recusa(422, "registro_no_futuro"), "fora_da_janela"],
      [recusa(409, "vaga_encerrada", "posicao_cancelada"), "turno_cancelado"],
      [recusa(409, "checkin_pendente"), "checkin_pendente"],
      [recusa(404, "nao_encontrado"), "nao_encontrado"],
      [recusa(503, "x"), "indisponivel"],
    ];
    for (const [resposta, motivo] of casos) {
      expect(await validarCodigo(apiQueResponde(resposta).api, TURNO_ID, "482913", 20), motivo).toEqual({ ok: false, motivo });
    }
    expect(await marcarSaida(apiQueResponde(recusa(409, "checkin_pendente")).api, TURNO_ID, null)).toEqual({
      ok: false,
      motivo: "checkin_pendente",
    });
  });

  it("distância do formulário: só metros inteiros; o resto vira nulo", () => {
    expect(distanciaDoFormulario("42")).toBe(42);
    for (const torto of ["", "-3", "1.5", "abc", null]) expect(distanciaDoFormulario(torto), String(torto)).toBeNull();
  });

  it("distância entre dois pontos, em metros", () => {
    const casa = { latitude: -15.7942, longitude: -47.8822 };
    expect(distanciaEmMetros(casa, casa)).toBe(0);
    // 0,00045° de latitude ≈ 50 m
    expect(distanciaEmMetros(casa, { latitude: -15.79465, longitude: -47.8822 })).toBe(50);
  });
});

const api = vi.hoisted(() => ({ GET: vi.fn(), POST: vi.fn() }));
vi.mock("../app/servidor/deste-ambiente", () => ({ apiDoUsuario: () => api }));
const argumentos = (dados: Record<string, string>, logado = true) => {
  const context = new RouterContextProvider();
  context.set(contextoDaSessao, logado ? { acesso: "token-sintetico", usuarioId: "u1", email: "p@example.com", visitante: null } : null);
  const url = `https://frilabr.com/app/turnos/${TURNO_ID}`;
  const request = new Request(url, { method: "POST", headers: { Origin: "https://frilabr.com" }, body: new URLSearchParams(dados) });
  return { request, context, params: { turnoId: TURNO_ID }, url: new URL(url), matches: [] } as never;
};
const ok = (corpo: unknown) => ({ data: corpo, response: new Response(null, { status: 200 }) });

const turnoSemChegada = { id: TURNO_ID, checkin_em: null, verificacao: "pendente" };
beforeEach(() => {
  api.POST.mockReset();
  // Antes de enviar a chegada, o turno é relido: aqui, ele existe e não tem chegada.
  api.GET.mockResolvedValue(ok([turnoSemChegada]));
});

describe("tela do turno: presença", () => {
  it("sem sessão, nada sai", async () => {
    await expect(agirNoTurno(argumentos({ intencao: "chegar", turno_id: TURNO_ID }, false))).rejects.toHaveProperty("status", 302);
    expect(api.POST).not.toHaveBeenCalled();
  });

  it("chegar → código → encerrar", async () => {
    api.POST.mockResolvedValueOnce(ok(registro("pendente")));
    expect(await agirNoTurno(argumentos({ intencao: "chegar", turno_id: TURNO_ID, distancia_m: "30" }))).toEqual({ presenca: "chegada" });
    expect(api.POST.mock.calls[0]?.[1].body).toMatchObject({ turno_id: TURNO_ID, distancia_m: 30 });
    api.POST.mockResolvedValueOnce(ok(registro("verificado")));
    expect(await agirNoTurno(argumentos({ intencao: "validar", turno_id: TURNO_ID, codigo: " 482913 ", distancia_m: "" }))).toEqual({
      presenca: "verificada",
    });
    expect(api.POST.mock.calls[1]?.[1].body).toEqual({ turno_id: TURNO_ID, codigo: "482913", distancia_m: null });
    api.POST.mockResolvedValueOnce(ok(registro("verificado")));
    expect(await agirNoTurno(argumentos({ intencao: "encerrar", turno_id: TURNO_ID, distancia_m: "30" }))).toEqual({ presenca: "saida" });
    expect(api.POST.mock.calls[2]?.[0]).toBe("/rpc/fazer_checkout");
  });

  it.each([
    ["chegar", "/rpc/fazer_checkin"],
    ["encerrar", "/rpc/fazer_checkout"],
  ])("%s sem posição (sem JavaScript, ou tocado antes de a página carregar): pergunta antes, e só sai com a escolha da pessoa", async (intencao, caminho) => {
    for (const distancia of [{ distancia_m: "" }, { distancia_m: "abc" }, {}, { distancia_m: "", sem_localizacao: "talvez" }]) {
      expect(await agirNoTurno(argumentos({ intencao, turno_id: TURNO_ID, ...(distancia as Record<string, string>) }))).toEqual({ semPosicao: intencao, presenca: "indisponivel" });
    }
    expect(api.POST).not.toHaveBeenCalled();
    api.POST.mockResolvedValueOnce(ok(registro("pendente")));
    expect(await agirNoTurno(argumentos({ intencao, turno_id: TURNO_ID, distancia_m: "", sem_localizacao: "sim" }))).toHaveProperty("presenca");
    expect(api.POST).toHaveBeenCalledOnce();
    expect(api.POST.mock.calls[0]?.[0]).toBe(caminho);
    expect(api.POST.mock.calls[0]?.[1].body).toMatchObject({ distancia_m: null });
  });

  it("a escolha de registrar sem localização não vale para a nova chegada: ela apagaria a distância da chegada boa", async () => {
    expect(await agirNoTurno(argumentos({ intencao: "chegar", de_novo: "sim", turno_id: TURNO_ID, distancia_m: "", sem_localizacao: "sim" }))).toEqual({ presenca: "sem_localizacao", deNovo: true });
    expect(api.POST).not.toHaveBeenCalled();
  });

  it("recusa do servidor vira o aviso da presença", async () => {
    api.POST.mockResolvedValueOnce({ error: { code: "fora_do_raio" }, response: new Response(null, { status: 422 }) });
    expect(await agirNoTurno(argumentos({ intencao: "validar", turno_id: TURNO_ID, codigo: "482913", distancia_m: "80" }))).toEqual({
      presenca: "fora_do_raio",
    });
  });
});

describe("tela do turno: tocou em Cheguei longe do local ou cedo demais", () => {
  const instante = (horas: number) => new Date(Date.now() + horas * 3_600_000).toISOString();
  const turno = {
    id: TURNO_ID, posicao_id: "p", valor_acordado_centavos: 15000, estado: "confirmada", pode_avaliar: false, a_caminho_em: null, checkin_em: instante(0), checkout_em: null, verificacao: "pendente",
    vaga: { funcao: "garçom", local: "Rua 1", regiao_administrativa: "Gama", inicio_em: instante(0.5), fim_em: instante(5), ponto: { latitude: -15.79, longitude: -47.88 } },
    contraparte: { id: "c", nome: "Casa Sintética" },
  };
  async function tela(mudancas: Record<string, unknown> = {}, actionData?: { presenca: string }) {
    api.GET.mockResolvedValue(ok([{ ...turno, ...mudancas }]));
    const loaderData = await carregarTurno(argumentos({}));
    const roteador = createMemoryRouter([{ path: "/", element: createElement(DetalheDoTurno as unknown as ComponentType<never>, { loaderData, actionData } as never) }]);
    const html = renderToStaticMarkup(createElement(RouterProvider, { router: roteador }));
    roteador.dispose();
    return html.split("</form>").filter((formulario) => formulario.includes('name="intencao" value="chegar"'));
  }

  it("com o código pendente, a chegada pode ser registrada de novo, com nova leitura da distância", async () => {
    const [deNovo, ...outros] = await tela();
    expect(outros).toEqual([]);
    expect(deNovo).toContain(profissionalTurno.chegarDeNovo);
    expect(deNovo).toContain('name="distancia_m"');
    expect(deNovo).toContain(`name="turno_id" value="${TURNO_ID}"`);
  });

  it("depois do fim do turno o botão some: o servidor recusaria por fora do horário", async () => {
    expect(await tela({ vaga: { ...turno.vaga, inicio_em: instante(-5), fim_em: instante(-0.1) } })).toEqual([]);
  });

  it("some depois da saída, quando a casa já pode gerar o código e com o código bloqueado; nos outros avisos, fica", async () => {
    expect(await tela({ checkout_em: instante(0) })).toEqual([]);
    for (const presenca of ["chegada", "codigo_bloqueado"]) expect(await tela({}, { presenca }), presenca).toEqual([]);
    for (const presenca of ["chegada_sem_codigo", "codigo_invalido", "sem_localizacao"]) expect(await tela({}, { presenca }), presenca).toHaveLength(1);
  });

  it("de novo sem localização: não vai ao servidor, para não apagar a chegada boa, e diz por quê", async () => {
    const [deNovo] = await tela();
    expect(deNovo).toContain('name="de_novo" value="sim"');
    for (const distancia_m of ["", "abc"]) {
      expect(await agirNoTurno(argumentos({ intencao: "chegar", de_novo: "sim", turno_id: TURNO_ID, distancia_m }))).toEqual({ presenca: "sem_localizacao", deNovo: true });
    }
    expect(api.POST).not.toHaveBeenCalled();
    // A primeira chegada pode ir sem distância, se a pessoa escolher: ela registra a hora, e a casa confirma à mão.
    api.GET.mockResolvedValue(ok([turnoSemChegada]));
    api.POST.mockResolvedValueOnce(ok({ ...registro("pendente"), codigo_exigido: true }));
    await agirNoTurno(argumentos({ intencao: "chegar", turno_id: TURNO_ID, distancia_m: "", sem_localizacao: "sim" }));
    expect(api.POST).toHaveBeenCalledTimes(1);
  });

  it("chegada que não libera o código (longe): não manda digitar o código; perto, manda", async () => {
    const chegar = async (mudancas: Record<string, unknown>) => {
      api.POST.mockResolvedValueOnce(ok({ ...registro("pendente"), codigo_exigido: true, ...mudancas }));
      return agirNoTurno(argumentos({ intencao: "chegar", de_novo: "sim", turno_id: TURNO_ID, distancia_m: "5000" }));
    };
    expect(await chegar({})).toEqual({ presenca: "chegada_sem_codigo", deNovo: true });
    expect(await chegar({ codigo_disponivel: false })).toEqual({ presenca: "chegada_sem_codigo", deNovo: true });
    expect(await chegar({ codigo_disponivel: true })).toEqual({ presenca: "chegada", deNovo: true });
    const aviso = profissionalTurno.presenca.chegada_sem_codigo;
    expect(aviso).toContain(profissionalTurno.chegarDeNovo);
    expect(aviso).not.toMatch(/digite/i);
  });

  it("antes da chegada há um Cheguei só; com a presença confirmada, nenhum", async () => {
    const antes = await tela({ checkin_em: null });
    expect(antes).toHaveLength(1);
    expect(antes[0]).not.toContain(profissionalTurno.chegarDeNovo);
    expect(await tela({ verificacao: "verificado" })).toEqual([]);
  });
});

describe("tela do turno: encerrar só depois do início, e com confirmação", () => {
  const t = profissionalTurno;
  const instante = (horas: number) => new Date(Date.now() + horas * 3_600_000).toISOString();
  async function tela(inicio: number, mudancas: Record<string, unknown> = {}) {
    const vaga = { funcao: "garçom", local: "Rua 1", regiao_administrativa: "Gama", inicio_em: instante(inicio), fim_em: instante(inicio + 5), ponto: null };
    const turno = { id: TURNO_ID, posicao_id: "p", valor_acordado_centavos: 15000, estado: "confirmada", pode_avaliar: false, a_caminho_em: null, checkin_em: instante(0), checkout_em: null, verificacao: "verificado", vaga, contraparte: { id: "c", nome: "Casa Sintética" } };
    api.GET.mockResolvedValue(ok([{ ...turno, ...mudancas }]));
    const loaderData = await carregarTurno(argumentos({}));
    const roteador = createMemoryRouter([{ path: "/", element: createElement(DetalheDoTurno as unknown as ComponentType<never>, { loaderData } as never) }]);
    const html = renderToStaticMarkup(createElement(RouterProvider, { router: roteador }));
    roteador.dispose();
    return html;
  }

  it("antes do início: sem o botão, com a explicação, e a presença confirmada continua à vista", async () => {
    const html = await tela(0.5);
    expect(html).not.toContain('value="encerrar"');
    expect(html).toContain(t.encerrarDepois);
    expect(html).toContain(t.presencaConfirmada);
    // "Neste toque, a web lê a sua localização" só com um botão que a lê.
    expect(html).not.toContain(t.sobreALocalizacao);
    expect(await tela(-0.1)).toContain(t.sobreALocalizacao);
  });

  it("depois do início: o primeiro toque só abre a confirmação, que diz que não dá para desfazer", async () => {
    const html = await tela(-0.1);
    const confirmacao = /<details>(.*?)<\/details>/s.exec(html)?.[1] ?? "";
    expect(confirmacao).toMatch(new RegExp(`^<summary[^>]*>${t.encerrar}</summary><form`));
    expect(confirmacao).toContain('value="encerrar"');
    expect(confirmacao).toContain(t.regraDoEncerrar);
    expect(confirmacao).toMatch(new RegExp(`<button[^>]*aria-describedby="regra-do-encerrar"[^>]*>${t.encerrarAgora}</button>`));
    expect(html.match(/value="encerrar"/g)).toHaveLength(1);
    expect(html).not.toContain(t.encerrarDepois);
  });

  it("quem já saiu, quem não chegou e o turno cancelado não veem nem o botão nem a explicação", async () => {
    for (const mudancas of [{ checkout_em: instante(0) }, { checkin_em: null, verificacao: "pendente" }, { estado: "cancelada" }]) {
      for (const inicio of [0.5, -0.1]) expect(await tela(inicio, mudancas)).not.toMatch(new RegExp(`value="encerrar"|${t.encerrarDepois}`));
    }
  });

  it("recusa por horário na saída tem texto próprio; na chegada, continua o dela", async () => {
    const recusou = (details: string | null) => apiQueResponde(recusa(422, "fora_da_janela", details)).api;
    expect(await marcarSaida(recusou("antes_do_inicio"), TURNO_ID, 20)).toEqual({ ok: false, motivo: "saida_antes_do_inicio" });
    expect(await marcarSaida(recusou(null), TURNO_ID, 20)).toEqual({ ok: false, motivo: "saida_fora_da_janela" });
    expect(await marcarChegada(recusou("antes_do_inicio"), TURNO_ID, 20)).toEqual({ ok: false, motivo: "fora_da_janela" });
    for (const motivo of ["saida_antes_do_inicio", "saida_fora_da_janela"] as const) expect(t.presenca[motivo]).not.toMatch(/1 hora antes/);
  });
});
