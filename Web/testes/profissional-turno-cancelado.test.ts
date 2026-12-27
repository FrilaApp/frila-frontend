/**
 * Escolhido e depois cancelado: o contrato mantém a candidatura `aceita`, e é o turno que diz se está de pé. A vaga e
 * "Minhas candidaturas" diziam "escolhido", e a pessoa podia ir trabalhar à toa. Dados sintéticos.
 */
import { createElement, type ComponentType } from "react";
import { renderToStaticMarkup } from "react-dom/server";
import { createMemoryRouter, RouterContextProvider, RouterProvider } from "react-router";
import { beforeEach, describe, expect, it, vi } from "vitest";

import { contextoDaSessao } from "../app/contexto";
import Candidaturas, { loader as carregarCandidaturas } from "../app/rotas/profissional/candidaturas";
import Vaga, { loader as carregarVaga } from "../app/rotas/profissional/vaga";
import { textos } from "../app/textos/pt-BR";

const api = vi.hoisted(() => ({ GET: vi.fn(), POST: vi.fn() }));
vi.mock("../app/servidor/deste-ambiente", () => ({ apiDoUsuario: () => api }));
vi.mock("../app/servidor/eventos", () => ({ registrarEvento: vi.fn() }));

const VAGA = "1665487f-92ca-4bd6-b0cb-d7f9f0ca9f6e";
const TURNO = "9a8b7c6d-5e4f-4a3b-8c2d-1e0f0b8a7c6d";
const ok = (data: unknown) => ({ data, response: new Response(null, { status: 200 }) });
const fora = () => ({ error: { code: "x" }, response: new Response(null, { status: 503 }) });
const resumo = { id: VAGA, funcao: "garçom", regiao_administrativa: "Gama", inicio_em: "2026-12-26T22:00:00Z", fim_em: "2026-12-27T02:00:00Z", valor_centavos: 15000 };
const detalhe = {
  ...resumo, funcao: { nome: "garçom" }, estabelecimento: { id: "c", nome: "Casa Sintética" }, inclusos: {}, local: "Rua 1", responsavel_local: "Gerente", modo: "selecao", posicoes_abertas: 0, estado: "cancelada", oculta: false, distancia_km: null,
};
const candidatura = (estado = "aceita") => ({ id: "ca", vaga: resumo, estado, criada_em: "2026-12-20T12:00:00Z", turno_id: estado === "aceita" ? TURNO : null });
const turno = (estado: string, causa: string | null = null) => ({ id: TURNO, vaga: resumo, estado, cancelamento: causa ? { causa, falta: false, cancelada_em: "2026-12-24T12:00:00Z" } : null });

function servidor(turnos: unknown, estado?: string) {
  api.GET.mockReset().mockImplementation(async (rota: string) => (rota === "/rpc/minhas_candidaturas" ? ok([candidatura(estado)]) : rota === "/rpc/meus_turnos" ? turnos : ok(detalhe)));
}
async function abrir(tela: unknown, loader: unknown) {
  const context = new RouterContextProvider();
  context.set(contextoDaSessao, { acesso: "t", usuarioId: "u", email: "p@example.com", visitante: null });
  const loaderData = await (loader as (a: never) => Promise<unknown>)({ context, params: { vagaId: VAGA }, request: new Request("https://frilabr.com/app/x") } as never);
  const roteador = createMemoryRouter([{ path: "/", element: createElement(tela as ComponentType<never>, { loaderData } as never) }]);
  const html = renderToStaticMarkup(createElement(RouterProvider, { router: roteador }));
  roteador.dispose();
  return html;
}
const naVaga = () => abrir(Vaga, carregarVaga);
const naLista = () => abrir(Candidaturas, carregarCandidaturas);
const [tv, tc] = [textos.profissional.vaga.suaCandidatura, textos.profissional.candidaturas.estado];

describe("candidatura aceita com o turno", () => {
  beforeEach(() => servidor(ok([turno("confirmada")])));

  it("de pé: escolhido", async () => {
    expect(await naVaga()).toContain(tv.aceita);
    expect(await naLista()).toContain(`>${tc.aceita}<`);
  });

  it.each([
    ["estabelecimento", "cancelada_pela_casa"],
    ["profissional", "cancelada_por_voce"],
    ["reabertura_por_atraso", "cancelada_por_atraso"],
    ["no_show_sem_checkin", "cancelada_sem_checkin"],
    ["outro", "cancelada"],
  ] as const)("cancelado (%s): diz que foi cancelado e quem cancelou, traz link para o turno e não diz escolhido", async (causa, situacao) => {
    servidor(ok([turno("cancelada", causa)]));
    const [vaga, lista] = [await naVaga(), await naLista()];
    expect(vaga).toContain(tv[situacao]);
    expect(vaga).not.toContain(tv.aceita);
    expect(vaga).toContain(`/turnos/${TURNO}`);
    expect(lista).toContain(`>${tc[situacao]}<`);
    expect(lista).not.toContain(`>${tc.aceita}<`);
  });

  it("sem candidatura (ex.: urgência) e vaga cancelada pela casa: mostra o link para o turno cancelado", async () => {
    api.GET.mockReset().mockImplementation(async (rota: string) =>
      rota === "/rpc/minhas_candidaturas" ? ok([]) : rota === "/rpc/meus_turnos" ? ok([turno("cancelada", "estabelecimento")]) : ok({ ...detalhe, modo: "urgencia" }),
    );
    const vaga = await naVaga();
    expect(vaga).not.toContain(tv.aceita);
    expect(vaga).toContain(`/turnos/${TURNO}`);
  });

  it.each([["o servidor não respondeu", fora()], ["o turno não veio na lista", ok([])]])("%s: não afirma, manda conferir em Meus turnos", async (_caso, turnos) => {
    servidor(turnos);
    expect(await naVaga()).toContain(tv.aceita_sem_conferir);
    expect(await naLista()).toContain(`>${tc.aceita_sem_conferir}<`);
  });

  it("sem candidatura aceita, os turnos nem são pedidos", async () => {
    servidor(ok([]), "pendente");
    expect(await naVaga()).toContain(tv.pendente);
    expect(await naLista()).toContain(tc.pendente);
    expect(api.GET.mock.calls.some(([rota]) => rota === "/rpc/meus_turnos")).toBe(false);
  });
});
