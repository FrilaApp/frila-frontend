/**
 * Envio que pode ter sido gravado não diz só que falhou: a caixa "Não deu para confirmar" diz onde conferir, com o
 * servidor calado e com a conexão caída. Convite, senha, preferências, cadastro do profissional, contestação, perfil,
 * criar conta, documento, acessos da conta e turno da casa. Dados sintéticos.
 */
import { createElement, type ComponentType } from "react";
import { renderToStaticMarkup } from "react-dom/server";
import { createMemoryRouter, RouterProvider } from "react-router";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";

import * as cadastro from "../app/rotas/cadastro";
import * as contaDados from "../app/rotas/conta/dados";
import * as documento from "../app/rotas/conta/documento";
import * as suspensa from "../app/rotas/conta/suspensa";
import * as convite from "../app/rotas/convite";
import * as definirSenha from "../app/rotas/definir-senha";
import * as turnoDaCasa from "../app/rotas/contratante/turno/detalhe";
import * as cadastroDoProfissional from "../app/rotas/profissional/cadastro";
import * as perfil from "../app/rotas/profissional/perfil";
import * as preferencias from "../app/rotas/profissional/preferencias";
import { criarAuth } from "../app/servidor/auth";
import type { ChavesDoIp } from "../app/servidor/saida-rest";
import { envioEmDuvida } from "../app/textos/envio-em-duvida";
import { profissionalCadastro } from "../app/textos/profissional-cadastro";
import { contaDados as contaDadosTextos } from "../app/textos/conta-dados";
import { duvidaNaCasa } from "../app/textos/envio-em-duvida-casa";
import { duvidaNaConta } from "../app/textos/envio-em-duvida-pessoa";
import { contratanteMembros } from "../app/textos/contratante-membros";
import { profissionalPreferencias } from "../app/textos/profissional-preferencias";
import { textos } from "../app/textos/pt-BR";
import { VAZIO } from "../app/servidor/profissional/cadastro";
import { VERSAO_DOS_TERMOS } from "../app/versao";
import { argumentos, GARCOM, ok, recusa, semResposta } from "./contratante-apoio";
import { No } from "./dom-minimo";
import { abrir, fecharTela } from "./queda-apoio";

const api = vi.hoisted(() => ({ GET: vi.fn(), POST: vi.fn() }));
const saida = vi.hoisted(() => ({ auth: null as unknown }));
vi.mock("../app/servidor/deste-ambiente", () => ({ apiDoUsuario: () => api, authDesteAmbiente: () => saida.auth, emailsDeDemonstracao: () => new Set() }));
vi.mock("cloudflare:workers", () => ({ env: {} }));
// Sem número nenhum no teste: a conferência do formato do documento é simulada, e quem responde é o "servidor".
vi.mock("../app/servidor/documento", async (original) => ({ ...(await original<object>()), formatoDocumentoValido: () => true, normalizarDocumento: (valor: string) => valor }));

const TOKEN = "a".repeat(64);

/** `new FormData(form)` no DOM mínimo, nos campos escondidos: é o que o último passo do cadastro manda de novo. */
class FormDoDom extends FormData {
  constructor(formulario?: unknown) {
    super();
    if (!(formulario instanceof No)) return;
    for (const no of formulario.todos("INPUT")) {
      const campo = no as No & { value?: string; name?: string };
      const nome = no.getAttribute("name") ?? campo.name;
      if (nome) this.append(nome, String(campo.value ?? no.getAttribute("value") ?? ""));
    }
  }
}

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
  ["convite", convite, { entrou: true }, "/convite", { token: TOKEN }, duvidaNaCasa.convite, contratanteMembros.convite.erros.indisponivel],
  ["preferências de chamadas", preferencias, preferenciasDaTela, "/preferencias", { antecedencia: "6", aceita_chamadas: "sim", chamadas_antes: "nao", pausa_antes: "", de_quem_antes: "nao", antecedencia_antes: "24" }, duvidaNaConta.preferencias, profissionalPreferencias.resultado.indisponivel],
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
    api.POST.mockResolvedValue(recusa(422, "campo_invalido"));
    expect((await enviar(modulo.action, caminho, campos)).duvida).toBeUndefined();
  });

  it("com código que ninguém conhece, ou 5xx com código, também é dúvida", async () => {
    for (const resposta of [recusa(422, "codigo_novo"), recusa(504, "campo_invalido")]) {
      api.POST.mockResolvedValue(resposta);
      expect((await enviar(modulo.action, caminho, campos)).duvida).toBe(true);
    }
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
    expect(pagina).toContain(contratanteMembros.convite.abrirPainel);
    expect(pagina).toContain('href="/painel"');
  });
});

