/**
 * O turno cujo endereço não aparece, na tela e no envio. Os casos têm código (P1, P2…); o que cada um prova está fora do
 * repositório. Dados sintéticos.
 */
import { act, createElement, type ComponentType } from "react";
import { renderToStaticMarkup } from "react-dom/server";
import { createMemoryRouter, RouterProvider } from "react-router";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";

import DetalheDoTurno, { action as agirNoTurno, loader as carregarTurno } from "../app/rotas/profissional/turno";
import { ENDERECO_QUE_NAO_APARECE, MARCAS_DE_TEXTO } from "../app/servidor/removido";
import { profissionalTurno as t } from "../app/textos/profissional-turno";
import { argumentos, ok, recusa } from "./contratante-apoio";
import { criarJanela } from "./dom-minimo";

const api = vi.hoisted(() => ({ GET: vi.fn(), POST: vi.fn() }));
vi.mock("cloudflare:workers", () => ({ env: {}, waitUntil: () => undefined }));
vi.mock("../app/servidor/deste-ambiente", () => ({ apiDoUsuario: () => api }));
vi.mock("../app/servidor/eventos", () => ({ registrarEvento: () => undefined }));

const ID = "7b84c3e2-8e3b-4f9e-a0e2-1a2b3c4d5e6f";
const PONTO = { latitude: -15.79, longitude: -47.88 };
const instante = (horas: number) => new Date(Date.now() + horas * 3_600_000).toISOString();
const turno = (local: string, mudancas: Record<string, unknown> = {}) => ({
  id: ID, posicao_id: "p", valor_acordado_centavos: 15000, estado: "confirmada", pode_avaliar: false, a_caminho_em: null, checkin_em: null, checkout_em: null, verificacao: "pendente",
  vaga: { funcao: "garçom", local, regiao_administrativa: "Gama", inicio_em: instante(-0.5), fim_em: instante(5), ponto: PONTO },
  contraparte: { id: "c", nome: "Casa Sintética" },
  ...mudancas,
});
const chegou = { checkin_em: instante(0) };
const enviar = (dados: Record<string, string>) => agirNoTurno({ ...(argumentos(`/turnos/${ID}`, { turno_id: ID, ...dados }) as object), params: { turnoId: ID } } as never);

async function tela(local: string, mudancas: Record<string, unknown> = {}, actionData?: unknown) {
  api.GET.mockResolvedValue(ok([turno(local, mudancas)]));
  const loaderData = await carregarTurno({ ...(argumentos(`/turnos/${ID}`) as object), params: { turnoId: ID } } as never);
  const roteador = createMemoryRouter([{ path: "/", element: createElement(DetalheDoTurno as unknown as ComponentType<Record<string, unknown>>, { loaderData, actionData }) }]);
  const html = renderToStaticMarkup(createElement(RouterProvider, { router: roteador }));
  roteador.dispose();
  const presenca = /<section[\s\S]*<\/section>/.exec(html)?.[0] ?? "";
  const formularios = presenca.split("</form>").slice(0, -1);
  const novaChegada = formularios.find((f) => f.includes('name="de_novo"'));
  return { turno: (loaderData as { turno: { semEndereco: boolean; ponto: unknown } }).turno, html, formularios, novaChegada, texto: presenca.replace(/<[^>]+>/g, " ") };
}
/** Palavras que essa tela não mostra. */
const PALAVRAS_FORA_DA_TELA = /distância|longe|localização|posição|mais perto/i;
const SEM_LOCALIZACAO = 'name="sem_localizacao" value="sim"';

beforeEach(() => {
  api.GET.mockReset();
  api.POST.mockReset();
});

describe.each([ENDERECO_QUE_NAO_APARECE])("P1", (local) => {
  it("P2", async () => {
    const vista = await tela(local);
    expect(vista.turno).toMatchObject({ semEndereco: true, ponto: null });
    expect(vista.formularios).toHaveLength(1);
    expect(vista.formularios[0]).toContain(SEM_LOCALIZACAO);
    expect(vista.texto).not.toMatch(PALAVRAS_FORA_DA_TELA);
  });

  it("P3", async () => {
    const vista = await tela(local, chegou);
    const [codigo, saida, ...outros] = vista.formularios;
    expect(outros).toEqual([]);
    expect(codigo).toContain('name="intencao" value="validar"');
    expect(saida).toContain('name="intencao" value="encerrar"');
    expect(saida).toContain(SEM_LOCALIZACAO);
    expect(vista.html).not.toContain(t.chegarDeNovo);
    expect(vista.texto).not.toMatch(PALAVRAS_FORA_DA_TELA);
  });
});

