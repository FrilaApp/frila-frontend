/** Um caso na área restrita: o que o Worker pede e devolve, e o que a tela desenha e deixa de desenhar. */
import { act, createElement, Fragment } from "react";
import { createMemoryRouter, Outlet, RouterContextProvider, RouterProvider, useActionData, useLoaderData } from "react-router";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";

import TelaDaArea from "../app/area/tela";
import { textosDaArea } from "../app/area/textos";
import { contextoDaSessao } from "../app/contexto";
import { AvisoSemInternet, segurarQuedaDaRede } from "../app/pwa/sem-internet";
import * as outras from "../app/rotas/outras";
import { itemNaTela, listaNaTela } from "../app/servidor/area/responder";
import { casoNaTela } from "../app/servidor/area/caso";
import type { DadosDaArea, RetornoDaArea } from "../app/servidor/area/rota";
import exemplos from "./area-exemplos.json";
import exemplos2 from "./area-exemplos-parte-2.json";
import exemplos3 from "./area-exemplos-parte-3.json";
import exemplos4 from "./area-exemplos-parte-4.json";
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
/** O envio sem resposta que acaba em dúvida sai como redirecionamento; devolve o endereço. */
const enderecoDaDuvida = async (envio: Promise<unknown>) => ((await envio.catch((erro: unknown) => erro)) as Response).headers.get("Location");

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
    await expect(agir({ intencao: "assumir", versao: "7" })).resolves.toEqual({ erro: "ja_era_seu" });
    expect(operacoes()).toEqual(["caso", "caso/assumir", "caso"]);
    respostas.caso = [antes, comigo(enviado("caso/assumir")[0]?.chave)];
    await expect(agir({ intencao: "assumir", versao: "7" })).resolves.toEqual({});
    // O caso continua livre, ou não dá para ler: dúvida.
    for (const depois of [antes, null]) {
      respostas.caso = depois ?? [antes, falha];
      await expect(enderecoDaDuvida(agir({ intencao: "assumir", versao: "7" }))).resolves.toBe("/equipe?aviso=assumir-em-duvida");
    }
  });

  it.each(["precisa_codigo", "termo_pendente"])("assumir e passar sem resposta e a releitura diz %s: a dúvida vem antes, em tela sem o caso", async (recusa) => {
    respostas["caso/assumir"] = respostas["caso/passar"] = falha;
    const envios = [
      ["assumir", { versao: "7" }],
      ["passar", { versao: "8", por_que: "sem_tempo" }],
      ["passar", { versao: "8", por_que: "conheco" }],
    ] as const;
    for (const [intencao, campos] of envios) {
      // Assumir lê o caso antes de mandar, para a aba velha.
      respostas.caso = intencao === "assumir" ? [de("caso", "livre"), de("caso", recusa)] : de("caso", recusa);
      const volta = (await agir({ intencao, ...campos }).catch((erro: unknown) => erro)) as Response;
      expect(volta.status, intencao).toBe(302);
      expect(volta.headers.get("Location")).toBe(`/equipe?aviso=${intencao}-em-duvida`);
      expect(volta.headers.get("X-Remix-Reload-Document")).toBe("true");
      expect(volta.headers.get("Set-Cookie")).toBeNull();
    }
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
    await expect(agir({ intencao: "passar", versao: "8", por_que: "conheco" })).resolves.toEqual({ erro: "nao_passou", conheco: true });
  });

  it("passar sem resposta não diz que passou nem que não passou sem ler o caso", async () => {
    const passar = () => agir({ intencao: "passar", versao: "8", por_que: "sem_tempo" });
    respostas["caso/passar"] = null;
    // Ainda com a pessoa, e sem o envio entre o que ela fez: não foi passado.
    await expect(passar()).resolves.toEqual({ erro: "nao_passou" });
    // Não está mais com ela, ou não dá para ler: dúvida.
    for (const depois of [de("caso", "livre"), null]) {
      respostas.caso = depois;
      await expect(enderecoDaDuvida(passar())).resolves.toBe("/equipe?aviso=passar-em-duvida");
    }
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
    await expect(agir({ intencao: "passar", versao: "8", por_que: "sem_tempo" })).resolves.toEqual({ erro: "nao_passou" });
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
async function abrirCaso(inicial: DadosDaArea, endereco = `/equipe/${ID}`) {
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
            path: "equipe/*",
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
    { initialEntries: [endereco] },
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
    /** O toque num link da tela: se o navegador foi impedido de seguir, e por onde a página foi trocada. */
    destino: (rotulo: string) => lugar.todos("A").find((link) => link.textContent === rotulo)?.getAttribute("href"),
    tocarNoLink: async (rotulo: string) => {
      const no = lugar.todos("A").find((link) => link.textContent === rotulo);
      const trocou = vi.fn();
      (janela.location as unknown as { replace: (endereco: string) => void }).replace = trocou;
      let impedido = false;
      const href = no?.getAttribute("href") ?? "";
      await act(async () => propsDo<{ onClick?: (evento: unknown) => void }>(no).onClick?.({ button: 0, preventDefault: () => (impedido = true), currentTarget: { href } }));
      return { impedido, trocouPor: trocou.mock.calls.map(([destino]) => destino as string) };
    },
    /** Escreve num campo não controlado, como a pessoa: o valor fica no elemento. */
    escrever: async (nome: string, valor: string) => {
      const campo = [...lugar.todos("TEXTAREA"), ...lugar.todos("INPUT")].find((no) => no.getAttribute("name") === nome || (no as No & { name?: string }).name === nome);
      if (!campo) throw new Error(`sem o campo ${nome}`);
      (campo as No & { value: string }).value = valor;
    },
    valor: (nome: string) => {
      const campo = [...lugar.todos("TEXTAREA"), ...lugar.todos("INPUT")].find((no) => no.getAttribute("name") === nome || (no as No & { name?: string }).name === nome) as (No & { value?: string; defaultValue?: string }) | undefined;
      // O campo que acabou de nascer com o texto de antes ainda não tem `value`.
      return campo && (campo.value ?? campo.defaultValue ?? campo.textContent);
    },
    bloqueado: (valor: string) => {
      const radio = lugar.todos("INPUT").find((no) => (no as No & { value: string }).value === valor) as (No & { disabled?: boolean }) | undefined;
      return radio?.disabled === true || radio?.getAttribute("disabled") != null;
    },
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
        fim = roteador.navigate(endereco, { formMethod: "post", formData });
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
        fim = roteador.navigate(endereco, { formMethod: "post", formData });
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
        fim = roteador.navigate(endereco, { formMethod: "post", formData });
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

  it("assumir, sair e passar não deixam texto na tela se a conexão cai: a faixa não diz que ficou", async () => {
    const livre = await abrirCaso(dadosDo("livre"));
    expect(livre.semCampos(t.assumir)).toBe(true);
    expect(livre.semCampos(textosDaArea.sairDaArea)).toBe(true);
    await desmontar();
    const aberto = await abrirCaso(dadosDo("comigo_de_turno"));
    expect(aberto.semCampos(t.passar)).toBe(true);
  });
});

describe("o caso aberto", () => {
  it("mostra o relato, o turno, quem foi denunciado, o que foi feito e só a ação de passar", async () => {
    const tela = await abrirCaso(dadosDo("comigo_de_turno"));
    expect(tela.texto()).toContain(RELATO);
    expect(tela.texto()).toContain(t.noTurno);
    expect(tela.texto()).toContain(t.feitos.assumir);
    expect(tela.botoes()).toEqual(expect.arrayContaining([t.passar, t.mostrar, textosDaArea.acoes.encerrar, textosDaArea.acoes.pedirInformacao]));
    for (const depois of ["Ocultar", "Suspender"]) expect(tela.texto()).not.toContain(depois);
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
    // Na fila limpa, o "voltou para a fila" de outra aba viraria a resposta deste envio.
    expect(tela.destino(t.verAFila)).toBe("/equipe?aviso=passar-em-duvida");
  });

  it("com o pedido no ar, e com o caso ainda devolvido como da pessoa", async () => {
    const tela = await abrirCaso(dadosDo("comigo_de_turno"));
    const durante = await tela.noAr({ intencao: "passar", por_que: "conheco" });
    expect(durante).toContain(t.passando);
    semNada(durante);
    semNada(tela.texto());
  });

  it.each([
    ["não foi passado", { erro: "nao_passou", conheco: true } as RetornoDaArea],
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
    ["passar", { erro: "nao_passou" } as RetornoDaArea, t.naoPassou.titulo],
    ["mostrar_quem_denunciou", { erro: "nao_mostrou" } as RetornoDaArea, t.naoMostrou.titulo],
  ])("o que o envio de %s deixou dito não se apaga, e o dado antigo não volta", async (intencao, volta, titulo) => {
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
  it("assumido por outro envio: o caso aparece, e a tela diz que já estava com a pessoa", async () => {
    const tela = await abrirCaso(dadosDo("livre"));
    await tela.enviar("assumir", { erro: "ja_era_seu" }, dadosDo("comigo_de_turno"));
    expect(tela.texto()).toContain(t.jaEraSeu.titulo);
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

  it("1: não foi passado e a releitura da página cai: a frase do envio fica", async () => {
    const tela = await abrirCaso(dadosDo("comigo_de_turno"));
    await tela.enviar("passar", { erro: "nao_passou" }, semCaso);
    expect(tela.texto()).toContain(t.naoPassou.titulo);
    expect(tela.texto()).toContain(t.naoAbriu.titulo);
    semNada(tela.texto());
  });

  it("2: passar recusado com o caso retomado antes da releitura: é da pessoa, e a tela mostra", async () => {
    const tela = await abrirCaso(dadosDo("comigo_de_turno"));
    await tela.enviar("passar", { erro: "nao_esta_com_voce" }, dadosDo("comigo_de_turno"));
    expect(tela.texto()).toContain(RELATO);
    expect(tela.texto()).not.toContain(t.naoEsta);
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

/** Ocultar (contrato 0.2.155): conferir e confirmar, com os exemplos do próprio contrato. */
const a = textosDaArea.acoes;
const a2 = textosDaArea.responder;
const de2 = (operacao: keyof typeof exemplos2, nome: string) => (exemplos2[operacao] as unknown as Record<string, Exemplo>)[nome] as Exemplo;
const FRASE = "O texto da vaga só aceita homens de até 30 anos.";
const ESCRITO = { o_que: "vaga", regra: "discriminacao", frase: FRASE };
const conferir = (mais: Record<string, string> = {}) => agir({ intencao: "conferir_ocultar", versao: "8", ...ESCRITO, ...mais });
const confirmar = (mais: Record<string, string> = {}) => agir({ intencao: "ocultar", versao: "8", confirmacao: "f3a9c1d07b2e", ...ESCRITO, ...mais });
const daVaga = () => de("caso", "comigo_de_vaga");

describe("ocultar: o que o Worker pede", () => {
  beforeEach(() => {
    respostas.caso = daVaga();
    respostas["caso/vagas"] = de2("caso/vagas", "com_vagas");
    respostas["caso/ocultar/conferir"] = de2("caso/ocultar/conferir", "vaga");
    respostas["caso/ocultar"] = de2("caso/ocultar", "oculta_email_saindo");
  });

  it("abrir não grava nada; sem a vaga na denúncia, busca as vagas da casa", async () => {
    await expect(agir({ intencao: "abrir_ocultar" })).resolves.toEqual({ acao: { nome: "ocultar", campos: {}, qualVaga: false } });
    expect(operacoes()).toEqual(["caso"]);
    const comLista = await agir({ intencao: "abrir_ocultar", qual_vaga: "1" });
    expect(comLista.acao?.vagas?.map((vaga) => vaga.observacoes)).toEqual(["Texto de exemplo.", null]);
    expect(operacoes()).toEqual(["caso", "caso", "caso/vagas"]);
    respostas["caso/vagas"] = falha;
    await expect(agir({ intencao: "abrir_ocultar", qual_vaga: "1" })).resolves.toMatchObject({ acao: { vagas: null } });
  });

  it("faltando o que escrever, nada é conferido", async () => {
    await expect(agir({ intencao: "conferir_ocultar", versao: "8", qual_vaga: "1", frase: "  " })).resolves.toMatchObject({ acao: { erros: { vaga: "falta", o_que: "falta", regra: "falta", frase: "falta" } } });
    await expect(conferir({ regra: "inventada" })).resolves.toMatchObject({ acao: { erros: { regra: "falta" } } });
    expect(operacoes()).not.toContain("caso/ocultar/conferir");
  });

  it("conferir manda só o que o contrato pede, e a vaga só quando a denúncia não diz qual", async () => {
    const volta = await conferir({ vaga: "outra" });
    expect(enviado("caso/ocultar/conferir")).toEqual([{ id: ID, versao: "8", ...ESCRITO }]);
    expect(volta.acao?.previa).toMatchObject({ confirmacao: "f3a9c1d07b2e", versao: "8", vaga: { confirmados: 2, pendentes: 3 }, envio: "automatico" });
    await conferir({ vaga: "v-1", qual_vaga: "1" });
    expect(enviado("caso/ocultar/conferir")[1]).toEqual({ id: ID, versao: "8", vaga: "v-1", ...ESCRITO });
  });

  it.each([
    ["frase_curta", "curta"],
    ["frase_cita_denuncia", "revela_denuncia"],
    ["frase_com_contato", "revela_contato"],
    ["frase_com_nome", "revela_nome"],
    ["frase_copia_relato", "revela_relato"],
  ])("frase recusada (%s): o erro vai ao campo, com o que foi escrito", async (recusa, erro) => {
    respostas["caso/ocultar/conferir"] = de2("caso/ocultar/conferir", recusa);
    const volta = await conferir();
    expect(volta.acao).toMatchObject({ campos: ESCRITO, erros: { frase: erro } });
  });

  it.each([
    ["ja_oculto", "ja_oculto"],
    ["vaga_nao_se_oculta", "vaga_nao_se_oculta"],
    ["acao_nao_cabe", "acao_nao_cabe"],
    ["previa_mudou", "previa_mudou"],
    ["caso_mudou", "caso_mudou"],
    ["caso_encerrado", "encerrado"],
    ["caso_nao_esta_com_voce", "nao_esta_com_voce"],
  ])("confirmação recusada (%s): frase própria, o que foi escrito volta, e nada se repete", async (recusa, erro) => {
    respostas["caso/ocultar"] = de2("caso/ocultar", recusa);
    const perdeu = erro === "encerrado" || erro === "nao_esta_com_voce";
    await expect(confirmar()).resolves.toMatchObject(perdeu ? { erro } : { erro, acao: { campos: ESCRITO } });
    // Quando a própria recusa diz que o caso saiu, não há o que reler.
    expect(operacoes()).toEqual(perdeu ? ["caso/ocultar"] : ["caso/ocultar", "caso"]);
  });

  it("confirmar leva a chave do conteúdo: o mesmo toque repetido é a mesma, outra frase é outra", async () => {
    await expect(confirmar()).resolves.toEqual({ feito: { nome: "ocultar", oQue: "vaga", hora: "11:32", envio: "automatico", situacao: "na_fila" } });
    await confirmar();
    await confirmar({ frase: `${FRASE} E de boa aparência.` });
    const [um, dois, tres] = enviado("caso/ocultar");
    expect(um).toEqual({ id: ID, versao: "8", ...ESCRITO, confirmacao: "f3a9c1d07b2e", chave: expect.stringMatching(/^[0-9a-f-]{36}$/) as string });
    expect(dois).toEqual(um);
    expect(tres?.chave).not.toBe(um?.chave);
  });

  it("confirmação sem resposta: só a chave deste envio no caso diz que foi feito, e nada é enviado de novo", async () => {
    respostas["caso/ocultar"] = falha;
    await expect(confirmar()).resolves.toEqual({ erro: "nao_ocultou", rascunho: ESCRITO });
    expect(operacoes()).toEqual(["caso/ocultar", "caso"]);
    const chave = enviado("caso/ocultar")[0]?.chave;
    respostas.caso = { status: 200, corpo: { ...daVaga().corpo, feito_por_mim: [{ em: "2026-12-26T14:32:00Z", acao: "ocultar", chave, emails: [{ para: "quem_publicou", tipo: "ocultacao", situacao: "a_mao" }] }] } };
    await expect(confirmar()).resolves.toEqual({ feito: { nome: "ocultar", oQue: "vaga", hora: "11:32", envio: null, situacao: "a_mao" } });
    respostas.caso = null;
    await expect(enderecoDaDuvida(confirmar())).resolves.toBe("/equipe?aviso=ocultar-em-duvida");
    expect(enviado("caso/ocultar")).toHaveLength(3);
  });

  it("conferir sem resposta não grava nada e diz isso", async () => {
    respostas["caso/ocultar/conferir"] = falha;
    await expect(conferir()).resolves.toMatchObject({ erro: "conferir_sem_resposta", acao: { campos: ESCRITO } });
    expect(operacoes()).toEqual(["caso/ocultar/conferir", "caso"]);
  });
});

/** A pessoa A está numa ação, e B assume o caso na última hora: nada do que A escreveu volta para a tela. */
describe("ocultar: o caso muda de mãos no meio", () => {
  const CAMINHOS: [string, () => void, () => Promise<RetornoDaArea>][] = [
    ["conferir", () => (respostas["caso/ocultar/conferir"] = de2("caso/ocultar/conferir", "vaga")), () => conferir()],
    ["mudar o que escreveu", () => {}, () => agir({ intencao: "abrir_ocultar", ...ESCRITO })],
    ["erro de campo", () => {}, () => conferir({ regra: "" })],
    ["recusa", () => (respostas["caso/ocultar"] = de2("caso/ocultar", "previa_mudou")), () => confirmar()],
  ];

  it.each(CAMINHOS)("%s: quem perdeu o caso não recebe o passo nem o que escreveu", async (_caminho, preparar, tocar) => {
    preparar();
    respostas.caso = de("caso", "com_outra_pessoa");
    const volta = await tocar();
    expect(volta.erro).toBe("nao_esta_com_voce");
    expect(volta.acao).toBeUndefined();
    expect(volta.rascunho).toBeUndefined();
    expect(JSON.stringify(volta)).not.toContain("homens");
  });

  it.each(CAMINHOS)("%s: caso já encerrado também não devolve nada", async (_caminho, preparar, tocar) => {
    preparar();
    respostas.caso = de("caso", "encerrado");
    const volta = await tocar();
    expect(volta).toMatchObject({ erro: "encerrado" });
    expect(volta.acao).toBeUndefined();
    expect(volta.rascunho).toBeUndefined();
  });

  it.each(CAMINHOS)("%s: sem conseguir ler o caso, o passo não volta como se valesse", async (_caminho, preparar, tocar) => {
    preparar();
    respostas.caso = falha;
    const volta = await tocar();
    expect(volta.erro).toBe("abrir_sem_resposta");
    expect(volta.acao).toBeUndefined();
    expect(JSON.stringify(volta)).not.toContain("homens");
  });

  it.each(CAMINHOS)("%s: com o caso ainda comigo, o passo volta", async (caminho, preparar, tocar) => {
    preparar();
    respostas.caso = daVaga();
    const volta = await tocar();
    expect(volta.acao?.campos, caminho).toBeDefined();
    expect(operacoes()).toContain("caso");
  });

  it("na tela: tocar Mudar depois de perder o caso mostra quem perdeu, sem relato nem a frase", async () => {
    respostas.caso = daVaga();
    respostas["caso/ocultar/conferir"] = de2("caso/ocultar/conferir", "a_mao");
    const tela = await abrirCaso(dadosDo("comigo_de_vaga"));
    await tela.enviar("conferir_ocultar", await conferir());
    // B assume na última hora, antes de o caso de A voltar para a fila.
    const deB = { ultima_hora: true, posso_assumir: true, assumido_em: "2026-12-26T14:40:00Z" };
    respostas.caso = { status: 200, corpo: { ...de("caso", "com_outra_pessoa").corpo, ...deB } };
    await tela.enviar("abrir_ocultar", await agir({ intencao: "abrir_ocultar", ...ESCRITO }), dadosDo("com_outra_pessoa", deB));
    expect(tela.texto()).toContain("Bruno assumiu este caso às 11:40");
    expect(tela.texto()).toContain(t.tomaramNaUltimaHora);
    expect(tela.texto()).not.toContain(daVaga().corpo.relato as string);
    expect(tela.texto()).not.toContain(a.qualRegra);
    expect(tela.valor("frase")).toBeUndefined();
    expect(tela.botoes()).not.toContain(a.abrirOcultar);
  });

  it("na tela: sem ler o caso, diz que não deu para abrir, sem o passo e sem o que foi escrito", async () => {
    respostas.caso = daVaga();
    const tela = await abrirCaso(dadosDo("comigo_de_vaga"));
    respostas.caso = falha;
    await tela.enviar("abrir_ocultar", await agir({ intencao: "abrir_ocultar", ...ESCRITO }));
    expect(tela.texto()).toContain(a.naoAbriu.titulo);
    expect(tela.texto()).not.toContain(a.qualRegra);
    expect(tela.valor("frase")).toBeUndefined();
    expect(tela.botoes()).toContain(a.abrirOcultar);
  });
});

describe("ocultar: a releitura", () => {
  it.each([
    ["abrir ou conferir, que não grava", { acao: { nome: "ocultar", campos: {}, qualVaga: false } }, false],
    ["uma recusa, que muda o que se sabe do caso", { erro: "previa_mudou", acao: { nome: "ocultar", campos: {}, qualVaga: false } }, true],
    ["a ação confirmada", { feito: { nome: "ocultar", oQue: "vaga", hora: "11:32", envio: "a_mao", situacao: "a_mao" } }, true],
  ])("o que se segue a %s", (_caso, actionResult, rele) => {
    expect(outras.shouldRevalidate({ actionResult, defaultShouldRevalidate: true } as never)).toBe(rele);
  });
});

describe("ocultar: a tela", () => {
  beforeEach(() => {
    respostas.caso = daVaga();
    respostas["caso/vagas"] = de2("caso/vagas", "com_vagas");
    respostas["caso/ocultar/conferir"] = de2("caso/ocultar/conferir", "a_mao");
    respostas["caso/ocultar"] = de2("caso/ocultar", "a_mao");
  });
  const vaga = () => dadosDo("comigo_de_vaga");

  it("o botão só aparece onde há vaga ou texto de vaga a ocultar", async () => {
    expect((await abrirCaso(vaga())).botoes()).toContain(a.abrirOcultar);
    for (const sem of [dadosDo("comigo_de_turno"), dadosDo("comigo_de_vaga", { motivo: "conteudo_intimo" }), dadosDo("comigo_contestacao")]) {
      await desmontar();
      expect((await abrirCaso(sem)).botoes()).not.toContain(a.abrirOcultar);
    }
  });

  it("o caso já oculto diz desde quando, sem o botão de ocultar", async () => {
    const tela = await abrirCaso(dadosDo("comigo_de_vaga", { ocultado: [{ vaga: "v-1", o_que: "vaga", em: "2026-12-26T14:12:00Z", funcao: "Garçom", inicio: "2026-12-29T21:00:00Z" }] }));
    expect(tela.texto()).toContain("Oculta desde 11:12");
    expect(tela.botoes()).not.toContain(a.abrirOcultar);
  });

  it("os dois passos: escrever, conferir sem promessa de e-mail e confirmar com o nome do que sai", async () => {
    const tela = await abrirCaso(vaga());
    await tela.enviar("abrir_ocultar", await agir({ intencao: "abrir_ocultar" }));
    expect(tela.texto()).toContain(a.qualRegra);
    expect(tela.texto()).toContain(a.termosDeUso);
    expect(tela.botoes()).toEqual(expect.arrayContaining([a.continuar]));
    expect(tela.semCampos(a.continuar)).toBe(false);
    await tela.enviar("conferir_ocultar", await conferir());
    expect(tela.texto()).toContain(a.confiraOcultar);
    expect(tela.texto()).toContain("As 2 pessoas confirmadas continuam confirmadas.");
    expect(tela.texto()).toContain(a.semEnvio.a_mao);
    expect(tela.texto()).not.toContain(a.emailParaACasa);
    expect(tela.valor("frase")).toBe(FRASE);
    expect(tela.valor("confirmacao")).toBe("9d20e6b1c4f8");
    expect(tela.botoes()).toContain(a.ocultarAVaga);
    expect(tela.semCampos(a.ocultarAVaga)).toBe(true);
    await tela.enviar("ocultar", await confirmar());
    expect(tela.texto()).toContain("Vaga oculta às 11:32");
    expect(tela.texto()).toContain(a.emailDepois.a_mao);
    expect(tela.texto()).toContain(a.faltaEncerrar);
  });

  it("sem e-mail, a conferência mostra a regra e o que foi escrito, que serão gravados", async () => {
    const tela = await abrirCaso(vaga());
    await tela.enviar("conferir_ocultar", await conferir());
    expect(tela.texto()).not.toContain(a.emailParaACasa);
    for (const gravado of [a.regraEscolhida, textosDaArea.regras.discriminacao, a.voceViu, FRASE]) expect(tela.texto()).toContain(gravado);
  });

  it("com envio automático, o e-mail inteiro aparece antes de confirmar", async () => {
    respostas["caso/ocultar/conferir"] = de2("caso/ocultar/conferir", "texto");
    const tela = await abrirCaso(vaga());
    await tela.enviar("conferir_ocultar", await conferir({ o_que: "texto" }));
    expect(tela.texto()).toContain(a.emailParaACasa);
    expect(tela.texto()).toContain("Tiramos da vaga de Garçom");
    expect(tela.botoes()).toContain(a.ocultarOTexto);
  });

  it("frase recusada: o que foi escrito continua no campo, com o erro ao lado", async () => {
    respostas["caso/ocultar/conferir"] = de2("caso/ocultar/conferir", "frase_cita_denuncia");
    const tela = await abrirCaso(vaga());
    await tela.enviar("abrir_ocultar", await agir({ intencao: "abrir_ocultar" }));
    await tela.escrever("frase", "Denunciaram que só aceita homens.");
    await tela.enviar("conferir_ocultar", await conferir({ frase: "Denunciaram que só aceita homens." }));
    expect(tela.texto()).toContain(a.frase422.revela_denuncia);
    expect(tela.valor("frase")).toBe("Denunciaram que só aceita homens.");
  });

  it("prévia que mudou volta ao primeiro passo com o que foi escrito", async () => {
    respostas["caso/ocultar"] = de2("caso/ocultar", "previa_mudou");
    const tela = await abrirCaso(vaga());
    await tela.enviar("conferir_ocultar", await conferir());
    await tela.enviar("ocultar", await confirmar());
    expect(tela.texto()).toContain(a.recusas.previa_mudou.titulo);
    expect(tela.valor("frase")).toBe(FRASE);
    expect(tela.botoes()).toContain(a.continuar);
  });

  it("não foi feito: a tela do caso diz, e guarda o que foi escrito", async () => {
    const tela = await abrirCaso(vaga());
    await tela.enviar("ocultar", { erro: "nao_ocultou", rascunho: ESCRITO });
    expect(tela.texto()).toContain(a.recusas.nao_ocultou.titulo);
    expect(tela.valor("frase")).toBe(FRASE);
  });
});

/** Reexibir e separar: os outros dois pares de passos, com os mesmos cuidados. */
const MARCA = "FraseQueNaoPodeSobrar";
const OCULTADO = [{ vaga: "8b2f5c10-1d64-4f7a-a3c9-5e0d7b9a2c41", o_que: "vaga", em: "2026-12-26T14:12:00Z", funcao: "Garçom", inicio: "2026-12-29T21:00:00Z" }];
const oculta = () => ({ status: 200, corpo: { ...daVaga().corpo, ocultado: OCULTADO } });
const DE_VOLTA = { vaga: OCULTADO[0]?.vaga as string, o_que: "vaga", por_que: `${MARCA} a casa mostrou que não descumpre.` };
const VI = { o_que_viu: `${MARCA} parece haver alguém menor de idade.` };
const reexibir = (intencao: string, mais: Record<string, string> = {}) => agir({ intencao, versao: "9", confirmacao: "c-1", oferece: "1", ...DE_VOLTA, ...mais });
const separar = (intencao: string, mais: Record<string, string> = {}) => agir({ intencao, versao: "8", confirmacao: "c-2", ...VI, ...mais });
const outraPessoa = () => de("caso", "com_outra_pessoa");

describe("reexibir e separar: o que o Worker pede", () => {
  beforeEach(() => {
    respostas.caso = oculta();
    respostas["caso/reexibir/conferir"] = de2("caso/reexibir/conferir", "primeiro_saiu_vaga_publicada");
    respostas["caso/reexibir"] = de2("caso/reexibir", "primeiro_saiu");
    respostas["caso/separar/conferir"] = de2("caso/separar/conferir", "com_conteudo");
    respostas["caso/separar"] = de2("caso/separar", "escondido");
  });

  it("reexibir: sem dizer por quê, nada é conferido; conferir manda só o que o contrato pede", async () => {
    await expect(reexibir("conferir_reexibir", { por_que: "  " })).resolves.toMatchObject({ acao: { nome: "reexibir", erros: { por_que: "falta" } } });
    expect(operacoes()).toEqual(["caso"]);
    const volta = await reexibir("conferir_reexibir");
    expect(enviado("caso/reexibir/conferir")).toEqual([{ id: ID, versao: "9", ...DE_VOLTA }]);
    expect(volta.acao?.previa).toMatchObject({ envio: "automatico", oferece: true, cancelaPrimeiro: false, emails: [{ assunto: "[Frila] Atualização sobre a vaga publicada" }] });
  });

  it("reexibir: confirmar leva a chave do conteúdo e diz como está o e-mail de volta", async () => {
    await expect(reexibir("reexibir")).resolves.toEqual({ feito: { nome: "reexibir", oQue: "vaga", hora: "12:05", envio: "automatico", situacao: "na_fila", oferece: true } });
    await reexibir("reexibir");
    const [um, dois] = enviado("caso/reexibir");
    expect(um).toEqual({ id: ID, versao: "9", ...DE_VOLTA, confirmacao: "c-1", chave: expect.stringMatching(/^[0-9a-f-]{36}$/) as string });
    expect(dois).toEqual(um);
  });

  it.each(["nao_oculto", "conteudo_em_denuncia", "previa_mudou"])("reexibir recusado (%s): frase própria e o que foi escrito volta", async (recusa) => {
    respostas["caso/reexibir"] = de2("caso/reexibir", recusa);
    await expect(reexibir("reexibir")).resolves.toMatchObject({ erro: recusa, acao: { campos: DE_VOLTA } });
  });

  it("reexibir sem resposta: só a chave no caso diz que foi feito", async () => {
    respostas["caso/reexibir"] = falha;
    await expect(reexibir("reexibir")).resolves.toEqual({ erro: "nao_reexibiu", rascunho: DE_VOLTA });
    const chave = enviado("caso/reexibir")[0]?.chave;
    respostas.caso = { status: 200, corpo: { ...daVaga().corpo, feito_por_mim: [{ em: "2026-12-26T15:05:00Z", acao: "reexibir", chave, emails: [{ para: "quem_publicou", tipo: "volta", situacao: "a_mao" }] }] } };
    await expect(reexibir("reexibir")).resolves.toEqual({ feito: { nome: "reexibir", oQue: "vaga", hora: "12:05", envio: null, situacao: "a_mao", oferece: true } });
    expect(enviado("caso/reexibir")).toHaveLength(2);
  });

  it("separar: a palavra é conferida no Worker, e sem ela nada é separado", async () => {
    await expect(separar("separar", { palavra: "separa" })).resolves.toMatchObject({ acao: { nome: "separar", erros: { palavra: "falta" }, previa: { confirmacao: "2e6c9a04d1b7" } } });
    expect(operacoes()).not.toContain("caso/separar");
  });

  it.each([
    ["escondido", true],
    ["nada_escondido", false],
  ])("separar (%s): o caso sai da tela, dizendo se algo saiu do ar", async (resposta, oculto) => {
    respostas["caso/separar"] = de2("caso/separar", resposta);
    await expect(separar("separar", { palavra: " separar " })).rejects.toMatchObject({ status: 302 });
    expect(enviado("caso/separar")[0]).toEqual({ id: ID, versao: "8", ...VI, confirmacao: "c-2", chave: expect.stringMatching(/^[0-9a-f-]{36}$/) as string });
    const redirecionada = (await separar("separar", { palavra: "SEPARAR" }).catch((erro: unknown) => erro)) as Response;
    expect(redirecionada.headers.get("Location")).toBe("/equipe");
    expect(redirecionada.headers.get("Set-Cookie")).toContain(`__Host-frila-passado=${oculto ? 2 : 3}-1140;`);
    // Documento novo: nada do caso fica na memória nem no HTML da página que já estava aberta.
    expect(redirecionada.headers.get("X-Remix-Reload-Document")).toBe("true");
  });

  it("separar sem resposta, e o caso não abre mais: vai para uma tela sem o caso", async () => {
    respostas["caso/separar"] = falha;
    respostas.caso = de("caso", "caso_nao_encontrado");
    const volta = (await separar("separar", { palavra: "SEPARAR" }).catch((erro: unknown) => erro)) as Response;
    expect(volta.status).toBe(302);
    // A dúvida vai no endereço, sem nada do caso: o cookie é do sucesso, e o de outra aba não vira certeza deste envio.
    expect(volta.headers.get("Location")).toBe("/equipe?aviso=separar-em-duvida");
    expect(volta.headers.get("Set-Cookie")).toBeNull();
    expect(volta.headers.get("X-Remix-Reload-Document")).toBe("true");
    expect(operacoes()).toEqual(["caso/separar", "caso"]);
  });

  it.each(["precisa_codigo", "termo_pendente"])("ocultar e reexibir sem resposta e a releitura diz %s: a dúvida vem antes, em tela sem o caso", async (recusa) => {
    respostas["caso/ocultar"] = respostas["caso/reexibir"] = falha;
    respostas.caso = de("caso", recusa);
    const tocar = [
      ["ocultar", () => agir({ intencao: "ocultar", versao: "8", confirmacao: "c-1", o_que: "vaga", regra: "discriminacao", frase: MARCA })],
      ["reexibir", () => reexibir("reexibir")],
    ] as const;
    for (const [acao, enviar] of tocar) {
      const volta = (await enviar().catch((erro: unknown) => erro)) as Response;
      expect(volta.status).toBe(302);
      expect(volta.headers.get("Location")).toBe(`/equipe?aviso=${acao}-em-duvida`);
      expect(volta.headers.get("X-Remix-Reload-Document")).toBe("true");
      expect(volta.headers.get("Set-Cookie")).toBeNull();
    }
  });

  const PASSOS: [string, () => Promise<RetornoDaArea>][] = [
    ["conferir o reexibir", () => reexibir("conferir_reexibir")],
    ["mudar o reexibir", () => reexibir("abrir_reexibir")],
    ["erro de campo ao separar", () => separar("separar", { palavra: "x" })],
    ["mudar o separar", () => separar("abrir_separar")],
    ["recusa do reexibir", () => ((respostas["caso/reexibir"] = de2("caso/reexibir", "previa_mudou")), reexibir("reexibir"))],
    ["recusa do separar", () => ((respostas["caso/separar"] = de2("caso/separar", "previa_mudou")), separar("separar", { palavra: "SEPARAR" }))],
  ];

  it.each(PASSOS)("%s: quem perdeu o caso, ou não deu para ler, não recebe o que escreveu", async (_caminho, tocar) => {
    for (const leitura of [outraPessoa(), de("caso", "encerrado"), falha]) {
      respostas.caso = leitura;
      const volta = await tocar();
      expect(volta.acao).toBeUndefined();
      expect(JSON.stringify(volta)).not.toContain(MARCA);
    }
  });
});

describe("reexibir e separar: a tela", () => {
  beforeEach(() => {
    respostas.caso = oculta();
    respostas["caso/reexibir/conferir"] = de2("caso/reexibir/conferir", "primeiro_saiu_vaga_publicada");
    respostas["caso/reexibir"] = de2("caso/reexibir", "a_mao");
    respostas["caso/separar/conferir"] = de2("caso/separar/conferir", "sem_conteudo");
  });
  const comOculta = () => dadosDo("comigo_de_vaga", { ocultado: OCULTADO });

  it("o caso oculto oferece reexibir, pelo nome; separar não aparece na contestação", async () => {
    expect((await abrirCaso(comOculta())).botoes()).toEqual(expect.arrayContaining([a.reexibirAVaga, a.crianca]));
    await desmontar();
    expect((await abrirCaso(dadosDo("comigo_de_vaga", { ocultado: [{ ...OCULTADO[0], o_que: "texto" }] }))).botoes()).toContain(a.devolverOTexto);
    await desmontar();
    expect((await abrirCaso(dadosDo("comigo_contestacao"))).botoes()).not.toContain(a.crianca);
  });

  it("reexibir nos dois passos, com o e-mail inteiro e o que vai acontecer", async () => {
    const tela = await abrirCaso(comOculta());
    await tela.enviar("abrir_reexibir", await reexibir("abrir_reexibir", { por_que: "" }));
    expect(tela.texto()).toContain(a.porQueReexibir);
    await tela.enviar("conferir_reexibir", await reexibir("conferir_reexibir"));
    expect(tela.texto()).toContain(a.ofereceDeNovo);
    expect(tela.texto()).toContain(a.emailParaACasa);
    expect(tela.botoes()).toContain(a.reexibirAVaga);
    expect(tela.semCampos(a.reexibirAVaga)).toBe(true);
    await tela.enviar("reexibir", await reexibir("reexibir"), dadosDo("comigo_de_vaga"));
    expect(tela.texto()).toContain("A vaga voltou para a lista às 12:05");
    expect(tela.texto()).toContain(a.emailDepois.a_mao);
  });

  const atePalavra = async () => {
    const tela = await abrirCaso(dadosDo("comigo_de_turno"));
    await tela.enviar("abrir_separar", await separar("abrir_separar", { o_que_viu: "" }));
    expect(tela.texto()).toContain(a.quandoSeparar);
    await tela.enviar("conferir_separar", await separar("conferir_separar"));
    return tela;
  };

  it("separar nos dois passos pede a palavra, e diz quando nada sai do ar", async () => {
    const tela = await atePalavra();
    expect(tela.texto()).toContain(a.nadaSaiDoAr);
    expect(tela.texto()).toContain(a.paraConfirmar);
    expect(tela.botoes()).toContain(a.separarOCaso);
  });

  it("a conexão cai ao separar: tela sem motivo, protocolo, relato nem frase, e só o caminho da fila", async () => {
    const tela = await atePalavra();
    await tela.enviar("separar", "cai");
    expect(tela.texto()).toContain(a.separarDuvida.titulo);
    expect(tela.texto()).toContain(a.separarDuvida.corpo);
    for (const doCaso of [turno().corpo.relato as string, turno().corpo.protocolo_curto as string, textosDaArea.fila.motivos.assedio, MARCA]) expect(tela.texto()).not.toContain(doCaso);
    expect(tela.links()).toEqual([t.voltar]);
    // O "voltar" do navegador não pode cair no caso: a fila troca a entrada do histórico, em um documento novo.
    expect(await tela.tocarNoLink(t.voltar)).toEqual({ impedido: true, trocouPor: ["/equipe?aviso=separar-em-duvida"] });
    expect(tela.botoes()).toEqual([textosDaArea.sairDaArea]);
    expect(tela.valor("o_que_viu")).toBeUndefined();
    expect(tela.valor("confirmacao")).toBeUndefined();
  });

  it("a faixa de rede, ao separar, não fala do que foi escrito: não sobra nada na tela", async () => {
    const tela = await atePalavra();
    expect(tela.semCampos(a.separarOCaso)).toBe(true);
  });
});

/** Decidir e encerrar (contrato 0.2.156): não tem volta, e a prévia traz o e-mail inteiro. */
const de3 = (operacao: keyof typeof exemplos3, nome: string) => (exemplos3[operacao] as unknown as Record<string, Exemplo>)[nome] as Exemplo;
const DECIDIDO = { conclusao: "nao_descumpriu", frase: `${MARCA}: a vaga pede experiência, e isso é permitido` };
const encerrar = (intencao: string, mais: Record<string, string> = {}) => agir({ intencao, versao: "8", confirmacao: "c-3", ...DECIDIDO, ...mais });
/** O que a confirmação redireciona: para onde, com que cookie, em documento novo. */
const saida = async (mais: Record<string, string> = {}) => {
  const resposta = (await encerrar("encerrar", { palavra: "encerrar", ...mais }).catch((erro: unknown) => erro)) as Response;
  expect(resposta.status).toBe(302);
  expect(resposta.headers.get("X-Remix-Reload-Document")).toBe("true");
  return { para: resposta.headers.get("Location"), cookie: resposta.headers.get("Set-Cookie")?.split(";")[0] ?? null };
};
const encerradoPorMim = (chave: unknown, situacao = "na_fila", meu = true) => ({
  status: 200,
  corpo: { ...de("caso", "encerrado").corpo, encerrado_por_mim: meu, feito_por_mim: [{ em: "2026-12-26T16:02:00Z", acao: "encerrar", chave, emails: [{ para: "quem_denunciou", tipo: "resposta", situacao }] }] },
});

describe("decidir e encerrar: o que o Worker pede", () => {
  beforeEach(() => {
    respostas["caso/encerrar/conferir"] = de3("caso/encerrar/conferir", "nao_confirmado");
    respostas["caso/encerrar"] = de3("caso/encerrar", "saindo");
  });

  it("sem conclusão ou sem motivo, nada é conferido", async () => {
    await expect(encerrar("conferir_encerrar", { conclusao: "inventada", frase: " " })).resolves.toMatchObject({ acao: { nome: "encerrar", erros: { conclusao: "falta", frase: "falta" } } });
    expect(operacoes()).toEqual(["caso"]);
  });

  it("conferir manda só o que o contrato pede, e a falta e o perigo só quando marcados", async () => {
    const volta = await encerrar("conferir_encerrar");
    await encerrar("conferir_encerrar", { falta: "voltar", perigo_no_relato: "1" });
    expect(enviado("caso/encerrar/conferir")).toEqual([
      { id: ID, versao: "8", ...DECIDIDO },
      { id: ID, versao: "8", ...DECIDIDO, falta: "voltar", perigo_no_relato: true },
    ]);
    expect(volta.acao?.previa).toMatchObject({ confirmacao: "58e1a4f06bc9", envio: "automatico", emails: [{ assunto: "[Frila] Protocolo 3E94A1B6" }], encerrar: { sugereInformacao: true, passou24h: false, responderAte: "Responder até segunda, 04/01" } });
  });

  it("não descumpriu com algo ainda fora do ar pede para reexibir antes", async () => {
    respostas.caso = { status: 200, corpo: { ...turno().corpo, ocultado: OCULTADO } };
    const volta = await encerrar("conferir_encerrar");
    expect(volta.acao).toMatchObject({ erros: { conclusao: "reexibir_antes" } });
    expect(volta.acao?.previa).toBeUndefined();
    await expect(encerrar("conferir_encerrar", { conclusao: "descumpriu" })).resolves.toMatchObject({ acao: { previa: { encerrar: { vagaOculta: true } } } });
  });

  it.each([
    ["curta", { frase: "curta" }],
    ["com_contato", { frase: "revela_contato" }],
    ["com_nome", { frase: "revela_nome" }],
    ["falta_sem_escolha", { falta: "falta" }],
  ])("campo recusado (%s): o erro vai ao campo, com o que foi escrito", async (recusa, erros) => {
    respostas["caso/encerrar/conferir"] = de3("caso/encerrar/conferir", recusa);
    await expect(encerrar("conferir_encerrar")).resolves.toMatchObject({ acao: { campos: DECIDIDO, erros } });
  });

  it.each([
    ["sem_medida", "sem_medida"],
    ["falta_exige_medida", "falta_exige_medida"],
    ["previa_mudou", "previa_mudou"],
    ["acao_nao_cabe", "acao_nao_cabe"],
    ["falta_que_nao_ha", "previa_mudou"],
  ])("confirmação recusada (%s): frase própria e o que foi escrito volta", async (recusa, erro) => {
    respostas["caso/encerrar"] = de3("caso/encerrar", recusa);
    await expect(encerrar("encerrar", { palavra: "ENCERRAR" })).resolves.toMatchObject({ erro, acao: { campos: DECIDIDO } });
  });

  it("o motivo escrito para outra conclusão é pedido de novo, e não é conferido", async () => {
    const antes = { conclusao_antes: "descumpriu", frase_antes: `Uma linha\r\noutra linha ${MARCA}` };
    const volta = await encerrar("conferir_encerrar", { ...antes, frase: `Uma linha\noutra linha ${MARCA}` });
    expect(volta.acao).toMatchObject({ campos: { conclusao: "nao_descumpriu" }, erros: { frase: "outra_conclusao" } });
    expect(volta.acao?.campos.frase).toBeUndefined();
    expect(operacoes()).not.toContain("caso/encerrar/conferir");
  });

  it.each([
    ["reescrito para a nova", { conclusao_antes: "descumpriu", frase_antes: "o texto da vaga só aceitava homens" }],
    ["a mesma conclusão", { conclusao_antes: "nao_descumpriu", frase_antes: DECIDIDO.frase }],
  ])("motivo %s: é conferido", async (_qual, antes) => {
    await expect(encerrar("conferir_encerrar", antes)).resolves.toMatchObject({ acao: { previa: { confirmacao: "58e1a4f06bc9" } } });
    expect(enviado("caso/encerrar/conferir")).toEqual([{ id: ID, versao: "8", ...DECIDIDO }]);
  });

  it("a palavra é conferida no Worker: sem ela nada é encerrado", async () => {
    await expect(encerrar("encerrar", { palavra: "encerra" })).resolves.toMatchObject({ acao: { erros: { palavra: "falta" } } });
    expect(operacoes()).not.toContain("caso/encerrar");
  });

  it.each([
    ["saindo", "__Host-frila-passado=E-na_fila-1302"],
    ["a_mao", "__Host-frila-passado=E-a_mao-1302"],
    ["sem_destinatario", "__Host-frila-passado=E-sem_destinatario-1302"],
  ])("encerrado (%s): o caso sai da tela, em documento novo, dizendo como está o e-mail", async (resposta, cookie) => {
    respostas["caso/encerrar"] = de3("caso/encerrar", resposta);
    await expect(saida()).resolves.toEqual({ para: "/equipe", cookie });
    expect(enviado("caso/encerrar")[0]).toEqual({ id: ID, versao: "8", ...DECIDIDO, confirmacao: "c-3", chave: expect.stringMatching(/^[0-9a-f-]{36}$/) as string });
  });

  it("sem resposta: só o caso encerrado por mim, com a chave deste envio, diz que foi feito", async () => {
    respostas["caso/encerrar"] = falha;
    respostas.caso = outraPessoa();
    const duvida = { para: "/equipe?aviso=encerrar-em-duvida", cookie: null };
    await expect(saida()).resolves.toEqual(duvida);
    const chave = enviado("caso/encerrar")[0]?.chave;
    respostas.caso = encerradoPorMim(chave, "falhou");
    await expect(saida()).resolves.toEqual({ para: "/equipe", cookie: "__Host-frila-passado=E-falhou-1302" });
    for (const leitura of [encerradoPorMim("outra-chave"), encerradoPorMim(chave, "na_fila", false), turno(), falha, de("caso", "caso_nao_encontrado"), de("caso", "precisa_codigo"), de("caso", "termo_pendente")]) {
      respostas.caso = leitura;
      await expect(saida()).resolves.toEqual(duvida);
    }
    expect(new Set(enviado("caso/encerrar").map((pedido) => pedido.chave)).size).toBe(1);
  });

  const PASSOS: [string, () => Promise<RetornoDaArea>][] = [
    ["conferir", () => encerrar("conferir_encerrar")],
    ["mudar", () => encerrar("abrir_encerrar")],
    ["erro de campo", () => encerrar("conferir_encerrar", { conclusao: "" })],
    ["palavra errada", () => encerrar("encerrar", { palavra: "x" })],
    ["recusa", () => ((respostas["caso/encerrar"] = de3("caso/encerrar", "previa_mudou")), encerrar("encerrar", { palavra: "ENCERRAR" }))],
  ];

  it.each(PASSOS)("%s: quem perdeu o caso, ou não deu para ler, não recebe o que escreveu", async (_caminho, tocar) => {
    for (const leitura of [outraPessoa(), falha]) {
      respostas.caso = leitura;
      const volta = await tocar();
      expect(volta.acao).toBeUndefined();
      expect(JSON.stringify(volta)).not.toContain(MARCA);
    }
  });
});

describe("decidir e encerrar: a tela", () => {
  const caso = (mais: Record<string, unknown> = {}) => dadosDo("comigo_de_turno", mais);
  const abrirPasso = async (mais: Record<string, unknown> = {}) => {
    respostas.caso = { status: 200, corpo: { ...turno().corpo, ...mais } };
    const tela = await abrirCaso(caso(mais));
    await tela.enviar("abrir_encerrar", await agir({ intencao: "abrir_encerrar" }));
    return tela;
  };
  const atePalavra = async (previa = "nao_confirmado") => {
    respostas["caso/encerrar/conferir"] = de3("caso/encerrar/conferir", previa);
    const tela = await abrirPasso();
    await tela.enviar("conferir_encerrar", await encerrar("conferir_encerrar"));
    return tela;
  };

  it("o botão aparece na denúncia; contestação, foto e imagem íntima não têm", async () => {
    expect((await abrirCaso(caso())).botoes()).toContain(a.encerrar);
    for (const sem of [dadosDo("comigo_contestacao"), caso({ caminho: "foto" }), caso({ motivo: "conteudo_intimo" }), caso({ motivo: "violencia_mulher" })]) {
      await desmontar();
      expect((await abrirCaso(sem)).botoes()).not.toContain(a.encerrar);
    }
  });

  it("primeiro passo: a falta parada é perguntada, e sem medida a primeira conclusão diz o que falta", async () => {
    const semFalta = await abrirPasso();
    expect(semFalta.texto()).toContain(a.antesMedida);
    expect(semFalta.bloqueado("descumpriu")).toBe(true);
    expect(semFalta.bloqueado("nao_descumpriu")).toBe(false);
    expect(semFalta.texto()).not.toContain(a.faltaTitulo);
    // Em risco a linha do 190 já vai sempre: a marca de perigo é de discriminação e outro motivo.
    expect(semFalta.texto()).not.toContain(a.perigo);
    await desmontar();
    const comFalta = await abrirPasso({ falta_parada: true, motivo: "discriminacao" });
    expect(comFalta.texto()).toContain(a.faltaTitulo);
    expect(comFalta.texto()).toContain(a.anularContaComoMedida);
    expect(comFalta.bloqueado("descumpriu")).toBe(false);
    expect(comFalta.texto()).toContain(a.perigoAjuda);
    expect(comFalta.botoes()).toContain(a.continuar);
  });

  it("trocar a conclusão apaga o motivo e avisa; a primeira escolha não apaga nada", async () => {
    const tela = await abrirPasso();
    await tela.escrever("frase", MARCA);
    await tela.marcar("nao_descumpriu");
    expect(tela.valor("frase")).toBe(MARCA);
    expect(tela.texto()).not.toContain(a.motivoApagado);
    await tela.marcar("nao_confirmado");
    expect(tela.valor("frase")).toBe("");
    expect(tela.texto()).toContain(a.motivoApagado);
  });

  it("conferir mostra a conclusão, o que vai acontecer, o e-mail inteiro e pede a palavra", async () => {
    const tela = await atePalavra();
    expect(tela.texto()).toContain(a.conclusoes.nao_descumpriu);
    expect(tela.texto()).toContain(a.saiDaFila);
    expect(tela.texto()).toContain(a.sugereInformacao);
    expect(tela.texto()).toContain(a.emailParaQuemDenunciou);
    expect(tela.texto()).toContain("não encontrou informação suficiente");
    expect(tela.texto()).toContain(a.paraConfirmarEncerrar);
    expect(tela.botoes()).toContain(a.encerrarEEnviar);
    expect(tela.semCampos(a.encerrarEEnviar)).toBe(true);
  });

  it("sem envio automático, o botão não promete e-mail; o prazo de 24 horas passado é dito", async () => {
    const aMao = await atePalavra("a_mao");
    expect(aMao.texto()).toContain(a.semEnvioAoEncerrar.a_mao);
    expect(aMao.texto()).not.toContain(a.emailParaQuemDenunciou);
    expect(aMao.botoes()).toContain(a.encerrarOCaso);
    await desmontar();
    expect((await atePalavra("analise_passou_das_24h")).texto()).toContain(a.passou24h);
  });

  it("a conexão cai ao encerrar: tela sem o caso nem o motivo, só o caminho da fila", async () => {
    const tela = await atePalavra();
    await tela.enviar("encerrar", "cai");
    expect(tela.texto()).toContain(a.encerrarDuvida.titulo);
    expect(tela.texto()).toContain(a.encerrarDuvida.corpo);
    for (const doCaso of [turno().corpo.relato as string, turno().corpo.protocolo_curto as string, MARCA]) expect(tela.texto()).not.toContain(doCaso);
    expect(tela.links()).toEqual([t.voltar]);
    expect(tela.valor("frase")).toBeUndefined();
    // Não para a fila limpa: lá o sucesso de outra aba viraria a resposta deste envio.
    expect(await tela.tocarNoLink(t.voltar)).toEqual({ impedido: true, trocouPor: ["/equipe?aviso=encerrar-em-duvida"] });
  });

  it.each(["assumir", "passar", "ocultar", "reexibir", "separar", "encerrar", "informacao", "marcacao"] as const)("na dúvida do servidor sobre %s, o caminho é a fila", async (acao) => {
    const tela = await abrirCaso({ titulo: textosDaArea.tituloDaAba, tela: `${acao}_em_duvida` });
    expect(tela.links()).toEqual([t.voltar]);
    expect((await tela.tocarNoLink(t.voltar)).trocouPor).toEqual(["/equipe"]);
  });

  it("sem envio automático, a conferência mostra o motivo que será gravado e a marca de perigo", async () => {
    for (const previa of ["a_mao", "sem_destinatario"]) {
      const tela = await atePalavra(previa);
      expect(tela.texto()).toContain(a.seuMotivo);
      expect(tela.texto()).toContain(DECIDIDO.frase);
      expect(tela.texto()).toContain(a.conclusoes.nao_descumpriu);
      await desmontar();
    }
  });

  it.each([
    ["marcado agora", { motivo: "discriminacao" }, { perigo_no_relato: "1" }, a.perigoMarcadoAgora],
    ["não marcado", { motivo: "discriminacao" }, {}, a.perigoNaoMarcado],
    ["já marcado no caso", { motivo: "discriminacao", perigo_no_relato: true }, {}, a.perigoJaMarcado],
  ])("a conferência diz o perigo no relato: %s", async (_qual, doCaso, marcado, frase) => {
    respostas["caso/encerrar/conferir"] = de3("caso/encerrar/conferir", "a_mao");
    const tela = await abrirPasso(doCaso);
    await tela.enviar("conferir_encerrar", await encerrar("conferir_encerrar", marcado as Record<string, string>));
    expect(tela.texto()).toContain(frase);
  });
});

/** Pedir mais informação (contrato 0.2.156): o caso continua aberto e com a pessoa. */
const FALTA = `${MARCA}: em que parte do turno isso aconteceu`;
const informar = (intencao: string, mais: Record<string, string> = {}) => agir({ intencao, versao: "8", confirmacao: "c-4", o_que_falta: FALTA, ...mais });
const marcar = () => agir({ intencao: "ja_enviei_informacao", versao: "8" });
/** O caso com um pedido de informação, na situação dada. */
const PEDIDO = (situacao: string, marcado: string | null = null) => ({ pedido_de_informacao: { pedido_em: "2026-12-26T14:20:00Z", o_que_falta: "quem mais estava por perto", situacao, enviado_a_mao_em: marcado } });
const comFeito = (chave: unknown, acao: string) => ({ status: 200, corpo: { ...turno().corpo, feito_por_mim: [{ em: "2026-12-26T14:20:00Z", acao, chave }] } });

describe("pedir mais informação: o que o Worker pede", () => {
  beforeEach(() => {
    respostas["caso/informacao/conferir"] = de3("caso/informacao/conferir", "automatico");
    respostas["caso/informacao"] = de3("caso/informacao", "saindo");
    respostas["caso/informacao/ja-enviei"] = de3("caso/informacao/ja-enviei", "registrado");
  });

  it("sem dizer o que falta, nada é conferido", async () => {
    await expect(informar("conferir_informacao", { o_que_falta: "  " })).resolves.toMatchObject({ acao: { nome: "informacao", erros: { o_que_falta: "falta" } } });
    expect(operacoes()).toEqual(["caso"]);
  });

  it("conferir manda só o que o contrato pede, e o perigo só quando marcado", async () => {
    const volta = await informar("conferir_informacao");
    await informar("conferir_informacao", { perigo_no_relato: "1" });
    expect(enviado("caso/informacao/conferir")).toEqual([
      { id: ID, versao: "8", o_que_falta: FALTA },
      { id: ID, versao: "8", o_que_falta: FALTA, perigo_no_relato: true },
    ]);
    expect(volta.acao?.previa).toMatchObject({ confirmacao: "3f92c7a1d5e8", envio: "automatico", emails: [{ assunto: "[Frila] Protocolo 3E94A1B6" }], decidirAte: "Decidir até segunda, 04/01" });
  });

  it.each([
    ["curta", "curta"],
    ["com_contato", "revela_contato"],
    ["com_nome", "revela_nome"],
    ["campo_obrigatorio", "falta"],
  ])("campo recusado (%s): o erro vai ao campo, com o que foi escrito", async (recusa, erro) => {
    const corpo = de3("caso/informacao/conferir", recusa);
    respostas["caso/informacao/conferir"] = { ...corpo, corpo: { ...(corpo.corpo as object), ...(recusa === "campo_obrigatorio" ? { details: "o_que_falta" } : {}) } };
    await expect(informar("conferir_informacao")).resolves.toMatchObject({ acao: { campos: { o_que_falta: FALTA }, erros: { o_que_falta: erro } } });
  });

  it.each([
    ["ja_respondida", "ja_respondida"],
    ["conta_excluida", "conta_excluida"],
    ["prazo_de_analise_vencido", "fora_do_prazo"],
    ["previa_mudou", "previa_mudou"],
    ["acao_nao_cabe", "acao_nao_cabe"],
  ])("confirmação recusada (%s): frase própria e o que foi escrito volta", async (recusa, erro) => {
    respostas["caso/informacao"] = de3("caso/informacao", recusa);
    await expect(informar("informacao")).resolves.toMatchObject({ erro, acao: { campos: { o_que_falta: FALTA } } });
  });

  it.each([
    ["saindo", "automatico", "na_fila"],
    ["a_mao", "a_mao", "a_mao"],
  ])("pedido registrado (%s): diz como está o e-mail", async (resposta, envio, situacao) => {
    respostas["caso/informacao"] = de3("caso/informacao", resposta);
    await expect(informar("informacao")).resolves.toEqual({ feito: { nome: "informacao", hora: "11:20", envio, situacao } });
    expect(enviado("caso/informacao")).toEqual([{ id: ID, versao: "8", o_que_falta: FALTA, confirmacao: "c-4", chave: expect.stringMatching(/^[0-9a-f-]{36}$/) as string }]);
  });

  it("sem resposta: só a chave no caso diz que foi feito", async () => {
    respostas["caso/informacao"] = falha;
    await expect(informar("informacao")).resolves.toEqual({ erro: "nao_pediu", rascunho: { o_que_falta: FALTA } });
    respostas.caso = comFeito(enviado("caso/informacao")[0]?.chave, "pedir_informacao");
    await expect(informar("informacao")).resolves.toMatchObject({ feito: { nome: "informacao", envio: null } });
  });

  it("já enviei: um passo, com a mesma chave no toque repetido", async () => {
    await expect(marcar()).resolves.toEqual({ feito: { nome: "marcacao", hora: "11:40" } });
    await marcar();
    const [a, b] = enviado("caso/informacao/ja-enviei");
    expect(a).toEqual({ id: ID, versao: "8", chave: expect.stringMatching(/^[0-9a-f-]{36}$/) as string });
    expect(b).toEqual(a);
  });

  it("já enviei recusado ou sem resposta: não diz que ficou marcado sem a chave no caso", async () => {
    respostas["caso/informacao/ja-enviei"] = de3("caso/informacao/ja-enviei", "ja_respondida");
    await expect(marcar()).resolves.toMatchObject({ erro: "ja_respondida" });
    respostas["caso/informacao/ja-enviei"] = falha;
    await expect(marcar()).resolves.toEqual({ erro: "nao_marcou" });
    respostas.caso = comFeito(enviado("caso/informacao/ja-enviei")[0]?.chave, "ja_enviei_informacao");
    await expect(marcar()).resolves.toMatchObject({ feito: { nome: "marcacao" } });
  });

  it.each([
    ["informacao", () => ((respostas["caso/informacao"] = falha), informar("informacao"))],
    ["marcacao", () => ((respostas["caso/informacao/ja-enviei"] = falha), marcar())],
  ])("sem resposta e a releitura pede o código: a dúvida de %s vem antes, em tela neutra", async (acao, enviar) => {
    respostas.caso = de("caso", "precisa_codigo");
    const volta = (await enviar().catch((erro: unknown) => erro)) as Response;
    expect(volta.status).toBe(302);
    expect(volta.headers.get("Location")).toBe(`/equipe?aviso=${acao}-em-duvida`);
    expect(volta.headers.get("X-Remix-Reload-Document")).toBe("true");
  });

  it.each([
    ["conferir", () => informar("conferir_informacao")],
    ["mudar", () => informar("abrir_informacao")],
    ["erro de campo", () => informar("conferir_informacao", { o_que_falta: "" })],
    ["recusa", () => ((respostas["caso/informacao"] = de3("caso/informacao", "previa_mudou")), informar("informacao"))],
  ])("%s: quem perdeu o caso, ou não deu para ler, não recebe o que escreveu", async (_caminho, tocar) => {
    for (const leitura of [outraPessoa(), falha]) {
      respostas.caso = leitura;
      const volta = await tocar();
      expect(volta.acao).toBeUndefined();
      expect(JSON.stringify(volta)).not.toContain(MARCA);
    }
  });
});

describe("pedir mais informação: a tela", () => {
  beforeEach(() => void (respostas["caso/informacao"] = de3("caso/informacao", "saindo")));
  const caso = (mais: Record<string, unknown> = {}) => dadosDo("comigo_de_turno", mais);
  const abrirPasso = async (mais: Record<string, unknown> = {}) => {
    respostas.caso = { status: 200, corpo: { ...turno().corpo, ...mais } };
    const tela = await abrirCaso(caso(mais));
    await tela.enviar("abrir_informacao", await agir({ intencao: "abrir_informacao" }));
    return tela;
  };
  const conferido = async (previa = "automatico", mais: Record<string, unknown> = {}) => {
    respostas["caso/informacao/conferir"] = de3("caso/informacao/conferir", previa);
    const tela = await abrirPasso(mais);
    await tela.enviar("conferir_informacao", await informar("conferir_informacao"));
    return tela;
  };

  it("o botão aparece na denúncia dentro do prazo, sem pedido que tenha saído", async () => {
    for (const com of [caso(), caso(PEDIDO("a_mao")), caso(PEDIDO("falhou"))]) {
      expect((await abrirCaso(com)).botoes()).toContain(a.pedirInformacao);
      await desmontar();
    }
    for (const sem of [dadosDo("comigo_contestacao"), caso({ caminho: "foto" }), caso({ vencido: true }), caso(PEDIDO("na_fila")), caso(PEDIDO("enviado")), caso(PEDIDO("a_mao", "2026-12-26T14:40:00Z"))]) {
      expect((await abrirCaso(sem)).botoes()).not.toContain(a.pedirInformacao);
      await desmontar();
    }
  });

  it("o pedido feito aparece no caso, e só o que não saiu oferece marcar", async () => {
    for (const situacao of ["a_mao", "falhou", "sem_confirmacao"]) {
      const tela = await abrirCaso(caso(PEDIDO(situacao)));
      for (const trecho of [t.pedido.titulo, "quem mais estava por perto", t.pedido.situacoes[situacao as "a_mao"], a.marqueDepois]) expect(tela.texto()).toContain(trecho);
      expect(tela.botoes()).toContain(a.jaEnviei);
      expect(tela.semCampos(a.jaEnviei)).toBe(true);
      await desmontar();
    }
    for (const com of [PEDIDO("enviado"), PEDIDO("na_fila"), PEDIDO("a_mao", "2026-12-26T14:40:00Z")]) {
      expect((await abrirCaso(caso(com))).botoes()).not.toContain(a.jaEnviei);
      await desmontar();
    }
    expect((await abrirCaso(caso(PEDIDO("a_mao", "2026-12-26T14:40:00Z")))).texto()).toContain("Marcado como enviado pelo suporte");
  });

  it("primeiro passo: o caso continua aberto, o prazo aparece e a marca de perigo é de discriminação e outro motivo", async () => {
    const risco = await abrirPasso();
    expect(risco.texto()).toContain(a.continuaAberto);
    expect(risco.texto()).toContain("Decidir até");
    expect(risco.texto()).toContain(a.oQueFaltaAjuda);
    expect(risco.texto()).not.toContain(a.perigo);
    await desmontar();
    expect((await abrirPasso({ motivo: "outro" })).texto()).toContain(a.perigoAjuda);
  });

  it("conferir mostra o que vai ser pedido, o e-mail inteiro e o botão que envia", async () => {
    const tela = await conferido("automatico", { motivo: "discriminacao" });
    for (const trecho of [a.confiraPedido, a.seuPedido, FALTA, a.perigoNaoMarcado, a.soQuemDenunciou, a.emailParaQuemDenunciou, "faltam informações para decidir", "Decidir até segunda, 04/01"]) expect(tela.texto()).toContain(trecho);
    expect(tela.botoes()).toContain(a.enviarPedido);
    expect(tela.semCampos(a.enviarPedido)).toBe(true);
    await tela.enviar("informacao", await informar("informacao"), caso(PEDIDO("na_fila")));
    expect(tela.texto()).toContain("Pedido registrado às 11:20");
    expect(tela.texto()).toContain(a.pedidoDepois.na_fila);
    expect(tela.texto()).toContain(a.casoSegueAberto);
  });

  it("a sugestão do encerrar leva ao pedido, depois do botão final, e só quando dá para pedir", async () => {
    respostas["caso/encerrar/conferir"] = de3("caso/encerrar/conferir", "nao_confirmado");
    const tela = await abrirCaso(caso());
    await tela.enviar("conferir_encerrar", await encerrar("conferir_encerrar"));
    // O primeiro botão do formulário é o do "Enter": não pode ser o do pedido.
    const botoes = tela.botoes();
    expect(botoes.indexOf(a.encerrarEEnviar)).toBeLessThan(botoes.indexOf(a.pedirAntes));
    await tela.enviar("abrir_informacao", await agir({ intencao: "abrir_informacao" }));
    expect(tela.texto()).toContain(a.oQueFalta);
    await desmontar();
    const semPedir = await abrirCaso(caso(PEDIDO("enviado")));
    await semPedir.enviar("conferir_encerrar", await encerrar("conferir_encerrar"));
    expect(semPedir.botoes()).not.toContain(a.pedirAntes);
  });
});

/**
 * A regra da dúvida, em tabela. Depois de um confirmar sem resposta: a chave no caso é feito; o caso ainda da pessoa sem a
 * chave é não feito; qualquer outra coisa é dúvida, em tela neutra.
 */
const sem = (mais: Record<string, string> = {}) => mais;
const ACOES = {
  assumir: { operacao: "caso/assumir", tocar: () => agir({ intencao: "assumir", versao: "7" }), intencao: "assumir", nao: { erro: "ja_era_seu" }, titulo: () => t.assumirDuvida.titulo },
  passar: { operacao: "caso/passar", tocar: () => agir({ intencao: "passar", versao: "8", por_que: "sem_tempo" }), intencao: "passar", nao: { erro: "nao_passou" }, titulo: () => t.passarDuvida.titulo },
  ocultar: { operacao: "caso/ocultar", tocar: () => agir({ intencao: "ocultar", versao: "8", confirmacao: "c-1", o_que: "vaga", regra: "discriminacao", frase: MARCA }), intencao: "ocultar", nao: { erro: "nao_ocultou", rascunho: { o_que: "vaga", regra: "discriminacao", frase: MARCA } }, titulo: () => a.ocultarDuvida.titulo },
  reexibir: { operacao: "caso/reexibir", tocar: () => reexibir("reexibir", sem()), intencao: "reexibir", nao: { erro: "nao_reexibiu", rascunho: DE_VOLTA }, titulo: () => a.reexibirDuvida.titulo },
  separar: { operacao: "caso/separar", tocar: () => separar("separar", { palavra: "SEPARAR" }), intencao: "separar", nao: null, titulo: () => a.separarDuvida.titulo },
  encerrar: { operacao: "caso/encerrar", tocar: () => encerrar("encerrar", { palavra: "ENCERRAR" }), intencao: "encerrar", nao: null, titulo: () => a.encerrarDuvida.titulo },
  informacao: { operacao: "caso/informacao", tocar: () => informar("informacao"), intencao: "informacao", nao: { erro: "nao_pediu", rascunho: { o_que_falta: FALTA } }, titulo: () => a.informarDuvida.titulo },
  marcacao: { operacao: "caso/informacao/ja-enviei", tocar: () => marcar(), intencao: "ja_enviei_informacao", nao: { erro: "nao_marcou" }, titulo: () => a.marcarDuvida.titulo },
  reativar: { operacao: "caso/reativar", tocar: () => contestar("reativar"), intencao: "reativar", nao: null, titulo: () => a.reativarDuvida.titulo },
  manter: { operacao: "caso/manter", tocar: () => contestar("manter", { palavra: "MANTER" }), intencao: "manter", nao: null, titulo: () => a.manterDuvida.titulo },
} as const;
type Acao = keyof typeof ACOES;
const TODAS = Object.keys(ACOES) as Acao[];

const encerradoDeOutro = () => ({ status: 200, corpo: { ...de("caso", "encerrado").corpo, encerrado_por_mim: false } });
const EM_DUVIDA: [string, () => Exemplo][] = [
  ["outra pessoa pegou", outraPessoa],
  ["encerrado por outra pessoa", encerradoDeOutro],
  ["voltou à fila", () => de("caso", "livre")],
  ["pede o código", () => de("caso", "precisa_codigo")],
  ["pede o termo", () => de("caso", "termo_pendente")],
  ["o caso não abre mais", () => de("caso", "caso_nao_encontrado")],
  ["a leitura falha", () => falha],
];

/** Assumir lê o caso antes de mandar, para a aba velha: ali ele ainda está livre. */
const reler = (acao: Acao, depois: Exemplo) => (acao === "assumir" ? [de("caso", "livre"), depois] : depois);
/** Envia sem resposta. O redirecionamento sai como o endereço, o documento novo e o cookie. */
async function semRespostaDe(acao: Acao, depois: Exemplo) {
  respostas[ACOES[acao].operacao] = falha;
  respostas.caso = reler(acao, depois);
  const volta: unknown = await ACOES[acao].tocar().catch((erro: unknown) => erro);
  if (!(volta instanceof Response)) return volta as RetornoDaArea;
  return { para: volta.headers.get("Location"), novo: volta.headers.get("X-Remix-Reload-Document"), cookie: volta.headers.get("Set-Cookie")?.split(";")[0] ?? null };
}

const SEM_VOLTA: Acao[] = ["separar", "encerrar", "reativar", "manter"];
/** Como o caso chama cada ação no que a pessoa fez. */
const NO_CASO: Partial<Record<Acao, string>> = { manter: "manter_suspensao" };
const duvidaDe = (acao: Acao) => ({ para: `/equipe?aviso=${acao}-em-duvida`, novo: "true", cookie: null });
/** Como o servidor mostra o caso depois de ter gravado: o separado some, o encerrado diz que fui eu, o resto é meu. */
const gravado = (acao: Acao, chave: unknown): Exemplo =>
  acao === "separar"
    ? de("caso", "caso_nao_encontrado")
    : acao === "encerrar"
      ? encerradoPorMim(chave)
      : acao === "reativar" || acao === "manter"
        ? { status: 200, corpo: { ...encerradoPorMim(chave).corpo, feito_por_mim: [{ em: "2026-12-26T16:20:00Z", acao: NO_CASO[acao] ?? acao, chave }] } }
      : { status: 200, corpo: { ...turno().corpo, feito_por_mim: [{ em: "2026-12-26T16:02:00Z", acao, chave }] } };

describe("a regra da dúvida: o que a releitura responde", () => {
  it.each(TODAS.flatMap((acao) => EM_DUVIDA.map(([leitura, depois]) => [acao, leitura, depois] as const)))("%s, e %s: dúvida, em documento novo, sem nada do caso", async (acao, _leitura, depois) => {
    await expect(semRespostaDe(acao, depois())).resolves.toEqual({ para: `/equipe?aviso=${acao}-em-duvida`, novo: "true", cookie: null });
  });

  it.each(TODAS.filter((acao) => !SEM_VOLTA.includes(acao)))("%s, e o caso ainda é meu sem a chave: não foi feito", async (acao) => {
    await expect(semRespostaDe(acao, turno())).resolves.toEqual(ACOES[acao].nao);
  });

  // O prazo do envio é curto, e o servidor pode gravar depois da releitura: sem volta, nunca se afirma que não foi.
  it.each(SEM_VOLTA)("%s, e o caso ainda é meu sem a chave: dúvida, sem rascunho", async (acao) => {
    await expect(semRespostaDe(acao, turno())).resolves.toEqual(duvidaDe(acao));
  });

  it.each(SEM_VOLTA)("%s, com a gravação chegando depois da releitura: a tela já era a dúvida, e continua", async (acao) => {
    await expect(semRespostaDe(acao, turno())).resolves.toEqual(duvidaDe(acao));
    respostas.caso = gravado(acao, enviado(ACOES[acao].operacao)[0]?.chave);
    const base = argumentos(undefined, "equipe") as { request: Request };
    const lida = (await outras.loader({ ...base, request: new Request(`https://frilabr.com/app/equipe?aviso=${acao}-em-duvida`) } as never)) as unknown as { data: { tela: string } };
    expect(lida.data.tela).toBe(`${acao}_em_duvida`);
  });

  it.each(TODAS)("%s, e o servidor gravou: a releitura diz feito (o separado some, e fica a dúvida)", async (acao) => {
    await semRespostaDe(acao, turno());
    const chave = enviado(ACOES[acao].operacao)[0]?.chave;
    const volta = await semRespostaDe(acao, gravado(acao, chave));
    const FEITO: Record<Acao, unknown> = {
      assumir: {},
      passar: { para: "/equipe", novo: null, cookie: "__Host-frila-passado=1" },
      ocultar: { feito: expect.objectContaining({ nome: "ocultar", hora: "13:02" }) as unknown },
      reexibir: { feito: expect.objectContaining({ nome: "reexibir", hora: "13:02" }) as unknown },
      separar: duvidaDe("separar"),
      encerrar: { para: "/equipe", novo: "true", cookie: "__Host-frila-passado=E-na_fila-1302" },
      informacao: { feito: expect.objectContaining({ nome: "informacao", hora: "13:02" }) as unknown },
      marcacao: { feito: { nome: "marcacao", hora: "13:02" } },
      // O caso encerrado não traz o e-mail nestes exemplos: o aviso vai só com a hora.
      reativar: { para: "/equipe", novo: "true", cookie: "__Host-frila-passado=C-reativada-sem-1320" },
      manter: { para: "/equipe", novo: "true", cookie: "__Host-frila-passado=C-mantida-sem-1320" },
    };
    expect(volta).toEqual(FEITO[acao]);
  });
});

describe("a regra da dúvida: a conexão cai no navegador", () => {
  it("no mesmo endereço, a dúvida não se desfaz com uma resposta que chegue depois", async () => {
    const tela = await abrirCaso(dadosDo("comigo_de_turno"));
    await tela.enviar("passar", "cai");
    await tela.enviar("continuar", {}, dadosDo("comigo_de_turno"));
    expect(tela.texto()).toContain(t.passarDuvida.titulo);
    expect(tela.texto()).not.toContain(RELATO);
  });

  const INICIAL: Record<Acao, () => DadosDaArea> = {
    assumir: () => dadosDo("livre"),
    passar: () => dadosDo("comigo_de_turno"),
    ocultar: () => dadosDo("comigo_de_vaga"),
    reexibir: () => dadosDo("comigo_de_vaga", { ocultado: OCULTADO }),
    separar: () => dadosDo("comigo_de_turno"),
    encerrar: () => dadosDo("comigo_de_turno"),
    informacao: () => dadosDo("comigo_de_turno"),
    marcacao: () => dadosDo("comigo_de_turno", PEDIDO("a_mao")),
    reativar: () => dadosDo("comigo_contestacao"),
    manter: () => dadosDo("comigo_contestacao"),
  };

  it.each(TODAS.flatMap((acao) => [[acao, "os dados ficam"], [acao, "a releitura mostra o caso com outra pessoa"]] as const))("%s, e %s: tela neutra, sem caso nem rascunho", async (acao, releitura) => {
    const tela = await abrirCaso(INICIAL[acao]());
    await tela.enviar(ACOES[acao].intencao, "cai", releitura === "os dados ficam" ? undefined : dadosDo("com_outra_pessoa"));
    expect(tela.texto()).toContain(ACOES[acao].titulo());
    for (const doCaso of [RELATO, turno().corpo.protocolo_curto as string, contestado().corpo.protocolo_curto as string, CONTESTOU, t.tomaramCorpo, t.naoEsta]) expect(tela.texto()).not.toContain(doCaso);
    expect(tela.links()).toEqual([t.voltar]);
    expect(tela.botoes()).toEqual([textosDaArea.sairDaArea]);
    expect(await tela.tocarNoLink(t.voltar)).toEqual({ impedido: true, trocouPor: [`/equipe?aviso=${acao}-em-duvida`] });
  });
});

/** Responder (contrato 0.2.156): encerrados sem resposta a quem denunciou. Sem relato nem nome; ninguém assume. */
const LISTA = "/equipe/responder";
const ITEM = `/equipe/responder/${ID}`;
const ESCRITA = { conclusao: "nao_descumpriu", frase: `${MARCA}: a vaga pede experiência, e isso é permitido` };
const item = (nome = "sem_conclusao", mais: Record<string, unknown> = {}): Exemplo => {
  const exemplo = de3("responder/caso", nome);
  return { status: 200, corpo: { ...(exemplo.corpo as object), ...mais } };
};
const noResponder = (campos?: Record<string, string>, caminho = `equipe/responder/${ID}`) => {
  const base = argumentos(campos, caminho) as { request: Request };
  return { ...base, request: new Request(`https://frilabr.com/app/${caminho}`, campos ? { method: "POST", body: new URLSearchParams(campos) } : {}) } as never;
};
const responder = (intencao: string, mais: Record<string, string> = {}) =>
  outras.action(noResponder({ intencao, versao: "12", confirmacao: "c-9", ...ESCRITA, ...mais })) as Promise<RetornoDaArea>;
const carregarResponder = (caminho = `equipe/responder/${ID}`) => outras.loader(noResponder(undefined, caminho)) as Promise<unknown>;
const redireciona = async (envio: Promise<unknown>) => {
  const volta = (await envio.catch((erro: unknown) => erro)) as Response;
  expect(volta.status).toBe(302);
  return { para: volta.headers.get("Location"), novo: volta.headers.get("X-Remix-Reload-Document"), cookie: volta.headers.get("Set-Cookie")?.split(";")[0] ?? null };
};
/** O item como a tela o recebe do Worker. */
const dadosDoItem = (nome = "sem_conclusao", mais: Record<string, unknown> = {}): DadosDaArea => ({
  titulo: textosDaArea.tituloDaAba,
  tela: "resposta",
  item: itemNaTela({ ...(item(nome).corpo as object), ...mais } as never, AGORA),
});

describe("Responder: o que o Worker entrega", () => {
  beforeEach(() => {
    respostas.responder = de3("responder", "com_itens");
    respostas["responder/caso"] = item();
  });

  it("a lista traz só o que a tela mostra, com o estado de cada um", async () => {
    const dados = (await carregarResponder("equipe/responder")) as { tela: string; lista: { linhas: { estado: string; situacao: string }[] } };
    expect(dados.tela).toBe("responder");
    expect(dados.lista.linhas.map((linha) => linha.estado)).toEqual([expect.stringMatching(/^Encerrado por Bruno, /) as string, a2.estados.a_mao, a2.estados.automatico_nao_saiu, a2.estados.conta_excluida]);
    expect(Object.keys(dados.lista.linhas[0] as object).sort()).toEqual(["estado", "id", "motivo", "prazo", "protocolo", "situacao"]);
  });

  it("relato ou nome que viesse a mais não desce para a tela, nem na lista nem no item", async () => {
    const extra = { relato: "RelatoQueNaoEntra", nome: "NomeQueNaoEntra", quem_denunciou: "NomeQueNaoEntra" };
    const lista = de3("responder", "com_itens").corpo as { itens: object[] };
    respostas.responder = { status: 200, corpo: { ...lista, itens: lista.itens.map((linha) => ({ ...linha, ...extra })) } };
    respostas["responder/caso"] = item("sem_conclusao", extra);
    for (const caminho of ["equipe/responder", `equipe/responder/${ID}`]) expect(JSON.stringify(await carregarResponder(caminho))).not.toMatch(/QueNaoEntra/);
  });

  it.each(["ja_respondida", "acao_nao_cabe"])("item que não está mais em Responder (%s): a tela diz só isso", async (recusa) => {
    respostas["responder/caso"] = de3("responder/caso", recusa);
    await expect(carregarResponder()).resolves.toEqual({ titulo: textosDaArea.tituloDaAba, tela: "resposta", item: "saiu" });
  });

  it("item que não existe para a pessoa (separado, por exemplo) e servidor sem resposta não são a mesma coisa", async () => {
    respostas["responder/caso"] = de3("responder/caso", "caso_nao_encontrado");
    await expect(carregarResponder()).resolves.toMatchObject({ item: "saiu" });
    respostas["responder/caso"] = falha;
    await expect(carregarResponder()).resolves.toMatchObject({ item: null });
    respostas["responder/caso"] = de3("responder/caso", "rota_inexistente");
    await expect(carregarResponder()).rejects.toMatchObject({ init: { status: 404 } });
  });

  it("sem o código em dia, a entrada vem antes", async () => {
    respostas.responder = de3("responder", "precisa_codigo");
    await expect(carregarResponder("equipe/responder")).resolves.toMatchObject({ tela: "codigo" });
  });
});

describe("Responder: o que o Worker pede", () => {
  beforeEach(() => {
    respostas["responder/caso"] = item();
    respostas["responder/conferir"] = de3("responder/conferir", "no_prazo");
    respostas["responder/enviar"] = de3("responder/enviar", "saindo");
    respostas["responder/ja-respondi"] = de3("responder/ja-respondi", "registrado");
    respostas["responder/baixa"] = de3("responder/baixa", "baixado");
  });

  it("sem conclusão ou sem motivo, nada é conferido", async () => {
    await expect(responder("conferir_resposta", { conclusao: "inventada", frase: " " })).resolves.toMatchObject({ passoDaResposta: { erros: { conclusao: "falta", frase: "falta" } } });
    expect(operacoes()).toEqual(["responder/caso"]);
  });

  it("conferir manda só o que o contrato pede, e o perigo só quando marcado", async () => {
    const volta = await responder("conferir_resposta");
    await responder("conferir_resposta", { perigo_no_relato: "1" });
    expect(enviado("responder/conferir")).toEqual([
      { id: ID, versao: "12", ...ESCRITA },
      { id: ID, versao: "12", ...ESCRITA, perigo_no_relato: true },
    ]);
    expect(volta.passoDaResposta?.previa).toMatchObject({ confirmacao: "61c8f0a3b7d2", envio: "automatico", passou24h: false, responderAte: "Responder até segunda, 04/01" });
  });

  it("o motivo escrito para outra conclusão é pedido de novo, e não é conferido", async () => {
    const volta = await responder("conferir_resposta", { conclusao_antes: "descumpriu", frase_antes: ESCRITA.frase });
    expect(volta.passoDaResposta).toEqual({ campos: { conclusao: "nao_descumpriu" }, erros: { frase: "outra_conclusao" } });
    expect(operacoes()).not.toContain("responder/conferir");
  });

  it.each([
    ["curta", "curta"],
    ["com_contato", "revela_contato"],
    ["com_nome", "revela_nome"],
  ])("campo recusado (%s): o erro vai ao campo, com o que foi escrito", async (recusa, erro) => {
    respostas["responder/conferir"] = de3("responder/conferir", recusa);
    await expect(responder("conferir_resposta")).resolves.toMatchObject({ passoDaResposta: { campos: ESCRITA, erros: { frase: erro } } });
  });

  it.each(["caso_mudou", "sem_medida", "automatico_pendente", "conta_excluida", "previa_mudou", "acao_nao_cabe"])("envio recusado (%s): frase própria e o que foi escrito volta", async (recusa) => {
    respostas["responder/enviar"] = de3("responder/enviar", recusa);
    await expect(responder("enviar_resposta")).resolves.toMatchObject({ erro: recusa, passoDaResposta: { campos: ESCRITA } });
  });

  it.each([
    ["já respondido", () => de3("responder/caso", "ja_respondida"), "saiu_de_responder"],
    ["separado (não existe para a pessoa)", () => de3("responder/caso", "caso_nao_encontrado"), "saiu_de_responder"],
    ["código vencido", () => de3("responder", "precisa_codigo"), "precisa_codigo"],
    ["leitura que falha", () => falha, "abrir_sem_resposta"],
  ])("o item %s: nenhum passo devolve o que foi escrito, nem o caso que vier na recusa", async (_qual, leitura, erro) => {
    respostas["responder/caso"] = leitura();
    for (const intencao of ["conferir_resposta", "escrever_resposta"]) {
      const volta = await responder(intencao);
      expect(volta.erro).toBe(erro);
      expect(volta.passoDaResposta).toBeUndefined();
      expect(volta.caso).toBeUndefined();
      expect(JSON.stringify(volta)).not.toContain(MARCA);
    }
  });

  it("a recusa que traz o caso não o leva para a tela", async () => {
    respostas["responder/enviar"] = de3("responder/enviar", "ja_respondida");
    await expect(responder("enviar_resposta")).resolves.toEqual({ erro: "saiu_de_responder" });
  });

  it.each([
    ["enviar_resposta", "responder/enviar", "saindo", "R-saindo-1505"],
    ["enviar_resposta", "responder/enviar", "a_mao", expect.stringMatching(/^__Host-frila-passado=R-guardada-\d{4}$/) as string],
    ["ja_respondi", "responder/ja-respondi", "registrado", "R-respondida-1510"],
    ["dar_baixa", "responder/baixa", "baixado", "R-baixa-1512"],
  ])("%s confirmado (%s, %s): volta para a lista em documento novo, dizendo o que foi feito", async (intencao, operacao, exemplo, cookie) => {
    respostas[operacao] = de3(operacao as "responder/enviar", exemplo);
    const volta = await redireciona(responder(intencao));
    expect(volta).toEqual({ para: "/equipe/responder", novo: "true", cookie: typeof cookie === "string" ? `__Host-frila-passado=${cookie}` : cookie });
  });

  it("cada envio manda só o que o contrato pede, e o toque repetido usa a mesma chave", async () => {
    for (let vez = 0; vez < 2; vez++) {
      await redireciona(responder("enviar_resposta"));
      await redireciona(responder("ja_respondi"));
      await redireciona(responder("dar_baixa"));
    }
    const chave = expect.stringMatching(/^[0-9a-f-]{36}$/) as string;
    const [enviar, outra] = enviado("responder/enviar");
    expect(enviar).toEqual({ id: ID, versao: "12", ...ESCRITA, confirmacao: "c-9", chave });
    expect(outra).toEqual(enviar);
    expect(enviado("responder/ja-respondi")[0]).toEqual({ id: ID, versao: "12", conclusao: "nao_descumpriu", chave });
    expect(enviado("responder/ja-respondi")[1]).toEqual(enviado("responder/ja-respondi")[0]);
    expect(enviado("responder/baixa")[0]).toEqual({ id: ID, versao: "12", chave });
    expect(enviado("responder/baixa")[1]).toEqual(enviado("responder/baixa")[0]);
  });

  it("já respondi sem conclusão escolhida não a manda, e a falta dela volta ao campo", async () => {
    respostas["responder/ja-respondi"] = { status: 422, corpo: { code: "campo_obrigatorio", message: "campo_obrigatorio", details: "conclusao" } };
    const volta = await responder("ja_respondi", { conclusao: "" });
    expect(enviado("responder/ja-respondi")[0]).not.toHaveProperty("conclusao");
    expect(volta.passoDaResposta?.erros).toEqual({ conclusao: "falta" });
  });

  /** O item não diz o que cada pessoa fez: sem chave para conferir, todo confirmar sem resposta é dúvida. */
  const CONFIRMAR = [
    ["enviar_resposta", "responder/enviar", "resposta"],
    ["ja_respondi", "responder/ja-respondi", "registro"],
    ["dar_baixa", "responder/baixa", "registro"],
  ] as const;
  const DEPOIS: [string, () => Exemplo][] = [
    ["o item continua pendente", () => item()],
    ["já respondido", () => de3("responder/caso", "ja_respondida")],
    ["não existe mais", () => de3("responder/caso", "caso_nao_encontrado")],
    ["a leitura falha", () => falha],
  ];
  it.each(CONFIRMAR.flatMap((envio) => DEPOIS.map(([quando, leitura]) => [...envio, quando, leitura] as const)))("%s sem resposta (%s, %s), e %s: dúvida neutra, sem reler o item", async (intencao, operacao, duvida, _quando, leitura) => {
    respostas[operacao] = falha;
    respostas["responder/caso"] = leitura();
    await expect(redireciona(responder(intencao))).resolves.toEqual({ para: `/equipe/responder?aviso=${duvida}-em-duvida`, novo: "true", cookie: null });
    expect(operacoes()).toEqual([operacao]);
  });

  it("os avisos são de cada aba: o do Responder não se gasta na fila, nem o contrário", async () => {
    respostas.responder = de3("responder", "com_itens");
    respostas.fila = de("fila", "com_casos");
    const ler = async (caminho: string, cookie: string) => {
      const request = new Request(`https://frilabr.com/app/${caminho}`, { headers: { Cookie: `__Host-frila-passado=${cookie}` } });
      return (await outras.loader({ ...(noResponder(undefined, caminho) as object), request } as never)) as unknown as { data?: Record<string, unknown>; respondido?: unknown; separado?: unknown };
    };
    expect((await ler("equipe/responder", "R-saindo-1505")).data).toMatchObject({ respondido: { tipo: "saindo", hora: "15:05" } });
    expect(await ler("equipe", "R-saindo-1505")).not.toHaveProperty("data");
    expect(await ler("equipe/responder", "2-1140")).not.toHaveProperty("data");
    expect((await ler("equipe", "2-1140")).data).toHaveProperty("separado");
  });
});

describe("Responder: a tela", () => {
  beforeEach(() => {
    respostas["responder/caso"] = item();
    respostas["responder/conferir"] = de3("responder/conferir", "no_prazo");
  });
  const conferido = async (previa = "no_prazo") => {
    respostas["responder/conferir"] = de3("responder/conferir", previa);
    const tela = await abrirCaso(dadosDoItem(), ITEM);
    await tela.enviar("conferir_resposta", await responder("conferir_resposta"));
    return tela;
  };

  it("a lista: abas com a atual marcada, cada item com prazo e estado, e a vazia dita", async () => {
    const lista = (de3("responder", "com_itens").corpo) as never;
    const tela = await abrirCaso({ titulo: textosDaArea.tituloDaAba, tela: "responder", lista: listaNaTela(lista, AGORA) }, LISTA);
    for (const trecho of [a2.intro, "Responder até", "Venceu", a2.estados.a_mao, a2.estados.conta_excluida, "3E94A1B6"]) expect(tela.texto()).toContain(trecho);
    expect(tela.destino(textosDaArea.fila.titulo)).toBe("/equipe");
    await desmontar();
    const vazia = await abrirCaso({ titulo: textosDaArea.tituloDaAba, tela: "responder", lista: listaNaTela(de3("responder", "vazia").corpo as never, AGORA) }, LISTA);
    expect(vazia.texto()).toContain(a2.vazia);
  });

  it("escrever: o que está guardado vem preenchido, e o já respondi fica atrás da explicação, depois do botão principal", async () => {
    const tela = await abrirCaso(dadosDoItem("sem_conclusao", { conclusao: "nao_confirmado", frase: "motivo guardado no encerramento" }), ITEM);
    expect(tela.valor("frase")).toBe("motivo guardado no encerramento");
    expect(tela.valor("frase_antes")).toBe("motivo guardado no encerramento");
    expect(tela.valor("conclusao_antes")).toBe("nao_confirmado");
    expect(tela.texto()).toContain(a2.jaRespondiAjuda);
    const botoes = tela.botoes();
    expect(botoes.indexOf(a.continuar)).toBeLessThan(botoes.indexOf(a2.registrar));
  });

  it("conferir mostra conclusão, motivo, e-mail, prazo e o botão que envia", async () => {
    const tela = await conferido("atrasada");
    for (const trecho of [a2.confira, a.conclusoes.nao_descumpriu, ESCRITA.frase, a.emailParaQuemDenunciou, "Esta resposta passou do prazo", "Responder até segunda, 04/01", a2.semVolta]) expect(tela.texto()).toContain(trecho);
    expect(tela.botoes()).toContain(a2.enviar);
    expect(tela.semCampos(a2.enviar)).toBe(true);
  });

  it("sem envio automático, o botão guarda e não promete e-mail", async () => {
    const tela = await conferido("a_mao");
    expect(tela.texto()).toContain(a2.semEnvio.a_mao);
    expect(tela.texto()).toContain(ESCRITA.frase);
    expect(tela.botoes()).toContain(a2.guardar);
    expect(tela.botoes()).not.toContain(a2.enviar);
    expect(tela.texto()).not.toContain(a2.semVolta);
  });

  it("os outros estados: texto travado, à mão e conta excluída", async () => {
    const travado = await abrirCaso(dadosDoItem("automatico_nao_saiu"), ITEM);
    for (const trecho of [a2.textoTravado, "Uma pessoa da equipe analisou", a2.jaRespondi]) expect(travado.texto()).toContain(trecho);
    expect(travado.botoes()).not.toContain(a.continuar);
    expect(travado.valor("frase")).toBeUndefined();
    await desmontar();
    const aMao = await abrirCaso(dadosDoItem("a_mao"), ITEM);
    for (const trecho of [a2.estados.a_mao, "o texto da vaga só aceitava homens", a2.registrar]) expect(aMao.texto()).toContain(trecho);
    // Com conclusão guardada, não há o que escolher.
    expect(aMao.valor("conclusao")).toBeUndefined();
    expect(aMao.botoes()).not.toContain(a.continuar);
    await desmontar();
    const excluida = await abrirCaso(dadosDoItem("conta_excluida"), ITEM);
    expect(excluida.texto()).toContain(a2.excluida);
    expect(excluida.botoes()).toContain(a2.darBaixa);
    expect(excluida.botoes()).not.toContain(a2.registrar);
  });

  it("o envio disse que o item saiu: o formulário sai, mesmo com a releitura ainda mostrando o item", async () => {
    const tela = await conferido();
    await tela.enviar("enviar_resposta", { erro: "saiu_de_responder" });
    expect(tela.texto()).toContain(a2.recusas.saiu_de_responder.titulo);
    expect(tela.botoes()).not.toContain(a.continuar);
    expect(tela.texto()).not.toContain(MARCA);
  });

  it("item que saiu: nada do que foi escrito continua na tela", async () => {
    const tela = await conferido();
    await tela.enviar("enviar_resposta", { erro: "saiu_de_responder" }, { titulo: textosDaArea.tituloDaAba, tela: "resposta", item: "saiu" });
    expect(tela.texto()).toContain(a2.recusas.saiu_de_responder.titulo);
    expect(tela.texto()).not.toContain(MARCA);
  });

  it("a conexão cai ao conferir: o passo continua, com o que foi escrito", async () => {
    const tela = await abrirCaso(dadosDoItem(), ITEM);
    await tela.escrever("frase", MARCA);
    await tela.enviar("conferir_resposta", "cai");
    expect(tela.texto()).toContain(a.naoConferiu.titulo);
    expect(tela.valor("frase")).toBe(MARCA);
  });

  it.each([
    ["enviar_resposta", "resposta", (): string => a2.envioDuvida.titulo],
    ["ja_respondi", "registro", (): string => a2.registroDuvida.titulo],
    ["dar_baixa", "registro", (): string => a2.registroDuvida.titulo],
  ] as const)("a conexão cai em %s: tela neutra, e o caminho é o endereço da dúvida", async (intencao, duvida, titulo) => {
    const tela = await conferido();
    await tela.enviar(intencao, "cai");
    expect(tela.texto()).toContain(titulo());
    for (const doItem of [MARCA, "3E94A1B6"]) expect(tela.texto()).not.toContain(doItem);
    expect(tela.links()).toEqual([a2.voltar]);
    expect(await tela.tocarNoLink(a2.voltar)).toEqual({ impedido: true, trocouPor: [`/equipe/responder?aviso=${duvida}-em-duvida`] });
  });

  it.each(["resposta", "registro"] as const)("na dúvida do servidor sobre %s, o caminho é a aba Responder", async (duvida) => {
    const tela = await abrirCaso({ titulo: textosDaArea.tituloDaAba, tela: `${duvida}_em_duvida` }, LISTA);
    expect(tela.links()).toEqual([a2.voltar]);
    expect((await tela.tocarNoLink(a2.voltar)).trocouPor).toEqual(["/equipe/responder"]);
  });
});

/** O item de Responder só entra com a forma e a situação do contrato. Cada estrago é um que o servidor não deveria mandar. */
/** O item sem um campo. */
const semCampo = (bom: Record<string, unknown>, campo: string) => Object.fromEntries(Object.entries(bom).filter(([nome]) => nome !== campo));
const ESTRAGOS: [string, (item: Record<string, unknown>) => unknown][] = [
  ["corpo que não é objeto", () => "erro"],
  ["sem protocolo", (bom) => semCampo(bom, "protocolo_curto")],
  ["número de caso torto", (bom) => ({ ...bom, id: "../fila" })],
  ["prazo que não é data", (bom) => ({ ...bom, responder_ate: "amanhã" })],
  ["quem encerrou que não é texto", (bom) => ({ ...bom, encerrado_por: { nome: "Bruno" } })],
  ["motivo desconhecido", (bom) => ({ ...bom, motivo: "crianca_adolescente" })],
  ["situação desconhecida", (bom) => ({ ...bom, situacao: "separado" })],
  ["marca de separação", (bom) => ({ ...bom, separado_em: "2026-12-26T14:00:00Z" })],
  ["marca de separação com outro nome, por dentro", (bom) => ({ ...bom, andamento: { separacao: true } })],
];
const NAO_ABRE_SO_O_ITEM: [string, (item: Record<string, unknown>) => unknown][] = [
  ["sem versão", (bom) => semCampo(bom, "versao")],
  ["frase que não é texto", (bom) => ({ ...bom, frase: 7 })],
  ["conclusão desconhecida", (bom) => ({ ...bom, conclusao: "arquivado" })],
  ["texto travado sem o texto", (bom) => ({ ...bom, texto_travado: { assunto: "x" } })],
  ["sem a lista de e-mails", (bom) => semCampo(bom, "emails")],
];
/** Um 200 com o que for, também o que o tipo dos exemplos não deixa. */
const veio = (corpo: unknown) => ({ status: 200, corpo }) as Exemplo;
const comItens = () => de3("responder", "com_itens").corpo as { atualizado_em: string; itens: Record<string, unknown>[] };
const travado = () => item("automatico_nao_saiu").corpo as Record<string, unknown>;

describe("Responder: item que não tem a forma do contrato", () => {
  it.each(ESTRAGOS)("na lista (%s): a linha sai, as outras ficam, e a tela diz que há item que não abriu", async (_qual, estragar) => {
    const lista = comItens();
    respostas.responder = veio({ ...lista, itens: [estragar(lista.itens[0] as Record<string, unknown>), ...lista.itens.slice(1)] });
    const dados = (await carregarResponder("equipe/responder")) as DadosDaArea & { lista: { naoAbriram: boolean; linhas: { protocolo: string }[] } };
    expect(dados.lista.linhas.map((linha) => linha.protocolo)).toEqual(["5B8D2C10", "9A1F6E37", "D27C4A95"]);
    expect(dados.lista.naoAbriram).toBe(true);
    const tela = await abrirCaso(dados, LISTA);
    expect(tela.texto()).toContain(a2.naoAbriram.titulo);
    expect(tela.texto()).not.toContain("3E94A1B6");
  });

  it("lista em que nada abre não diz que ninguém espera resposta", async () => {
    const lista = comItens();
    respostas.responder = veio({ ...lista, itens: lista.itens.map((linha) => ({ ...linha, separado_em: "2026-12-26T14:00:00Z" })) });
    const tela = await abrirCaso((await carregarResponder("equipe/responder")) as DadosDaArea, LISTA);
    expect(tela.texto()).toContain(a2.naoAbriram.titulo);
    expect(tela.texto()).not.toContain(a2.vazia);
  });

  it.each([{}, { itens: "x" }, { itens: [], atualizado_em: "ontem" }, "erro"])("lista inteira malformada (%j): não deu para carregar", async (corpo) => {
    respostas.responder = veio(corpo);
    await expect(carregarResponder("equipe/responder")).resolves.toMatchObject({ tela: "responder", lista: null });
  });

  it.each([...ESTRAGOS, ...NAO_ABRE_SO_O_ITEM])("na abertura (%s): não deu para abrir, sem frase nem texto travado", async (_qual, estragar) => {
    respostas["responder/caso"] = veio(estragar(travado()));
    const dados = (await carregarResponder()) as DadosDaArea;
    expect(dados).toEqual({ titulo: textosDaArea.tituloDaAba, tela: "resposta", item: null });
  });

  it.each([...ESTRAGOS, ...NAO_ABRE_SO_O_ITEM])("na releitura (%s): o que foi escrito não volta", async (_qual, estragar) => {
    respostas["responder/conferir"] = de3("responder/conferir", "no_prazo");
    respostas["responder/caso"] = veio(estragar(item().corpo as Record<string, unknown>));
    for (const intencao of ["conferir_resposta", "escrever_resposta"]) await expect(responder(intencao)).resolves.toEqual({ erro: "abrir_sem_resposta" });
  });

  it("campo novo não recusa o item, nem marca de separação vazia", async () => {
    respostas["responder/caso"] = item("sem_conclusao", { campo_novo: { qualquer: 1 }, separado_em: null });
    await expect(carregarResponder()).resolves.toMatchObject({ item: { protocolo: "3E94A1B6" } });
  });

  it("o item que não abre diz uma vez só, sem frase nem formulário", async () => {
    const tela = await abrirCaso(dadosDoItem(), ITEM);
    await tela.enviar("conferir_resposta", { erro: "abrir_sem_resposta" }, { titulo: textosDaArea.tituloDaAba, tela: "resposta", item: null });
    // O título da caixa do envio é o começo do título da tela: contar por ele pega as duas.
    expect(tela.texto().split(textosDaArea.acoes.naoAbriu.titulo)).toHaveLength(2);
    expect(tela.botoes()).toEqual([textosDaArea.sairDaArea]);
  });
});

/** Contestação (contrato 0.2.157): dar razão e reativar, ou manter a suspensão. O servidor é o de mentira destes testes. */
const de4 = (operacao: keyof typeof exemplos4, nome: string) => (exemplos4[operacao] as unknown as Record<string, Exemplo>)[nome] as Exemplo;
const contestado = () => de("caso", "comigo_contestacao");
const CONTESTOU = (contestado().corpo.contestacao as { texto: string }).texto;
const MOTIVO = `${MARCA}: a contestação mostra o que aconteceu`;
const contestar = (intencao: "reativar" | "manter" | `${"abrir" | "conferir"}_${"reativar" | "manter"}`, mais: Record<string, string> = {}) =>
  agir({ intencao, versao: "8", confirmacao: "c-4", ...(intencao.endsWith("reativar") ? { por_que: MOTIVO } : { frase: MOTIVO }), ...mais });
const comPrevias = () => {
  respostas.caso = contestado();
  respostas["caso/reativar/conferir"] = de4("caso/reativar/conferir", "com_cancelados");
  respostas["caso/reativar"] = de4("caso/reativar", "saindo");
  respostas["caso/manter/conferir"] = de4("caso/manter/conferir", "automatico");
  respostas["caso/manter"] = de4("caso/manter", "saindo");
};
const DECISOES = [
  ["reativar", { id: ID, versao: "8", como: "contestacao", por_que: MOTIVO }, {}],
  ["manter", { id: ID, versao: "8", frase: MOTIVO }, { palavra: "MANTER" }],
] as const;
const saiu = async (envio: Promise<unknown>) => {
  const volta = (await envio.catch((erro: unknown) => erro)) as Response;
  return { para: volta.headers?.get("Location"), novo: volta.headers?.get("X-Remix-Reload-Document"), cookie: volta.headers?.get("Set-Cookie")?.split(";")[0] };
};

describe("contestação: o que o Worker pede", () => {
  beforeEach(comPrevias);

  it.each(DECISOES)("%s: conferir manda só o que o contrato pede, e o e-mail da prévia é o do servidor", async (acao, pedido) => {
    const volta = await contestar(`conferir_${acao}`);
    expect(enviado(`caso/${acao}/conferir`)).toEqual([pedido]);
    const previa = de4(`caso/${acao}/conferir`, acao === "reativar" ? "com_cancelados" : "automatico").corpo as { confirmacao: string; emails: { assunto: string; texto: string }[] };
    expect(volta.acao?.previa).toMatchObject({ confirmacao: previa.confirmacao, envio: "automatico" });
    expect(volta.acao?.previa?.emails).toEqual(previa.emails.map(({ assunto, texto }) => ({ assunto, texto })));
    expect(operacoes()).not.toContain(`caso/${acao}`);
  });

  it.each(DECISOES)("%s: sem o motivo, nada é conferido", async (acao) => {
    const campo = acao === "reativar" ? "por_que" : "frase";
    await expect(contestar(`conferir_${acao}`, { [campo]: "  " })).resolves.toMatchObject({ acao: { nome: acao, erros: { [campo]: "falta" } } });
    expect(operacoes()).toEqual(["caso"]);
  });

  it.each(DECISOES)("%s: confirmar manda o mesmo, com a chave; repetir usa a mesma, outro texto usa outra", async (acao, pedido, mais) => {
    await saiu(contestar(acao, mais));
    await saiu(contestar(acao, mais));
    await saiu(contestar(acao, { ...mais, [acao === "reativar" ? "por_que" : "frase"]: "Outro motivo, escrito depois." }));
    const [um, dois, tres] = enviado(`caso/${acao}`);
    expect(um).toEqual({ ...pedido, confirmacao: "c-4", chave: expect.stringMatching(/^[0-9a-f-]{36}$/) as string });
    expect(dois).toEqual(um);
    expect(tres?.chave).not.toBe(um?.chave);
  });

  it("manter: sem a palavra, nada é gravado, e a prévia volta pedindo", async () => {
    await expect(contestar("manter", { palavra: "mante" })).resolves.toMatchObject({ acao: { erros: { palavra: "falta" }, previa: { confirmacao: "b7d02e95c4a1" } } });
    expect(operacoes()).not.toContain("caso/manter");
  });

  it.each([
    ["reativar", "reativada", "saindo", "na_fila"],
    ["reativar", "reativada", "falhou", "falhou"],
    ["reativar", "reativada", "a_mao", "a_mao"],
    ["reativar", "reativada", "sem_destinatario", "sem_destinatario"],
    ["manter", "mantida", "saindo", "na_fila"],
    ["manter", "mantida", "a_mao", "a_mao"],
  ] as const)("%s feito (%s, %s): o caso sai da tela, em documento novo, dizendo como está o e-mail", async (acao, tipo, resposta, situacao) => {
    respostas[`caso/${acao}`] = de4(`caso/${acao}`, resposta);
    await expect(saiu(contestar(acao, { palavra: "MANTER" }))).resolves.toEqual({ para: "/equipe", novo: "true", cookie: `__Host-frila-passado=C-${tipo}-${situacao}-1320` });
  });

  it.each(DECISOES)("%s: sucesso sem o instante é dúvida, e não erro de página", async (acao, _pedido, mais) => {
    respostas[`caso/${acao}`] = { status: 200, corpo: { envio: "automatico" } };
    await expect(saiu(contestar(acao, mais))).resolves.toMatchObject({ para: `/equipe?aviso=${acao}-em-duvida` });
  });

  it.each(DECISOES)("%s: sucesso com e-mails tortos é feito, sem situação do e-mail e sem erro de página", async (acao, _pedido, mais) => {
    const boa = de4(`caso/${acao}`, "saindo");
    for (const emails of [{ situacao: "na_fila" }, [null], undefined]) {
      respostas[`caso/${acao}`] = { status: 200, corpo: { ...boa.corpo, emails } };
      await expect(saiu(contestar(acao, mais))).resolves.toMatchObject({ cookie: expect.stringMatching(/-sem-1320$/) as string });
    }
  });

  it.each(DECISOES)("%s: situação de e-mail que a tela não conhece não derruba o aviso: ele sai sem ela", async (acao, _pedido, mais) => {
    const boa = de4(`caso/${acao}`, "saindo");
    const [email] = boa.corpo.emails as Record<string, unknown>[];
    respostas[`caso/${acao}`] = { status: 200, corpo: { ...boa.corpo, emails: [{ ...email, situacao: "por_pombo" }] } };
    await expect(saiu(contestar(acao, mais))).resolves.toMatchObject({ cookie: expect.stringMatching(/-sem-1320$/) as string });
  });

  const TORTAS: [string, Record<string, unknown>][] = [
    ["sem confirmacao", { confirmacao: undefined }],
    ["confirmacao vazia", { confirmacao: "" }],
    ["envio desconhecido", { envio: "por_pombo" }],
    ["e-mails que não são lista", { emails: "nenhum" }],
    ["automático sem e-mail", { emails: [] }],
    ["e-mail sem texto", { emails: [{ assunto: "[Frila] a" }] }],
  ];
  const SO_DE_REATIVAR: [string, Record<string, unknown>][] = [
    ["sem dizer se houve cancelamento", { houve_cancelamento: undefined }],
    ["sem dizer se cancela o aviso", { cancela_aviso_de_suspensao: "nao" }],
  ];
  it.each([...TORTAS.flatMap(([qual, mais]) => DECISOES.map(([acao]) => [acao, qual, mais] as const)), ...SO_DE_REATIVAR.map(([qual, mais]) => ["reativar", qual, mais] as const)])("%s: prévia torta (%s) é 'não deu para conferir', sem prévia", async (acao, _qual, mais) => {
    const boa = de4(`caso/${acao}/conferir`, acao === "reativar" ? "com_cancelados" : "automatico");
    respostas[`caso/${acao}/conferir`] = { status: 200, corpo: { ...boa.corpo, ...mais } };
    const volta = await contestar(`conferir_${acao}`);
    expect(volta).toMatchObject({ erro: "conferir_sem_resposta", acao: { nome: acao } });
    expect(volta.acao?.previa).toBeUndefined();
  });

  it.each(DECISOES)("%s: envio à mão vem sem e-mail, e é aceito", async (acao) => {
    respostas[`caso/${acao}/conferir`] = de4(`caso/${acao}/conferir`, "a_mao");
    await expect(contestar(`conferir_${acao}`)).resolves.toMatchObject({ acao: { previa: { envio: "a_mao", emails: [] } } });
  });

  it.each([
    ["curta", "curta"],
    ["com_contato", "revela_contato"],
    ["com_nome", "revela_nome"],
    ["com_denuncia", "revela_denuncia"],
  ])("manter: campo recusado (%s) vai ao campo, com o que foi escrito", async (recusa, erro) => {
    respostas["caso/manter/conferir"] = de4("caso/manter/conferir", recusa);
    await expect(contestar("conferir_manter")).resolves.toMatchObject({ acao: { campos: { frase: MOTIVO }, erros: { frase: erro } } });
  });

  it("reativar: motivo curto vai ao campo", async () => {
    respostas["caso/reativar/conferir"] = de4("caso/reativar/conferir", "curta");
    await expect(contestar("conferir_reativar")).resolves.toMatchObject({ acao: { campos: { por_que: MOTIVO }, erros: { por_que: "curta" } } });
  });

  it.each(DECISOES.flatMap(([acao, , mais]) => ["caso_mudou", "previa_mudou"].map((recusa) => [acao, recusa, mais] as const)))("%s recusado (%s): volta ao primeiro passo com o texto, e nada é repetido sozinho", async (acao, recusa, mais) => {
    respostas[`caso/${acao}`] = de4(`caso/${acao}`, recusa);
    const volta = await contestar(acao, mais);
    expect(volta).toMatchObject({ erro: recusa, acao: { nome: acao, campos: acao === "reativar" ? { por_que: MOTIVO } : { frase: MOTIVO } } });
    expect(volta.acao?.previa).toBeUndefined();
    expect(operacoes()).toEqual([`caso/${acao}`, "caso"]);
  });

  it("reativar: a contestação que deixou de estar aberta (como recusado) vale como caso mudado", async () => {
    respostas["caso/reativar"] = de4("caso/reativar", "como_nao_cabe");
    await expect(contestar("reativar")).resolves.toMatchObject({ erro: "caso_mudou", acao: { nome: "reativar" } });
  });

  it.each(
    DECISOES.flatMap(([acao, , mais]) =>
      (
        [
          ["suspensao_decidida_por_voce", "voce_suspendeu"],
          ["conta_ja_ativa", "conta_ja_ativa"],
          ["conta_excluida", "suspensa_excluida"],
          ["caso_nao_esta_com_voce", "nao_esta_com_voce"],
          ["caso_encerrado", "encerrado"],
        ] as const
      ).map(([recusa, erro]) => [acao, recusa, erro, mais] as const),
    ),
  )("%s recusado (%s): frase própria, sem formulário e sem o que foi escrito", async (acao, recusa, erro, mais) => {
    respostas[`caso/${acao}`] = de4(`caso/${acao}`, recusa);
    const volta = await contestar(acao, mais);
    expect(volta.erro).toBe(erro);
    expect(volta.acao).toBeUndefined();
    expect(JSON.stringify(volta)).not.toContain(MARCA);
  });

  const PASSOS = DECISOES.flatMap(([acao, , mais]) => [
    [acao, "conferir", () => contestar(`conferir_${acao}`)] as const,
    [acao, "mudar", () => contestar(`abrir_${acao}`)] as const,
    [acao, "recusa", () => ((respostas[`caso/${acao}`] = de4(`caso/${acao}`, "previa_mudou")), contestar(acao, mais))] as const,
  ]);
  it.each(PASSOS)("%s, %s: quem perdeu o caso, ou não deu para ler, não recebe o que escreveu", async (_acao, _passo, tocar) => {
    for (const leitura of [outraPessoa(), falha, de("caso", "precisa_codigo"), de("caso", "termo_pendente")]) {
      respostas.caso = leitura;
      const volta = await tocar();
      expect(volta.acao).toBeUndefined();
      expect(JSON.stringify(volta)).not.toContain(MARCA);
    }
  });

  it.each(DECISOES)("%s: sem contestação aberta no caso, não há primeiro passo", async (acao) => {
    for (const sem of [turno(), { status: 200, corpo: { ...contestado().corpo, contestacao: null } }]) {
      respostas.caso = sem;
      const volta = await contestar(`abrir_${acao}`);
      expect(volta).toEqual({ erro: "acao_nao_cabe" });
    }
  });

  it("fora da equipe, nada é lido nem gravado", async () => {
    respostas.entrada = de("caso", "rota_inexistente");
    await expect(contestar("reativar")).rejects.toMatchObject({ init: { status: 404 } });
    expect(operacoes()).toEqual([]);
  });
});

describe("contestação: a tela", () => {
  beforeEach(comPrevias);
  const caso = (mais: Record<string, unknown> = {}) => dadosDo("comigo_contestacao", mais);
  const ate = async (acao: "reativar" | "manter", previa?: string) => {
    if (previa) respostas[`caso/${acao}/conferir`] = de4(`caso/${acao}/conferir`, previa);
    const tela = await abrirCaso(caso());
    await tela.enviar(`abrir_${acao}`, await contestar(`abrir_${acao}`, { por_que: "", frase: "" }));
    await tela.enviar(`conferir_${acao}`, await contestar(`conferir_${acao}`));
    return tela;
  };

  it("os dois botões só aparecem com a contestação aberta", async () => {
    expect((await abrirCaso(caso())).botoes()).toEqual(expect.arrayContaining([a.darRazao, a.manterSuspensao]));
    for (const sem of [caso({ contestacao: null }), dadosDo("comigo_de_turno"), dadosDo("comigo_de_vaga"), dadosDo("livre"), dadosDo("com_outra_pessoa")]) {
      await desmontar();
      const botoes = (await abrirCaso(sem)).botoes();
      expect(botoes).not.toContain(a.darRazao);
      expect(botoes).not.toContain(a.manterSuspensao);
    }
  });

  it("reativar: o primeiro passo diz que só a equipe lê, e não pergunta como foi", async () => {
    const tela = await abrirCaso(caso());
    await tela.enviar("abrir_reativar", await contestar("abrir_reativar", { por_que: "" }));
    for (const trecho of [a.reativarTitulo, a.porQueReativar, a.soAEquipeLe]) expect(tela.texto()).toContain(trecho);
    expect(tela.botoes()).toContain(a.continuar);
  });

  it("reativar: a conferência mostra o que será gravado e o e-mail do servidor, sem palavra", async () => {
    const tela = await ate("reativar");
    for (const trecho of [a.confiraReativar, MOTIVO, a.naoVolta, a.aPessoaPorEmail, "[Frila] Assunto de exemplo (reativacao)", "Texto de exemplo vindo do servidor."]) expect(tela.texto()).toContain(trecho);
    expect(tela.texto()).not.toContain(a.lembreteDoAviso);
    expect(tela.texto()).not.toContain(a.paraConfirmarManter);
    expect(tela.botoes()).toContain(a.reativarAConta);
    expect(tela.semCampos(a.reativarAConta)).toBe(true);
  });

  it("reativar: a linha do que não volta só com cancelamento, e o lembrete só quando o aviso é cancelado", async () => {
    expect((await ate("reativar", "sem_cancelados")).texto()).not.toContain(a.naoVolta);
    await desmontar();
    const tela = await ate("reativar", "aviso_cancelado");
    expect(tela.texto()).toContain(a.avisoNaoSai);
    expect(tela.texto()).toContain(a.lembreteDoAviso);
  });

  it.each(["reativar", "manter"] as const)("%s à mão: diz que o Frila não envia, e não mostra e-mail", async (acao) => {
    const tela = await ate(acao, "a_mao");
    expect(tela.texto()).toContain(acao === "reativar" ? a.semEnvioAoReativar.a_mao : a.semEnvioAoManter.a_mao);
    expect(tela.texto()).not.toContain(a.emailParaASuspensa);
  });

  it("manter: avisa que não há outra contestação pelo app, e pede a palavra", async () => {
    const tela = await ate("manter");
    for (const trecho of [a.confiraManter, MOTIVO, ...a.manterAcontece, "[Frila] Assunto de exemplo (suspensao_mantida)", a.paraConfirmarManter]) expect(tela.texto()).toContain(trecho);
    expect(tela.botoes()).toContain(a.manterSuspensao);
    expect(tela.semCampos(a.manterSuspensao)).toBe(true);
    await tela.enviar("manter", await contestar("manter", { palavra: "" }));
    expect(tela.texto()).toContain(a.faltaAoManter.palavra);
  });

  it.each([
    ["voce_suspendeu", a.recusas.voce_suspendeu],
    ["conta_ja_ativa", a.recusas.conta_ja_ativa],
    ["suspensa_excluida", a.recusas.suspensa_excluida],
  ] as const)("a recusa %s aparece no caso, sem o que foi escrito", async (erro, frase) => {
    const tela = await ate("reativar");
    await tela.enviar("reativar", { erro });
    expect(tela.texto()).toContain(frase.titulo);
    expect(tela.texto()).not.toContain(MOTIVO);
  });

  it.each([
    ["na_fila", a.decisaoDepois.na_fila],
    ["a_mao", a.decisaoDepois.a_mao],
    ["falhou", a.decisaoDepois.falhou],
  ])("o aviso na fila diz o que foi decidido e como está o e-mail (%s)", async (situacao, frase) => {
    for (const [tipo, titulo] of [["reativada", a.contaReativada], ["mantida", a.suspensaoMantida]] as const) {
      const base = argumentos(undefined, "equipe") as { request: Request };
      respostas.fila = de("fila", "vazia");
      const lida = (await outras.loader({ ...base, request: new Request("https://frilabr.com/app/equipe", { headers: { Cookie: `__Host-frila-passado=C-${tipo}-${situacao}-1320` } }) } as never)) as unknown as { data: DadosDaArea };
      const tela = await abrirCaso(lida.data, "/equipe/fila-com-aviso");
      expect(tela.texto()).toContain(titulo.replace("{hora}", "13:20"));
      expect(tela.texto()).toContain(frase);
      await desmontar();
    }
  });
});
