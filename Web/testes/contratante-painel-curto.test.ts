/** Painel com muitas vagas: cada grupo mostra as 10 primeiras, e o resto abre sem JavaScript. Nada some calado: o número fica à vista. Dados sintéticos. */
import { createElement } from "react";
import { renderToStaticMarkup } from "react-dom/server";
import { createRoutesStub } from "react-router";
import { beforeEach, expect, it, vi } from "vitest";

import Painel, { loader } from "../app/rotas/contratante/painel";
import { argumentos, CASA, ok } from "./contratante-apoio";

const api = vi.hoisted(() => ({ GET: vi.fn(), POST: vi.fn() }));
vi.mock("../app/servidor/deste-ambiente", () => ({ apiDoUsuario: () => api, profissionaisDaCasaLigado: () => false, pararDeProcurarLigado: () => false }));
beforeEach(() => void api.GET.mockReset());

type Estado = "publicada" | "preenchida" | "encerrada" | "cancelada";
/** `quantas` vagas no estado, uma por hora a partir de amanhã. `candidatos(i)`: quantos esperam na vaga `i`. */
const vagas = (estado: Estado, quantas: number, candidatos: (i: number) => number = () => 0) =>
  Array.from({ length: quantas }, (_, i) => ({
    vaga: { id: `${estado}-${i + 1}`, funcao: "garçom", local: "Rua 1", regiao_administrativa: "Gama", inicio_em: new Date(Date.now() + (24 + i) * 3_600_000).toISOString(), fim_em: new Date(Date.now() + (28 + i) * 3_600_000).toISOString(), valor_centavos: 15000 },
    modo: "selecao", estado, oculta: false, alerta_vaga_vazia: false, candidatos_pendentes: candidatos(i),
    posicoes: [{ id: "p", estado: estado === "publicada" ? "aberta" : estado === "cancelada" ? "cancelada" : "confirmada", profissional: null, turno_id: null, verificacao: null, em_atraso: false, a_caminho_em: null }],
  }));
async function painel(...grupos: unknown[][]) {
  api.GET.mockImplementation(async (rota: string) => ok(rota === "/rpc/meus_estabelecimentos" ? [{ id: CASA, nome: "Bar", papel: "administrador" }] : { estabelecimento_id: CASA, vagas: grupos.flat(), checkins_pendentes: [] }));
  const loaderData = await loader(argumentos("/painel"));
  return renderToStaticMarkup(createElement(createRoutesStub([{ path: "/", Component: () => createElement(Painel as never, { loaderData } as never) }]), { initialEntries: ["/"] }));
}
/** O que se vê sem abrir nada: fora de todo `<details>`, mais o `<summary>` dele. */
const aVista = (html: string) => {
  let fundo = 0;
  let sumario = 0;
  return html.split(/(<\/?(?:details|summary)[^>]*>)/).filter((parte) => {
    if (parte.startsWith("<details")) fundo++;
    else if (parte === "</details>") fundo--;
    else if (parte.startsWith("<summary")) sumario = fundo;
    else if (parte === "</summary>") sumario = 0;
    return fundo === 0 || (fundo === 1 && sumario === 1);
  }).join("");
};
const quais = (html: string) => [...html.matchAll(/href="\/painel\/vagas\/([\w-]+)\?/g)].map(([, id]) => id);

it("200 vagas abertas: à vista, o número do grupo, as 10 primeiras e 'Ver mais 190'; as outras estão na página, na ordem", async () => {
  const html = await painel(vagas("publicada", 200));
  expect(aVista(html)).toContain("Abertas (200)");
  expect(quais(aVista(html))).toEqual(Array.from({ length: 10 }, (_, i) => `publicada-${i + 1}`));
  expect(aVista(html)).toContain("Ver mais 190");
  expect(quais(html)).toEqual(Array.from({ length: 200 }, (_, i) => `publicada-${i + 1}`));
});

it("até 10 vagas no grupo: todas à vista, sem 'Ver mais'", async () => {
  const html = await painel(vagas("publicada", 10), vagas("preenchida", 3));
  expect(quais(aVista(html))).toHaveLength(13);
  expect(html).not.toMatch(/Ver mais|<details/);
});

it("Encerradas e Canceladas nascem recolhidas, com o número à vista; dentro, também de 10 em diante", async () => {
  const html = await painel(vagas("publicada", 1), vagas("encerrada", 12), vagas("cancelada", 2));
  expect(quais(aVista(html))).toEqual(["publicada-1"]);
  for (const titulo of ["Encerradas (12)", "Canceladas (2)"]) expect(aVista(html)).toMatch(new RegExp(`<h2[^>]*>${titulo.replace(/[()]/g, "\\$&")}</h2>`));
  // `<details>` sem `open`: fechado, e abre com o toque ou o teclado, sem JavaScript.
  expect(html).not.toMatch(/<details[^>]* open/);
  expect(html).toContain("Ver mais 2");
  expect(quais(html)).toHaveLength(15);
});

it("candidato esperando em vaga escondida aparece no 'Ver mais': ninguém fica sem resposta por não rolar", async () => {
  const html = await painel(vagas("publicada", 15, (i) => (i === 0 ? 1 : i >= 12 ? 2 : 0)));
  expect(aVista(html)).toMatch(/Ver mais 5<\/span>.*Candidatos esperando: 6/);
  expect(aVista(await painel(vagas("publicada", 15, (i) => (i === 0 ? 1 : 0))))).not.toMatch(/Ver mais 5<\/span>.*Candidatos esperando/);
});
