/** Provas dos itens do PR 2: frase única de texto recusado (foco + valor + turno), D73 (prazo_resposta_ate) e D76 (foco + Casas bloqueadas). Dados sintéticos. */
import { act, createElement, useState } from "react";
import { renderToStaticMarkup } from "react-dom/server";
import { createMemoryRouter, createRoutesStub, RouterContextProvider, RouterProvider } from "react-router";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";

import { contextoDaSessao } from "../app/contexto";
import BuscaDaCasa, { action as agirNaBusca } from "../app/rotas/contratante/busca";
import TurnoDaCasa, { action as agirNoTurnoDaCasa } from "../app/rotas/contratante/turno/detalhe";
import VagaDaCasa, { action as agirNaVaga } from "../app/rotas/contratante/vaga";
import PublicarVaga, { action as publicarVaga } from "../app/rotas/contratante/publicar-vaga";
import Inicio from "../app/rotas/inicio";
import Bloqueados from "../app/rotas/profissional/bloqueados";
import CadastroDoProfissional, { action as agirNoCadastro } from "../app/rotas/profissional/cadastro";
import DenunciarACasa, { action as enviarDenuncia } from "../app/rotas/profissional/denunciar";
import Perfil, { action as agirNoPerfil } from "../app/rotas/profissional/perfil";
import TurnoDoProfissional, { action as agirNoTurno } from "../app/rotas/profissional/turno";
import PublicarEscala, { action as agirNaEscala } from "../app/rotas/contratante/publicar-escala";
import { dataNoDf } from "../app/servidor/contratante/publicar-vaga";
import { TEXTO_RECUSADO_ENVIAR, TEXTO_RECUSADO_PUBLICAR } from "../app/textos/texto-recusado";
import { CASA, GARCOM, ok, recusa } from "./contratante-apoio";
import { criarJanela, No } from "./dom-minimo";

const api = vi.hoisted(() => ({ GET: vi.fn(), POST: vi.fn() }));
vi.mock("cloudflare:workers", () => ({ env: { WEB_LIGADA: "1", AMBIENTE: "dev" } }));
vi.mock("../app/servidor/deste-ambiente", () => ({
  vagaNaDenunciaLigada: () => false,
  apiDoUsuario: () => api,
  appleServicesId: () => null,
  authDesteAmbiente: () => null,
  desejaUsarGoogleDireto: () => false,
  fotoEnviarLigado: () => false,
  funcoesDoUsuario: () => ({ POST: vi.fn() }),
  pararDeProcurarLigado: () => false,
  valorParaCompararLigado: () => false,
}));
// Com o recurso do bloqueio ligado, a casa pode cancelar um profissional só.
vi.mock("../app/servidor/configuracao", async (original) => ({ ...(await original<object>()), aceiteDoBloqueioLigado: async () => true }));

const TURNO_ID = "44444444-4444-4444-8444-444444444444";
const POSICAO_ID = "55555555-5555-4555-8555-555555555555";
const VAGA_ID = "66666666-6666-4666-8666-666666666666";
const CHAVE = "77777777-7777-4777-8777-777777777777";
const BARTENDER = "88888888-8888-4888-8888-888888888888";

function args(caminho: string, dados?: Record<string, string>) {
  const context = new RouterContextProvider();
  context.set(contextoDaSessao, { acesso: "token-sintetico", usuarioId: "u1", email: "p@frila.test", visitante: null });
  const request = new Request(`https://frilabr.com/app${caminho}`, {
    method: dados ? "POST" : "GET",
    headers: { Origin: "https://frilabr.com" },
    body: dados ? new URLSearchParams(dados) : undefined,
  });
  return { request, context, params: { turnoId: TURNO_ID, vagaId: VAGA_ID }, url: new URL(request.url), matches: [] } as never;
}

let desmontar = () => {};
beforeEach(() => {
  api.GET.mockReset();
  api.POST.mockReset();
});
afterEach(() => {
  desmontar();
  vi.restoreAllMocks();
  vi.unstubAllGlobals();
});

