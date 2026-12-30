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
import ChamadasDaCasa from "../app/rotas/contratante/chamadas";
import PainelDaCasa from "../app/rotas/contratante/painel";
import TurnoDaCasa from "../app/rotas/contratante/turno/detalhe";
import TurnosDaCasa from "../app/rotas/contratante/turno/lista";
import VagaDaCasa from "../app/rotas/contratante/vaga";
import { argumentos, ok, recusa } from "./contratante-apoio";

const usar = vi.hoisted(() => vi.fn());
const api = vi.hoisted(() => ({ GET: vi.fn(), POST: vi.fn() }));
vi.mock("../app/pwa/se-atualiza", () => ({ useSeAtualiza: usar }));
vi.mock("cloudflare:workers", () => ({ env: {}, waitUntil: () => undefined }));
vi.mock("../app/servidor/deste-ambiente", async (original) => ({ ...(await original<object>()), apiDoUsuario: () => api }));

const casa = { id: "0a1b2c3d-0000-4000-8000-000000000001", nome: "Bar Sintético" };
const falhou = { estado: "indisponivel" };

type Opcoes = { aCada?: number; envio?: unknown; incompleta?: (dados: unknown) => boolean };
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

  it("turno da casa, onde se espera na porta: de 30 em 30 segundos, e sabe o que ficou sem conferir", () => {
    const opcoes = opcoesDe(TurnoDaCasa, { ...falhou, casaId: casa.id, turno: null }, { codigo: "482913" });
    expect(opcoes).toMatchObject({ aCada: 30_000, envio: { codigo: "482913" } });
    expect(opcoes.incompleta?.({ turno: { cancelamentoNaoConferido: true } })).toBe(true);
    expect(opcoes.incompleta?.({ turno: { reaberturaIncerta: true } })).toBe(true);
    expect(opcoes.incompleta?.({ turno: { cancelamentoNaoConferido: false } })).toBe(false);
    expect(opcoes.incompleta?.({ turno: null })).toBe(false);
  });

  it("painel e vaga da casa sabem quando as chamadas ou os candidatos não vieram", () => {
    const painel = opcoesDe(PainelDaCasa, falhou).incompleta;
    expect(painel?.({ porChamada: { a: { naoLida: false }, b: { naoLida: true } } })).toBe(true);
    expect(painel?.({ porChamada: { a: { naoLida: false } } })).toBe(false);
    const vaga = opcoesDe(VagaDaCasa, { ...falhou, casaId: casa.id }).incompleta;
    expect(vaga?.({ candidatosIndisponiveis: true })).toBe(true);
    expect(vaga?.({ porChamada: { naoLida: true } })).toBe(true);
    expect(vaga?.({ candidatosIndisponiveis: false, porChamada: null })).toBe(false);
  });

  it("candidaturas diz quando os turnos, de onde vem a situação da aceita, não vieram", async () => {
    const candidatura = { id: "c1", estado: "aceita", turno_id: "t1", vaga: { id: "v1", funcao: "garçom", regiao_administrativa: "Gama", inicio_em: "2099-03-20T18:00:00Z", fim_em: "2099-03-20T23:00:00Z", valor_centavos: 15000 } };
    const ler = async (turnos: unknown) => {
      api.GET.mockImplementation((rota: string) => Promise.resolve(rota === "/rpc/meus_turnos" ? turnos : ok([candidatura])));
      return (await carregarCandidaturas(argumentos("/candidaturas") as never)) as { incompleta?: boolean };
    };
    const semTurnos = await ler(recusa(500, "falha_sintetica"));
    const comTurnos = await ler(ok([]));
    expect(semTurnos.incompleta).toBe(true);
    expect(comTurnos.incompleta).toBe(false);
    const incompleta = opcoesDe(Candidaturas, { ...falhou, candidaturas: [] }).incompleta;
    expect([incompleta?.(semTurnos), incompleta?.(comTurnos)]).toEqual([true, false]);
  });
});
