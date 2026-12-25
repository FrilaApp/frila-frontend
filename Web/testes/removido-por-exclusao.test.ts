/**
 * D27: quando uma conta é excluída, o servidor troca o endereço e quem recebe por uma marca interna. A tela diz isso em
 * palavras. A marca vale para a casa que encerrou e para a pessoa que publicou e saiu: a frase não diz de quem. Dados sintéticos.
 */
import { createElement } from "react";
import { renderToStaticMarkup } from "react-dom/server";
import { createRoutesStub } from "react-router";
import { expect, it, vi } from "vitest";

import VagaDaCasa, { loader as vagaDaCasa } from "../app/rotas/contratante/vaga";
import Chamada, { loader as chamada } from "../app/rotas/profissional/chamada";
import Turno, { loader as turnoDoProfissional } from "../app/rotas/profissional/turno";
import Vaga, { loader as vagaDoProfissional } from "../app/rotas/profissional/vaga";
import { action as pedirAjuda } from "../app/rotas/suporte";
import { argumentos, CASA, CHAVE, ok } from "./contratante-apoio";

const api = vi.hoisted(() => ({ GET: vi.fn(), POST: vi.fn() }));
vi.mock("cloudflare:workers", () => ({ env: {} }));
vi.mock("../app/servidor/deste-ambiente", () => ({ apiDoUsuario: () => api, pararDeProcurarLigado: () => false }));

const ID = "7b84c3e2-8e3b-4f9e-a0e2-1a2b3c4d5e6f";
const MARCA = "[removido por exclusão de conta]";
const ENDERECO = "Endereço removido, por exclusão de conta · Gama";

function servidor(local: string, responsavel: string, livre: string | null = responsavel) {
  const vaga = { id: ID, funcao: "garçom", local, regiao_administrativa: "Gama", inicio_em: "2099-11-21T21:00:00Z", fim_em: "2099-11-22T01:00:00Z", valor_centavos: 15000 };
  const casa = { id: "c1", tipo: "estabelecimento", nome: "Bar", reputacao: {} };
  const inclusos = { inclui_refeicao: false, inclui_transporte: false, exige_material_proprio: false };
  const respostas: Record<string, unknown> = {
    "/rpc/meus_turnos": [{ id: ID, posicao_id: "p", vaga, contraparte: casa, valor_acordado_centavos: 15000, estado: "confirmada", checkin_em: null, checkout_em: null, verificacao: "pendente", a_caminho_em: null, pode_avaliar: false }],
    "/rpc/detalhe_vaga": { ...vaga, funcao: { id: "f", nome: "garçom" }, estabelecimento: casa, responsavel_local: responsavel, traje: livre, observacoes: livre, posicoes: 1, posicoes_abertas: 1, estado: "publicada", modo: "urgencia", inclusos },
    "/rpc/detalhe_chamada": { ...vaga, ...inclusos, funcao: { nome: "garçom" }, outra_parte: casa, estado: "aceita", expira_em: vaga.inicio_em },
    "/rpc/meus_estabelecimentos": [{ id: CASA, nome: "Bar", papel: "administrador" }],
    "/rpc/painel_estabelecimento": { estabelecimento_id: CASA, checkins_pendentes: [], vagas: [{ vaga, modo: "urgencia", estado: "publicada", oculta: false, alerta_vaga_vazia: false, candidatos_pendentes: 0, posicoes: [] }] },
  };
  api.GET.mockImplementation(async (rota: string) => ok(respostas[rota] ?? []));
}
async function abrir(tela: unknown, loader: unknown, params: Record<string, string>) {
  const loaderData = await (loader as (a: unknown) => Promise<unknown>)({ ...(argumentos("/x") as object), params });
  return renderToStaticMarkup(createElement(createRoutesStub([{ path: "/", Component: () => createElement(tela as never, { loaderData } as never) }]), { initialEntries: ["/"] }));
}
const TELAS: Array<[string, unknown, unknown, Record<string, string>]> = [
  ["turno do profissional", Turno, turnoDoProfissional, { turnoId: ID }],
  ["vaga", Vaga, vagaDoProfissional, { vagaId: ID }],
  ["chamada", Chamada, chamada, { chamadaId: ID }],
  ["vaga da casa", VagaDaCasa, vagaDaCasa, { vagaId: ID }],
];

it.each(TELAS)("%s: diz em palavras que o endereço foi removido; com endereço, mostra o endereço", async (nome, tela, loader, params) => {
  servidor(MARCA, MARCA);
  const removido = await abrir(tela, loader, params);
  expect(removido).not.toContain("[removido");
  expect(removido).toContain(nome === "vaga da casa" ? ENDERECO.replace(" · ", ", ") : ENDERECO);
  servidor("Rua Sintética, 1", "Gerente");
  const normal = await abrir(tela, loader, params);
  expect(normal).toContain("Rua Sintética, 1");
  expect(normal).not.toContain("removido");
});

it("o e-mail de ajuda no turno também não leva a marca interna ao suporte", async () => {
  servidor(MARCA, MARCA);
  api.POST.mockResolvedValue(ok({ ocorrencia_id: ID, prazo_resposta_ate: "2099-11-23T01:00:00Z" }));
  const resposta = await pedirAjuda({ ...(argumentos(`/suporte/${ID}`, { categoria: "atraso", chave: CHAVE }) as object), params: { turnoId: ID } } as never);
  expect(JSON.stringify(resposta)).toContain(`Local: ${ENDERECO}`);
  expect(decodeURIComponent(JSON.stringify(resposta))).not.toContain("[removido");
});

it("na vaga, quem recebe também sai em palavras, e o traje e as observações removidos não aparecem", async () => {
  servidor(MARCA, MARCA);
  const tela = await abrir(Vaga, vagaDoProfissional, { vagaId: ID });
  expect(tela).toContain("Nome removido, por exclusão de conta");
  expect(tela).not.toMatch(/Traje|Observações/);
});

it("nome retirado pela moderação: a vaga diz isso em palavras, e o endereço continua à vista", async () => {
  servidor("Rua Sintética, 1", "[removido pela moderação]", null);
  const tela = await abrir(Vaga, vagaDoProfissional, { vagaId: ID });
  expect(tela).not.toContain("[removido");
  expect(tela).toContain("Nome removido pela moderação");
  expect(tela).toContain("Rua Sintética, 1");
});

it.each(TELAS)("%s: endereço apagado no fim do prazo de guarda também sai em palavras", async (nome, tela, loader, params) => {
  servidor("Expurgado (LGPD)", "Expurgado (LGPD)", null);
  const pagina = await abrir(tela, loader, params);
  expect(pagina).not.toContain("Expurgado");
  expect(pagina).toContain("Endereço removido pelo fim do prazo de guarda");
  if (nome === "vaga") expect(pagina).toContain("Nome removido pelo fim do prazo de guarda");
});
