import { readFileSync } from "node:fs";
import { resolve } from "node:path";
import { describe, expect, it } from "vitest";

const css = readFileSync(resolve(import.meta.dirname, "../app/app.css"), "utf8");

describe("login social com fonte grande e tela estreita", () => {
  it("limita o grid de botões sociais para não expandir além da coluna", () => {
    expect(css).toMatch(/\.botoes-login-social\s*\{[^}]*grid-template-columns:\s*minmax\(0,\s*1fr\)/);
  });

  it("impede que o botão Apple/Google e seu texto ultrapassem a borda", () => {
    expect(css).toMatch(/\.botao-login-apple\s*\{[^}]*min-width:\s*0;[^}]*max-width:\s*100%/);
    expect(css).toMatch(/\.botao-login-apple span\s*\{[^}]*min-width:\s*0;[^}]*overflow-wrap:\s*anywhere/);
    expect(css).toMatch(/\.botao-login-google\s*\{[^}]*min-width:\s*0;[^}]*max-width:\s*100%;[^}]*overflow-wrap:\s*anywhere/);
    expect(css).toMatch(/\.logo-login-apple\s*\{[^}]*height:\s*min\(calc\(1lh \+ 24px\),\s*56px\)/);
  });
});
