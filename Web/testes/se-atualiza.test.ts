/**
 * A tela se atualiza sozinha: quando lê, quando não lê, o que faz numa falha e o que nunca troca. Roteador e efeitos de
 * verdade, DOM mínimo e relógio de mentira. Dados sintéticos.
 */
import { act, createElement } from "react";
import { createMemoryRouter, Outlet, redirect, RouterProvider, useActionData, useLoaderData } from "react-router";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";

import { criarJanela } from "./dom-minimo";

type Dados = { estado: string; valor: number; incompleta?: boolean; semRepetir?: true };
type Resposta = Dados | "queda" | "painel" | "entrar";

async function web({ aCada, respostas }: { aCada?: number; respostas?: () => Resposta } = {}) {
  const { useSeAtualiza, segurarReleitura } = await import("../app/pwa/se-atualiza");
  const { janela, documento, corpo, aba, focar } = criarJanela("https://frilabr.com/app/tela", () => {});
  let ativo: unknown = corpo;
  const campos: Array<Record<string, unknown>> = [];
  Object.defineProperty(documento, "activeElement", { get: () => ativo });
  Object.assign(documento, { querySelectorAll: () => campos });
  let comInternet = true;
  vi.stubGlobal("window", janela);
  vi.stubGlobal("document", documento);
  vi.stubGlobal("navigator", { userAgent: "node", get onLine() { return comInternet; } });
  vi.stubGlobal("IS_REACT_ACT_ENVIRONMENT", true);
  vi.stubGlobal("HTMLIFrameElement", janela.HTMLIFrameElement);
  let leituras = 0;
  let valor = 1;
  const ler = respostas ?? (() => ({ estado: "ok", valor: ++valor }) as Resposta);
  let primeira = true;
  let soltar: () => void = () => {};
  let naTela: Dados | undefined;
  function Tela() {
    const dados = useLoaderData() as Dados;
    naTela = dados;
    useSeAtualiza({ envio: useActionData(), aCada, incompleta: (d: unknown) => Boolean((d as Dados).incompleta) });
    return createElement("p", null, String(dados.valor));
  }
  const rota = createMemoryRouter(
    [
      {
        path: "/",
        middleware: [segurarReleitura as never],
        element: createElement(Outlet),
        children: [
          {
            id: "tela",
            path: "tela",
            element: createElement(Tela),
            action: ({ request }) => (request.url.includes("duvida") ? { duvida: true } : new Promise<null>((ok) => (soltar = () => ok(null)))),
            loader: () => {
              leituras++;
              if (primeira) {
                primeira = false;
                return { estado: "ok", valor: 1 };
              }
              const resposta = ler();
              if (resposta === "queda") throw new TypeError("Failed to fetch");
              if (resposta === "painel") throw redirect("/painel");
              if (resposta === "entrar") throw redirect("/entrar");
              return resposta;
            },
          },
          { path: "painel", element: createElement("p", null, "painel") },
          { path: "entrar", element: createElement("p", null, "entrar") },
        ],
      },
    ],
    { initialEntries: ["/tela"] },
  );
  const { createRoot } = await import("react-dom/client");
  const raiz = createRoot(corpo as unknown as Element);
  await act(async () => raiz.render(createElement(RouterProvider, { router: rota })));
  const passar = (ms: number) => act(async () => void (await vi.advanceTimersByTimeAsync(ms)));
  return {
    rota,
    passar,
    campos,
    leituras: () => leituras - 1,
    valor: () => naTela?.valor,
    caminho: () => rota.state.location.pathname,
    digitar: (campo: unknown) => (ativo = campo),
    internet: (tem: boolean) => act(async () => {
      comInternet = tem;
      janela.dispatchEvent(new Event(tem ? "online" : "offline"));
    }),
    verOuEsconder: (visivel: boolean) => act(async () => {
      aba.visivel = visivel;
      documento.dispatchEvent(new Event("visibilitychange"));
    }),
    focar: () => act(async () => focar(true)),
    tocar: () => act(async () => void janela.dispatchEvent(new Event("pointerdown"))),
    enviar: (caminho = "/tela") => act(async () => void rota.navigate(caminho, { formMethod: "post", formData: new FormData() })),
    soltar: () => act(async () => soltar()),
    fechar: () => act(async () => raiz.unmount()),
  };
}

