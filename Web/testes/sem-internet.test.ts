/** Envio sem internet (D05): a tela e o que foi escrito ficam, com um aviso no lugar de "Algo deu errado". */
import { readFileSync } from "node:fs";
import { act, createElement, Fragment, useEffect } from "react";
import { createMemoryRouter, data, Outlet, RouterProvider, useActionData, useFetcher, useLoaderData, useNavigation, UNSAFE_ErrorResponseImpl } from "react-router";
import { afterEach, describe, expect, it, vi } from "vitest";

import { AvisoSemInternet, barrarEnvioSemInternet, ehQuedaDaRede, segurarQuedaDaRede } from "../app/pwa/sem-internet";
import { textos } from "../app/textos/pt-BR";
import { criarJanela } from "./dom-minimo";

const t = textos.pwa.semInternet;
let desmontar = async () => {};
afterEach(async () => {
  await desmontar();
  desmontar = async () => {};
  vi.unstubAllGlobals();
});

it("reconhece a queda da rede em cada navegador, e não engole erro de programação", () => {
  for (const frase of ["Failed to fetch", "Load failed", "NetworkError when attempting to fetch resource.", "The network connection was lost."]) expect(ehQuedaDaRede(new TypeError(frase)), frase).toBe(true);
  // Como o React Router do app entrega o erro do envio.
  expect(ehQuedaDaRede(data(new TypeError("Failed to fetch"), undefined))).toBe(true);
  for (const erro of [data({ erros: {} }), new TypeError("x is not a function"), new Error("Failed to fetch"), new Response(null, { status: 500 }), undefined]) expect(ehQuedaDaRede(erro)).toBe(false);
});

it("sem internet, o envio é barrado antes do React; com internet, passa e o aviso some", () => {
  const janela = new EventTarget() as unknown as Window;
  let ligada = false;
  const avisar = vi.fn();
  const desligar = barrarEnvioSemInternet(janela, () => ligada, avisar);
  const enviar = () => {
    const evento = new Event("submit", { cancelable: true, bubbles: true });
    const parar = vi.spyOn(evento, "stopPropagation");
    janela.dispatchEvent(evento);
    return { barrado: evento.defaultPrevented, parou: parar.mock.calls.length > 0 };
  };
  expect(enviar()).toEqual({ barrado: true, parou: true });
  expect(avisar).toHaveBeenLastCalledWith("sem_internet");
  ligada = true;
  expect(enviar()).toEqual({ barrado: false, parou: false });
  expect(avisar).toHaveBeenLastCalledWith(null);
  desligar();
  ligada = false;
  expect(enviar()).toEqual({ barrado: false, parou: false });
});

