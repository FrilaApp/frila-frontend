/**
 * Depois de um envio que deu certo, o aviso de sucesso vem do endereço, e não de uma resposta guardada. Se o envio
 * seguinte cai, o aviso antigo sai e a dúvida abre. As telas de verdade, com o middleware de verdade; dados sintéticos.
 */
import { redirect } from "react-router";
import { afterEach, describe, expect, it, vi } from "vitest";

import * as chamadas from "../app/rotas/contratante/chamadas";
import * as equipe from "../app/rotas/contratante/equipe";
import * as membros from "../app/rotas/contratante/membros";
import * as vaga from "../app/rotas/contratante/vaga";
import * as foto from "../app/rotas/profissional/foto-de-perfil";
import * as horarios from "../app/rotas/profissional/horarios";
import * as perfil from "../app/rotas/profissional/perfil";
import * as ponto from "../app/rotas/profissional/ponto";
import * as porQueRecebo from "../app/rotas/profissional/por-que-recebo-vagas";
import * as preferencias from "../app/rotas/profissional/preferencias";
import * as regioes from "../app/rotas/profissional/regioes";
import * as servicos from "../app/rotas/profissional/servicos";
import { envioEmDuvida } from "../app/textos/envio-em-duvida";
import { duvidaNaCasa as daCasa } from "../app/textos/envio-em-duvida-casa";
import { duvidaNaConta as daConta } from "../app/textos/envio-em-duvida-pessoa";
import { contratanteMembros } from "../app/textos/contratante-membros";
import { profissionalEditar } from "../app/textos/profissional-editar";
import { profissionalPreferencias } from "../app/textos/profissional-preferencias";
import { textos } from "../app/textos/pt-BR";
import { abrir, fecharTela, type Rota } from "./queda-apoio";

vi.mock("../app/servidor/deste-ambiente", () => ({ apiDoUsuario: () => null, pararDeProcurarLigado: () => false }));
vi.mock("cloudflare:workers", () => ({ env: {} }));

afterEach(fecharTela);

const AVISO = "Aviso sintético de que deu certo.";
const casa = { id: "c1", nome: "Bar Sintético", endereco: "Rua 1", regiao: "Plano Piloto", administrador: true };
const daVaga = { id: "v1", funcao: "Garçom", dia: "domingo", horario: "18:00 às 23:00", valor: "R$ 150,00", soPorChamada: false, rotulo: "publicada", modo: "urgencia", local: "Rua 1", regiao: "Plano Piloto", naoOferecida: false, ocupadas: 0, posicoes: 1, buscaEncerrada: false, estado: "publicada", oculta: false, alertaVagaVazia: false, lista: [], saida: null, republicavelEmUrgencia: 0 };
const loaderDaVaga = { estado: "ok", casaId: "c1", vaga: daVaga, porChamada: null, candidatos: null, candidatosIndisponiveis: false, escolhido: false, turnoEscolhido: null, cancelada: false, podeCancelar: true, podeParar: false, chaves: { repetir: "r0", restantes: "s0", publicar: "p0" }, dataMinima: "2027-01-01", dataMaxima: "2027-03-01" };
const criterios = { funcoes: [], horarios: [], distancia: "10 km", equipes: [], frequencia: "A cada 10 minutos", contestacao: null };

/** Toda tela que lê do endereço um aviso de sucesso e também envia: o que o `loader` entrega, o aviso na tela e a frase. */
const TELAS: [string, Rota, object, string, string][] = [
  ["contratante/chamadas.tsx", chamadas, { casa, itens: [], estado: "ok", proximoCursor: null, aviso: AVISO }, AVISO, daCasa.chamadas],
  ["contratante/equipe.tsx", equipe, { casa, membros: [], estado: "ok", aviso: AVISO }, AVISO, daCasa.equipe],
  ["contratante/membros.tsx", membros, { casa, membros: [], estado: "ok", aviso: AVISO }, AVISO, daCasa.membros],
  ["contratante/vaga.tsx", vaga, { ...loaderDaVaga, cancelada: true }, textos.contratante.acoes.cancelada, daCasa.vaga],
  ["contratante/vaga.tsx", vaga, { ...loaderDaVaga, escolhido: true }, textos.contratante.vaga.escolhido, daCasa.vaga],
  ["profissional/foto-de-perfil.tsx", foto, { estado: "ok", ligado: true, podeEnviar: true, midia: null, publicada: false, foto: null, aviso: AVISO }, AVISO, daConta.foto],
  ["profissional/perfil.tsx", perfil, { estado: "ok", salvo: true, perfil: { funcoes: ["Garçom"], regioes: null, total: 0, positivas: 0, apresentacao: "", ondeTrabalhei: "" }, mostrarFoto: false, linkDaAppStore: null }, textos.profissional.perfil.resultado.salvo, daConta.perfil],
  ["profissional/preferencias.tsx", preferencias, { estado: "ok", velha: false, salvas: true, preferencias: { aceitaChamadas: false, deQuemJaTrabalhou: true, antecedencia: 6, pausadoAte: null, semAparelho: false, semServicoComPreco: false, semRegiao: false } }, profissionalPreferencias.salvas, daConta.preferencias],
  ["profissional/regioes.tsx", regioes, { estado: "ok", salvo: true, indisponiveis: [], catalogo: [], salvas: { todoDF: true, ids: [] }, lido: "m" }, profissionalEditar.regioes.salvas, profissionalEditar.duvida],
  ["profissional/servicos.tsx", servicos, { estado: "ok", salvo: "salvar", impedimento: null, total: 0, funcoes: [] }, profissionalEditar.servicos.salvo, profissionalEditar.duvida],
  ["profissional/horarios.tsx", horarios, { estado: "ok", salvo: true, ficar: false, impedido: false, janelas: [], lido: "m" }, profissionalEditar.horarios.salvos, profissionalEditar.duvida],
  ["profissional/ponto.tsx", ponto, { estado: "ok", salvo: true, ficar: false, atual: "Centro da Região: Gama", lido: "m", regioes: [] }, profissionalEditar.ponto.salvo, profissionalEditar.duvida],
  ["profissional/por-que-recebo-vagas.tsx", porQueRecebo, { estado: "ok", aviso: AVISO, criterios }, AVISO, daConta.porQueRecebo],
];

