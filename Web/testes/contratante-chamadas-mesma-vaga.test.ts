/** Em Chamadas enviadas, "Chamar outra pessoa" leva à MESMA vaga; a busca comum criaria uma segunda. Dados sintéticos. */
import { createElement } from "react";
import { renderToStaticMarkup } from "react-dom/server";
import { createMemoryRouter, RouterProvider } from "react-router";
import { beforeEach, expect, it, vi } from "vitest";

import Chamadas, { loader } from "../app/rotas/contratante/chamadas";
import { textos } from "../app/textos/pt-BR";
import { argumentos, CASA, ok, recusa } from "./contratante-apoio";

const api = vi.hoisted(() => ({ GET: vi.fn(), POST: vi.fn() }));
vi.mock("../app/servidor/deste-ambiente", () => ({ apiDoUsuario: () => api }));

const daqui = (horas: number) => new Date(Date.now() + horas * 3_600_000).toISOString();
const chamada = (vaga_id: string, estado: string, inicio = 30) => ({
  id: crypto.randomUUID(), vaga_id, profissional_id: "p", estabelecimento_id: CASA, estado, recado: null, motivo_recusa: null, expira_em: daqui(5), respondida_em: null, criada_em: daqui(-1),
  funcao: { id: "f", nome: "Garçom", categoria: "Salão" }, inicio_em: daqui(inicio), fim_em: daqui(inicio + 5), valor_centavos: 18000, outra_parte: { id: "p", tipo: "profissional", nome: "Maria S.", reputacao: {} },
});
const vaga = (id: string, estado = "publicada", inicio = 30) => ({
  vaga: { id, origem: "chamada_direta", funcao: "garçom", local: "Rua 1", regiao_administrativa: "Gama", inicio_em: daqui(inicio), fim_em: daqui(inicio + 5), valor_centavos: 18000 },
  modo: "urgencia", estado, oculta: false, alerta_vaga_vazia: false, candidatos_pendentes: 0, posicoes: [],
});

