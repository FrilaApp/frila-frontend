/**
 * O envio caiu depois de uma resposta. Com a marca `duvida`, a tela diz o mesmo que diria sem resultado nenhum, mais a
 * caixa de onde conferir. Tela nova com `action` precisa entrar na tabela (ou na lista das de fora, com o motivo).
 * Dados sintéticos.
 */
import { createElement, type ComponentType } from "react";
import { renderToStaticMarkup } from "react-dom/server";
import { createMemoryRouter, RouterProvider } from "react-router";
import { afterEach, describe, expect, it, vi } from "vitest";

import { envioEmDuvida as d } from "../app/textos/envio-em-duvida";
import { profissionalTurno } from "../app/textos/profissional-turno";
import { textos } from "../app/textos/pt-BR";
import { duvidaNaCasa as daCasa } from "../app/textos/envio-em-duvida-casa";
import { profissionalEditar } from "../app/textos/profissional-editar";
import { duvidaNaConta as daConta } from "../app/textos/envio-em-duvida-pessoa";
import { duvidaAoPublicar as aoPublicar } from "../app/textos/envio-em-duvida-publicar";
import { VAZIO } from "../app/servidor/profissional/cadastro";
import { abrir, fecharTela } from "./queda-apoio";

vi.mock("../app/servidor/deste-ambiente", () => ({ apiDoUsuario: () => null }));
vi.mock("cloudflare:workers", () => ({ env: {} }));

type Modulo = { default?: ComponentType<Record<string, unknown>>; action?: unknown; handle?: { respostaSoMensagem?: boolean } };
const rotas = import.meta.glob<Modulo>("../app/rotas/**/*.{ts,tsx}", { eager: true });
function rota(arquivo: string): Modulo {
  const modulo = rotas[`../app/rotas/${arquivo}`];
  if (!modulo) throw new Error(`sem a rota ${arquivo}`);
  return modulo;
}

/** Um envio anterior: os dados de sempre da tela (`dados`) e o que a resposta trouxe (`resposta`). */
type Caso = {
  nome: string;
  resposta: Record<string, unknown>;
  /** A mesma resposta só com os dados, sem resultado. Sem ela, é a tela recém-aberta. */
  limpa?: Record<string, unknown>;
  /** O que o endereço trouxe de um envio anterior (aviso de sucesso), somado ao `loader`. */
  avisos?: Record<string, unknown>;
};
/** `frase`: a de onde conferir. `abre`: o rótulo do link (nenhum no suporte). `perde`: se avisa do que se perde ao sair. */
type Tela = { frase: string; abre?: string; perde?: boolean; loader: Record<string, unknown>; casos: Caso[] };

