/**
 * A conexão cai antes de a tela desenhar o envio: o que ela diz e marca é sobre o envio que caiu, e não sobre o
 * anterior nem sobre nenhum. Telas de verdade, com o middleware de verdade; dados sintéticos.
 */
import { afterEach, describe, expect, it, vi } from "vitest";

import * as busca from "../app/rotas/contratante/busca";
import * as membros from "../app/rotas/contratante/membros";
import * as bloqueadosDaCasa from "../app/rotas/contratante/moderacao/bloqueados";
import * as casasBloqueadas from "../app/rotas/profissional/bloqueados";
import { duvidaNaCasa } from "../app/textos/envio-em-duvida-casa";
import { duvidaNaDenuncia } from "../app/textos/envio-em-duvida-denuncia";
import { textos } from "../app/textos/pt-BR";
import { FormDoDom } from "./dom-minimo";
import { abrir, fecharTela } from "./queda-apoio";

vi.mock("../app/servidor/deste-ambiente", () => ({ apiDoUsuario: () => null }));
vi.mock("cloudflare:workers", () => ({ env: {} }));

const A = "11111111-1111-4111-8111-111111111111";
const B = "22222222-2222-4222-8222-222222222222";
const naHora = { naHora: true };
const casa = { id: "c0ffee00-1111-4222-8333-444455556666", nome: "Bar Sintético", administrador: true };

afterEach(fecharTela);

it("membros: o convite que cai fala do convite, e não da lista", async () => {
  const tela = await abrir(membros, { casa, membros: [], estado: "ok", aviso: null });
  await tela.mandar({ intencao: "convidar", email: "pessoa@example.invalid", papel: "operador" }, naHora);
  expect(tela.texto()).toContain(duvidaNaCasa.convidar);
  expect(tela.texto()).not.toContain(duvidaNaCasa.membros);
});

it("casas bloqueadas: bloquear de novo que cai depois de um desbloqueio fala de bloquear", async () => {
  const loaderData = { estado: "ok", bloqueios: [{ alvoId: B, nome: "Bar B" }], confirmar: null };
  const tela = await abrir(casasBloqueadas, loaderData, [{ acao: "desbloquear", envio: "sucesso", alvoId: A, nome: "Bar A", marcados: { turnos: [], completa: true } }]);
  await tela.mandar({ intencao: "confirmar_desbloqueio", alvo: A });
  await tela.mandar({ intencao: "bloquear_de_novo", alvo: A }, naHora);
  expect(tela.texto()).toContain(duvidaNaDenuncia.listaDepoisDeBloquear);
  expect(tela.texto()).not.toContain(duvidaNaDenuncia.listaDepoisDeDesbloquear);
});

describe.each([
  ["casas bloqueadas", casasBloqueadas, { confirmar: null }, { intencao: "confirmar_desbloqueio" } as Record<string, string>],
  ["pessoas bloqueadas pela casa", bloqueadosDaCasa, {}, {} as Record<string, string>],
])("%s: a linha marcada", (_nome, modulo, extra, campos) => {
  it("é a do envio que caiu, e não a do anterior", async () => {
    const loaderData = { estado: "ok", bloqueios: [{ alvoId: A, nome: "Nome A" }, { alvoId: B, nome: "Nome B" }], ...extra };
    const tela = await abrir(modulo, loaderData);
    const marcadas = () => tela.linhas().filter((linha) => linha.includes(duvidaNaDenuncia.naoConfirmado));
    await tela.mandar({ ...campos, alvo: A });
    expect(marcadas()).toEqual([expect.stringContaining("Nome A")]);
    await tela.mandar({ ...campos, alvo: B }, naHora);
    expect(marcadas()).toEqual([expect.stringContaining("Nome B")]);
  });
});

it("busca: a chamada que cai marca o cartão dela, e não o da chamada anterior", async () => {
  const cartao = (id: string, nome: string, extra: object = {}) => ({ id, nome, servico: "Garçom", preco: "R$ 30,00 por hora", regioes: "Atende todo o DF", distancia: "Até 5 km da casa", reputacao: "Sem avaliações ainda", disponivel: false, chave: `chave-${id}`, ...extra });
  const cartoes = [cartao(A, "Ana S."), cartao(B, "Bia S.")];
  const termos = { dia: "2027-01-12", inicio: "18:00", fim: "23:00", valor: "100", responsavel_local: "Gerente Sintético", total: "sim", recado: "" };
  const lista = {
    estado: "ok", filtros: { funcao_id: "f1", regiao_id: "", dia: "", inicio: "", fim: "" }, proximoCursor: null, errosDosTermos: {},
    cartoes: [cartao(A, "Ana S.", { situacao: { tipo: "falha", motivo: "limite" } }), cartao(B, "Bia S.")],
    termos: { ...termos, total: false, inclui_refeicao: false, inclui_transporte: false, exige_material_proprio: false },
  };
  const tela = await abrir(busca, { casa, grupos: [], regioes: [], vaga: null, avisoDaVaga: null, catalogoIndisponivel: false, paraComparar: null, dataMinima: "2027-01-01", dataMaxima: "2027-03-01" }, [lista]);
  vi.stubGlobal("FormData", FormDoDom);
  const chamar = (quem: string) => ({ casa: casa.id, funcao_id: "f1", intencao: `chamar:${quem}`, cartoes: JSON.stringify(cartoes), ...termos });
  await tela.mandar(chamar(A));
  await tela.mandar(chamar(B), naHora);
  expect(tela.texto()).toContain(textos.pwa.semInternet.rede_caiu);
  const semResposta = (nome: string) => duvidaNaCasa.chamadaSemResposta.replace("{nome}", nome);
  expect(tela.texto()).toContain(semResposta("Bia S."));
  expect(tela.texto()).not.toContain(semResposta("Ana S."));
});
