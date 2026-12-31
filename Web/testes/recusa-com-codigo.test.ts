/**
 * Recusa que chegou com código é recusa: a tela diz o que aconteceu, e não "não deu para confirmar". Três cenas: a casa
 * confirma a presença enquanto o profissional digita o código; a denúncia de um alvo que saiu do ar; e a foto cujo envio
 * do arquivo é recusado. Dados sintéticos.
 */
import { createElement, type ComponentType } from "react";
import { renderToStaticMarkup } from "react-dom/server";
import { createMemoryRouter, RouterProvider } from "react-router";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";

import * as denunciarProfissional from "../app/rotas/contratante/moderacao/denunciar";
import * as denunciarCasa from "../app/rotas/profissional/denunciar";
import Foto from "../app/rotas/profissional/foto-de-perfil";
import Turno, { action as agirNoTurno } from "../app/rotas/profissional/turno";
import { envioEmDuvida } from "../app/textos/envio-em-duvida";
import { profissionalTurno } from "../app/textos/profissional-turno";
import { profissionalFoto } from "../app/textos/profissional-foto";
import { contratanteModeracao } from "../app/textos/contratante-moderacao";
import { textos } from "../app/textos/pt-BR";
import { argumentos, ok, recusa } from "./contratante-apoio";
import { abrir, fecharTela } from "./queda-apoio";

const api = vi.hoisted(() => ({ GET: vi.fn(), POST: vi.fn() }));
vi.mock("../app/servidor/deste-ambiente", () => ({ apiDoUsuario: () => api, vagaNaDenunciaLigada: () => false }));
vi.mock("../app/servidor/eventos", () => ({ registrarEvento: () => {} }));
vi.mock("cloudflare:workers", () => ({ env: {} }));

const ID = "b027f000-0000-4000-8000-0000000000e1";

beforeEach(() => {
  api.GET.mockReset();
  api.POST.mockReset();
});
afterEach(fecharTela);

function html(Tela: unknown, loaderData: unknown, actionData: unknown) {
  const elemento = createElement(Tela as ComponentType<Record<string, unknown>>, { loaderData, actionData });
  const roteador = createMemoryRouter([{ path: "*", element: elemento }], { initialEntries: ["/tela"] });
  const pagina = renderToStaticMarkup(createElement(RouterProvider, { router: roteador }));
  roteador.dispose();
  return pagina;
}

describe("a casa confirmou a presença enquanto o profissional digitava o código", () => {
  const turno = { id: ID, posicaoId: ID, funcao: "Garçom", casa: "Bar Sintético", casaId: "c1", periodo: "domingo", fim: "2027-01-10T23:00:00Z", local: "Rua 1", valor: "R$ 150,00", estado: "confirmada", cancelamento: null, aCaminho: false, presenca: true, podeAvisar: false, podeDesistir: false, ponto: null, podeChegar: false, precisaDoCodigo: false, podeChegarDeNovo: false, verificado: true, podeEncerrar: false, encerraDepois: true, saiu: false, podeAvaliar: false, respostaDada: null };

  it("o servidor diz que já está confirmada, e a tela repete isso, sem caixa de erro nem dúvida", async () => {
    api.POST.mockResolvedValue(recusa(409, "checkin_ja_confirmado"));
    const resposta = await agirNoTurno(argumentos("/turnos/t1", { intencao: "validar", turno_id: ID, codigo: "123456" }));
    expect(resposta).toEqual({ presenca: "ja_confirmada" });
    const pagina = html(Turno, { estado: "ok", turno }, resposta);
    expect(profissionalTurno.presenca.ja_confirmada).toBe("A sua presença já está confirmada.");
    expect(pagina).toMatch(/<p[^>]*role="status"[^>]*>A sua presença já está confirmada\.<\/p>/);
    expect(pagina).not.toContain(envioEmDuvida.titulo);
    expect(pagina).not.toContain(profissionalTurno.presenca.indisponivel);
  });
});

