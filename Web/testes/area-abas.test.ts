/** A área aberta em duas abas do mesmo navegador: o prazo é um só, e sair de uma fecha a outra. */
import { act, createElement, Fragment } from "react";
import { createMemoryRouter, Outlet, RouterProvider, useActionData, useLoaderData } from "react-router";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";

import TelaDaArea from "../app/area/tela";
import { textosDaArea as t } from "../app/area/textos";
import { segurarQuedaDaRede, AvisoSemInternet } from "../app/pwa/sem-internet";
import type { DadosDaArea, RetornoDaArea } from "../app/servidor/area/rota";
import { filaNaTela } from "../app/servidor/area/fila";
import exemplos from "./area-exemplos.json";
import { criarJanela, No } from "./dom-minimo";

const vista = filaNaTela(exemplos.fila.com_casos.corpo as never, new Date("2026-12-26T17:30:00Z"));
const naFila: DadosDaArea = { titulo: t.tituloDaAba, tela: "fila", fila: vista };

/** O canal do navegador, entregando na hora, e guardando o que passou por ele. */
const passou: unknown[] = [];
const abertos = new Set<Canal>();
class Canal {
  onmessage: ((evento: { data: unknown }) => void) | null = null;
  constructor(readonly nome: string) {
    abertos.add(this);
  }
  postMessage(data: unknown) {
    passou.push(data);
    for (const outro of abertos) if (outro !== this && outro.nome === this.nome) outro.onmessage?.({ data });
  }
  close() {
    abertos.delete(this);
  }
}

let desmontar: (() => Promise<void>)[] = [];
let corpoDaPagina: No;
let janelaDaPagina: EventTarget;
const recarregar = vi.fn();

beforeEach(() => {
  vi.useFakeTimers({ shouldAdvanceTime: true });
  passou.length = 0;
  const { janela, documento, corpo } = criarJanela("https://frilabr.com/app/equipe", () => {});
  corpoDaPagina = corpo;
  janelaDaPagina = janela;
  recarregar.mockClear();
  Object.assign(janela.location, { reload: recarregar });
  Object.assign(documento, { oninput: null });
  vi.stubGlobal("window", janela);
  vi.stubGlobal("document", documento);
  vi.stubGlobal("HTMLIFrameElement", janela.HTMLIFrameElement);
  vi.stubGlobal("IS_REACT_ACT_ENVIRONMENT", true);
  vi.stubGlobal("BroadcastChannel", Canal);
});

afterEach(async () => {
  for (const fim of desmontar) await fim();
  desmontar = [];
  vi.useRealTimers();
  vi.unstubAllGlobals();
});

/** Uma aba, com o middleware de verdade que segura a queda da rede. O "servidor" dela é o que `enviar` manda. */
async function abrirAba({ avisoDeRede = false } = {}) {
  let dados: DadosDaArea = naFila;
  let resposta: RetornoDaArea = {};
  let caiNaReleitura = false;
  const Area = () => createElement(TelaDaArea, { dados: useLoaderData() as DadosDaArea, resposta: useActionData() as RetornoDaArea | undefined });
  const roteador = createMemoryRouter(
    [
      {
        path: "/",
        middleware: [segurarQuedaDaRede as never],
        // O aviso guarda o roteador num lugar só: fica em uma aba por teste.
        element: createElement(Fragment, null, avisoDeRede ? createElement(AvisoSemInternet) : null, createElement(Outlet)),
        children: [
          {
            path: "equipe",
            loader: () => {
              if (caiNaReleitura) throw new TypeError("Failed to fetch");
              return { ...dados };
            },
            action: () => resposta,
            element: createElement(Area),
          },
        ],
        hydrateFallbackElement: createElement("p"),
      },
    ],
    { initialEntries: ["/equipe"] },
  );
  const lugar = new No(document, 1, "DIV");
  corpoDaPagina.appendChild(lugar);
  const { createRoot } = await import("react-dom/client");
  const raiz = createRoot(lugar as unknown as Element);
  await act(async () => raiz.render(createElement(RouterProvider, { router: roteador })));
  await act(() => vi.advanceTimersByTimeAsync(0));
  desmontar.push(async () => {
    await act(async () => raiz.unmount());
    roteador.dispose();
  });
  return {
    texto: () => lugar.textContent,
    enviar: async (intencao: string, volta: RetornoDaArea, depois: DadosDaArea | "cai_na_releitura" = naFila) => {
      resposta = volta;
      caiNaReleitura = depois === "cai_na_releitura";
      if (depois !== "cai_na_releitura") dados = depois;
      const formData = new FormData();
      formData.set("intencao", intencao);
      await act(async () => {
        await roteador.navigate("/equipe", { formMethod: "post", formData });
      });
      await act(() => vi.advanceTimersByTimeAsync(0));
    },
  };
}
const passar = (minutos: number) => act(() => vi.advanceTimersByTimeAsync(minutos * 60_000));