const casa = { id: "c1", nome: "Bar Sintético", endereco: "Rua 1", regiao: "Plano Piloto", administrador: true };
const valoresDaVaga = { funcao_id: "f1", dia: "2027-01-10", inicio: "18:00", fim: "23:00", valor: "150", posicoes: "1", modo: "urgencia", responsavel_local: "Pessoa Sintética", traje: "", observacoes: "", inclui_refeicao: false, inclui_transporte: false, exige_material_proprio: false };
const valoresDaCasa = { nome: "Bar Sintético", documento: "", tipo: "food_service", endereco: "Rua Sintética, 1", regiao_administrativa: "Plano Piloto", latitude: "-15.794229", longitude: "-47.882166" };
const escala = { nome: "Festa Sintética", data: "2027-01-10", itens: [{ funcao_id: "f1", inicio: "18:00", fim: "23:00", valor: "150", posicoes: "1" }] };
const vaga = { id: "v1", funcao: "Garçom", dia: "domingo", horario: "18:00 às 23:00", valor: "R$ 150,00", soPorChamada: false, rotulo: "publicada", modo: "urgencia", local: "Rua 1", regiao: "Plano Piloto", naoOferecida: false, ocupadas: 0, posicoes: 1, buscaEncerrada: false, estado: "publicada", oculta: false, alertaVagaVazia: false, lista: [], saida: null, republicavelEmUrgencia: 0 };
const turno = { id: "t1", posicaoId: "p1", funcao: "Garçom", vagaDireta: false, profissional: "Pessoa Sintética", periodo: "domingo", valor: "R$ 150,00", estado: "confirmada", chegada: "nao_registrada", podeVerCodigo: true, podeConfirmar: true, atraso: { pode: false, reabre: false, desdeOAceite: false }, buscaEncerrada: false, reaberturaIncerta: false, podeCancelar: true, podeAvaliar: true, respostaDada: null, profissionalId: "pr1", podeIncluirNaEquipe: false };
const termos = { dia: "2027-01-10", inicio: "18:00", fim: "23:00", valor: "150", responsavel_local: "Pessoa Sintética", recado: "", traje: "", inclui_refeicao: false, inclui_transporte: false, exige_material_proprio: false };
const cartao = { id: "pr1", nome: "Pessoa Sintética", servico: "Garçom", preco: "R$ 150,00", disponivel: false, distancia: "2 km", regioes: "Plano Piloto", reputacao: "Sem avaliações", chave: "k1" };
const filtros = { funcao_id: "f1", regiao_id: "", dia: "", inicio: "", fim: "" };
const lista = { estado: "ok", filtros, cartoes: [cartao], proximoCursor: null, termos, errosDosTermos: {} };
const vagaDoProfissional = { id: "v1", funcao: "Garçom", casa: "Bar Sintético", casaId: "c1", periodo: "domingo", valor: "R$ 150,00", local: "Rua 1", regiao: "Plano Piloto", distancia: null, responsavel: "Pessoa Sintética", traje: "", observacoes: "", inclusos: [], modo: "urgencia", posicoes: 1, oculta: false, aceitaCandidatura: true };
const chamada = { id: "ch1", funcao: "Garçom", casa: "Bar Sintético", casaId: "c1", periodo: "domingo", valor: "R$ 150,00", regiao: "Plano Piloto", distancia: null, local: null, recado: null, inclusos: [], estado: "enviada", respondaAte: "18:00", turnoId: null };
const meuTurno = { id: "t1", posicaoId: "p1", funcao: "Garçom", casa: "Bar Sintético", casaId: "c1", periodo: "domingo", fim: "2027-01-10T23:00:00Z", local: "Rua 1", valor: "R$ 150,00", estado: "confirmada", cancelamento: null, aCaminho: false, presenca: false, podeAvisar: true, podeDesistir: true, ponto: null, podeChegar: false, precisaDoCodigo: true, podeChegarDeNovo: false, verificado: false, podeEncerrar: false, encerraDepois: false, saiu: false, podeAvaliar: true, respostaDada: null };

const camposDoServico = { unidade: "diaria", valor: "150", valor_max: "", horas: "8", minimo_horas: "", duracao: "", ate_pessoas: "", pessoas: "", pacote: "" };