const LADOS = [
  ["de uma casa", denunciarCasa, textos.profissional.moderacao, { alvo: ID, turno: null, chave: ID, soBloquear: false, marcados: { turnos: [], completa: true } }],
  ["de um profissional", denunciarProfissional, contratanteModeracao, { alvo: ID, turno: null, chave: ID, soBloquear: false, marcados: { turnos: [], completa: true }, casa: null, volta: null }],
] as const;

describe.each(LADOS)("denúncia %s que o servidor recusa porque o alvo saiu do ar", (_nome, rota, t, loaderData) => {
  const relato = "Relato sintético do que houve";

  it("diz que não foi enviada, sem mandar repetir, dá o caminho do suporte, e o relato fica na tela", async () => {
    api.POST.mockResolvedValue(recusa(404, "nao_encontrado"));
    const enviado = await rota.action(argumentos("/denunciar.data", { alvo: ID, chave: ID, motivo: "outro", relato }));
    expect(enviado).toMatchObject({ protocolo: null, erro: "nao_encontrado", bloqueioPendente: false });
    expect(enviado).not.toHaveProperty("duvida");

    const tela = await abrir(rota, loaderData, [enviado as object]);
    const campo = tela.campo("relato");
    if (!campo) throw new Error("sem o campo do relato");
    await tela.digitar(campo, relato);
    await tela.mandar({ motivo: "outro", relato });
    expect(t.denunciaNaoEnviada).toMatch(/não foi enviada/);
    expect(t.denunciaNaoEnviada).not.toMatch(/tente|de novo/i);
    expect(tela.texto()).toContain(t.denunciaNaoEnviada);
    expect(tela.links()).toContainEqual([t.escreverAoSuporte, "mailto:suporte@frilabr.com"]);
    expect(tela.campo("relato")?.value).toBe(relato);
    expect(tela.botoes()).not.toContain(t.enviar);
    for (const frase of [envioEmDuvida.titulo, t.resultado.indisponivel, t.relatoDeNovo]) expect(tela.texto()).not.toContain(frase);
  });

  it("sem JavaScript, também não manda escrever nem enviar de novo", async () => {
    api.POST.mockResolvedValue(recusa(404, "nao_encontrado"));
    const enviado = await rota.action(argumentos("/denunciar", { alvo: ID, chave: ID, motivo: "outro", relato }));
    const pagina = html(rota.default, loaderData, enviado);
    expect(pagina).toContain(t.denunciaNaoEnviada);
    expect(pagina).not.toContain(t.relatoDeNovo);
    expect(pagina).not.toContain(relato);
  });

  it("o bloqueio recusado depois de uma denúncia que foi segue com a frase do bloqueio", async () => {
    api.POST.mockImplementation(async (caminho: string) => (caminho === "/rpc/denunciar" ? ok({ ocorrencia_id: "6f1c2a4e-2b7d-4c5e-9a1f-3d2e1c0b9a88" }) : recusa(404, "nao_encontrado")));
    const enviado = await rota.action(argumentos("/denunciar.data", { alvo: ID, chave: ID, motivo: "outro", relato, bloquear: "sim" }));
    const pagina = html(rota.default, loaderData, enviado);
    expect(pagina).toContain(t.bloqueioFalhou.nao_encontrado);
    expect(pagina).not.toContain(t.denunciaNaoEnviada);
  });
});

it("a foto cujo arquivo não subiu diz que não foi gravada, e pede para escolher de novo", () => {
  const loaderData = { estado: "ok", ligado: true, podeEnviar: true, midia: null, publicada: false, foto: null, aviso: null };
  const pagina = html(Foto, loaderData, { de: "enviar", falha: "nao_gravada" });
  expect(profissionalFoto.falhas.nao_gravada).toBe("A foto não foi gravada. Escolha a foto de novo.");
  expect(pagina).toContain(profissionalFoto.falhas.nao_gravada);
  expect(pagina).not.toContain(envioEmDuvida.titulo);
});
