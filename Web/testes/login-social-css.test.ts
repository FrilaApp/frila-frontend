import { readFileSync } from "node:fs";
import { resolve } from "node:path";
import { describe, expect, it } from "vitest";

const css = readFileSync(resolve(import.meta.dirname, "../app/app.css"), "utf8");

describe("login social com fonte grande e tela estreita", () => {
  it("limita o grid de botões sociais para não expandir além da coluna", () => {
    expect(css).toMatch(/\.botoes-login-social\s*\{[^}]*container-type:\s*inline-size;[^}]*grid-template-columns:\s*minmax\(0,\s*1fr\)/);
  });

  it("não usa overflow-wrap: anywhere e encolhe o logo/respiro quando o contêiner é estreito", () => {
    expect(css).not.toMatch(/overflow-wrap:\s*anywhere/);
    expect(css).toMatch(/\.botao-login-apple\s*\{[^}]*min-width:\s*0;[^}]*max-width:\s*100%/);
    expect(css).toMatch(/\.botao-login-google\s*\{[^}]*min-width:\s*0;[^}]*max-width:\s*100%/);
    expect(css).toMatch(/@container\s*\(max-width:\s*250px\)/);
  });
});
