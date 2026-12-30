/** A denúncia montada de verdade, dos dois lados: quando o envio falha, a tela leva a pessoa ao aviso, que sai no topo. Dados sintéticos. */
import { act, createElement, useState } from "react";
import { renderToStaticMarkup } from "react-dom/server";
import { createMemoryRouter, createRoutesStub, RouterProvider } from "react-router";
import { afterEach, describe, expect, it, vi } from "vitest";

import DenunciarOProfissional, { action as enviarDaCasa } from "../app/rotas/contratante/moderacao/denunciar";
import DenunciarACasa, { action as enviarDoProfissional } from "../app/rotas/profissional/denunciar";
import { contratanteModeracao } from "../app/textos/contratante-moderacao";
import { textos } from "../app/textos/pt-BR";
import { argumentos, ok, recusa, semResposta } from "./contratante-apoio";
import { criarJanela, No } from "./dom-minimo";

const api = vi.hoisted(() => ({ GET: vi.fn(), POST: vi.fn() }));
vi.mock("cloudflare:workers", () => ({ env: {} }));
vi.mock("../app/servidor/deste-ambiente", () => ({ apiDoUsuario: () => api, vagaNaDenunciaLigada: () => false }));
const CHAVE = "3f2e1d0c-9b8a-4765-8432-10fedcba9876";
const loaderData = { alvo: "5a6b7c8d-9e0f-4a1b-8c2d-3e4f5a6b7c8d", turno: null, casa: null, chave: CHAVE, marcados: { turnos: [], completa: true } };
const falha = (erro: string, protocolo: string | null = null) => ({ protocolo, prazoRespostaAte: null, bloqueada: false, erro, chave: CHAVE, bloqueioPendente: protocolo !== null });
// Frases finais do Design (lista das telas), inteiras: não mudam sozinhas.
const TENTE = "Só o bloqueio não foi confirmado. Tente bloquear de novo.";
const SUSPENSA = "O bloqueio não foi feito, porque a sua conta está suspensa. Fale com o suporte para saber mais.";
let desmontar = () => {};
afterEach(() => {
  desmontar();
  vi.restoreAllMocks();
  vi.unstubAllGlobals();
});

/** Monta a tela sem resposta e devolve como responder, o que recebeu o foco e o que veio à vista, na ordem. */
async function montar(tela: unknown) {
  const focados: No[] = [];
  const trazidos: No[] = [];
  vi.spyOn(No.prototype, "focus").mockImplementation(function (this: No) {
    focados.push(this);
  });
  vi.spyOn(No.prototype, "scrollIntoView").mockImplementation(function (this: No) {
    trazidos.push(this);
  });
  const { janela, documento, corpo } = criarJanela("https://frilabr.com/app/denunciar", vi.fn());
  for (const [nome, valor] of Object.entries({ window: janela, document: documento, HTMLIFrameElement: janela.HTMLIFrameElement, IS_REACT_ACT_ENVIRONMENT: true })) vi.stubGlobal(nome, valor);
  const { createRoot } = await import("react-dom/client");
  let trocar: (resposta: object) => void = () => {};
  const Casca = () => {
    const [actionData, setResposta] = useState<object>();
    trocar = setResposta;
    return createElement(tela as never, { loaderData, actionData } as never);
  };
  const roteador = createMemoryRouter([{ path: "/", element: createElement(Casca) }]);
  const raiz = createRoot(corpo as never);
  await act(async () => raiz.render(createElement(RouterProvider, { router: roteador })));
  desmontar = () => {
    act(() => raiz.unmount());
    roteador.dispose();
  };
  return { focados, trazidos, responder: (resposta: object) => act(async () => trocar(resposta)) };
}

const LADOS = [
  ["o profissional", DenunciarACasa, textos.profissional.moderacao],
  ["a casa", DenunciarOProfissional, contratanteModeracao],
] as const;

it.each(LADOS)("%s denuncia e o envio falha: a tela traz o aviso à vista, com o foco nele, a cada tentativa", async (_lado, tela, t) => {
  const { focados, trazidos, responder } = await montar(tela);
  expect(focados).toEqual([]);
  await responder(falha("indisponivel"));
  await responder(falha("indisponivel"));
  expect(focados.map((no) => no.textContent)).toEqual([t.resultado.indisponivel, t.resultado.indisponivel]);
  // Sem o `tabindex`, um parágrafo não recebe foco; com o mesmo elemento, o leitor de tela fica mudo na segunda vez.
  expect(focados.map((no) => [no.getAttribute("role"), no.getAttribute("tabindex")])).toEqual([["alert", "-1"], ["alert", "-1"]]);
  expect(focados[1]).not.toBe(focados[0]);
  expect(trazidos).toEqual(focados);
});

