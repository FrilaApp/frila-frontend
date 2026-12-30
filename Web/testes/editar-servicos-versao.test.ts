/**
 * A versão à vista no cartão do serviço: a marca que Salvar e Tirar mandam de volta é a do que a pessoa viu, e não muda
 * com o que ela não viu. A tabela cruza como o cartão chegou à tela, o que aconteceu depois e o que se tentou fazer.
 * A descrição do pacote faz de versão: "50", "80", "100" e "120". Dados sintéticos.
 */
import { act, createElement } from "react";
import { renderToStaticMarkup } from "react-dom/server";
import { createMemoryRouter, RouterProvider, useActionData, useLoaderData } from "react-router";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";

import Servicos, { action as salvarServico, loader as lerServicosDaTela } from "../app/rotas/profissional/servicos";
import { argumentos, ok } from "./contratante-apoio";
import { criarJanela, No } from "./dom-minimo";

const api = vi.hoisted(() => ({ GET: vi.fn(), POST: vi.fn() }));
vi.mock("../app/servidor/deste-ambiente", () => ({ apiDoUsuario: () => api }));

const GARCOM = { id: "0a1b2c3d-0000-4000-8000-00000000f001", nome: "Garçom", categoria: "Salão" };
const BUFFET = { id: "0a1b2c3d-0000-4000-8000-00000000f002", nome: "Buffet", categoria: "Cozinha" };
const garcom = { funcao: GARCOM, unidade: "diaria", valor_centavos: 15000, horas_incluidas: 8, especialidades: [] };
const texto = (versao: string) => `Buffet para ${versao} pessoas`;
const buffet = (versao: string) => ({ funcao: BUFFET, unidade: "pacote", valor_centavos: 90000, descricao_pacote: texto(versao), especialidades: [] });

/** O que está salvo: uma versão do buffet, ou "novo" (sem o serviço). */
type Versao = "50" | "80" | "100" | "120" | "novo";
let perfil: Record<string, unknown>;
let salvo: Versao;
/** O outro aparelho muda o salvo. */
const outroAparelho = (versao: Versao) => {
  salvo = versao;
  perfil = { ...perfil, servicos: versao === "novo" ? [garcom] : [garcom, buffet(versao)] };
};
/** Muda uma vez, logo depois da próxima leitura: entre a ação e a releitura que desenha a resposta. */
let depoisDaLeitura: (() => void) | null;
/** O que estava salvo em cada gravação que mexeu no buffet: é o que ela passou por cima. */
let porCima: Versao[];

beforeEach(() => {
  perfil = { funcoes: [GARCOM, BUFFET], regioes: [], atende_todo_df: true };
  outroAparelho("50");
  depoisDaLeitura = null;
  porCima = [];
  api.GET.mockReset().mockImplementation(async () => {
    const lido = ok({ ...perfil });
    const mudar = depoisDaLeitura;
    depoisDaLeitura = null;
    mudar?.();
    return lido;
  });
  api.POST.mockReset().mockImplementation(async (_caminho: string, { body }: { body: { servicos: Array<{ funcao_id: string; descricao_pacote?: string }> } }) => {
    if (body.servicos.find((servico) => servico.funcao_id === BUFFET.id)?.descricao_pacote !== (salvo === "novo" ? undefined : texto(salvo))) porCima.push(salvo);
    return ok({});
  });
});
afterEach(() => vi.unstubAllGlobals());

type Intencao = "salvar" | "tirar";
type Pares = Array<[string, string]>;
type Resposta = { falha?: string; lido?: string; redirect?: string };
const DIGITADO = texto("60");

const carregar = async () => (await (lerServicosDaTela as (args: never) => Promise<unknown>)(argumentos("/perfil/servicos"))) as { funcoes: Array<{ id: string; lido: string }> };
const enviar = async (pares: Pares): Promise<Resposta> => {
  try {
    return (await (salvarServico as (args: never) => Promise<unknown>)(argumentos("/perfil/servicos", pares as never))) as Resposta;
  } catch (saida) {
    if (saida instanceof Response) return { redirect: saida.headers.get("Location") ?? "" };
    throw saida;
  }
};
/** A marca que o servidor dá a cada versão, para dizer na tabela qual versão um formulário leva. */
async function marcas(): Promise<Record<Versao, string>> {
  const antes = salvo;
  const tabela = {} as Record<Versao, string>;
  for (const versao of ["50", "80", "100", "120", "novo"] as const) {
    outroAparelho(versao);
    tabela[versao] = (await carregar()).funcoes.find(({ id }) => id === BUFFET.id)?.lido ?? "";
  }
  outroAparelho(antes);
  return tabela;
}