describe("meu perfil", () => {
  const loaderData = { estado: "ok", perfil: { funcoes: ["Garçom"], regioes: null, total: 0, positivas: 0, apresentacao: "", ondeTrabalhei: "" }, mostrarFoto: false, linkDaAppStore: null };

  it("servidor calado: a caixa, sem dizer que não salvou", async () => {
    const resposta = await enviar(perfil.action, "/perfil", { apresentacao: "Texto sintético.", apresentacao_antes: "", onde_trabalhei: "", onde_trabalhei_antes: "" });
    expect(resposta.duvida).toBe(true);
    const pagina = desenhar(perfil.default, loaderData, resposta);
    expect(pagina).toContain(duvidaNaConta.perfil);
    expect(pagina).not.toContain(textos.profissional.perfil.resultado.indisponivel);
  });

  it("recusa com código segue sendo recusa", async () => {
    api.POST.mockResolvedValue(recusa(422, "campo_invalido"));
    expect((await enviar(perfil.action, "/perfil", { apresentacao: "Texto.", apresentacao_antes: "", onde_trabalhei: "", onde_trabalhei_antes: "" })).duvida).toBeUndefined();
  });
});

describe("criar conta e documento", () => {
  const dados = { perfil: "contratante", nome: "Pessoa Sintética", nascimento: "1990-01-01", aceite: "sim", termos_versao: VERSAO_DOS_TERMOS };

  it("criar conta com o servidor calado: a caixa, sem dizer que não criou", async () => {
    saida.auth = { documentoLigado: false };
    const resposta = await enviar(cadastro.action, "/cadastro", dados);
    expect(api.POST).toHaveBeenCalledWith("/rpc/criar_conta", expect.anything());
    expect(resposta.duvida).toBe(true);
    const pagina = desenhar(cadastro.default, { documentoLigado: false, email: null, indisponivel: false, termosVersao: VERSAO_DOS_TERMOS }, resposta);
    expect(pagina).toContain(duvidaNaConta.cadastro);
    expect(pagina).not.toContain(textos.cadastro.erros.indisponivel);
  });

  it("criar conta e documento com código que não prova nada: dúvida, também nas recusas que têm campo próprio", async () => {
    for (const resposta of [recusa(422, "codigo_novo"), recusa(504, "documento_invalido"), recusa(504, "menor_de_idade"), recusa(504, "campo_invalido", "nome")]) {
      api.POST.mockResolvedValue(resposta);
      saida.auth = { documentoLigado: false };
      expect((await enviar(cadastro.action, "/cadastro", dados)).duvida).toBe(true);
      saida.auth = { documentoLigado: true };
      api.GET.mockResolvedValue(ok({ tipo: "contratante" }));
      expect((await enviar(documento.action, "/conta/documento", { documento: "sintetico" })).duvida).toBe(true);
    }
  });

  it("documento com o servidor calado: a caixa, sem dizer que não salvou", async () => {
    saida.auth = { documentoLigado: true };
    api.GET.mockResolvedValue(ok({ tipo: "contratante" }));
    const resposta = await enviar(documento.action, "/conta/documento", { documento: "sintetico" });
    expect(resposta.duvida).toBe(true);
    const pagina = desenhar(documento.default, { profissional: false, indisponivel: false }, resposta);
    expect(pagina).toContain(duvidaNaConta.documento);
    expect(pagina).not.toContain(textos.documento.erros.indisponivel);
  });
});

