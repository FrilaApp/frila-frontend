/** D20: quem bloqueia com um turno confirmado lê que ele continua de pé, antes de bloquear. Dados sintéticos. */
import { createElement } from "react";
import { renderToStaticMarkup } from "react-dom/server";
import { createMemoryRouter, RouterProvider } from "react-router";
import { beforeEach, describe, expect, it, vi } from "vitest";

import DaCasa, { loader as carregarDaCasa } from "../app/rotas/contratante/moderacao/denunciar";
import DoProfissional, { loader as carregarDoProfissional } from "../app/rotas/profissional/denunciar";
import { textos } from "../app/textos/pt-BR";
import { argumentos, CASA, ok, OUTRA_CASA, recusa } from "./contratante-apoio";

const api = vi.hoisted(() => ({ GET: vi.fn(), POST: vi.fn() }));
vi.mock("../app/servidor/deste-ambiente", () => ({ apiDoUsuario: () => api }));

const ALVO = "5d1c2b3a-4e5f-4a6b-8c7d-000000000001";
const horas = (h: number) => new Date(Date.now() + h * 3_600_000).toISOString();
const turno = (id: string, inicio: number, mudancas: object = {}) => ({ id, estado: "confirmada", contraparte: { id: ALVO, nome: "Outra Parte" }, vaga: { inicio_em: horas(inicio), fim_em: horas(inicio + 4) }, ...mudancas });
let turnos: Record<string, unknown>;
beforeEach(() => {
  turnos = {};
  api.GET.mockReset().mockImplementation(async (rota: string, opcoes?: { params?: { query?: { estabelecimento_id?: string } } }) =>
    rota === "/rpc/meus_estabelecimentos" ? ok([{ id: CASA, nome: "Bar" }, { id: OUTRA_CASA, nome: "Buffet" }]) : (turnos[opcoes?.params?.query?.estabelecimento_id ?? "meus"] ?? ok([])),
  );
});

async function tela(lado: "casa" | "profissional", endereco: string, actionData?: object) {
  const loaderData = await (lado === "casa" ? carregarDaCasa : carregarDoProfissional)(argumentos(endereco));
  const roteador = createMemoryRouter([{ path: "/", element: createElement((lado === "casa" ? DaCasa : DoProfissional) as never, { loaderData, actionData } as never) }]);
  const html = renderToStaticMarkup(createElement(RouterProvider, { router: roteador }));
  roteador.dispose();
  return html;
}
const doProfissional = (actionData?: object) => tela("profissional", `/denunciar?alvo=${ALVO}`, actionData);
const [antes, antesDaCasa] = [textos.profissional.moderacao.turnoMarcado, textos.contratanteModeracao.turnoMarcado].map((texto) => texto.split("{periodo}")[0] ?? "");

describe("o profissional bloqueia a casa", () => {
  it("lê o próximo turno confirmado com ela, com o link, e os dois jeitos de bloquear apontam para o aviso", async () => {
    turnos.meus = ok([turno("depois", 50), turno("proximo", 20), turno("outra", 1, { contraparte: { id: CASA, nome: "Outra casa" } })]);
    const html = await doProfissional();
    expect(html).toContain(antes);
    expect(html).toContain('href="/turnos/proximo"');
    expect(html.match(/<(input|button) [^>]*aria-describedby="aviso-do-turno"/g)?.map((campo) => campo.slice(1, 6))).toEqual(["input", "butto"]);
  });

  it("turno cancelado, cumprido, que já acabou ou com outra casa não avisa", async () => {
    turnos.meus = ok([turno("a", 5, { estado: "cancelada" }), turno("b", 5, { estado: "cumprida" }), turno("c", -5), turno("d", 5, { contraparte: { id: CASA, nome: "Outra" } })]);
    const html = await doProfissional();
    expect(html).not.toContain("aviso-do-turno");
    expect(html).toContain(textos.profissional.moderacao.soBloquear);
  });

  it("depois de bloquear o aviso continua; depois de só denunciar, não", async () => {
    turnos.meus = ok([turno("proximo", 20)]);
    const resposta = { protocolo: null, erro: null, chave: "k", bloqueioPendente: false };
    expect(await doProfissional({ ...resposta, bloqueada: true })).toContain(antes);
    expect(await doProfissional({ ...resposta, protocolo: "6F1C2A4E", bloqueada: false })).not.toContain(antes);
  });

  it("sem conseguir ler os turnos, ou com o servidor lento, a tela abre sem o aviso", async () => {
    turnos.meus = recusa(500);
    expect(await doProfissional()).toContain(textos.profissional.moderacao.ligar190);
    vi.useFakeTimers();
    try {
      turnos.meus = new Promise(() => {});
      const aberta = doProfissional();
      await vi.advanceTimersByTimeAsync(2000);
      expect(await aberta).toContain(textos.profissional.moderacao.ligar190);
    } finally {
      vi.useRealTimers();
    }
  });
});

describe("a casa bloqueia o profissional", () => {
  it("com a casa no endereço, lê só os turnos dela; pelo perfil, acha nas casas da conta", async () => {
    turnos[OUTRA_CASA] = ok([turno("no-buffet", 20)]);
    expect(await tela("casa", `/casa/denunciar?alvo=${ALVO}&casa=${CASA}`)).not.toContain(antesDaCasa);
    expect(api.GET.mock.calls.map(([rota]) => rota)).toEqual(["/rpc/meus_turnos"]);
    const html = await tela("casa", `/casa/denunciar?alvo=${ALVO}`);
    expect(html).toContain(antesDaCasa);
    expect(html).toContain(`href="/casa/turnos/no-buffet?casa=${OUTRA_CASA}"`);
  });
});