const pacote = (lido: string, descricao: string, valor = "950"): Pares => [["intencao", "salvar"], ["funcao_id", BUFFET.id], ["lido", lido], ["unidade", "pacote"], ["valor", valor], ["valor_max", ""], ["pacote", descricao]];
const remocao = (lido: string): Pares => [["intencao", "tirar"], ["funcao_id", BUFFET.id], ["lido", lido]];

/** O envio recusado que leva a resposta à tela. `lido` é a marca do que a pessoa via ao enviar. */
const RECUSAS = {
  "conflito ao salvar": { antes: "80", envio: (lido: string) => pacote(lido, DIGITADO) },
  "erro de campo ao salvar": { antes: "50", envio: (lido: string) => pacote(lido, DIGITADO, "5") },
  "conflito ao tirar": { antes: "80", envio: remocao },
  "ausência na comparação": { antes: "novo", envio: (lido: string) => pacote(lido, DIGITADO) },
} as const;
type Nasceu = "leitura" | keyof typeof RECUSAS;

/** A versão que cada formulário tem de levar de volta: a que esteve à vista para aquela intenção. */
type Vistas = Record<Intencao, Versao>;
/** Página desenhada já com a resposta, e o salvo tendo mudado para 100 entre a ação e o desenho. */
const NASCIDA: Array<[Nasceu, Vistas]> = [
  ["leitura", { salvar: "100", tirar: "100" }],
  ["conflito ao salvar", { salvar: "80", tirar: "80" }],
  ["erro de campo ao salvar", { salvar: "50", tirar: "50" }],
  ["conflito ao tirar", { salvar: "100", tirar: "80" }],
  ["ausência na comparação", { salvar: "novo", tirar: "novo" }],
];
/** Cartão aberto em 50 que recebe a resposta: só a comparação da intenção enviada passa a estar à vista para ela. */
const CHEGADA: Array<[Nasceu, Vistas]> = [
  ["conflito ao salvar", { salvar: "80", tirar: "50" }],
  ["erro de campo ao salvar", { salvar: "50", tirar: "50" }],
  ["conflito ao tirar", { salvar: "50", tirar: "80" }],
  ["ausência na comparação", { salvar: "novo", tirar: "50" }],
];
const MODOS = { "sem JavaScript": NASCIDA, "com JavaScript, página nascida da resposta": NASCIDA, "com JavaScript, resposta no cartão aberto": CHEGADA } as const;
type Modo = keyof typeof MODOS;

const EVENTOS = ["nada", "outro cartão salvo", "outro cartão recusado", "releitura", "mudança externa"] as const;
type Evento = (typeof EVENTOS)[number];
/** Sem JavaScript, outro envio ou outra leitura é outra página, que é a linha "leitura" desta tabela. */
const SEM_JS: Evento[] = ["nada", "mudança externa"];

const COMBINACOES = (Object.keys(MODOS) as Modo[]).flatMap((modo) =>
  MODOS[modo].flatMap(([nasceu, vistas]) =>
    (modo === "sem JavaScript" ? SEM_JS : [...EVENTOS]).flatMap((evento) =>
      (["salvar", "tirar"] as const).map((intencao) => ({ nome: `${modo} | ${nasceu} | ${evento} | ${intencao}`, modo, nasceu, evento, intencao, vista: vistas[intencao] })),
    ),
  ),
);

/** O que o cartão leva: a marca de cada formulário e os campos, como o navegador os enviaria. */
type Cartao = { lido: (intencao: Intencao) => string; pacote: () => string; digitar: () => void; enviar: (intencao: Intencao) => Promise<Resposta> };

