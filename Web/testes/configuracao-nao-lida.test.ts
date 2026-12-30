/**
 * Configuração que não foi lida não é "ligado" nem "desligado": a tela diz que não conferiu, oferece ler de novo e não
 * libera o que depende dela. Desligado de verdade e ligado continuam como eram. Dados sintéticos.
 */
import { createElement, type ComponentType } from "react";
import { renderToStaticMarkup } from "react-dom/server";
import { createRoutesStub } from "react-router";
import { beforeEach, describe, expect, it, vi } from "vitest";

import Turno, { action as agirNoTurno, loader as carregarTurno } from "../app/rotas/contratante/turno/detalhe";
import Foto, { loader as carregarFoto } from "../app/rotas/profissional/foto-de-perfil";
import Perfil, { loader as carregarPerfil } from "../app/rotas/profissional/perfil";
import { falhaAoLer } from "../app/textos/falha-ao-ler";
import { profissionalFoto } from "../app/textos/profissional-foto";
import { textos } from "../app/textos/pt-BR";
import { argumentos, CASA, ok, recusa } from "./contratante-apoio";

const api = vi.hoisted(() => ({ GET: vi.fn(), POST: vi.fn() }));
const fotos = vi.hoisted(() => ({ lista: [] as unknown[] | null }));
vi.mock("../app/servidor/deste-ambiente", () => ({
  apiDoUsuario: () => api,
  fotoEnviarLigado: () => true,
  pararDeProcurarLigado: () => false,
  fotoDesteAmbiente: () => ({ api, rest: async () => (fotos.lista ? Response.json(fotos.lista) : new Response("{}", { status: 500 })), ambiente: {}, buscar: fetch }),
}));

type Configuracao = "nao_lida" | "desligada" | "ligada";
const TURNO = "9a8b7c6d-5e4f-4a3b-8c2d-1e0f0b8a7c6d";
const daqui = (horas: number) => new Date(Date.now() + horas * 3_600_000).toISOString();
const turno = (inicio: number) => ({
  id: TURNO, posicao_id: "0b8a7c6d-5e4f-4a3b-8c2d-1e0f9a8b7c6d", estado: "confirmada", verificacao: "pendente", valor_acordado_centavos: 15000, pode_avaliar: false,
  a_caminho_em: null, checkin_em: null, checkout_em: null, contraparte: { id: "p1", nome: "Pessoa Sintética" },
  vaga: { id: "v1", funcao: "Garçom", local: "Asa Norte", regiao_administrativa: "Plano Piloto", inicio_em: daqui(inicio), fim_em: daqui(inicio + 4) },
});
const aprovada = { id: "m1", tipo: "foto_perfil", estado: "aprovada", pode_pedir_nova_analise: false, enviada_em: "2026-12-01T10:00:00Z" };
const perfil = { funcoes: [{ id: "f", nome: "Garçom" }], regioes: [], atende_todo_df: true, reputacao: { positivas: 0, total: 0 }, apresentacao: "", onde_trabalhei: "" };

function servidor(configuracao: Configuracao, { inicio = 30 }: { inicio?: number } = {}) {
  const ligada = configuracao === "ligada";
  api.GET.mockImplementation(async (caminho: string) => {
    if (caminho === "/rpc/configuracao_do_app") return configuracao === "nao_lida" ? recusa(500) : ok({ recursos: { foto_de_perfil: ligada, aceite_do_bloqueio: ligada } });
    if (caminho === "/rpc/meu_perfil_detalhado") return ok(perfil);
    if (caminho === "/rpc/minhas_midias") return fotos.lista ? ok(fotos.lista) : recusa(500);
    if (caminho === "/rpc/meus_estabelecimentos") return ok([{ id: CASA, nome: "Bar Sintético", papel: "administrador" }]);
    if (caminho === "/rpc/meus_turnos") return ok([turno(inicio)]);
    return recusa(500);
  });
}
async function desenhar(Tela: unknown, carregar: (args: never) => Promise<unknown>, endereco: string, params: Record<string, string> = {}) {
  const loaderData = await carregar({ ...(argumentos(endereco) as object), params } as never);
  const Stub = createRoutesStub([{ path: "*", Component: () => createElement(Tela as ComponentType<Record<string, unknown>>, { loaderData }) }]);
  return renderToStaticMarkup(createElement(Stub, { initialEntries: [endereco] }));
}
const foto = () => desenhar(Foto, carregarFoto as never, "/perfil/foto");
const meuPerfil = () => desenhar(Perfil, carregarPerfil as never, "/perfil");
const turnoDaCasa = () => desenhar(Turno, carregarTurno as never, `/casa/turnos/${TURNO}?casa=${CASA}`, { turnoId: TURNO });
const temLinkDaFoto = (html: string) => html.includes('href="/perfil/foto"');

