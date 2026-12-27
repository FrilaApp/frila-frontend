/**
 * A vaga antiga perdeu o endereço ou quem recebe: o servidor recusa com `422 campo_obrigatorio`, e repetir nunca
 * adianta. A frase é a dos apps e leva a publicar uma vaga nova. Dados sintéticos.
 */
import { createElement, type ComponentType } from "react";
import { renderToStaticMarkup } from "react-dom/server";
import { createMemoryRouter, RouterProvider } from "react-router";
import { beforeEach, describe, expect, it, vi } from "vitest";

import Chamadas, { action as agirNasChamadas } from "../app/rotas/contratante/chamadas";
import VagaDaCasa, { action as agirNaVaga } from "../app/rotas/contratante/vaga";
import { argumentos, CASA, CHAVE, ok, recusa } from "./contratante-apoio";

const api = vi.hoisted(() => ({ GET: vi.fn(), POST: vi.fn() }));
vi.mock("../app/servidor/deste-ambiente", () => ({ pararDeProcurarLigado: () => false, apiDoUsuario: () => api }));

const FRASE = "Esta vaga ficou sem o endereço ou sem o nome de quem recebe. Publique uma vaga nova.";
const VAGA = "1665487f-92ca-4bd6-b0cb-d7f9f0ca9f6e";
const naVaga = (campos: Record<string, string>) =>
  agirNaVaga({ ...(argumentos(`/painel/vagas/${VAGA}`, { casa: CASA, chave: CHAVE, ...campos }) as object), params: { vagaId: VAGA } } as never);
const nasChamadas = () => agirNasChamadas(argumentos("/casa/chamadas", { intencao: "publicar", casa: CASA, vaga_id: VAGA, chave: CHAVE }));
const amanha = () => new Date(Date.now() + 2 * 86_400_000).toISOString().slice(0, 10);
const GESTOS: [string, () => Record<string, string>][] = [
  ["repetir em outro dia", () => ({ intencao: "repetir", dia: amanha(), inicio: "18:00", fim: "23:00" })],
  ["republicar os lugares que sobraram", () => ({ intencao: "restantes" })],
  ["publicar para todos", () => ({ intencao: "publicar" })],
];

beforeEach(() => {
  api.GET.mockReset().mockResolvedValue(ok([]));
  api.POST.mockReset();
});

describe.each(["local", "responsavel_local"])("o servidor não acha %s", (campo) => {
  it.each(GESTOS)("na vaga, ao %s: a frase dos apps, e não 'tente de novo'", async (_gesto, campos) => {
    api.POST.mockResolvedValue(recusa(422, "campo_obrigatorio", campo));
    expect(await naVaga(campos())).toMatchObject({ erro: FRASE });
  });

  it("nas chamadas, ao publicar para todos: o mesmo motivo", async () => {
    api.POST.mockResolvedValue(recusa(422, "campo_obrigatorio", campo));
    expect(await nasChamadas()).toEqual({ falha: "sem_endereco_ou_responsavel" });
  });
});

it("outro campo obrigatório não vira falta de endereço", async () => {
  api.POST.mockResolvedValue(recusa(422, "campo_obrigatorio", "funcao_id"));
  for (const [, campos] of GESTOS) expect((await naVaga(campos())) as { erro: string }).not.toMatchObject({ erro: FRASE });
  expect(await nasChamadas()).toEqual({ falha: "indisponivel" });
});

const desenhar = (tela: unknown, loaderData: object, actionData: object) => {
  const elemento = createElement(tela as ComponentType<Record<string, unknown>>, { loaderData, actionData });
  const roteador = createMemoryRouter([{ path: "*", element: elemento }], { initialEntries: ["/tela"] });
  return renderToStaticMarkup(createElement(RouterProvider, { router: roteador }));
};

it("nas chamadas, a recusa leva a publicar uma vaga nova", () => {
  const loaderData = { casa: { id: CASA, nome: "Bar Sintético" }, estado: "ok", itens: [], proximoCursor: null, aviso: null };
  const pagina = desenhar(Chamadas, loaderData, { falha: "sem_endereco_ou_responsavel" });
  expect(pagina).toContain(FRASE);
  expect(pagina).toContain(`href="/painel/publicar?casa=${CASA}"`);
  expect(desenhar(Chamadas, loaderData, { falha: "indisponivel" })).not.toContain("/painel/publicar");
});

it("na vaga, a recusa leva a publicar uma vaga nova", async () => {
  const painel = {
    estabelecimento_id: CASA,
    checkins_pendentes: [],
    vagas: [{
      vaga: { id: VAGA, funcao: "garçom", local: "Rua 1", regiao_administrativa: "Gama", inicio_em: "2026-11-26T22:00:00Z", fim_em: "2026-11-27T02:30:00Z", valor_centavos: 13000 },
      modo: "urgencia", estado: "encerrada", oculta: false, alerta_vaga_vazia: false, candidatos_pendentes: 0, posicoes: [],
    }],
  };
  api.GET.mockImplementation(async (caminho: string) =>
    caminho === "/rpc/meus_estabelecimentos" ? ok([{ id: CASA, nome: "Bar Sintético", papel: "administrador" }]) : caminho === "/rpc/painel_estabelecimento" ? ok(painel) : caminho === "/rpc/vagas_chamadas_da_casa" ? ok([]) : recusa(500),
  );
  const { loader } = await import("../app/rotas/contratante/vaga");
  const loaderData = await loader({ ...(argumentos(`/painel/vagas/${VAGA}?casa=${CASA}`) as object), params: { vagaId: VAGA } } as never);
  const pagina = desenhar(VagaDaCasa, loaderData as object, { erro: FRASE, onde: "repetir", chave: CHAVE });
  expect(pagina).toContain(FRASE);
  expect(pagina).toContain(`href="/painel/publicar?casa=${CASA}"`);
  expect(desenhar(VagaDaCasa, loaderData as object, { erro: "Outra recusa.", onde: "repetir", chave: CHAVE })).not.toContain("Publicar uma vaga nova");
});
