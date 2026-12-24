/** As frases que dizem o que a exclusão apaga, o que fica e quando. São as mesmas do iPhone e do Android. */
import { createElement } from "react";
import { renderToStaticMarkup } from "react-dom/server";
import { createMemoryRouter, RouterProvider } from "react-router";
import { expect, it, vi } from "vitest";

import MinhaConta from "../app/rotas/conta/dados";
import PublicarEscala from "../app/rotas/contratante/publicar-escala";
import PublicarVaga from "../app/rotas/contratante/publicar-vaga";
import { textos } from "../app/textos/pt-BR";

vi.mock("cloudflare:workers", () => ({ env: {} }));

const t = textos.contaDados.excluir;

it("diz o que sai, o que fica e o prazo de cada cópia", () => {
  const tudo = [t.anonimizacao, t.turnos, t.prazo].join(" ");
  expect(tudo).not.toMatch(/backup|até 15 dias|anonimizad/i);
  expect(t.prazo).toContain("armazenamento externo em 14 dias");
  expect(t.anonimizacao).toContain("veja a seção 6 da Política de Privacidade");
  expect(t.turnos).toContain("sem contar como falta");
});

it("o único administrador lê o que fazer, igual no envio direto e na volta da Apple", () => {
  expect(t.erros.administrador_unico).toMatch(/Torne outra pessoa administradora ou retire os outros membros.*suporte@frilabr\.com/);
  expect(t.voltaDaApple.administrador_unico).toBe(t.erros.administrador_unico);
});

it("a tela da conta leva aos Termos, à Política (citada acima) e às Regras da Comunidade", () => {
  const roteador = createMemoryRouter([{ path: "/", element: createElement(MinhaConta as never, { loaderData: { exportar: null } } as never) }]);
  const html = renderToStaticMarkup(createElement(RouterProvider, { router: roteador }));
  roteador.dispose();
  for (const pagina of ["termos", "privacidade", "comunidade"]) expect(html).toContain(`href="https://frilabr.com/${pagina}"`);
});

it.each([
  ["publicar vaga", PublicarVaga],
  ["publicar escala", PublicarEscala],
])("%s: o campo de observações avisa o que não escrever, ligado ao campo", (_tela, Tela) => {
  const loaderData = { estado: "ok", casa: { id: "c", nome: "Bar" }, casas: [], outrasCasas: [], grupos: [], endereco: "Rua 1", chave: "k", itens: 1 };
  const roteador = createMemoryRouter([{ path: "/", element: createElement(Tela as never, { loaderData } as never) }]);
  const html = renderToStaticMarkup(createElement(RouterProvider, { router: roteador }));
  roteador.dispose();
  const id = new RegExp(`<span id="([^"]+)"[^>]*>${textos.contratante.publicar.ajudaDasObservacoes}`).exec(html)?.[1];
  expect(id).toBeTruthy();
  expect(html).toMatch(new RegExp(`<textarea name="[^"]*observacoes"[^>]*aria-describedby="${id}"`));
});
