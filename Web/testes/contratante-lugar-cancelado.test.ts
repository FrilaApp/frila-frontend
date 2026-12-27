/** T46: lugar cancelado não aparece entre os que valem, e a vaga cancelada não mostra "0 de 0 confirmados". Dados sintéticos. */
import { createElement } from "react";
import { renderToStaticMarkup } from "react-dom/server";
import { createRoutesStub } from "react-router";
import { expect, it, vi } from "vitest";

import Painel, { loader as carregarPainel } from "../app/rotas/contratante/painel";
import VagaDaCasa, { loader as carregarVaga } from "../app/rotas/contratante/vaga";
import { argumentos, CASA, ok } from "./contratante-apoio";

const api = vi.hoisted(() => ({ GET: vi.fn(), POST: vi.fn() }));
vi.mock("../app/servidor/deste-ambiente", () => ({ pararDeProcurarLigado: () => false, apiDoUsuario: () => api, profissionaisDaCasaLigado: () => false }));

const VAGA = "b027f000-0000-4000-8000-0000000000d1";
const lugar = (estado: string, nome?: string, cancelamento?: Record<string, unknown>) => ({
  id: crypto.randomUUID(),
  estado,
  profissional: nome ? { nome } : null,
  turno_id: nome ? crypto.randomUUID() : null,
  verificacao: null,
  em_atraso: false,
  a_caminho_em: null,
  ...(cancelamento ? { cancelamento } : {}),
});

/** O painel e a vaga, só com o texto. */
async function telas(estado: string, posicoes: unknown[]) {
  const vaga = { id: VAGA, funcao: "garçom", local: "Rua 1", regiao_administrativa: "Gama", inicio_em: "2099-11-21T21:00:00Z", fim_em: "2099-11-22T01:00:00Z", valor_centavos: 15000 };
  const vagas = [{ vaga, modo: "urgencia", estado, oculta: false, alerta_vaga_vazia: false, candidatos_pendentes: 0, posicoes }];
  api.GET.mockImplementation(async (rota: string) => ok(rota === "/rpc/meus_estabelecimentos" ? [{ id: CASA, nome: "Bar", papel: "administrador" }] : { estabelecimento_id: CASA, vagas, checkins_pendentes: [] }));
  const abrir = (tela: unknown, loaderData: unknown) =>
    renderToStaticMarkup(createElement(createRoutesStub([{ path: "/", Component: () => createElement(tela as never, { loaderData } as never) }]), { initialEntries: ["/"] }));
  return {
    painel: abrir(Painel, await carregarPainel(argumentos("/painel"))),
    vaga: abrir(VagaDaCasa, await carregarVaga({ ...(argumentos("/x") as object), params: { vagaId: VAGA } } as never)),
  };
}

it("na vaga aberta, o lugar cancelado sem ninguém some; o de quem cancelou fica, com o nome", async () => {
  const { vaga, painel } = await telas("publicada", [lugar("confirmada", "Ana"), lugar("aberta"), lugar("cancelada"), lugar("cancelada", "Bia")]);
  expect(vaga).toContain("1 de 2 confirmados");
  expect(vaga.match(/Ninguém ainda/g)).toHaveLength(1);
  expect(vaga).toMatch(/Bia.*Cancelado/);
  expect(painel).toContain("1 de 2 confirmados");
});

it("a vaga cancelada diz que foi cancelada, sem lugares nem contagem", async () => {
  const { vaga, painel } = await telas("cancelada", [lugar("cancelada"), lugar("cancelada", "Ana")]);
  for (const tela of [vaga, painel]) {
    expect(tela).toContain("Cancelada");
    expect(tela).not.toMatch(/0 de 0|confirmados|Ninguém ainda/);
  }
});

it("a vaga encerrada em que todos caíram mostra quem caiu, sem dizer '0 de 0 confirmados'", async () => {
  const { vaga, painel } = await telas("encerrada", [lugar("cancelada", "Ana")]);
  for (const tela of [vaga, painel]) expect(tela).not.toMatch(/0 de 0|confirmados/);
  expect(vaga).toMatch(/Ana.*Cancelado/);
});

it("sem lugar nenhum para mostrar, o título 'Lugares' também some", async () => {
  const { vaga } = await telas("encerrada", [lugar("cancelada")]);
  expect(vaga).toContain("Encerrada");
  expect(vaga).not.toContain('id="titulo-lugares"');
});

