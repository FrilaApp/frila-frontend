/**
 * A denúncia de quem tem conta: os outros canais do Ligue 180 sempre à vista, o mínimo do relato em caracteres e a chave
 * que sai do corpo, também sem JavaScript. Dados sintéticos.
 */
import { createElement, type ComponentType } from "react";
import { renderToStaticMarkup } from "react-dom/server";
import { createMemoryRouter, RouterContextProvider, RouterProvider } from "react-router";
import { beforeEach, describe, expect, it, vi } from "vitest";

import { contextoDaSessao } from "../app/contexto";
import * as daCasa from "../app/rotas/contratante/moderacao/denunciar";
import * as doProfissional from "../app/rotas/profissional/denunciar";

const api = vi.hoisted(() => ({ GET: vi.fn(), POST: vi.fn() }));
vi.mock("../app/servidor/deste-ambiente", () => ({ apiDoUsuario: () => api, avisoDoBloqueioLigado: () => false, vagaNaDenunciaLigada: () => false }));

const ALVO = "0b8a7c6d-5e4f-4a3b-8c2d-1e0f9a8b7c6d";
const DO_FORMULARIO = "11111111-2222-4333-8444-555555555555";
const RELATO = "relato com detalhes suficientes";
const CANAIS = /<a href="https:\/\/www\.gov\.br\/mulheres\/pt-br\/ligue180" target="_blank" rel="noreferrer"[^>]*>Outros canais do Ligue 180<\/a>/;
const LADOS = [
  ["quem trabalha denuncia a casa", doProfissional, "https://frilabr.com/app/denunciar"],
  ["a casa denuncia quem trabalha", daCasa, "https://frilabr.com/app/casa/denunciar"],
] as const;

let recurso: boolean;
const protocolo = { data: { ocorrencia_id: "6f1c2a4e-2b7d-4c5e-9a1f-3d2e1c0b9a88", tipo: "denuncia", criada_em: "2026-12-27T12:00:00Z", prazo_resposta_ate: null }, response: new Response() };
beforeEach(() => {
  recurso = false;
  api.GET.mockReset().mockImplementation(async (caminho: string) => ({ data: caminho === "/rpc/configuracao_do_app" ? { recursos: { denuncia_urgente: recurso } } : [], response: new Response() }));
  api.POST.mockReset().mockResolvedValue(protocolo);
});

const argumentos = (url: string, dados: Record<string, string> | null) => {
  const context = new RouterContextProvider();
  context.set(contextoDaSessao, { acesso: "token-sintetico", usuarioId: "u1", email: "p@example.com", visitante: null });
  const request = dados ? new Request(url, { method: "POST", headers: { Origin: "https://frilabr.com" }, body: new URLSearchParams(dados) }) : new Request(url);
  return { request, context, params: {}, url: new URL(url), matches: [] } as never;
};
type Lado = (typeof LADOS)[number][1];
/** A marca escondida do formulário desta versão: a chave que vai sai do formulário e do corpo. */
const MARCA = { versao_da_chave: "2" };
const enviar = (rota: Lado, base: string, campos: Record<string, string> = {}, sufixo = "") =>
  rota.action(argumentos(`${base}${sufixo}?alvo=${ALVO}`, { alvo: ALVO, chave: DO_FORMULARIO, motivo: "assedio", relato: RELATO, ...campos })) as unknown as Promise<Record<string, unknown>>;
async function desenhar(rota: Lado, base: string, actionData?: unknown, busca = `?alvo=${ALVO}`) {
  const loaderData = await rota.loader(argumentos(`${base}${busca}`, null));
  const elemento = createElement(rota.default as unknown as ComponentType<Record<string, unknown>>, { loaderData, actionData });
  const roteador = createMemoryRouter([{ path: "*", element: elemento }], { initialEntries: ["/denunciar"] });
  return renderToStaticMarkup(createElement(RouterProvider, { router: roteador }));
}
const corpos = () => api.POST.mock.calls.filter(([caminho]) => caminho === "/rpc/denunciar").map(([, pedido]) => pedido.body as { chave: string; relato: string });

