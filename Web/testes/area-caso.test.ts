/** Um caso na área restrita: o que o Worker pede e devolve, e o que a tela desenha e deixa de desenhar. */
import { act, createElement, Fragment } from "react";
import { createMemoryRouter, Outlet, RouterContextProvider, RouterProvider, useActionData, useLoaderData } from "react-router";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";

import TelaDaArea from "../app/area/tela";
import { textosDaArea } from "../app/area/textos";
import { contextoDaSessao } from "../app/contexto";
import { AvisoSemInternet, segurarQuedaDaRede } from "../app/pwa/sem-internet";
import * as outras from "../app/rotas/outras";
import { casoNaTela } from "../app/servidor/area/caso";
import type { DadosDaArea, RetornoDaArea } from "../app/servidor/area/rota";
import exemplos from "./area-exemplos.json";
import { criarJanela, No } from "./dom-minimo";

vi.mock("cloudflare:workers", () => ({
  env: new Proxy({} as Record<string, unknown>, {
    get: (_, nome) =>
      ({ WEB_LIGADA: "1", AMBIENTE: "dev", SUPABASE_URL: "https://sintetico.supabase.co", SUPABASE_CHAVE_PUBLICAVEL: "sb_publishable_sintetica", EQUIPE_AREA: "ligado" })[String(nome)],
  }),
}));

const t = textosDaArea.caso;
type Exemplo = { status: number; corpo: Record<string, unknown> };
const de = (operacao: keyof typeof exemplos, nome: string) => (exemplos[operacao] as unknown as Record<string, Exemplo>)[nome] as Exemplo;

const ID = "3e94a1b6-7c21-4d0a-9b8e-2a51c0f4d7e1";
const AGORA = new Date("2026-12-26T14:30:00Z");
const turno = () => de("caso", "comigo_de_turno");
const RELATO = turno().corpo.relato as string;

/** O servidor simulado. Uma lista responde em ordem, e repete a última. `null`: a rede cai. */
let respostas: Record<string, Exemplo | null | (Exemplo | null)[]> = {};
let pedidos: { operacao: string; corpo: Record<string, unknown> }[] = [];
beforeEach(() => {
  respostas = { entrada: de("entrada", "dentro"), caso: turno() };
  pedidos = [];
  vi.stubGlobal("fetch", async (entrada: string | URL | Request, init?: RequestInit) => {
    const pedido = new Request(entrada, init);
    const operacao = new URL(pedido.url).pathname.replace("/functions/v1/equipe/", "");
    pedidos.push({ operacao, corpo: (await pedido.json()) as Record<string, unknown> });
    const dada = respostas[operacao];
    const resposta = Array.isArray(dada) ? (dada.length > 1 ? dada.shift() : dada[0]) : dada;
    if (!resposta) throw new TypeError("rede fora");
    return Response.json(resposta.corpo, { status: resposta.status });
  });
});
afterEach(() => vi.unstubAllGlobals());

function argumentos(campos?: Record<string, string>, caminho = `equipe/${ID}`) {
  const context = new RouterContextProvider();
  context.set(contextoDaSessao, { acesso: "token-sintetico", usuarioId: "u1", email: "pessoa@exemplo.invalid", visitante: null });
  return { context, params: { "*": caminho }, request: new Request(`https://frilabr.com/app/${caminho}`, campos ? { method: "POST", body: new URLSearchParams(campos) } : {}) } as never;
}
const carregar = () => outras.loader(argumentos()) as Promise<DadosDaArea>;
const agir = (campos: Record<string, string>) => outras.action(argumentos(campos)) as Promise<RetornoDaArea>;
const operacoes = () => pedidos.map((pedido) => pedido.operacao).filter((operacao) => operacao !== "entrada");
const enviado = (operacao: string) => pedidos.filter((pedido) => pedido.operacao === operacao).map((pedido) => pedido.corpo);
const falha: Exemplo = { status: 503, corpo: {} };

