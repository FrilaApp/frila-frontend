/**
 * O que não foi lido não se afirma: quando uma leitura secundária falha, a tela da vaga não diz que ela sumiu, nem que a
 * pessoa não se candidatou ou não tem turno nela, e não oferece o que depende disso. Dados sintéticos.
 */
import { createElement, type ComponentType } from "react";
import { renderToStaticMarkup } from "react-dom/server";
import { createRoutesStub } from "react-router";
import { beforeEach, describe, expect, it, vi } from "vitest";

import Vaga, { loader } from "../app/rotas/profissional/vaga";
import { textos } from "../app/textos/pt-BR";
import { argumentos, ok, recusa, redirecionamento } from "./contratante-apoio";

const api = vi.hoisted(() => ({ GET: vi.fn(), POST: vi.fn() }));
vi.mock("../app/servidor/deste-ambiente", () => ({ apiDoUsuario: () => api, vagaNaDenunciaLigada: () => false }));
vi.mock("../app/servidor/eventos", () => ({ registrarEvento: () => {} }));

const t = textos.profissional.vaga;
const VAGA = "b027f000-0000-4000-8000-0000000000a1";
const TURNO = "b027f000-0000-4000-8000-0000000000c1";
const detalhe = (mudancas: Record<string, unknown> = {}) => ok({
  id: VAGA, funcao: { id: "f", nome: "Garçom" }, estabelecimento: { id: "e1", nome: "Bar Sintético" }, inicio_em: "2099-11-21T21:00:00Z", fim_em: "2099-11-22T01:00:00Z", valor_centavos: 15000,
  estado: "publicada", posicoes_abertas: 1, modo: "selecao", origem: "publicacao", regiao_administrativa: "Plano Piloto", distancia_km: 3, endereco_liberado: false, local: "Rua Sintética, 1",
  responsavel_local: "Pessoa Sintética", traje: null, observacoes: null, oculta: false, inclusos: { inclui_refeicao: false, inclui_transporte: false, exige_material_proprio: false },
  ...mudancas,
});
const turno = { id: TURNO, posicao_id: "p1", estado: "confirmada", vaga: { id: VAGA } };

function servidor({ vaga = detalhe(), candidaturas = ok([]), turnos = ok([]) }: { vaga?: unknown; candidaturas?: unknown; turnos?: unknown } = {}) {
  api.GET.mockImplementation(async (caminho: string) => (caminho === "/rpc/detalhe_vaga" ? vaga : caminho === "/rpc/minhas_candidaturas" ? candidaturas : caminho === "/rpc/meus_turnos" ? turnos : recusa(500)));
}
const ler = () => loader({ ...(argumentos(`/vagas/${VAGA}`) as object), params: { vagaId: VAGA } } as never);
async function tela() {
  const lido = (await ler()) as { data?: unknown; init?: { status?: number } };
  const loaderData = "init" in lido ? lido.data : lido;
  const Stub = createRoutesStub([{ path: "/vagas/:vagaId", Component: () => createElement(Vaga as ComponentType<Record<string, unknown>>, { loaderData }) }]);
  return { html: renderToStaticMarkup(createElement(Stub, { initialEntries: [`/vagas/${VAGA}`] })), status: lido.init?.status };
}

beforeEach(() => {
  api.GET.mockReset();
  api.POST.mockReset();
});

describe("a vaga que o servidor não mostra mais", () => {
  it("com os turnos sem leitura, não diz que ela sumiu", async () => {
    servidor({ vaga: recusa(404, "nao_encontrado"), turnos: recusa(500) });
    const { html, status } = await tela();
    expect(status).toBeUndefined();
    expect(html).toContain(t.naoConferidaCorpo);
    expect(html).toContain("Tentar de novo");
    expect(html).toContain(`href="/vagas/${VAGA}"`);
    expect(html).not.toContain(t.naoEncontradaTitulo);
    expect(html).not.toContain(t.naoEncontradaCorpo);
  });

  it("com os turnos lidos, segue como era: leva ao turno, ou diz que não achou", async () => {
    servidor({ vaga: recusa(404, "nao_encontrado"), turnos: ok([turno]) });
    expect(await redirecionamento(ler())).toBe(`/turnos/${TURNO}`);
    servidor({ vaga: recusa(404, "nao_encontrado") });
    expect((await tela()).html).toContain(t.naoEncontradaTitulo);
  });
});

describe("a vaga aberta, com uma leitura secundária que falha", () => {
  it.each([
    ["as candidaturas", { candidaturas: recusa(500) }],
    ["os turnos", { turnos: recusa(500) }],
    ["os turnos, com a vaga já preenchida", { vaga: detalhe({ estado: "preenchida", posicoes_abertas: 0 }), turnos: recusa(500) }],
  ])("sem %s: diz que não conferiu, oferece ler de novo e não oferece candidatar", async (_qual, respostas) => {
    servidor(respostas);
    const { html } = await tela();
    expect(html).toContain(t.situacaoNaoConferida);
    expect(html).toContain("Tentar de novo");
    expect(html).not.toContain(t.candidatarSelecao);
  });

  it("com tudo lido, o botão está lá e não há aviso", async () => {
    servidor();
    const { html } = await tela();
    expect(html).toContain(t.candidatarSelecao);
    expect(html).not.toContain(t.situacaoNaoConferida);
  });
});

/** Candidatura aceita: a situação dela depende do turno, lido por dentro. Falhar não é o mesmo que não achar. */
describe("a candidatura aceita, sem o turno", () => {
  const aceita = ok([{ id: "c1", estado: "aceita", criada_em: "2099-11-01T10:00:00Z", turno_id: TURNO, vaga: { id: VAGA } }]);
  const frase = t.suaCandidatura.aceita_sem_conferir;

  it("com a leitura dos turnos falhando: a frase dela e tentar de novo, sem o aviso geral", async () => {
    servidor({ candidaturas: aceita, turnos: recusa(500) });
    const { html } = await tela();
    expect(html).toContain(frase);
    expect(html).toContain("Tentar de novo");
    expect(html).not.toContain(t.situacaoNaoConferida);
    expect(html).not.toContain(t.candidatarSelecao);
  });

  it.each([
    ["a leitura deu certo e o turno não está nela", ok([])],
    ["a conta está suspensa", recusa(403)],
  ])("quando %s: a frase, sem tentar de novo", async (_caso, turnos) => {
    servidor({ candidaturas: aceita, turnos });
    const { html } = await tela();
    expect(html).toContain(frase);
    expect(html).not.toContain("Tentar de novo");
  });
});
