/** A frase e o aceite na tela de bloquear (contrato 0.2.156): só com o recurso ligado, e sem nunca impedir o bloqueio. */
import { createElement } from "react";
import { renderToStaticMarkup } from "react-dom/server";
import { createMemoryRouter, RouterContextProvider, RouterProvider } from "react-router";
import { beforeEach, describe, expect, it, vi } from "vitest";

import { contextoDaSessao } from "../app/contexto";
import { action as agirNoTurno, loader as carregarTurno } from "../app/rotas/contratante/turno/detalhe";
import { action as agirNosBloqueados } from "../app/rotas/profissional/bloqueados";
import DoProfissional, { action, loader } from "../app/rotas/profissional/denunciar";
import { aceiteDoBloqueioLigado } from "../app/servidor/configuracao";
import { bloquearCasa } from "../app/servidor/profissional/moderacao";
import { aceiteDoBloqueio, VERSAO_DA_REGRA_DO_BLOQUEIO } from "../app/textos/aceite-do-bloqueio";

const api = { GET: vi.fn(), POST: vi.fn() };
vi.mock("../app/servidor/deste-ambiente", () => ({ apiDoUsuario: () => api, vagaNaDenunciaLigada: () => false, pararDeProcurarLigado: () => false }));

const ALVO = "0b8a7c6d-5e4f-4a3b-8c2d-1e0f9a8b7c6d";
const ok = (data: unknown) => ({ data, response: new Response(null, { status: 200 }) });
const recusa = (status: number, code: string) => ({ error: { code }, response: new Response(null, { status }) });
let recurso: unknown;
beforeEach(() => {
  recurso = true;
  api.POST.mockReset().mockResolvedValue(ok({ alvo_tipo: "estabelecimento", alvo_id: ALVO }));
  api.GET.mockReset().mockImplementation(async (rota: string) =>
    rota === "/rpc/configuracao_do_app" ? ok({ recursos: recurso === undefined ? {} : { aceite_do_bloqueio: recurso } }) : ok([]),
  );
});

function argumentos(endereco: string, dados?: Record<string, string>) {
  const context = new RouterContextProvider();
  context.set(contextoDaSessao, { acesso: "t", usuarioId: "u1", email: "p@example.com", visitante: null });
  const request = new Request(`https://frilabr.com${endereco}`, dados ? { method: "POST", headers: { Origin: "https://frilabr.com" }, body: new URLSearchParams(dados) } : undefined);
  return { request, context, params: {}, url: new URL(request.url), matches: [] } as never;
}
async function pagina(resto = "") {
  const loaderData = await loader(argumentos(`/denunciar?alvo=${ALVO}${resto}`));
  const roteador = createMemoryRouter([{ path: "/", element: createElement(DoProfissional as never, { loaderData } as never) }]);
  const html = renderToStaticMarkup(createElement(RouterProvider, { router: roteador }));
  roteador.dispose();
  return html;
}
const corpos = () => api.POST.mock.calls.map(([, opcoes]) => (opcoes as { body: unknown }).body);
const sem = { alvo_tipo: "estabelecimento", alvo_id: ALVO };
const com = { ...sem, regra_do_bloqueio: VERSAO_DA_REGRA_DO_BLOQUEIO };

describe("a tela", () => {
  it("ligado: cada botão que bloqueia tem a frase acima, o link dos Termos e a versão", async () => {
    for (const [resto, botoes] of [["", 2], ["&so=bloquear", 1]] as const) {
      const html = await pagina(resto);
      expect(html.split(aceiteDoBloqueio.antes)).toHaveLength(botoes + 1);
      expect(html.match(/name="regra_do_bloqueio" value="2026-12-27"/g)).toHaveLength(botoes);
      expect(html).toContain('href="https://frilabr.com/termos"');
      expect(html.indexOf(aceiteDoBloqueio.antes)).toBeLessThan(html.lastIndexOf("<button"));
    }
  });

  it.each([["ausente", undefined], ["falso", false], ["texto", "true"]])("recurso %s: nem frase nem campo", async (_caso, valor) => {
    recurso = valor;
    const html = await pagina();
    expect(html).not.toContain(aceiteDoBloqueio.antes);
    expect(html).not.toContain("regra_do_bloqueio");
  });

  it("configuração que não volta: desligado depois de 2 segundos", async () => {
    vi.useFakeTimers();
    try {
      const lida = aceiteDoBloqueioLigado({ GET: () => new Promise(() => {}) } as never);
      await vi.advanceTimersByTimeAsync(2000);
      expect(await lida).toBe(false);
    } finally {
      vi.useRealTimers();
    }
  });
});

