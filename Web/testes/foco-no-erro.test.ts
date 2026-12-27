import { act, createElement } from "react";
import { afterEach, describe, expect, it, vi } from "vitest";

import { ErroGeral } from "../app/componentes/erro-de-formulario";
import { focarNoPrimeiroErro } from "../app/componentes/foco-no-erro";
import { criarJanela, No } from "./dom-minimo";

/** Um elemento de mentira, com a posição dele na tela. */
function elemento(topo: number, base: number, invalido = false) {
  return {
    focus: vi.fn(),
    scrollIntoView: vi.fn(),
    setAttribute: vi.fn(),
    getAttribute: (nome: string) => (nome === "aria-invalid" && invalido ? "true" : null),
    getBoundingClientRect: () => ({ top: topo, bottom: base }) as DOMRect,
  };
}

const formulario = (campo: ReturnType<typeof elemento>, caixa: ReturnType<typeof elemento> | null) => ({
  querySelector: (seletor: string) => (seletor === '[id="erro-geral"]' ? caixa : campo),
});

describe("foco no erro, com a caixa do erro geral", () => {
  afterEach(() => vi.unstubAllGlobals());

  it("caixa e campo cabem juntos: o foco vai ao campo, e a tela mostra a caixa inteira", () => {
    vi.stubGlobal("innerHeight", 844);
    const [caixa, campo] = [elemento(150, 420), elemento(560, 610, true)];
    expect(focarNoPrimeiroErro(formulario(campo, caixa))).toBe(true);
    expect(campo.focus).toHaveBeenCalledWith({ preventScroll: true });
    expect(caixa.scrollIntoView).toHaveBeenCalledWith({ block: "start" });
    expect(campo.scrollIntoView).not.toHaveBeenCalled();
  });

  it("campo longe da caixa: o campo vai ao meio da tela, como antes", () => {
    vi.stubGlobal("innerHeight", 844);
    const [caixa, campo] = [elemento(150, 250), elemento(1800, 1850, true)];
    focarNoPrimeiroErro(formulario(campo, caixa));
    expect(campo.scrollIntoView).toHaveBeenCalledWith({ block: "center" });
    expect(caixa.scrollIntoView).not.toHaveBeenCalled();
  });
});

describe("caixa que leva o foco sozinha (telas sem lógica de foco)", () => {
  afterEach(() => {
    vi.unstubAllGlobals();
    vi.restoreAllMocks();
  });

  it("vai ao meio da tela a cada resposta nova; redesenhar com a mesma não mexe, e sem `focar` também não", async () => {
    const { janela, documento, corpo } = criarJanela("https://frilabr.com/app/tela", () => {});
    vi.stubGlobal("window", janela);
    vi.stubGlobal("document", documento);
    vi.stubGlobal("IS_REACT_ACT_ENVIRONMENT", true);
    const focados = vi.spyOn(No.prototype, "focus").mockImplementation(() => {});
    const rolou = vi.fn();
    Object.assign(No.prototype, { scrollIntoView: rolou });
    const { createRoot } = await import("react-dom/client");
    const raiz = createRoot(corpo as unknown as Element);
    const desenhar = (focar: unknown) => act(async () => raiz.render(createElement(ErroGeral, { focar }, "Não deu agora.")));

    const primeira = { falha: "indisponivel" };
    await desenhar(primeira);
    await desenhar(primeira);
    expect(focados).toHaveBeenCalledTimes(1);
    expect(rolou).toHaveBeenCalledWith({ block: "center" });
    await desenhar({ falha: "indisponivel" });
    expect(focados).toHaveBeenCalledTimes(2);
    await act(async () => raiz.render(createElement(ErroGeral, {}, "Não deu agora.")));
    expect(focados).toHaveBeenCalledTimes(2);
    await act(async () => raiz.unmount());
  });
});
