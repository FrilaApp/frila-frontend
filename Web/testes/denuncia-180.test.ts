/** Na denúncia, dos dois lados, o 190 e o 180 ficam sempre à vista antes do envio. Frases exatas, inteiras: não mudam sozinhas. */
import { createElement } from "react";
import { renderToStaticMarkup } from "react-dom/server";
import { createRoutesStub } from "react-router";
import { expect, it, vi } from "vitest";

import DenunciarOProfissional from "../app/rotas/contratante/moderacao/denunciar";
import DenunciarACasa from "../app/rotas/profissional/denunciar";

vi.mock("cloudflare:workers", () => ({ env: {} }));
const RISCO = "Em risco imediato, ligue 190 (Polícia Militar) ou 180 (Central de Atendimento à Mulher)";
const VIOLENCIA = "Em situações de violência contra a mulher, inclusive pela internet, ligue 180 (Central de Atendimento à Mulher), grátis, a qualquer hora.";
const ALVO = "5a6b7c8d-9e0f-4a1b-8c2d-3e4f5a6b7c8d";
const CHAVE = "3f2e1d0c-9b8a-4765-8432-10fedcba9876";
const loaderData = { alvo: ALVO, turno: null, casa: null, chave: CHAVE, marcados: { turnos: [], completa: true } };

const abrir = (tela: unknown, actionData?: object) =>
  renderToStaticMarkup(createElement(createRoutesStub([{ path: "/", Component: () => createElement(tela as never, { loaderData, actionData } as never) }]), { initialEntries: ["/"] }));

const RESPOSTAS: Array<[string, object | undefined]> = [
  ["antes de escolher o motivo", undefined],
  ["depois de um envio recusado", { protocolo: null, bloqueada: false, erro: "relato_curto", chave: CHAVE, bloqueioPendente: false }],
  ["quando só falta bloquear", { protocolo: "6F1C2A4E", bloqueada: false, erro: "indisponivel", chave: CHAVE, bloqueioPendente: true }],
];
const LADOS: Array<[string, unknown]> = [
  ["o profissional denuncia a casa", DenunciarACasa],
  ["a casa denuncia o profissional", DenunciarOProfissional],
];

it.each(LADOS.flatMap(([lado, tela]) => RESPOSTAS.map(([quando, resposta]) => [lado, quando, tela, resposta] as const)))("%s, %s: a frase da violência contra a mulher vem logo depois da de risco, antes do envio", (_lado, _quando, tela, resposta) => {
  const pagina = abrir(tela, resposta);
  expect(pagina).toMatch(/<p[^>]*>Em risco imediato[^<]*<\/p><p[^>]*>Em situações[^<]*<\/p>/);
  const frases = [...pagina.matchAll(/<p[^>]*>(Em (?:risco|situações)[^<]*)<\/p>/g)];
  expect(frases.map(([, frase]) => frase)).toEqual([RISCO, VIOLENCIA]);
  // À vista: fora de algo que abre e fecha, e antes do primeiro botão.
  expect(pagina).not.toContain("<details");
  expect(pagina.indexOf(VIOLENCIA)).toBeLessThan(pagina.indexOf('<button type="submit"'));
});
