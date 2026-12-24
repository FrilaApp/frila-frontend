import { type ComponentType, createElement } from "react";
import { renderToStaticMarkup } from "react-dom/server";
import { createRoutesStub } from "react-router";
import { expect, it, vi } from "vitest";

import Cadastro from "../app/rotas/cadastro";
import { textos } from "../app/textos/pt-BR";
import { VERSAO_DOS_TERMOS } from "../app/versao";

vi.mock("../app/servidor/deste-ambiente", () => ({ apiDoUsuario: () => null }));

it("cadastro oferece nome, nascimento e aceite sem pedir telefone", () => {
  const Rota = () => createElement(Cadastro as ComponentType<Record<string, unknown>>, {
    loaderData: { email: "pessoa@example.com", indisponivel: false, termosVersao: VERSAO_DOS_TERMOS },
  });
  const Stub = createRoutesStub([{ path: "/cadastro", Component: Rota }]);
  const tela = renderToStaticMarkup(createElement(Stub, { initialEntries: ["/cadastro"] }));
  expect(tela).not.toMatch(/telefone|type="tel"|Celular|WhatsApp/);
  for (const campo of ["perfil", "nome", "nascimento", "aceite", "termos_versao"]) {
    expect(tela).toContain(`name="${campo}"`);
  }
  expect(tela).toContain(`>${textos.cadastro.criar}</button>`);
  expect(tela).not.toContain('disabled=""');
});

it("cadastro oferece excluir a conta a quem não vai terminar", () => {
  const Rota = () => createElement(Cadastro as ComponentType<Record<string, unknown>>, {
    loaderData: { email: "pessoa@example.com", indisponivel: false, termosVersao: VERSAO_DOS_TERMOS },
  });
  const Stub = createRoutesStub([{ path: "/cadastro", Component: Rota }]);
  const tela = renderToStaticMarkup(createElement(Stub, { initialEntries: ["/cadastro"] }));
  expect(tela).toContain('href="/conta#excluir"');
  expect(tela).toContain(textos.cadastro.excluirConta);
});