describe("o que o Worker pede", () => {
  it("abre o caso pelo número do endereço, e a entrada vencida volta ao código", async () => {
    await expect(carregar()).resolves.toMatchObject({ tela: "caso", caso: { situacao: "comigo", relato: RELATO } });
    expect(enviado("caso")).toEqual([{ id: ID }]);
    respostas.caso = de("caso", "precisa_codigo");
    await expect(carregar()).resolves.toMatchObject({ tela: "codigo" });
  });

  it("caso que não existe para a pessoa e servidor sem resposta não são a mesma coisa", async () => {
    respostas.caso = de("caso", "caso_nao_encontrado");
    await expect(carregar()).resolves.toMatchObject({ tela: "caso", caso: { situacao: "indisponivel" } });
    respostas.caso = null;
    await expect(carregar()).resolves.toMatchObject({ tela: "caso", caso: null });
    respostas.caso = de("caso", "rota_inexistente");
    await expect(carregar()).rejects.toMatchObject({ init: { status: 404 } });
  });

  it("assumir um caso que já está com a pessoa (aba velha) avisa, e não manda o pedido", async () => {
    await expect(agir({ intencao: "assumir", versao: "7" })).resolves.toEqual({ erro: "ja_era_seu" });
    expect(operacoes()).toEqual(["caso"]);
  });

  it("assumir manda a versão e uma chave do conteúdo: repetir é a mesma, outra versão é outra", async () => {
    respostas.caso = de("caso", "livre");
    respostas["caso/assumir"] = de("caso/assumir", "assumido");
    await expect(agir({ intencao: "assumir", versao: "7" })).resolves.toEqual({});
    await agir({ intencao: "assumir", versao: "7" });
    await agir({ intencao: "assumir", versao: "9" });
    const [a, b, c] = enviado("caso/assumir");
    expect(a).toEqual({ id: ID, versao: "7", chave: expect.stringMatching(/^[0-9a-f]{8}-[0-9a-f]{4}-8[0-9a-f]{3}-[89ab][0-9a-f]{3}-[0-9a-f]{12}$/) as string });
    expect(b).toEqual(a);
    expect(c?.chave).not.toBe(a?.chave);
  });

  it.each([
    ["caso_ja_assumido", { erro: "ja_assumido" }],
    ["caso_mudou", { erro: "caso_mudou" }],
    ["caso_encerrado", { erro: "encerrado" }],
    ["suspensao_decidida_por_voce", {}],
    ["caso_nao_encontrado", { erro: "nao_assumiu" }],
  ])("assumir recusado com %s", async (recusa, volta) => {
    respostas.caso = de("caso", "livre");
    respostas["caso/assumir"] = de("caso/assumir", recusa);
    await expect(agir({ intencao: "assumir", versao: "7" })).resolves.toMatchObject(volta);
    expect(operacoes()).toEqual(["caso", "caso/assumir"]);
  });

  it("assumir sem resposta: só é feito se a chave deste envio está no que a pessoa fez", async () => {
    respostas["caso/assumir"] = falha;
    const antes = de("caso", "livre");
    const comigo = (chave: unknown) => ({ status: 200, corpo: { ...turno().corpo, feito_por_mim: [{ em: "2026-12-26T14:00:00Z", acao: "assumir", chave }] } });
    // O caso passa a estar com a pessoa, mas quem o assumiu foi outro envio (outra aba, outra versão).
    respostas.caso = [antes, turno()];
    await expect(agir({ intencao: "assumir", versao: "7" })).resolves.toEqual({ erro: "assumir_sem_resposta" });
    expect(operacoes()).toEqual(["caso", "caso/assumir", "caso"]);
    respostas.caso = [antes, comigo(enviado("caso/assumir")[0]?.chave)];
    await expect(agir({ intencao: "assumir", versao: "7" })).resolves.toEqual({});
    respostas.caso = antes;
    await expect(agir({ intencao: "assumir", versao: "7" })).resolves.toEqual({ erro: "assumir_sem_resposta" });
    respostas.caso = null;
    await expect(agir({ intencao: "assumir", versao: "7" })).resolves.toEqual({ erro: "assumir_sem_resposta" });
  });

  it("passar exige o motivo, e o outro motivo exige a frase; nada sai antes disso", async () => {
    await expect(agir({ intencao: "passar", versao: "8" })).resolves.toEqual({ erro: "escolha" });
    await expect(agir({ intencao: "passar", versao: "8", por_que: "outro", texto: "  " })).resolves.toEqual({ erro: "conte" });
    expect(operacoes()).toEqual([]);
  });

  it("passado, volta para a fila sem o caso no histórico; a frase só vai com o outro motivo", async () => {
    respostas["caso/passar"] = de("caso/passar", "passado");
    const volta = (await agir({ intencao: "passar", versao: "8", por_que: "sem_tempo", texto: "sobrou no campo" }).catch((e: unknown) => e)) as Response;
    expect(volta.status).toBe(302);
    expect(volta.headers.get("Location")).toBe("/equipe");
    expect(volta.headers.get("X-Remix-Replace")).toBe("true");
    expect(enviado("caso/passar")[0]).not.toHaveProperty("texto");
  });

  it.each([
    ["caso_nao_esta_com_voce", { erro: "nao_esta_com_voce" }],
    ["caso_mudou", { erro: "caso_mudou" }],
    ["caso_encerrado", { erro: "encerrado" }],
    ["precisa_codigo", { erro: "precisa_codigo" }],
    ["termo_pendente", { erro: "termo_pendente" }],
    ["caso_nao_encontrado", { erro: "nao_esta_com_voce" }],
  ])("passar recusado com %s: a recusa diz por si, sem contar com a releitura", async (recusa, volta) => {
    respostas["caso/passar"] = de("caso/passar", recusa);
    await expect(agir({ intencao: "passar", versao: "8", por_que: "sem_tempo" })).resolves.toMatchObject(volta);
  });

  it.each(["precisa_codigo", "termo_pendente", "caso_encerrado"])("mostrar recusado com %s: erro próprio", async (recusa) => {
    respostas["caso/mostrar-quem-denunciou"] = de("caso/mostrar-quem-denunciou", recusa);
    await expect(agir({ intencao: "mostrar_quem_denunciou", motivo: "outro" })).resolves.toMatchObject({ erro: recusa === "caso_encerrado" ? "encerrado" : recusa });
  });

  it("quem disse que conhece: toda volta sem o caso passado diz isso à tela", async () => {
    respostas["caso/passar"] = null;
    await expect(agir({ intencao: "passar", versao: "8", por_que: "conheco" })).resolves.toEqual({ erro: "passar_sem_resposta", conheco: true, talvezPassou: true });
  });

  it("passar sem resposta não diz que passou nem que não passou sem ler o caso", async () => {
    const passar = () => agir({ intencao: "passar", versao: "8", por_que: "sem_tempo" });
    respostas["caso/passar"] = null;
    // Ainda com a pessoa, e sem o envio entre o que ela fez.
    await expect(passar()).resolves.toEqual({ erro: "passar_sem_resposta", talvezPassou: true });
    // Não está mais com ela: a tela diz só isso.
    respostas.caso = de("caso", "livre");
    await expect(passar()).resolves.toEqual({ erro: "nao_esta_com_voce", talvezPassou: true });
    respostas.caso = null;
    await expect(passar()).resolves.toEqual({ erro: "passar_sem_resposta", talvezPassou: true });
    // A chave do envio está no que a pessoa fez: foi feito.
    const chave = enviado("caso/passar")[0]?.chave;
    respostas.caso = { status: 200, corpo: { ...turno().corpo, feito_por_mim: [{ em: "2026-12-26T14:10:00Z", acao: "passar", chave }] } };
    await expect(passar()).rejects.toMatchObject({ status: 302 });
  });

  it("quem denunciou vem só na resposta do envio, sem reler o caso", async () => {
    respostas["caso/mostrar-quem-denunciou"] = de("caso/mostrar-quem-denunciou", "com_nome");
    const volta = await agir({ intencao: "mostrar_quem_denunciou", motivo: "entender_relato" });
    expect(volta).toEqual({ quemDenunciou: { nome: "Vera Fantasia" } });
    expect(enviado("caso/mostrar-quem-denunciou")).toEqual([{ id: ID, motivo: "entender_relato" }]);
    expect(operacoes()).toEqual(["caso/mostrar-quem-denunciou"]);
    const reler = (actionResult: unknown) => outras.shouldRevalidate({ actionResult, defaultShouldRevalidate: true } as never);
    expect(reler(volta)).toBe(false);
    expect(reler({ erro: "nao_esta_com_voce" })).toBe(true);
  });

  it.each([
    ["passado falso", { passado: false }],
    ["corpo vazio", {}],
    ["passado como texto", { passado: "sim" }],
  ])("passar: 200 com %s não é sucesso", async (_caso, corpo) => {
    respostas["caso/passar"] = { status: 200, corpo };
    await expect(agir({ intencao: "passar", versao: "8", por_que: "sem_tempo" })).resolves.toEqual({ erro: "passar_sem_resposta", talvezPassou: true });
  });

  it("mostrar: 200 sem nome nem nulo é dúvida, e não conta excluída", async () => {
    respostas["caso/mostrar-quem-denunciou"] = { status: 200, corpo: {} };
    await expect(agir({ intencao: "mostrar_quem_denunciou", motivo: "outro" })).resolves.toEqual({ erro: "mostrar_sem_resposta" });
  });

  it("o aviso de que o caso voltou vale uma leitura, e não vem do endereço", async () => {
    respostas.fila = de("fila", "com_casos");
    respostas["caso/passar"] = de("caso/passar", "passado");
    const volta = (await agir({ intencao: "passar", versao: "8", por_que: "sem_tempo" }).catch((e: unknown) => e)) as Response;
    const gravado = volta.headers.get("Set-Cookie") ?? "";
    expect(gravado).toContain("__Host-frila-passado=1;");
    const lerFila = (cookie: string, busca = "") => {
      const base = argumentos(undefined, "equipe") as { request: Request };
      return outras.loader({ ...base, request: new Request(`https://frilabr.com/app/equipe${busca}`, cookie ? { headers: { Cookie: cookie } } : {}) } as never);
    };
    const primeira = (await lerFila(gravado.split(";")[0] as string)) as unknown as { data: { passado?: true }; init: { headers: Record<string, string> } };
    expect(primeira.data.passado).toBe(true);
    expect(primeira.init.headers["Set-Cookie"]).toContain("Max-Age=0");
    // Recarregada, ou por um link com o que antes ia no endereço: sem aviso.
    expect(await lerFila("", "?passado")).not.toHaveProperty("data");
    expect((await lerFila("", "?passado")) as object).not.toHaveProperty("passado");
  });

  it("a recusa que traz o caso o leva junto, menos para quem disse que conhece", async () => {
    respostas["caso/passar"] = de("caso/passar", "caso_mudou");
    await expect(agir({ intencao: "passar", versao: "8", por_que: "sem_tempo" })).resolves.toHaveProperty("caso.situacao");
    respostas["caso/passar"] = de("caso/passar", "caso_mudou");
    await expect(agir({ intencao: "passar", versao: "8", por_que: "conheco" })).resolves.not.toHaveProperty("caso");
  });

  it("mostrar recusado sem motivo conhecido tem aviso", async () => {
    respostas["caso/mostrar-quem-denunciou"] = de("caso/mostrar-quem-denunciou", "campo_invalido");
    await expect(agir({ intencao: "mostrar_quem_denunciou", motivo: "outro" })).resolves.toEqual({ erro: "nao_mostrou" });
  });

  it("o turno que vira o dia em Brasília mostra os dois", () => {
    const periodoDe = (inicio: string, fim: string) => {
      const corpo = turno().corpo as { conteudo: { turno: object } };
      const caso = casoNaTela({ ...corpo, conteudo: { ...corpo.conteudo, turno: { funcao: "Garçom", inicio, fim } } } as never, AGORA);
      return caso.situacao === "comigo" ? caso.conteudo?.linhas[0] : "";
    };
    expect(periodoDe("2026-12-27T02:00:00Z", "2026-12-27T05:00:00Z")).toBe("Garçom · hoje, 23:00 às amanhã, 02:00");
    expect(periodoDe("2026-12-26T21:00:00Z", "2026-12-27T01:00:00Z")).toBe("Garçom · hoje, 18:00 às 22:00");
  });

  it("os envios de um caso não existem no endereço da fila", async () => {
    await outras.action(argumentos({ intencao: "assumir", versao: "7" }, "equipe"));
    expect(operacoes()).toEqual([]);
  });
});