const TELAS: Record<string, Tela> = {
  "cadastro.tsx": {
    frase: daConta.cadastro, abre: d.atualizar, perde: true,
    loader: { documentoLigado: false, email: "pessoa@exemplo.invalid", indisponivel: false, termosVersao: "1" },
    casos: [{ nome: "recusa", resposta: { erros: { geral: "Confira os campos.", nome: "Informe o nome." }, valores: { perfil: "", nome: "", nascimento: "" } }, limpa: { erros: {}, valores: { perfil: "", nome: "", nascimento: "" } } }],
  },
  "conta/dados.tsx": {
    frase: daConta.exclusao, abre: d.sair,
    loader: { exportar: null, voltaDaApple: null, sessaoMudou: false, tela: "tela-1", comApple: false },
    casos: [
      { nome: "exclusão recusada", resposta: { falha: "indisponivel" } },
      { nome: "acessos não encerrados, e depois cai o pedido de excluir", resposta: { falhaDispositivos: "indisponivel" } },
      { nome: "volta da Apple no endereço", resposta: { falha: "indisponivel" }, avisos: { sessaoMudou: true } },
    ],
  },
  "conta/documento.tsx": {
    frase: daConta.documento, abre: d.atualizar, perde: true,
    loader: { profissional: true, indisponivel: false },
    casos: [{ nome: "recusa", resposta: { erro: "documento_invalido" } }],
  },
  "conta/suspensa.tsx": {
    frase: daConta.contestacao, abre: d.atualizar, perde: true,
    loader: { estado: "suspensa", motivo: "Motivo sintético", desde: "1 de janeiro", contestacao: null },
    casos: [
      { nome: "enviada", resposta: { resultado: "enviada" } },
      { nome: "recusa", resposta: { resultado: "indisponivel" } },
    ],
  },
  "contratante/busca.tsx": {
    frase: daCasa.busca, abre: d.chamadas, perde: true,
    loader: { casa, grupos: [], regioes: [], vaga: null, avisoDaVaga: null, catalogoIndisponivel: false, paraComparar: null, dataMinima: "2027-01-01", dataMaxima: "2027-03-01" },
    casos: [
      { nome: "busca recusada", resposta: { estado: "erro", filtros, falha: "indisponivel" }, limpa: { estado: "erro", filtros } },
      { nome: "chamada recusada", resposta: { ...lista, cartoes: [{ ...cartao, situacao: { tipo: "falha", motivo: "limite" } }] }, limpa: lista },
      { nome: "vaga aberta sem termos", resposta: { ...lista, cartoes: [{ ...cartao, situacao: { tipo: "vaga_aberta_sem_termos" } }] }, limpa: lista },
      { nome: "termos recusados", resposta: { ...lista, errosDosTermos: { valor: true, recado: true } }, limpa: lista },
      { nome: "aviso da lista", resposta: { ...lista, aviso: "O formulário ficou velho." }, limpa: lista },
    ],
  },
  "contratante/cadastro-casa.tsx": {
    frase: daCasa.cadastro, abre: d.painel, perde: true,
    loader: { perfilProfissional: false, regioes: ["Plano Piloto"] },
    casos: [
      { nome: "recusa com suporte", resposta: { erros: { geral: "Recusado.", documento: "Recusado no campo." }, valores: valoresDaCasa, recusa: "com_suporte" }, limpa: { erros: {}, valores: valoresDaCasa } },
      { nome: "sem confirmação", resposta: { erros: { geral: "Sem confirmação." }, valores: valoresDaCasa, recusa: "sem_confirmacao" }, limpa: { erros: {}, valores: valoresDaCasa } },
    ],
  },
  "contratante/chamadas.tsx": {
    frase: daCasa.chamadas, abre: d.atualizar, perde: true,
    loader: { casa, itens: [], estado: "ok", proximoCursor: null, aviso: null },
    casos: [{ nome: "recusa, com sucesso no endereço", resposta: { falha: "indisponivel" }, avisos: { aviso: "Chamada cancelada." } }],
  },
  "contratante/equipe.tsx": {
    frase: daCasa.equipe, abre: d.atualizar, perde: true,
    loader: { casa, membros: [], estado: "ok", aviso: null },
    casos: [{ nome: "recusa, com sucesso no endereço", resposta: { falha: "indisponivel" }, avisos: { aviso: "Pessoa removida." } }],
  },
  "contratante/membros.tsx": {
    frase: daCasa.convidar, abre: d.atualizar, perde: true,
    loader: { casa, membros: [], estado: "ok", aviso: null },
    casos: [{ nome: "recusa, com sucesso no endereço", resposta: { falha: "email", email: "pessoa@exemplo.invalid", papel: "operador" }, limpa: { falha: undefined, email: "pessoa@exemplo.invalid", papel: "operador" }, avisos: { aviso: "Pessoa removida." } }],
  },
  "contratante/publicar-escala.tsx": {
    frase: aoPublicar.escala, abre: d.painel, perde: true,
    loader: { casa, grupos: [], chave: "k0", paraComparar: null, funcoesIndisponiveis: false, dataMinima: "2027-01-01", dataMaxima: "2027-03-01" },
    casos: [{ nome: "recusa", resposta: { erros: { geral: "Confira os campos.", evento: { nome: "Informe o nome." }, itens: [{ valor: "Valor baixo." }] }, valores: escala, chave: "k1", versao: "1" }, limpa: { valores: escala, chave: "k1", versao: "1" } }],
  },
  "contratante/publicar-vaga.tsx": {
    frase: aoPublicar.vaga, abre: d.painel, perde: true,
    loader: { casa, grupos: [], funcoesIndisponiveis: false, chave: "k0", paraComparar: null, dataMinima: "2027-01-01", dataMaxima: "2027-03-01" },
    casos: [{ nome: "recusa", resposta: { erros: { geral: "Confira os campos.", valor: "Valor baixo." }, valores: valoresDaVaga, chave: "k1" }, limpa: { erros: {}, valores: valoresDaVaga, chave: "k1" } }],
  },
  "contratante/turno/detalhe.tsx": {
    frase: daCasa.turno, abre: d.turnos, perde: true,
    loader: { estado: "ok", casaId: "c1", turno },
    casos: [
      { nome: "confirmação recusada", resposta: { resultado: "indisponivel" } },
      { nome: "cancelamento recusado no campo", resposta: { cancelamento: "motivo_recusado", motivo: "Motivo escrito" }, limpa: { motivo: "Motivo escrito" } },
      { nome: "avaliação registrada", resposta: { avaliacao: "registrada" } },
      { nome: "cancelado", resposta: { cancelamento: "cancelado" } },
      { nome: "presença já confirmada", resposta: { cancelamento: "presenca_confirmada" } },
    ],
  },
  "contratante/vaga.tsx": {
    frase: daCasa.vaga, abre: d.painel, perde: true,
    loader: { estado: "ok", casaId: "c1", vaga, porChamada: null, candidatos: null, candidatosIndisponiveis: false, escolhido: false, turnoEscolhido: null, cancelada: false, podeCancelar: true, podeParar: true, chaves: { repetir: "r0", restantes: "s0", publicar: "p0" }, dataMinima: "2027-01-01", dataMaxima: "2027-03-01" },
    casos: [
      { nome: "cancelamento recusado", resposta: { erro: "Não dá para cancelar.", onde: "cancelar", motivo: "Motivo escrito" }, limpa: { motivo: "Motivo escrito" }, avisos: { escolhido: true, cancelada: true } },
      { nome: "escolher recusado", resposta: { erro: "Esse lugar já foi ocupado.", onde: "escolher" }, limpa: { onde: "escolher" } },
      { nome: "parar recusado", resposta: { erro: "Não dá para parar.", onde: "parar" }, limpa: { onde: "parar" } },
      { nome: "repetir recusado", resposta: { erro: "Data passada.", onde: "repetir", chave: "r1" }, limpa: { chave: "r1", onde: "repetir" } },
    ],
  },
  "convite.tsx": {
    frase: daCasa.convite, abre: d.painel, perde: true,
    loader: { entrou: true },
    casos: [{ nome: "recusa", resposta: { falha: "indisponivel" } }],
  },
  "definir-senha.tsx": {
    frase: daConta.senha, abre: d.sair,
    loader: { origem: "alteracao" },
    casos: [{ nome: "recusa", resposta: { erro: "senhas_diferentes", origem: "alteracao" }, limpa: { origem: "alteracao" } }],
  },
  "profissional/cadastro.tsx": {
    frase: daConta.cadastroDoProfissional, abre: d.atualizar, perde: true,
    loader: { situacao: "pode_criar", funcoes: [{ categoria: "Salão", funcoes: [{ id: "f1", nome: "Garçom" }] }], regioes: [{ id: 3, nome: "Taguatinga", comCentro: true }] },
    casos: [
      { nome: "horário recusado", resposta: { passo: "horarios", erro: "Horários iguais.", valores: { ...VAZIO, funcoes: ["f1"] } }, limpa: { passo: "horarios", erro: null, valores: { ...VAZIO, funcoes: ["f1"] } } },
      { nome: "pacote recusado", resposta: { passo: "servicos", erro: "Pacote recusado.", campo: "pacote", valores: { ...VAZIO, funcoes: ["f1"] } }, limpa: { passo: "servicos", erro: null, valores: { ...VAZIO, funcoes: ["f1"] } } },
    ],
  },
  "profissional/foto-de-perfil.tsx": {
    frase: daConta.foto, abre: d.atualizar, perde: true,
    loader: { estado: "ok", ligado: true, podeEnviar: true, midia: null, publicada: false, foto: null, aviso: null },
    casos: [
      { nome: "envio recusado", resposta: { de: "enviar", falha: "grande" }, avisos: { aviso: "Foto enviada." } },
      { nome: "remoção recusada", resposta: { de: "remover", falha: "indisponivel" } },
    ],
  },
  "profissional/perfil.tsx": {
    frase: daConta.perfil, abre: d.atualizar, perde: true,
    loader: { estado: "ok", perfil: { funcoes: ["Garçom"], regioes: null, total: 0, positivas: 0, apresentacao: "", ondeTrabalhei: "" }, mostrarFoto: false, linkDaAppStore: null },
    casos: [
      // O "salvo" vem do endereço, pelo loader: não há resposta de sucesso guardada.
      { nome: "salvo", resposta: {}, limpa: undefined, avisos: { salvo: true } },
      { nome: "recusa", resposta: { resultado: "indisponivel", campo: "apresentacao", valores: { apresentacao: "Texto", ondeTrabalhei: "" } }, limpa: { valores: { apresentacao: "Texto", ondeTrabalhei: "" } } },
    ],
  },
  "profissional/regioes.tsx": {
    frase: profissionalEditar.duvida, abre: d.atualizar, perde: true,
    loader: { estado: "ok", salvo: false, indisponiveis: [], catalogo: [{ id: 3, nome: "Taguatinga" }], salvas: { todoDF: false, ids: [3] }, lido: "m" },
    casos: [
      { nome: "recusa", resposta: { falha: "indisponivel", lido: "m", marcado: { todoDF: false, ids: [3] } }, limpa: { lido: "m", marcado: { todoDF: false, ids: [3] } } },
      { nome: "salvas", resposta: {}, limpa: undefined, avisos: { salvo: true } },
    ],
  },
  "profissional/servicos.tsx": {
    frase: profissionalEditar.duvida, abre: d.atualizar, perde: true,
    loader: { estado: "ok", salvo: null, impedimento: null, total: 1, funcoes: [{ id: "f1", nome: "Garçom", lido: "m", campos: camposDoServico, resumo: "R$ 150,00 · Diária", faixa: null }] },
    casos: [
      { nome: "campo recusado", resposta: { falha: "campo", campo: "valor", funcaoId: "f1", intencao: "salvar", campos: camposDoServico, lido: "m" }, limpa: { funcaoId: "f1", intencao: "salvar", campos: camposDoServico, lido: "m" } },
      { nome: "salvo", resposta: {}, limpa: undefined, avisos: { salvo: "salvar" } },
    ],
  },
  "profissional/horarios.tsx": {
    frase: profissionalEditar.duvida, abre: d.atualizar, perde: true,
    loader: { estado: "ok", salvo: false, ficar: false, impedido: false, janelas: ["1-08:00-12:00"], lido: "m" },
    casos: [
      { nome: "recusa", resposta: { falha: "indisponivel", janelas: ["1-08:00-12:00"], lido: "m" }, limpa: { janelas: ["1-08:00-12:00"], lido: "m" } },
      { nome: "salvos", resposta: {}, limpa: undefined, avisos: { salvo: true } },
    ],
  },
  "profissional/ponto.tsx": {
    frase: profissionalEditar.duvida, abre: d.atualizar, perde: true,
    loader: { estado: "ok", salvo: false, ficar: false, atual: "Centro da Região: Gama", lido: "m", regioes: [{ id: 2, nome: "Gama" }] },
    casos: [
      { nome: "recusa", resposta: { falha: "indisponivel", regiao: "2", lido: "m" }, limpa: { regiao: "2", lido: "m" } },
      { nome: "salvo", resposta: {}, limpa: undefined, avisos: { salvo: true } },
    ],
  },
  "profissional/por-que-recebo-vagas.tsx": {
    frase: daConta.porQueRecebo, abre: d.atualizar, perde: true,
    loader: { estado: "ok", aviso: null, criterios: { funcoes: [], horarios: [], distancia: "10 km", equipes: [], frequencia: "A cada 10 minutos", contestacao: null } },
    casos: [
      { nome: "pedido recusado", resposta: { resultado: "indisponivel" }, avisos: { aviso: "Você saiu da equipe." } },
      { nome: "saída recusada", resposta: { falhaAoSair: "indisponivel" } },
    ],
  },
  "profissional/preferencias.tsx": {
    frase: daConta.preferencias, abre: d.atualizar, perde: true,
    loader: { estado: "ok", preferencias: { aceitaChamadas: true, deQuemJaTrabalhou: false, antecedencia: null, semAparelho: false, semServicoComPreco: false, semRegiao: false } },
    casos: [
      { nome: "salvas", resposta: {}, avisos: { salvas: true } },
      { nome: "recusa", resposta: { erro: "indisponivel" } },
    ],
  },
  "profissional/vaga.tsx": {
    frase: daConta.vaga, abre: d.atualizar, perde: true,
    loader: { estado: "ok", vaga: vagaDoProfissional, candidatura: null, turnoId: null, turnoCanceladoId: null },
    casos: [
      { nome: "candidatura recusada", resposta: { resultado: "indisponivel" } },
      { nome: "retirada", resposta: { resultado: "retirada" } },
    ],
  },
  "profissional/chamada.tsx": {
    frase: daConta.chamada, abre: d.atualizar, perde: true,
    loader: { estado: "ok", chamada },
    casos: [
      { nome: "resposta recusada", resposta: { resultado: "indisponivel" } },
      { nome: "aceita", resposta: { resultado: "aceita" } },
    ],
  },
  "profissional/turno.tsx": {
    frase: daConta.turno, abre: d.atualizar, perde: true,
    loader: { estado: "ok", turno: meuTurno },
    casos: [
      { nome: "presença recusada", resposta: { presenca: "indisponivel" } },
      { nome: "código errado no campo", resposta: { presenca: "codigo_invalido" } },
      { nome: "avaliação registrada", resposta: { avaliacao: "registrada" } },
      { nome: "desistência recusada no campo", resposta: { resultado: "motivo_recusado", motivo: "Motivo escrito" }, limpa: { motivo: "Motivo escrito" } },
    ],
  },
  "suporte.tsx": {
    frase: daConta.suporte,
    loader: { estado: "ok", turno: { id: "t1", funcao: "Garçom", outraParte: "Bar Sintético", horario: "domingo", local: "Rua 1" }, casa: null, chave: "k0" },
    casos: [{ nome: "limite", resposta: { resultado: "indisponivel", chave: "k1" }, limpa: { chave: "k1" } }],
  },
};

