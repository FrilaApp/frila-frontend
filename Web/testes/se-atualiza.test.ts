/**
 * A tela se atualiza sozinha: quando lê, quando não lê, o que faz numa falha e o que nunca troca. Roteador e efeitos de
 * verdade, DOM mínimo e relógio de mentira. Dados sintéticos.
 */
import { act, createElement } from "react";
import { createMemoryRouter, Outlet, redirect, RouterProvider, useActionData, useLoaderData } from "react-router";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";

import { criarJanela } from "./dom-minimo";

type Dados = { estado: string; valor: number; incompleta?: boolean; recusada?: boolean; semRepetir?: true; casaId?: string | null };
type Resposta = Dados | "queda" | "painel" | "painel-falha" | "entrar" | "entrar-falha";

type No = { childNodes?: No[]; nodeName?: string; textContent?: string; getAttribute?: (nome: string) => string | null };
/** O endereço do link com este texto, no DOM mínimo. */
function ligacaoDe(no: No, rotulo: string): string | undefined {
  if (no.nodeName === "A" && no.textContent === rotulo) return no.getAttribute?.("href") ?? undefined;
  for (const filho of no.childNodes ?? []) {
    const achado = ligacaoDe(filho, rotulo);
    if (achado !== undefined) return achado;
  }
  return undefined;
}