/* ---------------------------------------------------------------- a tela */

const passou: unknown[] = [];
class Canal {
  onmessage: ((evento: { data: unknown }) => void) | null = null;
  postMessage(data: unknown) {
    passou.push(data);
  }
  close() {}
}

let desmontar = async () => {};
afterEach(async () => {
  await desmontar();
  desmontar = async () => {};
});

const dadosDo = (nome: string, mais: Record<string, unknown> = {}): DadosDaArea => ({ titulo: textosDaArea.tituloDaAba, tela: "caso", caso: casoNaTela({ ...de("caso", nome).corpo, ...mais } as never, AGORA) });

/** A tela de um caso aberta, com o que o "servidor" passa a devolver a cada envio. */
async function abrirCaso(inicial: DadosDaArea) {
  const { janela, documento, corpo } = criarJanela(`https://frilabr.com/app/equipe/${ID}`, () => {});
  Object.assign(documento, { oninput: null });
  vi.stubGlobal("window", janela);
  vi.stubGlobal("document", documento);
  vi.stubGlobal("HTMLIFrameElement", janela.HTMLIFrameElement);
  vi.stubGlobal("IS_REACT_ACT_ENVIRONMENT", true);
  vi.stubGlobal("BroadcastChannel", Canal);
  let dados = inicial;
  let resposta: RetornoDaArea | "cai" = {};
  let semReleitura = false;
  let segurar: Promise<void> | null = null;
  // A ação fica presa até o teste soltar: a tela desenha o envio no ar sem depender de relógio.
  let presa: Promise<void> | undefined;
  const prender = () => {
    let soltar = () => {};
    presa = new Promise<void>((ok) => (soltar = ok));
    return soltar;
  };
  const Area = () => createElement(TelaDaArea, { dados: useLoaderData() as DadosDaArea, resposta: useActionData() as RetornoDaArea | undefined });
  const roteador = createMemoryRouter(
    [
      {
        path: "/",
        middleware: [segurarQuedaDaRede as never],
        element: createElement(Fragment, null, createElement(AvisoSemInternet), createElement(Outlet)),
        hydrateFallbackElement: createElement("p"),
        children: [
          {
            path: "equipe/:caso?",
            handle: outras.handle,
            loader: async () => {
              if (segurar) await segurar;
              if (semReleitura) throw new TypeError("Failed to fetch");
              return { ...dados };
            },
            action: async () => {
              await presa;
              if (resposta === "cai") throw new TypeError("Failed to fetch");
              return resposta;
            },
            element: createElement(Area),
          },
        ],
      },
    ],
    { initialEntries: [`/equipe/${ID}`] },
  );
  const lugar = new No(document, 1, "DIV");
  corpo.appendChild(lugar);
  const { createRoot } = await import("react-dom/client");
  const raiz = createRoot(lugar as unknown as Element);
  await act(async () => raiz.render(createElement(RouterProvider, { router: roteador })));
  desmontar = async () => {
    await act(async () => raiz.unmount());
    roteador.dispose();
  };
  const propsDo = <Props>(no: No | undefined) => {
    const props = Object.entries(no ?? {}).find(([nome]) => nome.startsWith("__reactProps"))?.[1] as Props | undefined;
    if (!props) throw new Error("o elemento não está na tela");
    return props;
  };
  const botao = (rotulo: string) => lugar.todos("BUTTON").find((no) => no.textContent === rotulo);
  return {
    texto: () => lugar.textContent,
    botoes: () => lugar.todos("BUTTON").map((no) => no.textContent),
    links: () => lugar.todos("A").map((no) => no.textContent),
    /** O formulário do botão vai como documento (o navegador o envia e abre a página de novo)? */
    enviaComoDocumento: (rotulo: string) => {
      const formulario = lugar.todos("FORM").find((no) => no.todos("BUTTON").some((filho) => filho.textContent === rotulo));
      return propsDo<{ onSubmit?: unknown }>(formulario).onSubmit === undefined;
    },
    /** O formulário do botão está marcado como só um botão? É o que a faixa de sem internet lê. */
    semCampos: (rotulo: string) => lugar.todos("FORM").find((no) => no.todos("BUTTON").some((filho) => filho.textContent === rotulo))?.getAttribute("data-sem-campos") != null,
    /** Escreve num campo não controlado, como a pessoa: o valor fica no elemento. */
    escrever: async (nome: string, valor: string) => {
      const campo = [...lugar.todos("TEXTAREA"), ...lugar.todos("INPUT")].find((no) => no.getAttribute("name") === nome || (no as No & { name?: string }).name === nome);
      if (!campo) throw new Error(`sem o campo ${nome}`);
      (campo as No & { value: string }).value = valor;
    },
    valor: (nome: string) => ([...lugar.todos("TEXTAREA"), ...lugar.todos("INPUT")].find((no) => no.getAttribute("name") === nome || (no as No & { name?: string }).name === nome) as (No & { value: string }) | undefined)?.value,
    marcar: async (valor: string) => {
      const radio = lugar.todos("INPUT").find((no) => (no as No & { value: string }).value === valor);
      await act(async () => propsDo<{ onChange: () => void }>(radio).onChange());
    },
    /** O clique, sem o envio: como quando o navegador está sem internet e o envio nem sai. */
    tocar: async (rotulo: string) => {
      await act(async () => {
        propsDo<{ onClick?: () => void }>(botao(rotulo)).onClick?.();
        await new Promise((seguir) => setTimeout(seguir, 10));
      });
    },
    enviar: async (intencao: string, volta: RetornoDaArea | "cai", depois?: DadosDaArea | "cai_na_releitura", campos: Record<string, string> = {}) => {
      resposta = volta;
      semReleitura = depois === "cai_na_releitura";
      if (depois && depois !== "cai_na_releitura") dados = depois;
      const formData = new FormData();
      for (const [nome, valor] of Object.entries({ intencao, ...campos })) formData.set(nome, valor);
      // Em duas fases: a tela desenha o envio no ar antes de a resposta chegar, como no navegador.
      const soltar = prender();
      let fim: Promise<unknown> = Promise.resolve();
      await act(async () => {
        fim = roteador.navigate(`/equipe/${ID}`, { formMethod: "post", formData });
      });
      await act(async () => {
        soltar();
        await fim;
      });
    },
    /** Envia, entrega a resposta e deixa a releitura no ar. Devolve como terminá-la. */
    comReleituraNoAr: async (intencao: string, volta: RetornoDaArea, depois: DadosDaArea) => {
      resposta = volta;
      dados = depois;
      let liberar = () => {};
      segurar = new Promise<void>((ok) => (liberar = ok));
      const soltar = prender();
      const formData = new FormData();
      formData.set("intencao", intencao);
      let fim: Promise<unknown> = Promise.resolve();
      await act(async () => {
        fim = roteador.navigate(`/equipe/${ID}`, { formMethod: "post", formData });
      });
      await act(async () => {
        soltar();
        await vi.waitFor(() => expect(roteador.state.navigation.state).toBe("loading"));
      });
      return async () => {
        await act(async () => {
          segurar = null;
          liberar();
          await fim;
        });
      };
    },
    /** Envia e olha a tela com o pedido no ar. */
    noAr: async (campos: Record<string, string>) => {
      resposta = {};
      const formData = new FormData();
      for (const [nome, valor] of Object.entries(campos)) formData.set(nome, valor);
      const soltar = prender();
      let fim: Promise<unknown> = Promise.resolve();
      await act(async () => {
        fim = roteador.navigate(`/equipe/${ID}`, { formMethod: "post", formData });
      });
      const visto = lugar.textContent;
      await act(async () => {
        soltar();
        await fim;
      });
      return visto;
    },
  };
}