/** Telas com `action` que não mostram a caixa, e por quê. Tela nova não entra aqui sem um motivo destes. */
const SEM_CAIXA = {
  "não grava nada na tela (só leva a outro endereço)": ["aceitar-termos.ts", "conta/aparencia.tsx", "conta/meus-dados.ts", "conta/relatorio-arquivo.ts", "entrar-google-retorno.ts", "sair.ts"],
  "entrada: e-mail, senha e código, sem registro da pessoa a conferir": ["entrar.tsx", "criar-conta.tsx", "recuperar-senha.tsx"],
  "rota sem tela, chamada pela tela de avisos, que mostra a dúvida dela": ["avisos-registro.ts"],
  "área restrita, com dúvida própria, testada em area.test.ts": ["outras.tsx"],
  "denúncia e bloqueios: a dúvida delas é outra, testada em duvida-no-bloqueio.test.ts": ["contratante/moderacao/bloqueados.tsx", "contratante/moderacao/denunciar.tsx", "profissional/bloqueados.tsx", "profissional/denunciar.tsx"],
  "página sem conta, sem registro a conferir: repete com a mesma chave, testada em denuncia-sem-conta.test.ts": ["denunciar-imagem-intima.tsx"],
};
/** Na queda, a resposta anterior não volta (`handle.respostaSoMensagem`), e a caixa aparece mesmo assim. */
const SO_MENSAGEM = ["profissional/chamada.tsx", "profissional/turno.tsx", "profissional/vaga.tsx"];

