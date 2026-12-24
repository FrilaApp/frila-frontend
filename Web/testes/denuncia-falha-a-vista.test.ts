/** A denúncia montada de verdade, dos dois lados: quando o envio falha, a tela leva a pessoa ao aviso, que sai no topo. Dados sintéticos. */
import { act, createElement, useState } from "react";
import { renderToStaticMarkup } from "react-dom/server";
import { createMemoryRouter, createRoutesStub, RouterProvider } from "react-router";
import { afterEach, describe, expect, it, vi } from "vitest";

import DenunciarOProfissional, { action as enviarDaCasa } from "../app/rotas/contratante/moderacao/denunciar";
import DenunciarACasa, { action as enviarDoProfissional } from "../app/rotas/profissional/denunciar";
import { textos } from "../app/textos/pt-BR";
import { argumentos, ok, recusa } from "./contratante-apoio";
import { criarJanela, No } from "./dom-minimo";

const api = vi.hoisted(() => ({ GET: vi.fn(), POST: vi.fn() }));
vi.mock("cloudflare:workers", () => ({ env: {} }));
vi.mock("../app/servidor/deste-ambiente", () => ({ apiDoUsuario: () => api, avisoDoBloqueioLigado: () => false }));
const CHAVE = "3f2e1d0c-9b8a-4765-8432-10fedcba9876";
const loaderData = { alvo: "5a6b7c8d-9e0f-4a1b-8c2d-3e4f5a6b7c8d", turno: null, casa: null, chave: CHAVE, marcados: { turnos: [], completa: true } };
const falha = (erro: string, protocolo: string | null = null) => ({ protocolo, bloqueada: false, erro, chave: CHAVE, bloqueioPendente: protocolo !== null });
const SO_O_BLOQUEIO = "A denúncia foi enviada; só o bloqueio não foi feito.";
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
  ["a casa", DenunciarOProfissional, textos.contratanteModeracao],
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
  expect(focados.map((no) => [no.getAttribute("role"), no.textContent])).toEqual([["alert", `${enviada}${SO_O_BLOQUEIO} Para tentar de novo, toque em "Só bloquear, sem denunciar".`]]);
  expect(trazidos).toEqual(focados);
});

describe("D54: a denúncia foi e o bloqueio falhou", () => {
  const texto = (html: string) => html.replaceAll("&quot;", '"');

  it.each(LADOS)("%s: a tela diz que só o bloqueio não foi feito, e o botão citado está nela", (_lado, tela, t) => {
    const pagina = texto(semJavaScript(tela, falha("indisponivel", "6F1C2A4E")));
    expect(pagina).toContain(`<p>${SO_O_BLOQUEIO} Para tentar de novo, toque em "Só bloquear, sem denunciar".</p>`);
    // "Não deu para enviar" faria a pessoa achar que a denúncia não foi.
    expect(pagina).not.toContain(t.resultado.indisponivel);
    expect(pagina).toMatch(/<button type="submit"[^>]*>Só bloquear, sem denunciar<\/button>/);
  });

  it.each(LADOS)("%s: quando tentar de novo não resolve, diz o motivo em vez de mandar tentar", (_lado, tela, t) => {
    for (const erro of ["conta_suspensa", "nao_encontrado"] as const) {
      const pagina = texto(semJavaScript(tela, falha(erro, "6F1C2A4E")));
      expect(pagina).toContain(`<p>${SO_O_BLOQUEIO} ${t.resultado[erro]}</p>`);
      expect(pagina).not.toContain("Para tentar de novo");
    }
  });

  it.each(LADOS)("%s: sem denúncia enviada, a frase continua a de antes", (_lado, tela, t) => {
    const pagina = texto(semJavaScript(tela, falha("indisponivel")));
    expect(pagina).toContain(t.resultado.indisponivel);
    expect(pagina).not.toContain(SO_O_BLOQUEIO);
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
  api.POST.mockResolvedValue(recusa(500));
  const resposta = await enviar(argumentos(caminho, { alvo: loaderData.alvo, chave: CHAVE, motivo: "discriminacao", relato: RELATO, bloquear: "sim" }));
  const pagina = semJavaScript(tela, resposta);
  expect(JSON.stringify(resposta)).not.toContain("Relato");
  expect(pagina).not.toContain("Relato sintético");
  expect(pagina).toMatch(/role="alert"[^>]*>.*Por segurança, o relato não volta para a tela\. Escreva de novo antes de enviar\.<\/p><\/div>/);
  expect(pagina.match(/<input[^>]*checked=""[^>]*>/g)?.map((campo) => /value="([^"]*)"/.exec(campo)?.[1])).toEqual(["discriminacao", "sim"]);
  // Sem nada enviado, nada vem marcado.
  expect(semJavaScript(tela, undefined)).not.toContain('checked=""');
});

it.each(ENVIOS)("%s com JavaScript: a resposta não traz os campos, porque o navegador ainda os tem", async (_lado, _tela, enviar, caminho) => {
  api.POST.mockResolvedValue(recusa(500));
  const resposta = await enviar(argumentos(`${caminho}.data`, { alvo: loaderData.alvo, chave: CHAVE, motivo: "assedio", relato: RELATO }));
  expect(resposta).toEqual(falha("indisponivel"));
});

it.each(ENVIOS)("%s: a denúncia que foi não devolve o relato à tela", async (_lado, _tela, enviar, caminho) => {
  api.POST.mockResolvedValue(ok({ ocorrencia_id: "6f1c2a4e-2b7d-4c5e-9a1f-3d2e1c0b9a88" }));
  expect(JSON.stringify(await enviar(argumentos(caminho, { alvo: loaderData.alvo, chave: CHAVE, motivo: "assedio", relato: RELATO })))).not.toContain("Relato");
});