describe("antes de assumir", () => {
  it("livre: sem relato nem nome, os três avisos e o botão", async () => {
    const tela = await abrirCaso(dadosDo("livre"));
    expect(tela.texto()).toContain(t.livre);
    expect(tela.texto()).toContain(t.registrado);
    expect(tela.texto()).toContain("ele volta para a fila às 15:30");
    expect(tela.botoes()).toContain(t.assumir);
  });

  it("com outra pessoa não há botão; na última hora dá para assumir no lugar dela", async () => {
    const outra = await abrirCaso(dadosDo("com_outra_pessoa"));
    expect(outra.texto()).toContain("Bruno está cuidando deste caso desde 12:10.");
    expect(outra.botoes()).not.toContain(t.assumir);
    await desmontar();
    const fim = await abrirCaso(dadosDo("com_outra_pessoa", { ultima_hora: true, posso_assumir: true }));
    expect(fim.botoes()).toContain("Assumir no lugar de Bruno");
    expect(fim.texto()).toContain(t.ultimaHora);
  });

  it.each([
    ["o servidor não respondeu", { erro: "assumir_sem_resposta" } as RetornoDaArea],
    ["a conexão caiu no envio", "cai" as const],
  ])("assumir sem confirmação (%s): a dúvida manda ver a fila, sem o botão", async (_caso, volta) => {
    const tela = await abrirCaso(dadosDo("livre"));
    await tela.enviar("assumir", volta);
    expect(tela.texto()).toContain(t.assumirDuvida.titulo);
    expect(tela.texto()).toContain(t.verAFila);
    expect(tela.texto()).not.toContain(textosDaArea.caiu.corpo);
    expect(tela.botoes()).not.toContain(t.assumir);
  });

  it("alguém foi mais rápido: diz quem, sem afirmar que a pessoa perdeu o que não teve", async () => {
    const tela = await abrirCaso(dadosDo("livre"));
    await tela.enviar("assumir", { erro: "ja_assumido" }, dadosDo("com_outra_pessoa"));
    expect(tela.texto()).toContain("Bruno assumiu antes de você");
    expect(tela.texto()).toContain(t.nadaAberto);
    expect(tela.texto()).not.toContain(t.tomaramCorpo);
  });
});

