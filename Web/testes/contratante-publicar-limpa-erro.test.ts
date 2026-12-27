import { act, createElement, useState } from "react";
import { createMemoryRouter, RouterProvider } from "react-router";
import { afterEach, expect, it, vi } from "vitest";

import PublicarVaga from "../app/rotas/contratante/publicar-vaga";
import { textos } from "../app/textos/pt-BR";
import { criarJanela, No } from "./dom-minimo";

vi.mock("cloudflare:workers", () => ({ env: {} }));

const t = textos.contratante.publicar;
const loaderData = {
  casa: { id: "c1", nome: "Bar", endereco: "Rua 1", regiao: "Asa Norte" },
  grupos: [{ categoria: "Salão", funcoes: [{ id: "f1", nome: "Garçom" }] }],
  funcoesIndisponiveis: false,
  chave: "chave-1",
  paraComparar: null,
};

let desmontar = () => {};
afterEach(() => {
  desmontar();
  vi.restoreAllMocks();
  vi.unstubAllGlobals();
});

async function montar(acaoInicial?: object) {
  const { janela, documento, corpo } = criarJanela("https://frilabr.com/app/publicar", vi.fn());
  // Sem `oninput`, o React acha que o navegador não tem o evento `input`.
  Object.assign(documento, { oninput: null });
  for (const [nome, valor] of Object.entries({
    window: janela,
    document: documento,
    HTMLIFrameElement: janela.HTMLIFrameElement,
    IS_REACT_ACT_ENVIRONMENT: true,
  })) {
    vi.stubGlobal(nome, valor);
  }
  const { createRoot } = await import("react-dom/client");
  let trocar: (resposta: object | undefined) => void = () => {};
  const Casca = () => {
    const [actionData, setResposta] = useState<object | undefined>(acaoInicial);
    trocar = setResposta;
    return createElement(PublicarVaga as never, { loaderData, actionData } as never);
  };
  const roteador = createMemoryRouter([{ path: "/", element: createElement(Casca) }]);
  const raiz = createRoot(corpo as never);
  await act(async () => raiz.render(createElement(RouterProvider, { router: roteador })));
  desmontar = () => {
    act(() => raiz.unmount());
    roteador.dispose();
  };
  return { corpo, responder: (resposta: object | undefined) => act(async () => trocar(resposta)) };
}

function encontrarInput(raiz: No, name: string): No {
  const encontrado = raiz.todos("INPUT").find((el) => el.getAttribute("name") === name || (el as unknown as { name?: string }).name === name);
  if (!encontrado) throw new Error(`input name="${name}" não encontrado`);
  return encontrado;
}

it("corrigir o campo com erro limpa o aviso antigo sem esperar novo envio, e novo erro do servidor volta a aparecer", async () => {
  const valores = {
    funcao_id: "f1",
    dia: "2020-01-01",
    inicio: "18:00",
    fim: "23:00",
    valor: "0",
    posicoes: "1",
    modo: "urgencia",
    responsavel_local: "Ana",
    traje: "",
    observacoes: "",
    inclui_refeicao: false,
    inclui_transporte: false,
    exige_material_proprio: false,
  };
  const erroGeral = "Não deu para publicar agora.";
  const { corpo, responder } = await montar({
    erros: { dia: t.erros.horarioInvalido, valor: t.erros.valor, geral: erroGeral },
    valores,
    chave: "chave-1",
  });

  expect(corpo.textContent).toContain(t.erros.horarioInvalido);
  expect(corpo.textContent).toContain(t.erros.valor);
  expect(corpo.textContent).toContain(erroGeral);

  const campoDia = encontrarInput(corpo, "dia");
  await act(async () => {
    for (const tipo of ["input", "change"]) {
      const evento = new Event(tipo, { bubbles: true });
      Object.defineProperty(evento, "target", { value: Object.assign(campoDia, { value: "2027-01-10", name: "dia" }) });
      corpo.dispatchEvent(evento);
    }
  });

  expect(corpo.textContent).not.toContain(t.erros.horarioInvalido);
  expect(corpo.textContent).not.toContain(erroGeral);
  expect(corpo.textContent).toContain(t.erros.valor);

  // Novo envio com resposta de erro volta a mostrar o aviso devolvido pelo servidor.
  await responder({
    erros: { dia: t.erros.horarioInvalido },
    valores: { ...valores, dia: "2020-01-02" },
    chave: "chave-1",
  });
  expect(corpo.textContent).toContain(t.erros.horarioInvalido);
});
