import { createElement, type ComponentType } from "react";
import { renderToStaticMarkup } from "react-dom/server";
import { createRoutesStub, RouterContextProvider } from "react-router";
import { beforeEach, describe, expect, it, vi } from "vitest";

import { contextoDaSessao } from "../app/contexto";
import Perfil, { action as salvarPerfil, loader as carregarPerfil } from "../app/rotas/profissional/perfil";
import { criarApi } from "../app/servidor/api";
import { lerMeuPerfil, salvarApresentacao } from "../app/servidor/profissional/perfil";
import { textos } from "../app/textos/pt-BR";
import { telaDesatualizada } from "../app/textos/tela-desatualizada";

const ambiente = { url: "https://exemplo.supabase.co", chavePublicavel: "sb_publishable_teste" };
const perfil = {
  id: "p1",
  usuario_id: "u1",
  funcoes: [{ id: "f1", nome: "Garçom", categoria: "Salão" }],
  ponto_base: { latitude: -15.79, longitude: -47.88 },
  disponibilidades: [],
  reputacao: { positivas: 3, total: 4, taxa_comparecimento: null },
  servicos: [],
  regioes: [{ id: 1, numero: "I", nome: "Plano Piloto" }],
  atende_todo_df: false,
  cursos: [],
  idiomas: [],
  apresentacao: "Garçom há 5 anos.",
  onde_trabalhei: null,
};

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

describe("perfil do profissional (servidor)", () => {
  it("lê o perfil detalhado e traduz 404 e recusas", async () => {
    expect(await lerMeuPerfil(apiQueResponde(() => Response.json(perfil)).api)).toEqual({ estado: "ok", perfil });
    expect(await lerMeuPerfil(apiQueResponde(recusa(404, "nao_encontrado")).api)).toEqual({ estado: "sem_perfil" });
    expect(await lerMeuPerfil(apiQueResponde(recusa(422, "perfil_incompativel")).api)).toEqual({ estado: "perfil_incompativel" });
  });

  it("salva os dois textos; vazio limpa (null)", async () => {
    const { api, pedidos } = apiQueResponde(() => Response.json(perfil));
    expect(await salvarApresentacao(api, { apresentacao: "  Garçom.  ", onde_trabalhei: "  " })).toEqual({ ok: true });
    expect(await pedidos[0]?.json()).toEqual({ apresentacao: "Garçom.", onde_trabalhei: null });
  });

  it("texto longo demais nem sai; filtro de contato e chave desligada viram aviso", async () => {
    const longo = apiQueResponde(() => Response.json(perfil));
    expect(await salvarApresentacao(longo.api, { apresentacao: "a".repeat(601), onde_trabalhei: "" })).toEqual({
      ok: false,
      motivo: "longo_demais",
      campo: "apresentacao",
    });
    expect(longo.pedidos).toHaveLength(0);
    expect(await salvarApresentacao(apiQueResponde(recusa(422, "campo_invalido", "onde_trabalhei")).api, { apresentacao: "", onde_trabalhei: "x" })).toEqual({
      ok: false,
      motivo: "campo_recusado",
      campo: "onde_trabalhei",
    });
    expect(await salvarApresentacao(apiQueResponde(recusa(403, "sem_permissao", "recurso_desligado")).api, { apresentacao: "x", onde_trabalhei: "" })).toEqual({
      ok: false,
      motivo: "recurso_desligado",
    });
  });
});

const api = vi.hoisted(() => ({ GET: vi.fn(), POST: vi.fn() }));
vi.mock("../app/servidor/deste-ambiente", () => ({ apiDoUsuario: () => api, fotoEnviarLigado: () => false }));
const argumentos = (dados: Record<string, string> | null, logado = true) => {
  const context = new RouterContextProvider();
  context.set(contextoDaSessao, logado ? { acesso: "token-sintetico", usuarioId: "u1", email: "p@example.com", visitante: null } : null);
  const url = "https://frilabr.com/app/perfil";
  const request = dados
    ? new Request(url, { method: "POST", headers: { Origin: "https://frilabr.com" }, body: new URLSearchParams(dados) })
    : new Request(url);
  return { request, context, params: {}, url: new URL(url), matches: [] } as never;
};

beforeEach(() => {
  api.GET.mockReset();
  api.POST.mockReset();
});