describe("assumir e a aba velha", () => {
  it("o caso que já era da pessoa aparece com o aviso", async () => {
    const tela = await abrirCaso(dadosDo("livre"));
    await tela.enviar("assumir", { erro: "ja_era_seu" }, dadosDo("comigo_de_turno"));
    expect(tela.texto()).toContain(t.jaEraSeu.titulo);
    expect(tela.texto()).toContain(RELATO);
  });

  it("assumir e sair são só um botão; passar leva o que foi escrito", async () => {
    const livre = await abrirCaso(dadosDo("livre"));
    expect(livre.semCampos(t.assumir)).toBe(true);
    expect(livre.semCampos(textosDaArea.sairDaArea)).toBe(true);
    await desmontar();
    const aberto = await abrirCaso(dadosDo("comigo_de_turno"));
    expect(aberto.semCampos(t.passar)).toBe(false);
  });
});

describe("o caso aberto", () => {
  it("mostra o relato, o turno, quem foi denunciado, o que foi feito e só a ação de passar", async () => {
    const tela = await abrirCaso(dadosDo("comigo_de_turno"));
    expect(tela.texto()).toContain(RELATO);
    expect(tela.texto()).toContain(t.noTurno);
    expect(tela.texto()).toContain(t.feitos.assumir);
    expect(tela.botoes()).toEqual(expect.arrayContaining([t.passar, t.mostrar]));
    for (const depois of ["Ocultar", "Suspender", "Decidir e encerrar", "Pedir mais informação"]) expect(tela.texto()).not.toContain(depois);
  });

  it("vaga: os campos como foram denunciados e quem publicou", async () => {
    const tela = await abrirCaso(dadosDo("comigo_de_vaga"));
    expect(tela.texto()).toContain("Vaga de Garçom");
    expect(tela.texto()).toContain("Vaga publicada por Hugo Simulado");
    expect(tela.texto()).toContain("Estabelecimento · Conta ativa");
  });

  it("contestação: o que a pessoa escreveu e o motivo que leu, sem pedir quem denunciou", async () => {
    const tela = await abrirCaso(dadosDo("comigo_contestacao"));
    expect(tela.texto()).toContain(t.escreveu);
    expect(tela.texto()).toContain(t.textoLido);
    expect(tela.texto()).not.toContain(t.mostrarQuem);
  });

  it("quem denunciou aparece depois do pedido", async () => {
    const tela = await abrirCaso(dadosDo("comigo_de_turno"));
    await tela.enviar("mostrar_quem_denunciou", { quemDenunciou: { nome: "Vera Fantasia" } });
    expect(tela.texto()).toContain("Vera Fantasia");
    expect(tela.texto()).toContain(t.naoConte);
  });

  it("outra pessoa assumiu: o relato sai na hora, com quem e quando", async () => {
    const tela = await abrirCaso(dadosDo("comigo_de_turno"));
    await tela.enviar("continuar", {}, dadosDo("com_outra_pessoa", { ultima_hora: true, posso_assumir: true, assumido_em: "2026-12-26T14:40:00Z" }));
    expect(tela.texto()).toContain("Bruno assumiu este caso às 11:40");
    expect(tela.texto()).toContain(t.tomaramNaUltimaHora);
    expect(tela.texto()).not.toContain(RELATO);
    expect(tela.botoes()).not.toContain("Assumir no lugar de Bruno");
  });

  it("voltou para a fila: diz que não está mais com a pessoa", async () => {
    const tela = await abrirCaso(dadosDo("comigo_de_turno"));
    await tela.enviar("continuar", {}, dadosDo("livre"));
    expect(tela.texto()).toContain(t.naoEsta);
    expect(tela.texto()).not.toContain(RELATO);
  });

  it("a recusa tira o relato quando a releitura não responde, ou a conexão cai depois", async () => {
    const tela = await abrirCaso(dadosDo("comigo_de_turno"));
    await tela.enviar("passar", { erro: "nao_esta_com_voce" }, semCaso);
    expect(tela.texto()).toContain(t.naoEsta);
    expect(tela.texto()).not.toContain(RELATO);
    await tela.enviar("continuar", "cai");
    expect(tela.texto()).not.toContain(RELATO);
  });

  it("já encerrado: quem e quando, sem relato", async () => {
    const tela = await abrirCaso(dadosDo("comigo_de_turno"));
    await tela.enviar("continuar", {}, dadosDo("encerrado"));
    expect(tela.texto()).toContain(t.encerrado.titulo);
    expect(tela.texto()).toContain("Hoje, 14:12, por Bruno.");
    expect(tela.texto()).not.toContain(RELATO);
  });

  it("sem resposta ao abrir: diz que não abriu, sem relato e sem afirmar com quem está", async () => {
    const tela = await abrirCaso({ titulo: textosDaArea.tituloDaAba, tela: "caso", caso: null });
    expect(tela.texto()).toContain(t.naoAbriu.titulo);
    expect(tela.texto()).not.toContain(t.naoEsta);
  });

  it.each([
    ["o servidor não respondeu", { erro: "passar_sem_resposta" } as RetornoDaArea],
    ["a conexão caiu no envio", "cai" as const],
  ])("passar sem confirmação (%s): a dúvida, com o caso ainda na tela", async (_caso, volta) => {
    const tela = await abrirCaso(dadosDo("comigo_de_turno"));
    await tela.enviar("passar", volta);
    expect(tela.texto()).toContain(t.passarDuvida.titulo);
    expect(tela.texto()).toContain(RELATO);
  });

  it("sair tira o relato e o caso avisa as outras abas", async () => {
    passou.length = 0;
    const tela = await abrirCaso(dadosDo("comigo_de_turno"));
    await tela.enviar("sair", { erro: "sair_sem_resposta" });
    expect(tela.texto()).not.toContain(RELATO);
    expect(passou).toContain("saiu");
    expect(passou.filter((aviso) => typeof aviso !== "number" && aviso !== "saiu")).toEqual([]);
  });
});