/** Sem JavaScript: a página vem do servidor, e cada envio traz outra, desenhada depois de uma releitura. */
function paginaDoServidor() {
  let pagina = "";
  const desenhar = async (actionData?: unknown) => {
    const loaderData = await carregar();
    const roteador = createMemoryRouter([{ path: "/", element: createElement(Servicos as never, { loaderData, actionData } as never) }]);
    pagina = renderToStaticMarkup(createElement(RouterProvider, { router: roteador }));
  };
  const form = (intencao: Intencao) =>
    pagina.split("<form").find((pedaco) => pedaco.includes(`name="intencao" value="${intencao}"`) && pedaco.includes(`name="funcao_id" value="${BUFFET.id}"`)) ?? "";
  const cartao: Cartao = {
    lido: (intencao) => /name="lido" value="([^"]*)"/.exec(form(intencao))?.[1] ?? "(sem formulário)",
    pacote: () => /<textarea[^>]*name="pacote"[^>]*>\n?([^<]*)<\/textarea>/.exec(form("salvar"))?.[1] ?? "",
    // Sem JavaScript não há o que guardar: o digitado vai no envio.
    digitar: () => {},
    enviar: async (intencao) => {
      const resposta = await enviar(intencao === "salvar" ? pacote(cartao.lido(intencao), DIGITADO) : remocao(cartao.lido(intencao)));
      if (!resposta.redirect) await desenhar(resposta);
      return resposta;
    },
  };
  return { desenhar, cartao };
}

type Campo = No & { name?: string; value?: string; defaultValue?: string };

/** Com JavaScript: a tela montada, com o roteador, o loader e a ação da rota. `resposta`: a página nasceu dela. */
async function telaMontada(resposta?: unknown) {
  const { janela, documento, corpo } = criarJanela("https://frilabr.com/app/perfil/servicos", () => {});
  Object.assign(documento, { oninput: null });
  vi.stubGlobal("window", janela);
  vi.stubGlobal("document", documento);
  vi.stubGlobal("HTMLIFrameElement", janela.HTMLIFrameElement);
  vi.stubGlobal("IS_REACT_ACT_ENVIRONMENT", true);
  const Tela = () => createElement(Servicos as never, { loaderData: useLoaderData(), actionData: useActionData() } as never);
  let ultima: Resposta | undefined;
  const roteador = createMemoryRouter(
    [
      {
        path: "/perfil/servicos",
        Component: Tela,
        HydrateFallback: () => null,
        loader: ({ request }) => (lerServicosDaTela as (args: never) => Promise<unknown>)(argumentos(`/perfil/servicos${new URL(request.url).search}`)),
        // O redirect do sucesso é o da rota: o roteador o segue, como no navegador.
        action: async ({ request }) => {
          const pares = [...(await request.formData())].map(([nome, valor]) => [nome, String(valor)] as [string, string]);
          try {
            return (ultima = (await (salvarServico as (args: never) => Promise<unknown>)(argumentos("/perfil/servicos", pares as never))) as Resposta);
          } catch (saida) {
            if (saida instanceof Response) ultima = { redirect: saida.headers.get("Location") ?? "" };
            throw saida;
          }
        },
      },
    ],
    { initialEntries: ["/perfil/servicos"], ...(resposta ? { hydrationData: { loaderData: { "0": await carregar() }, actionData: { "0": resposta } } } : {}) },
  );
  const { createRoot } = await import("react-dom/client");
  const raiz = createRoot(corpo as unknown as Element);
  await act(async () => raiz.render(createElement(RouterProvider, { router: roteador })));
  // Um `act` por volta: o React só aplica o que chegou quando o `act` termina.
  for (let volta = 0; volta < 500 && corpo.todos("FORM").length === 0; volta += 1) await act(async () => void (await new Promise((pronto) => setTimeout(pronto, 10))));

  /** O React grava `name` e `value` como propriedade ou como atributo, conforme o campo. */
  const valorDe = (campo: Campo | undefined) => campo?.value || campo?.getAttribute("value") || "";
  const campoDe = (formulario: No, nome: string) => [...formulario.todos("INPUT"), ...formulario.todos("TEXTAREA")].find((no) => ((no as Campo).name ?? no.getAttribute("name")) === nome) as Campo | undefined;
  const form = (intencao: Intencao, funcao = BUFFET.id) =>
    corpo.todos("FORM").find((no) => valorDe(campoDe(no, "intencao")) === intencao && valorDe(campoDe(no, "funcao_id")) === funcao);
  const submeter = async (pares: Pares) => {
    const dados = new FormData();
    for (const [nome, valor] of pares) dados.append(nome, valor);
    await act(async () => void (await roteador.navigate("/perfil/servicos", { formMethod: "post", formData: dados })));
    return ultima as Resposta;
  };
  const lido = (intencao: Intencao) => {
    const formulario = form(intencao);
    return formulario ? valorDe(campoDe(formulario, "lido")) : "(sem formulário)";
  };
  const areaDoPacote = () => {
    const formulario = form("salvar");
    return formulario ? campoDe(formulario, "pacote") : undefined;
  };
  const cartao: Cartao = {
    lido,
    /** O que o campo mostraria sem ninguém mexer: o React o troca quando a tela passa a dar outro valor. */
    pacote: () => {
      const area = areaDoPacote();
      return area?.defaultValue ?? area?.textContent ?? "";
    },
    digitar: () => {
      const area = areaDoPacote();
      if (area) area.value = DIGITADO;
    },
    // Vai o que está no campo: se a tela o repusesse, o envio mostraria.
    enviar: (intencao) => submeter(intencao === "salvar" ? pacote(lido(intencao), areaDoPacote()?.value ?? "") : remocao(lido(intencao))),
  };
  return {
    cartao,
    submeter,
    outroCartao: (valor: string) => submeter([["intencao", "salvar"], ["funcao_id", GARCOM.id], ["lido", valorDe(campoDe(form("salvar", GARCOM.id) as No, "lido"))], ["unidade", "diaria"], ["valor", valor], ["valor_max", ""], ["horas", "8"]]),
    reler: () => act(async () => void (await roteador.revalidate())),
    fechar: async () => {
      await act(async () => raiz.unmount());
      roteador.dispose();
    },
  };
}