describe("o envio", () => {
  it("manda o aceite quando a frase estava na tela, e só então", async () => {
    const envio = { alvo: ALVO, intencao: "bloquear" };
    await action(argumentos("/denunciar", { ...envio, regra_do_bloqueio: VERSAO_DA_REGRA_DO_BLOQUEIO }));
    await action(argumentos("/denunciar", envio));
    await action(argumentos("/denunciar", { ...envio, regra_do_bloqueio: "outra" }));
    expect(corpos()).toEqual([com, sem, sem]);
  });

  it("servidor sem o parâmetro: repete uma vez sem ele e bloqueia", async () => {
    api.POST.mockResolvedValueOnce(recusa(404, "PGRST202"));
    expect(await bloquearCasa(api as never, ALVO, false, "estabelecimento", VERSAO_DA_REGRA_DO_BLOQUEIO)).toEqual({ ok: true });
    expect(corpos()).toEqual([com, sem]);
  });

  it.each([[404, "nao_encontrado"], [500, "XX000"]])("outra recusa (%i %s) não repete", async (status, code) => {
    api.POST.mockResolvedValue(recusa(status, code));
    expect((await bloquearCasa(api as never, ALVO, false, "estabelecimento", VERSAO_DA_REGRA_DO_BLOQUEIO)).ok).toBe(false);
    expect(api.POST).toHaveBeenCalledTimes(1);
  });
});

/** O mesmo recurso liga o aviso do turno marcado e o cancelamento de um profissional só: desligar tira a promessa junto. */
describe.each([["ligado", true, true], ["desligado", false, false], ["ausente", undefined, false]])("recurso %s: o turno marcado", (_estado, valor, ligado) => {
  const TURNO = "44444444-4444-4444-8444-444444444444";
  const POSICAO = "55555555-5555-4555-8555-555555555555";
  const turno = {
    id: TURNO, posicao_id: POSICAO, estado: "confirmada", checkin_em: null, checkout_em: null, verificacao: "pendente", valor_acordado_centavos: 15000,
    contraparte: { id: ALVO, nome: "Outra Parte", reputacao: {} },
    vaga: { id: "v1", funcao: "Garçom", inicio_em: new Date(Date.now() + 86_400_000).toISOString(), fim_em: new Date(Date.now() + 100_000_000).toISOString() },
  };
  beforeEach(() => {
    recurso = valor;
    api.GET.mockImplementation(async (rota: string) => {
      if (rota === "/rpc/configuracao_do_app") return ok({ recursos: recurso === undefined ? {} : { aceite_do_bloqueio: recurso } });
      if (rota === "/rpc/meus_estabelecimentos") return ok([{ id: ALVO, nome: "Bar", papel: "operador" }]);
      if (rota === "/rpc/listar_bloqueios") return ok([{ alvo_tipo: "estabelecimento", alvo_id: ALVO, nome: "Bar" }]);
      return ok([turno]);
    });
  });
  const noTurno = (dados?: Record<string, string>) => ({ ...(argumentos(`/casa/turnos/${TURNO}`, dados) as object), params: { turnoId: TURNO } }) as never;

  it("a tela do turno só oferece cancelar, e o envio só cancela, com ele ligado", async () => {
    expect(await carregarTurno(noTurno())).toMatchObject({ turno: { podeCancelar: ligado } });
    api.POST.mockResolvedValue(ok({ falta: false }));
    await agirNoTurno(noTurno({ intencao: "cancelar", posicao_id: POSICAO, motivo: "Mudou a escala" }));
    expect(api.POST.mock.calls.map(([rota]) => rota)).toEqual(ligado ? ["/rpc/cancelar_posicao"] : []);
  });

  it("depois de desbloquear, o aviso do turno só é lido com ele ligado", async () => {
    await agirNosBloqueados(argumentos("/bloqueados", { alvo: ALVO, nome: "Bar", intencao: "confirmar_desbloqueio" }));
    expect(api.GET.mock.calls.some(([rota]) => rota === "/rpc/meus_turnos")).toBe(ligado);
  });
});