const NOMES = ["Buffet de Faz de Conta", "Ivo Encenado"];
/** O Worker sem resposta na releitura. */
const semCaso: DadosDaArea = { titulo: textosDaArea.tituloDaAba, tela: "caso", caso: null };
const semNada = (texto: string) => {
  for (const sensivel of [RELATO, ...NOMES, "Vera Fantasia"]) expect(texto, sensivel).not.toContain(sensivel);
};

describe("sem releitura confirmada, nada do servidor volta para a tela", () => {
  it("o envio deu certo e a releitura caiu: só o não deu para abrir e o caminho de atualizar", async () => {
    const tela = await abrirCaso(dadosDo("comigo_de_turno"));
    await tela.enviar("continuar", {}, "cai_na_releitura");
    expect(tela.texto()).toContain(textosDaArea.semLeitura.titulo);
    expect(tela.links()).toContain(textosDaArea.semLeitura.atualizar);
    expect(tela.texto()).not.toContain(t.contado);
    semNada(tela.texto());
  });

  it("o envio que cai não repõe o nome que a resposta anterior tinha", async () => {
    const tela = await abrirCaso(dadosDo("comigo_de_turno"));
    await tela.enviar("mostrar_quem_denunciou", { quemDenunciou: { nome: "Vera Fantasia" } });
    await tela.enviar("continuar", "cai");
    expect(tela.texto()).not.toContain("Vera Fantasia");
  });

  it("1: fechada pelo tempo, pedir o código abre a página de novo, e a releitura que cai não traz o relato", async () => {
    vi.useFakeTimers({ shouldAdvanceTime: true });
    const tela = await abrirCaso(dadosDo("comigo_de_turno"));
    await act(() => vi.advanceTimersByTimeAsync(31 * 60_000));
    expect(tela.texto()).toContain(textosDaArea.fechou.titulo);
    expect(tela.enviaComoDocumento(textosDaArea.pedir.botao)).toBe(true);
    // Mesmo que um envio passe pela página e a releitura traga o caso, ou caia: ela continua fechada.
    await tela.enviar("pedir_codigo", { passo: "digitar" }, dadosDo("comigo_de_turno"));
    expect(tela.texto()).toContain(textosDaArea.fechou.titulo);
    semNada(tela.texto());
    await tela.enviar("pedir_codigo", { passo: "digitar" }, "cai_na_releitura");
    semNada(tela.texto());
    vi.useRealTimers();
  });

  it.each(["precisa_codigo", "termo_pendente", "encerrado"] as const)("2: recusa %s tira o relato, com a releitura caída ou com o caso de antes", async (erro) => {
    const tela = await abrirCaso(dadosDo("comigo_de_turno"));
    await tela.enviar("passar", { erro }, dadosDo("comigo_de_turno"));
    semNada(tela.texto());
    await tela.enviar("continuar", "cai");
    semNada(tela.texto());
  });

  it("3: perdido o caso, um envio seguinte sem releitura não o traz de volta", async () => {
    const tela = await abrirCaso(dadosDo("comigo_de_turno"));
    await tela.enviar("passar", { erro: "nao_esta_com_voce" }, semCaso);
    await tela.enviar("continuar", {}, semCaso);
    expect(tela.texto()).toContain(t.naoEsta);
    semNada(tela.texto());
  });
});

describe("4: quem diz que conhece uma das pessoas deixa de ver o relato e os nomes no toque", () => {
  it("antes de qualquer resposta, e também sem internet, quando o envio nem sai", async () => {
    const tela = await abrirCaso(dadosDo("comigo_de_turno"));
    await tela.marcar("conheco");
    await tela.tocar(t.passar);
    semNada(tela.texto());
    expect(tela.texto()).toContain(t.passarDuvida.titulo);
    expect(tela.links()).toContain(t.verAFila);
  });

  it("com o pedido no ar, e com o caso ainda devolvido como da pessoa", async () => {
    const tela = await abrirCaso(dadosDo("comigo_de_turno"));
    const durante = await tela.noAr({ intencao: "passar", por_que: "conheco" });
    expect(durante).toContain(t.passando);
    semNada(durante);
    semNada(tela.texto());
  });

  it.each([
    ["o servidor não respondeu", { erro: "passar_sem_resposta", conheco: true } as RetornoDaArea],
    ["a conexão caiu no envio", "cai" as const],
    ["o envio foi recusado", { erro: "caso_mudou", conheco: true } as RetornoDaArea],
  ])("sem o caso passado (%s)", async (_caso, volta) => {
    const tela = await abrirCaso(dadosDo("comigo_de_turno"));
    await tela.enviar("passar", volta, undefined, { por_que: "conheco" });
    semNada(tela.texto());
    await tela.enviar("continuar", {}, dadosDo("comigo_de_turno"));
    semNada(tela.texto());
  });

  it("os outros motivos não escondem antes da resposta", async () => {
    const tela = await abrirCaso(dadosDo("comigo_de_turno"));
    await tela.marcar("sem_tempo");
    await tela.tocar(t.passar);
    expect(tela.texto()).toContain(RELATO);
  });
});

