/** Quais telas se atualizam sozinhas, com que intervalo e o que cada uma trata como leitura pela metade. Dados sintéticos. */
import { createElement, type ComponentType } from "react";
import { renderToStaticMarkup } from "react-dom/server";
import { createMemoryRouter, RouterProvider } from "react-router";
import { beforeEach, describe, expect, it, vi } from "vitest";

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

type Opcoes = { aCada?: number; envio?: unknown };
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

  it("turno da casa, onde se espera na porta: de 30 em 30 segundos", () => {
    expect(opcoesDe(TurnoDaCasa, { ...falhou, casaId: casa.id, turno: null }, { codigo: "482913" })).toMatchObject({ aCada: 30_000, envio: { codigo: "482913" } });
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
