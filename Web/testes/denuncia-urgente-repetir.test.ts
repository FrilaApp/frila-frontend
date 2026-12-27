/**
 * Repetir a denúncia urgente depois de um envio sem resposta: a chave sai do que vai à API, e de nada mais; e as perguntas
 * e a vaga que foram no envio continuam na tela mesmo que a releitura falhe. Dados sintéticos.
 */
import { act, createElement, type ComponentType } from "react";
import { renderToStaticMarkup } from "react-dom/server";
import { createMemoryRouter, RouterContextProvider, RouterProvider } from "react-router";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";

import { contextoDaSessao } from "../app/contexto";
import * as rota from "../app/rotas/profissional/denunciar";
import { denunciaUrgente as u } from "../app/textos/denuncia-urgente";
import { abrir, fecharTela } from "./queda-apoio";

const api = vi.hoisted(() => ({ GET: vi.fn(), POST: vi.fn() }));
vi.mock("../app/servidor/deste-ambiente", () => ({ apiDoUsuario: () => api, avisoDoBloqueioLigado: () => false, vagaNaDenunciaLigada: () => false }));

const ALVO = "0b8a7c6d-5e4f-4a3b-8c2d-1e0f9a8b7c6d";
const VAGA = "9a8b7c6d-5e4f-4a3b-8c2d-1e0f0b8a7c6d";
const OUTRA = "4a8b7c6d-5e4f-4a3b-8c2d-1e0f0b8a7c6d";
const TURNO = "7a8b7c6d-5e4f-4a3b-8c2d-1e0f0b8a7c6d";
const CHAMADA = "5a8b7c6d-5e4f-4a3b-8c2d-1e0f0b8a7c6d";
const RELATO = "relato com detalhes suficientes";
const DO_TURNO = `https://frilabr.com/app/denunciar?alvo=${ALVO}&turno=${TURNO}&chamada=${CHAMADA}`;

let mundo: { semConfiguracao: boolean; semTurnos: boolean };
beforeEach(() => {
  mundo = { semConfiguracao: false, semTurnos: false };
  api.GET.mockReset().mockImplementation(async (caminho: string) => {
    const fora = caminho === "/rpc/configuracao_do_app" ? mundo.semConfiguracao : mundo.semTurnos;
    if (fora) throw new TypeError("rede fora");
    const data = caminho === "/rpc/configuracao_do_app" ? { recursos: { denuncia_urgente: true } } : [{ id: TURNO, vaga: { id: VAGA }, cancelamento: null }];
    return { data, response: new Response() };
  });
  api.POST.mockReset().mockRejectedValue(new TypeError("Network connection lost."));
});
afterEach(fecharTela);

const argumentos = (url: string, dados: Record<string, string> | null) => {
  const context = new RouterContextProvider();
  context.set(contextoDaSessao, { acesso: "token-sintetico", usuarioId: "u1", email: "p@example.com", visitante: null });
  const request = dados ? new Request(url, { method: "POST", headers: { Origin: "https://frilabr.com" }, body: new URLSearchParams(dados) }) : new Request(url);
  return { request, context, params: {}, url: new URL(url), matches: [] } as never;
};

/** O que o formulário do turno leva quando a pessoa preenche o mínimo de um aviso de imagem íntima. */
const NO_FORMULARIO = {
  alvo: ALVO,
  turno: TURNO,
  opcoes: "foto_perfil,texto_vaga,recado_chamada,nome,nenhum",
  vaga_do_conteudo: VAGA,
  chamada: CHAMADA,
  motivo: "conteudo_intimo",
  conteudo: "foto_perfil",
  papel_intimo: "vitima",
  relato: RELATO,
};
type Campos = Record<string, string>;

/** A tela aberta, com um envio que caiu. `alterar` é a pessoa mexendo no formulário; `chave`, a que iria no próximo envio. */
async function caiu(mais: Campos = {}) {
  const tela = await abrir(rota, await rota.loader(argumentos(DO_TURNO, null)));
  const chave = () => tela.campo("chave")?.value;
  const enviados = { ...NO_FORMULARIO, ...mais, chave: chave() as string };
  await tela.mandar(enviados);
  const alterar = async (campos: Campos) => {
    const no = (nome: string) => Object.entries(tela.todos(nome)[0] as object).find(([propriedade]) => propriedade.startsWith("__reactProps"))?.[1] as { onChange: (evento: unknown) => void };
    const Original = globalThis.FormData;
    // O DOM mínimo não monta um `FormData` de um formulário: este lê os campos que o teste diz que estão nele.
    globalThis.FormData = class extends Original {
      constructor(formulario?: unknown) {
        super();
        for (const [nome, valor] of Object.entries((formulario as { campos?: Campos } | undefined)?.campos ?? {})) this.set(nome, valor);
      }
    } as typeof FormData;
    try {
      await act(async () => no("FORM").onChange({ currentTarget: { campos: { ...enviados, ...campos } } }));
    } finally {
      globalThis.FormData = Original;
    }
    if (campos.relato !== undefined) await tela.digitar(tela.campo("relato") as never, campos.relato);
    if (campos.motivo !== undefined) await tela.digitar(tela.radio(campos.motivo) as never, campos.motivo);
  };
  return { chave, enviada: enviados.chave, alterar };
}