/** Leva o cartão do buffet ao estado da linha, sem o evento ainda. */
async function preparar(modo: Modo, nasceu: Nasceu, marca: Record<Versao, string>) {
  const recusa = nasceu === "leitura" ? null : RECUSAS[nasceu];
  if (modo === "com JavaScript, resposta no cartão aberto") {
    const tela = await telaMontada();
    if (!recusa) throw new Error("sem recusa");
    outroAparelho(recusa.antes);
    // A ação lê o salvo; a releitura que vem depois já encontra 100.
    depoisDaLeitura = () => outroAparelho("100");
    const envio = recusa.envio(marca["50"]);
    if (envio[0]?.[1] === "salvar") tela.cartao.digitar();
    await tela.submeter(envio);
    return tela;
  }
  let resposta: Resposta | undefined;
  if (recusa) {
    outroAparelho(recusa.antes);
    resposta = await enviar(recusa.envio(marca["50"]));
  }
  outroAparelho("100");
  if (modo === "com JavaScript, página nascida da resposta") return telaMontada(resposta);
  const pagina = paginaDoServidor();
  await pagina.desenhar(resposta);
  return { cartao: pagina.cartao, outroCartao: undefined, reler: undefined, fechar: async () => {} };
}

describe("a versão à vista no cartão", () => {
  // Um `it` por linha, com o nome inteiro: `it.each` o cortaria.
  for (const { nome, modo, nasceu, evento, intencao, vista } of COMBINACOES) it(nome, async () => {
    const marca = await marcas();
    const tela = await preparar(modo, nasceu, marca);
    if (intencao === "salvar") tela.cartao.digitar();
    const antes = { lido: tela.cartao.lido(intencao), pacote: tela.cartao.pacote() };
    expect(antes.lido, "a marca é a da versão à vista").toBe(marca[vista]);

    if (evento === "outro cartão salvo") await tela.outroCartao?.("180");
    if (evento === "outro cartão recusado") await tela.outroCartao?.("5");
    if (evento === "releitura") await tela.reler?.();
    if (evento === "mudança externa") outroAparelho("120");
    expect({ lido: tela.cartao.lido(intencao), pacote: tela.cartao.pacote() }, "o que aconteceu depois não troca a marca nem os campos").toEqual(antes);
    porCima = [];

    const atual = salvo;
    const primeiro = await tela.cartao.enviar(intencao);
    if (vista === atual) {
      // Visto e estável: um envio.
      expect(primeiro.redirect).toContain(`salvo=${intencao}`);
    } else {
      // O salvo é outro: nada vai, e a comparação o mostra.
      expect(primeiro.falha).toBe("mudou");
      expect(porCima).toEqual([]);
      const segundo = await tela.cartao.enviar(intencao);
      expect(segundo.redirect, "estável, termina no segundo envio").toContain(`salvo=${intencao}`);
    }
    // Uma gravação só, por cima do que estava à vista quando foi enviada.
    expect(porCima).toEqual([atual]);
    await tela.fechar();
  });
});