async function montarComFoco(Tela: unknown, loaderData: unknown, initialActionData?: unknown) {
  const focados: No[] = [];
  vi.spyOn(No.prototype, "focus").mockImplementation(function (this: No) {
    focados.push(this);
  });
  vi.spyOn(No.prototype, "scrollIntoView").mockImplementation(() => {});
  const { janela, documento, corpo } = criarJanela("https://frilabr.com/app/teste", vi.fn());
  for (const [k, v] of Object.entries({ window: janela, document: documento, HTMLIFrameElement: janela.HTMLIFrameElement, IS_REACT_ACT_ENVIRONMENT: true })) {
    vi.stubGlobal(k, v);
  }
  const { createRoot } = await import("react-dom/client");
  let responder!: (dados: unknown) => Promise<void>;
  const Casca = () => {
    const [actionData, setActionData] = useState<unknown>(initialActionData);
    responder = (dados) => act(async () => setActionData(dados));
    return createElement(Tela as never, { loaderData, actionData } as never);
  };
  const roteador = createMemoryRouter([{ path: "/", element: createElement(Casca) }]);
  const raiz = createRoot(corpo as never);
  await act(async () => raiz.render(createElement(RouterProvider, { router: roteador })));
  desmontar = () => {
    act(() => raiz.unmount());
    roteador.dispose();
  };
  return { corpo, focados, responder };
}