describe.each(LADOS)("%s", (_lado, rota, base) => {
  it.each([false, true])("os outros canais do 180 junto do botão, com o recurso %s", async (ligado) => {
    recurso = ligado;
    for (const busca of [`?alvo=${ALVO}`, `?alvo=${ALVO}&so=bloquear`, ""]) {
      const pagina = await desenhar(rota, base, undefined, busca);
      expect(pagina).toMatch(CANAIS);
      expect(pagina.indexOf('href="tel:180"')).toBeLessThan(pagina.search(CANAIS));
    }
    expect(await desenhar(rota, base, await enviar(rota, base))).toMatch(CANAIS);
  });

  it("o mínimo do relato conta caracteres: oito letras e um emoji não passam", async () => {
    expect(await enviar(rota, base, { relato: `${"a".repeat(8)}\u{1F600}` })).toMatchObject({ erro: "relato_curto" });
    expect(corpos()).toHaveLength(0);
    await enviar(rota, base, { relato: `${"a".repeat(9)}\u{1F600}` });
    expect(corpos()[0]?.relato).toBe(`${"a".repeat(9)}\u{1F600}`);
  });

  /** Os campos escondidos do formulário da denúncia na tela desenhada com a resposta: é o que o envio seguinte leva. */
  const escondidos = async (resposta?: unknown) => {
    const formulario = (await desenhar(rota, base, resposta)).match(/<form[^>]*>.*?<\/form>/s)?.[0] ?? "";
    return Object.fromEntries([...formulario.matchAll(/<input type="hidden" name="([^"]+)" value="([^"]*)"/g)].map(([, nome = "", valor = ""]) => [nome, valor]));
  };
  const chaves = () => corpos().map(({ chave }) => chave);
  const DERIVADA = /^[0-9a-f]{8}-[0-9a-f]{4}-8[0-9a-f]{3}-[89ab][0-9a-f]{3}-[0-9a-f]{12}$/;

  // Sem JavaScript, a tela repete a chave do formulário. Quem diz se é a mesma denúncia é o corpo.
  it("página desta versão: depois de um envio sem resposta, o relato reescrito vira outra chave; o mesmo, a mesma", async () => {
    api.POST.mockRejectedValueOnce(new TypeError("Network connection lost."));
    const daPagina = await escondidos();
    expect(daPagina).toMatchObject(MARCA);
    const resposta = await enviar(rota, base, daPagina);
    expect(resposta).toMatchObject({ duvida: true, chave: daPagina.chave });
    const denovo = await escondidos(resposta);
    expect(denovo).toMatchObject({ ...MARCA, chave: daPagina.chave });
    await enviar(rota, base, denovo);
    await enviar(rota, base, { ...denovo, relato: `${RELATO}, e mais o que faltou` });
    await enviar(rota, base, { ...denovo, relato: `  ${RELATO}  ` });
    const [primeiro, igual, mudado, comEspacos] = chaves();
    expect(primeiro).toMatch(DERIVADA);
    expect(igual).toBe(primeiro);
    expect(comEspacos).toBe(primeiro);
    expect(mudado).not.toBe(primeiro);
  });

  // Quem enviou antes da publicação mandou a chave do formulário. Repetindo depois, tem de ir a mesma.
  it.each([
    ["sem JavaScript", "", {}],
    ["com JavaScript", ".data", {}],
    ["com uma marca que não se conhece", "", { versao_da_chave: "9" }],
  ])("página da versão anterior (%s): vai a chave do formulário, também depois de a tela ser redesenhada", async (_qual, sufixo, marca) => {
    api.POST.mockRejectedValueOnce(new TypeError("Network connection lost."));
    const resposta = await enviar(rota, base, marca, sufixo);
    expect(resposta).toMatchObject({ duvida: true, chave: DO_FORMULARIO });
    const denovo = await escondidos(resposta);
    expect(denovo.chave).toBe(DO_FORMULARIO);
    expect(denovo).not.toHaveProperty("versao_da_chave");
    api.POST.mockRejectedValueOnce(new TypeError("Network connection lost."));
    await enviar(rota, base, denovo);
    await enviar(rota, base, denovo);
    expect(chaves()).toEqual([DO_FORMULARIO, DO_FORMULARIO, DO_FORMULARIO]);
  });

  it("recusa antes do envio: a tela redesenhada guarda a versão do formulário", async () => {
    expect(await escondidos(await enviar(rota, base, { ...MARCA, relato: "curto" }))).toMatchObject(MARCA);
    expect(await escondidos(await enviar(rota, base, { relato: "curto" }))).not.toHaveProperty("versao_da_chave");
  });

  it("outro formulário com o mesmo texto é outra denúncia", async () => {
    await enviar(rota, base, MARCA);
    await enviar(rota, base, { ...MARCA, chave: "99999999-2222-4333-8444-555555555555" });
    expect(chaves()[0]).not.toBe(chaves()[1]);
  });
});
