import { describe, expect, it } from "vitest";

import { contratanteBusca } from "~/textos/contratante-busca";
import { contratanteMembros } from "~/textos/contratante-membros";
import { profissionalFoto } from "~/textos/profissional-foto";
import { profissionalPreferencias } from "~/textos/profissional-preferencias";
import { profissionalPorQueRecebo } from "~/textos/profissional-por-que-recebo";
import { profissionalTurno } from "~/textos/profissional-turno";
import { textos } from "~/textos/pt-BR";

function folhas(no: unknown, caminho: string[] = []): Array<[string, unknown]> {
  if (typeof no === "object" && no !== null) {
    return Object.entries(no).flatMap(([chave, valor]) => folhas(valor, [...caminho, chave]));
  }
  return [[caminho.join("."), no]];
}

describe("catálogo de textos", () => {
  it("só tem textos preenchidos", () => {
    // Os módulos fora do catálogo comum entram na varredura do mesmo jeito.
    const todos = { ...textos, fora: { contratanteBusca, contratanteMembros, profissionalFoto, profissionalPreferencias, profissionalPorQueRecebo, profissionalTurno } };
    for (const [chave, valor] of folhas(todos)) {
      expect(typeof valor, chave).toBe("string");
      expect((valor as string).trim().length, chave).toBeGreaterThan(0);
    }
  });
});
