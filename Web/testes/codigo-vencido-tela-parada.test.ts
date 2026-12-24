/** A tela do turno montada de verdade: a chegada que vence com ela parada, e o campo do código. Dados sintéticos. */
import { act, createElement } from "react";
import { createMemoryRouter, RouterProvider } from "react-router";
import { afterEach, beforeEach, expect, it, vi } from "vitest";

import DetalheDoTurno from "../app/rotas/profissional/turno";
import { textos } from "../app/textos/pt-BR";
import { criarJanela, type No } from "./dom-minimo";

vi.mock("cloudflare:workers", () => ({ env: {} }));
const t = textos.profissional.turno;
const MINUTO = 60_000;
const turno = {
  id: "t", posicaoId: "p", funcao: "garçom", casa: "Bar", casaId: "c", periodo: "hoje", local: "Rua 1", valor: "R$ 1", estado: "confirmada", cancelamento: null, aCaminho: true, presenca: true,
  podeAvisar: false, podeDesistir: false, ponto: null, podeChegar: false, precisaDoCodigo: true, podeChegarDeNovo: true, verificado: false, podeEncerrar: false, encerraDepois: true, saiu: false,
  podeAvaliar: false, respostaDada: null,
};
let desmontar: () => void;

/** Monta a tela com a resposta do último envio e devolve o que está nela agora. O turno acaba daqui a `fimEm` minutos. */
async function montar(actionData?: object, fimEm = 240) {
  const fim = new Date(Date.now() + fimEm * MINUTO).toISOString();
  const { janela, documento, corpo } = criarJanela("https://frilabr.com/app/turnos/t", vi.fn());
  for (const [nome, valor] of Object.entries({ window: janela, document: documento, HTMLIFrameElement: janela.HTMLIFrameElement, IS_REACT_ACT_ENVIRONMENT: true })) vi.stubGlobal(nome, valor);
  const { createRoot } = await import("react-dom/client");
  const tela = (resposta?: object) => createElement(DetalheDoTurno as never, { loaderData: { estado: "ok", turno: { ...turno, fim } }, actionData: resposta } as never);
  let trocar: (resposta?: object) => void = () => {};
  const { useState } = await import("react");
  const Casca = () => {
    const [resposta, setResposta] = useState(actionData);
    trocar = setResposta;
    return tela(resposta);
  };
  const roteador = createMemoryRouter([{ path: "/", element: createElement(Casca) }]);
  const raiz = createRoot(corpo as never);
  await act(async () => raiz.render(createElement(RouterProvider, { router: roteador })));
  desmontar = () => {
    act(() => raiz.unmount());
    roteador.dispose();
  };
  return {
    corpo,
    ofereceDeNovo: () => corpo.textContent.includes(t.chegarDeNovo),
    passar: (ms: number) => act(async () => void (await vi.advanceTimersByTimeAsync(ms))),
    responder: (resposta: object) => act(async () => trocar(resposta)),
  };
}

beforeEach(() => void vi.useFakeTimers());
afterEach(() => {
  desmontar();
  vi.useRealTimers();
  vi.unstubAllGlobals();
});

it("15 minutos depois da chegada o código não sai mais: o botão de registrar de novo volta sozinho", async () => {
  const tela = await montar({ presenca: "chegada" });
  expect(tela.ofereceDeNovo()).toBe(false);
  await tela.passar(15 * MINUTO - 1000);
  expect(tela.ofereceDeNovo()).toBe(false);
  expect(tela.corpo.textContent).toContain(t.presenca.chegada);
  await tela.passar(1000);
  expect(tela.ofereceDeNovo()).toBe(true);
  // Diz por que o botão voltou, e deixa de mandar digitar um código que a casa pode não conseguir gerar.
  expect(tela.corpo.textContent).toContain(t.chegadaVencida);
  expect(tela.corpo.textContent).not.toContain(t.presenca.chegada);
  expect(tela.corpo.textContent).not.toContain(t.ajudaDaNovaChegada);
});

it("se o turno acabou antes dos 15 minutos, o botão não volta: o servidor já não aceita chegada", async () => {
  const tela = await montar({ presenca: "chegada" }, 10);
  await tela.passar(15 * MINUTO);
  expect(tela.ofereceDeNovo()).toBe(false);
  expect(tela.corpo.textContent).not.toContain(t.chegadaVencida);
});

it("registrou de novo: a espera recomeça", async () => {
  const tela = await montar({ presenca: "chegada" });
  await tela.passar(15 * MINUTO);
  await tela.responder({ presenca: "chegada" });
  expect(tela.ofereceDeNovo()).toBe(false);
  await tela.passar(15 * MINUTO);
  expect(tela.ofereceDeNovo()).toBe(true);
});

it("código bloqueado por tentativas: esperar não traz o botão, porque registrar de novo não resolve", async () => {
  const tela = await montar({ presenca: "codigo_bloqueado" });
  await tela.passar(30 * MINUTO);
  expect(tela.ofereceDeNovo()).toBe(false);
});

it.each(["sem_localizacao", "fora_do_raio", "codigo_invalido"] as const)("%s duas vezes seguidas: o aviso é um elemento novo, para o leitor de tela anunciar de novo", async (presenca) => {
  const tela = await montar({ presenca });
  const aviso = () => tela.corpo.querySelector('[id="erro-do-codigo"]') as No;
  const primeiro = aviso();
  expect(primeiro.textContent).toBe(t.presenca[presenca]);
  // A tela atualizou sem resposta nova: nada a anunciar.
  await tela.passar(1000);
  expect(aviso()).toBe(primeiro);
  await tela.responder({ presenca });
  expect(aviso().textContent).toBe(t.presenca[presenca]);
  expect(aviso()).not.toBe(primeiro);
});

it("o campo do código segura o sétimo número", async () => {
  const { corpo } = await montar();
  const campo = corpo.querySelector('[id="codigo"]') as No;
  const chave = Object.keys(campo).find((nome) => nome.startsWith("__reactProps$")) ?? "";
  const { onBeforeInput } = (campo as unknown as Record<string, { onBeforeInput: (evento: unknown) => void }>)[chave] ?? { onBeforeInput: () => {} };
  const digitar = (value: string) => {
    const preventDefault = vi.fn();
    onBeforeInput({ currentTarget: { value, selectionStart: value.length, selectionEnd: value.length }, data: "7", preventDefault });
    return preventDefault.mock.calls.length;
  };
  expect(digitar("482913")).toBe(1);
  expect(digitar("48291")).toBe(0);
});