it("D135: lugar cancelado pelo profissional mostra 'Motivo: ...', esconde dado de saúde como o iPhone e ignora outras causas", async () => {
  const { vaga: comMotivo } = await telas("publicada", [
    lugar("cancelada", "Bia", { causa: "profissional", falta: false, motivo: "Conflito de horário familiar", cancelada_em: "2026-11-17T06:31:00Z" }),
  ]);
  expect(comMotivo).toContain("Motivo: Conflito de horário familiar");

  const { vaga: saude } = await telas("publicada", [
    lugar("cancelada", "Bia", { causa: "profissional", falta: false, motivo: "  problema de saúde: consulta médica  ", cancelada_em: "2026-11-17T06:31:00Z" }),
  ]);
  const secaoLugares = /<section[^>]*aria-labelledby="titulo-lugares".*?<\/section>/.exec(saude)?.[0] ?? "";
  expect(secaoLugares).toContain("Motivo: Imprevisto pessoal");
  expect(secaoLugares).not.toMatch(/saúde|consulta médica/i);

  for (const causa of ["estabelecimento", "reabertura_por_atraso", "no_show_sem_checkin", "outro"]) {
    const { vaga: outraCausa } = await telas("publicada", [
      lugar("cancelada", "Bia", { causa, falta: false, motivo: "Texto interno qualquer", cancelada_em: "2026-11-17T06:31:00Z" }),
    ]);
    expect(outraCausa).not.toContain("Motivo:");
  }

  const { vaga: vazio } = await telas("publicada", [
    lugar("cancelada", "Bia", { causa: "profissional", falta: false, motivo: "   ", cancelada_em: "2026-11-17T06:31:00Z" }),
    lugar("confirmada", "Ana", { causa: "profissional", falta: false, motivo: "Não deve aparecer", cancelada_em: "2026-11-17T06:31:00Z" }),
  ]);
  expect(vazio).not.toContain("Motivo:");
});

it.each([
  ["exclusão de conta", "[removido por exclusão de conta]"],
  ["moderação", "[removido pela moderação]"],
  ["fim do prazo (LGPD)", "Expurgado (LGPD)"],
])("D135: marca interna (%s) no motivo da desistência não aparece na tela", async (_caso, marca) => {
  const { vaga } = await telas("publicada", [
    lugar("cancelada", "Bia", { causa: "profissional", falta: false, motivo: marca, cancelada_em: "2026-11-17T06:31:00Z" }),
  ]);
  expect(vaga).not.toContain("Motivo:");
  expect(vaga).not.toContain(marca);
});

it.each([
  ["dois espaços", "Problema de  saúde: consulta"],
  ["quebra de linha", "Problema\nde\nsaúde: febre"],
  ["espaço que não quebra", "Problema\u00A0de\u00A0saúde: exame"],
  ["espaços e tabulação misturados", "\u00A0Problema \t de\r\n saúde: detalhe"],
  ["caractere invisível no meio da palavra", "Pro\u200Bblema\u200C de\u200D sa\u2060ú\uFEFFde: detalhe"],
])("o motivo de saúde não aparece para a casa, mesmo com espaços a mais (%s)", async (_caso, motivo) => {
  const { vaga } = await telas("publicada", [
    lugar("cancelada", "Bia", { causa: "profissional", falta: false, motivo, cancelada_em: "2026-11-17T06:31:00Z" }),
  ]);
  const secaoLugares = /<section[^>]*aria-labelledby="titulo-lugares".*?<\/section>/s.exec(vaga)?.[0] ?? "";
  expect(secaoLugares).toContain("Motivo: Imprevisto pessoal");
  expect(secaoLugares).not.toMatch(/saúde|consulta|febre|exame|detalhe/i);
});

it("motivo comprido sem espaço quebra dentro do cartão no celular (wrap-anywhere)", async () => {
  const comprido = "A".repeat(200);
  const { vaga } = await telas("publicada", [
    lugar("cancelada", "Bia", { causa: "profissional", falta: false, motivo: comprido, cancelada_em: "2026-11-17T06:31:00Z" }),
  ]);
  expect(vaga).toMatch(new RegExp(`<p[^>]*class="[^"]*\\bwrap-anywhere\\b[^"]*"[^>]*>Motivo: ${comprido}</p>`));
});
