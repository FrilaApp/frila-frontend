import { RouterContextProvider } from "react-router";
import { beforeEach, describe, expect, it, vi } from "vitest";

import { contextoDaSessao } from "../app/contexto";
import { action as candidatarNaVaga } from "../app/rotas/profissional/vaga";
import { loader as carregarVagas } from "../app/rotas/profissional/vagas";
import type { VagaNaLista } from "../app/servidor/profissional/vagas";

const api = { GET: vi.fn(), POST: vi.fn() };
vi.mock("../app/servidor/deste-ambiente", () => ({ apiDoUsuario: () => api }));

const VAGA_ENCERRADA = "7b84c3e2-8e3b-4f9e-a0e2-1a2b3c4d5e6f";
const VAGA_ABERTA = "8c95d4f3-9f4c-4a0f-b1f3-2b3c4d5e6f70";
const reputacao = { avaliacoes: 0 } as unknown as VagaNaLista["estabelecimento"]["reputacao"];

function vagaNaLista(id: string): VagaNaLista {
  return {
    id,
    funcao: { id: "f1", nome: "Garçom", categoria: "Salão" },
    estabelecimento: { id: "e1", tipo: "estabelecimento", nome: "Bar do Cerrado", reputacao },
    inicio_em: "2026-11-21T22:00:00Z",
    fim_em: "2026-11-22T05:00:00Z",
    local: "Asa Norte",
    regiao_administrativa: "Plano Piloto",
    distancia_km: 3.25,
    valor_centavos: 15000,
    posicoes_abertas: 1,
    inclusos: { inclui_refeicao: true, inclui_transporte: false, exige_material_proprio: false },
    modo: "urgencia",
  };
}

function criarContexto() {
  const context = new RouterContextProvider();
  context.set(contextoDaSessao, { token: "token-teste", renovacao: "r", expiraEm: 9999999999, usuarioId: "u1" } as never);
  return context;
}

function extrairHeaderCookie(setCookie: string | null): string {
  expect(setCookie).toBeTruthy();
  return (setCookie ?? "").split(";")[0] ?? "";
}

describe("OiL8roRZ: tirar da lista a vaga recusada como vaga_encerrada", () => {
  beforeEach(() => {
    vi.clearAllMocks();
    vi.useRealTimers();
  });

  it("409 vaga_encerrada grava cookie curto e a lista de vagas esconde a vaga mesmo se vagas_abertas ainda a devolver", async () => {
    vi.useFakeTimers();
    vi.setSystemTime(new Date("2026-12-25T15:00:00Z"));

    api.POST.mockResolvedValueOnce({
      error: { code: "vaga_encerrada", message: "vaga_encerrada" },
      response: new Response(null, { status: 409 }),
    });

    const pedidoAcao = new Request(`https://frilabr.com/app/vagas/${VAGA_ENCERRADA}`, {
      method: "POST",
      body: new FormData(),
    });
    const respostaAcao = (await candidatarNaVaga({
      context: criarContexto(),
      params: { vagaId: VAGA_ENCERRADA },
      request: pedidoAcao,
    } as never)) as { data?: { resultado: string }; init?: ResponseInit; resultado?: string };

    const resultado = respostaAcao.data?.resultado ?? respostaAcao.resultado;
    expect(resultado).toBe("encerrada");
    const setCookie = new Headers(respostaAcao.init?.headers).get("Set-Cookie");
    expect(setCookie).toContain("Max-Age=120");
    expect(setCookie).toContain("HttpOnly");
    expect(setCookie).toContain("Secure");

    const cookieHeader = extrairHeaderCookie(setCookie);

    // 1 minuto depois: vagas_abertas ainda devolve a vaga, mas o loader a filtra.
    vi.advanceTimersByTime(60_000);
    api.GET.mockResolvedValueOnce({
      data: [vagaNaLista(VAGA_ENCERRADA), vagaNaLista(VAGA_ABERTA)],
      response: new Response(null, { status: 200 }),
    });
    const listaDentroDoPrazo = await carregarVagas({
      context: criarContexto(),
      params: {},
      request: new Request("https://frilabr.com/app/vagas", { headers: { Cookie: cookieHeader } }),
    } as never);
    expect(listaDentroDoPrazo.vagas.map((v) => v.id)).toEqual([VAGA_ABERTA]);

    // Passados 2 minutos: volta a valer o que o servidor responder.
    vi.advanceTimersByTime(61_000);
    api.GET.mockResolvedValueOnce({
      data: [vagaNaLista(VAGA_ENCERRADA), vagaNaLista(VAGA_ABERTA)],
      response: new Response(null, { status: 200 }),
    });
    const listaAposPrazo = await carregarVagas({
      context: criarContexto(),
      params: {},
      request: new Request("https://frilabr.com/app/vagas", { headers: { Cookie: cookieHeader } }),
    } as never);
    expect(listaAposPrazo.vagas.map((v) => v.id)).toEqual([VAGA_ENCERRADA, VAGA_ABERTA]);
  });

  it("outras recusas (ex.: preenchida) não gravam cookie de vaga encerrada", async () => {
    api.POST.mockResolvedValueOnce({
      error: { code: "posicao_ja_preenchida", message: "posicao_ja_preenchida" },
      response: new Response(null, { status: 409 }),
    });
    const resposta = (await candidatarNaVaga({
      context: criarContexto(),
      params: { vagaId: VAGA_ENCERRADA },
      request: new Request(`https://frilabr.com/app/vagas/${VAGA_ENCERRADA}`, { method: "POST", body: new FormData() }),
    } as never)) as { data?: { resultado: string }; init?: ResponseInit; resultado?: string };

    expect(resposta.data?.resultado ?? resposta.resultado).toBe("preenchida");
    expect(new Headers(resposta.init?.headers).get("Set-Cookie")).toBeNull();
  });
});
