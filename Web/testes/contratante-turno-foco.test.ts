/** O turno da casa montado de verdade: a resposta ao cancelar sai no topo, longe do botão, e a tela leva a pessoa até ela. Dados sintéticos. */
import { act, createElement, useState } from "react";
import { createMemoryRouter, RouterProvider } from "react-router";
import { afterEach, expect, it, vi } from "vitest";

import TurnoDaCasa from "../app/rotas/contratante/turno/detalhe";
import { contratanteTurno } from "../app/textos/contratante-turno";
import { criarJanela, No } from "./dom-minimo";

vi.mock("cloudflare:workers", () => ({ env: {} }));
const t = contratanteTurno;
const turno = {
  id: "t", posicaoId: "p", funcao: "garçom", vagaDireta: false, profissional: "Ana", periodo: "hoje", valor: "R$ 1", estado: "confirmada", chegada: "sem_checkin", podeVerCodigo: false, podeConfirmar: false,
  atraso: { pode: false, reabre: false }, buscaEncerrada: false, podeCancelar: true, podeAvaliar: false, respostaDada: null, profissionalId: "a", podeIncluirNaEquipe: false,
};
let desmontar = () => {};
afterEach(() => {
  desmontar();
  vi.restoreAllMocks();
  vi.unstubAllGlobals();
});

/** Monta a tela sem resposta e devolve como responder, o que recebeu o foco e o que veio à vista, na ordem. */
async function montar() {
  const focados: No[] = [];
  const trazidos: No[] = [];
  vi.spyOn(No.prototype, "focus").mockImplementation(function (this: No) {
    focados.push(this);
  });
  vi.spyOn(No.prototype, "scrollIntoView").mockImplementation(function (this: No) {
    trazidos.push(this);
  });
  const { janela, documento, corpo } = criarJanela("https://frilabr.com/app/casa/turnos/t", vi.fn());
  for (const [nome, valor] of Object.entries({ window: janela, document: documento, HTMLIFrameElement: janela.HTMLIFrameElement, IS_REACT_ACT_ENVIRONMENT: true })) vi.stubGlobal(nome, valor);
  const { createRoot } = await import("react-dom/client");
  let trocar: (resposta: object) => void = () => {};
  const Casca = () => {
    const [actionData, setResposta] = useState<object>();
    trocar = setResposta;
    return createElement(TurnoDaCasa as never, { loaderData: { estado: "ok", casaId: "c", turno }, actionData } as never);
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

it.each(["presenca_confirmada", "motivo_curto", "cancelado"] as const)("cancelar, %s: a tela traz a resposta à vista, com o foco nela, a cada envio", async (cancelamento) => {
  const { focados, trazidos, responder } = await montar();
  expect(focados).toEqual([]);
  await responder({ cancelamento });
  await responder({ cancelamento });
  expect(focados.map((no) => no.textContent)).toEqual([t.cancelar.resultado[cancelamento], t.cancelar.resultado[cancelamento]]);
  // Sem o `tabindex`, um parágrafo não recebe foco.
  expect(focados[0]?.getAttribute("tabindex")).toBe("-1");
  expect(trazidos).toEqual(focados);
});

it("resposta de outro botão não leva a pessoa ao aviso do cancelamento", async () => {
  const { focados, responder } = await montar();
  await responder({ resultado: "confirmada" });
  expect(focados).toEqual([]);
});
