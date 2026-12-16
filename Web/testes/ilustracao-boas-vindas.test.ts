import { readFileSync } from "node:fs";
import { resolve } from "node:path";
import { describe, expect, it } from "vitest";

const raizWeb = resolve(__dirname, "..");

describe("IlustracaoDeBoasVindas (doodles #1339)", () => {
  it("aplica a classe .ilustracao-boas-vindas e esconde no tema escuro e tela pequena/fonte grande", () => {
    const componente = readFileSync(
      resolve(raizWeb, "app/componentes/ilustracao-de-boas-vindas.tsx"),
      "utf8",
    );
    const css = readFileSync(resolve(raizWeb, "app/app.css"), "utf8");

    expect(componente).toContain("ilustracao-boas-vindas");
    expect(css).toContain('html[data-aparencia="escuro"] .ilustracao-boas-vindas');
    expect(css).toContain("max-height: 639px");
    expect(css).toContain("max-height: 40rem");
  });

  it("não aparece na tela do código OTP", () => {
    const telaCodigo = readFileSync(
      resolve(raizWeb, "app/rotas/passo-codigo-otp.tsx"),
      "utf8",
    );
    expect(telaCodigo).not.toContain("IlustracaoDeBoasVindas");
    expect(telaCodigo).not.toContain("turma_");
  });
});