beforeEach(() => {
  api.GET.mockReset();
  api.POST.mockReset();
  fotos.lista = [];
});

describe("foto de perfil", () => {
  it("sem a configuração: não diz que está desligado, não deixa enviar e oferece ler de novo", async () => {
    servidor("nao_lida");
    const html = await foto();
    expect(html).toContain(falhaAoLer.opcoesDaFoto);
    expect(html).toContain("Tentar de novo");
    expect(html).not.toContain(profissionalFoto.falhas.recurso_desligado);
    expect(html).not.toContain('type="file"');
  });

  it("sem a configuração e com foto: mostra o estado dela, deixa remover e não fala em desligado", async () => {
    fotos.lista = [aprovada];
    servidor("nao_lida");
    const html = await foto();
    expect(html).toContain(profissionalFoto.estado.aprovada.titulo);
    expect(html).toContain(profissionalFoto.remover);
    expect(html).toContain(falhaAoLer.opcoesDaFoto);
    expect(html).not.toContain(profissionalFoto.recursoDesligadoComFoto);
  });

  it("desligada de verdade: a frase de hoje, sem aviso de leitura", async () => {
    servidor("desligada");
    expect(await foto()).toContain(profissionalFoto.falhas.recurso_desligado);
    fotos.lista = [aprovada];
    const comFoto = await foto();
    expect(comFoto).toContain(profissionalFoto.recursoDesligadoComFoto);
    expect(comFoto).not.toContain("Tentar de novo");
  });

  it("ligada: o campo de enviar, sem aviso", async () => {
    servidor("ligada");
    const html = await foto();
    expect(html).toContain('type="file"');
    expect(html).not.toContain("Tentar de novo");
  });
});

describe("meu perfil: o caminho para a foto", () => {
  it("sem a configuração e sem foto: diz que não conferiu e oferece ler de novo", async () => {
    servidor("nao_lida");
    const html = await meuPerfil();
    expect(html).toContain(falhaAoLer.opcoesDaFoto);
    expect(html).toContain("Tentar de novo");
    expect(temLinkDaFoto(html)).toBe(false);
  });

  it("sem saber se há foto, também não some calado", async () => {
    fotos.lista = null;
    servidor("desligada");
    expect(await meuPerfil()).toContain(falhaAoLer.opcoesDaFoto);
  });

  it("com foto, o caminho está lá mesmo sem a configuração", async () => {
    fotos.lista = [aprovada];
    servidor("nao_lida");
    const html = await meuPerfil();
    expect(temLinkDaFoto(html)).toBe(true);
    expect(html).not.toContain(falhaAoLer.opcoesDaFoto);
  });

  it.each([["desligada", false], ["ligada", true]] as const)("%s: como era, sem aviso", async (configuracao, temLink) => {
    servidor(configuracao);
    const html = await meuPerfil();
    expect(temLinkDaFoto(html)).toBe(temLink);
    expect(html).not.toContain(falhaAoLer.opcoesDaFoto);
  });
});

describe("turno da casa: cancelar este profissional", () => {
  it("sem a configuração: diz que não conferiu, oferece ler de novo e não deixa cancelar", async () => {
    servidor("nao_lida");
    const html = await turnoDaCasa();
    expect(html).toContain(falhaAoLer.cancelarTurno);
    expect(html).toContain("Tentar de novo");
    expect(html).not.toContain('id="cancelar"');
  });

  it("sem a configuração, num turno que já não se cancela: nada a avisar", async () => {
    servidor("nao_lida", { inicio: -1 });
    expect(await turnoDaCasa()).not.toContain(falhaAoLer.cancelarTurno);
  });

  it.each([["desligada", false], ["ligada", true]] as const)("%s: como era, sem aviso", async (configuracao, temBloco) => {
    servidor(configuracao);
    const html = await turnoDaCasa();
    expect(html.includes('id="cancelar"')).toBe(temBloco);
    expect(html).not.toContain(falhaAoLer.cancelarTurno);
  });

  it("a ação continua conferindo: sem a configuração, o pedido de cancelar não sai", async () => {
    servidor("nao_lida");
    const resposta = await agirNoTurno({ ...(argumentos(`/casa/turnos/${TURNO}?casa=${CASA}`, { intencao: "cancelar", posicao_id: "0b8a7c6d-5e4f-4a3b-8c2d-1e0f9a8b7c6d", motivo: "motivo sintético" }) as object), params: { turnoId: TURNO } } as never);
    expect(resposta).toMatchObject({ cancelamento: "indisponivel" });
    expect(api.POST).not.toHaveBeenCalled();
  });
});