/** Para quais vagas a tela oferece chamar outra pessoa. */
async function links(chamadas: unknown[], painel: unknown) {
  const respostas: Record<string, unknown> = {
    "/rpc/meus_estabelecimentos": ok([{ id: CASA, nome: "Bar", papel: "operador" }]),
    "/rpc/minhas_chamadas": ok({ itens: chamadas, proximo_cursor: null }),
    "/rpc/painel_estabelecimento": painel,
  };
  api.GET.mockImplementation(async (caminho: string) => respostas[caminho] ?? recusa(500));
  const loaderData = await loader(argumentos(`/casa/chamadas?casa=${CASA}`));
  const roteador = createMemoryRouter([{ path: "/", element: createElement(Chamadas as never, { loaderData } as never) }]);
  const html = renderToStaticMarkup(createElement(RouterProvider, { router: roteador }));
  roteador.dispose();
  return { html, vagas: [...html.matchAll(/\/casa\/busca\?casa=[^"&]*&amp;vaga=([^"]*)"/g)].map((achado) => achado[1]) };
}
const doPainel = (...vagas: unknown[]) => ok({ estabelecimento_id: CASA, vagas, checkins_pendentes: [] });
beforeEach(() => api.GET.mockReset());

it("oferece para a vaga que segue sem ninguém, inclusive depois que quem aceitou saiu, uma vez por vaga", async () => {
  const { vagas } = await links(
    [chamada("saiu", "aceita"), chamada("recusou", "recusada"), chamada("recusou", "expirada"), chamada("esperando", "aberta")],
    doPainel(vaga("saiu"), vaga("recusou"), vaga("esperando")),
  );
  expect(vagas).toEqual(["saiu", "recusou", "esperando"]);
});

it("não oferece para vaga preenchida, encerrada, fora do painel ou a menos de 2 horas do início", async () => {
  const { vagas } = await links(
    [chamada("cheia", "recusada"), chamada("fim", "encerrada"), chamada("sumiu", "expirada"), chamada("perto", "recusada", 1)],
    doPainel(vaga("cheia", "preenchida"), vaga("fim", "encerrada"), vaga("perto", "publicada", 1)),
  );
  expect(vagas).toEqual([]);
});

it("sem conseguir ler o painel, vale o estado da chamada, e a lista abre do mesmo jeito", async () => {
  const { vagas, html } = await links([chamada("recusou", "recusada"), chamada("aceitou", "aceita"), chamada("acabou", "encerrada"), chamada("perto", "recusada", 1)], recusa(500));
  expect(vagas).toEqual(["recusou"]);
  expect(html.match(/Maria S\./g)).toHaveLength(4);
});

it("cada link diz de qual vaga é, e o do rodapé, que cria vaga nova, não se chama 'outra pessoa'", async () => {
  const { html } = await links([chamada("a", "recusada", 30), chamada("b", "recusada", 60)], doPainel(vaga("a"), vaga("b", "publicada", 60)));
  const nomes = [...html.matchAll(/aria-label="(Chamar outra pessoa[^"]*)"/g)].map((achado) => achado[1]);
  expect(new Set(nomes).size).toBe(2);
  expect(html).toMatch(new RegExp(`href="/casa/busca\\?casa=${CASA}"[^>]*>${textos.contratanteBusca.abrir}</a>`));
});

it("com 3 chamadas abertas na mesma vaga o servidor recusa a quarta: sem o link", async () => {
  const abertas = (n: number) => Array.from({ length: n }, () => chamada("v", "aberta"));
  expect((await links(abertas(2), doPainel(vaga("v")))).vagas).toEqual(["v"]);
  expect((await links(abertas(3), doPainel(vaga("v")))).vagas).toEqual([]);
  // Uma recusada abre espaço de novo.
  expect((await links([chamada("v", "recusada"), ...abertas(2)], doPainel(vaga("v")))).vagas).toEqual(["v"]);
});

it("as 3 abertas divididas entre páginas também contam: a conta vem da leitura só das abertas", async () => {
  const abertas = [chamada("v", "aberta"), chamada("v", "aberta"), chamada("v", "aberta")];
  const naPagina = async (dasAbertas: unknown) => {
    api.GET.mockImplementation(async (caminho: string, opcoes?: { params?: { query?: { estado?: string } } }) => {
      if (caminho === "/rpc/meus_estabelecimentos") return ok([{ id: CASA, nome: "Bar", papel: "operador" }]);
      if (caminho === "/rpc/painel_estabelecimento") return doPainel(vaga("v"));
      return opcoes?.params?.query?.estado === "aberta" ? dasAbertas : ok({ itens: abertas.slice(0, 1), proximo_cursor: "2" });
    });
    return (await loader(argumentos(`/casa/chamadas?casa=${CASA}`))).itens.map((item) => item.podeChamarOutra);
  };
  expect(await naPagina(ok({ itens: abertas, proximo_cursor: null }))).toEqual([false]);
  // Sem essa leitura e com mais chamadas por ler, não se sabe quantas esperam resposta: sem o link.
  expect(await naPagina(recusa(500))).toEqual([false]);
});

it("as abertas da leitura filtrada e as da página somam, sem repetir", async () => {
  const [a, b, c] = [chamada("v", "aberta"), chamada("v", "aberta"), chamada("v", "aberta")];
  const oferece = async (dasAbertas: unknown[], daPagina: unknown[], proximo: string | null = "tem-mais") => {
    api.GET.mockImplementation(async (caminho: string, opcoes?: { params?: { query?: { estado?: string } } }) => {
      if (caminho === "/rpc/meus_estabelecimentos") return ok([{ id: CASA, nome: "Bar", papel: "operador" }]);
      if (caminho === "/rpc/painel_estabelecimento") return doPainel(vaga("v"));
      return ok(opcoes?.params?.query?.estado === "aberta" ? { itens: dasAbertas, proximo_cursor: proximo } : { itens: daPagina, proximo_cursor: null });
    });
    return (await loader(argumentos(`/casa/chamadas?casa=${CASA}`))).itens.some((item) => item.podeChamarOutra);
  };
  expect(await oferece([a, b], [a, b])).toBe(true);
  expect(await oferece([a, b], [b, c])).toBe(false);
  // A leitura das abertas veio inteira: a terceira foi respondida entre as duas leituras e não conta mais.
  expect(await oferece([a, b], [b, c], null)).toBe(true);
});

it("sem prova de quantas esperam resposta: diz que não conferiu e oferece ler de novo, em vez do link", async () => {
  const tela = async (dasAbertas: unknown, proximo_cursor: string | null) => {
    api.GET.mockImplementation(async (caminho: string, opcoes?: { params?: { query?: { estado?: string } } }) => {
      if (caminho === "/rpc/meus_estabelecimentos") return ok([{ id: CASA, nome: "Bar", papel: "operador" }]);
      if (caminho === "/rpc/painel_estabelecimento") return doPainel(vaga("v"));
      return opcoes?.params?.query?.estado === "aberta" ? dasAbertas : ok({ itens: [chamada("v", "recusada")], proximo_cursor });
    });
    const loaderData = await loader(argumentos(`/casa/chamadas?casa=${CASA}`));
    const roteador = createMemoryRouter([{ path: "/", element: createElement(Chamadas as never, { loaderData } as never) }]);
    const html = renderToStaticMarkup(createElement(RouterProvider, { router: roteador }));
    roteador.dispose();
    return { naoConferiu: html.includes(textos.contratante.painel.porChamada.naoConferidas), botao: html.includes("Tentar de novo"), link: html.includes("&amp;vaga=v") };
  };
  expect(await tela(recusa(500), "2")).toEqual({ naoConferiu: true, botao: true, link: false });
  // Com a lista inteira numa página, ela mesma é a prova.
  expect(await tela(recusa(500), null)).toEqual({ naoConferiu: false, botao: false, link: true });
  expect(await tela(ok({ itens: [], proximo_cursor: null }), "2")).toEqual({ naoConferiu: false, botao: false, link: true });
});