describe("PR 2 (a): frase única, preservação no campo, foco e turno", () => {
  it("perfil (/perfil): preserva onde trabalhei/apresentação e foca no textarea recusado", async () => {
    api.POST.mockResolvedValueOnce(recusa(422, "campo_invalido", "onde_trabalhei"));
    const resposta = await agirNoPerfil(args("/perfil", { apresentacao: "Garçom experiente", apresentacao_antes: "Antigo", onde_trabalhei: "Chame no 61 99999-0000", onde_trabalhei_antes: "" }));
    const loaderPerfil = {
      estado: "ok" as const,
      linkDaAppStore: null,
      mostrarFoto: false,
      perfil: { funcoes: ["Garçom"], regioes: null, positivas: 1, total: 1, apresentacao: "Antigo", ondeTrabalhei: "" },
    };
    const { corpo, focados, responder } = await montarComFoco(Perfil, loaderPerfil);
    await responder(resposta);
    expect(corpo.textContent).toContain(TEXTO_RECUSADO_PUBLICAR);
    expect(focados.at(-1)?.getAttribute("id")).toBe("onde_trabalhei");
    const html = renderToStaticMarkup(createElement(createRoutesStub([{ path: "*", Component: () => createElement(Perfil as never, { loaderData: loaderPerfil, actionData: resposta } as never) }])));
    expect(html).toContain("Chame no 61 99999-0000");
    expect(html).toContain("Garçom experiente");
  });

  it("publicar vaga (/painel/publicar): traje e observações usam frase única de publicar com valor preservado e foco", async () => {
    api.GET.mockResolvedValueOnce(ok({ id: CASA, nome: "Bar", endereco: "Rua 1", regiao_administrativa: "Plano Piloto", ponto: { latitude: -15.8, longitude: -47.9 }, cnpj: null, tipo: "bar", telefone: "61" }));
    api.POST.mockResolvedValueOnce(recusa(422, "campo_invalido", "traje"));
    const acao = await publicarVaga(args("/painel/publicar", {
      casa: CASA, chave: CHAVE, funcao_id: GARCOM, dia: dataNoDf(), inicio: "18:00", fim: "23:00",
      valor: "180", posicoes: "1", modo: "urgencia", responsavel_local: "Ana", traje: "Camisa + zap 9999", observacoes: "Obs ok",
    }));
    expect(acao.erros).toEqual({ traje: TEXTO_RECUSADO_PUBLICAR });
    expect(acao.valores.traje).toBe("Camisa + zap 9999");

    const loaderVaga = { casa: { id: CASA, nome: "Bar" }, grupos: [{ categoria: "Salão", funcoes: [{ id: GARCOM, nome: "Garçom" }] }], paraComparar: null, chave: CHAVE };
    const { focados, responder } = await montarComFoco(PublicarVaga, loaderVaga);
    await responder(acao);
    const focado = focados.at(-1) as unknown as { name?: string; getAttribute(k: string): string | null } | undefined;
    expect(focado?.name ?? focado?.getAttribute("name")).toBe("traje");
  });

  it("chamar profissional (/casa/busca): recado recusado usa 'enviado', responsável usa 'publicado', ambos preservam e focam no campo", async () => {
    const cartao = { id: TURNO_ID, nome: "Alex", servico: "Garçom", preco: "R$ 150", regioes: "DF", distancia: "até 5 km", reputacao: "Sem histórico", disponivel: true, chave: CHAVE };
    api.GET.mockResolvedValueOnce(ok({ id: CASA, nome: "Bar", endereco: "Rua 1", regiao_administrativa: "Plano Piloto", ponto: { latitude: -15.8, longitude: -47.9 } }));
    api.POST.mockResolvedValueOnce(recusa(422, "campo_invalido", "recado"));
    const acaoRecado = await agirNaBusca(args("/casa/busca", {
      casa: CASA, intencao: `chamar:${TURNO_ID}`, cartoes: JSON.stringify([cartao]), funcao_id: GARCOM,
      dia: "2099-12-20", inicio: "18:00", fim: "23:00", valor: "180", total: "sim", responsavel_local: "Ana", recado: "Pix 61999",
    }));
    expect(acaoRecado).toMatchObject({ estado: "ok", errosDosTermos: { recado: true } });
    if (acaoRecado.estado === "ok") expect(acaoRecado.termos.recado).toBe("Pix 61999");

    const loaderBusca = { casa: { id: CASA, nome: "Bar" }, grupos: [], regioes: [], catalogoIndisponivel: false, avisoDaVaga: null, vaga: null };
    const { corpo, focados, responder } = await montarComFoco(BuscaDaCasa, loaderBusca);
    await responder(acaoRecado);
    expect(corpo.textContent).toContain(TEXTO_RECUSADO_ENVIAR);
    expect(focados.at(-1)?.getAttribute("name")).toBe("recado");
  });

  it("desistir do turno (profissional) e cancelar turno (casa): motivo_recusado usa 'enviado', preserva texto, foca no campo e NÃO mostra cancelado", async () => {
    api.POST.mockResolvedValueOnce(recusa(422, "campo_invalido", "motivo"));
    const acaoPro = await agirNoTurno(args(`/turnos/${TURNO_ID}`, { intencao: "desistir", posicao_id: POSICAO_ID, motivo: "Me chama no zap 6199" }));
    expect(acaoPro).toEqual({ resultado: "motivo_recusado", motivo: "Me chama no zap 6199" });

    const loaderTurnoPro = {
      estado: "ok" as const,
      turno: {
        id: TURNO_ID, posicaoId: POSICAO_ID, funcao: "Garçom", casa: "Bar", casaId: CASA, periodo: "Hoje", fim: "2099-12-20T23:00:00Z",
        local: "Rua 1", valor: "R$ 150", estado: "confirmada" as const, cancelamento: null, aCaminho: false, presenca: false,
        podeAvisar: true, podeDesistir: true, ponto: null, podeChegar: false, precisaDoCodigo: false, podeChegarDeNovo: false,
        verificado: false, podeEncerrar: false, encerraDepois: false, saiu: false, podeAvaliar: false, respostaDada: null,
      },
    };
    const mPro = await montarComFoco(TurnoDoProfissional, loaderTurnoPro);
    await mPro.responder(acaoPro);
    expect(mPro.corpo.textContent).toContain(TEXTO_RECUSADO_ENVIAR);
    expect(mPro.corpo.textContent).not.toContain("Você desistiu");
    expect(mPro.corpo.textContent).not.toContain("Cancelado");
    expect(mPro.focados.at(-1)?.getAttribute("id")).toBe("motivo");

    // Casa cancelando turno
    desmontar();
    api.POST.mockResolvedValueOnce(recusa(422, "campo_invalido", "motivo"));
    const acaoCasa = await agirNoTurnoDaCasa(args(`/casa/turnos/${TURNO_ID}`, { intencao: "cancelar", posicao_id: POSICAO_ID, motivo: "Chama no email a@b.com" }));
    expect(acaoCasa).toEqual({ cancelamento: "motivo_recusado", motivo: "Chama no email a@b.com" });
    const loaderTurnoCasa = {
      estado: "ok" as const, casaId: CASA,
      turno: {
        id: TURNO_ID, posicaoId: POSICAO_ID, funcao: "Garçom", vagaDireta: false, profissional: "João", periodo: "Hoje",
        valor: "R$ 150", estado: "confirmada" as const, chegada: "sem_checkin" as const, podeVerCodigo: false, podeConfirmar: false,
        atraso: { pode: false, reabre: false, desdeOAceite: false }, buscaEncerrada: false, reaberturaIncerta: false, podeCancelar: true,
        podeAvaliar: false, respostaDada: null, profissionalId: TURNO_ID, podeIncluirNaEquipe: false,
      },
    };
    const mCasa = await montarComFoco(TurnoDaCasa, loaderTurnoCasa);
    await mCasa.responder(acaoCasa);
    expect(mCasa.corpo.textContent).toContain(TEXTO_RECUSADO_ENVIAR);
    expect(mCasa.corpo.textContent).not.toContain("Turno cancelado.");
    expect(mCasa.focados.at(-1)?.getAttribute("id")).toBe("motivo");
  });

  it("motivo_recusado quando o formulário de cancelar/desistir sumiu: mostra recusa no topo com foco e nunca diz cancelado", async () => {
    const loaderTurnoProSemForm = {
      estado: "ok" as const,
      turno: {
        id: TURNO_ID, posicaoId: POSICAO_ID, funcao: "Garçom", casa: "Bar", casaId: CASA, periodo: "Hoje", fim: "2099-12-20T23:00:00Z",
        local: "Rua 1", valor: "R$ 150", estado: "confirmada" as const, cancelamento: null, aCaminho: false, presenca: false,
        podeAvisar: false, podeDesistir: false, ponto: null, podeChegar: false, precisaDoCodigo: false, podeChegarDeNovo: false,
        verificado: false, podeEncerrar: false, encerraDepois: false, saiu: false, podeAvaliar: false, respostaDada: null,
      },
    };
    const mPro = await montarComFoco(TurnoDoProfissional, loaderTurnoProSemForm);
    await mPro.responder({ resultado: "motivo_recusado", motivo: "Zap 6199" });
    expect(mPro.corpo.textContent).toContain(TEXTO_RECUSADO_ENVIAR);
    expect(mPro.corpo.textContent).not.toContain("Você desistiu");
    expect(mPro.focados.at(-1)?.getAttribute("role")).toBe("alert");
    desmontar();

    const loaderTurnoCasaSemForm = {
      estado: "ok" as const, casaId: CASA,
      turno: {
        id: TURNO_ID, posicaoId: POSICAO_ID, funcao: "Garçom", vagaDireta: false, profissional: "João", periodo: "Hoje",
        valor: "R$ 150", estado: "confirmada" as const, chegada: "em_curso" as const, podeVerCodigo: false, podeConfirmar: false,
        atraso: { pode: false, reabre: false, desdeOAceite: false }, buscaEncerrada: false, reaberturaIncerta: false, podeCancelar: false,
        podeAvaliar: false, respostaDada: null, profissionalId: TURNO_ID, podeIncluirNaEquipe: false,
      },
    };
    const mCasa = await montarComFoco(TurnoDaCasa, loaderTurnoCasaSemForm);
    await mCasa.responder({ cancelamento: "motivo_recusado", motivo: "Zap 6199" });
    expect(mCasa.corpo.textContent).toContain(TEXTO_RECUSADO_ENVIAR);
    expect(mCasa.corpo.textContent).not.toContain("Turno cancelado.");
    expect(mCasa.focados.at(-1)?.getAttribute("role")).toBe("alert");
  });

  it("cancelar vaga (/painel/vagas/:id): motivo_recusado preserva motivo e foca em #motivo sem cancelar", async () => {
    api.POST.mockResolvedValueOnce(recusa(422, "campo_invalido", "motivo"));
    const acao = await agirNaVaga(args(`/painel/vagas/${VAGA_ID}?casa=${CASA}`, { casa: CASA, intencao: "cancelar", motivo: "Link http://x.test" }));
    expect(acao).toEqual({ erro: TEXTO_RECUSADO_ENVIAR, onde: "cancelar", motivo: "Link http://x.test" });

    const loaderVagaCasa = {
      estado: "ok" as const, casaId: CASA, porChamada: null, candidatos: null, candidatosIndisponiveis: false,
      escolhido: false, turnoEscolhido: null, cancelada: false, podeCancelar: true, podeParar: false,
      chaves: { repetir: CHAVE, restantes: CHAVE, publicar: CHAVE },
      vaga: {
        id: VAGA_ID, funcao: "Garçom", dia: "Hoje", horario: "18h", valor: "R$ 150", local: "Rua 1", regiao: "Plano",
        modo: "urgencia" as const, estado: "publicada" as const, rotulo: "aberta" as const, soPorChamada: false,
        naoOferecida: false, ocupadas: 0, posicoes: 1, buscaEncerrada: false, oculta: false, republicavelEmUrgencia: 0,
        alertaVagaVazia: false, inicioEm: "2099-12-20T18:00:00Z", lista: [],
      },
    };
    const { corpo, focados, responder } = await montarComFoco(VagaDaCasa, loaderVagaCasa);
    await responder(acao);
    expect(corpo.textContent).toContain(TEXTO_RECUSADO_ENVIAR);
    expect(corpo.textContent).not.toContain("Vaga cancelada.");
    expect(focados.at(-1)?.getAttribute("id")).toBe("motivo");
  });

  it("serviços (/perfil/cadastro): pacote recusado mostra frase única de publicar e foca no campo do pacote", async () => {
    api.GET.mockImplementation(async (rota: string) => {
      if (rota === "/rpc/meu_perfil_detalhado") return recusa(404, "nao_encontrado");
      if (rota === "/funcao")
        return ok([
          { id: GARCOM, nome: "Garçom", categoria: "Salão", permite_hora: true, permite_diaria: true, permite_evento: true, permite_pacote: true, permite_por_pessoa: true, permite_a_combinar: true },
          { id: BARTENDER, nome: "Bartender", categoria: "Salão", permite_hora: true, permite_diaria: true, permite_evento: true, permite_pacote: true, permite_por_pessoa: true, permite_a_combinar: true },
        ]);
      if (rota === "/regiao_administrativa") return ok([{ id: 1, numero: "I", nome: "Plano Piloto" }]);
      return ok({});
    });
    api.POST
      .mockResolvedValueOnce(ok({ id: "p1" })) // criar_perfil_profissional
      .mockResolvedValueOnce(ok({})) // definir_regioes_atendidas
      .mockResolvedValueOnce(recusa(422, "campo_invalido", "descricao_pacote"));
    const acao = await agirNoCadastro(args("/perfil/cadastro", {
      passo: "servicos", ir: "avancar", funcoes: GARCOM, ponto_regiao: "1", janelas: "5-18:00-02:00", regioes: "1",
      [`unidade:${GARCOM}`]: "pacote", [`valor:${GARCOM}`]: "500", [`pacote:${GARCOM}`]: "Pix 11999",
    }));
    expect(acao).toMatchObject({ passo: "servicos", campo: "pacote" });
    expect(acao.erro).toContain(TEXTO_RECUSADO_PUBLICAR);

    const loaderCad = { situacao: "pode_criar" as const, funcoes: [{ categoria: "Salão", funcoes: [{ id: GARCOM, nome: "Garçom" }] }], regioes: [{ id: 1, nome: "Plano Piloto", comCentro: true }] };
    const { focados, responder } = await montarComFoco(CadastroDoProfissional, loaderCad);
    await responder(acao);
    const focado = focados.at(-1) as unknown as { name?: string; getAttribute(k: string): string | null } | undefined;
    expect(focado?.name ?? focado?.getAttribute("name")).toBe(`pacote:${GARCOM}`);
    const htmlUm = renderToStaticMarkup(createElement(createRoutesStub([{ path: "*", Component: () => createElement(CadastroDoProfissional as never, { loaderData: loaderCad, actionData: acao } as never) }])));
    expect(htmlUm).not.toContain("Confira a descrição de cada pacote.");
    expect(htmlUm).toContain('aria-invalid="true"');
    desmontar();

    // Com 2 ou mais pacotes preenchidos: nenhum campo marcado como errado, aviso acima dos pacotes com "Confira a descrição de cada pacote." + foco no aviso.
    api.POST
      .mockResolvedValueOnce(ok({ id: "p1" }))
      .mockResolvedValueOnce(ok({}))
      .mockResolvedValueOnce(recusa(422, "campo_invalido", "descricao_pacote"));
    const formVarios = new URLSearchParams([
      ["passo", "servicos"], ["ir", "avancar"], ["funcoes", GARCOM], ["funcoes", BARTENDER], ["ponto_regiao", "1"],
      ["janelas", "5-18:00-02:00"], ["regioes", "1"],
      [`unidade:${GARCOM}`, "pacote"], [`valor:${GARCOM}`, "500"], [`pacote:${GARCOM}`, "Combo 1"],
      [`unidade:${BARTENDER}`, "pacote"], [`valor:${BARTENDER}`, "600"], [`pacote:${BARTENDER}`, "Combo 2"],
    ]);
    const ctxVarios = new RouterContextProvider();
    ctxVarios.set(contextoDaSessao, { acesso: "token-sintetico", usuarioId: "u1", email: "p@frila.test", visitante: null });
    const acaoDois = await agirNoCadastro({
      request: new Request("https://frilabr.com/app/perfil/cadastro", { method: "POST", headers: { Origin: "https://frilabr.com" }, body: formVarios }),
      context: ctxVarios, params: {}, url: new URL("https://frilabr.com/app/perfil/cadastro"), matches: [],
    } as never);
    const loaderDois = {
      situacao: "pode_criar" as const,
      funcoes: [{ categoria: "Salão", funcoes: [{ id: GARCOM, nome: "Garçom" }, { id: BARTENDER, nome: "Bartender" }] }],
      regioes: [{ id: 1, nome: "Plano Piloto", comCentro: true }],
    };
    const mDois = await montarComFoco(CadastroDoProfissional, loaderDois);
    await mDois.responder(acaoDois);
    const focadoDois = mDois.focados.at(-1);
    expect(focadoDois?.getAttribute("id")).toBe("erro-geral");
    expect(focadoDois?.getAttribute("role")).toBe("alert");
    const htmlDois = renderToStaticMarkup(createElement(createRoutesStub([{ path: "*", Component: () => createElement(CadastroDoProfissional as never, { loaderData: loaderDois, actionData: acaoDois } as never) }])));
    expect(htmlDois).toContain("Confira a descrição de cada pacote.");
    expect(htmlDois).toContain(TEXTO_RECUSADO_PUBLICAR);
    expect(htmlDois).not.toContain('aria-invalid="true"');
    expect(htmlDois.indexOf("Confira a descrição de cada pacote.")).toBeLessThan(htmlDois.indexOf(TEXTO_RECUSADO_PUBLICAR));
    expect(htmlDois.indexOf("Confira a descrição de cada pacote.")).toBeLessThan(htmlDois.indexOf("Garçom"));
  });

  it("publicar escala (/painel/escala): nome do evento (3-100 usa 'publicado', tamanho errado mantém tamanho) e traje/observações/responsável das vagas mantêm valor e focam no campo", async () => {
    const hoje = dataNoDf();
    const baseEscala = {
      casa: CASA, chave: CHAVE, itens: "2", nome: "Evento Pix 6199", data: hoje, intencao: "publicar",
      "vagas.0.funcao_id": GARCOM, "vagas.0.dia": hoje, "vagas.0.inicio": "18:00", "vagas.0.fim": "23:00",
      "vagas.0.valor": "180", "vagas.0.posicoes": "1", "vagas.0.modo": "urgencia", "vagas.0.responsavel_local": "Ana",
      "vagas.0.traje": "Zap 9999", "vagas.0.observacoes": "Pix 11999",
      "vagas.1.funcao_id": GARCOM, "vagas.1.dia": hoje, "vagas.1.inicio": "18:00", "vagas.1.fim": "23:00",
      "vagas.1.valor": "180", "vagas.1.posicoes": "1", "vagas.1.modo": "urgencia", "vagas.1.responsavel_local": "Fale 61999",
      "vagas.1.traje": "Social", "vagas.1.observacoes": "Ok",
    };
    const loaderEscala = { casa: { id: CASA, nome: "Bar", endereco: "Rua 1", regiao: "Plano" }, grupos: [{ categoria: "Salão", funcoes: [{ id: GARCOM, nome: "Garçom" }] }], chave: CHAVE };

    // 1) Nome do evento com tamanho válido (3 a 100) recusado -> frase única de publicado, valor preservado, foco em name="nome".
    api.GET.mockResolvedValueOnce(ok({ id: CASA, nome: "Bar", endereco: "Rua 1", regiao_administrativa: "Plano Piloto", ponto: { latitude: -15.8, longitude: -47.9 }, cnpj: null, tipo: "bar", telefone: "61" }));
    api.POST.mockResolvedValueOnce(recusa(422, "campo_invalido", "evento.nome"));
    const acaoNome = await agirNaEscala(args("/painel/escala", baseEscala));
    if (acaoNome.publicada !== undefined) throw new Error("não devia publicar");
    expect(acaoNome.erros.evento).toEqual({ nome: TEXTO_RECUSADO_PUBLICAR });
    expect(acaoNome.valores.nome).toBe("Evento Pix 6199");

    const mNome = await montarComFoco(PublicarEscala, loaderEscala);
    await mNome.responder(acaoNome);
    expect(mNome.corpo.textContent).toContain(TEXTO_RECUSADO_PUBLICAR);
    const fNome = mNome.focados.at(-1) as unknown as { name?: string; getAttribute(k: string): string | null } | undefined;
    expect(fNome?.name ?? fNome?.getAttribute("name")).toBe("nome");
    desmontar();

    // 2) Nome com tamanho errado (< 3 ou > 100) mantém a frase do tamanho ("de 3 a 100 letras").
    api.GET.mockResolvedValueOnce(ok({ id: CASA, nome: "Bar", endereco: "Rua 1", regiao_administrativa: "Plano Piloto", ponto: { latitude: -15.8, longitude: -47.9 }, cnpj: null, tipo: "bar", telefone: "61" }));
    api.POST.mockResolvedValueOnce(recusa(422, "campo_invalido", "evento.nome"));
    const acaoCurto = await agirNaEscala(args("/painel/escala", { ...baseEscala, nome: "Oi" }));
    if (acaoCurto.publicada !== undefined) throw new Error("não devia publicar");
    expect(acaoCurto.erros.evento).toEqual({ nome: "Dê um nome ao evento, de 3 a 100 letras." });
    expect(acaoCurto.valores.nome).toBe("Oi");

    // 3) Cada vaga da escala: traje, observações e responsável recusados usam frase única de publicado, mantêm valor e focam no campo da vaga certa.
    for (const [detalhe, indice, campo] of [
      ["vagas[0].traje", 0, "traje"],
      ["vagas[0].observacoes", 0, "observacoes"],
      ["vagas[1].responsavel_local", 1, "responsavel_local"],
    ] as const) {
      api.GET.mockResolvedValueOnce(ok({ id: CASA, nome: "Bar", endereco: "Rua 1", regiao_administrativa: "Plano Piloto", ponto: { latitude: -15.8, longitude: -47.9 }, cnpj: null, tipo: "bar", telefone: "61" }));
      api.POST.mockResolvedValueOnce(recusa(422, "campo_invalido", detalhe));
      const acaoItem = await agirNaEscala(args("/painel/escala", baseEscala));
      if (acaoItem.publicada !== undefined) throw new Error("não devia publicar");
      expect(acaoItem.erros.itens[indice]?.[campo]).toBe(TEXTO_RECUSADO_PUBLICAR);
      const esperado = baseEscala[`vagas.${indice}.${campo}`];
      expect(acaoItem.valores.itens[indice]?.[campo]).toBe(esperado);

      const mItem = await montarComFoco(PublicarEscala, loaderEscala);
      await mItem.responder(acaoItem);
      expect(mItem.corpo.textContent).toContain(TEXTO_RECUSADO_PUBLICAR);
      const fItem = mItem.focados.at(-1) as unknown as { name?: string; getAttribute(k: string): string | null } | undefined;
      expect(fItem?.name ?? fItem?.getAttribute("name")).toBe(`vagas.${indice}.${campo}`);
      desmontar();
    }
  });
});

