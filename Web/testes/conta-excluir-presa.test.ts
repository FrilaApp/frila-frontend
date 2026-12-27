/**
 * Minha conta: cada botão só muda com o seu formulário, e a página não fica presa quando a janela da Apple (Safari)
 * fecha sem sair dela. Dados sintéticos.
 */
import { act, createElement, type ComponentType } from "react";
import { renderToStaticMarkup } from "react-dom/server";
import { createMemoryRouter, redirect, RouterProvider, useActionData, useLoaderData } from "react-router";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";

import { avisandoIdaAApple, envioDaConta, ESPERA_COM_FOCO_DE_VOLTA_MS, ESPERA_SEM_SINAL_MS, vigiarIdaAApple } from "../app/componentes/ida-a-apple";
import MinhaConta, { clientAction } from "../app/rotas/conta/dados";
import { contaDados } from "../app/textos/conta-dados";
import { textos } from "../app/textos/pt-BR";
import { criarJanela } from "./dom-minimo";

vi.mock("cloudflare:workers", () => ({ env: {} }));

const t = contaDados;
const dados = { exportar: null, voltaDaApple: null, sessaoMudou: false, tela: "prova", comApple: true };
const formulario = (campos: Record<string, string>) => {
  const f = new FormData();
  for (const [nome, valor] of Object.entries(campos)) f.set(nome, valor);
  return f;
};

/** A página com o envio no ar (a resposta nunca chega), como o navegador a vê. */
async function paginaEnviando(campos: Record<string, string> | null, para = "/conta") {
  const Tela = MinhaConta as unknown as ComponentType<never>;
  const pendente = () => new Promise<never>(() => undefined);
  const roteador = createMemoryRouter(
    [
      { id: "conta", path: "/conta", loader: () => dados, action: pendente, element: createElement(Tela, { loaderData: dados } as never) },
      { id: "outra", path: "/outra", loader: pendente, action: pendente, element: null },
    ],
    { initialEntries: ["/conta"], hydrationData: { loaderData: { conta: dados } } },
  );
  void (campos ? roteador.navigate(para, { formMethod: "post", formData: formulario(campos) }) : roteador.navigate(para));
  await vi.waitFor(() => expect(roteador.state.navigation.state).not.toBe("idle"));
  const html = renderToStaticMarkup(createElement(RouterProvider, { router: roteador }));
  roteador.dispose();
  return { html, desligados: [...html.matchAll(/<button[^>]*disabled=""[^>]*>([^<]*)/g)].map((achado) => achado[1]) };
}

describe("cada botão só muda com o seu formulário", () => {
  it("excluindo a conta: \"Sair de todos os dispositivos\" não muda nem trava", async () => {
    const { html, desligados } = await paginaEnviando({ tela: "prova", ciente: "sim" });
    expect(desligados).toEqual([t.excluir.excluindo]);
    expect(html).toContain(t.dispositivos.botao);
    expect(html).not.toContain(t.dispositivos.encerrando);
  });

  it("encerrando as sessões: \"Excluir\" não muda nem trava", async () => {
    const { html, desligados } = await paginaEnviando({ intencao: "revogar_dispositivos" });
    expect(desligados).toEqual([t.dispositivos.encerrando]);
    expect(html).toContain(t.excluir.botao);
    expect(html).not.toContain(t.excluir.excluindo);
  });

  it.each([
    ["sair", { x: "1" }],
    ["abrir um link", null],
  ])("%s: nenhum dos dois muda", async (_nome, campos) => {
    const { html, desligados } = await paginaEnviando(campos, "/outra");
    expect(desligados).toEqual([]);
    expect(html).toContain(t.excluir.botao);
    expect(html).toContain(t.dispositivos.botao);
  });
});

