/** Quais telas se atualizam sozinhas, com que intervalo e o que cada uma trata como leitura pela metade. Dados sintéticos. */
import { createElement, type ComponentType } from "react";
import { renderToStaticMarkup } from "react-dom/server";
import { createMemoryRouter, RouterProvider } from "react-router";
import { beforeEach, describe, expect, it, vi } from "vitest";

import { loader as carregarCandidaturas } from "../app/rotas/profissional/candidaturas";
import Candidaturas from "../app/rotas/profissional/candidaturas";
import Chamadas from "../app/rotas/profissional/chamadas";
import Turnos from "../app/rotas/profissional/turnos";
import Vagas from "../app/rotas/profissional/vagas";
import ChamadasDaCasa, { loader as carregarChamadas } from "../app/rotas/contratante/chamadas";
import PainelDaCasa from "../app/rotas/contratante/painel";
import TurnoDaCasa from "../app/rotas/contratante/turno/detalhe";
import TurnosDaCasa from "../app/rotas/contratante/turno/lista";
import VagaDaCasa, { loader as carregarVaga } from "../app/rotas/contratante/vaga";
import { argumentos, ok, recusa } from "./contratante-apoio";

const usar = vi.hoisted(() => vi.fn());
const api = vi.hoisted(() => ({ GET: vi.fn(), POST: vi.fn() }));
vi.mock("../app/pwa/se-atualiza", () => ({ useSeAtualiza: usar }));
vi.mock("cloudflare:workers", () => ({ env: {}, waitUntil: () => undefined }));
vi.mock("../app/servidor/deste-ambiente", async (original) => ({ ...(await original<object>()), apiDoUsuario: () => api }));

const casa = { id: "0a1b2c3d-0000-4000-8000-000000000001", nome: "Bar Sintético" };
const falhou = { estado: "indisponivel" };

type Opcoes = { aCada?: number; envio?: unknown; remendar?: (novo: unknown, antes: unknown) => unknown };
function opcoesDe(Tela: unknown, loaderData: unknown, actionData?: unknown): Opcoes {
  usar.mockClear();
  const rota = createMemoryRouter([{ path: "/", element: createElement(Tela as ComponentType<Record<string, unknown>>, { loaderData, actionData }) }]);
  renderToStaticMarkup(createElement(RouterProvider, { router: rota }));
  rota.dispose();
  expect(usar).toHaveBeenCalledTimes(1);
  return (usar.mock.calls[0]?.[0] ?? {}) as Opcoes;
}

beforeEach(() => api.GET.mockReset());

