/** O cadastro da casa não se conserta em tela nenhuma: a recusa leva ao suporte. Dados sintéticos. */
import { createElement, type ComponentType } from "react";
import { renderToStaticMarkup } from "react-dom/server";
import { createRoutesStub } from "react-router";
import { describe, expect, it, vi } from "vitest";

import PublicarEscala from "../app/rotas/contratante/publicar-escala";
import PublicarVaga from "../app/rotas/contratante/publicar-vaga";
import { ITEM_VAZIO } from "../app/servidor/contratante/escala";
import { textos } from "../app/textos/pt-BR";

vi.mock("cloudflare:workers", () => ({ env: {} }));

const casa = { id: "11111111-1111-4111-8111-111111111111", nome: "Bar Sintético", endereco: "Rua Sintética, 1", regiao: "Plano Piloto" };
const loaderData = { casa, grupos: [], funcoesIndisponiveis: false, chave: "chave" };

function tela(Tela: unknown, actionData: unknown): string {
  const Stub = createRoutesStub([{ path: "/", Component: () => createElement(Tela as ComponentType<Record<string, unknown>>, { loaderData, actionData }) }]);
  return renderToStaticMarkup(createElement(Stub, { initialEntries: ["/"] }));
}

const t = textos.contratante;
const paraOSuporte = 'href="mailto:suporte@frilabr.com"';

describe("endereço da casa recusado: o texto leva ao suporte, sem mandar para o app", () => {
  it.each([t.publicar.erros.cadastroDaCasa, t.acoes.erros.cadastro_da_casa])("%s", (texto) => {
    // A mesma recusa vem por endereço, região ou ponto: a frase não afirma que o endereço falta.
    expect(texto).not.toMatch(/sem o endereço|falta/);
    expect(texto).toMatch(/suporte/);
    expect(texto).not.toMatch(/no app/);
  });

  it.each([
    ["publicar vaga", PublicarVaga, { erros: { geral: t.publicar.erros.cadastroDaCasa }, valores: { ...ITEM_VAZIO, inclui_refeicao: false, inclui_transporte: false, exige_material_proprio: false }, chave: "chave" }],
    ["publicar escala", PublicarEscala, { erros: { geral: t.publicar.erros.cadastroDaCasa, evento: {}, itens: [] }, valores: { nome: "", data: "", itens: [ITEM_VAZIO] }, chave: "chave", versao: "v1" }],
  ] as const)("%s: a recusa traz o e-mail do suporte", (_nome, Tela, resposta) => {
    expect(tela(Tela, resposta)).toContain(paraOSuporte);
    expect(tela(Tela, { ...resposta, erros: { ...resposta.erros, geral: t.publicar.erros.indisponivel } })).not.toContain(paraOSuporte);
  });
});