/** Os textos visíveis da tela, um por pedaço. */
function textosDaTela({ loader }: Tela, arquivo: string, actionData: unknown, avisos: Record<string, unknown> = {}) {
  const Componente = rota(arquivo).default;
  if (!Componente) throw new Error(`sem a tela ${arquivo}`);
  const elemento = createElement(Componente, { loaderData: { ...loader, ...avisos }, actionData });
  const roteador = createMemoryRouter([{ path: "*", element: elemento }], { initialEntries: ["/tela?casa=c1"] });
  const html = renderToStaticMarkup(createElement(RouterProvider, { router: roteador }));
  roteador.dispose();
  return { html, textos: html.split(/<[^>]*>/).filter((pedaco) => pedaco !== "") };
}

it("toda tela com `action` está na tabela ou na lista das de fora", () => {
  const comAcao = Object.entries(rotas).filter(([, modulo]) => modulo.action).map(([arquivo]) => arquivo.replace("../app/rotas/", ""));
  const previstas = [...Object.keys(TELAS), ...Object.values(SEM_CAIXA).flat()];
  expect(comAcao.sort()).toEqual(previstas.sort());
  for (const arquivo of SO_MENSAGEM) expect(rota(arquivo).handle?.respostaSoMensagem, arquivo).toBe(true);
});