async function web({ aCada, respostas, primeira: aPrimeira }: { aCada?: number; respostas?: () => Resposta | Promise<Resposta>; primeira?: Partial<Dados> } = {}) {
  const { useSeAtualiza, segurarReleitura } = await import("../app/pwa/se-atualiza");
  const { AvisoDeInformacaoAntiga } = await import("../app/componentes/aviso-de-informacao-antiga");
  const { janela, documento, corpo, aba, focar } = criarJanela("https://frilabr.com/app/tela", () => {});
  let ativo: unknown = corpo;
  const campos: Array<Record<string, unknown>> = [];
  Object.defineProperty(documento, "activeElement", { get: () => ativo });
  let confirmacaoAberta = false;
  Object.assign(documento, { querySelectorAll: () => campos });
  const procurar = documento.querySelector.bind(documento);
  Object.assign(documento, { querySelector: (seletor: string) => (seletor === "main details[open] form" ? (confirmacaoAberta ? {} : null) : procurar(seletor)) });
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
  let conta = "conta-a";
  let soltar: () => void = () => {};
  let naTela: Dados | undefined;
  function Tela() {
    const dados = useLoaderData() as Dados;
    naTela = dados;
    useSeAtualiza({ envio: useActionData(), aCada });
    return createElement("p", null, String(dados.valor));
  }
  function Raiz() {
    return createElement("div", null, createElement(AvisoDeInformacaoAntiga), createElement(Outlet));
  }
  const rota = createMemoryRouter(
    [
      {
        id: "root",
        path: "/",
        middleware: [segurarReleitura as never],
        loader: () => ({ conta }),
        element: createElement(Raiz),
        children: [
          {
            id: "tela",
            path: "tela",
            element: createElement(Tela),
            action: ({ request }) => (request.url.includes("duvida") ? { duvida: true } : new Promise<null>((ok) => (soltar = () => ok(null)))),
            loader: async () => {
              leituras++;
              if (primeira) {
                primeira = false;
                return { estado: "ok", valor: 1, casaId: "casa-1", ...aPrimeira };
              }
              const resposta = await ler();
              if (resposta === "queda") throw new TypeError("Failed to fetch");
              if (resposta === "painel") throw redirect("/painel");
              if (resposta === "painel-falha") throw redirect("/painel?falha=1");
              if (resposta === "entrar") throw redirect("/entrar");
              if (resposta === "entrar-falha") throw redirect("/entrar?falha=1");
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
    texto: () => corpo.textContent,
    ligacao: (rotulo: string) => ligacaoDe(corpo, rotulo),
    trocarDeConta: () => (conta = "conta-b"),
    abrirConfirmacao: (aberta: boolean) => (confirmacaoAberta = aberta),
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
    ["rede caída", "queda"],
    ["casas que não deu para ler agora", "painel-falha"],
    ["parte da leitura sem vir", { estado: "ok", valor: 0, incompleta: true, casaId: "casa-1" }],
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

/** Uma leitura que só responde quando o teste manda. */
function segurada() {
  let soltar: (resposta: Resposta) => void = () => {};
  const promessa = new Promise<Resposta>((ok) => (soltar = ok));
  return { ler: () => promessa, soltar: (resposta: Resposta) => act(async () => soltar(resposta)) };
}
const CAMPO = { tagName: "INPUT", type: "text" };

describe("sessão, conta e acesso vêm antes do que a pessoa está fazendo", () => {
  it("o campo ganhou o foco com a leitura no ar: a mesma conta deixa a tela como está", async () => {
    const leitura = segurada();
    const w = await web({ respostas: leitura.ler });
    await w.passar(60_000);
    w.digitar(CAMPO);
    await leitura.soltar({ estado: "ok", valor: 5, casaId: "casa-1" });
    expect(w.valor()).toBe(1);
    await w.fechar();
  });

  it.each<[string, Resposta]>([
    ["a sessão venceu", "entrar"],
    ["a casa perdeu o vínculo e o servidor desviou", "painel"],
  ])("o mesmo, e %s: a tela sai", async (_caso, resposta) => {
    const leitura = segurada();
    const w = await web({ respostas: leitura.ler });
    await w.passar(60_000);
    w.digitar(CAMPO);
    await leitura.soltar(resposta);
    expect(w.caminho()).toBe(resposta === "entrar" ? "/entrar" : "/painel");
    await w.fechar();
  });

  it("o mesmo, e a conta do navegador passou a ser outra: o que veio aparece, para a aba sair", async () => {
    const leitura = segurada();
    const w = await web({ respostas: leitura.ler });
    w.trocarDeConta();
    await w.passar(60_000);
    w.digitar(CAMPO);
    await leitura.soltar({ estado: "ok", valor: 5, casaId: "casa-1" });
    expect(w.valor()).toBe(5);
    await w.fechar();
  });

  it.each<[string, Resposta]>([
    ["uma parte foi recusada", { estado: "ok", valor: 5, recusada: true, casaId: "casa-1" }],
    ["uma parte foi recusada e outra não veio", { estado: "ok", valor: 5, recusada: true, incompleta: true, casaId: "casa-1" }],
    ["sem permissão", { estado: "sem_permissao", valor: 5 }],
    ["sem casa", { estado: "sem_casa", valor: 5 }],
    ["outra casa no lugar", { estado: "ok", valor: 5, casaId: "casa-2" }],
  ])("o mesmo, e a leitura diz %s: a tela antiga sai", async (_caso, resposta) => {
    const leitura = segurada();
    const w = await web({ respostas: leitura.ler });
    await w.passar(60_000);
    w.digitar(CAMPO);
    await leitura.soltar(resposta);
    expect(w.valor()).toBe(5);
    await w.fechar();
  });

  it.each([403, 404])("a lista recusada (%i), sem nada em foco, também vai à tela", async (status) => {
    const estado = status === 403 ? "sem_permissao" : "nao_encontrada";
    const w = await web({ respostas: () => ({ estado, valor: 5, recusada: true, casaId: "casa-1" }) });
    await w.passar(60_000);
    expect([w.valor(), w.texto().includes("Não foi possível atualizar")]).toEqual([5, false]);
    await w.fechar();
  });

  const recusa = (valor: number): Resposta => ({ estado: "ok", valor, recusada: true, casaId: "casa-1" });

  it.each<[string, Partial<Dados>, Resposta]>([
    ["já recusada na tela, e agora sem a lista", { recusada: true }, { estado: "indisponivel", valor: 5, recusada: true }],
    ["já recusada na tela, e o mesmo de novo", { recusada: true }, recusa(5)],
    ["recusada e pela metade", {}, { estado: "ok", valor: 5, recusada: true, incompleta: true, casaId: "casa-1" }],
  ])("%s: vai à tela na hora, com a pessoa escrevendo", async (_caso, primeira, lida) => {
    const leitura = segurada();
    const w = await web({ primeira, respostas: leitura.ler });
    await w.passar(60_000);
    w.digitar(CAMPO);
    await leitura.soltar(lida);
    expect(w.valor()).toBe(5);
    await w.fechar();
  });

  it("depois de uma recusa a tela para de se atualizar, até a pessoa navegar", async () => {
    let resposta = recusa(5);
    const w = await web({ respostas: () => resposta });
    await w.passar(60_000);
    expect(w.leituras()).toBe(1);
    resposta = { estado: "ok", valor: 9, casaId: "casa-1" };
    await w.passar(600_000);
    await w.tocar();
    await w.focar();
    await w.internet(true);
    expect([w.leituras(), w.valor()]).toEqual([1, 5]);
    await act(async () => void (await w.rota.navigate("/painel")));
    await act(async () => void (await w.rota.navigate("/tela")));
    const aoVoltar = w.leituras();
    await w.passar(60_000);
    expect(w.leituras()).toBe(aoVoltar + 1);
    await w.fechar();
  });

  it("parada por recusa, a tela diz que parou e oferece recarregar, até a pessoa sair dela", async () => {
    const PAROU = "Esta tela parou de se atualizar.";
    const w = await web({ respostas: () => recusa(5) });
    expect(w.texto()).not.toContain(PAROU);
    await w.passar(60_000);
    expect([w.texto().includes(PAROU), w.texto().includes("Não foi possível atualizar"), w.ligacao("Recarregar")]).toEqual([true, false, "/tela"]);
    await w.passar(600_000);
    expect(w.texto()).toContain(PAROU);
    await act(async () => void (await w.rota.navigate("/painel")));
    expect(w.texto()).not.toContain(PAROU);
    await w.fechar();
  });

  it("a marca de falha só vale no desvio para o painel", async () => {
    const w = await web({ respostas: () => "entrar-falha" });
    await w.passar(60_000);
    expect(w.caminho()).toBe("/entrar");
    await w.fechar();
  });

  it("perdeu o vínculo, sem nada em foco: segue para o painel", async () => {
    const w = await web({ respostas: () => "painel" });
    await w.passar(60_000);
    expect(w.caminho()).toBe("/painel");
    await w.fechar();
  });
});

describe("o limite sem toque vale também na hora de ler", () => {
  it("falhas seguidas não passam do limite; um toque retoma", async () => {
    const w = await web({ respostas: () => "queda" });
    await w.passar(1_020_000);
    expect(w.leituras()).toBe(4);
    await w.tocar();
    expect(w.leituras()).toBe(5);
    await w.fechar();
  });

  it("a internet que volta depois do limite não é um toque", async () => {
    const w = await web();
    await w.internet(false);
    await w.passar(1_000_000);
    await w.internet(true);
    expect(w.leituras()).toBe(0);
    await w.fechar();
  });
});

describe("informação antiga à vista", () => {
  const FRASE = "Não foi possível atualizar. O que aparece aqui pode estar desatualizado.";

  it("depois de falha diz de quando é a informação, até a próxima leitura completa", async () => {
    vi.setSystemTime(new Date("2026-11-20T17:32:00.000Z"));
    let falha = true;
    const w = await web({ respostas: () => (falha ? "queda" : { estado: "ok", valor: 7, casaId: "casa-1" }) });
    expect(w.texto()).not.toContain(FRASE);
    await w.passar(60_000);
    expect(w.texto()).toContain(`${FRASE} Informação das 14:32.`);
    falha = false;
    await w.passar(120_000);
    expect(w.texto()).not.toContain(FRASE);
    await w.fechar();
  });

  it("o aviso traz o caminho para recarregar a mesma tela", async () => {
    const w = await web({ respostas: () => "queda" });
    expect(w.ligacao("Recarregar")).toBeUndefined();
    await w.passar(60_000);
    expect(w.ligacao("Recarregar")).toBe("/tela");
    await w.fechar();
  });

  it("sem internet na hora de ler, também", async () => {
    const w = await web();
    await w.internet(false);
    await w.passar(60_000);
    expect(w.texto()).toContain(FRASE);
    await w.internet(true);
    expect(w.texto()).not.toContain(FRASE);
    await w.fechar();
  });

  const HORA = (instante: string) => `${FRASE} Informação das ${instante}.`;

  it("completa, falha, parcial, falha e recuperação: a hora é a da última completa até outra chegar", async () => {
    vi.setSystemTime(new Date("2026-11-20T17:00:00.000Z"));
    let resposta: Resposta = { estado: "ok", valor: 2, casaId: "casa-1" };
    const w = await web({ respostas: () => resposta });
    // Completa, às 14:01.
    await w.passar(60_000);
    expect([w.valor(), w.texto().includes(FRASE)]).toEqual([2, false]);
    const passos: Array<[Resposta, number]> = [
      ["queda", 60_000],
      [{ estado: "ok", valor: 3, incompleta: true, casaId: "casa-1" }, 120_000],
      [{ estado: "indisponivel", valor: 4 }, 240_000],
    ];
    for (const [lida, espera] of passos) {
      resposta = lida;
      await w.passar(espera);
      expect([w.valor(), w.texto().includes(HORA("14:01"))]).toEqual([2, true]);
    }
    resposta = { estado: "ok", valor: 9, casaId: "casa-1" };
    await w.passar(300_000);
    expect([w.valor(), w.texto().includes(FRASE)]).toEqual([9, false]);
    await w.fechar();
  });

  it("a primeira leitura da tela já veio pela metade: só uma completa a troca, e não há hora a dizer", async () => {
    let resposta: Resposta = { estado: "ok", valor: 2, incompleta: true, casaId: "casa-1" };
    const w = await web({ primeira: { incompleta: true }, respostas: () => resposta });
    await w.passar(60_000);
    expect(w.valor()).toBe(1);
    expect(w.texto()).toContain(FRASE);
    expect(w.texto()).not.toContain("Informação das");
    resposta = { estado: "ok", valor: 7, casaId: "casa-1" };
    await w.passar(120_000);
    expect([w.valor(), w.texto().includes(FRASE)]).toEqual([7, false]);
    await w.fechar();
  });

  it("trocando de tela, o aviso sai", async () => {
    const w = await web({ respostas: () => "queda" });
    await w.passar(60_000);
    await act(async () => void (await w.rota.navigate("/painel")));
    expect(w.texto()).not.toContain(FRASE);
    await w.fechar();
  });
});

describe("o que está sendo usado não some", () => {
  const botao = (peloTeclado: boolean) => ({ tagName: "BUTTON", matches: (seletor: string) => seletor !== ":focus-visible" || peloTeclado });

  it("botão em foco pelo teclado: não lê", async () => {
    const w = await web();
    w.digitar(botao(true));
    await w.passar(180_000);
    expect(w.leituras()).toBe(0);
    await w.fechar();
  });

  it("botão tocado, sem foco visível: lê, para a porta continuar vendo a chegada", async () => {
    const w = await web();
    w.digitar(botao(false));
    await w.passar(60_000);
    expect(w.leituras()).toBe(1);
    await w.fechar();
  });

  it("confirmação aberta: não lê; fechada, volta", async () => {
    const w = await web();
    w.abrirConfirmacao(true);
    await w.passar(180_000);
    expect(w.leituras()).toBe(0);
    w.abrirConfirmacao(false);
    await w.passar(60_000);
    expect(w.leituras()).toBe(1);
    await w.fechar();
  });

  it("o foco chegou a um botão com a leitura no ar: a tela fica", async () => {
    const leitura = segurada();
    const w = await web({ respostas: leitura.ler });
    await w.passar(60_000);
    w.digitar(botao(true));
    await leitura.soltar({ estado: "ok", valor: 5, casaId: "casa-1" });
    expect(w.valor()).toBe(1);
    await w.fechar();
  });
});
