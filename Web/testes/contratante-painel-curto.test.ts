/** Painel com muitas vagas: cada grupo mostra as 10 primeiras, e o resto abre sem JavaScript. Nada some calado: o número fica à vista. Dados sintéticos. */
import { act, createElement } from "react";
import { renderToStaticMarkup } from "react-dom/server";
import { createMemoryRouter, createRoutesStub, RouterProvider } from "react-router";
import { beforeEach, describe, expect, it, vi } from "vitest";

import Painel, { loader } from "../app/rotas/contratante/painel";
import Vaga, { action as agirNaVaga, loader as carregarVaga } from "../app/rotas/contratante/vaga";
import { argumentos, CASA, ok, redirecionamento } from "./contratante-apoio";
import { criarJanela, type No } from "./dom-minimo";

const api = vi.hoisted(() => ({ GET: vi.fn(), POST: vi.fn() }));
vi.mock("../app/servidor/deste-ambiente", () => ({ apiDoUsuario: () => api, profissionaisDaCasaLigado: () => false, pararDeProcurarLigado: () => false }));
beforeEach(() => {
  api.GET.mockReset();
  pendentes = [];
  endereco = "/painel";
});

const VAGA = "b027f000-0000-4000-8000-0000000000d1";
type Estado = "publicada" | "preenchida" | "encerrada" | "cancelada";
type Extra = { turno?: string; atrasada?: boolean; republicavel?: number; vazia?: boolean; origem?: string };
/** `quantas` vagas no estado, uma por hora a partir de amanhã. `candidatos(i)`: quantos esperam na vaga `i`; `extra(i)`: o que mais ela pede. */
const vagas = (estado: Estado, quantas: number, candidatos: (i: number) => number = () => 0, extra: (i: number) => Extra = () => ({})) =>
  Array.from({ length: quantas }, (_, i) => ({
    vaga: { id: `${estado}-${i + 1}`, funcao: "garçom", local: "Rua 1", regiao_administrativa: "Gama", inicio_em: new Date(Date.now() + (24 + i) * 3_600_000).toISOString(), fim_em: new Date(Date.now() + (28 + i) * 3_600_000).toISOString(), valor_centavos: 15000, origem: extra(i).origem ?? "publicacao" },
    modo: "selecao", estado, oculta: false, alerta_vaga_vazia: extra(i).vazia ?? false, candidatos_pendentes: candidatos(i), republicavel_em_urgencia: extra(i).republicavel ?? null,
    posicoes: [{ id: "p", estado: estado === "publicada" ? "aberta" : estado === "cancelada" ? "cancelada" : "confirmada", profissional: null, turno_id: extra(i).turno ?? null, verificacao: null, em_atraso: extra(i).atrasada ?? false, a_caminho_em: null }],
  }));