it.each(LADOS)("%s: a denúncia foi, mas o bloqueio falhou: o foco vai a um aviso só, que diz as duas coisas", async (_lado, tela, t) => {
  const { focados, trazidos, responder } = await montar(tela);
  await responder(falha("indisponivel", "6F1C2A4E"));
  const enviada = t.denunciaEnviada.replace("{protocolo}", "6F1C2A4E");
  expect(enviada).toContain("6F1C2A4E");
  // Quem só ouve precisa saber, no mesmo anúncio, que a denúncia foi: ela vem primeiro.
  expect(focados.map((no) => [no.getAttribute("role"), no.textContent])).toEqual([["alert", `${enviada}${TENTE}`]]);
  expect(trazidos).toEqual(focados);
});

describe("D54: a denúncia foi e o bloqueio falhou", () => {
  const DE_CADA_LADO = [
    ["o profissional", DenunciarACasa, enviarDoProfissional, "/denunciar", "Bloquear esta casa", "O bloqueio não foi feito, porque esta casa não está mais disponível."],
    ["a casa", DenunciarOProfissional, enviarDaCasa, "/casa/denunciar", "Bloquear este profissional", "O bloqueio não foi feito, porque este profissional não está mais disponível."],
  ] as const;
  const botoes = (html: string) => [...html.matchAll(/<button type="submit"[^>]*>([^<]*)<\/button>/g)].map(([, nome]) => nome);
  /** O que vem logo abaixo de "Denúncia enviada. Protocolo…", no mesmo aviso. */
  const abaixo = (html: string) => /<p>Denúncia enviada\. Protocolo 6F1C2A4E\.[^<]*<\/p><p>([^<]*)<\/p><\/div>/.exec(html)?.[1];

  it.each(DE_CADA_LADO)("%s: dá para tentar de novo, com um botão que não parece desfazer a denúncia", (_lado, tela, _enviar, _caminho, botao) => {
    const pagina = semJavaScript(tela, falha("indisponivel", "6F1C2A4E"));
    expect(abaixo(pagina)).toBe(TENTE);
    expect(botoes(pagina)).toEqual([botao]);
    expect(pagina).toContain('name="protocolo" value="6F1C2A4E"');
  });

  it.each(DE_CADA_LADO)("%s: conta suspensa ou alvo que não existe mais: diz o motivo, sem o botão e sem trazer o formulário de volta", (_lado, tela, _enviar, _caminho, _botao, indisponivel) => {
    for (const [erro, frase] of [["conta_suspensa", SUSPENSA], ["nao_encontrado", indisponivel]] as const) {
      const pagina = semJavaScript(tela, falha(erro, "6F1C2A4E"));
      expect(abaixo(pagina)).toBe(frase);
      expect(botoes(pagina)).toEqual([]);
      expect(pagina).not.toMatch(/<form|name="relato"|name="motivo"/);
    }
  });

  it.each(DE_CADA_LADO)("%s: antes da denúncia, e quando ela é que falha, o botão guarda o nome de sempre", (_lado, tela, _enviar, _caminho, botao) => {
    for (const resposta of [undefined, falha("indisponivel"), { ...falha("indisponivel"), bloqueioPendente: true }]) {
      const pagina = semJavaScript(tela, resposta);
      expect(botoes(pagina)).toContain("Só bloquear, sem denunciar");
      expect(botoes(pagina)).not.toContain(botao);
      expect(pagina).not.toMatch(/bloqueio não foi/);
    }
  });

  it.each(DE_CADA_LADO)("%s: só o 'não encontrado' do servidor diz que o alvo não existe mais; outro 404 é falha, e dá para tentar de novo", async (_lado, tela, enviar, caminho, _botao, indisponivel) => {
    const frase = async (resposta: unknown) => {
      api.POST.mockReset();
      api.POST.mockResolvedValueOnce(ok({ ocorrencia_id: "6f1c2a4e-2b7d-4c5e-9a1f-3d2e1c0b9a88" })).mockResolvedValueOnce(resposta);
      return abaixo(semJavaScript(tela, await enviar(argumentos(caminho, { alvo: loaderData.alvo, chave: CHAVE, motivo: "assedio", relato: RELATO, bloquear: "sim" }))));
    };
    expect(await frase(recusa(404, "nao_encontrado"))).toBe(indisponivel);
    // A função que falta no servidor também responde 404.
    expect(await frase(recusa(404, "PGRST202"))).toBe(TENTE);
    expect(await frase(recusa(403, "sem_permissao", "conta_suspensa"))).toBe(SUSPENSA);
    expect(await frase(recusa(403, "42501"))).toBe(TENTE);
    expect(await frase(recusa(500))).toBe(TENTE);
  });

  it.each(DE_CADA_LADO)("%s: a sessão acaba entre a denúncia e o bloqueio: o protocolo fica na tela, com o caminho para entrar", async (_lado, tela, enviar, caminho, _botao, indisponivel) => {
    const alvo = /esta casa|este profissional/.exec(indisponivel)?.[0];
    const dados = { alvo: loaderData.alvo, chave: CHAVE, motivo: "assedio", relato: RELATO, bloquear: "sim" };
    api.POST.mockReset();
    api.POST.mockResolvedValueOnce(ok({ ocorrencia_id: "6f1c2a4e-2b7d-4c5e-9a1f-3d2e1c0b9a88" })).mockResolvedValue(recusa(401, "nao_autenticado"));
    // Na primeira vez e ao repetir só o bloqueio.
    for (const envio of [dados, { alvo: loaderData.alvo, chave: CHAVE, intencao: "bloquear", protocolo: "6F1C2A4E" }]) {
      const resposta = (await enviar(argumentos(caminho, envio))) as unknown as { data: object; init: ResponseInit };
      // Com 401, o React Router não relê a página; a releitura, sem sessão, levaria a pessoa embora antes de ela ler o protocolo.
      expect(resposta.init).toEqual({ status: 401 });
      const pagina = semJavaScript(tela, resposta.data);
      expect(abaixo(pagina)).toBe(`O bloqueio não foi feito, porque a sua sessão acabou. Entre de novo para bloquear ${alvo}.`);
      expect(pagina).toMatch(/<a [^>]*href="\/entrar\?volta=[^"]*"[^>]*>Entrar<\/a>/);
      expect(botoes(pagina)).toEqual([]);
      expect(pagina).not.toMatch(/<form|name="relato"/);
    }
    // Sem denúncia enviada, não há protocolo a perder: vai direto para Entrar, como sempre.
    for (const envio of [dados, { alvo: loaderData.alvo, chave: CHAVE, intencao: "bloquear" }]) await expect(enviar(argumentos(caminho, envio))).rejects.toMatchObject({ status: 302 });
  });
});