beforeEach(() => {
  vi.resetModules();
  vi.useFakeTimers();
});
afterEach(() => {
  vi.useRealTimers();
  vi.unstubAllGlobals();
});

describe("quando relê", () => {
  it("de minuto em minuto com a aba à vista, uma leitura de cada vez", async () => {
    const w = await web();
    await w.passar(59_000);
    expect(w.leituras()).toBe(0);
    await w.passar(1_000);
    expect(w.leituras()).toBe(1);
    expect(w.valor()).toBe(2);
    await w.passar(120_000);
    expect(w.leituras()).toBe(3);
    await w.fechar();
  });

  it("no intervalo da tela, quando ela pede outro", async () => {
    const w = await web({ aCada: 30_000 });
    await w.passar(90_000);
    expect(w.leituras()).toBe(3);
    await w.fechar();
  });

  it("aba escondida não chama o servidor; ao voltar, lê na hora se já passaram 30 segundos", async () => {
    const w = await web();
    await w.verOuEsconder(false);
    await w.passar(600_000);
    expect(w.leituras()).toBe(0);
    await w.verOuEsconder(true);
    expect(w.leituras()).toBe(1);
    await w.fechar();
  });

  it("voltar ao foco respeita os 30 segundos desde a leitura anterior", async () => {
    const w = await web();
    await w.passar(29_000);
    await w.focar();
    expect(w.leituras()).toBe(0);
    await w.passar(1_000);
    await w.focar();
    await w.focar();
    expect(w.leituras()).toBe(1);
    await w.fechar();
  });

  it("sem internet não tenta; quando ela volta, lê", async () => {
    const w = await web();
    await w.internet(false);
    await w.passar(300_000);
    expect(w.leituras()).toBe(0);
    await w.internet(true);
    expect(w.leituras()).toBe(1);
    await w.fechar();
  });

  it("quinze minutos sem ninguém tocar: para; um toque retoma", async () => {
    const w = await web();
    await w.passar(900_000);
    const ate = w.leituras();
    expect(ate).toBeGreaterThanOrEqual(14);
    await w.passar(600_000);
    expect(w.leituras()).toBe(ate);
    await w.tocar();
    expect(w.leituras()).toBe(ate + 1);
    await w.fechar();
  });

  it("saindo da tela, para de ler", async () => {
    const w = await web();
    await act(async () => void (await w.rota.navigate("/painel")));
    await w.passar(600_000);
    expect(w.leituras()).toBe(0);
    await w.fechar();
  });
});