describe("PR 2 (b) D73: prazo_resposta_ate da denúncia", () => {
  it("mostra a data enviada pelo servidor (sem '5 dias úteis' fixo) e recusa qualquer coisa além de AAAA-MM-DD válida", async () => {
    api.POST
      .mockResolvedValueOnce(ok({ ocorrencia_id: "6f1c2a4e-2b7d-4c5e-9a1f-3d2e1c0b9a88", tipo: "denuncia", criada_em: "2026-12-25T10:00:00Z", prazo_resposta_ate: "2026-12-26" }))
      .mockResolvedValueOnce(ok({}));
    const comData = await enviarDenuncia(args("/denunciar", { alvo: CASA, chave: CHAVE, motivo: "assedio", relato: "Relato sintético longo", bloquear: "sim" }));
    const loader = { alvo: CASA, turno: null, chave: CHAVE, soBloquear: false, marcados: { turnos: [], completa: true } };
    const htmlComData = renderToStaticMarkup(createElement(createRoutesStub([{ path: "*", Component: () => createElement(DenunciarACasa as never, { loaderData: loader, actionData: comData } as never) }])));
    expect(htmlComData).toContain("até 26/12/2026.");
    expect(htmlComData).not.toContain("5 dias úteis");

    // Rejeita extras após AAAA-MM-DD e datas impossíveis no calendário; repetir bloqueio valida o campo escondido com a mesma regra.
    for (const prazoInvalido of ["", "2026-12-26T00:00:00Z", "2026-12-26x", "2026-02-30", "2026-13-01"]) {
      api.POST.mockResolvedValueOnce(ok({ ocorrencia_id: "6f1c2a4e-2b7d-4c5e-9a1f-3d2e1c0b9a88", tipo: "denuncia", criada_em: "2026-12-25T10:00:00Z", prazo_resposta_ate: prazoInvalido }));
      const invalida = await enviarDenuncia(args("/denunciar", { alvo: CASA, chave: CHAVE, motivo: "outro", relato: "Relato sintético longo" }));
      const html = renderToStaticMarkup(createElement(createRoutesStub([{ path: "*", Component: () => createElement(DenunciarACasa as never, { loaderData: loader, actionData: invalida } as never) }])));
      expect(html).toContain("A Equipe Frila vai analisar.");
      expect(html).not.toContain("5 dias úteis");
      expect(html).not.toContain("26/12/2026");
    }

    api.POST.mockResolvedValueOnce(ok({}));
    const reenvioValido = await enviarDenuncia(args("/denunciar", { intencao: "bloquear", alvo: CASA, chave: CHAVE, protocolo: "6F1C2A4E", prazo: "2026-12-26" }));
    expect("prazoRespostaAte" in reenvioValido ? reenvioValido.prazoRespostaAte : reenvioValido.data.prazoRespostaAte).toBe("2026-12-26");
    api.POST.mockResolvedValueOnce(ok({}));
    const reenvioAdulterado = await enviarDenuncia(args("/denunciar", { intencao: "bloquear", alvo: CASA, chave: CHAVE, protocolo: "6F1C2A4E", prazo: "2026-02-30" }));
    expect("prazoRespostaAte" in reenvioAdulterado ? reenvioAdulterado.prazoRespostaAte : reenvioAdulterado.data.prazoRespostaAte).toBeNull();
  });
});