/** O HTML que o servidor devolve depois do envio: é tudo o que tem quem está sem JavaScript. */
const semJavaScript = (tela: unknown, actionData: unknown) =>
  renderToStaticMarkup(createElement(createRoutesStub([{ path: "/", Component: () => createElement(tela as never, { loaderData, actionData } as never) }]), { initialEntries: ["/"] }));
const RELATO = 'Relato sintético, com "aspas" e <sinais>.';
const ENVIOS = [
  ["o profissional", DenunciarACasa, enviarDoProfissional, "/denunciar"],
  ["a casa", DenunciarOProfissional, enviarDaCasa, "/casa/denunciar"],
] as const;

it.each(ENVIOS)("%s sem JavaScript: se o envio falha, o motivo e a caixa de bloquear voltam marcados; o relato não volta, e a tela pede para escrever de novo", async (_lado, tela, enviar, caminho) => {
  api.POST.mockResolvedValue(semResposta());
  const resposta = await enviar(argumentos(caminho, { alvo: loaderData.alvo, chave: CHAVE, motivo: "discriminacao", relato: RELATO, bloquear: "sim" }));
  const pagina = semJavaScript(tela, resposta);
  expect(JSON.stringify(resposta)).not.toContain("Relato");
  expect(pagina).not.toContain("Relato sintético");
  expect(pagina).toContain("Por segurança, o relato não volta para a tela. Escreva de novo antes de enviar.");
  expect(pagina).toMatch(/role="alert"[^>]*>.*Não deu para confirmar/);
  expect(pagina.match(/<input[^>]*checked=""[^>]*>/g)?.map((campo) => /value="([^"]*)"/.exec(campo)?.[1])).toEqual(["discriminacao", "sim"]);
  // Sem nada enviado, nada vem marcado.
  expect(semJavaScript(tela, undefined)).not.toContain('checked=""');
});

it.each(ENVIOS)("%s com JavaScript: a resposta não traz os campos, porque o navegador ainda os tem", async (_lado, _tela, enviar, caminho) => {
  api.POST.mockResolvedValue(semResposta());
  const resposta = await enviar(argumentos(`${caminho}.data`, { alvo: loaderData.alvo, chave: CHAVE, motivo: "assedio", relato: RELATO }));
  // Sem código de recusa, a denúncia pode ter ido: a resposta vai em dúvida.
  expect(resposta).toEqual({ ...falha("indisponivel"), duvida: true });
});

it.each(ENVIOS)("%s: a denúncia que foi não devolve o relato à tela", async (_lado, _tela, enviar, caminho) => {
  api.POST.mockResolvedValue(ok({ ocorrencia_id: "6f1c2a4e-2b7d-4c5e-9a1f-3d2e1c0b9a88" }));
  expect(JSON.stringify(await enviar(argumentos(caminho, { alvo: loaderData.alvo, chave: CHAVE, motivo: "assedio", relato: RELATO })))).not.toContain("Relato");
});
