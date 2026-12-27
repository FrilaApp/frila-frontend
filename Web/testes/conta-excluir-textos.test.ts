/** As frases que dizem o que a exclusão apaga, o que fica e quando. São as mesmas do iPhone e do Android. */
import { createElement } from "react";
import { renderToStaticMarkup } from "react-dom/server";
import { createMemoryRouter, RouterProvider } from "react-router";
import { expect, it, vi } from "vitest";

import MinhaConta from "../app/rotas/conta/dados";
import PublicarEscala from "../app/rotas/contratante/publicar-escala";
import PublicarVaga from "../app/rotas/contratante/publicar-vaga";
import { contaDados } from "../app/textos/conta-dados";
import { textos } from "../app/textos/pt-BR";

vi.mock("cloudflare:workers", () => ({ env: {} }));

const t = contaDados.excluir;

it("diz o que sai, o que fica e o prazo de cada cópia", () => {
  const tudo = [t.anonimizacao, t.turnos, t.prazo].join(" ");
  expect(tudo).not.toMatch(/backup|até 15 dias|anonimizad/i);
  expect(t.prazo).toContain("armazenamento externo em 14 dias");
  expect(t.anonimizacao).toContain("veja a seção 6 da Política de Privacidade");
  expect(t.turnos).toContain("sem contar como falta");
});

function minhaConta() {
  const loaderData = { exportar: null, voltaDaApple: null, comApple: false, sessaoMudou: false, tela: "x" };
  const roteador = createMemoryRouter([{ path: "/", element: createElement(MinhaConta as never, { loaderData } as never) }]);
  const html = renderToStaticMarkup(createElement(RouterProvider, { router: roteador }));
  roteador.dispose();
  return html;
}
const EM_OUTRA_ABA = /<a [^>]*target="_blank"[^>]*>/g;
/** Os links da página: rótulo e destino. */
const links = (html: string) => [...html.matchAll(/<a [^>]*href="([^"]+)"[^>]*>([^<]*)<\/a>/g)].map(([, destino, rotulo]) => `${rotulo} -> ${destino}`);

it("dentro da conta há caminho para o suporte, os Termos e a Política", () => {
  const html = minhaConta();
  const secao = html.slice(html.indexOf('id="titulo-ajuda"'), html.indexOf('id="excluir"'));
  expect(links(secao)).toEqual(["Suporte -> https://frilabr.com/suporte", "Termos de Uso -> https://frilabr.com/termos", "Política de Privacidade -> https://frilabr.com/privacidade"]);
});

/** Texto fechado: não muda sozinho. Escrito aqui por inteiro, para o teste não comparar a tela com ela mesma. */
const O_QUE_SAI_E_O_QUE_FICA =
  'Seu acesso e seu e-mail são apagados na hora, e seu nome vira "Conta encerrada". Depois de 15 dias, na rotina diária seguinte, saem a foto e o resto do perfil. Turnos, avaliações, dados do estabelecimento e alguns registros ficam: veja a seção 6 da Política de Privacidade.';

it("a frase que manda ver a Política leva até ela, sem mudar uma letra do texto", () => {
  const item = /<li>((?:(?!<\/li>).)*Política de Privacidade.*?)<\/li>/.exec(minhaConta())?.[1] ?? "";
  expect(links(item)).toEqual(["Política de Privacidade -> https://frilabr.com/privacidade"]);
  expect(item.replace(/<[^>]+>/g, "").replaceAll("&quot;", '"')).toBe(O_QUE_SAI_E_O_QUE_FICA);
});

it("todo link que abre em outra aba diz isso no nome acessível, começando pelo que está escrito", () => {
  const html = minhaConta();
  const foraDaAba = html.match(EM_OUTRA_ABA) ?? [];
  expect(foraDaAba.map((link) => /aria-label="([^"]*)"/.exec(link)?.[1])).toEqual([
    "Suporte (abre em outra aba)",
    "Termos de Uso (abre em outra aba)",
    "Política de Privacidade (abre em outra aba)",
    "Política de Privacidade (abre em outra aba)",
  ]);
});

it("o único administrador lê o que fazer, igual no envio direto e na volta da Apple", () => {
  expect(t.erros.administrador_unico).toMatch(/Torne outra pessoa administradora ou retire os outros membros.*suporte@frilabr\.com/);
  expect(t.voltaDaApple.administrador_unico).toBe(t.erros.administrador_unico);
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