describe("o que ela não troca", () => {
  it.each([
    ["o foco num campo", { tagName: "INPUT", type: "text" }],
    ["o foco numa caixa de texto", { tagName: "TEXTAREA" }],
  ])("com %s, não lê; saindo dele, volta a ler", async (_caso, campo) => {
    const w = await web();
    w.digitar(campo);
    await w.passar(180_000);
    expect(w.leituras()).toBe(0);
    w.digitar(null);
    await w.passar(60_000);
    expect(w.leituras()).toBe(1);
    await w.fechar();
  });

  it.each([
    ["texto digitado", { type: "text", value: "a", defaultValue: "" }],
    ["caixa marcada", { type: "checkbox", checked: true, defaultChecked: false }],
    ["escolha trocada", { type: "select-one", selectedIndex: 1, options: [{ defaultSelected: false }, { defaultSelected: false }] }],
    ["campo com recusa a corrigir", { type: "text", value: "a", defaultValue: "a", "aria-invalid": "true" }],
    ["arquivo escolhido", { type: "file", value: "c:/foto.jpg", defaultValue: "" }],
  ])("com %s na tela, não lê", async (_caso, campo) => {
    const w = await web();
    w.campos.push({ getAttribute: (nome: string) => (campo as Record<string, unknown>)[nome] ?? null, ...campo });
    await w.passar(180_000);
    expect(w.leituras()).toBe(0);
    await w.fechar();
  });

  it.each([
    ["campo intocado", { type: "text", value: "a", defaultValue: "a" }],
    ["escolha na primeira opção, sem marca de padrão", { type: "select-one", selectedIndex: 0, options: [{ defaultSelected: false }] }],
    ["campo escondido", { type: "hidden", value: "novo", defaultValue: "" }],
  ])("com %s, lê", async (_caso, campo) => {
    const w = await web();
    w.campos.push({ getAttribute: () => null, ...campo });
    await w.passar(60_000);
    expect(w.leituras()).toBe(1);
    await w.fechar();
  });

  it("com um envio no ar, não lê, e não o repete", async () => {
    const w = await web();
    await w.enviar();
    await w.passar(180_000);
    expect(w.leituras()).toBe(0);
    await w.soltar();
    await w.fechar();
  });

  it("com um envio em dúvida na tela, não lê: a chave contra repetição é a da leitura que está ali", async () => {
    const w = await web();
    await w.enviar("/tela?duvida");
    const depoisDoEnvio = w.leituras();
    await w.passar(300_000);
    expect(w.leituras()).toBe(depoisDoEnvio);
    await w.fechar();
  });
});

describe("quando a leitura falha", () => {
  const BOM: Dados = { estado: "ok", valor: 1 };

  it.each<[string, Resposta]>([
    ["servidor indisponível", { estado: "indisponivel", valor: 0 }],
    ["parte da leitura sem vir", { estado: "ok", valor: 0, incompleta: true }],
    ["rede caída", "queda"],
    ["desvio para o painel", "painel"],
  ])("%s: fica o que estava na tela, e a espera dobra", async (_caso, resposta) => {
    const w = await web({ respostas: () => resposta });
    await w.passar(60_000);
    expect(w.leituras()).toBe(1);
    expect(w.valor()).toBe(BOM.valor);
    expect(w.caminho()).toBe("/tela");
    await w.passar(119_000);
    expect(w.leituras()).toBe(1);
    await w.passar(1_000);
    expect(w.leituras()).toBe(2);
    await w.passar(240_000);
    expect(w.leituras()).toBe(3);
    await w.passar(300_000);
    expect(w.leituras()).toBe(4);
    await w.fechar();
  });

  it("voltando a responder, a espera volta ao normal e a tela se atualiza", async () => {
    let falha = true;
    const w = await web({ respostas: () => (falha ? { estado: "indisponivel", valor: 0 } : { estado: "ok", valor: 7 }) });
    await w.passar(60_000);
    falha = false;
    await w.passar(120_000);
    expect(w.valor()).toBe(7);
    const ate = w.leituras();
    await w.passar(60_000);
    expect(w.leituras()).toBe(ate + 1);
    await w.fechar();
  });

  it("sessão encerrada: segue para entrar, como em qualquer troca de tela", async () => {
    const w = await web({ respostas: () => "entrar" });
    await w.passar(60_000);
    expect(w.caminho()).toBe("/entrar");
    await w.fechar();
  });

  it("uma parte recusada com a leitura principal boa: continua lendo", async () => {
    const w = await web({ respostas: () => ({ estado: "ok", valor: 9, semRepetir: true }) });
    await w.passar(120_000);
    expect(w.leituras()).toBe(2);
    await w.fechar();
  });

  it("recusa que repetir não muda: mostra e para de ler", async () => {
    const w = await web({ respostas: () => ({ estado: "conta_suspensa", valor: 9, semRepetir: true }) });
    await w.passar(60_000);
    expect(w.valor()).toBe(9);
    await w.passar(600_000);
    expect(w.leituras()).toBe(1);
    await w.fechar();
  });
});