describe("sair de todos os dispositivos", () => {
  const loaderData = { exportar: null, voltaDaApple: null, sessaoMudou: false, tela: "tela-1", comApple: false };
  const auth = (resposta: () => Promise<Response>) => criarAuth({ url: "https://exemplo.invalid", chavePublicavel: "sintetica" }, { fetch: resposta as never });
  const encerrar = (resposta: () => Promise<Response>) => {
    saida.auth = auth(resposta);
    return enviar(contaDados.action, "/conta", { intencao: "revogar_dispositivos" });
  };

  it.each([
    ["503", async () => new Response("{}", { status: 503 })],
    ["500", async () => new Response("", { status: 500 })],
    ["a conexão cai", () => Promise.reject(new TypeError("Network connection lost."))],
  ])("%s: a caixa dos acessos, sem falar em excluir e sem dizer que não encerrou", async (_caso, resposta) => {
    const volta = await encerrar(resposta);
    expect(volta.duvida).toBe(true);
    const pagina = desenhar(contaDados.default, loaderData, volta);
    expect(pagina).toContain(duvidaNaConta.acessos);
    expect(pagina).not.toContain(duvidaNaConta.exclusao);
    expect(pagina).not.toContain(contaDadosTextos.dispositivos.erros.indisponivel);
  });

  it("limite segue sendo recusa", async () => {
    expect((await encerrar(async () => new Response("", { status: 429 }))).duvida).toBeUndefined();
  });

  const excluir = { ciente: "sim", tela: "tela-1" };
  const encerrarTudo = { intencao: "revogar_dispositivos" };

  it.each([
    ["sair de todos", encerrarTudo, duvidaNaConta.acessos, duvidaNaConta.exclusao],
    ["excluir a conta", excluir, duvidaNaConta.exclusao, duvidaNaConta.acessos],
  ])("a conexão cai em %s: só a frase dessa ação", async (_acao, campos, frase, outra) => {
    const tela = await abrir(contaDados, loaderData);
    await tela.mandar(campos);
    expect(tela.texto()).toContain(frase);
    expect(tela.texto()).not.toContain(outra);
  });

  it.each([
    ["excluir depois de sair de todos", [{ falhaDispositivos: "indisponivel", duvida: true, acao: "acessos" }], excluir, duvidaNaConta.exclusao, duvidaNaConta.acessos],
    ["sair de todos depois de excluir", [{ falha: "indisponivel" }], encerrarTudo, duvidaNaConta.acessos, duvidaNaConta.exclusao],
  ])("a queda ao %s não herda a frase do envio anterior", async (_caso, antes, campos, frase, outra) => {
    const tela = await abrir(contaDados, loaderData, antes);
    await tela.mandar(campos === excluir ? encerrarTudo : excluir);
    await tela.mandar(campos);
    expect(tela.texto()).toContain(frase);
    expect(tela.texto()).not.toContain(outra);
  });
});

