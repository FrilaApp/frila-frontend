/** A área aberta em duas abas do mesmo navegador: o prazo é um só, e sair de uma fecha a outra. */
import { act, createElement, Fragment } from "react";
import { createMemoryRouter, Outlet, RouterProvider, useActionData, useLoaderData } from "react-router";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";

import TelaDaArea from "../app/area/tela";
import { textosDaArea as t } from "../app/area/textos";
import { segurarQuedaDaRede, AvisoSemInternet } from "../app/pwa/sem-internet";
import { avisarFimDaSessao, CANAL_DA_SESSAO } from "../app/pwa/sessao-nas-abas";
import type { DadosDaArea, RetornoDaArea } from "../app/servidor/area/rota";
import { filaNaTela } from "../app/servidor/area/fila";
import { textos } from "../app/textos/pt-BR";
import exemplos from "./area-exemplos.json";
import { criarJanela, No } from "./dom-minimo";

const vista = filaNaTela(exemplos.fila.com_casos.corpo as never, new Date("2026-12-26T17:30:00Z"));
const naFila: DadosDaArea = { titulo: t.tituloDaAba, tela: "fila", fila: vista };
const semCampos = textos.pwa.semCampos;
const naEntrada: DadosDaArea = { titulo: t.tituloDaAba, tela: "codigo", reenviar: 0 };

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
async function abrirAba({ avisoDeRede = false, inicial = naFila } = {}) {
  let dados: DadosDaArea = inicial;
  let resposta: RetornoDaArea | Promise<RetornoDaArea> = {};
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
  const formulario = (intencao: string) => {
    const formData = new FormData();
    formData.set("intencao", intencao);
    return formData;
  };
  return {
    texto: () => lugar.textContent,
    /** Envia e deixa no ar. O que volta é dado depois; "cai" é a rede caindo no meio. */
    comecar: async (intencao: string) => {
      let responder: (volta: RetornoDaArea) => void = () => {};
      let derrubar: (erro: Error) => void = () => {};
      resposta = new Promise<RetornoDaArea>((ok, falha) => {
        responder = ok;
        derrubar = falha;
      });
      let fim: Promise<unknown> = Promise.resolve();
      await act(async () => {
        fim = roteador.navigate("/equipe", { formMethod: "post", formData: formulario(intencao) });
      });
      return async (volta: RetornoDaArea | "cai") => {
        await act(async () => {
          if (volta === "cai") derrubar(new TypeError("Failed to fetch"));
          else responder(volta);
          await fim;
          await vi.advanceTimersByTimeAsync(0);
        });
      };
    },
    /** O clique, sem o envio: o DOM mínimo não dispara eventos, então chama o `onClick` que o React pôs no botão. */
    tocar: async (rotulo: string) => {
      const botao = lugar.todos("BUTTON").find((no) => no.textContent === rotulo);
      const props = Object.entries(botao ?? {}).find(([nome]) => nome.startsWith("__reactProps"))?.[1] as { onClick?: () => void } | undefined;
      if (!props?.onClick) throw new Error(`sem botão "${rotulo}"`);
      await act(async () => {
        props.onClick?.();
        await vi.advanceTimersByTimeAsync(0);
      });
    },
    /** O "voltar" do navegador: a mesma tela pede os dados de novo, sem a resposta do envio. */
    voltar: async (dadosAgora: DadosDaArea) => {
      dados = dadosAgora;
      await act(async () => void (await roteador.navigate("/equipe")));
      await act(() => vi.advanceTimersByTimeAsync(0));
    },
    /** O `submit` que o navegador dispara antes do envio: é por ele que a faixa sabe que formulário foi. */
    marcarEnvio: (semCampos: boolean) =>
      act(async () => {
        const evento = new Event("submit", { cancelable: true });
        Object.defineProperty(evento, "target", { value: { hasAttribute: (nome: string) => semCampos && nome === "data-sem-campos" } });
        janelaDaPagina.dispatchEvent(evento);
      }),
    enviar: async (intencao: string, volta: RetornoDaArea, depois: DadosDaArea | "cai_na_releitura" = naFila) => {
      resposta = volta;
      caiNaReleitura = depois === "cai_na_releitura";
      if (depois !== "cai_na_releitura") dados = depois;
      await act(async () => {
        await roteador.navigate("/equipe", { formMethod: "post", formData: formulario(intencao) });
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

    await a.enviar("sair", { saiu: true }, naEntrada);
    expect(b.texto()).toContain(t.outraAba.titulo);
    expect(b.texto()).not.toContain(t.fila.grupos.semNinguem);
    expect(b.texto()).not.toContain(t.fila.titulo);

    // Um pedido que estava no ar e volta com a fila de antes não a traz de volta.
    await b.enviar("continuar", {});
    expect(b.texto()).not.toContain(t.fila.grupos.semNinguem);
    expect(b.texto()).toContain(t.outraAba.titulo);
  });

  it.each([
    ["NaN", Number.NaN],
    ["infinita", Number.POSITIVE_INFINITY],
    ["enorme", 9e15],
    ["daqui a uma hora", "futuro" as const],
  ])("hora impossível vinda de outra aba (%s) não segura a área aberta", async (_caso, hora) => {
    const a = await abrirAba();
    const intrusa = new Canal(CANAL_DA_SESSAO);
    await act(async () => intrusa.postMessage(hora === "futuro" ? Date.now() + 3_600_000 : hora));
    await passar(31);
    expect(a.texto()).toContain(t.fechou.titulo);
    expect(a.texto()).not.toContain(t.fila.titulo);
  });

  it("uma aba que mostra a tela do código tira a fila das outras: a hora dela não renova a de antes", async () => {
    const a = await abrirAba();
    await abrirAba({ inicial: naEntrada });
    expect(a.texto()).toContain(t.outraAba.titulo);
    expect(a.texto()).not.toContain(t.fila.titulo);
    expect(a.texto()).not.toContain(t.fila.grupos.semNinguem);
    // Não afirma que a pessoa saiu: quem confirma é o servidor, e ele não falou com esta aba.
    expect(a.texto()).not.toContain(t.saiu.titulo);
  });

  it("tocar em Sair tira a fila na hora e avisa as outras, antes de o servidor responder", async () => {
    const a = await abrirAba();
    const b = await abrirAba();
    const fim = await a.comecar("sair");
    expect(a.texto()).toContain(t.saindo);
    expect(a.texto()).not.toContain(t.fila.titulo);
    expect(b.texto()).toContain(t.outraAba.titulo);
    expect(b.texto()).not.toContain(t.fila.titulo);
    await fim({ saiu: true });
    expect(a.texto()).toContain(t.saiu.titulo);
  });

  it.each([
    ["o servidor não respondeu", { erro: "sair_sem_resposta" } as RetornoDaArea],
    ["a conexão caiu no envio", "cai" as const],
  ])("sair sem confirmação (%s): só a caixa de dúvida, sem a fila, nas duas", async (_caso, volta) => {
    const a = await abrirAba({ avisoDeRede: true });
    const b = await abrirAba();
    const fim = await a.comecar("sair");
    await fim(volta);
    expect(a.texto()).toContain(t.sairSemResposta);
    expect(a.texto()).toContain(t.sairDaArea);
    expect(a.texto()).not.toContain(t.saiu.titulo);
    expect(a.texto()).not.toContain(t.fila.titulo);
    expect(b.texto()).toContain(t.outraAba.titulo);
    expect(b.texto()).not.toContain(t.fila.titulo);
    // Uma releitura com a fila, depois, não a traz de volta.
    await a.enviar("continuar", {});
    expect(a.texto()).not.toContain(t.fila.titulo);
  });

  it("sem internet, o envio nem sai, e o toque vale do mesmo jeito", async () => {
    const a = await abrirAba();
    const b = await abrirAba();
    await a.tocar(t.sairDaArea);
    expect(a.texto()).toContain(t.sairSemResposta);
    expect(a.texto()).not.toContain(t.fila.titulo);
    expect(b.texto()).not.toContain(t.fila.titulo);
  });

  it("5: a sessão do Frila que acaba em outra aba tira a fila desta", async () => {
    const a = await abrirAba();
    await act(async () => avisarFimDaSessao());
    expect(a.texto()).toContain(t.outraAba.titulo);
    expect(a.texto()).not.toContain(t.fila.titulo);
  });

  it("pelo canal passam só a hora e a saída", async () => {
    const a = await abrirAba();
    await abrirAba();
    await a.enviar("continuar", {});
    await a.enviar("sair", { saiu: true }, naEntrada);
    expect(passou.length).toBeGreaterThan(2);
    expect(passou.filter((aviso) => typeof aviso !== "number" && aviso !== "saiu")).toEqual([]);
  });
});

describe("o relógio", () => {
  it("o envio que cai no navegador não conta como atividade: o servidor não ouviu", async () => {
    const a = await abrirAba({ avisoDeRede: true });
    await a.enviar("continuar", {});
    await passar(20);
    const fim = await a.comecar("continuar");
    await fim("cai");
    await passar(11);
    expect(a.texto()).toContain(t.fechou.titulo);
  });
});

describe("depois de sair", () => {
  it("voltar no navegador depois da saída confirmada mostra a entrada, e não que a saída ficou sem confirmação", async () => {
    const a = await abrirAba();
    await a.enviar("sair", { saiu: true }, naEntrada);
    await a.voltar(naEntrada);
    expect(a.texto()).toContain(t.pedir.titulo);
    expect(a.texto()).not.toContain(t.sairSemResposta);
    expect(a.texto()).not.toContain(t.fila.grupos.semNinguem);
  });

  it("sem confirmação, voltar continua dizendo que não confirmou", async () => {
    const a = await abrirAba();
    await a.enviar("sair", { erro: "sair_sem_resposta" });
    await a.voltar(naFila);
    expect(a.texto()).toContain(t.sairSemResposta);
    expect(a.texto()).not.toContain(t.fila.grupos.semNinguem);
  });

  it.each([
    ["a rede cai no meio", true, semCampos.rede_caiu],
    ["sem internet, antes de sair", false, semCampos.sem_internet],
  ])("num botão sem nada escrito, %s: a faixa não fala do que foi escrito", async (_caso, comInternet, frase) => {
    vi.stubGlobal("navigator", { onLine: comInternet });
    const a = await abrirAba({ avisoDeRede: true });
    await a.marcarEnvio(true);
    if (comInternet) await (await a.comecar("assumir"))("cai");
    expect(a.texto()).toContain(frase);
    expect(a.texto()).not.toContain("escreveu");
  });

  it.each([
    ["do botão para o formulário com campo", true],
    ["do formulário com campo para o botão", false],
  ])("sem internet, dois envios seguidos, %s: a faixa acompanha o segundo", async (_caso, primeiroSoBotao) => {
    vi.stubGlobal("navigator", { onLine: false });
    const a = await abrirAba({ avisoDeRede: true });
    const frase = (soBotao: boolean) => (soBotao ? semCampos : textos.pwa.semInternet).sem_internet;
    for (const soBotao of [primeiroSoBotao, !primeiroSoBotao]) {
      await a.marcarEnvio(soBotao);
      expect(a.texto()).toContain(frase(soBotao));
      expect(a.texto()).not.toContain(frase(!soBotao));
    }
  });

  it.each([
    ["que foi enviado", true],
    ["barrado sem internet", false],
  ])("envio sem formulário (`fetcher.submit`) conta como com campo, mesmo depois de um botão %s", async (_caso, comInternet) => {
    vi.stubGlobal("navigator", { onLine: comInternet });
    const a = await abrirAba({ avisoDeRede: true });
    await a.marcarEnvio(true);
    if (comInternet) await a.enviar("assumir", {});
    vi.stubGlobal("navigator", { onLine: true });
    await (await a.comecar("passar"))("cai");
    expect(a.texto()).toContain(textos.pwa.semInternet.rede_caiu);
  });

  it("num formulário com campos, a faixa continua dizendo que o que foi escrito ficou", async () => {
    vi.stubGlobal("navigator", { onLine: true });
    const a = await abrirAba({ avisoDeRede: true });
    await a.marcarEnvio(false);
    await (await a.comecar("passar"))("cai");
    expect(a.texto()).toContain(textos.pwa.semInternet.rede_caiu);
  });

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
