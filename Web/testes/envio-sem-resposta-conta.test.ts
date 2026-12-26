/**
 * Envio que pode ter sido gravado não diz só que falhou: a caixa "Não deu para confirmar" diz onde conferir, com o
 * servidor calado e com a conexão caída. Convite, senha, preferências, cadastro do profissional e contestação.
 * Dados sintéticos.
 */
import { createElement, type ComponentType } from "react";
import { renderToStaticMarkup } from "react-dom/server";
import { createMemoryRouter, RouterProvider } from "react-router";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";

import * as suspensa from "../app/rotas/conta/suspensa";
import * as convite from "../app/rotas/convite";
import * as definirSenha from "../app/rotas/definir-senha";
import * as cadastroDoProfissional from "../app/rotas/profissional/cadastro";
import * as preferencias from "../app/rotas/profissional/preferencias";
import { criarAuth } from "../app/servidor/auth";
import type { ChavesDoIp } from "../app/servidor/saida-rest";
import { envioEmDuvida } from "../app/textos/envio-em-duvida";
import { duvidaNaCasa } from "../app/textos/envio-em-duvida-casa";
import { duvidaNaConta } from "../app/textos/envio-em-duvida-pessoa";
import { textos } from "../app/textos/pt-BR";
import { argumentos, GARCOM, ok, recusa, semResposta } from "./contratante-apoio";
import { abrir, fecharTela } from "./queda-apoio";

const api = vi.hoisted(() => ({ GET: vi.fn(), POST: vi.fn() }));
const saida = vi.hoisted(() => ({ auth: null as unknown }));
vi.mock("../app/servidor/deste-ambiente", () => ({ apiDoUsuario: () => api, authDesteAmbiente: () => saida.auth, emailsDeDemonstracao: () => new Set() }));
vi.mock("cloudflare:workers", () => ({ env: {} }));

const TOKEN = "a".repeat(64);

beforeEach(() => {
  api.GET.mockReset();
  api.POST.mockReset().mockResolvedValue(semResposta(504));
});
afterEach(async () => fecharTela());

function desenhar(tela: unknown, loaderData: unknown, actionData?: unknown) {
  const elemento = createElement(tela as ComponentType<Record<string, unknown>>, { loaderData, actionData });
  const roteador = createMemoryRouter([{ path: "*", element: elemento }], { initialEntries: ["/tela"] });
  const pagina = renderToStaticMarkup(createElement(RouterProvider, { router: roteador }));
  roteador.dispose();
  return pagina;
}
const enviar = (acao: unknown, caminho: string, campos: Record<string, string>) =>
  (acao as (a: never) => Promise<{ duvida?: true }>)(argumentos(caminho, campos));

const suspensao = { estado: "suspensa", motivo: "Motivo sintético", desde: "01/12/2026", contestacao: null };
const preferenciasDaTela = { estado: "ok", preferencias: { aceitaChamadas: false, deQuemJaTrabalhou: true, antecedencia: 6, pausadoAte: null, semAparelho: false, semServicoComPreco: false, semRegiao: false } };

const TELAS = [
  ["convite", convite, { entrou: true }, "/convite", { token: TOKEN }, duvidaNaCasa.convite, textos.contratanteMembros.convite.erros.indisponivel],
  ["preferências de chamadas", preferencias, preferenciasDaTela, "/preferencias", { antecedencia: "6", aceita_chamadas: "sim", aceita_chamadas_antes: "nao" }, duvidaNaConta.preferencias, textos.profissional.preferencias.resultado.indisponivel],
  ["contestação", suspensa, suspensao, "/conta/suspensa", { relato: "Relato sintético com mais de vinte letras." }, duvidaNaConta.contestacao, textos.suspensao.resultado.indisponivel],
] as const;

describe.each(TELAS)("%s", (_nome, modulo, loaderData, caminho, campos, frase, falha) => {
  it("servidor calado: a ação marca a dúvida, e a tela mostra a caixa sem o erro de falha", async () => {
    const resposta = await enviar(modulo.action, caminho, campos);
    expect(resposta.duvida).toBe(true);
    const pagina = desenhar(modulo.default, loaderData, resposta);
    expect(pagina).toContain(envioEmDuvida.titulo);
    expect(pagina).toContain(frase);
    expect(falha).toBeTruthy();
    expect(pagina).not.toContain(falha);
  });

  it("recusa com código segue sendo recusa", async () => {
    api.POST.mockResolvedValue(recusa(422, "outra_coisa"));
    expect((await enviar(modulo.action, caminho, campos)).duvida).toBeUndefined();
  });

  it("a conexão cai no primeiro envio: a mesma caixa", async () => {
    const tela = await abrir(modulo, loaderData);
    await tela.mandar(campos);
    expect(tela.texto()).toContain(envioEmDuvida.titulo);
    expect(tela.texto()).toContain(frase);
  });
});

describe("convite usado", () => {
  it("quem já entrou não é mandado pedir outro: manda ver no Painel antes", async () => {
    api.POST.mockResolvedValue(recusa(422, "convite_invalido"));
    const resposta = await enviar(convite.action, "/convite", { token: TOKEN });
    const pagina = desenhar(convite.default, { entrou: true }, resposta);
    expect(pagina).toContain("Veja no Painel se a casa já aparece; se não aparecer, peça um novo");
    expect(pagina).toContain(textos.contratanteMembros.convite.abrirPainel);
    expect(pagina).toContain('href="/painel"');
  });
});

