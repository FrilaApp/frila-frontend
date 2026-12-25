/** Todo campo livre de motivo de cancelamento pede para não escrever dados de saúde, logo antes do campo. Dados sintéticos. */
import { createElement } from "react";
import { renderToStaticMarkup } from "react-dom/server";
import { createRoutesStub } from "react-router";
import { expect, it, vi } from "vitest";

import TurnoDaCasa from "../app/rotas/contratante/turno/detalhe";
import VagaDaCasa, { loader as abrirVaga } from "../app/rotas/contratante/vaga";
import { argumentos, CASA, ok } from "./contratante-apoio";

const api = vi.hoisted(() => ({ GET: vi.fn(), POST: vi.fn() }));
vi.mock("cloudflare:workers", () => ({ env: {} }));
vi.mock("../app/servidor/deste-ambiente", () => ({ apiDoUsuario: () => api, pararDeProcurarLigado: () => false, profissionaisDaCasaLigado: () => false }));

const VAGA = "de829c0f-b442-445b-95d7-0fb70df2e22e";
const desenhar = (tela: unknown, loaderData: unknown) =>
  renderToStaticMarkup(createElement(createRoutesStub([{ path: "/", Component: () => createElement(tela as never, { loaderData } as never) }]), { initialEntries: ["/"] }));
/** Texto fechado, caractere por caractere, com o destaque da desistência do profissional. */
const FRASE = '<p id="sem-dado-de-saude" class="font-semibold">Não escreva dados de saúde.</p>';

it("a casa cancela a vaga: a frase vem entre o rótulo e o campo, ligada a ele para o leitor de tela", async () => {
  const vaga = { id: VAGA, funcao: "garçom", local: "Rua Sintética, 1", regiao_administrativa: "Gama", inicio_em: "2099-11-21T21:00:00Z", fim_em: "2099-11-22T01:00:00Z", valor_centavos: 14000 };
  const naVaga = { vaga, republicavel_em_urgencia: 0, modo: "urgencia", estado: "publicada", oculta: false, alerta_vaga_vazia: false, candidatos_pendentes: 0, posicoes: [] };
  api.GET.mockImplementation(async (rota: string) =>
    rota === "/rpc/meus_estabelecimentos" ? ok([{ id: CASA, nome: "Bar", papel: "administrador" }]) : rota === "/rpc/painel_estabelecimento" ? ok({ estabelecimento_id: CASA, vagas: [naVaga], checkins_pendentes: [] }) : ok({ itens: [], proximo_cursor: null }),
  );
  const pagina = desenhar(VagaDaCasa, await abrirVaga({ ...(argumentos(`/painel/vagas/${VAGA}?casa=${CASA}`) as object), params: { vagaId: VAGA } } as never));
  expect(pagina).toMatch(new RegExp(`<label[^>]*for="motivo"[^>]*>Motivo do cancelamento</label>${FRASE}<input[^>]*id="motivo"[^>]*aria-describedby="sem-dado-de-saude"`));
});

it("a casa cancela uma pessoa: a frase vem depois da ajuda e antes do campo, ligada a ele para o leitor de tela", () => {
  const turno = {
    id: "t", posicaoId: "p", funcao: "garçom", vagaDireta: false, profissional: "Ana", periodo: "hoje", valor: "R$ 1", estado: "confirmada", chegada: "sem_checkin", podeVerCodigo: false, podeConfirmar: false,
    atraso: { pode: false, reabre: false }, buscaEncerrada: false, podeCancelar: true, podeAvaliar: false, respostaDada: null, profissionalId: "a", podeIncluirNaEquipe: false,
  };
  const pagina = desenhar(TurnoDaCasa, { estado: "ok", casaId: "c", turno });
  expect(pagina).toMatch(new RegExp(`<label[^>]*for="motivo"[^>]*>Motivo do cancelamento</label><p id="ajuda-do-motivo"[^>]*>[^<]*</p>${FRASE}<input[^>]*id="motivo"[^>]*aria-describedby="ajuda-do-motivo sem-dado-de-saude"`));
});

it("nenhuma tela tem campo livre de motivo sem a frase", () => {
  const telas = Object.entries(import.meta.glob("../app/**/*.tsx", { query: "?raw", import: "default", eager: true }) as Record<string, string>);
  const comMotivoLivre = telas.flatMap(([arquivo, codigo]) =>
    [...codigo.matchAll(/<(?:input|textarea)\b[^>]*?\bname="motivo"[^>]*>/g)].filter(([campo]) => !/type="(?:radio|hidden)"/.test(campo)).map(([campo]) => [arquivo.replace("../app/rotas/", ""), /aria-describedby="[^"]*sem-dado-de-saude/.test(campo)]),
  );
  expect(comMotivoLivre.sort()).toEqual([["contratante/turno/detalhe.tsx", true], ["contratante/vaga.tsx", true], ["profissional/turno.tsx", true]]);
});