describe("a rede cai com o envio no ar", () => {
  const cai = () => {
    throw new TypeError("Failed to fetch");
  };
  type Passo = () => unknown;

  /** Uma página que mostra o próprio `actionData`, como a busca, o passo do código e o código do turno. */
  async function abrir({ action, loader = () => "lista", outra = cai, handle, base = "" }: { action: Passo; loader?: Passo; outra?: Passo; handle?: object; base?: string }) {
    const { janela, documento, corpo } = criarJanela("https://frilabr.com/app/perfil", () => {});
    vi.stubGlobal("window", janela);
    vi.stubGlobal("document", documento);
    vi.stubGlobal("IS_REACT_ACT_ENVIRONMENT", true);
    const montou = vi.fn();
    const buscou = vi.fn(loader);
    let fetcher: ReturnType<typeof useFetcher> | undefined;
    function Formulario() {
      const resposta = useActionData() as { versao: string } | undefined;
      fetcher = useFetcher();
      // Em Publicar escala, a `key` do formulário vem da resposta: se ela some, o formulário nasce de novo, vazio.
      return createElement("p", null, `${useLoaderData()} ${useNavigation().state} `, createElement(Campos, { key: resposta?.versao ?? "inicio", versao: resposta?.versao ?? "inicio" }));
    }
    function Campos({ versao }: { versao: string }) {
      useEffect(() => montou(versao), []);
      return versao;
    }
    const { createRoot } = await import("react-dom/client");
    const roteador = createMemoryRouter(
      [
        {
          path: "/",
          middleware: [segurarQuedaDaRede as never],
          errorElement: createElement("p", null, "ERRO"),
          element: createElement(Fragment, null, createElement(AvisoSemInternet), createElement(Outlet)),
          children: [
            { path: "perfil", handle, loader: buscou as never, action: action as never, element: createElement(Formulario) },
            { path: "equipe", action: outra as never, element: "OUTRA PÁGINA" },
          ],
        },
      ],
      { basename: base || "/", initialEntries: [`${base}/perfil?casa=1`], hydrationData: { loaderData: { "0-0": "lista" } } },
    );
    const raiz = createRoot(corpo as unknown as Element);
    await act(async () => raiz.render(createElement(RouterProvider, { router: roteador })));
    desmontar = async () => {
      await act(async () => raiz.unmount());
      roteador.dispose();
    };
    const ir = (para: string, envio = true) =>
      act(async () => {
        await roteador.navigate(para, envio ? { formMethod: "post", formData: new FormData() } : undefined);
        await vi.waitFor(() => expect(roteador.state.navigation.state).toBe("idle"));
      });
    return {
      texto: () => corpo.textContent,
      montagens: () => montou.mock.calls.map(([versao]) => versao),
      buscas: () => buscou.mock.calls.length,
      endereco: () => roteador.state.location.pathname + roteador.state.location.search,
      enviar: () => ir("/perfil?casa=1"),
      /** Reler sem ter enviado nada. */
      revalidar: () =>
        act(async () => {
          await roteador.revalidate();
        }),
      ir,
      porFetcher: () => act(async () => { await fetcher?.submit({}, { method: "post", action: "/perfil" }); }),
      respostaDoFetcher: () => fetcher,
    };
  }

  /** Primeiro envio responde; os seguintes caem. */
  const respondeEDepoisCai = () => vi.fn<Passo>(cai).mockImplementationOnce(() => ({ versao: "codigo" }));

  it("no primeiro envio, a tela não é trocada nem remontada, e nada é buscado de novo", async () => {
    const tela = await abrir({ action: cai });
    await tela.enviar();
    expect(tela.texto()).toBe(`${t.rede_caiu}lista idle inicio`);
    expect(tela.montagens()).toEqual(["inicio"]);
    expect(tela.buscas()).toBe(0);
    expect(tela.endereco()).toBe("/perfil?casa=1");
  });

  // O que o React Router lança para uma resposta que não é do app: sem o cabeçalho dele, o corpo vem em texto.
  const deFora = (status: number) => () => {
    throw new UNSAFE_ErrorResponseImpl(status, "", "<html><body>503 Service Unavailable</body></html>");
  };

  it.each([500, 502, 503, 524])("envio com %i que não é do app: a tela fica, e a faixa não culpa a internet", async (status) => {
    const tela = await abrir({ action: deFora(status) });
    await tela.enviar();
    expect(tela.texto()).toBe(`${t.sem_resposta}lista idle inicio`);
    expect(t.sem_resposta).not.toMatch(/internet/);
    expect(tela.montagens()).toEqual(["inicio"]);
    expect(tela.buscas()).toBe(0);
  });

  // A faixa da releitura não afirma que o envio chegou: a resposta pode ter sido recusa, dúvida, ou nem ter havido envio.
  it.each<[string, () => unknown]>([
    ["envio que deu certo", () => ({ versao: "codigo" })],
    ["recusa de validação", () => ({ versao: "codigo", erro: "campo_invalido" })],
    ["senha que ficou incerta", () => ({ versao: "codigo", duvida: true })],
  ])("releitura com 502 que não é do app depois de %s: ficam os dados, e a faixa só fala da tela", async (_caso, action) => {
    const tela = await abrir({ action, loader: deFora(502) });
    await tela.enviar();
    expect(tela.texto()).toBe(`${t.releitura_sem_resposta}lista idle codigo`);
    expect(t.releitura_sem_resposta).not.toMatch(/internet|envio/i);
  });

  it("releitura sem envio nenhum com 502 que não é do app: a mesma frase", async () => {
    const tela = await abrir({ action: cai, loader: deFora(502) });
    await tela.revalidar();
    expect(tela.texto()).toBe(`${t.releitura_sem_resposta}lista idle inicio`);
  });

  it("abrir outra página com 503 que não é do app segue para a tela de erro", async () => {
    const tela = await abrir({ action: cai, loader: deFora(503) });
    await tela.ir("/perfil?casa=2", false);
    expect(tela.texto()).toBe("ERRO");
  });

  it.each([
    ["4xx da borda", deFora(403)],
    ["erro do próprio app", () => { throw new Error("Unexpected Server Error"); }],
    ["5xx que o app lança com corpo estruturado", () => { throw new UNSAFE_ErrorResponseImpl(503, "", { motivo: "x" }); }],
  ])("%s segue para a tela de erro, como antes", async (_caso, action) => {
    const tela = await abrir({ action });
    await tela.enviar();
    expect(tela.texto()).toBe("ERRO");
  });

  it("no segundo envio, fica o resultado do primeiro (passo do código, lista da busca, chave trocada)", async () => {
    const tela = await abrir({ action: respondeEDepoisCai() });
    await tela.enviar();
    expect(tela.texto()).toBe("lista idle codigo");
    await tela.enviar();
    await tela.enviar();
    expect(tela.texto()).toBe(`${t.rede_caiu}lista idle codigo`);
    expect(tela.montagens()).toEqual(["inicio", "codigo"]);
  });

  it("onde a resposta é só uma mensagem, a do envio anterior não volta ao lado do aviso", async () => {
    const tela = await abrir({ action: respondeEDepoisCai(), handle: { respostaSoMensagem: true } });
    await tela.enviar();
    expect(tela.texto()).toBe("lista idle codigo");
    await tela.enviar();
    expect(tela.texto()).toBe(`${t.rede_caiu}lista idle inicio`);
    for (const rota of ["vaga", "turno", "chamada"]) expect(readFileSync(new URL(`../app/rotas/profissional/${rota}.tsx`, import.meta.url), "utf8"), rota).toContain("export const handle = { respostaSoMensagem: true, duvidaSemResposta: true };");
  });

  // O app mora em /app (`basename`): sem tirá-lo do endereço atual, a volta ia para "/app/app/…", página não encontrada.
  it.each(["", "/app"])("o envio para outra página que cai deixa a pessoa onde estava, com o resultado que já havia (base %j)", async (base) => {
    const tela = await abrir({ action: respondeEDepoisCai(), base });
    await tela.ir("/equipe");
    expect(tela.texto()).toBe(`${t.rede_caiu}lista idle inicio`);
    await tela.enviar();
    const buscas = tela.buscas();
    await tela.ir("/equipe");
    expect(tela.texto()).toBe(`${t.rede_caiu}lista idle codigo`);
    expect(tela.montagens()).toEqual(["inicio", "codigo"]);
    expect(tela.buscas()).toBe(buscas);
    expect(tela.endereco()).toBe(`${base}/perfil?casa=1`);
  });

  it("quem sai da tela e volta não reencontra o resultado antigo", async () => {
    const tela = await abrir({ action: respondeEDepoisCai() });
    await tela.enviar();
    await tela.ir("/equipe", false);
    expect(tela.texto()).toBe("OUTRA PÁGINA");
    await tela.ir("/perfil?casa=1", false);
    await tela.enviar();
    expect(tela.texto()).toBe(`${t.rede_caiu}lista idle inicio`);
  });

  // Como na do 502: a faixa da releitura não afirma que o envio chegou.
  it.each<[string, () => unknown]>([
    ["um envio que deu certo", () => ({ versao: "codigo" })],
    ["uma recusa", () => ({ versao: "codigo", erro: "campo_invalido" })],
    ["uma resposta incerta", () => ({ versao: "codigo", duvida: true })],
  ])("a rede cai na releitura depois de %s: ficam o resultado e os dados de antes", async (_caso, action) => {
    const tela = await abrir({ action, loader: cai });
    await tela.enviar();
    expect(tela.texto()).toBe(`${t.releitura}lista idle codigo`);
    expect(t.releitura).not.toMatch(/envio/i);
  });

  it("a rede cai numa releitura sem envio nenhum: a mesma frase", async () => {
    const tela = await abrir({ action: cai, loader: cai });
    await tela.revalidar();
    expect(tela.texto()).toBe(`${t.releitura}lista idle inicio`);
  });

  it("no envio por fetcher, a tela fica e o fetcher termina sem resposta", async () => {
    const tela = await abrir({ action: cai });
    await tela.porFetcher();
    expect(tela.texto()).toBe(`${t.rede_caiu}lista idle inicio`);
    expect(tela.respostaDoFetcher()).toMatchObject({ state: "idle", data: undefined });
  });

  it("outro erro segue para a tela de erro, abrir página sem internet também, e o envio que dá certo tira o aviso", async () => {
    const erro = vi.spyOn(console, "error").mockImplementation(() => {});
    const defeito = await abrir({ action: () => { throw new TypeError("x is not a function"); } });
    await defeito.enviar();
    expect(defeito.texto()).toBe("ERRO");
    await desmontar();
    const link = await abrir({ action: cai, loader: cai });
    await link.ir("/perfil?casa=2", false);
    expect(link.texto()).toBe("ERRO");
    erro.mockRestore();
    await desmontar();
    const volta = await abrir({ action: vi.fn<Passo>(() => ({ versao: "ok" })).mockImplementationOnce(cai) });
    await volta.enviar();
    await volta.enviar();
    expect(volta.texto()).toBe("lista idle ok");
  });
});

it("a foto de perfil diz sozinha que não há internet: o envio chega a ela", () => {
  const janela = new EventTarget() as unknown as Window;
  const avisar = vi.fn();
  barrarEnvioSemInternet(janela, () => false, avisar);
  const evento = new Event("submit", { cancelable: true });
  Object.defineProperty(evento, "target", { value: { hasAttribute: (nome: string) => nome === "data-avisa-sem-internet" } });
  janela.dispatchEvent(evento);
  expect(evento.defaultPrevented).toBe(false);
  expect(avisar).toHaveBeenLastCalledWith(null);
  expect(readFileSync(new URL("../app/rotas/profissional/foto-de-perfil.tsx", import.meta.url), "utf8")).toMatch(/onSubmit=\{aoEnviar\}[^>]*data-avisa-sem-internet/);
});

it("está ligado na raiz, para todas as telas", () => {
  const raiz = readFileSync(new URL("../app/root.tsx", import.meta.url), "utf8");
  // A releitura automática fica por dentro: a falha dela não chega à faixa.
  expect(raiz).toMatch(/clientMiddleware[^=]*= \[segurarQuedaDaRede, segurarReleitura\]/);
  expect(raiz).toContain("<AvisoSemInternet />");
});