describe("a página não fica presa depois da ida à Apple", () => {
  const APPLE = "https://appleid.apple.com/auth/authorize?state=x";
  let janela: EventTarget & { location: { href: string; origin: string } };
  let documento: { hasFocus: () => boolean; visibilityState: DocumentVisibilityState };
  let comFoco: boolean;
  const aoFicar = vi.fn();
  let parar: () => void;

  beforeEach(() => {
    vi.useFakeTimers();
    comFoco = true;
    janela = Object.assign(new EventTarget(), { location: { href: "https://frilabr.com/app/conta", origin: "https://frilabr.com" } });
    documento = { hasFocus: () => comFoco, visibilityState: "visible" };
    vi.stubGlobal("window", janela);
    aoFicar.mockReset();
    parar = vigiarIdaAApple(janela as unknown as Window, documento, aoFicar);
  });
  afterEach(() => {
    parar();
    vi.unstubAllGlobals();
    vi.useRealTimers();
  });

  const ir = async (destino: string) => {
    const resposta = redirect(destino);
    await expect(avisandoIdaAApple(() => Promise.reject(resposta as unknown as Error))).rejects.toBe(resposta);
  };
  const foco = (tem: boolean) => {
    comFoco = tem;
    janela.dispatchEvent(new Event(tem ? "focus" : "blur"));
  };

  it("janela cancelada: com ela aberta espera; o foco volta e, em 3 s, a página é liberada uma vez", async () => {
    await ir(APPLE);
    foco(false);
    vi.advanceTimersByTime(10 * 60_000);
    expect(aoFicar).not.toHaveBeenCalled();
    foco(true);
    vi.advanceTimersByTime(ESPERA_COM_FOCO_DE_VOLTA_MS - 1);
    expect(aoFicar).not.toHaveBeenCalled();
    vi.advanceTimersByTime(1);
    expect(aoFicar).toHaveBeenCalledTimes(1);
    foco(true);
    vi.advanceTimersByTime(60_000);
    expect(aoFicar).toHaveBeenCalledTimes(1);
  });

  it("janela que não toma o foco, ou que nem abre: o tempo libera", async () => {
    await ir(APPLE);
    vi.advanceTimersByTime(ESPERA_SEM_SINAL_MS - 1);
    expect(aoFicar).not.toHaveBeenCalled();
    vi.advanceTimersByTime(1);
    expect(aoFicar).toHaveBeenCalledTimes(1);
  });

  it("página fora de vista: o tempo não libera; só depois que ela volta à vista e ao foco", async () => {
    await ir(APPLE);
    documento.visibilityState = "hidden";
    vi.advanceTimersByTime(10 * 60_000);
    expect(aoFicar).not.toHaveBeenCalled();
    documento.visibilityState = "visible";
    foco(true);
    vi.advanceTimersByTime(ESPERA_COM_FOCO_DE_VOLTA_MS);
    expect(aoFicar).toHaveBeenCalledTimes(1);
  });

  it("rede lenta no Chrome: aos 19 s, com a Apple ainda carregando, nada aparece", async () => {
    await ir(APPLE);
    vi.advanceTimersByTime(19_000);
    expect(aoFicar).not.toHaveBeenCalled();
  });

  it("página que volta guardada pelo Voltar é liberada na hora; a primeira exibição não conta", async () => {
    const mostrar = (persisted: boolean) => janela.dispatchEvent(Object.assign(new Event("pageshow"), { persisted }));
    mostrar(true);
    await ir(APPLE);
    mostrar(false);
    expect(aoFicar).not.toHaveBeenCalled();
    mostrar(true);
    expect(aoFicar).toHaveBeenCalledTimes(1);
  });

  it("sem ida à Apple nada é liberado: exclusão direta, resposta com erro ou troca de aba no meio", async () => {
    await ir("/entrar");
    expect(await avisandoIdaAApple(() => Promise.resolve({ falha: "indisponivel" }))).toEqual({ falha: "indisponivel" });
    foco(false);
    foco(true);
    vi.advanceTimersByTime(60_000);
    expect(aoFicar).not.toHaveBeenCalled();
  });

  it("liberada: os botões voltam e o aviso aparece; um envio novo trava de novo só o seu", () => {
    const envio = formulario({ tela: "prova", ciente: "sim" });
    expect(envioDaConta(envio, null)).toEqual({ excluindo: true, encerrando: false, ficouNaPagina: false });
    expect(envioDaConta(envio, envio)).toEqual({ excluindo: false, encerrando: false, ficouNaPagina: true });
    expect(envioDaConta(formulario({ tela: "prova" }), envio)).toEqual({ excluindo: true, encerrando: false, ficouNaPagina: false });
    expect(envioDaConta(undefined, envio)).toEqual({ excluindo: false, encerrando: false, ficouNaPagina: false });
    expect(envioDaConta(undefined, null)).toEqual({ excluindo: false, encerrando: false, ficouNaPagina: false });
  });

  it("o aviso diz que a conta não foi excluída e que dá para tentar de novo", () => {
    expect(t.excluir.janelaDaAppleFechou).toMatch(/NÃO foi excluída.*tentar de novo/);
  });
});

