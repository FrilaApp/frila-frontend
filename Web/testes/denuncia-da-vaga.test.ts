/**
 * A denúncia aberta da vaga diz qual vaga, só onde o Worker tem `VAGA_ID_NA_DENUNCIA` (o servidor antigo recusa o
 * parâmetro, e a denúncia inteira se perderia). A denúncia vale mais que o vínculo: se o servidor recusar a vaga, ela
 * vai sem a vaga. Dados sintéticos.
 */
import { readFileSync } from "node:fs";
import { createElement, type ComponentType } from "react";
import { renderToStaticMarkup } from "react-dom/server";
import { createMemoryRouter, RouterContextProvider, RouterProvider } from "react-router";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";

import { contextoDaSessao } from "../app/contexto";
import * as rota from "../app/rotas/profissional/denunciar";
import { envioEmDuvida } from "../app/textos/envio-em-duvida";
import { abrir, fecharTela } from "./queda-apoio";

const { default: Denunciar, action: denunciar, loader: carregar } = rota;
const api = vi.hoisted(() => ({ GET: vi.fn(), POST: vi.fn() }));
const chaveDoWorker = vi.hoisted(() => ({ ligada: false }));
vi.mock("../app/servidor/deste-ambiente", () => ({ apiDoUsuario: () => api, avisoDoBloqueioLigado: () => false, vagaNaDenunciaLigada: () => chaveDoWorker.ligada }));

const CASA = "0b8a7c6d-5e4f-4a3b-8c2d-1e0f9a8b7c6d";
const VAGA = "9a8b7c6d-5e4f-4a3b-8c2d-1e0f0b8a7c6d";
const OUTRA = "7a8b7c6d-5e4f-4a3b-8c2d-1e0f0b8a7c6d";
const DA_VAGA = `https://frilabr.com/app/denunciar?alvo=${CASA}&vaga=${VAGA}`;
const escrito = { motivo: "outro", relato: "relato com detalhes" };
/** A chave que vai ao servidor sai do formulário e do corpo: não é mais a do formulário. */
const DERIVADA = expect.stringMatching(/^[0-9a-f]{8}-[0-9a-f]{4}-8[0-9a-f]{3}-[89ab][0-9a-f]{3}-[0-9a-f]{12}$/);

const argumentos = (url: string, dados: URLSearchParams | null) => {
  const context = new RouterContextProvider();
  context.set(contextoDaSessao, { acesso: "token-sintetico", usuarioId: "u1", email: "p@example.com", visitante: null });
  const request = dados ? new Request(url, { method: "POST", headers: { Origin: "https://frilabr.com" }, body: dados }) : new Request(url);
  return { request, context, params: {}, url: new URL(url), matches: [] } as never;
};

/** A tela desenhada do endereço, com a resposta do último envio. */
async function desenhar(endereco: string, actionData?: unknown) {
  const loaderData = await carregar(argumentos(endereco, null));
  const elemento = createElement(Denunciar as unknown as ComponentType<Record<string, unknown>>, { loaderData, actionData });
  const roteador = createMemoryRouter([{ path: "*", element: elemento }], { initialEntries: ["/denunciar"] });
  return renderToStaticMarkup(createElement(RouterProvider, { router: roteador }));
}
/** Os campos escondidos do formulário da denúncia (o primeiro da tela): é daqui que saem a chave e a vaga. */
const escondidos = (pagina: string) => {
  const formulario = pagina.match(/<form[^>]*>.*?<\/form>/s)?.[0] ?? "";
  return Object.fromEntries([...formulario.matchAll(/<input type="hidden" name="([^"]+)" value="([^"]*)"/g)].map(([, nome = "", valor = ""]) => [nome, valor]));
};
/** O que o navegador manda: os escondidos da tela e o que a pessoa escreveu. */
const enviar = (endereco: string, campos: Record<string, string> | URLSearchParams) =>
  denunciar(argumentos(endereco, campos instanceof URLSearchParams ? campos : new URLSearchParams(campos)));
const daTela = async (actionData?: unknown, endereco = DA_VAGA) => ({ ...escondidos(await desenhar(endereco, actionData)), ...escrito });