const pendente = { verificacao: "pendente" };

describe("P4", () => {
  it("P5", async () => {
    api.GET.mockResolvedValue(ok([turno(ENDERECO_QUE_NAO_APARECE)]));
    api.POST.mockResolvedValue(ok(pendente));
    await enviar({ intencao: "chegar", distancia_m: "", sem_localizacao: "sim" });
    await enviar({ intencao: "validar", codigo: "482913", distancia_m: "" });
    await enviar({ intencao: "encerrar", distancia_m: "", sem_localizacao: "sim" });
    expect(api.POST.mock.calls.map(([rota, opcoes]) => [rota, (opcoes as { body: { distancia_m: unknown } }).body.distancia_m])).toEqual([
      ["/rpc/fazer_checkin", null],
      ["/rpc/validar_codigo_checkin", null],
      ["/rpc/fazer_checkout", null],
    ]);
  });

  it("P6", async () => {
    api.POST.mockResolvedValue(ok({ verificacao: "verificado" }));
    const resposta = await enviar({ intencao: "validar", codigo: "482913", distancia_m: "" });
    expect(resposta).toEqual({ presenca: "verificada" });
    expect((await tela(ENDERECO_QUE_NAO_APARECE, { ...chegou, verificacao: "verificado" }, resposta)).texto).toContain(t.presencaConfirmada);
  });

  it("P7", async () => {
    api.POST.mockResolvedValue(recusa(422, "sem_localizacao"));
    const resposta = await enviar({ intencao: "validar", codigo: "482913", distancia_m: "" });
    expect(resposta).toEqual({ presenca: "sem_localizacao" });
    const vista = await tela(ENDERECO_QUE_NAO_APARECE, chegou, resposta);
    expect(vista.texto).toContain(t.semEndereco.peloCodigo);
    expect(vista.texto).not.toMatch(PALAVRAS_FORA_DA_TELA);
    expect(vista.texto).not.toContain("tente de novo");
    expect(vista.html).not.toContain('aria-invalid="true"');
  });

  it("P8", async () => {
    api.GET.mockResolvedValue(ok([turno(ENDERECO_QUE_NAO_APARECE)]));
    api.POST.mockResolvedValue(ok({ verificacao: "pendente", codigo_exigido: true, codigo_disponivel: false }));
    const resposta = await enviar({ intencao: "chegar", distancia_m: "", sem_localizacao: "sim" });
    expect(resposta).toEqual({ presenca: "chegada_sem_codigo" });
    const vista = await tela(ENDERECO_QUE_NAO_APARECE, chegou, resposta);
    expect(vista.html).toContain(t.semEndereco.chegada);
    expect(vista.html).not.toContain(t.presenca.chegada_sem_codigo);
    expect(vista.html).not.toContain(t.chegarDeNovo);
  });
});

describe("P9", () => {
  it("P10", async () => {
    const antes = await tela("Rua 1");
    expect(antes.turno).toMatchObject({ semEndereco: false, ponto: PONTO });
    expect(antes.texto).toContain(t.sobreALocalizacao);
    expect(antes.formularios[0]).not.toContain(SEM_LOCALIZACAO);
    const depois = await tela("Rua 1", chegou);
    expect(depois.html).toContain(t.chegarDeNovo);
    expect(depois.texto).toContain(t.semCodigo);
    expect(depois.formularios.join()).not.toContain(SEM_LOCALIZACAO);
  });

  it.each(["sem_localizacao", "fora_do_raio"] as const)("P11: %s", async (presenca) => {
    expect((await tela("Rua 1", chegou, { presenca })).texto).toContain(t.presenca[presenca]);
  });
});

const OUTRAS_MARCAS = [...MARCAS_DE_TEXTO].filter((marca) => marca !== ENDERECO_QUE_NAO_APARECE);

describe("P12", () => {
  it("P13", () => expect(OUTRAS_MARCAS.length).toBeGreaterThan(0));

  it.each([null, "", "   ", "\t\t", ...OUTRAS_MARCAS])("P14: %j", async (local) => {
    const antes = await tela(local as string);
    expect(antes.turno).toMatchObject({ semEndereco: false, ponto: PONTO });
    expect(antes.texto).toContain(t.sobreALocalizacao);
    expect(antes.formularios[0]).not.toContain(SEM_LOCALIZACAO);
    const depois = await tela(local as string, chegou);
    expect(depois.novaChegada).toContain('name="distancia_m"');
  });
});