/** A página montada no React, com o roteador, a `clientAction` e o efeito de verdade; só o servidor é de mentira. */
describe("a tela, quando a janela da Apple fecha", () => {
  const APPLE = "https://appleid.apple.com/auth/authorize?state=x";
  let desmontar: () => Promise<void>;
  afterEach(async () => {
    await desmontar();
    vi.unstubAllGlobals();
    vi.useRealTimers();
  });

  async function abrir(carregado: Record<string, unknown> = dados) {
    vi.useFakeTimers();
    const saidas: string[] = [];
    const { janela, documento, corpo, aba, focar } = criarJanela("https://frilabr.com/conta", (destino) => saidas.push(destino));
    vi.stubGlobal("window", janela);
    vi.stubGlobal("document", documento);
    vi.stubGlobal("IS_REACT_ACT_ENVIRONMENT", true);
    const { createRoot } = await import("react-dom/client");
    let servidor: () => Promise<unknown> = () => Promise.reject(redirect(APPLE) as unknown as Error);
    const roteador = createMemoryRouter(
      [
        {
          id: "conta",
          path: "/conta",
          loader: () => carregado,
          action: () => clientAction({ serverAction: () => servidor() } as never) as Promise<unknown>,
          Component: function Conta() {
            return createElement(MinhaConta as unknown as ComponentType<never>, { loaderData: useLoaderData(), actionData: useActionData() } as never);
          },
        },
      ],
      { initialEntries: ["/conta"], hydrationData: { loaderData: { conta: carregado } } },
    );
    const raiz = createRoot(corpo as unknown as Element);
    await act(async () => raiz.render(createElement(RouterProvider, { router: roteador })));
    desmontar = async () => {
      await act(async () => raiz.unmount());
      roteador.dispose();
    };
    const passar = (ms: number) => act(async () => void (await vi.advanceTimersByTimeAsync(ms)));
    return {
      saidas,
      aba,
      passar,
      excluir: () => act(async () => void (await roteador.navigate("/conta", { formMethod: "post", formData: formulario({ tela: "prova", ciente: "sim" }) }))),
      fecharJanela: async () => {
        await act(async () => focar(false));
        await passar(60_000);
        await act(async () => focar(true));
        await passar(ESPERA_COM_FOCO_DE_VOLTA_MS);
      },
      responder: (resposta: () => Promise<unknown>) => (servidor = resposta),
      /** Os botões de excluir e de sair de todos os dispositivos, com "(travado)" em quem não responde. */
      botoes: () =>
        corpo
          .todos("BUTTON")
          .map((botao) => botao.textContent + (botao.hasAttribute("disabled") ? " (travado)" : ""))
          .filter((texto) => texto !== t.exportar.botao && texto !== textos.conta.sair),
      avisos: () => corpo.todos("DIV").filter((caixa) => caixa.getAttribute("role") === "alert").map((caixa) => caixa.textContent),
    };
  }

  it("na primeira vez volta só o \"tentar de novo\", com o aviso; \"Excluir mesmo assim\" aparece a partir da segunda", async () => {
    const pagina = await abrir();
    expect(pagina.botoes()).toEqual([t.excluir.botao, t.dispositivos.botao]);

    await pagina.excluir();
    expect(pagina.saidas).toEqual([APPLE]);
    expect(pagina.botoes()).toEqual([`${t.excluir.excluindo} (travado)`, t.dispositivos.botao]);
    expect(pagina.avisos()).toEqual([]);

    await pagina.fecharJanela();
    expect(pagina.botoes()).toEqual([t.excluir.tentarComApple, t.dispositivos.botao]);
    expect(pagina.avisos()).toEqual([t.excluir.janelaDaAppleFechou]);

    await pagina.excluir();
    expect(pagina.botoes()).toEqual([`${t.excluir.excluindo} (travado)`, t.dispositivos.botao]);
    expect(pagina.avisos()).toEqual([]);

    await pagina.fecharJanela();
    expect(pagina.botoes()).toEqual([t.excluir.tentarComApple, t.excluir.excluirMesmoAssim, t.dispositivos.botao]);
    expect(pagina.avisos()).toEqual([t.excluir.janelaDaAppleFechou]);
  });

  it("sem sinal nenhum, espera 20 s; com a página fora de vista, nem isso libera", async () => {
    const pagina = await abrir();
    await pagina.excluir();
    await pagina.passar(19_999);
    expect(pagina.avisos()).toEqual([]);
    await pagina.passar(1);
    expect(pagina.avisos()).toEqual([t.excluir.janelaDaAppleFechou]);

    await pagina.excluir();
    pagina.aba.visivel = false;
    await pagina.passar(10 * 60_000);
    expect(pagina.botoes()).toEqual([`${t.excluir.excluindo} (travado)`, t.dispositivos.botao]);
    expect(pagina.avisos()).toEqual([]);
  });

  it("cancelamento que volta da Apple pelo servidor: \"Excluir mesmo assim\" já na primeira vez, como hoje", async () => {
    const pagina = await abrir({ ...dados, voltaDaApple: "cancelada" });
    expect(pagina.botoes()).toEqual([t.excluir.tentarComApple, t.excluir.excluirMesmoAssim, t.dispositivos.botao]);
    expect(pagina.avisos()).toEqual([t.excluir.voltaDaApple.cancelada]);
  });

  it("recusa do servidor sem ida à Apple não conta como vez", async () => {
    const pagina = await abrir();
    pagina.responder(() => Promise.resolve({ falha: "indisponivel" }));
    await pagina.excluir();
    await pagina.excluir();
    await pagina.passar(60_000);
    expect(pagina.botoes()).toEqual([t.excluir.botao, t.dispositivos.botao]);
    expect(pagina.avisos()).toEqual([t.excluir.erros.indisponivel]);
  });
});
