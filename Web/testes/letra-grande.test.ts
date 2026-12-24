/**
 * Letra 200% e tela de 320 px (T01 a T05): os 6 números do código cabem, e o texto não sai do botão nem da tela.
 * O teste roda em Node, sem navegador: confere a conta do tamanho e as regras. A medida na tela está no PR.
 */
import { readFileSync } from "node:fs";
import { createElement, type ComponentType } from "react";
import { renderToStaticMarkup } from "react-dom/server";
import { createMemoryRouter, RouterProvider } from "react-router";
import { describe, expect, it, vi } from "vitest";

import TurnoDaCasa from "../app/rotas/contratante/turno/detalhe";
import DetalheDoTurno from "../app/rotas/profissional/turno";

vi.mock("cloudflare:workers", () => ({ env: {} }));

function html(tela: unknown, props: unknown) {
  const roteador = createMemoryRouter([{ path: "/", element: createElement(tela as ComponentType<never>, props as never) }]);
  const pronto = renderToStaticMarkup(createElement(RouterProvider, { router: roteador }));
  roteador.dispose();
  return pronto;
}

/** O tamanho da letra em px, da classe `text-[min(<rem>,calc((100vw-<margens>px)/<letras>))]`. */
function tamanhoDaLetra(trecho: string, larguraDaTela: number, raiz: number) {
  const [, rem, margens, letras] = /text-\[min\(([\d.]+)rem,calc\(\(100vw-(\d+)px\)\/([\d.]+)\)\)\]/.exec(trecho) ?? [];
  if (!rem || !margens || !letras) throw new Error("a letra do código não se ajusta à largura da tela");
  return { px: Math.min(Number(rem) * raiz, (larguraDaTela - Number(margens)) / Number(letras)), sobra: larguraDaTela - Number(margens) };
}

// Em "letras" (1em): um número da fonte tem no máximo 0,65; o resto é o espaço entre eles.
const NUMERO = 0.65;
const turno = { atraso: { pode: false }, id: "t", podeVerCodigo: true, precisaDoCodigo: true, ponto: null, respostaDada: null, profissional: "Ana", profissionalId: "p", chegada: "pendente" };

describe("os 6 números do código cabem", () => {
  const naCasa = /<p[^>]*>482913<\/p>/.exec(html(TurnoDaCasa, { loaderData: { estado: "ok", turno, casaId: "c" }, actionData: { codigo: "482913", minutos: 5 } }))?.[0] ?? "";
  const noCampo = /<input[^>]*id="codigo"[^>]*>/.exec(html(DetalheDoTurno, { loaderData: { estado: "ok", turno } }))?.[0] ?? "";

  it.each([
    ["o que a casa mostra", naCasa, 0.3],
    ["o que o profissional digita", noCampo, 0.1],
  ])("%s, em 390 e 320 px, com letra de 100% e 200%", (_nome, trecho, espaco) => {
    for (const tela of [390, 320]) {
      for (const raiz of [16, 32]) {
        const { px, sobra } = tamanhoDaLetra(trecho, tela, raiz);
        // O espaço depois do último número não aparece.
        expect(px * (6 * NUMERO + 5 * espaco), `${tela} px, raiz ${raiz}`).toBeLessThanOrEqual(sobra);
      }
    }
  });

  it("no celular comum, com a letra normal, o tamanho é o de antes", () => {
    expect(tamanhoDaLetra(naCasa, 390, 16).px).toBe(48);
    expect(tamanhoDaLetra(noCampo, 390, 16).px).toBe(24);
  });
});

it("as margens não crescem com a letra, o bloco encolhe e a palavra comprida quebra", () => {
  const ler = (arquivo: string) => readFileSync(new URL(`../app/${arquivo}`, import.meta.url), "utf8");
  expect(ler("root.tsx")).toContain('import "./letra-grande.css"');
  const css = ler("letra-grande.css");
  expect(css).toMatch(/:root\s*\{[^}]*--spacing:\s*min\(0\.25rem, 4px\)/);
  expect(css).toMatch(/fieldset\s*\{[^}]*min-width:\s*0/);
  expect(css).toMatch(/main\s*\{[^}]*overflow-wrap:\s*anywhere/);
  // A tabela fica fora: com `anywhere`, o título "Faltas" se partia em 1280 px, com a letra normal.
  expect(css).toMatch(/main table\s*\{[^}]*overflow-wrap:\s*break-word/);
  expect(css).toMatch(/type="checkbox"\], \[type="radio"\]\)\s*\{[^}]*flex-shrink:\s*0/);
  // Em 390 e 320 px, a hifenização só entra com a letra aumentada.
  const limite = Number(/@media \(max-width: (\d+)em\)\s*\{\s*main\s*\{[^}]*hyphens:\s*auto/.exec(css)?.[1]);
  for (const tela of [390, 320]) {
    expect(tela <= limite * 16, `${tela} px, letra normal`).toBe(false);
    expect(tela <= limite * 32, `${tela} px, letra 200%`).toBe(true);
  }
});