const enviados = () => api.POST.mock.calls.filter(([caminho]) => caminho === "/rpc/denunciar").map(([, pedido]) => pedido.body as Record<string, unknown>);
const aceita = { data: { ocorrencia_id: "6f1c2a4e-2b7d-4c5e-9a1f-3d2e1c0b9a88", prazo_resposta_ate: null }, response: new Response() };
const recusa = (status: number, code?: string, details?: string) => ({ error: { code, details }, response: new Response(null, { status }) });
const recusaDaVaga = recusa(422, "campo_invalido", "vaga_id");

beforeEach(() => {
  chaveDoWorker.ligada = true;
  api.POST.mockReset().mockResolvedValue(aceita);
});
afterEach(fecharTela);

describe("a vaga no pedido ao servidor", () => {
  it("sem a variável, o pedido do Worker ao servidor é o de sempre, mesmo com a vaga no formulário", async () => {
    chaveDoWorker.ligada = false;
    const campos = await daTela();
    expect(campos).toMatchObject({ vaga: VAGA });
    await enviar(DA_VAGA, campos);
    expect(enviados()).toStrictEqual([{ alvo_tipo: "estabelecimento", alvo_id: CASA, turno_id: null, ...escrito, chave: DERIVADA }]);
  });

  it("com a variável, vai a vaga; depois de um envio sem resposta, a tela repete a mesma chave e a mesma vaga", async () => {
    api.POST.mockRejectedValueOnce(new TypeError("Network connection lost."));
    const primeiros = await daTela();
    const duvida = await enviar(DA_VAGA, primeiros);
    expect(duvida).toMatchObject({ duvida: true });
    const segundos = await daTela(duvida);
    await enviar(DA_VAGA, segundos);
    expect(segundos).toMatchObject({ chave: (primeiros as Record<string, string>).chave, vaga: VAGA });
    expect(enviados()).toHaveLength(2);
    expect(enviados()[1]).toStrictEqual(enviados()[0]);
    expect(enviados()[0]).toMatchObject({ vaga_id: VAGA, chave: DERIVADA });
  });

  it("a conexão do navegador cai: a chave e a vaga no formulário são as que foram enviadas", async () => {
    const loaderData = await carregar(argumentos(DA_VAGA, null));
    const tela = await abrir(rota, loaderData, [null]);
    const nomeDo = (no: { getAttribute: (n: string) => string | null }) => no.getAttribute("name") ?? (no as unknown as { name?: string }).name;
    const valorDe = (nome: string) => (tela.todos("INPUT").find((no) => nomeDo(no) === nome) as unknown as { value: string } | undefined)?.value;
    const antes = { chave: valorDe("chave") ?? "", vaga: valorDe("vaga") ?? "" };
    await tela.mandar({ alvo: CASA, turno: "", ...antes, ...escrito });
    expect(tela.texto()).toContain(envioEmDuvida.titulo);
    expect({ chave: valorDe("chave"), vaga: valorDe("vaga") }).toEqual(antes);
  });

  it("o servidor recusa só a vaga: a mesma denúncia vai de novo, uma vez, com a mesma chave e sem a vaga", async () => {
    api.POST.mockResolvedValueOnce(recusaDaVaga);
    const resposta = await enviar(DA_VAGA, await daTela());
    expect(resposta).toMatchObject({ protocolo: "6F1C2A4E", erro: null });
    const [primeiro, segundo] = enviados();
    expect(enviados()).toHaveLength(2);
    expect(primeiro).toMatchObject({ vaga_id: VAGA });
    expect(segundo).toStrictEqual(Object.fromEntries(Object.entries(primeiro ?? {}).filter(([campo]) => campo !== "vaga_id")));
  });

  it("o reenvio sem a vaga fica sem resposta: dúvida, sem terceira tentativa, e a tela repete a mesma chave", async () => {
    api.POST.mockResolvedValueOnce(recusaDaVaga).mockRejectedValueOnce(new TypeError("Network connection lost."));
    const primeiros = await daTela();
    const duvida = await enviar(DA_VAGA, primeiros);
    expect(duvida).toMatchObject({ duvida: true });
    expect(enviados()).toHaveLength(2);
    api.POST.mockResolvedValueOnce(recusaDaVaga);
    await enviar(DA_VAGA, await daTela(duvida));
    expect(primeiros).toHaveProperty("chave");
    // O reenvio sem a vaga e o da tela levam a mesma chave.
    expect(new Set(enviados().map((corpo) => corpo.chave)).size).toBe(1);
  });

  it.each([
    ["outro campo inválido", recusa(422, "campo_invalido", "alvo_id")],
    ["relato curto", recusa(422, "campo_invalido", "relato")],
    ["vaga obrigatória", recusa(422, "campo_obrigatorio", "vaga_id")],
    ["422 sem detalhe", recusa(422, "campo_invalido")],
    ["alvo não encontrado", recusa(404, "nao_encontrado")],
    ["500", recusa(500)],
    ["503", recusa(503)],
  ])("%s: não há reenvio", async (_caso, resposta) => {
    api.POST.mockResolvedValue(resposta);
    await enviar(DA_VAGA, await daTela());
    expect(enviados()).toHaveLength(1);
  });

  it("sem resposta na primeira tentativa: não há reenvio automático", async () => {
    api.POST.mockRejectedValue(new TypeError("Network connection lost."));
    await enviar(DA_VAGA, await daTela());
    expect(enviados()).toHaveLength(1);
  });

  it("a recusa do reenvio aparece como ela é, sem outra tentativa", async () => {
    api.POST.mockResolvedValueOnce(recusaDaVaga).mockResolvedValue(recusa(404, "nao_encontrado"));
    expect(await enviar(DA_VAGA, await daTela())).toMatchObject({ erro: "nao_encontrado" });
    expect(enviados()).toHaveLength(2);
  });

  it.each([
    ["sem vaga (turno, chamada, perfil)", []],
    ["vaga vazia", [""]],
    ["vaga que não é um identificador", ["../x"]],
    ["vaga repetida", [VAGA, OUTRA]],
    ["a mesma vaga duas vezes", [VAGA, VAGA]],
  ])("%s no formulário: o pedido vai sem vaga", async (_caso, vagas) => {
    const corpo = new URLSearchParams({ alvo: CASA, turno: "", chave: "11111111-2222-4333-8444-555555555555", ...escrito });
    for (const vaga of vagas) corpo.append("vaga", vaga);
    await enviar(DA_VAGA, corpo);
    expect(enviados()).toHaveLength(1);
    expect(enviados()[0]).not.toHaveProperty("vaga_id");
  });
});

