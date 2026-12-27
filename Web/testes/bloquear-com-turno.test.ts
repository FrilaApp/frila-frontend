/** D20: o bloqueio não mexe no turno já confirmado, e quem bloqueia lê isso antes. Dados sintéticos. */
import { readFileSync } from "node:fs";
import { createElement } from "react";
import { renderToStaticMarkup } from "react-dom/server";
import { createMemoryRouter, RouterProvider } from "react-router";
import { beforeEach, describe, expect, it, vi } from "vitest";

import DaCasa, { loader as carregarDaCasa } from "../app/rotas/contratante/moderacao/denunciar";
import DoProfissional, { loader as carregarDoProfissional } from "../app/rotas/profissional/denunciar";
import { textos } from "../app/textos/pt-BR";
import { argumentos, CASA, ok, OUTRA_CASA, recusa } from "./contratante-apoio";

const api = vi.hoisted(() => ({ GET: vi.fn(), POST: vi.fn() }));
const chave = vi.hoisted(() => ({ ligada: true }));
vi.mock("../app/servidor/deste-ambiente", () => ({ apiDoUsuario: () => api, avisoDoBloqueioLigado: () => chave.ligada }));

const ALVO = "5d1c2b3a-4e5f-4a6b-8c7d-000000000001";
const horas = (h: number) => new Date(Date.now() + h * 3_600_000).toISOString();
const turno = (id: string, inicio: number, mudancas: object = {}) => ({
  id, estado: "confirmada", checkin_em: null, checkout_em: null, contraparte: { id: ALVO, nome: "Outra Parte" }, vaga: { id: `vaga-de-${id}`, inicio_em: horas(inicio), fim_em: horas(inicio + 4) }, ...mudancas,
});
let turnos: Record<string, unknown>;
beforeEach(() => {
  chave.ligada = true;
  turnos = {};
  api.GET.mockReset().mockImplementation(async (rota: string, opcoes?: { params?: { query?: { estabelecimento_id?: string } } }) =>
    rota === "/rpc/configuracao_do_app" ? ok({ recursos: {} }) : rota === "/rpc/meus_estabelecimentos" ? ok([{ id: CASA, nome: "Bar" }, { id: OUTRA_CASA, nome: "Buffet" }]) : (turnos[opcoes?.params?.query?.estabelecimento_id ?? "meus"] ?? ok([])),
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
const daCasa = (resto = `&casa=${CASA}`) => tela("casa", `/casa/denunciar?alvo=${ALVO}${resto}`);
const [tp, tc] = [textos.profissional.moderacao, textos.contratanteModeracao];
/** O que o aviso diz, sem as marcações. */
const aviso = (html: string) => /<div id="aviso-do-turno"[^>]*>(.*?)<\/a><\/div><\/div>/s.exec(html)?.[1] ?? null;
const comeco = (texto: string) => texto.split("{")[0] ?? "";

describe("o profissional bloqueia a casa", () => {
  it("lê que o próximo turno com ela continua valendo, onde desistir e quando conta falta", async () => {
    turnos.meus = ok([turno("depois", 50), turno("proximo", 20), turno("outra", 1, { contraparte: { id: CASA, nome: "Outra casa" } })]);
    const html = await doProfissional();
    expect(aviso(html)).toContain(comeco(tp.turnoMarcado));
    expect(html).toContain(tp.comoCancelar);
    expect(tp.comoCancelar).toMatch(/antes ou depois de bloquear.*menos de 24 horas.*falta.*revisão da falta em suporte@frilabr\.com/);
    expect(html).toContain('href="/turnos/proximo#desistir"');
    expect(html.match(/<(input|button) [^>]*aria-describedby="aviso-do-turno"/g)?.map((campo) => campo.slice(1, 6))).toEqual(["input", "butto"]);
  });

  it("com um turno em andamento e outro marcado, fala dos dois; além de três, conta o resto", async () => {
    turnos.meus = ok([turno("agora", -1, { checkin_em: horas(-1) }), turno("marcado", 80)]);
    const html = await doProfissional();
    expect(aviso(html)).toContain(comeco(tp.turnoEmAndamento));
    expect(aviso(html)).toContain(comeco(tp.turnoMarcado));
    for (const destino of ["agora", "marcado#desistir"]) expect(html).toContain(`href="/turnos/${destino}"`);
    expect(html).toContain(tp.comoCancelar);
    expect(html).not.toContain(comeco(tp.maisTurnos));
    turnos.meus = ok([1, 2, 3, 4, 5].map((n) => turno(`t${n}`, n * 30)));
    const cinco = await doProfissional();
    expect(cinco).toContain(tp.maisTurnos.replace("{n}", "2"));
    expect(cinco.match(/href="\/turnos\//g)).toHaveLength(3);
  });

  it.each([["já começou", -1, {}], ["já tem a chegada registrada", 0.5, { checkin_em: horas(-0.1) }]])("turno que %s: diz que continua, sem mandar desistir, porque não dá mais", async (_caso, inicio, mudancas) => {
    turnos.meus = ok([turno("agora", inicio, mudancas)]);
    const html = await doProfissional();
    expect(aviso(html)).toContain(comeco(tp.turnoEmAndamento));
    expect(html).not.toContain(tp.comoCancelar);
  });

  it("turno cancelado, cumprido, de que já saiu, que acabou ou com outra casa não avisa", async () => {
    turnos.meus = ok([turno("a", 5, { estado: "cancelada" }), turno("b", 5, { estado: "cumprida" }), turno("c", -5), turno("d", 5, { contraparte: { id: CASA, nome: "Outra" } }), turno("e", -1, { checkin_em: horas(-1), checkout_em: horas(0) })]);
    const html = await doProfissional();
    expect(aviso(html)).toBeNull();
    expect(html).toContain(tp.soBloquear);
  });

  it("depois de bloquear o aviso continua; depois de só denunciar, não", async () => {
    turnos.meus = ok([turno("proximo", 20)]);
    const resposta = { protocolo: null, erro: null, chave: "k", bloqueioPendente: false };
    expect(aviso(await doProfissional({ ...resposta, bloqueada: true }))).not.toBeNull();
    expect(aviso(await doProfissional({ ...resposta, protocolo: "6F1C2A4E", bloqueada: false }))).toBeNull();
  });

  it("sem conseguir ler os turnos, ou com o servidor lento, a tela abre e diz o que vale se houver turno", async () => {
    turnos.meus = recusa(500);
    const comErro = await doProfissional();
    expect(comErro).toContain(tp.ligar190);
    expect(aviso(comErro)).toContain(tp.talvezHajaTurno);
    expect(comErro).toMatch(/href="\/turnos"/);
    vi.useFakeTimers();
    try {
      turnos.meus = new Promise(() => {});
      const aberta = doProfissional();
      await vi.advanceTimersByTimeAsync(2000);
      expect(aviso(await aberta)).toContain(tp.talvezHajaTurno);
    } finally {
      vi.useRealTimers();
    }
  });

  it("cada link diz de qual turno é", async () => {
    turnos.meus = ok([turno("um", 30), turno("dois", 60), turno("tres", 90)]);
    const links = [...(await doProfissional()).matchAll(/<a[^>]*href="\/turnos\/[^>]*>(.*?)<\/a>/g)].map((achado) => achado[1]);
    expect(links).toHaveLength(3);
    expect(new Set(links).size).toBe(3);
  });
});

describe("a casa bloqueia o profissional", () => {
  it("o bloqueio vale para todas as casas: acha o turno na outra, diz qual é e leva a cancelar só esta pessoa", async () => {
    turnos[CASA] = ok([turno("no-bar", 24 * 20)]);
    turnos[OUTRA_CASA] = ok([turno("no-buffet", 20)]);
    for (const resto of [`&casa=${CASA}`, ""]) {
      const html = await daCasa(resto);
      // O mais próximo primeiro, seja de que casa for.
      expect(aviso(html)).toMatch(/na casa Buffet.*na casa Bar:/s);
      expect(html).toContain(`href="/casa/turnos/no-buffet?casa=${OUTRA_CASA}#cancelar"`);
      expect(html).toContain(`href="/casa/turnos/no-bar?casa=${CASA}#cancelar"`);
      expect(html).toContain(tc.comoCancelar);
    }
  });

  it("uma casa não respondeu: mostra o turno da outra e avisa que pode haver mais", async () => {
    turnos[CASA] = recusa(500);
    turnos[OUTRA_CASA] = ok([turno("no-buffet", 20)]);
    const html = await daCasa();
    expect(aviso(html)).toContain("na casa Buffet");
    expect(aviso(html)).toContain(tc.talvezHajaTurno);
  });

  it("turno em andamento: leva ao turno, sem mandar cancelar", async () => {
    turnos[CASA] = ok([turno("agora", -1)]);
    const agora = await daCasa();
    expect(aviso(agora)).toContain(comeco(tc.turnoEmAndamento));
    expect(agora).not.toContain(tc.comoCancelar);
    expect(agora).toContain(`href="/casa/turnos/agora?casa=${CASA}"`);
  });
});

describe("a chave AVISO_BLOQUEIO_COM_TURNO", () => {
  it("desligada: nenhum aviso e nenhuma leitura a mais, dos dois lados", async () => {
    chave.ligada = false;
    turnos.meus = turnos[CASA] = ok([turno("proximo", 20)]);
    for (const html of [await doProfissional(), await daCasa()]) expect(aviso(html)).toBeNull();
    // Só se lê a configuração (a denúncia urgente e o aceite do bloqueio), dos dois lados: nenhum turno.
    expect(api.GET.mock.calls.map(([caminho]) => caminho)).toEqual(Array(4).fill("/rpc/configuracao_do_app"));
  });

  it("no wrangler.jsonc: ligada no teste e ausente em producao", () => {
    const semComentarios = readFileSync(new URL("../wrangler.jsonc", import.meta.url), "utf8").replace(/^\/\*[\s\S]*?\*\//, "").replace(/^\s*\/\/.*$/gm, "");
    const config = JSON.parse(semComentarios) as { vars: Record<string, string>; env: { producao: { vars: Record<string, string> } } };
    expect(config.vars.AVISO_BLOQUEIO_COM_TURNO).toBe("ligado");
    expect(config.env.producao.vars).not.toHaveProperty("AVISO_BLOQUEIO_COM_TURNO");
  });

  it("os textos não prometem nada sobre o código de chegada", () => {
    for (const { turnoMarcado, turnoEmAndamento, comoCancelar } of [tp, tc]) expect([turnoMarcado, turnoEmAndamento, comoCancelar].join(" ")).not.toMatch(/código|chegada/);
  });
});

/** Com o bloqueio, o servidor responde 404 à outra parte. "Não está disponível para você" contaria o que houve. */
it("nenhuma recusa sugere à outra parte que o motivo é pessoal", () => {
  expect(JSON.stringify(textos)).not.toMatch(/disponível para você/);
});