const ha = (minutos: number) => ({ checkin_em: instante(-minutos / 60) });
const semDistancia = { checkin_distancia_m: null };
const comDistancia = { checkin_distancia_m: 20 };
const RECUSA_DA_CHEGADA = 'name="depois_da_recusa" value="sim"';

describe("P15", () => {
  it.each([
    ["c1", { ...ha(5), ...semDistancia }],
    ["c2", { ...ha(40), ...semDistancia }],
    ["c3", { ...ha(5), ...comDistancia }],
    ["c4", { ...ha(16), ...comDistancia }],
  ])("P16: %s", async (_caso, chegada) => {
    const vista = await tela(ENDERECO_QUE_NAO_APARECE, chegada);
    expect(vista.novaChegada).toBeUndefined();
    expect(vista.texto).toContain(t.semEndereco.semCodigo);
  });

  it.each(["chegada", "chegada_sem_codigo", "sem_localizacao", "codigo_invalido", "codigo_bloqueado", "indisponivel"])("P17: %s", async (presenca) => {
    expect((await tela(ENDERECO_QUE_NAO_APARECE, { ...ha(40), ...semDistancia }, { presenca })).novaChegada).toBeUndefined();
  });

  it("P18", async () => {
    api.POST.mockResolvedValue(recusa(409, "checkin_pendente"));
    const resposta = await enviar({ intencao: "validar", codigo: "482913", distancia_m: "" });
    const vista = await tela(ENDERECO_QUE_NAO_APARECE, { ...ha(20), ...comDistancia }, resposta);
    expect(vista.formularios[0]).toContain(t.semEndereco.prazoDaChegada);
    expect(vista.html).not.toContain('aria-invalid="true"');
    expect(vista.novaChegada).toContain(SEM_LOCALIZACAO);
    expect(vista.novaChegada).toContain(RECUSA_DA_CHEGADA);
    expect(vista.novaChegada).toContain('name="de_novo" value="sim"');
    expect(vista.novaChegada).toContain(t.semEndereco.ajudaDaNovaChegada);
    expect(vista.texto).not.toMatch(PALAVRAS_FORA_DA_TELA);
  });

  it("P19", async () => {
    const fim = { vaga: { ...turno(ENDERECO_QUE_NAO_APARECE).vaga, inicio_em: instante(-6), fim_em: instante(-0.5) } };
    const vista = await tela(ENDERECO_QUE_NAO_APARECE, { ...ha(300), ...semDistancia, ...fim }, { presenca: "checkin_pendente" });
    expect(vista.formularios[0]).toContain(t.semEndereco.peloCodigo);
    expect(vista.novaChegada).toBeUndefined();
  });

  it("P20", async () => {
    const vista = await tela(ENDERECO_QUE_NAO_APARECE, {}, { presenca: "checkin_pendente" });
    expect(vista.novaChegada).toBeUndefined();
    expect(vista.formularios[0]).toContain('name="intencao" value="chegar"');
  });
});

describe("P21", () => {
  const forjado = { intencao: "chegar", de_novo: "sim", distancia_m: "", sem_localizacao: "sim" };
  const daRecusa = { ...forjado, depois_da_recusa: "sim" };
  const comTurno = (local: string, mudancas: Record<string, unknown>) => {
    api.GET.mockResolvedValue(ok([turno(local, mudancas)]));
    api.POST.mockResolvedValue(ok({ verificacao: "pendente", codigo_exigido: true, codigo_disponivel: true }));
  };
  const recusado = async (envio: Record<string, string>) => {
    expect(await enviar(envio)).toEqual({ presenca: "sem_localizacao", deNovo: true });
    expect(api.POST).not.toHaveBeenCalled();
  };

  it("P22", async () => {
    comTurno(ENDERECO_QUE_NAO_APARECE, { ...ha(20), ...comDistancia });
    expect(await enviar(daRecusa)).toEqual({ presenca: "chegada", deNovo: true });
    expect(api.POST.mock.calls.map(([rota, opcoes]) => [rota, (opcoes as { body: { distancia_m: unknown } }).body.distancia_m])).toEqual([["/rpc/fazer_checkin", null]]);
  });

  it.each([
    ["c5", { ...ha(5), ...semDistancia }],
    ["c6", { ...ha(40), ...semDistancia }],
    ["c7", { ...ha(16), ...comDistancia }],
  ])("P23: %s", async (_caso, chegada) => {
    comTurno(ENDERECO_QUE_NAO_APARECE, chegada);
    await recusado(forjado);
  });

  it.each([
    ["c8", "Rua 1", { ...ha(20), ...semDistancia }],
    ["c9", ENDERECO_QUE_NAO_APARECE, {}],
  ])("P24: %s", async (_caso, local, chegada) => {
    comTurno(local, chegada);
    await recusado(daRecusa);
  });

  it("P25", async () => {
    api.GET.mockResolvedValue(recusa(500, "falha_sintetica"));
    await recusado(daRecusa);
  });
});

