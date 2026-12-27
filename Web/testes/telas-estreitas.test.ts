/// <reference types="node" />
import { readdirSync, readFileSync } from "node:fs";
import { describe, expect, it } from "vitest";

import { textos } from "~/textos/pt-BR";

// Tela estreita e letra grande: defeitos vistos no navegador (lista de telas de 24/12) que nenhum teste de tela pega.
const app = readFileSync(new URL("../app/app.css", import.meta.url), "utf8");
const rotas = new URL("../app/rotas/", import.meta.url);
const telas = (readdirSync(rotas, { recursive: true }) as string[])
  .filter((nome) => nome.endsWith(".tsx"))
  .map((nome) => ({ nome, codigo: readFileSync(new URL(nome, rotas), "utf8") }));

describe("telas estreitas", () => {
  it("T06: a lista de escolha corta com reticências e gasta menos margem à direita", () => {
    const regra = app.match(/^select\s*\{([^}]*)\}/m)?.[1] ?? "";
    expect(regra).toContain("text-overflow: ellipsis");
    expect(regra).toContain("padding-inline-end: 0.5rem");
  });

  it("T11: o e-mail só parte quando não cabe na linha", () => {
    expect(telas.filter((tela) => tela.codigo.includes("break-all")).map((tela) => tela.nome)).toEqual([]);
  });

  it("T12: com a tela folgada para a letra, o título desce a palavra inteira, sem hífen", () => {
    expect(app).toMatch(/@media \(min-width: 19em\) \{\s*html h1\.font-titulo \{\s*hyphens: manual;/);
  });

  it("T15: as opções de \"Como preencher\" têm margem em cima e embaixo", () => {
    const opcoes = telas.flatMap((tela) => [...tela.codigo.matchAll(/<label[^>]*className="([^"]*)">\s*<input type="radio" name=(?:"modo"|\{nome\("modo"\)\})/g)]);
    expect(opcoes).toHaveLength(2);
    for (const [, classe] of opcoes) expect(classe).toContain("py-2");
  });

  it("T18: o botão da ajuda não parte \"e-mail\" no hífen", () => {
    expect(textos.suporte.registrar).toContain("e\u2011mail");
    expect(textos.suporte.registrar).not.toContain("e-mail");
  });

  it("T20: onde a função abre o título ou o cartão, ela começa em maiúscula", () => {
    const inicio = /<(h1|h2|p|span|Link)\b([^<>]*)>\s*\{(?:[a-z]+\.funcao\}|turno \? turno\.funcao)/g;
    const achados = telas.flatMap((tela) => [...tela.codigo.matchAll(inicio)].map((m) => ({ onde: `${tela.nome}: <${m[1]}>`, classe: m[2] })));
    expect(achados.length).toBeGreaterThanOrEqual(13);
    expect(achados.filter((a) => !a.classe?.includes("first-letter:uppercase")).map((a) => a.onde)).toEqual([]);
  });
});
