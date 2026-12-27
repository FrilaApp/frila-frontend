/**
 * D32: a vaga aberta que o servidor já não oferece a ninguém. Lugar comum sai no início do turno; o reaberto por atraso,
 * 1 hora antes do fim (`privado.posicao_candidatavel`, no servidor). Dados sintéticos.
 */
import { createElement } from "react";
import { renderToStaticMarkup } from "react-dom/server";
import { createRoutesStub } from "react-router";
import { describe, expect, it, vi } from "vitest";

import Painel, { loader as carregarPainel } from "../app/rotas/contratante/painel";
import VagaDaCasa, { loader as carregarVaga } from "../app/rotas/contratante/vaga";
import { textos } from "../app/textos/pt-BR";
import { argumentos, CASA, ok } from "./contratante-apoio";

const api = vi.hoisted(() => ({ GET: vi.fn(), POST: vi.fn() }));
vi.mock("../app/servidor/deste-ambiente", () => ({ pararDeProcurarLigado: () => false, apiDoUsuario: () => api, profissionaisDaCasaLigado: () => false }));

const VAGA = "b027f000-0000-4000-8000-0000000000d1";
const FRASE = "Esta vaga não está mais sendo oferecida.";
const DO_LUGAR = "O lugar vazio não está mais sendo oferecido.";
const { situacao, alertaVagaVazia } = textos.contratante.painel;
const lugar = (estado: string, nome?: string, causa?: string) => ({
  id: crypto.randomUUID(), estado, profissional: nome ? { nome } : null, turno_id: nome ? crypto.randomUUID() : null, verificacao: null, em_atraso: false, a_caminho_em: null,
  cancelamento: causa ? { causa, falta: true, motivo: null, cancelada_em: new Date().toISOString() } : null,
});
const ABERTA = lugar("aberta");
const QUEM_FALTOU = lugar("cancelada", "Bia", "reabertura_por_atraso");
const daqui = (horas: number) => new Date(Date.now() + horas * 3_600_000).toISOString();