describe("as telas que se atualizam sozinhas", () => {
  it.each<[string, unknown, unknown]>([
    ["vagas", Vagas, { ...falhou, vagas: [], filtros: { data: null, distanciaMaxKm: null, deslocamento: 0 }, proximo: null }],
    ["candidaturas", Candidaturas, { ...falhou, candidaturas: [] }],
    ["turnos do profissional", Turnos, { ...falhou, turnos: [] }],
    ["chamadas recebidas", Chamadas, { ...falhou, chamadas: [], proximoCursor: null }],
    ["painel", PainelDaCasa, falhou],
    ["vaga da casa", VagaDaCasa, { ...falhou, casaId: casa.id }],
    ["turnos da casa", TurnosDaCasa, { ...falhou, casa: null, outrasCasas: [], turnos: [] }],
    ["chamadas da casa", ChamadasDaCasa, { ...falhou, casa, itens: [], proximoCursor: null, aviso: null }],
  ])("%s: de minuto em minuto", (_nome, Tela, dados) => {
    expect(opcoesDe(Tela, dados).aCada).toBeUndefined();
  });

  type Juntar = (novo: unknown, antes: unknown) => unknown;
  const juntarDe = (Tela: unknown, dados: unknown) => opcoesDe(Tela, dados).remendar as Juntar;

  it("turno da casa, onde se espera na porta: de 30 em 30 segundos", () => {
    expect(opcoesDe(TurnoDaCasa, { ...falhou, casaId: casa.id, turno: null }, { codigo: "482913" })).toMatchObject({ aCada: 30_000, envio: { codigo: "482913" } });
  });

  it("turno da casa: sem conferir o cancelar ou a reabertura, a presença atualiza e o que já se sabia fica", () => {
    const juntar = juntarDe(TurnoDaCasa, { ...falhou, casaId: casa.id, turno: null });
    const antes = { turno: { chegada: null, podeCancelar: true, cancelamentoNaoConferido: false, reaberturaIncerta: false, buscaEncerrada: false, atraso: { pode: true, reabre: true } } };
    const novo = { turno: { chegada: "pendente", podeCancelar: false, cancelamentoNaoConferido: true, reaberturaIncerta: true, buscaEncerrada: false, atraso: { pode: true, reabre: false } } };
    expect(juntar(novo, antes)).toEqual({ turno: { chegada: "pendente", podeCancelar: true, cancelamentoNaoConferido: false, reaberturaIncerta: false, buscaEncerrada: false, atraso: { pode: true, reabre: true } } });
    expect(juntar(antes, antes)).toBeNull();
    expect(juntar({ turno: null }, antes)).toBeNull();
  });

  it("painel: cada vaga guarda a parte boa que tinha, mesmo que outra já viesse faltando", () => {
    const juntar = juntarDe(PainelDaCasa, falhou);
    const antes = { porChamada: { a: { naoLida: true }, b: { naoLida: false, andamento: "antes" } } };
    const novo = { porChamada: { a: { naoLida: false, andamento: "novo" }, b: { naoLida: true } } };
    expect(juntar(novo, antes)).toEqual({ porChamada: { a: { naoLida: false, andamento: "novo" }, b: { naoLida: false, andamento: "antes" } } });
    expect(juntar(antes, antes)).toBeNull();
  });

  it("vaga da casa: os candidatos e a chamada que não vieram ficam como estavam", () => {
    const juntar = juntarDe(VagaDaCasa, { ...falhou, casaId: casa.id });
    const antes = { vaga: 1, candidatos: ["a"], candidatosIndisponiveis: false, porChamada: { naoLida: false } };
    expect(juntar({ vaga: 2, candidatos: null, candidatosIndisponiveis: true, porChamada: { naoLida: true } }, antes)).toEqual({ ...antes, vaga: 2 });
    expect(juntar({ ...antes, vaga: 2 }, antes)).toBeNull();
  });

  it("chamadas da casa: sem o painel, cada chamada no mesmo estado guarda os botões que tinha", () => {
    const juntar = juntarDe(ChamadasDaCasa, { ...falhou, casa, itens: [], proximoCursor: null, aviso: null });
    const item = (id: string, estado: string, pode: boolean) => ({ id, estado, podeChamarOutra: pode, podePublicar: pode });
    const antes = { incompleta: false, itens: [item("1", "Aberta", true), item("2", "Aberta", true)] };
    const novo = { incompleta: true, itens: [item("1", "Aberta", false), item("2", "Aceita", false), item("3", "Aberta", false)] };
    expect(juntar(novo, antes)).toEqual({ incompleta: false, itens: [item("1", "Aberta", true), item("2", "Aceita", false), item("3", "Aberta", false)] });
    expect(juntar(novo, { ...antes, incompleta: true })).toBeNull();
  });

  it("candidaturas diz quando os turnos não vieram, e a situação já lida de uma aceita não volta atrás", async () => {
    const candidatura = { id: "c1", estado: "aceita", turno_id: "t1", vaga: { id: "v1", funcao: "garçom", regiao_administrativa: "Gama", inicio_em: "2099-03-20T18:00:00Z", fim_em: "2099-03-20T23:00:00Z", valor_centavos: 15000 } };
    const ler = async (turnos: unknown) => {
      api.GET.mockImplementation((rota: string) => Promise.resolve(rota === "/rpc/meus_turnos" ? turnos : ok([candidatura])));
      return (await carregarCandidaturas(argumentos("/candidaturas") as never)) as { incompleta?: boolean };
    };
    expect((await ler(recusa(500, "falha_sintetica"))).incompleta).toBe(true);
    expect((await ler(ok([]))).incompleta).toBe(false);
    const juntar = juntarDe(Candidaturas, { ...falhou, candidaturas: [] });
    const de = (...estados: string[]) => ({ candidaturas: estados.map((estado, i) => ({ id: String(i), estado })) });
    const semTurnos = { ...de("aceita_sem_conferir", "aceita_sem_conferir", "pendente"), incompleta: true };
    expect(juntar(semTurnos, de("cancelada_pela_casa", "pendente", "pendente"))).toMatchObject(de("cancelada_pela_casa", "aceita_sem_conferir", "pendente"));
    expect(juntar(semTurnos, de("aceita_sem_conferir", "pendente", "pendente"))).toBeNull();
  });
});

describe("casa sem acesso não é o mesmo que casa que não deu para ler", () => {
  const destino = async (carregar: (args: never) => Promise<unknown>, resposta: unknown) => {
    api.GET.mockResolvedValue(resposta);
    try {
      await carregar({ ...(argumentos("/x?casa=1") as object), params: { vagaId: "v" } } as never);
    } catch (desvio) {
      return (desvio as Response).headers.get("Location");
    }
    return "sem desvio";
  };

  it.each([
    ["chamadas", () => carregarChamadas],
    ["vaga", () => carregarVaga],
  ])("%s: a falha leva a marca, e a perda do vínculo não", async (_tela, carregar) => {
    expect(await destino(carregar() as never, recusa(500, "falha_sintetica"))).toBe("/painel?falha=1");
    expect(await destino(carregar() as never, ok([]))).toBe("/painel");
  });
});