describe("tela do perfil", () => {
  it("sem sessão, manda entrar", async () => {
    await expect(carregarPerfil(argumentos(null, false))).rejects.toHaveProperty("status", 302);
    await expect(salvarPerfil(argumentos({ apresentacao: "x" }, false))).rejects.toHaveProperty("status", 302);
    expect(api.GET).not.toHaveBeenCalled();
  });

  it("não manda ponto base nem disponibilidade ao navegador", async () => {
    api.GET.mockResolvedValue({ data: perfil, response: new Response() });
    const dados = await carregarPerfil(argumentos(null));
    expect(dados.perfil).toEqual({ funcoes: ["Garçom"], regioes: ["Plano Piloto"], positivas: 3, total: 4, apresentacao: "Garçom há 5 anos.", ondeTrabalhei: "" });
    expect(JSON.stringify(dados)).not.toContain("-15.79");
  });

  /** O sucesso sai por redirecionamento: o que interessa é o status, o endereço e o que foi ao servidor. */
  const comSucesso = async (dados: Record<string, string>) => {
    const saida = (await salvarPerfil(argumentos(dados)).then(
      () => null,
      (lancado: unknown) => lancado,
    )) as Response | null;
    expect([saida?.status, saida?.headers.get("Location")]).toEqual([303, "/perfil?salvo=1"]);
  };

  it("só vai o texto que a pessoa mexeu; sem mexer, nada é enviado", async () => {
    api.POST.mockResolvedValue({ data: perfil, response: new Response() });
    const mostrado = { apresentacao_antes: "Sou garçom.", onde_trabalhei_antes: "Bar A\nBar B" };
    await comSucesso({ ...mostrado, apresentacao: "Sou garçom e barman.", onde_trabalhei: "Bar A\nBar B" });
    // A quebra de linha escrita de outro jeito não é mudança.
    await comSucesso({ ...mostrado, apresentacao: "Sou garçom.", onde_trabalhei: "Bar A\r\nBar B" });
    await comSucesso({ ...mostrado, apresentacao: "Sou garçom.", onde_trabalhei: "" });
    expect(api.POST.mock.calls.map(([, opcoes]) => (opcoes as { body: unknown }).body)).toEqual([{ apresentacao: "Sou garçom e barman." }, { onde_trabalhei: null }]);
  });

  it("recusa devolve o que foi mexido; o outro campo segue o que está gravado", async () => {
    api.POST.mockResolvedValue({ error: { code: "campo_invalido", details: "apresentacao" }, response: new Response(null, { status: 422 }) });
    expect(await salvarPerfil(argumentos({ apresentacao_antes: "", onde_trabalhei_antes: "Bar A", apresentacao: "me chama no zap", onde_trabalhei: "Bar A" }))).toEqual({
      resultado: "campo_recusado",
      campo: "apresentacao",
      valores: { apresentacao: "me chama no zap", ondeTrabalhei: undefined },
    });
  });

});

/**
 * A aba aberta antes da publicação manda o formulário sem dizer o que a tela mostrava. Gravar daí apagaria o que foi
 * escrito em outro aparelho: nada é gravado, a página é carregada de novo, e o que a pessoa digitou vai junto.
 */