describe.each(Object.entries(TELAS))("%s em dúvida", (arquivo, tela) => {
  it.each(tela.casos)("$nome: não afirma resultado, só diz onde conferir", ({ resposta, limpa, avisos }) => {
    const semResultado = textosDaTela(tela, arquivo, limpa);
    // O caso só prova algo se, sem a marca, a tela mostrar o resultado.
    expect(textosDaTela(tela, arquivo, resposta, avisos).textos).not.toEqual(semResultado.textos);

    const emDuvida = textosDaTela(tela, arquivo, { ...resposta, duvida: true }, avisos);
    const resto = [...emDuvida.textos];
    const daCaixa = [d.titulo, tela.frase, ...(tela.abre ? [tela.abre] : []), ...(tela.perde ? [d.perde] : [])];
    for (const pedaco of daCaixa) {
      const posicao = resto.indexOf(pedaco);
      expect(posicao, `falta na caixa: ${pedaco}`).toBeGreaterThanOrEqual(0);
      resto.splice(posicao, 1);
    }
    expect(resto).toEqual(semResultado.textos);
    expect(emDuvida.html).not.toContain('aria-invalid="true"');
  });
});

/** O link que relê, na tela que está no endereço dado. */
function linkDeConferir(arquivo: string, endereco: string, loader?: Record<string, unknown>) {
  const tela = TELAS[arquivo];
  const Componente = rota(arquivo).default;
  if (!tela || !Componente) throw new Error(`sem a tela ${arquivo}`);
  const elemento = createElement(Componente, { loaderData: { ...tela.loader, ...loader }, actionData: { ...tela.casos[0]?.resposta, duvida: true } });
  const roteador = createMemoryRouter([{ path: "*", element: elemento }], { initialEntries: [endereco] });
  const html = renderToStaticMarkup(createElement(RouterProvider, { router: roteador }));
  roteador.dispose();
  const href = new RegExp(`<a [^>]*href="([^"]*)"[^>]*>${tela.abre}</a>`).exec(html)?.[1];
  return href?.replaceAll("&amp;", "&");
}

