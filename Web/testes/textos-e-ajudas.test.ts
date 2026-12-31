/** Decisões de tela do Design de 24/12: T22, T23 e T26. Dados sintéticos. */
import { createElement } from "react";
import { renderToStaticMarkup } from "react-dom/server";
import { createRoutesStub } from "react-router";
import { expect, it, vi } from "vitest";

import PublicarEscala from "../app/rotas/contratante/publicar-escala";
import CriarConta from "../app/rotas/criar-conta";
import Entrar from "../app/rotas/entrar";
import { ITEM_VAZIO } from "../app/servidor/contratante/escala";
import { contratanteEquipe } from "../app/textos/contratante-equipe";
import { contratanteChamadas } from "../app/textos/contratante-chamadas";
import { contratanteEscala } from "../app/textos/contratante-escala";
import { textos } from "../app/textos/pt-BR";

vi.mock("../app/servidor/deste-ambiente", () => ({}));

const abrir = (Tela: unknown, dados: object) =>
  renderToStaticMarkup(createElement(createRoutesStub([{ path: "/", Component: () => createElement(Tela as never, dados as never) }]), { initialEntries: ["/"] }));
const soTexto = (html: string) => html.replace(/<!-- -->/g, "").replace(/<[^>]+>/g, "").replace(/\s+/g, " ");

it("T23: na escala, cada ajuda fica entre o rótulo e o campo, repetida em cada vaga com id próprio", () => {
  const html = abrir(PublicarEscala, {
    loaderData: { estado: "ok", casa: { id: "c", nome: "Bar", endereco: "Rua 1", regiao: "Gama" }, grupos: [], funcoesIndisponiveis: false, chave: "k" },
    actionData: { valores: { nome: "", data: "", itens: [ITEM_VAZIO, ITEM_VAZIO] }, erros: { evento: {}, itens: [] } },
  });
  const { publicar } = textos.contratante;
  const ajudas = { dia: ["horario", publicar.dia, publicar.ajudaDoHorario], valor: ["valor", publicar.valor, publicar.ajudaDoValor], posicoes: ["posicoes", publicar.posicoes, contratanteEscala.posicoesNaEscala] };
  for (const [campo, [nome, rotulo, texto]] of Object.entries(ajudas)) {
    expect(html.split(`>${texto}<`), campo).toHaveLength(3);
    for (const i of [0, 1]) {
      const id = `ajuda-v${i}-${nome}`;
      const [antes = "", depois = ""] = html.split(`id="${id}"`);
      expect(antes.endsWith(`${rotulo}<span `), id).toBe(true);
      // O primeiro campo depois da ajuda é o dela, e aponta para ela.
      expect(/<input[^>]*>/.exec(depois)?.[0], id).toContain(`aria-describedby="${id}"`);
    }
  }
  expect(html).not.toMatch(/id="ajuda-(horario|valor|posicoes)"/);
});

it("T26: a frase dos termos aparece uma vez, com os links dentro dela", () => {
  const telas = [
    [abrir(Entrar, { loaderData: {} }), "Ao entrar, você concorda com os Termos de Uso e a Política de Privacidade do Frila."],
    [abrir(CriarConta, { loaderData: null }), "Ao criar sua conta, você concorda com os Termos de Uso e a Política de Privacidade do Frila."],
  ] as const;
  for (const [html, frase] of telas) {
    const rodape = /<footer.*?<\/footer>/s.exec(html)?.[0] ?? "";
    expect(soTexto(rodape)).toBe(frase);
    expect(rodape.match(/<a /g)).toHaveLength(2);
  }
});

it("T22: o texto diz que é o efeito do botão, e não um fato", () => {
  const [equipe, chamadas] = [contratanteEquipe, contratanteChamadas];
  expect(equipe.efeitoRemocao).toMatch(/^Se você remover, \{nome\}/);
  expect(chamadas.efeitoDoCancelar).toMatch(/^Se você cancelar, /);
  expect(chamadas.efeitoDoPublicar).toMatch(/^Se você publicar, /);
});