describe("duas abas da mesma sessão", () => {
  it("mexer numa vale nas duas: nem aviso nem fechamento na que ficou parada", async () => {
    const a = await abrirAba();
    const b = await abrirAba();
    await passar(26);
    expect(a.texto()).toContain(t.cincoMinutos.titulo);
    expect(b.texto()).toContain(t.cincoMinutos.titulo);

    await a.enviar("continuar", {});
    expect(a.texto()).not.toContain(t.cincoMinutos.titulo);
    expect(b.texto()).not.toContain(t.cincoMinutos.titulo);

    await passar(6); // 32 minutos desde que B abriu, 6 desde o toque em A
    expect(b.texto()).not.toContain(t.fechou.titulo);
    await passar(20);
    expect(b.texto()).toContain(t.cincoMinutos.titulo);
    await passar(6);
    expect(a.texto()).toContain(t.fechou.titulo);
    expect(b.texto()).toContain(t.fechou.titulo);
  });

  it("a que já fechou não reabre com o aviso de outra: a fila não volta sem o servidor", async () => {
    const a = await abrirAba();
    await passar(31);
    expect(a.texto()).toContain(t.fechou.titulo);
    await abrirAba();
    expect(a.texto()).toContain(t.fechou.titulo);
    expect(a.texto()).not.toContain(t.fila.titulo);
  });

  it("sair numa fecha a outra, tira a fila da tela e não deixa voltar com o que chegar depois", async () => {
    const a = await abrirAba();
    const b = await abrirAba();
    expect(b.texto()).toContain(t.fila.grupos.semNinguem);

    await a.enviar("sair", { saiu: true }, { titulo: t.tituloDaAba, tela: "codigo", reenviar: 0 });
    expect(b.texto()).toContain(t.saiu.titulo);
    expect(b.texto()).not.toContain(t.fila.grupos.semNinguem);
    expect(b.texto()).not.toContain(t.fila.titulo);

    // Um pedido que estava no ar e volta com a fila de antes não a traz de volta.
    await b.enviar("continuar", {});
    expect(b.texto()).not.toContain(t.fila.grupos.semNinguem);
    expect(b.texto()).toContain(t.saiu.titulo);
  });

  it("sair sem confirmação não fecha a outra", async () => {
    const a = await abrirAba();
    const b = await abrirAba();
    await a.enviar("sair", { erro: "sair_sem_resposta" });
    expect(b.texto()).toContain(t.fila.grupos.semNinguem);
    expect(b.texto()).not.toContain(t.saiu.titulo);
  });

  it("pelo canal passam só a hora e a saída", async () => {
    const a = await abrirAba();
    await abrirAba();
    await a.enviar("continuar", {});
    await a.enviar("sair", { saiu: true }, { titulo: t.tituloDaAba, tela: "codigo", reenviar: 0 });
    expect(passou.length).toBeGreaterThan(2);
    expect(passou.filter((aviso) => typeof aviso !== "number" && aviso !== "saiu")).toEqual([]);
  });
});

describe("depois de sair", () => {
  it("saiu e a releitura caiu: a confirmação aparece e a fila não", async () => {
    const a = await abrirAba({ avisoDeRede: true });
    await a.enviar("sair", { saiu: true }, "cai_na_releitura");
    expect(a.texto()).toContain(t.saiu.titulo);
    expect(a.texto()).not.toContain(t.fila.titulo);
    expect(a.texto()).not.toContain(t.fila.grupos.semNinguem);
    expect(a.texto()).not.toContain("3E94A1B6");
    await passar(26);
    expect(a.texto()).not.toContain(t.cincoMinutos.titulo);
  });
});

describe("voltar do navegador com a página guardada na memória", () => {
  const evento = (nome: string, persisted: boolean) => Object.assign(new Event(nome), { persisted });

  it("o corpo é escondido antes de a página ser guardada, e a volta recarrega", async () => {
    await abrirAba();
    janelaDaPagina.dispatchEvent(evento("pagehide", false));
    expect((corpoDaPagina as No & { hidden?: boolean }).hidden).toBeFalsy();
    janelaDaPagina.dispatchEvent(evento("pagehide", true));
    expect((corpoDaPagina as No & { hidden?: boolean }).hidden).toBe(true);
    expect(recarregar).not.toHaveBeenCalled();
    janelaDaPagina.dispatchEvent(evento("pageshow", true));
    expect(recarregar).toHaveBeenCalledOnce();
  });
});
