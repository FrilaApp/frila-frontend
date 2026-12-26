/**
 * A denúncia aberta da vaga diz qual vaga, só onde o Worker tem `VAGA_ID_NA_DENUNCIA` (o servidor antigo recusa o
 * parâmetro, e a denúncia inteira se perderia). Sem a chave, o pedido é o de sempre. Dados sintéticos.
 */
import { createElement, type ComponentType } from "react";
import { renderToStaticMarkup } from "react-dom/server";
import { createMemoryRouter, RouterContextProvider, RouterProvider } from "react-router";
import { beforeEach, describe, expect, it, vi } from "vitest";

import { contextoDaSessao } from "../app/contexto";
import Denunciar, { action as denunciar, loader as carregar } from "../app/rotas/profissional/denunciar";

const api = vi.hoisted(() => ({ GET: vi.fn(), POST: vi.fn() }));
const chaveDoWorker = vi.hoisted(() => ({ ligada: false }));
vi.mock("../app/servidor/deste-ambiente", () => ({ apiDoUsuario: () => api, avisoDoBloqueioLigado: () => false, vagaNaDenunciaLigada: () => chaveDoWorker.ligada }));

const CASA = "0b8a7c6d-5e4f-4a3b-8c2d-1e0f9a8b7c6d";
const VAGA = "9a8b7c6d-5e4f-4a3b-8c2d-1e0f0b8a7c6d";
const CHAVE = "11111111-2222-4333-8444-555555555555";
const DE_SEMPRE = { alvo_tipo: "estabelecimento", alvo_id: CASA, turno_id: null, motivo: "outro", relato: "relato com detalhes", chave: CHAVE };
const campos = { alvo: CASA, turno: "", chave: CHAVE, motivo: "outro", relato: "relato com detalhes" };

const argumentos = (url: string, dados: Record<string, string> | null) => {
  const context = new RouterContextProvider();
  context.set(contextoDaSessao, { acesso: "token-sintetico", usuarioId: "u1", email: "p@example.com", visitante: null });
  const request = dados ? new Request(url, { method: "POST", headers: { Origin: "https://frilabr.com" }, body: new URLSearchParams(dados) }) : new Request(url);
  return { request, context, params: {}, url: new URL(url), matches: [] } as never;
};
const enviar = (dados: Record<string, string>) => denunciar(argumentos("https://frilabr.com/app/denunciar", dados));
const enviados = () => api.POST.mock.calls.filter(([rota]) => rota === "/rpc/denunciar").map(([, pedido]) => pedido.body as object);

beforeEach(() => {
  chaveDoWorker.ligada = false;
  api.POST.mockReset().mockResolvedValue({ data: { ocorrencia_id: "6f1c2a4e-2b7d-4c5e-9a1f-3d2e1c0b9a88", prazo_resposta_ate: null }, response: new Response() });
});

it("sem a chave, o pedido é o de sempre, mesmo com a vaga no formulário", async () => {
  await enviar({ ...campos, vaga: VAGA });
  expect(enviados()).toStrictEqual([DE_SEMPRE]);
});

it("com a chave, vai a vaga; repetir com a mesma chave de envio leva a mesma", async () => {
  chaveDoWorker.ligada = true;
  api.POST.mockRejectedValueOnce(new TypeError("Network connection lost."));
  await enviar({ ...campos, vaga: VAGA });
  await enviar({ ...campos, vaga: VAGA });
  expect(enviados()).toStrictEqual([{ ...DE_SEMPRE, vaga_id: VAGA }, { ...DE_SEMPRE, vaga_id: VAGA }]);
});

it.each([
  ["sem vaga (turno, chamada, perfil)", {}],
  ["vaga vazia", { vaga: "" }],
  ["vaga que não é um identificador", { vaga: "../x" }],
])("com a chave e %s: o pedido é o de sempre", async (_caso, extra) => {
  chaveDoWorker.ligada = true;
  await enviar({ ...campos, ...extra });
  expect(enviados()).toStrictEqual([DE_SEMPRE]);
});

describe("a tela", () => {
  const desenhar = async (endereco: string, actionData?: object) => {
    const loaderData = await carregar(argumentos(endereco, null));
    const elemento = createElement(Denunciar as unknown as ComponentType<Record<string, unknown>>, { loaderData, actionData });
    const roteador = createMemoryRouter([{ path: "*", element: elemento }], { initialEntries: ["/denunciar"] });
    return renderToStaticMarkup(createElement(RouterProvider, { router: roteador }));
  };
  const escondido = `name="vaga" value="${VAGA}"`;

  it("guarda a vaga do endereço no formulário, também depois de um envio sem resposta", async () => {
    const endereco = `https://frilabr.com/app/denunciar?alvo=${CASA}&vaga=${VAGA}`;
    expect(await desenhar(endereco)).toContain(escondido);
    expect(await desenhar(endereco, { duvida: true, chave: CHAVE })).toContain(escondido);
  });

  it("sem vaga no endereço, ou com uma que não é identificador, o formulário não a leva", async () => {
    for (const resto of ["", "&vaga=lixo"]) expect(await desenhar(`https://frilabr.com/app/denunciar?alvo=${CASA}${resto}`)).not.toContain('name="vaga"');
  });
});

it("o link de denúncia do detalhe da vaga diz qual é a vaga", async () => {
  const { default: Vaga } = await import("../app/rotas/profissional/vaga");
  const vaga = { id: VAGA, funcao: "Garçom", casa: "Bar Sintético", casaId: CASA, periodo: "domingo", valor: "R$ 150,00", local: "Rua 1", regiao: "Plano Piloto", distancia: null, responsavel: "Pessoa Sintética", traje: "", observacoes: "", inclusos: [], modo: "urgencia", posicoes: 1, oculta: false, aceitaCandidatura: true };
  const elemento = createElement(Vaga as unknown as ComponentType<Record<string, unknown>>, { loaderData: { estado: "ok", vaga, candidatura: null, turnoId: null, turnoCanceladoId: null } });
  const roteador = createMemoryRouter([{ path: "*", element: elemento }], { initialEntries: ["/vaga"] });
  expect(renderToStaticMarkup(createElement(RouterProvider, { router: roteador }))).toContain(`href="/denunciar?alvo=${CASA}&amp;vaga=${VAGA}"`);
});