describe("salvar o perfil sem saber o que a tela mostrava", () => {
  const ENDERECO = "https://frilabr.com/app/perfil";
  const pedido = (corpo: string[][] | null, { cookie = "", consulta = "", usuarioId = "u1" } = {}) => {
    const context = new RouterContextProvider();
    context.set(contextoDaSessao, { acesso: "token-sintetico", usuarioId, email: "p@example.com", visitante: null });
    const request = corpo
      ? new Request(ENDERECO, { method: "POST", headers: { Origin: "https://frilabr.com" }, body: new URLSearchParams(corpo) })
      : new Request(`${ENDERECO}${consulta}`, { headers: cookie ? { Cookie: cookie } : {} });
    return { request, context, params: {}, url: new URL(request.url), matches: [] } as never;
  };
  const enviar = (corpo: string[][]) => salvarPerfil(pedido(corpo)).then(
    (dados) => dados as unknown,
    (lancado: unknown) => lancado,
  ) as Promise<Response>;
  const noServidor = { ...perfil, apresentacao: "Texto de antes.", onde_trabalhei: "Escrito no telefone." };
  /** O que o navegador devolveria no pedido seguinte. */
  const cookiesDe = (resposta: Response) => resposta.headers.getSetCookie().map((linha) => linha.split(";")[0]).join("; ");
  const abrir = async (cookie: string, usuarioId = "u1") => {
    api.GET.mockResolvedValue({ data: noServidor, response: new Response() });
    return (await carregarPerfil(pedido(null, { cookie, consulta: "?velha=1", usuarioId }))) as Record<string, unknown>;
  };
  const tela = async (loaderData: unknown) => {
    const Stub = createRoutesStub([{ path: "/", Component: () => createElement(Perfil as ComponentType<Record<string, unknown>>, { loaderData }) }]);
    return renderToStaticMarkup(createElement(Stub, { initialEntries: ["/"] }));
  };

  it.each<[string, string[][]]>([
    ["a tela antiga, sem referência nenhuma", [["apresentacao", "Texto novo digitado."], ["onde_trabalhei", ""]]],
    ["só uma das referências", [["apresentacao", "a"], ["onde_trabalhei", "b"], ["apresentacao_antes", "a"]]],
    ["referência repetida", [["apresentacao", "a"], ["onde_trabalhei", "b"], ["apresentacao_antes", "a"], ["apresentacao_antes", ""], ["onde_trabalhei_antes", "b"]]],
    ["campo repetido", [["apresentacao", "a"], ["apresentacao", "c"], ["onde_trabalhei", "b"], ["apresentacao_antes", ""], ["onde_trabalhei_antes", ""]]],
    ["referência sem o campo", [["apresentacao", "a"], ["apresentacao_antes", "a"], ["onde_trabalhei_antes", "Escrito no telefone."]]],
  ])("%s: não grava, e a página é carregada de novo", async (_caso, corpo) => {
    const volta = await enviar(corpo);
    expect(volta.status).toBe(302);
    expect(volta.headers.get("Location")).toBe(`${ENDERECO}?velha=1`);
    expect(volta.headers.get("X-Remix-Reload-Document")).toBe("true");
    expect(api.POST).not.toHaveBeenCalled();
  });

  it("o que foi digitado volta nos campos, com o que está salvo ao lado, e salvar de novo manda só o que difere", async () => {
    const volta = await enviar([["apresentacao", "Texto novo digitado.\r\nCom duas linhas e acento: é."], ["onde_trabalhei", ""]]);
    for (const linha of volta.headers.getSetCookie()) {
      expect(linha).toContain("HttpOnly");
      expect(linha).toContain("Max-Age=60");
    }
    const dados = await abrir(cookiesDe(volta));
    const html = await tela(dados);
    expect(html).toContain("Texto novo digitado.\nCom duas linhas e acento: é.</textarea>");
    expect(html).toContain(telaDesatualizada.perfil);
    // O que está no servidor aparece, e é a referência do próximo envio.
    expect(html).toContain("Salvo agora: Texto de antes.");
    expect(html).toContain('name="apresentacao_antes" value="Texto de antes."');
    // Campo que veio vazio e tem texto salvo mostra o salvo: salvar sem olhar não apaga o que veio do telefone.
    expect(html).toContain("Escrito no telefone.</textarea>");
    expect(html).not.toContain(textos.profissional.perfil.resultado.salvo);
  });

  it("o que foi digitado é de quem digitou: outra conta não o vê, e sem a marca no endereço também não", async () => {
    const cookie = cookiesDe(await enviar([["apresentacao", "Só meu."], ["onde_trabalhei", "Só meu também."]]));
    expect(JSON.stringify(await abrir(cookie, "outra-conta"))).not.toContain("Só meu");
    api.GET.mockResolvedValue({ data: noServidor, response: new Response() });
    expect(JSON.stringify(await carregarPerfil(pedido(null, { cookie })))).not.toContain("Só meu");
  });

  it("o texto no limite cabe num cookie, mesmo com letra de três bytes", async () => {
    const volta = await enviar([["apresentacao", "漢".repeat(600)], ["onde_trabalhei", "漢".repeat(400)]]);
    for (const linha of volta.headers.getSetCookie()) expect(linha.length).toBeLessThan(4096);
    expect((await abrir(cookiesDe(volta))).digitado).toEqual({ apresentacao: "漢".repeat(600), ondeTrabalhei: "漢".repeat(400) });
  });
});
