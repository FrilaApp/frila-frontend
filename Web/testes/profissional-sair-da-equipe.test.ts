import { RouterContextProvider } from "react-router";
import { beforeEach, describe, expect, it, vi } from "vitest";

import { contextoDaSessao } from "../app/contexto";
import { action as enviar, loader as carregar } from "../app/rotas/profissional/por-que-recebo-vagas";
import { criarApi } from "../app/servidor/api";
import { sairDaEquipe } from "../app/servidor/profissional/equipe";
import { profissionalPorQueRecebo } from "../app/textos/profissional-por-que-recebo";

const ambiente = { url: "https://exemplo.supabase.co", chavePublicavel: "sb_publishable_teste" };
const casa = "11111111-1111-4111-8111-111111111111";

function apiQueResponde(resposta: () => Response | Promise<Response>) {
  const pedidos: Request[] = [];
  const api = criarApi(ambiente, {
    token: "t",
    fetch: async (entrada, inicio) => {
      pedidos.push(new Request(entrada, inicio));
      return resposta();
    },
  });
  return { api, pedidos };
}
const recusa = (status: number, code: string, details: string | null = null) => () =>
  Response.json({ code, message: code, details, hint: null }, { status });

describe("sair da equipe de confiança (servidor)", () => {
  it("200: manda a casa no corpo de um POST autenticado", async () => {
    const { api, pedidos } = apiQueResponde(() => Response.json({}));
    expect(await sairDaEquipe(api, casa)).toEqual({ ok: true });
    expect(pedidos[0]?.method).toBe("POST");
    expect(pedidos[0]?.url).toContain("/rpc/sair_da_equipe");
    expect(pedidos[0]?.headers.get("authorization")).toBe("Bearer t");
    expect(await pedidos[0]?.json()).toEqual({ estabelecimento_id: casa });
  });

  it("204 sem corpo também é sucesso", async () => {
    expect(await sairDaEquipe(apiQueResponde(() => new Response(null, { status: 204 })).api, casa)).toEqual({ ok: true });
  });

  it("401, 403, 422, 500 e rede fora viram motivos", async () => {
    const motivo = async (resposta: () => Response) => sairDaEquipe(apiQueResponde(resposta).api, casa);
    expect(await motivo(recusa(401, "nao_autenticado"))).toEqual({ ok: false, motivo: "sem_sessao" });
    expect(await motivo(recusa(403, "sem_permissao", "conta_suspensa"))).toEqual({ ok: false, motivo: "conta_suspensa" });
    expect(await motivo(recusa(403, "sem_permissao"))).toEqual({ ok: false, motivo: "so_profissional" });
    expect(await motivo(recusa(422, "campo_invalido", "estabelecimento_id"))).toEqual({ ok: false, motivo: "nao_esta_na_equipe" });
    expect(await motivo(recusa(500, "erro"))).toEqual({ ok: false, motivo: "indisponivel" });
    const semRede = apiQueResponde(() => Promise.reject(new TypeError("rede fora")));
    expect(await sairDaEquipe(semRede.api, casa)).toEqual({ ok: false, motivo: "indisponivel" });
    expect(await sairDaEquipe(null, casa)).toEqual({ ok: false, motivo: "indisponivel" });
  });

  it("identificador que não é UUID nem sai do Worker", async () => {
    const { api, pedidos } = apiQueResponde(() => Response.json({}));
    expect(await sairDaEquipe(api, "outra-coisa")).toEqual({ ok: false, motivo: "nao_esta_na_equipe" });
    expect(pedidos).toHaveLength(0);
  });
});

const api = vi.hoisted(() => ({ GET: vi.fn(), POST: vi.fn() }));
vi.mock("../app/servidor/deste-ambiente", () => ({ apiDoUsuario: () => api }));
const argumentos = (dados: Record<string, string> | null, { logado = true, busca = "" } = {}) => {
  const context = new RouterContextProvider();
  context.set(contextoDaSessao, logado ? { acesso: "token-sintetico", usuarioId: "u1", email: "p@example.com", visitante: null } : null);
  const url = `https://frilabr.com/app/por-que-recebo-vagas${busca}`;
  const request = dados
    ? new Request(url, { method: "POST", headers: { Origin: "https://frilabr.com" }, body: new URLSearchParams(dados) })
    : new Request(url);
  return { request, context, params: {}, url: new URL(url), matches: [] } as never;
};
const sair = () => enviar(argumentos({ intencao: "sair", estabelecimento_id: casa }));
const destino = async (promessa: Promise<unknown>) => {
  const resposta = await promessa.then(
    () => null,
    (lancada: unknown) => lancada as Response,
  );
  return resposta?.headers.get("Location");
};

beforeEach(() => {
  api.GET.mockReset().mockResolvedValue({
    data: { funcoes: [], disponibilidades: [], distancia_maxima_km: 15, equipes_de_confianca: [], notificacoes_no_maximo_a_cada_min: 30, contestacao: null },
    response: new Response(),
  });
  api.POST.mockReset().mockResolvedValue({ data: {}, response: Response.json({}) });
});

describe("rota por-que-recebo-vagas: sair da equipe", () => {
  it("deu certo: chama só sair_da_equipe e volta à lista com o aviso", async () => {
    expect(await destino(sair())).toBe("/por-que-recebo-vagas?saiu=1#criterio-equipes");
    expect(api.POST).toHaveBeenCalledTimes(1);
    expect(api.POST.mock.calls[0]?.[0]).toBe("/rpc/sair_da_equipe");
  });

  it("422 (já não está na equipe) relê a lista, sem erro", async () => {
    api.POST.mockResolvedValue({ error: { code: "campo_invalido" }, response: new Response(null, { status: 422 }) });
    expect(await destino(sair())).toBe("/por-que-recebo-vagas?saiu=ja#criterio-equipes");
  });

  it("401 manda entrar; 403 e falha ficam na tela com o motivo", async () => {
    api.POST.mockResolvedValue({ response: new Response(null, { status: 401 }) });
    expect(await destino(sair())).toBe("/entrar");
    api.POST.mockResolvedValue({ error: { code: "sem_permissao", details: "conta_suspensa" }, response: new Response(null, { status: 403 }) });
    expect(await sair()).toEqual({ falhaAoSair: "conta_suspensa" });
    api.POST.mockRejectedValue(new TypeError("rede fora"));
    expect(await sair()).toEqual({ falhaAoSair: "indisponivel", duvida: true });
  });

  it("sem sessão não chama nada", async () => {
    expect(await destino(enviar(argumentos({ intencao: "sair", estabelecimento_id: casa }, { logado: false })))).toBe("/entrar");
    expect(api.POST).not.toHaveBeenCalled();
  });

  it("o aviso do endereço vem pronto do loader", async () => {
    expect(await carregar(argumentos(null, { busca: "?saiu=1" }))).toMatchObject({ aviso: profissionalPorQueRecebo.saida.saiu });
    expect(await carregar(argumentos(null, { busca: "?saiu=ja" }))).toMatchObject({ aviso: profissionalPorQueRecebo.saida.naoEsta });
    expect(await carregar(argumentos(null, { busca: "?saiu=qualquer" }))).toMatchObject({ aviso: null });
  });
});
