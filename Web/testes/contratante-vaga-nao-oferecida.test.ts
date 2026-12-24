/**
 * D32: a vaga aberta que o servidor já não oferece a ninguém. Lugar comum sai no início do turno; o reaberto por atraso,
 * 1 hora antes do fim (`privado.posicao_candidatavel`, no servidor). Dados sintéticos.
 */
import { createElement } from "react";
import { renderToStaticMarkup } from "react-dom/server";
import { createRoutesStub } from "react-router";
import { expect, it, vi } from "vitest";

import Painel, { loader as carregarPainel } from "../app/rotas/contratante/painel";
import VagaDaCasa, { loader as carregarVaga } from "../app/rotas/contratante/vaga";
import { textos } from "../app/textos/pt-BR";
import { argumentos, CASA, ok } from "./contratante-apoio";

const api = vi.hoisted(() => ({ GET: vi.fn(), POST: vi.fn() }));
vi.mock("../app/servidor/deste-ambiente", () => ({ apiDoUsuario: () => api, profissionaisDaCasaLigado: () => false }));

const VAGA = "b027f000-0000-4000-8000-0000000000d1";
const FRASE = "Esta vaga não está mais sendo oferecida.";
const { situacao, alertaVagaVazia } = textos.contratante.painel;
const lugar = (estado: string, nome?: string, causa?: string) => ({
  id: crypto.randomUUID(), estado, profissional: nome ? { nome } : null, turno_id: nome ? crypto.randomUUID() : null, verificacao: null, em_atraso: false, a_caminho_em: null,
  cancelamento: causa ? { causa, falta: true, motivo: null, cancelada_em: new Date().toISOString() } : null,
});
const ABERTA = lugar("aberta");
const QUEM_FALTOU = lugar("cancelada", "Bia", "reabertura_por_atraso");
const daqui = (horas: number) => new Date(Date.now() + horas * 3_600_000).toISOString();

/** O painel e a vaga de um turno que começou há `comecou` horas e acaba daqui a `acaba`, só com o texto. */
async function telas(posicoes: unknown[], comecou: number, acaba: number, origem?: string) {
  const vaga = { id: VAGA, funcao: "garçom", local: "Rua 1", regiao_administrativa: "Gama", inicio_em: daqui(-comecou), fim_em: daqui(acaba), valor_centavos: 15000, origem };
  const vagas = [{ vaga, modo: "urgencia", estado: "publicada", oculta: false, alerta_vaga_vazia: true, candidatos_pendentes: 0, posicoes }];
  api.GET.mockImplementation(async (rota: string) =>
    ok(rota === "/rpc/meus_estabelecimentos" ? [{ id: CASA, nome: "Bar", papel: "administrador" }] : rota === "/rpc/minhas_chamadas" ? { itens: [], proximo_cursor: null } : { estabelecimento_id: CASA, vagas, checkins_pendentes: [] }),
  );
  const abrir = (tela: unknown, loaderData: unknown) =>
    renderToStaticMarkup(createElement(createRoutesStub([{ path: "/", Component: () => createElement(tela as never, { loaderData } as never) }]), { initialEntries: ["/"] }));
  return {
    painel: abrir(Painel, await carregarPainel(argumentos("/painel"))),
    vaga: abrir(VagaDaCasa, await carregarVaga({ ...(argumentos("/x") as object), params: { vagaId: VAGA } } as never)),
  };
}

it.each([
  ["lugar comum que ninguém pegou, com o turno já começado", [ABERTA], 0.1, 5],
  ["lugar reaberto por atraso, a menos de 1 hora do fim", [QUEM_FALTOU, ABERTA], 3, 0.9],
  ["o servidor já tirou o lugar vazio", [lugar("cancelada")], 3, 0.5],
  ["quem estava no lugar saiu e ele não reabriu", [QUEM_FALTOU], 3, 0.5],
])("%s, sem ninguém confirmado: Encerrada, com a frase, uma vez em cada tela", async (_caso, posicoes, comecou, acaba) => {
  const { painel, vaga } = await telas(posicoes, comecou, acaba);
  expect(painel).toContain(`${situacao.encerrada} (1)`);
  for (const tela of [painel, vaga]) {
    expect(tela.split(FRASE)).toHaveLength(2);
    expect(tela).toContain("Encerrada");
    expect(tela).not.toMatch(/Aberta|0 de \d/);
    // "Começa em breve e ainda tem lugar vazio" seria o contrário.
    expect(tela).not.toContain(alertaVagaVazia);
  }
});

it.each([
  ["antes do início", [ABERTA], -0.1, 5],
  ["lugar reaberto por atraso, a mais de 1 hora do fim", [QUEM_FALTOU, ABERTA], 1, 1.1],
])("%s ela ainda é oferecida: segue Aberta, sem a frase", async (_caso, posicoes, comecou, acaba) => {
  const { painel, vaga } = await telas(posicoes, comecou, acaba);
  expect(painel).toContain(`${situacao.publicada} (1)`);
  for (const tela of [painel, vaga]) {
    expect(tela).toContain("Aberta");
    expect(tela).not.toContain(FRASE);
    expect(tela).toContain(alertaVagaVazia);
  }
});

it("com gente no turno e um lugar vazio: não diz Encerrada, e a frase fica no lugar vazio", async () => {
  const { painel, vaga } = await telas([lugar("confirmada", "Ana"), ABERTA], 1, 4);
  for (const tela of [painel, vaga]) {
    expect(tela).not.toContain("Encerrada");
    expect(tela).toContain("1 de 2 confirmados");
    expect(tela.split(FRASE)).toHaveLength(2);
  }
  const vazio = vaga.split("<li").find((item) => item.includes("Ninguém ainda")) ?? "";
  expect(vazio).toContain(FRASE);
  expect(vazio).not.toContain("Aberta");
});

it("com gente no turno e o lugar vazio já retirado: a frase aparece mesmo sem o lugar na lista", async () => {
  const { painel, vaga } = await telas([lugar("confirmada", "Ana"), QUEM_FALTOU], 3, 0.5);
  for (const tela of [painel, vaga]) {
    expect(tela).not.toContain("Encerrada");
    expect(tela.split(FRASE)).toHaveLength(2);
  }
});

it("vaga só por chamada continua com as frases dela", async () => {
  const { painel, vaga } = await telas([ABERTA], 1, 4, "chamada_direta");
  for (const tela of [painel, vaga]) expect(tela).not.toContain(FRASE);
});