describe("a conexão cai no primeiro envio, nas telas de conta e no turno da casa", () => {
  const turno = { id: "t1", posicaoId: "p1", funcao: "Garçom", vagaDireta: false, profissional: "Pessoa Sintética", periodo: "domingo", valor: "R$ 150,00", estado: "confirmada", chegada: "nao_registrada", podeVerCodigo: true, podeConfirmar: true, atraso: { pode: false, reabre: false, desdeOAceite: false }, buscaEncerrada: false, reaberturaIncerta: false, podeCancelar: true, podeAvaliar: false, respostaDada: null, profissionalId: "pr1", podeIncluirNaEquipe: false };

  it.each([
    ["perfil", perfil, { estado: "ok", perfil: { funcoes: ["Garçom"], regioes: null, total: 0, positivas: 0, apresentacao: "", ondeTrabalhei: "" }, mostrarFoto: false, linkDaAppStore: null }, { apresentacao: "Texto.", apresentacao_antes: "", onde_trabalhei: "", onde_trabalhei_antes: "" }, duvidaNaConta.perfil],
    ["criar conta", cadastro, { documentoLigado: false, email: null, indisponivel: false, termosVersao: VERSAO_DOS_TERMOS }, { perfil: "contratante" }, duvidaNaConta.cadastro],
    ["documento", documento, { profissional: false, indisponivel: false }, { documento: "sintetico" }, duvidaNaConta.documento],
    ["turno da casa", turnoDaCasa, { estado: "ok", casaId: "c1", turno }, { intencao: "confirmar_presenca" }, duvidaNaCasa.turno],
  ])("%s", async (_nome, modulo, loaderData, campos, frase) => {
    const tela = await abrir(modulo, loaderData);
    await tela.mandar(campos as Record<string, string>);
    expect(tela.texto()).toContain(envioEmDuvida.titulo);
    expect(tela.texto()).toContain(frase);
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

  it.each([
    ["Continuar", { passo: "funcoes", ir: "avancar" }],
    ["Voltar", { passo: "servicos", ir: "voltar" }],
  ])("%s que cai na hora, sem a tela desenhar o envio: continua sem a caixa", async (_botao, campos) => {
    const tela = await abrir(cadastroDoProfissional, loaderData, [], { naHora: true });
    await tela.mandar(campos);
    expect(tela.texto()).toContain(textos.pwa.semInternet.rede_caiu);
    expect(tela.texto()).not.toContain(envioEmDuvida.titulo);
  });

  const noUltimoPasso = (mudancas: object = {}) => ({ passo: "servicos", erro: null, valores: { ...VAZIO, funcoes: [GARCOM], ponto_regiao: "3", janelas: ["1-08:00-12:00"], atende_todo_df: true, ...mudancas } });

  /** Manda o último passo, sem resposta, e faz o "servidor" devolver depois a lista que a tela guardou escondida. */
  async function depoisDeUmEnvioSemResposta(primeira: object, segunda: object, semResposta: object | null) {
    const terceira: { incertas?: string[] } = { ...segunda };
    const tela = await abrir(cadastroDoProfissional, loaderData, [primeira, semResposta, terceira]);
    vi.stubGlobal("FormData", FormDoDom);
    await tela.mandar({ passo: "regioes", ir: "avancar" });
    await tela.mandar({ passo: "servicos", ir: "avancar" });
    expect(tela.texto()).toContain(envioEmDuvida.titulo);
    expect(tela.texto()).not.toContain(profissionalCadastro.mudouDepoisDaDuvida);
    const escondido = tela.todos("INPUT").find((no) => (no.getAttribute("name") ?? (no as No & { name?: string }).name) === "incertas") as (No & { value: string }) | undefined;
    terceira.incertas = JSON.parse(escondido?.value ?? "[]") as string[];
    await tela.mandar({ passo: "regioes", ir: "avancar" });
    return tela;
  }

  it.each([
    ["as funções", { funcoes: [GARCOM, "outra"] }],
    ["o ponto", { ponto_regiao: "4" }],
    ["os horários", { janelas: ["2-08:00-12:00"] }],
  ])("segunda tentativa mudando %s: avisa antes de enviar, com o servidor calado e com a queda", async (_caso, mudanca) => {
    for (const semResposta of [{ ...noUltimoPasso(), duvida: true }, null]) {
      const tela = await depoisDeUmEnvioSemResposta(noUltimoPasso(), noUltimoPasso(mudanca), semResposta);
      expect(tela.texto()).toContain(profissionalCadastro.mudouDepoisDaDuvida);
      await fecharTela();
    }
  });

  it("a mesma tentativa de novo, só com a ordem trocada, não avisa", async () => {
    const primeira = noUltimoPasso({ janelas: ["1-08:00-12:00", "2-08:00-12:00"] });
    const invertida = noUltimoPasso({ janelas: ["2-08:00-12:00", "1-08:00-12:00"] });
    const tela = await depoisDeUmEnvioSemResposta(primeira, invertida, null);
    expect(tela.texto()).not.toContain(profissionalCadastro.mudouDepoisDaDuvida);
  });

  it("a ação leva adiante o que ficou sem resposta, também nos passos que só andam", async () => {
    const incertas = JSON.stringify(["tentativa-sintetica"]);
    const resposta = await enviar(cadastroDoProfissional.action, "/perfil/cadastro", { passo: "servicos", ir: "voltar", incertas });
    expect(resposta).toMatchObject({ incertas: ["tentativa-sintetica"] });
  });

  it("a conexão cai no primeiro envio: a caixa diz o que conferir", async () => {
    const tela = await abrir(cadastroDoProfissional, loaderData);
    vi.stubGlobal("FormData", FormDoDom);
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

  it("504 com código ao criar o perfil, também no de um campo: dúvida", async () => {
    api.GET.mockImplementation(async (rota: string) =>
      rota === "/funcao" ? ok([{ id: GARCOM, nome: "Garçom", categoria: "Salão" }]) : rota === "/regiao_administrativa" ? ok([{ id: 3, numero: "III", nome: "Taguatinga", centroide: { coordinates: [-48, -15.8] } }]) : ok([]),
    );
    api.POST.mockResolvedValue(recusa(504, "campo_invalido", "funcoes"));
    const resposta = await enviar(cadastroDoProfissional.action, "/perfil/cadastro", { passo: "servicos", ir: "avancar", funcoes: GARCOM, ponto_regiao: "3", atende_todo_df: "sim" });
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