describe("PR 2 (c) D76: foco na confirmação ao abrir desbloqueio e link 'Casas bloqueadas' no início", () => {
  it("leva o foco para a confirmação de desbloquear quando ?confirmar= abre", async () => {
    const loaderLista = { estado: "ok" as const, bloqueios: [{ alvoId: CASA, nome: "Bar Alfa" }], confirmar: null };
    const { focados } = await montarComFoco(Bloqueados, { ...loaderLista, confirmar: CASA });
    expect(focados.at(-1)?.getAttribute("aria-labelledby")).toBe("confirmar-desbloqueio");
  });

  it("link 'Casas bloqueadas' aparece no início do profissional", async () => {
    const htmlInicio = renderToStaticMarkup(createElement(createRoutesStub([{
      path: "*",
      Component: () => createElement(Inicio as never, {
        loaderData: {
          webLigada: true, termosPendentes: false, termosVersao: "2026-01-01", aceiteFalhou: false, termosMudaramNaTela: false, sairFalhou: false,
          condicoes: { google: false, apple: false, linkAppStore: null },
          entrou: { email: "p@frila.test", conta: { estado: "ok", perfil: "profissional", nome: "João", termosVersao: "2026-01-01" } },
        },
      } as never),
    }])));
    expect(htmlInicio).toMatch(/<a[^>]*href="\/bloqueados"[^>]*>Casas bloqueadas<\/a>/);
  });
});
