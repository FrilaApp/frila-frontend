/** "de 1 turno", e não "de 1 turnos", no perfil do profissional e nos candidatos da vaga (D08). Dados sintéticos. */
import { createElement } from "react";
import { renderToStaticMarkup } from "react-dom/server";
import { createMemoryRouter, RouterProvider } from "react-router";
import { expect, it, vi } from "vitest";

import Perfil, { loader as carregarPerfil } from "../app/rotas/contratante/profissional";
import Vaga, { loader as carregarVaga } from "../app/rotas/contratante/vaga";
import { argumentos, CASA, ok } from "./contratante-apoio";

const api = vi.hoisted(() => ({ GET: vi.fn(), POST: vi.fn() }));
vi.mock("../app/servidor/deste-ambiente", () => ({ pararDeProcurarLigado: () => false, apiDoUsuario: () => api, fotoDoProfissional: async () => null }));

const PESSOA = "5d1c2b3a-4e5f-4a6b-8c7d-000000000001";
const VAGA = "1665487f-92ca-4bd6-b0cb-d7f9f0ca9f6e";

/** As duas telas para quem tem `n` turnos considerados. */
async function telas(n: number) {
  const pessoa = { id: PESSOA, tipo: "profissional", nome: "Ana Sintética", reputacao: { positivas: 0, total: 0, taxa_comparecimento: 1, turnos_considerados: n, turnos_realizados: n } };
  const vaga = { id: VAGA, funcao: "garçom", local: "Rua 1", regiao_administrativa: "Gama", inicio_em: "2027-01-10T22:00:00Z", fim_em: "2027-01-11T02:00:00Z", valor_centavos: 15000 };
  const respostas: Record<string, unknown> = {
    "/rpc/perfil_publico": pessoa,
    "/rpc/meus_estabelecimentos": [{ id: CASA, nome: "Bar", papel: "administrador" }],
    "/rpc/painel_estabelecimento": { estabelecimento_id: CASA, checkins_pendentes: [], vagas: [{ vaga, modo: "selecao", estado: "publicada", oculta: false, alerta_vaga_vazia: false, candidatos_pendentes: 1, posicoes: [] }] },
    "/rpc/candidatos_da_vaga": [{ candidatura_id: PESSOA, profissional: pessoa, criada_em: "2026-12-24T12:00:00Z" }],
  };
  api.GET.mockImplementation(async (rota: string) => ok(respostas[rota]));
  const abrir = async (tela: unknown, loader: unknown, params: object) => {
    const loaderData = await (loader as (a: never) => Promise<unknown>)({ ...(argumentos("/x") as object), params } as never);
    const roteador = createMemoryRouter([{ path: "/", element: createElement(tela as never, { loaderData } as never) }]);
    const html = renderToStaticMarkup(createElement(RouterProvider, { router: roteador }));
    roteador.dispose();
    return html;
  };
  return [await abrir(Perfil, carregarPerfil, { profissionalId: PESSOA }), await abrir(Vaga, carregarVaga, { vagaId: VAGA })];
}

it("um turno no singular, dois no plural, nas duas telas", async () => {
  for (const html of await telas(1)) {
    expect(html).toContain("Compareceu a 100% de 1 turno");
    expect(html).not.toContain("de 1 turnos");
  }
  for (const html of await telas(2)) expect(html).toContain("Compareceu a 100% de 2 turnos");
});
