/** A borda de erro diz "este campo": falha do servidor, limite ou login social não marcam o que a pessoa digitou. */
import { createElement, type ComponentType } from "react";
import { renderToStaticMarkup } from "react-dom/server";
import { createMemoryRouter, RouterProvider } from "react-router";
import { describe, expect, it } from "vitest";

import { ehErroDoCampo } from "../app/componentes/erro-de-formulario";
import { PassoCodigoOtp } from "../app/rotas/passo-codigo-otp";
import { textos } from "../app/textos/pt-BR";

const DO_CAMPO = ["email_invalido", "documento_invalido", "credenciais_invalidas", "senha_invalida", "codigo_incompleto", "codigo_invalido", "senha_curta", "senhas_diferentes", "senha_fraca", "senha_igual", "igual_e_pendente"];
const todos = new Set(
  [textos.entrar, textos.criarConta, textos.recuperarSenha, textos.definirSenha].flatMap((tela) => Object.keys(tela.erros)).concat("documento_invalido"),
);

describe("que erro de entrada é de um campo", () => {
  it.each([...todos])("%s", (codigo) => {
    expect(ehErroDoCampo(codigo)).toBe(DO_CAMPO.includes(codigo));
  });
  it("sem erro, nada", () => {
    expect(ehErroDoCampo(undefined)).toBe(false);
    expect(ehErroDoCampo(null)).toBe(false);
  });
});

describe("passo do código: o campo só fica marcado quando o erro é do código", () => {
  it.each([
    ["codigo_invalido", true],
    ["indisponivel", false],
    ["limite", false],
  ])("%s", (codigo, marcado) => {
    const passo = createElement(PassoCodigoOtp as unknown as ComponentType<Record<string, unknown>>, {
      titulo: "Código", descricao: "x", email: "pessoa@example.com", rotuloDoCodigo: "Código", textoConfirmar: "Confirmar", textoConferindo: "…", textoReenviar: "Reenviar",
      intencaoConfirmar: "confirmar", intencaoReenviar: "reenviar", enviando: false, erro: "Recusado.", campoErrado: ehErroDoCampo(codigo), acaoVoltar: null,
    });
    const roteador = createMemoryRouter([{ path: "/", element: passo }]);
    const campo = /<input[^>]*name="codigo"[^>]*>/.exec(renderToStaticMarkup(createElement(RouterProvider, { router: roteador })))?.[0] ?? "";
    roteador.dispose();
    expect(campo).not.toBe("");
    expect(campo.includes('aria-invalid="true"')).toBe(marcado);
  });
});