// Na segunda página, voltar à primeira esconderia justamente o item em dúvida.
it.each([
  ["contratante/chamadas.tsx", "/casa/chamadas?casa=c1&cursor=abc%3D&cancelada=1&publicada=1", "/casa/chamadas?casa=c1&cursor=abc%3D"],
  ["contratante/equipe.tsx", "/casa/equipe?casa=c1&incluido=1&removido=1", "/casa/equipe?casa=c1"],
  ["contratante/membros.tsx", "/casa/membros?casa=c1&removido=1&transferido=1", "/casa/membros?casa=c1"],
  ["profissional/foto-de-perfil.tsx", "/perfil/foto?feito=enviada", "/perfil/foto"],
  ["profissional/por-que-recebo-vagas.tsx", "/por-que-recebo-vagas?saiu=ja", "/por-que-recebo-vagas"],
  ["profissional/perfil.tsx", "/perfil?origem=aviso", "/perfil?origem=aviso"],
  ["profissional/regioes.tsx", "/perfil/regioes?salvo=1", "/perfil/regioes"],
  ["profissional/horarios.tsx", "/perfil/horarios?salvo=1", "/perfil/horarios"],
  ["profissional/ponto.tsx", "/perfil/ponto?ficar=1", "/perfil/ponto"],
  ["profissional/servicos.tsx", "/perfil/servicos?salvo=salvar&funcao=f1", "/perfil/servicos"],
  ["profissional/regioes.tsx", "/perfil/regioes?ficar=1", "/perfil/regioes"],
])("%s: atualizar mantém a página e os filtros, e tira só os avisos antigos", (arquivo, endereco, esperado) => {
  expect(linkDeConferir(arquivo, endereco)).toBe(esperado);
});