/** O painel e a vaga de um turno que começou há `comecou` horas e acaba daqui a `acaba`, só com o texto. */
async function telas(posicoes: unknown[], comecou: number, acaba: number, origem?: string, estado = "publicada", emOferta?: number) {
  const vaga = { id: VAGA, funcao: "garçom", local: "Rua 1", regiao_administrativa: "Gama", inicio_em: daqui(-comecou), fim_em: daqui(acaba), valor_centavos: 15000, origem };
  const vagas = [{ vaga, modo: "urgencia", estado, oculta: false, alerta_vaga_vazia: true, candidatos_pendentes: 0, posicoes, ...(emOferta === undefined ? {} : { posicoes_abertas: emOferta }) }];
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
  // D49: "Encerrar o turno" a menos de 1 hora do fim não reabre o lugar, e o servidor deixa a vaga como preenchida até o fim.
  ["a casa encerrou o turno de quem não veio, a menos de 1 hora do fim", [QUEM_FALTOU], 0.3, 0.5, "preenchida"],
  ["o mesmo, na vaga que nasceu de uma chamada", [QUEM_FALTOU], 0.3, 0.5, "preenchida", "chamada_direta"],
])("%s, sem ninguém confirmado: Encerrada, com a frase, uma vez em cada tela", async (_caso, posicoes, comecou, acaba, estado?: string, origem?: string) => {
  const { painel, vaga } = await telas(posicoes, comecou, acaba, origem, estado);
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

it("com gente no turno e um lugar vazio: Em andamento, e a frase fica no lugar vazio", async () => {
  const { painel, vaga } = await telas([lugar("confirmada", "Ana"), ABERTA], 1, 4);
  for (const tela of [painel, vaga]) {
    expect(tela).not.toContain("Encerrada");
    expect(tela).toContain("Em andamento");
    expect(tela).not.toContain("Aberta");
    expect(tela).toContain("1 de 2 confirmados");
    expect(tela.split(DO_LUGAR)).toHaveLength(2);
    // Com gente trabalhando, dizer isso da vaga inteira assustaria a casa.
    expect(tela).not.toContain(FRASE);
  }
  expect(painel).toContain("Em andamento (1)");
  const vazio = vaga.split("<li").find((item) => item.includes("Ninguém ainda")) ?? "";
  expect(vazio).toContain(DO_LUGAR);
  expect(vazio).not.toContain("Aberta");
});

it("com gente no turno e o lugar vazio já retirado: '1 de 1 confirmados' basta, sem falar de um lugar que não aparece", async () => {
  const { painel, vaga } = await telas([lugar("confirmada", "Ana"), QUEM_FALTOU], 3, 0.5);
  for (const tela of [painel, vaga]) {
    expect(tela).toContain("Em andamento");
    expect(tela).toContain("1 de 1 confirmados");
    expect(tela).not.toMatch(/Encerrada|mais sendo oferecid/);
  }
});

it("com gente no turno e dois lugares vazios: o cartão fala no plural, e cada lugar, dele", async () => {
  const { painel, vaga } = await telas([lugar("confirmada", "Ana"), ABERTA, lugar("aberta")], 1, 4);
  expect(painel).toContain("Os lugares vazios não estão mais sendo oferecidos.");
  expect(painel).not.toContain(DO_LUGAR);
  expect(vaga.split(DO_LUGAR)).toHaveLength(3);
});

it("dois lugares vazios, um comum e um reaberto por atraso: a vaga só sai de oferta a 1 hora do fim", async () => {
  // O painel não diz qual dos dois reabriu: enquanto um pode ser aceito, a tela não diz que acabou.
  const doisVazios = [QUEM_FALTOU, ABERTA, lugar("aberta")];
  for (const tela of Object.values(await telas(doisVazios, 1, 1.1))) {
    expect(tela).toContain("Aberta");
    expect(tela).not.toMatch(/Encerrada|não está mais sendo oferecid|não estão mais/);
  }
  for (const tela of Object.values(await telas(doisVazios, 1, 0.9))) {
    expect(tela).toContain("Encerrada");
    expect(tela.split(FRASE)).toHaveLength(2);
  }
});

it("equipe completa com o turno correndo também está Em andamento, sem a frase: não falta ninguém", async () => {
  const { painel, vaga } = await telas([lugar("confirmada", "Ana")], 1, 4, undefined, "preenchida");
  expect(painel).toContain("Em andamento (1)");
  for (const tela of [painel, vaga]) {
    expect(tela).toContain("Em andamento");
    expect(tela).not.toMatch(/Completa|mais sendo oferecid/);
  }
});

it.each([
  ["antes do início, completa", [lugar("confirmada", "Ana")], -1, 5, "preenchida", "Completa"],
  ["lugar reaberto que ainda é oferecido", [lugar("confirmada", "Ana"), QUEM_FALTOU, ABERTA], 1, 3, "publicada", "Aberta"],
  ["o turno acabou, e o servidor ainda não fechou a vaga", [lugar("cumprida", "Ana")], 5, -0.01, "preenchida", "Encerrada"],
  ["cancelada", [lugar("cancelada", "Ana")], 1, 4, "cancelada", "Cancelada"],
])("%s: não diz Em andamento", async (_caso, posicoes, comecou, acaba, estado, rotulo) => {
  const { painel, vaga } = await telas(posicoes, comecou, acaba, undefined, estado);
  for (const tela of [painel, vaga]) {
    expect(tela).toContain(rotulo);
    expect(tela).not.toContain("Em andamento");
  }
});

describe("quando o servidor diz quantos lugares estão em oferta, vale o número dele, e não a conta da tela", () => {
  it("o lugar reaberto já foi aceito, e sobrou um comum vazio: Em andamento, com a frase", async () => {
    for (const tela of Object.values(await telas([QUEM_FALTOU, lugar("confirmada", "Caio"), ABERTA], 1, 4, undefined, "publicada", 0))) {
      expect(tela).toContain("Em andamento");
      expect(tela.split(DO_LUGAR)).toHaveLength(2);
      expect(tela).not.toContain("Aberta");
    }
  });

  it("nenhum em oferta e ninguém confirmado: Encerrada, mesmo que a tela contasse outra coisa", async () => {
    for (const tela of Object.values(await telas([QUEM_FALTOU, ABERTA], 1, 4, undefined, "publicada", 0))) {
      expect(tela).toContain("Encerrada");
      expect(tela.split(FRASE)).toHaveLength(2);
    }
  });

  it("um em oferta: Aberta, mesmo que o relógio daqui diga que passou da hora", async () => {
    for (const tela of Object.values(await telas([lugar("confirmada", "Ana"), ABERTA], 1, 4, undefined, "publicada", 1))) {
      expect(tela).toContain("Aberta");
      expect(tela).not.toMatch(/Em andamento|mais sendo oferecid/);
    }
  });
});

it("vaga só por chamada continua com as frases dela", async () => {
  const { painel, vaga } = await telas([ABERTA], 1, 4, "chamada_direta");
  for (const tela of [painel, vaga]) expect(tela).not.toContain(FRASE);
});