describe("a chave sai só do que vai à API", () => {
  it.each([
    ["a representação escolhida e deixada para trás", {}, { representacao_intimo: "advogado" }],
    ["a representação trocada depois de voltar a ser a vítima", { representacao_intimo: "advogado" }, { representacao_intimo: "autoridade" }],
    ["o quem é do outro motivo", {}, { papel_violencia: "representante", representacao_violencia: "autoridade" }],
    ["o bloqueio, que não vai na denúncia", {}, { bloquear: "sim" }],
    ["as respostas escondidas num motivo comum", { motivo: "outro" }, { conteudo: "nome", parece_menor: "sim", papel_intimo: "representante" }],
    ["a vaga do conteúdo quando ele não é o texto da vaga", {}, { vaga_do_conteudo: OUTRA }],
    ["a chamada quando o conteúdo não é o recado", {}, { chamada: OUTRA }],
    ["a lista de opções da tela", {}, { opcoes: "nome,nenhum" }],
  ] as const)("mudar %s não troca a chave", async (_qual, noEnvio, mudanca) => {
    const { chave, enviada, alterar } = await caiu(noEnvio);
    await alterar(mudanca);
    expect(chave()).toBe(enviada);
  });

  it.each([
    ["o motivo", {}, { motivo: "violencia_mulher" }],
    ["o que se denuncia", {}, { conteudo: "nome" }],
    ["quem é", {}, { papel_intimo: "outra_pessoa" }],
    ["como representa", { papel_intimo: "representante", representacao_intimo: "advogado" }, { representacao_intimo: "autoridade" }],
    ["a idade", {}, { parece_menor: "sim" }],
    ["o relato", {}, { relato: `${RELATO}, e mais uma coisa` }],
    ["a vaga, quando o conteúdo é o texto dela", { conteudo: "texto_vaga" }, { vaga_do_conteudo: OUTRA }],
    ["a chamada, quando o conteúdo é o recado", { conteudo: "recado_chamada" }, { chamada: OUTRA }],
    ["o turno", {}, { turno: OUTRA }],
  ] as const)("mudar %s troca a chave, e desfazer traz a enviada de volta", async (_qual, noEnvio, mudanca) => {
    const { chave, enviada, alterar } = await caiu(noEnvio);
    await alterar(mudanca);
    expect(chave()).not.toBe(enviada);
    const antes = { ...NO_FORMULARIO, ...noEnvio } as Campos;
    await alterar(Object.fromEntries(Object.keys(mudanca).map((campo) => [campo, antes[campo] ?? ""])));
    expect(chave()).toBe(enviada);
  });
});

/** A tela desenhada no servidor com a resposta de um envio, depois de a releitura falhar. */
async function relida(sufixo: "" | ".data", campos: Campos = {}) {
  const url = DO_TURNO.replace("/denunciar?", `/denunciar${sufixo}?`);
  const resposta = await rota.action(argumentos(url, { ...NO_FORMULARIO, chave: "11111111-2222-4333-8444-555555555555", ...campos }));
  return async () => {
    const loaderData = await rota.loader(argumentos(DO_TURNO, null));
    const elemento = createElement(rota.default as unknown as ComponentType<Record<string, unknown>>, { loaderData, actionData: resposta });
    const roteador = createMemoryRouter([{ path: "*", element: elemento }], { initialEntries: ["/denunciar"] });
    return renderToStaticMarkup(createElement(RouterProvider, { router: roteador }));
  };
}
const opcoesDe = (pagina: string, nome: string) => [...pagina.matchAll(new RegExp(`<input[^>]*name="${nome}"[^>]*value="([^"]+)"`, "g"))].map((achado) => achado[1]);
const marcada = (pagina: string, nome: string, valor: string) => new RegExp(`<input(?=[^>]*name="${nome}")(?=[^>]*value="${valor}")[^>]*checked`).test(pagina);

describe.each(["", ".data"] as const)("envio sem resposta, e a releitura falha (%s)", (sufixo) => {
  it("sem a configuração, os motivos e as perguntas continuam, e o relato não volta", async () => {
    const desenhar = await relida(sufixo);
    mundo.semConfiguracao = true;
    const pagina = await desenhar();
    expect(opcoesDe(pagina, "motivo")).toEqual(["conteudo_intimo", "violencia_mulher", "assedio", "discriminacao", "risco_seguranca", "outro"]);
    expect(opcoesDe(pagina, "conteudo")).toEqual(["foto_perfil", "texto_vaga", "recado_chamada", "nome", "nenhum"]);
    expect(pagina).toContain(u.idade);
    expect(pagina).not.toContain(RELATO);
    if (sufixo === "") for (const [nome, valor] of [["motivo", "conteudo_intimo"], ["conteudo", "foto_perfil"], ["papel_intimo", "vitima"]] as const) expect(marcada(pagina, nome, valor), nome).toBe(true);
  });

  it("sem os turnos, o texto da vaga continua na lista, com a vaga que foi enviada", async () => {
    const desenhar = await relida(sufixo, { conteudo: "texto_vaga" });
    mundo.semTurnos = true;
    const pagina = await desenhar();
    expect(opcoesDe(pagina, "conteudo")).toContain("texto_vaga");
    expect(pagina).toMatch(new RegExp(`name="vaga_do_conteudo" value="${VAGA}"`));
    if (sufixo === "") expect(marcada(pagina, "conteudo", "texto_vaga")).toBe(true);
  });
});