it("o link para outra lista leva só a casa", () => {
  expect(linkDeConferir("contratante/vaga.tsx", "/painel/vagas/v1?casa=c1&inicio=x&escolhido=1")).toBe("/painel?casa=c1");
});

// Na queda do navegador, estas três não repetem a resposta anterior, e ainda assim têm de dizer onde conferir.
describe.each([
  { arquivo: "profissional/turno.tsx", loader: { estado: "ok", turno: { ...meuTurno, podeAvaliar: false } } as Record<string, unknown>, frase: daConta.turno, campos: { intencao: "a_caminho" } as Record<string, string>, resposta: { resultado: "a_caminho" }, resultado: profissionalTurno.resultado.a_caminho },
  { arquivo: "profissional/vaga.tsx", loader: { estado: "ok", vaga: vagaDoProfissional, candidatura: null, turnoId: null, turnoCanceladoId: null }, frase: daConta.vaga, campos: { intencao: "candidatar" }, resposta: { resultado: "retirada" }, resultado: textos.profissional.vaga.resultado.retirada },
  { arquivo: "profissional/chamada.tsx", loader: { estado: "ok", chamada }, frase: daConta.chamada, campos: { resposta: "aceitar" }, resposta: { resultado: "aceita" }, resultado: textos.profissional.chamadas.resultado.aceita },
])("$arquivo: o envio sem resposta mostra a caixa, e não só a faixa", ({ arquivo, loader, frase, campos, resposta, resultado }) => {
  const caixa = [d.titulo, frase, d.atualizar, d.perde];
  const enviado = campos as Record<string, string>;
  afterEach(fecharTela);

  it("no primeiro envio", async () => {
    const tela = await abrir(rota(arquivo) as Required<Modulo>, loader);
    await tela.mandar(enviado);
    for (const pedaco of caixa) expect(tela.texto()).toContain(pedaco);
  });

  it("depois de uma resposta, e sem repetir o resultado dela", async () => {
    const tela = await abrir(rota(arquivo) as Required<Modulo>, loader, [resposta]);
    await tela.mandar(enviado);
    expect(tela.texto()).toContain(resultado);
    await tela.mandar(enviado);
    for (const pedaco of caixa) expect(tela.texto()).toContain(pedaco);
    expect(tela.texto()).not.toContain(resultado);
  });
});
