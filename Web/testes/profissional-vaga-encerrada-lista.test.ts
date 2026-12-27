import { RouterContextProvider } from "react-router";
import { beforeEach, describe, expect, it, vi } from "vitest";

import { contextoDaSessao } from "../app/contexto";
import { action as candidatarNaVaga } from "../app/rotas/profissional/vaga";
import { loader as carregarVagas } from "../app/rotas/profissional/vagas";
import type { VagaNaLista } from "../app/servidor/profissional/vagas";
import { textos } from "../app/textos/pt-BR";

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

const lista = (...ids: string[]) => ({ data: ids.map(vagaNaLista), response: new Response(null, { status: 200 }) });

async function candidatarERecusar(codigo: string) {
  api.POST.mockResolvedValueOnce({ error: { code: codigo, message: codigo }, response: new Response(null, { status: 409 }) });
  const resposta = (await candidatarNaVaga({
    context: criarContexto(),
    params: { vagaId: VAGA_ENCERRADA },
    request: new Request(`https://frilabr.com/app/vagas/${VAGA_ENCERRADA}`, { method: "POST", body: new FormData() }),
  } as never)) as { data?: { resultado: string }; init?: ResponseInit; resultado?: string };
  return { resultado: resposta.data?.resultado ?? resposta.resultado, cabecalhos: new Headers(resposta.init?.headers) };
}

/** A volta para a lista, levando o que a resposta da recusa tiver mandado o navegador guardar. */
function voltarParaALista(cabecalhos: Headers) {
  const guardado = cabecalhos.getSetCookie().map((linha) => linha.split(";")[0]).join("; ");
  return carregarVagas({
    context: criarContexto(),
    params: {},
    request: new Request("https://frilabr.com/app/vagas", { headers: guardado ? { Cookie: guardado } : {} }),
  } as never);
}

describe("vaga recusada como vaga_encerrada: quem decide a lista é o servidor", () => {
  beforeEach(() => {
    vi.clearAllMocks();
  });

  it("a tela diz que a vaga encerrou, e a volta lê a lista de novo no servidor, que já não a traz", async () => {
    const recusa = await candidatarERecusar("vaga_encerrada");
    expect(recusa.resultado).toBe("encerrada");
    expect(textos.profissional.vaga.resultado.encerrada).toBe("Esta vaga não recebe mais candidaturas.");

    api.GET.mockResolvedValueOnce(lista(VAGA_ABERTA));
    const volta = await voltarParaALista(recusa.cabecalhos);
    expect(api.GET).toHaveBeenCalledWith("/rpc/vagas_abertas", expect.anything());
    expect(volta.vagas.map((v) => v.id)).toEqual([VAGA_ABERTA]);
  });

  it("a vaga reaberta aparece na hora, sem espera", async () => {
    const recusa = await candidatarERecusar("vaga_encerrada");

    api.GET.mockResolvedValueOnce(lista(VAGA_ENCERRADA, VAGA_ABERTA));
    const volta = await voltarParaALista(recusa.cabecalhos);
    expect(volta.vagas.map((v) => v.id)).toEqual([VAGA_ENCERRADA, VAGA_ABERTA]);
  });
});
