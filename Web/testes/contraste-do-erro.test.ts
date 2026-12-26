/// <reference types="node" />
import { readFileSync } from "node:fs";
import { describe, expect, it } from "vitest";

// WCAG 1.4.3 (texto, 4,5:1) e 1.4.11 (borda e ícone, 3:1) para as cores do erro de formulário, nos dois temas.
const ler = (caminho: string) => readFileSync(new URL(caminho, import.meta.url), "utf8");
const marca = ler("../app/marca/tokens.css");
const app = ler("../app/app.css");

/** As cores em hexadecimal do primeiro bloco do seletor (a marca repete em oklch depois, com os mesmos valores). */
function cores(css: string, seletor: RegExp): Record<string, string> {
  const bloco = css.match(new RegExp(`${seletor.source}\\s*\\{([^}]*)\\}`))?.[1] ?? "";
  return Object.fromEntries([...bloco.matchAll(/(--cor-[a-z-]+):\s*(#[0-9a-fA-F]{6})/g)].map(([, nome, valor]) => [nome, valor]));
}

const claro = { ...cores(marca, /:root/), ...cores(app, /:root/) };
const escuro = { ...claro, ...cores(app, /html\[data-aparencia="escuro"\]/) };

const canal = (hex: string, inicio: number) => {
  const c = parseInt(hex.slice(inicio, inicio + 2), 16) / 255;
  return c <= 0.03928 ? c / 12.92 : ((c + 0.055) / 1.055) ** 2.4;
};
const luminancia = (hex: string) => 0.2126 * canal(hex, 1) + 0.7152 * canal(hex, 3) + 0.0722 * canal(hex, 5);
const razao = (a: string, b: string) => (Math.max(luminancia(a), luminancia(b)) + 0.05) / (Math.min(luminancia(a), luminancia(b)) + 0.05);

describe.each([
  ["claro", claro],
  ["escuro", escuro],
])("contraste do erro de formulário, tema %s", (_tema, c) => {
  it.each([
    ["texto do campo sobre o fundo", "--cor-erro", "--cor-fundo", 4.5],
    ["texto do campo sobre o cartão", "--cor-erro", "--cor-superficie", 4.5],
    ["texto da caixa sobre o fundo da caixa", "--cor-tinta", "--cor-erro-fundo", 4.5],
    ["ícone e borda da caixa sobre o fundo dela", "--cor-erro", "--cor-erro-fundo", 3],
    ["borda da caixa sobre o fundo da página", "--cor-erro", "--cor-fundo", 3],
    ["borda do campo sobre o campo", "--cor-erro", "--cor-superficie", 3],
  ])("%s", (_caso, frente, atras, minimo) => {
    const [cor, fundo] = [c[frente] ?? "", c[atras] ?? ""];
    expect(cor, frente).not.toBe("");
    expect(fundo, atras).not.toBe("");
    expect(razao(cor, fundo)).toBeGreaterThanOrEqual(minimo);
  });
});