describe("P26", () => {
  const chegar = { intencao: "chegar", distancia_m: "", sem_localizacao: "sim" };
  const comTurno = (mudancas: Record<string, unknown>) => {
    api.GET.mockResolvedValue(ok([turno(ENDERECO_QUE_NAO_APARECE, mudancas)]));
    api.POST.mockResolvedValue(ok({ verificacao: "pendente", codigo_exigido: true, codigo_disponivel: false }));
  };

  it.each([
    ["pendente", "ja_registrada"],
    ["verificado", "ja_confirmada"],
  ] as const)("P27: %s", async (verificacao, presenca) => {
    const gravado = { ...ha(3), ...comDistancia, verificacao };
    comTurno(gravado);
    const resposta = await enviar(chegar);
    expect(resposta).toEqual({ presenca });
    expect(api.POST).not.toHaveBeenCalled();
    const vista = await tela(ENDERECO_QUE_NAO_APARECE, gravado, resposta);
    expect(vista.html).toContain(t.presenca[presenca]);
    expect(vista.formularios.join()).not.toContain('name="intencao" value="chegar"');
  });

  it("P28", async () => {
    comTurno({});
    expect(await enviar(chegar)).toEqual({ presenca: "chegada_sem_codigo" });
    expect(api.POST.mock.calls.map(([rota]) => rota)).toEqual(["/rpc/fazer_checkin"]);
  });

  it("P32", async () => {
    api.GET.mockResolvedValue(ok([{ ...turno(ENDERECO_QUE_NAO_APARECE), id: "outro" }]));
    expect(await enviar(chegar)).toEqual({ presenca: "nao_encontrado" });
    expect(api.POST).not.toHaveBeenCalled();
  });

  it("P33", async () => {
    api.GET.mockResolvedValue(recusa(403, "sem_permissao"));
    expect(await enviar(chegar)).toEqual({ presenca: "sem_permissao" });
    expect(api.POST).not.toHaveBeenCalled();
  });

  it("P29", async () => {
    api.GET.mockResolvedValue(recusa(500, "falha_sintetica"));
    expect(await enviar(chegar)).toEqual({ presenca: "indisponivel" });
    expect(api.POST).not.toHaveBeenCalled();
  });
});

/** Com os efeitos de verdade. */
describe("P30", () => {
  afterEach(() => {
    vi.useRealTimers();
    vi.unstubAllGlobals();
  });

  it("P31", async () => {
    api.GET.mockResolvedValue(ok([turno(ENDERECO_QUE_NAO_APARECE, { ...ha(0), ...comDistancia })]));
    const loaderData = await carregarTurno({ ...(argumentos(`/turnos/${ID}`) as object), params: { turnoId: ID } } as never);
    const { janela, documento, corpo } = criarJanela("https://frilabr.com/app/turnos/x", () => {});
    vi.stubGlobal("window", janela);
    vi.stubGlobal("document", documento);
    vi.stubGlobal("IS_REACT_ACT_ENVIRONMENT", true);
    vi.stubGlobal("HTMLIFrameElement", janela.HTMLIFrameElement);
    vi.useFakeTimers();
    const roteador = createMemoryRouter([{ path: "/", element: createElement(DetalheDoTurno as unknown as ComponentType<Record<string, unknown>>, { loaderData, actionData: { presenca: "chegada" } }) }]);
    const { createRoot } = await import("react-dom/client");
    const raiz = createRoot(corpo as unknown as Element);
    await act(async () => raiz.render(createElement(RouterProvider, { router: roteador })));
    expect(corpo.textContent).toContain(t.semEndereco.semCodigo);
    await act(async () => void (await vi.advanceTimersByTimeAsync(16 * 60_000)));
    expect(corpo.textContent).not.toContain(t.chegarDeNovo);
    await act(async () => raiz.unmount());
    roteador.dispose();
  });
});