describe("a releitura cai depois de uma resposta do servidor", () => {
  const novaVersao = () => casoNaTela({ ...turno().corpo, versao: "9", relato: "Relato de exemplo: versão nova." } as never, AGORA);

  it("recusa com o caso ainda da pessoa: a versão nova fica, com a frase que ela escreveu", async () => {
    const tela = await abrirCaso(dadosDo("comigo_de_turno"));
    await tela.marcar("outro");
    await tela.escrever("texto", "Frase escrita pela pessoa");
    await tela.enviar("passar", { erro: "caso_mudou", caso: novaVersao() }, "cai_na_releitura");
    expect(tela.texto()).toContain(t.mudou.titulo);
    expect(tela.texto()).toContain("Relato de exemplo: versão nova.");
    expect(tela.texto()).not.toContain(RELATO);
    expect(tela.valor("texto")).toBe("Frase escrita pela pessoa");
    expect(tela.valor("versao")).toBe("9");
  });

  it("recusa com o caso que não é mais da pessoa: o relato some, e diz quem está com ele", async () => {
    const tela = await abrirCaso(dadosDo("comigo_de_turno"));
    const deOutro = casoNaTela({ ...de("caso", "com_outra_pessoa").corpo, assumido_em: "2026-12-26T14:40:00Z" } as never, AGORA);
    await tela.enviar("passar", { erro: "nao_passou", caso: deOutro }, "cai_na_releitura");
    expect(tela.texto()).toContain("Bruno assumiu este caso às 11:40");
    semNada(tela.texto());
  });

  it.each([
    ["assumir", { erro: "assumir_sem_resposta" } as RetornoDaArea, t.assumirDuvida.titulo],
    ["passar", { erro: "passar_sem_resposta" } as RetornoDaArea, t.passarDuvida.titulo],
    ["mostrar_quem_denunciou", { erro: "nao_mostrou" } as RetornoDaArea, t.naoMostrou.titulo],
  ])("a dúvida de %s não se apaga, e o dado antigo não volta", async (intencao, volta, titulo) => {
    const tela = await abrirCaso(dadosDo("comigo_de_turno"));
    await tela.enviar(intencao, volta, "cai_na_releitura");
    expect(tela.texto()).toContain(titulo);
    expect(tela.texto()).toContain(textosDaArea.semLeitura.titulo);
    semNada(tela.texto());
  });
});

describe("parado não é última hora", () => {
  // O caso voltaria para a fila às 12:00 (15:00Z).
  it("pego depois da hora da volta: diz que ficou parado, e quando foi pego", async () => {
    const tela = await abrirCaso(dadosDo("comigo_de_turno"));
    await tela.enviar("continuar", {}, dadosDo("com_outra_pessoa", { ultima_hora: true, assumido_em: "2026-12-26T15:48:00Z" }));
    expect(tela.texto()).toContain("Ele ficou parado e voltou para a fila às 12:00. Bruno assumiu às 12:48.");
    expect(tela.texto()).not.toContain(t.tomaramNaUltimaHora);
    semNada(tela.texto());
  });
});

describe("o que o caso diz", () => {
  it("assumido por outro envio: o caso aparece, e a dúvida é só sobre este", async () => {
    const tela = await abrirCaso(dadosDo("livre"));
    await tela.enviar("assumir", { erro: "assumir_sem_resposta" }, dadosDo("comigo_de_turno"));
    expect(tela.texto()).toContain(t.envioDuvida.titulo);
    expect(tela.texto()).not.toContain(t.assumirDuvida.titulo);
  });

  it("mostrar recusado: o texto aparece ao lado do botão", async () => {
    const tela = await abrirCaso(dadosDo("comigo_de_turno"));
    await tela.enviar("mostrar_quem_denunciou", { erro: "nao_mostrou" });
    expect(tela.texto()).toContain(t.naoMostrou.titulo);
  });
});