describe("cadastro do profissional", () => {
  const loaderData = { situacao: "pode_criar", funcoes: [{ categoria: "Salão", funcoes: [{ id: GARCOM, nome: "Garçom" }] }], regioes: [{ id: 3, nome: "Taguatinga", comCentro: true }] };

  it.each([
    ["Continuar", { passo: "funcoes", ir: "avancar" }],
    ["Voltar", { passo: "servicos", ir: "voltar" }],
    ["Adicionar horário", { passo: "horarios", ir: "adicionar_horario" }],
    ["Remover horário", { passo: "horarios", remover: "1-08:00-12:00" }],
  ])("%s não grava: a conexão cai e não aparece a caixa", async (_botao, campos) => {
    const tela = await abrir(cadastroDoProfissional, loaderData);
    await tela.mandar(campos);
    expect(tela.texto()).toContain(textos.pwa.semInternet.rede_caiu);
    expect(tela.texto()).not.toContain(envioEmDuvida.titulo);
  });

  it("a conexão cai no primeiro envio: a caixa diz o que conferir", async () => {
    const tela = await abrir(cadastroDoProfissional, loaderData);
    await tela.mandar({ passo: "servicos", ir: "avancar", funcoes: GARCOM });
    expect(tela.texto()).toContain(envioEmDuvida.titulo);
    expect(tela.texto()).toContain(duvidaNaConta.cadastroDoProfissional);
  });

  it("servidor calado no último passo: a ação marca a dúvida", async () => {
    api.GET.mockImplementation(async (rota: string) =>
      rota === "/funcao" ? ok([{ id: GARCOM, nome: "Garçom", categoria: "Salão" }]) : rota === "/regiao_administrativa" ? ok([{ id: 3, numero: "III", nome: "Taguatinga", centroide: { coordinates: [-48, -15.8] } }]) : ok([]),
    );
    const resposta = await enviar(cadastroDoProfissional.action, "/perfil/cadastro", { passo: "servicos", ir: "avancar", funcoes: GARCOM, ponto_regiao: "3", atende_todo_df: "sim" });
    expect(api.POST).toHaveBeenCalledWith("/rpc/criar_perfil_profissional", expect.anything());
    expect(resposta.duvida).toBe(true);
  });
});

describe("definir a senha", () => {
  const acesso = `cabecalho.${btoa(JSON.stringify({ sub: "0f7e1c2a-3b4d-4e5f-8a9b-0c1d2e3f4a5b", session_id: "s1" }))}.assinatura`;
  const auth = (resposta: () => Promise<Response>, chavesIp?: ChavesDoIp) =>
    criarAuth({ url: "https://exemplo.invalid", chavePublicavel: "sintetica" }, { fetch: resposta as never, ...(chavesIp ? { chavesIp } : {}) });
  /** O que a função responde, com o corpo dela: o mesmo 503 sai antes e depois de o Auth gravar a senha. */
  const daFuncao = (status: number, code: string) => async () =>
    new Response(JSON.stringify({ code, message: code, details: null }), { status, headers: { "Content-Type": "application/json", ...(status === 503 ? { "Retry-After": "5" } : {}) } });
  const salvar = (resposta: () => Promise<Response>) => {
    saida.auth = auth(resposta);
    return enviar(definirSenha.action, "/definir-senha?origem=alteracao", { origem: "alteracao", senha: "senha-sintetica-123", confirmacao: "senha-sintetica-123" });
  };

  it.each([
    ["503 indisponivel da função", daFuncao(503, "indisponivel")],
    ["500 com código", daFuncao(500, "erro_interno")],
    ["502 sem código", async () => new Response("", { status: 502 })],
    ["sucesso sem corpo", async () => new Response(null, { status: 200 })],
    ["a conexão cai", () => Promise.reject(new TypeError("Network connection lost."))],
  ])("%s: a tela não afirma que não salvou", async (_caso, resposta) => {
    const volta = await salvar(resposta);
    expect(volta.duvida).toBe(true);
    const pagina = desenhar(definirSenha.default, { origem: "alteracao" }, volta);
    expect(pagina).toContain(duvidaNaConta.senha);
    expect(pagina).not.toContain(textos.definirSenha.erros.indisponivel);
  });

  it("recusa que a função dá antes de gravar segue sendo recusa", async () => {
    expect((await salvar(daFuncao(422, "senha_fraca"))).duvida).toBeUndefined();
  });

  it("falha ao preparar o pedido, que nem sai, é falha certa", async () => {
    const chamado = vi.fn();
    const quebrada = { get segredo(): string { throw new Error("sem chave"); }, id: "a1" };
    const resultado = await auth(chamado as never, quebrada).definirSenha({ acesso, novaSenha: "senha-sintetica-123", manterDispositivoAtual: false, visitante: "203.0.113.7" });
    expect(resultado).toEqual({ ok: false, motivo: "indisponivel" });
    expect(chamado).not.toHaveBeenCalled();
  });

  it("a queda no navegador mostra onde conferir", () => {
    expect(definirSenha.handle.duvidaSemResposta).toBe(true);
  });
});
