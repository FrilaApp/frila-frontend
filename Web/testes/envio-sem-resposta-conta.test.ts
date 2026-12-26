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
import { envioEmDuvida } from "../app/textos/envio-em-duvida";
import { duvidaNaCasa } from "../app/textos/envio-em-duvida-casa";
import { duvidaNaConta } from "../app/textos/envio-em-duvida-pessoa";
import { textos } from "../app/textos/pt-BR";
import { argumentos, GARCOM, ok, recusa, semResposta } from "./contratante-apoio";
import { abrir, fecharTela } from "./queda-apoio";

const api = vi.hoisted(() => ({ GET: vi.fn(), POST: vi.fn() }));
vi.mock("../app/servidor/deste-ambiente", () => ({ apiDoUsuario: () => api, authDesteAmbiente: () => null, emailsDeDemonstracao: () => new Set() }));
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
  const auth = (resposta: () => Promise<Response>) => criarAuth({ url: "https://exemplo.invalid", chavePublicavel: "sintetica" }, { fetch: resposta as never });
  const pedido = { acesso: "sintetico", novaSenha: "senha-sintetica-123", manterDispositivoAtual: false };

  it.each([
    ["a conexão cai", () => Promise.reject(new TypeError("Network connection lost."))],
    ["502 sem código", async () => new Response("", { status: 502 })],
    ["sucesso sem corpo", async () => new Response(null, { status: 200 })],
  ])("%s: não se sabe se gravou", async (_caso, resposta) => {
    expect(await auth(resposta).definirSenha(pedido)).toMatchObject({ ok: false, motivo: "indisponivel", incerto: true });
  });

  it("recusa com código não é dúvida, e a queda no navegador mostra onde conferir", async () => {
    const recusada = await auth(async () => new Response(JSON.stringify({ code: "senha_fraca" }), { status: 422 })).definirSenha(pedido);
    expect(recusada).toEqual({ ok: false, motivo: "senha_fraca" });
    expect(definirSenha.handle.duvidaSemResposta).toBe(true);
    const pagina = desenhar(definirSenha.default, { origem: "alteracao" }, { erro: "indisponivel", origem: "alteracao", duvida: true });
    expect(pagina).toContain(duvidaNaConta.senha);
    expect(pagina).not.toContain(textos.definirSenha.erros.indisponivel);
  });
});