describe.each(TELAS)("%s", (_arquivo, rota, loaderData, aviso, frase) => {
  it("deu certo e o envio seguinte cai: o aviso antigo sai e a dúvida abre", async () => {
    const tela = await abrir(rota, loaderData, [redirect("/")]);
    await tela.mandar({ intencao: "remover" });
    expect(tela.texto()).toContain(aviso);
    await tela.mandar({ intencao: "remover" });
    expect(tela.texto()).toContain(textos.pwa.semInternet.rede_caiu);
    expect(tela.texto()).toContain(envioEmDuvida.titulo);
    expect(tela.texto()).toContain(frase);
    expect(tela.texto()).not.toContain(aviso);
  });
});

// Tela nova que volta com aviso de sucesso no endereço precisa entrar na tabela de cima.
it("toda tela que volta com aviso no endereço está na tabela", () => {
  const fontes = import.meta.glob<string>("../app/rotas/**/*.tsx", { query: "?raw", import: "default", eager: true });
  const comAviso = Object.entries(fontes)
    .filter(([, fonte]) => /redirect\([`"][^\n]*(=1\b|\}=1|saiu=|feito=|salvo=)/.test(fonte))
    .map(([arquivo]) => arquivo.replace("../app/rotas/", ""));
  // Publicar vaga volta ao painel, que não envia nada.
  expect(comAviso.sort()).toEqual([...new Set(TELAS.map(([arquivo]) => arquivo)), "contratante/publicar-vaga.tsx"].sort());
});

describe("o convite que já estava na tela", () => {
  const loaderData = { casa, membros: [], estado: "ok", aviso: null };
  const convite = { link: "https://frilabr.com/app/convite#sintetico", ate: "02/01, 18:00", email: "pessoa@exemplo.invalid", papel: "operador" };
  const anterior = daCasa.conviteAnterior.replace("{quando}", convite.ate);
  const pronto = contratanteMembros.pronto.replace("{quando}", convite.ate);
  const semResposta = { falha: "indisponivel", email: convite.email, papel: convite.papel, duvida: true };

  it.each([
    ["a rede cai", null],
    ["o servidor não responde", semResposta],
  ])("convidar de novo e %s: ele fica, dito anterior, e a frase manda conferir antes", async (_caso, resposta) => {
    const tela = await abrir(membros, loaderData, [convite, resposta]);
    await tela.mandar({ intencao: "convidar" });
    expect(tela.texto()).toContain(pronto);
    await tela.mandar({ intencao: "convidar" });
    expect(tela.texto()).toContain(daCasa.convidar);
    expect(tela.texto()).toContain(anterior);
    expect(tela.texto()).not.toContain(pronto);
    expect(tela.texto()).not.toContain(contratanteMembros.erros.indisponivel);
  });

  it("cai uma remoção: a frase é a das pessoas, e o convite segue como anterior", async () => {
    const tela = await abrir(membros, loaderData, [convite]);
    await tela.mandar({ intencao: "convidar" });
    await tela.mandar({ intencao: "remover" });
    expect(tela.texto()).toContain(daCasa.membros);
    expect(tela.texto()).toContain(anterior);
  });

  it("o convite seguinte que dá certo volta a ser o convite pronto", async () => {
    const tela = await abrir(membros, loaderData, [convite, null, { ...convite, ate: "03/01, 18:00" }]);
    for (let envio = 0; envio < 3; envio++) await tela.mandar({ intencao: "convidar" });
    expect(tela.texto()).toContain(contratanteMembros.pronto.replace("{quando}", "03/01, 18:00"));
    expect(tela.texto()).not.toContain(anterior);
  });
});
