/** A denúncia montada de verdade, dos dois lados: quando o envio falha, a tela leva a pessoa ao aviso, que sai no topo. Dados sintéticos. */
import { act, createElement, useState } from "react";
import { createMemoryRouter, RouterProvider } from "react-router";
import { afterEach, expect, it, vi } from "vitest";

import DenunciarOProfissional from "../app/rotas/contratante/moderacao/denunciar";
import DenunciarACasa from "../app/rotas/profissional/denunciar";
import { textos } from "../app/textos/pt-BR";
import { criarJanela, No } from "./dom-minimo";

vi.mock("cloudflare:workers", () => ({ env: {} }));
const CHAVE = "3f2e1d0c-9b8a-4765-8432-10fedcba9876";
const loaderData = { alvo: "5a6b7c8d-9e0f-4a1b-8c2d-3e4f5a6b7c8d", turno: null, casa: null, chave: CHAVE, marcados: { turnos: [], completa: true } };
const falha = (erro: string, protocolo: string | null = null) => ({ protocolo, bloqueada: false, erro, chave: CHAVE, bloqueioPendente: protocolo !== null });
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

it.each(LADOS)("%s: a denúncia foi, mas o bloqueio falhou: o foco também vai ao aviso", async (_lado, tela, t) => {
  const { focados, responder } = await montar(tela);
  await responder(falha("indisponivel", "6F1C2A4E"));
  expect(focados.map((no) => no.textContent)).toEqual([t.resultado.indisponivel]);
});
