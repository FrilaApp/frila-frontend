import { describe, expect, it } from "vitest";

import { textos } from "~/textos/pt-BR";
import { catalogoInteiro, folhas, modulosDeTexto } from "./catalogo-inteiro";

describe("catálogo de textos", () => {
  it("só tem textos preenchidos", () => {
    const todos = catalogoInteiro();
    // A varredura alcança o catálogo comum e o que fica fora dele.
    expect(Object.keys(modulosDeTexto).length).toBeGreaterThan(30);
    expect(todos.length).toBeGreaterThan(folhas(textos).length);
    for (const [chave, valor] of todos) {
      expect(typeof valor, chave).toBe("string");
      expect((valor as string).trim().length, chave).toBeGreaterThan(0);
    }
  });
});