describe("a tela", () => {
  it("sem vaga no endereço, com uma que não é identificador, ou repetida, o formulário não a leva", async () => {
    for (const resto of ["", "&vaga=lixo", `&vaga=${VAGA}&vaga=${OUTRA}`, `&vaga=${VAGA}&vaga=`]) {
      const campos = escondidos(await desenhar(`https://frilabr.com/app/denunciar?alvo=${CASA}${resto}`));
      expect(campos).toHaveProperty("chave");
      expect(campos).not.toHaveProperty("vaga");
    }
  });
});

it("o link de denúncia do detalhe da vaga diz qual é a vaga", async () => {
  const { default: Vaga } = await import("../app/rotas/profissional/vaga");
  const vaga = { id: VAGA, funcao: "Garçom", casa: "Bar Sintético", casaId: CASA, periodo: "domingo", valor: "R$ 150,00", local: "Rua 1", regiao: "Plano Piloto", distancia: null, responsavel: "Pessoa Sintética", traje: "", observacoes: "", inclusos: [], modo: "urgencia", posicoes: 1, oculta: false, aceitaCandidatura: true };
  const elemento = createElement(Vaga as unknown as ComponentType<Record<string, unknown>>, { loaderData: { estado: "ok", vaga, candidatura: null, turnoId: null, turnoCanceladoId: null } });
  const roteador = createMemoryRouter([{ path: "*", element: elemento }], { initialEntries: ["/vaga"] });
  expect(renderToStaticMarkup(createElement(RouterProvider, { router: roteador }))).toContain(`href="/denunciar?alvo=${CASA}&amp;vaga=${VAGA}"`);
});

describe("a chave VAGA_ID_NA_DENUNCIA", () => {
  it("no wrangler.jsonc: ligada no teste e ausente em producao", () => {
    const semComentarios = readFileSync(new URL("../wrangler.jsonc", import.meta.url), "utf8").replace(/^\/\*[\s\S]*?\*\//, "").replace(/^\s*\/\/.*$/gm, "");
    const config = JSON.parse(semComentarios) as { vars: Record<string, string>; env: { producao: { vars: Record<string, string> } } };
    expect(config.vars.VAGA_ID_NA_DENUNCIA).toBe("ligado");
    expect(config.env.producao.vars).not.toHaveProperty("VAGA_ID_NA_DENUNCIA");
  });
});
