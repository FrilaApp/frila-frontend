import { createElement } from "react";
import { renderToStaticMarkup } from "react-dom/server";
import { createRoutesStub } from "react-router";
import { expect, it, vi } from "vitest";

import VagaDaCasa, { loader as carregarVaga } from "../app/rotas/contratante/vaga";
import { textos } from "../app/textos/pt-BR";
import { argumentos, CASA, ok } from "./contratante-apoio";

const api = vi.hoisted(() => ({ GET: vi.fn(), POST: vi.fn() }));
vi.mock("../app/servidor/deste-ambiente", () => ({
  pararDeProcurarLigado: () => false,
  apiDoUsuario: () => api,
  profissionaisDaCasaLigado: () => false,
}));

const VAGA = "b027f000-0000-4000-8000-0000000000d9";
const daqui = (horas: number) => new Date(Date.now() + horas * 3_600_000).toISOString();

async function renderizarVaga(posicoes: unknown[]) {
  const vaga = {
    id: VAGA,
    funcao: "garçom",
    local: "Rua 1",
    regiao_administrativa: "Gama",
    inicio_em: daqui(4),
    fim_em: daqui(10),
    valor_centavos: 15000,
  };
  const vagas = [
    {
      vaga,
      modo: "urgencia",
      estado: "publicada",
      oculta: false,
      alerta_vaga_vazia: false,
      candidatos_pendentes: 0,
      posicoes,
    },
  ];
  api.GET.mockImplementation(async (rota: string) =>
    ok(
      rota === "/rpc/meus_estabelecimentos"
        ? [{ id: CASA, nome: "Bar", papel: "administrador" }]
        : rota === "/rpc/minhas_chamadas"
          ? { itens: [], proximo_cursor: null }
          : { estabelecimento_id: CASA, vagas, checkins_pendentes: [] },
    ),
  );
  const loaderData = await carregarVaga({ ...(argumentos("/x") as object), params: { vagaId: VAGA } } as never);
  return renderToStaticMarkup(
    createElement(
      createRoutesStub([{ path: "/", Component: () => createElement(VagaDaCasa as never, { loaderData } as never) }]),
      { initialEntries: ["/"] },
    ),
  );
}

it("lugar vazio com verificacao pendente do servidor nao mostra Presenca esperando confirmacao", async () => {
  const html = await renderizarVaga([
    {
      id: "pos-vazia",
      estado: "aberta",
      profissional: null,
      turno_id: null,
      verificacao: "pendente",
      em_atraso: false,
      a_caminho_em: null,
      cancelamento: null,
    },
  ]);

  expect(html).toContain(textos.contratante.vaga.vazia);
  expect(html).toContain(textos.contratante.vaga.posicao.aberta);
  expect(html).not.toContain(textos.contratante.vaga.verificacao.pendente);
});

it("lugar ocupado com profissional segue mostrando Presenca esperando confirmacao", async () => {
  const html = await renderizarVaga([
    {
      id: "pos-ocupada",
      estado: "confirmada",
      profissional: { nome: "Ana" },
      turno_id: "turno-1",
      verificacao: "pendente",
      em_atraso: false,
      a_caminho_em: null,
      cancelamento: null,
    },
  ]);

  expect(html).toContain("Ana");
  expect(html).toContain(textos.contratante.vaga.verificacao.pendente);
});
