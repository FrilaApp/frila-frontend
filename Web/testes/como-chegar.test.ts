/**
 * "Como chegar" no turno confirmado: o link abre o endereço no mapa do aparelho, e só aparece quando a tela mostra o
 * endereço. Dados sintéticos.
 */
import { createElement, type ComponentType } from "react";
import { renderToStaticMarkup } from "react-dom/server";
import { createMemoryRouter, RouterProvider } from "react-router";
import { beforeEach, describe, expect, it, vi } from "vitest";

import DetalheDoTurno, { loader as carregarTurno } from "../app/rotas/profissional/turno";
import { linkDoMapa } from "../app/servidor/mapa";
import { profissionalTurno as t } from "../app/textos/profissional-turno";
import { argumentos, ok } from "./contratante-apoio";

const api = vi.hoisted(() => ({ GET: vi.fn(), POST: vi.fn() }));
const registrar = vi.hoisted(() => vi.fn());
vi.mock("cloudflare:workers", () => ({ env: {}, waitUntil: () => undefined }));
vi.mock("../app/servidor/deste-ambiente", () => ({ apiDoUsuario: () => api }));
vi.mock("../app/servidor/eventos", () => ({ registrarEvento: registrar }));

const ID = "7b84c3e2-8e3b-4f9e-a0e2-1a2b3c4d5e6f";
const ENDERECO = "SQN 108, Bloco C & loja 2";
const IPHONE = "Mozilla/5.0 (iPhone; CPU iPhone OS 17_0 like Mac OS X)";
const ANDROID = "Mozilla/5.0 (Linux; Android 14; Pixel 8)";
/** O que o servidor põe no lugar de um endereço que foi removido. */
const SEM_ENDERECO = ["[removido por exclusão de conta]", "[removido pela moderação]", "Expurgado (LGPD)", ""];
const instante = (horas: number) => new Date(Date.now() + horas * 3_600_000).toISOString();

async function tela(local: string, mudancas: Record<string, unknown> = {}, agente = ANDROID) {
  api.GET.mockResolvedValue(ok([{
    id: ID, posicao_id: "p", valor_acordado_centavos: 15000, estado: "confirmada", pode_avaliar: false, a_caminho_em: null, checkin_em: null, checkout_em: null, verificacao: "pendente",
    vaga: { funcao: "garçom", local, regiao_administrativa: "Gama", inicio_em: instante(2), fim_em: instante(7), ponto: { latitude: -15.79, longitude: -47.88 } },
    contraparte: { id: "c", nome: "Casa Sintética" },
    ...mudancas,
  }]));
  const base = argumentos(`/turnos/${ID}`) as unknown as { request: Request };
  const request = new Request(base.request.url, { headers: { "User-Agent": agente } });
  const loaderData = await carregarTurno({ ...base, request, params: { turnoId: ID } } as never);
  const roteador = createMemoryRouter([{ path: "/", element: createElement(DetalheDoTurno as unknown as ComponentType<Record<string, unknown>>, { loaderData }) }]);
  const html = renderToStaticMarkup(createElement(RouterProvider, { router: roteador }));
  roteador.dispose();
  return { mapa: (loaderData as { turno: { mapa: string | null } }).turno.mapa, html };
}

beforeEach(() => {
  api.GET.mockReset();
  api.POST.mockReset();
  registrar.mockReset();
});

describe("como chegar", () => {
  it("no turno confirmado, o link abre em outra aba, sem dizer de onde a pessoa veio, e leva só o endereço", async () => {
    const { mapa, html } = await tela(ENDERECO);
    expect(mapa).toBe("https://www.google.com/maps/search/?api=1&query=SQN%20108%2C%20Bloco%20C%20%26%20loja%202");
    expect(html).toContain(`<h2 class="font-semibold">${t.comoChegar}</h2>`);
    expect(html).toMatch(new RegExp(`<a href="https://www.google.com/maps/search/\\?api=1&amp;query=SQN%20108[^"]*" target="_blank" rel="noopener noreferrer"[^>]*>${t.abrirNoMapa}</a>`));
  });

  it("o mapa só recebe o endereço, e só no toque: sem imagem, quadro nem pré-carga, sem o nome da casa e sem registro", async () => {
    const { mapa, html } = await tela(ENDERECO);
    expect(decodeURIComponent(mapa ?? "")).not.toContain("Casa Sintética");
    expect(html.match(/google\.com|apple\.com/g)).toHaveLength(1);
    expect(html).not.toMatch(/<(img|iframe|link|source)\b/);
    expect(registrar).not.toHaveBeenCalled();
    expect(api.POST).not.toHaveBeenCalled();
  });

  it("no aparelho da Apple, abre no Apple Maps, como o app do iPhone", async () => {
    expect((await tela(ENDERECO, {}, IPHONE)).mapa).toBe("https://maps.apple.com/?q=SQN%20108%2C%20Bloco%20C%20%26%20loja%202");
    expect(linkDoMapa("  Rua 1  ", "Mozilla/5.0 (Macintosh; Intel Mac OS X 10_15_7)")).toBe("https://maps.apple.com/?q=Rua%201");
    expect(linkDoMapa("Rua 1", "")).toBe("https://www.google.com/maps/search/?api=1&query=Rua%201");
  });

  it.each(SEM_ENDERECO)("quando a tela não mostra endereço (%s), não há link", async (local) => {
    const { mapa, html } = await tela(local);
    expect(mapa).toBeNull();
    expect(html).not.toContain(t.comoChegar);
  });

  it.each(["cancelada", "cumprida"])("turno %s: sem link", async (estado) => {
    const { mapa, html } = await tela(ENDERECO, { estado });
    expect(mapa).toBeNull();
    expect(html).not.toContain(t.abrirNoMapa);
  });
});