describe("a tela segue a resposta mais nova do servidor sobre o caso", () => {
  it("1: recusa com a versão nova e a releitura do Worker em 503: vale a recusa, com a frase e o aviso", async () => {
    // O Worker de verdade: a recusa com o caso, e o 503 ao reler.
    const corpo = turno().corpo;
    respostas["caso/passar"] = { status: 409, corpo: { code: "caso_mudou", message: "x", details: null, caso: { ...corpo, versao: "9", relato: "Relato de exemplo: versão nova." } } };
    const doEnvio = await agir({ intencao: "passar", versao: "8", por_que: "outro", texto: "Frase da pessoa" });
    respostas.caso = { status: 503, corpo: {} };
    const relido = await carregar();
    expect(relido).toMatchObject({ tela: "caso", caso: null });

    const tela = await abrirCaso(dadosDo("comigo_de_turno"));
    await tela.marcar("outro");
    await tela.escrever("texto", "Frase escrita pela pessoa");
    await tela.enviar("passar", doEnvio, relido);
    expect(tela.texto()).toContain(t.mudou.titulo);
    expect(tela.texto()).toContain("Relato de exemplo: versão nova.");
    expect(tela.texto()).not.toContain(RELATO);
    expect(tela.valor("texto")).toBe("Frase escrita pela pessoa");
    // A recusa vale só para aquele envio: no seguinte sem releitura, não volta.
    await tela.enviar("continuar", {}, semCaso);
    expect(tela.texto()).toContain(t.naoAbriu.titulo);
    expect(tela.texto()).not.toContain("versão nova");
  });

  it("1: sem caso na recusa e o Worker sem resposta, a dúvida do envio fica", async () => {
    const tela = await abrirCaso(dadosDo("comigo_de_turno"));
    await tela.enviar("passar", { erro: "passar_sem_resposta", talvezPassou: true }, semCaso);
    expect(tela.texto()).toContain(t.passarDuvida.titulo);
    expect(tela.texto()).toContain(t.naoAbriu.titulo);
    semNada(tela.texto());
  });

  it("2: passar em dúvida com o caso livre, retomado antes da releitura: é da pessoa, e a tela mostra", async () => {
    const tela = await abrirCaso(dadosDo("comigo_de_turno"));
    await tela.enviar("passar", { erro: "nao_esta_com_voce", talvezPassou: true }, dadosDo("comigo_de_turno"));
    expect(tela.texto()).toContain(RELATO);
    expect(tela.texto()).not.toContain(t.naoEsta);
  });

  it("2: perdido numa releitura e retomado noutra, volta; para quem disse que conhece, não", async () => {
    const tela = await abrirCaso(dadosDo("comigo_de_turno"));
    await tela.enviar("continuar", {}, dadosDo("livre"));
    semNada(tela.texto());
    await tela.enviar("continuar", {}, dadosDo("comigo_de_turno"));
    expect(tela.texto()).toContain(RELATO);
    await tela.enviar("passar", { erro: "nao_esta_com_voce", conheco: true }, dadosDo("livre"), { por_que: "conheco" });
    await tela.enviar("continuar", {}, dadosDo("comigo_de_turno"));
    semNada(tela.texto());
  });

  it.each([
    ["o passar ficou em dúvida no servidor", { erro: "passar_sem_resposta", talvezPassou: true } as RetornoDaArea],
    ["a conexão caiu no passar", "cai" as const],
    ["o caso já não estava com a pessoa, sem saber se foi o envio", { erro: "nao_esta_com_voce", talvezPassou: true } as RetornoDaArea],
  ])("3: %s: outro pegou depois da hora da volta, e a frase é a neutra", async (_caso, volta) => {
    const depois = dadosDo("com_outra_pessoa", { ultima_hora: true, assumido_em: "2026-12-26T15:48:00Z" });
    const tela = await abrirCaso(dadosDo("comigo_de_turno"));
    await tela.enviar("passar", volta, volta === "cai" ? undefined : depois);
    if (volta === "cai") await tela.enviar("continuar", {}, depois);
    expect(tela.texto()).toContain(t.naoEstaCorpo);
    expect(tela.texto()).not.toContain("ficou parado");
    expect(tela.texto()).not.toContain(t.tomaramNaUltimaHora);
    semNada(tela.texto());
  });

  it("3: o Worker marca o passar sem confirmação, e não marca a recusa", async () => {
    respostas["caso/passar"] = null;
    respostas.caso = de("caso", "livre");
    await expect(agir({ intencao: "passar", versao: "8", por_que: "sem_tempo" })).resolves.toEqual({ erro: "nao_esta_com_voce", talvezPassou: true });
    respostas["caso/passar"] = de("caso/passar", "caso_nao_esta_com_voce");
    await expect(agir({ intencao: "passar", versao: "8", por_que: "sem_tempo" })).resolves.not.toHaveProperty("talvezPassou");
  });

  it("4: quem disse que conhece, com recusa e sem releitura: só a dúvida do passar", async () => {
    const tela = await abrirCaso(dadosDo("comigo_de_turno"));
    await tela.enviar("passar", { erro: "caso_mudou", conheco: true }, "cai_na_releitura", { por_que: "conheco" });
    expect(tela.texto()).toContain(t.passarDuvida.titulo);
    expect(tela.texto()).toContain(textosDaArea.semLeitura.titulo);
    expect(tela.texto()).not.toContain(t.mudou.corpo);
    semNada(tela.texto());
  });

  it("recusado, o relato sai antes de a releitura acabar, e volta se ela disser que é da pessoa", async () => {
    const tela = await abrirCaso(dadosDo("comigo_de_turno"));
    const terminar = await tela.comReleituraNoAr("passar", { erro: "nao_esta_com_voce" }, dadosDo("comigo_de_turno"));
    expect(tela.texto()).toContain(t.naoEsta);
    semNada(tela.texto());
    await terminar();
    expect(tela.texto()).toContain(RELATO);
    // Com a posse de volta, o envio seguinte não volta a escondê-lo enquanto está no ar.
    const durante = await tela.noAr({ intencao: "continuar" });
    expect(durante).toContain(RELATO);
  });

  const caso = turno().corpo;
  it.each(["comigo_de_turno", "comigo_de_vaga", "comigo_contestacao", "livre", "com_outra_pessoa", "encerrado"])("o exemplo %s do contrato é usável numa recusa", async (nome) => {
    respostas["caso/passar"] = { status: 409, corpo: { code: "caso_mudou", message: "x", details: null, caso: de("caso", nome).corpo } };
    await expect(agir({ intencao: "passar", versao: "8", por_que: "sem_tempo" })).resolves.toHaveProperty("caso.situacao");
  });

  it.each([
    ["só com a situação", { situacao: "comigo" }],
    ["sem o prazo", { ...caso, decidir_ate: undefined }],
    ["com data que não é data", { ...caso, criada_em: "ontem" }],
    ["sem a lista do que foi feito", { ...caso, feito_por_mim: null }],
    ["com o denunciado pela metade", { ...caso, denunciado: { nome: "x" } }],
    ["encerrado sem quando", { situacao: "encerrado", id: ID, protocolo_curto: "3E94A1B6", encerrado_por: "Bruno" }],
    ["com a hora de quem assumiu que não é data", { ...caso, assumido_em: "agora há pouco" }],
    ["com o relato que não é texto", { ...caso, relato: { texto: "x" } }],
    ["com o nome de quem está com ele que não é texto", { ...caso, assumido_por: 7 }],
    ["com o nome do denunciado que não é texto", { ...caso, denunciado: { nome: 7, papel: "profissional", conta_estado: "ativa", publicada_por: null } }],
  ])("5: caso malformado na recusa (%s) é ignorado, e fica a recusa", async (_caso, malformado) => {
    respostas["caso/passar"] = { status: 409, corpo: { code: "caso_mudou", message: "x", details: null, caso: malformado } };
    await expect(agir({ intencao: "passar", versao: "8", por_que: "sem_tempo" })).resolves.toEqual({ erro: "caso_mudou" });
  });
});