let pendentes: string[] = [];
let endereco = "/painel";
async function painel(...grupos: unknown[][]) {
  api.GET.mockImplementation(async (rota: string) => ok(rota === "/rpc/meus_estabelecimentos" ? [{ id: CASA, nome: "Bar", papel: "administrador" }] : rota === "/rpc/minhas_chamadas" ? { itens: [], proximo_cursor: null } : { estabelecimento_id: CASA, vagas: grupos.flat(), checkins_pendentes: pendentes }));
  const loaderData = await loader(argumentos(endereco));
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
/** O texto de cada `<summary>`, na ordem da página. */
const sumarios = (html: string) => [...html.matchAll(/<summary[^>]*>(.*?)<\/summary>/g)].map(([, dentro = ""]) => dentro.replace(/<[^>]+>/g, " ").replace(/\s+/g, " ").trim());
const quais = (html: string) => [...html.matchAll(/href="\/painel\/vagas\/([\w-]+)\?/g)].map(([, id]) => id);

it("200 vagas abertas: à vista, o número do grupo, as 10 primeiras e 'Ver mais 190'; as outras estão na página, na ordem", async () => {
  const html = await painel(vagas("publicada", 200));
  expect(aVista(html)).toContain("Abertas (200)");
  expect(quais(aVista(html))).toEqual(Array.from({ length: 10 }, (_, i) => `publicada-${i + 1}`));
  expect(aVista(html)).toContain("Ver mais 190");
  expect(quais(html)).toEqual(Array.from({ length: 200 }, (_, i) => `publicada-${i + 1}`));
});

it("o link da função cobre o cartão inteiro, e é o único toque dele", async () => {
  const html = await painel(vagas("publicada", 1, () => 2));
  const [, classes = "", dentro = ""] = html.match(/<li class="([^"]*)">(.*?)<\/li>/) ?? [];
  expect(classes).toContain("relative");
  expect(dentro.match(/<a [^>]*class="[^"]*after:absolute after:inset-0[^"]*"/g)).toHaveLength(1);
  expect(dentro.match(/<(a|button|summary|input)\b/g)).toEqual(["<a"]);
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

it.each<[string, Extra, string]>([
  ["presença para confirmar", { turno: "t1" }, "Presenças esperando a sua confirmação: 1"],
  ["profissional atrasado", { atrasada: true }, "Profissionais atrasados: 1"],
  ["lugares para republicar", { republicavel: 3 }, "Lugares para republicar: 3"],
  ["vaga começando com lugar vazio", { vazia: true }, "Vagas começando com lugar vazio: 1"],
])("%s em vaga escondida: o 'Ver mais' diz, e o cartão dela também", async (_caso, extra, frase) => {
  pendentes = extra.turno ? [extra.turno] : [];
  const html = await painel(vagas("publicada", 12, undefined, (i) => (i === 11 ? extra : {})));
  expect(sumarios(html)).toEqual([expect.stringContaining(frase)]);
  const cartao = html.slice(html.indexOf("publicada-12"));
  expect(cartao).toContain(extra.vazia ? "Começa em breve e ainda tem lugar vazio" : frase);
  // À vista, a mesma ação não acende o sinal do que está escondido.
  const aFrente = await painel(vagas("publicada", 12, undefined, (i) => (i === 0 ? extra : {})));
  expect(sumarios(aFrente)[0]).not.toContain(frase);
});

it("chamada direta sem ninguém, escondida: o 'Ver mais' diz que ninguém está vendo a vaga", async () => {
  const html = await painel(vagas("publicada", 11, undefined, () => ({ origem: "chamada_direta" })));
  expect(aVista(html)).toContain("Só por chamada (11)");
  expect(sumarios(html)).toEqual([expect.stringContaining("Vagas que ninguém está vendo: 1")]);
});

it("grupo recolhido com presença para confirmar: o sinal aparece sem abrir", async () => {
  pendentes = ["t9"];
  const html = await painel(vagas("encerrada", 3, undefined, (i) => (i === 1 ? { turno: "t9" } : {})));
  expect(sumarios(html)).toEqual([expect.stringMatching(/Mostrar.*Encerradas.*Presenças esperando a sua confirmação: 1/)]);
});

it("o título do grupo é um h2 de verdade, fora do que abre e fecha, e nomeia a seção", async () => {
  const html = await painel(vagas("publicada", 12), vagas("encerrada", 12), vagas("cancelada", 1));
  for (const dentro of html.match(/<summary[^>]*>.*?<\/summary>/g) ?? []) expect(dentro).not.toMatch(/<h\d/);
  for (const [situacao, titulo] of [["publicada", "Abertas (12)"], ["encerrada", "Encerradas (12)"], ["cancelada", "Canceladas (1)"]] as const) {
    expect(html).toMatch(new RegExp(`<section[^>]*aria-labelledby="situacao-${situacao}"[^>]*><h2 id="situacao-${situacao}"[^>]*>${titulo?.replace(/[()]/g, "\\$&")}</h2>`));
  }
  // Quem só ouve o botão sabe de que grupo ele é.
  expect(sumarios(html)).toEqual([expect.stringMatching(/Ver mais 2.*Abertas/), expect.stringMatching(/Mostrar.*Encerradas/), expect.stringMatching(/Ver mais 2.*Encerradas/), expect.stringMatching(/Mostrar.*Canceladas/)]);
});

describe("o que estava aberto continua aberto ao voltar da vaga, pelo endereço", () => {
  const abertos = (html: string) => (html.match(/<details[^>]* open/g) ?? []).length;
  /** O link da vaga, sem a hora dela, que tem teste próprio. */
  const linkDe = (html: string, id: string) => new RegExp(`href="(/painel/vagas/${id}\\?[^"]*)"`).exec(html)?.[1]?.replaceAll("&amp;", "&").replace(/&inicio=[^&]+/, "") ?? "";

  it("o endereço abre só o que ele diz; o que não é grupo não abre nem volta no link", async () => {
    endereco = "/painel?abertas=encerrada%2Cencerrada-mais%2C%2F%2Ffora%2C%3Cscript%3E";
    const html = await painel(vagas("publicada", 12), vagas("encerrada", 12));
    expect(abertos(html)).toBe(2);
    expect(linkDe(html, "publicada-1")).toBe(`/painel/vagas/publicada-1?casa=${CASA}&abertas=encerrada%2Cencerrada-mais`);
  });

  it("sem JavaScript, o link da vaga escondida já leva o que foi preciso abrir para tocar nela", async () => {
    const html = await painel(vagas("publicada", 12), vagas("encerrada", 12));
    expect(linkDe(html, "publicada-1")).toBe(`/painel/vagas/publicada-1?casa=${CASA}`);
    expect(linkDe(html, "publicada-12")).toBe(`/painel/vagas/publicada-12?casa=${CASA}&abertas=publicada-mais`);
    expect(linkDe(html, "encerrada-12")).toBe(`/painel/vagas/encerrada-12?casa=${CASA}&abertas=encerrada%2Cencerrada-mais`);
  });

  it("com JavaScript, abrir e fechar muda o endereço sem ler o painel de novo, e todos os links passam a levar o que está aberto", async () => {
    await painel(vagas("publicada", 12), vagas("encerrada", 1));
    const loaderData = await loader(argumentos(`/painel?casa=${CASA}`));
    const { janela, documento, corpo } = criarJanela(`https://frilabr.com/app/painel?casa=${CASA}`, vi.fn());
    const historia = { state: { key: "k" }, replaceState: vi.fn((_estado: unknown, _titulo: string, url: URL) => void (janela.location.href = url.href)) };
    Object.assign(janela, { history: historia });
    for (const [nome, valor] of Object.entries({ window: janela, document: documento, HTMLIFrameElement: janela.HTMLIFrameElement, IS_REACT_ACT_ENVIRONMENT: true })) vi.stubGlobal(nome, valor);
    const { createRoot } = await import("react-dom/client");
    const roteador = createMemoryRouter([{ path: "/", element: createElement(Painel as never, { loaderData } as never) }]);
    const raiz = createRoot(corpo as never);
    try {
      await act(async () => raiz.render(createElement(RouterProvider, { router: roteador })));
      expect(historia.replaceState).not.toHaveBeenCalled();
      const lidas = api.GET.mock.calls.length;
      const [verMais, encerradas] = corpo.todos("DETAILS");
      const alternar = (dobra: No | undefined, open: boolean) => act(async () => void Object.assign(dobra as No, { open }).dispatchEvent(new Event("toggle")));
      await alternar(verMais, true);
      await alternar(encerradas, true);
      expect(janela.location.href).toBe(`https://frilabr.com/app/painel?casa=${CASA}&abertas=encerrada%2Cpublicada-mais`);
      // O estado do histórico é do roteador: sem ele, o voltar perderia a rolagem.
      expect(historia.replaceState.mock.calls.at(-1)?.[0]).toBe(historia.state);
      expect(corpo.todos("A").map((link) => link.getAttribute("href")).find((href) => href?.includes("publicada-1?"))).toContain("&abertas=encerrada%2Cpublicada-mais");
      // Um link para o painel sem o que está aberto: os grupos seguem abertos, e o endereço volta a dizer isso.
      await act(async () => {
        janela.location.href = `https://frilabr.com/app/painel?casa=${CASA}`;
        await roteador.navigate("/");
      });
      expect(janela.location.href).toBe(`https://frilabr.com/app/painel?casa=${CASA}&abertas=encerrada%2Cpublicada-mais`);
      await alternar(verMais, false);
      await alternar(encerradas, false);
      expect(janela.location.href).toBe(`https://frilabr.com/app/painel?casa=${CASA}`);
      expect(api.GET.mock.calls).toHaveLength(lidas);
    } finally {
      act(() => raiz.unmount());
      roteador.dispose();
      vi.unstubAllGlobals();
    }
  });

  it("a página da vaga devolve ao painel com o mesmo endereço, também depois de cancelar", async () => {
    await painel(vagas("publicada", 12));
    const abertas = "&abertas=publicada-mais";
    const pedido = (dados?: Record<string, string>) => ({ ...(argumentos(`/painel/vagas/${VAGA}?casa=${CASA}${abertas}`, dados) as object), params: { vagaId: VAGA } }) as never;
    const loaderData = await carregarVaga(pedido());
    const pagina = renderToStaticMarkup(createElement(createRoutesStub([{ path: "/", Component: () => createElement(Vaga as never, { loaderData } as never) }]), { initialEntries: [`/?casa=${CASA}${abertas}`] }));
    expect(pagina).toContain(`href="/painel?casa=${CASA}&amp;abertas=publicada-mais"`);
    api.POST.mockResolvedValue(ok({}));
    expect(await redirecionamento(agirNaVaga(pedido({ casa: CASA, intencao: "cancelar", motivo: "imprevisto" })))).toBe(`/painel/vagas/${VAGA}?casa=${CASA}${abertas}&cancelada=1`);
  });
});
