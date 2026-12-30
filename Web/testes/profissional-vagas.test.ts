import { act, createElement } from "react";
import { renderToStaticMarkup } from "react-dom/server";
import { createMemoryRouter, createRoutesStub, RouterContextProvider, RouterProvider, useLoaderData } from "react-router";
import { beforeEach, describe, expect, it, vi } from "vitest";

import { contextoDaSessao } from "../app/contexto";
import DetalheDaVaga, { loader as carregarVaga } from "../app/rotas/profissional/vaga";
import Vagas, { loader as carregarVagas } from "../app/rotas/profissional/vagas";
import { criarApi } from "../app/servidor/api";
import { formatarDistancia, formatarDistanciaDaVaga, formatarPeriodo, formatarValor } from "../app/servidor/profissional/formato";
import { aceitaCandidatura, filtrosDaUrl, listarVagasAbertas, lerVaga, type Vaga, type VagaNaLista } from "../app/servidor/profissional/vagas";
import { criarJanela } from "./dom-minimo";

const ambiente = { url: "https://exemplo.supabase.co", chavePublicavel: "sb_publishable_teste" };
const VAGA_ID = "7b84c3e2-8e3b-4f9e-a0e2-1a2b3c4d5e6f";
const reputacao = { avaliacoes: 0 } as unknown as VagaNaLista["estabelecimento"]["reputacao"];
const naLista: VagaNaLista = {
  id: VAGA_ID,
  funcao: { id: "f1", nome: "Garçom", categoria: "Salão" },
  estabelecimento: { id: "e1", tipo: "estabelecimento", nome: "Casa Sintética", reputacao },
  inicio_em: "2026-11-21T22:00:00Z",
  fim_em: "2026-11-22T05:00:00Z",
  local: "Asa Norte",
  regiao_administrativa: "Plano Piloto",
  distancia_km: 3.25,
  valor_centavos: 15000,
  posicoes_abertas: 2,
  inclusos: { inclui_refeicao: true, inclui_transporte: false, exige_material_proprio: false },
  modo: "urgencia",
};
const detalhe = {
  ...naLista,
  ponto: { latitude: -15.79, longitude: -47.88 },
  posicoes: 2,
  responsavel_local: "Gerente do salão",
  estado: "publicada",
  oculta: false,
  publicado_em: "2026-11-17T03:00:00Z",
} as unknown as Vaga;

function apiQueResponde(resposta: () => Response | Promise<Response>) {
  const pedidos: Request[] = [];
  const api = criarApi(ambiente, {
    token: "token-do-usuario",
    fetch: async (entrada, inicio) => {
      pedidos.push(new Request(entrada, inicio));
      return resposta();
    },
  });
  return { api, pedidos };
}
const recusa = (status: number, code: string, details: string | null = null) => () =>
  Response.json({ code, message: code, details, hint: null }, { status });
const semFiltro = { funcaoId: null, data: null, distanciaMaxKm: null, deslocamento: 0 };

describe("lista de vagas abertas", () => {
  it("pede pelo ponto base: sem latitude e longitude, com limite e deslocamento", async () => {
    const { api, pedidos } = apiQueResponde(() => Response.json([naLista]));
    expect(await listarVagasAbertas(api, { funcaoId: VAGA_ID, data: "2026-11-21", distanciaMaxKm: 10, deslocamento: 30 })).toEqual({
      estado: "ok",
      vagas: [naLista],
      temMais: false,
    });
    const url = new URL(pedidos[0]?.url ?? "");
    expect(url.pathname).toBe("/rest/v1/rpc/vagas_abertas");
    expect(url.searchParams.has("latitude")).toBe(false);
    expect(url.searchParams.has("longitude")).toBe(false);
    expect(Object.fromEntries(url.searchParams)).toEqual({ limite: "30", deslocamento: "30", funcao_id: VAGA_ID, data: "2026-11-21", distancia_max_km: "10" });
    expect(pedidos[0]?.headers.get("Authorization")).toBe("Bearer token-do-usuario");
  });

  it("página cheia indica que há mais", async () => {
    const { api } = apiQueResponde(() => Response.json(Array.from({ length: 30 }, () => naLista)));
    const leitura = await listarVagasAbertas(api, semFiltro);
    expect(leitura.estado === "ok" && leitura.temMais).toBe(true);
  });

  it("traduz cada recusa do contrato", async () => {
    const casos: Array<[() => Response, string]> = [
      [recusa(422, "campo_obrigatorio", "latitude"), "sem_ponto_base"],
      [recusa(422, "perfil_incompativel"), "perfil_incompativel"],
      [recusa(403, "conta_suspensa"), "conta_suspensa"],
      [recusa(500, "erro"), "indisponivel"],
      [recusa(422, "campo_invalido", "limite"), "indisponivel"],
    ];
    for (const [resposta, estado] of casos) {
      const { api } = apiQueResponde(resposta);
      expect((await listarVagasAbertas(api, semFiltro)).estado, estado).toBe(estado);
    }
    const { api } = apiQueResponde(() => Promise.reject(new TypeError("rede")));
    expect((await listarVagasAbertas(api, semFiltro)).estado).toBe("indisponivel");
    expect((await listarVagasAbertas(null, semFiltro)).estado).toBe("indisponivel");
  });

  it("filtros da URL: o que não serve é ignorado", () => {
    expect(filtrosDaUrl(new URL(`https://x/app/vagas?funcao=${VAGA_ID}&data=2026-11-21&distancia=10&deslocamento=30`))).toEqual({
      funcaoId: VAGA_ID,
      data: "2026-11-21",
      distanciaMaxKm: 10,
      deslocamento: 30,
    });
    expect(filtrosDaUrl(new URL("https://x/app/vagas?funcao=garcom&data=amanha&distancia=-1&deslocamento=1.5"))).toEqual(semFiltro);
    expect(filtrosDaUrl(new URL("https://x/app/vagas?distancia=9999"))).toEqual(semFiltro);
  });
});

describe("detalhe da vaga", () => {
  it("id que não é uuid nem chega ao servidor", async () => {
    const { api, pedidos } = apiQueResponde(() => Response.json(detalhe));
    expect(await lerVaga(api, "nao-e-uuid")).toEqual({ estado: "nao_encontrada" });
    expect(pedidos).toHaveLength(0);
  });

  it("lê pelo vaga_id e traduz 404 e as recusas", async () => {
    const { api, pedidos } = apiQueResponde(() => Response.json(detalhe));
    expect(await lerVaga(api, VAGA_ID)).toEqual({ estado: "ok", vaga: detalhe });
    expect(new URL(pedidos[0]?.url ?? "").searchParams.get("vaga_id")).toBe(VAGA_ID);
    expect(await lerVaga(apiQueResponde(recusa(404, "nao_encontrado")).api, VAGA_ID)).toEqual({ estado: "nao_encontrada" });
    expect(await lerVaga(apiQueResponde(recusa(422, "perfil_incompativel")).api, VAGA_ID)).toEqual({ estado: "perfil_incompativel" });
  });

  it("o botão de candidatura segue só estado e posições abertas", () => {
    expect(aceitaCandidatura(detalhe)).toBe(true);
    expect(aceitaCandidatura({ ...detalhe, posicoes_abertas: 0 })).toBe(false);
    expect(aceitaCandidatura({ ...detalhe, estado: "preenchida" })).toBe(false);
  });
});

describe("formatação no fuso de Brasília", () => {
  it("valor, período e distância", () => {
    expect(formatarValor(15000).replace(/\s/g, " ")).toBe("R$ 150,00");
    expect(formatarPeriodo("2026-11-21T22:00:00Z", "2026-11-22T05:00:00Z")).toBe("sáb., 21/11 · 19:00 às 02:00");
    expect(formatarDistancia(3.25)).toBe("3,3 km");
    expect(formatarDistanciaDaVaga(3.25)).toBe("a 3,3 km");
    expect(formatarDistanciaDaVaga(3.25, true)).toBe("a 3,3 km");
    expect(formatarDistanciaDaVaga(35, false)).toBe("até 35 km do centro da região");
    expect(formatarDistanciaDaVaga(5, false)).toBe("até 5 km do centro da região");
    expect(formatarDistanciaDaVaga(7.5, false)).toBe("até 7,5 km do centro da região");
  });
});

const api = vi.hoisted(() => ({ GET: vi.fn(), POST: vi.fn() }));
vi.mock("../app/servidor/deste-ambiente", () => ({ apiDoUsuario: () => api }));
const contexto = (logado = true) => {
  const c = new RouterContextProvider();
  c.set(contextoDaSessao, logado ? { acesso: "token-sintetico", usuarioId: "u1", email: "p@example.com", visitante: null } : null);
  return c;
};
const argumentos = (url: string, logado = true, params: Record<string, string> = {}) =>
  ({ request: new Request(url), context: contexto(logado), params, url: new URL(url), matches: [] }) as never;

beforeEach(() => {
  api.GET.mockReset();
});

describe("telas do profissional (loaders)", () => {
  it("sem sessão, manda entrar sem consultar o servidor", async () => {
    await expect(carregarVagas(argumentos("https://frilabr.com/app/vagas", false))).rejects.toHaveProperty("status", 302);
    await expect(carregarVaga(argumentos(`https://frilabr.com/app/vagas/${VAGA_ID}`, false, { vagaId: VAGA_ID }))).rejects.toHaveProperty(
      "status",
      302,
    );
    expect(api.GET).not.toHaveBeenCalled();
  });

  it("função que saiu do catálogo não filtra calada; sem o catálogo, o filtro fica", async () => {
    const [noCatalogo, saiu] = ["0a1b2c3d-0000-4000-8000-00000000f001", "0a1b2c3d-0000-4000-8000-00000000f009"];
    let catalogo: unknown = [{ id: noCatalogo, nome: "Garçom", categoria: "Salão" }];
    api.GET.mockImplementation(async (rota: string) => ({ data: rota === "/funcao" ? catalogo : [], response: new Response(null, { status: 200 }) }));
    const abrir = async (funcao: string) => {
      api.GET.mockClear();
      const dados = await carregarVagas(argumentos(`https://frilabr.com/app/vagas?funcao=${funcao}`));
      const pedido = api.GET.mock.calls.find(([rota]) => rota === "/rpc/vagas_abertas") as unknown as [string, { params: { query: Record<string, unknown> } }];
      return [dados.filtros.funcaoId, pedido[1].params.query.funcao_id ?? null];
    };
    expect(await abrir(noCatalogo)).toEqual([noCatalogo, noCatalogo]);
    expect(await abrir(saiu)).toEqual([null, null]);
    catalogo = undefined;
    expect(await abrir(saiu)).toEqual([saiu, saiu]);
  });

  it("a lista devolve só o que a tela mostra, já formatado, sem token", async () => {
    api.GET.mockResolvedValue({ data: [naLista], response: new Response(null, { status: 200 }) });
    const dados = await carregarVagas(argumentos("https://frilabr.com/app/vagas"));
    expect(dados.estado).toBe("ok");
    expect(dados.vagas[0]).toMatchObject({ funcao: "Garçom", casa: "Casa Sintética", regiao: "Plano Piloto", posicoes: 2 });
    expect(JSON.stringify(dados)).not.toContain("token-sintetico");
  });

  it("vaga que o servidor não mostra mais, mas com turno meu nela: abre o turno, o confirmado antes do cancelado", async () => {
    const turno = (id: string, estado: string, vaga = VAGA_ID) => ({ id, estado, vaga: { id: vaga } });
    let turnos = [turno("cancelado", "cancelada"), turno("valendo", "confirmada"), turno("outro", "confirmada", "outra-vaga")];
    api.GET.mockImplementation(async (rota: string) =>
      rota === "/rpc/meus_turnos"
        ? { data: turnos, response: new Response(null, { status: 200 }) }
        : { error: { code: "nao_encontrado" }, response: new Response(null, { status: 404 }) },
    );
    const destino = () => carregarVaga(argumentos(`https://frilabr.com/app/vagas/${VAGA_ID}`, true, { vagaId: VAGA_ID })).then(() => "ficou", (resposta: Response) => resposta.headers.get("Location"));
    expect(await destino()).toBe("/turnos/valendo");
    turnos = turnos.slice(0, 1);
    expect(await destino()).toBe("/turnos/cancelado");
    turnos = [turno("outro", "confirmada", "outra-vaga")];
    expect(await destino()).toBe("ficou");
  });

  it("logo abaixo do valor, a vaga diz que o Frila não desconta taxa, com a mesma frase do iPhone e do Android", async () => {
    api.GET.mockImplementation(async (rota: string) => ({ data: rota === "/rpc/detalhe_vaga" ? detalhe : [], response: new Response(null, { status: 200 }) }));
    const loaderData = await carregarVaga(argumentos(`https://frilabr.com/app/vagas/${VAGA_ID}`, true, { vagaId: VAGA_ID }));
    const Tela = createRoutesStub([{ path: "/", Component: () => createElement(DetalheDaVaga as never, { loaderData } as never) }]);
    const html = renderToStaticMarkup(createElement(Tela, { initialEntries: ["/"] }));
    expect(html).toMatch(/<dt[^>]*>Valor<\/dt><dd[^>]*>R\$\s150,00<span[^>]*>O valor é integral: o Frila não desconta taxa do turno\.<\/span><\/dd>/);
    expect(html.split("não desconta")).toHaveLength(2);
  });

  it("vaga inexistente responde 404", async () => {
    api.GET.mockImplementation(async (rota: string) =>
      rota === "/rpc/detalhe_vaga"
        ? { error: { code: "nao_encontrado" }, response: new Response(null, { status: 404 }) }
        : { data: [], response: new Response(null, { status: 200 }) },
    );
    const resposta = (await carregarVaga(argumentos(`https://frilabr.com/app/vagas/${VAGA_ID}`, true, { vagaId: VAGA_ID }))) as {
      init: ResponseInit | null;
      data: { estado: string };
    };
    expect(resposta.init?.status).toBe(404);
    expect(resposta.data.estado).toBe("nao_encontrada");
  });

  it("D62: casa sem CNPJ (endereco_liberado: false) mostra 'até X km do centro da região' na lista e no detalhe, sem mapa e com local como veio", async () => {
    const semCnpjNaLista: VagaNaLista = {
      ...naLista,
      local: "Endereço após a confirmação",
      distancia_km: 35,
      endereco_liberado: false,
    };
    const semCnpjNoDetalhe: Vaga = {
      ...detalhe,
      local: "Endereço após a confirmação",
      distancia_km: 35,
      endereco_liberado: false,
    };

    api.GET.mockResolvedValueOnce({ data: [semCnpjNaLista, naLista], response: new Response(null, { status: 200 }) });
    const dadosLista = await carregarVagas(argumentos("https://frilabr.com/app/vagas"));
    const TelaLista = createRoutesStub([{ path: "/", Component: () => createElement(Vagas as never, { loaderData: dadosLista } as never) }]);
    const htmlLista = renderToStaticMarkup(createElement(TelaLista, { initialEntries: ["/"] }));
    expect(htmlLista).toContain("Casa Sintética · Plano Piloto · até 35 km do centro da região");
    expect(htmlLista).not.toContain("a 35 km");
    expect(htmlLista).toContain("Casa Sintética · Plano Piloto · a 3,3 km");

    api.GET.mockImplementation(async (rota: string) => ({
      data: rota === "/rpc/detalhe_vaga" ? semCnpjNoDetalhe : [],
      response: new Response(null, { status: 200 }),
    }));
    const dadosDetalhe = await carregarVaga(argumentos(`https://frilabr.com/app/vagas/${VAGA_ID}`, true, { vagaId: VAGA_ID }));
    const TelaDetalhe = createRoutesStub([{ path: "/", Component: () => createElement(DetalheDaVaga as never, { loaderData: dadosDetalhe } as never) }]);
    const htmlDetalhe = renderToStaticMarkup(createElement(TelaDetalhe, { initialEntries: ["/"] }));
    expect(htmlDetalhe).toContain("Endereço após a confirmação · Plano Piloto · até 35 km do centro da região");
    expect(htmlDetalhe).not.toContain("a 35 km");
    expect(htmlDetalhe).not.toMatch(/maps\.google|google\.com\/maps|<iframe/i);

    api.GET.mockImplementation(async (rota: string) => ({
      data: rota === "/rpc/detalhe_vaga" ? { ...semCnpjNoDetalhe, distancia_km: null } : [],
      response: new Response(null, { status: 200 }),
    }));
    const dadosSemKm = await carregarVaga(argumentos(`https://frilabr.com/app/vagas/${VAGA_ID}`, true, { vagaId: VAGA_ID }));
    const TelaSemKm = createRoutesStub([{ path: "/", Component: () => createElement(DetalheDaVaga as never, { loaderData: dadosSemKm } as never) }]);
    const htmlSemKm = renderToStaticMarkup(createElement(TelaSemKm, { initialEntries: ["/"] }));
    expect(htmlSemKm).toContain("Endereço após a confirmação · Plano Piloto");
    expect(htmlSemKm).not.toContain("do centro da região");
    expect(htmlSemKm).not.toContain("a 35 km");

    api.GET.mockImplementation(async (rota: string) => ({
      data: rota === "/rpc/detalhe_vaga" ? { ...detalhe, endereco_liberado: true } : [],
      response: new Response(null, { status: 200 }),
    }));
    const dadosComEndereco = await carregarVaga(argumentos(`https://frilabr.com/app/vagas/${VAGA_ID}`, true, { vagaId: VAGA_ID }));
    const TelaComEndereco = createRoutesStub([
      { path: "/", Component: () => createElement(DetalheDaVaga as never, { loaderData: dadosComEndereco } as never) },
    ]);
    const htmlComEndereco = renderToStaticMarkup(createElement(TelaComEndereco, { initialEntries: ["/"] }));
    expect(htmlComEndereco).toContain("Asa Norte · Plano Piloto · a 3,3 km");
  });

  it("oOHEhZjh: quem já tem turno confirmado na vaga (sem candidatura) abre /vagas/:id com 200 e vai para /turnos/:id", async () => {
    const turno = { id: "turno-confirmado", estado: "confirmada", vaga: { id: VAGA_ID } };
    api.GET.mockImplementation(async (rota: string) => {
      if (rota === "/rpc/detalhe_vaga") return { data: { ...detalhe, estado: "preenchida", posicoes_abertas: 0 }, response: new Response(null, { status: 200 }) };
      if (rota === "/rpc/meus_turnos") return { data: [turno], response: new Response(null, { status: 200 }) };
      return { data: [], response: new Response(null, { status: 200 }) };
    });
    const destino = await carregarVaga(argumentos(`https://frilabr.com/app/vagas/${VAGA_ID}`, true, { vagaId: VAGA_ID })).then(
      () => "ficou",
      (resposta: Response) => resposta.headers.get("Location"),
    );
    expect(destino).toBe("/turnos/turno-confirmado");
  });

  it("oOHEhZjh: quem foi escolhido na seleção vê o aviso e o link para o turno em /vagas/:id", async () => {
    const TURNO = "9a8b7c6d-5e4f-4a3b-8c2d-1e0f0b8a7c6d";
    api.GET.mockImplementation(async (rota: string) => {
      if (rota === "/rpc/detalhe_vaga") return { data: { ...detalhe, modo: "selecao", estado: "preenchida", posicoes_abertas: 0 }, response: new Response(null, { status: 200 }) };
      if (rota === "/rpc/minhas_candidaturas") {
        return { data: [{ id: "c1", vaga: { id: VAGA_ID }, estado: "aceita", criada_em: "2026-12-20T12:00:00Z", turno_id: TURNO }], response: new Response(null, { status: 200 }) };
      }
      if (rota === "/rpc/meus_turnos") return { data: [{ id: TURNO, estado: "confirmada", vaga: { id: VAGA_ID } }], response: new Response(null, { status: 200 }) };
      return { data: [], response: new Response(null, { status: 200 }) };
    });
    const loaderData = await carregarVaga(argumentos(`https://frilabr.com/app/vagas/${VAGA_ID}`, true, { vagaId: VAGA_ID }));
    const Tela = createRoutesStub([{ path: "/", Component: () => createElement(DetalheDaVaga as never, { loaderData } as never) }]);
    const html = renderToStaticMarkup(createElement(Tela, { initialEntries: ["/"] }));
    expect(html).toContain("Você foi escolhido para este turno.");
    expect(html).toContain(`/turnos/${TURNO}`);
  });

  it("oOHEhZjh (Lupa a): chamada direta ainda com lugar aberto e turno confirmado redireciona para /turnos/:id", async () => {
    const TURNO = "turno-chamada-aberta";
    api.GET.mockImplementation(async (rota: string) => {
      if (rota === "/rpc/detalhe_vaga") return { data: { ...detalhe, origem: "chamada_direta", estado: "publicada", posicoes_abertas: 1 }, response: new Response(null, { status: 200 }) };
      if (rota === "/rpc/meus_turnos") return { data: [{ id: TURNO, estado: "confirmada", vaga: { id: VAGA_ID } }], response: new Response(null, { status: 200 }) };
      return { data: [], response: new Response(null, { status: 200 }) };
    });
    const destino = await carregarVaga(argumentos(`https://frilabr.com/app/vagas/${VAGA_ID}`, true, { vagaId: VAGA_ID })).then(
      () => "ficou",
      (resposta: Response) => resposta.headers.get("Location"),
    );
    expect(destino).toBe(`/turnos/${TURNO}`);
  });

  it("oOHEhZjh (Lupa b): candidatura retirada mas turno confirmado na vaga aberta mostra escolhido e link Ver turno sem oferecer Candidatar-me", async () => {
    const TURNO = "turno-apos-retirada";
    api.GET.mockImplementation(async (rota: string) => {
      if (rota === "/rpc/detalhe_vaga") return { data: { ...detalhe, modo: "selecao", estado: "publicada", posicoes_abertas: 1 }, response: new Response(null, { status: 200 }) };
      if (rota === "/rpc/minhas_candidaturas") {
        return { data: [{ id: "c1", vaga: { id: VAGA_ID }, estado: "retirada", criada_em: "2026-12-20T12:00:00Z", turno_id: null }], response: new Response(null, { status: 200 }) };
      }
      if (rota === "/rpc/meus_turnos") return { data: [{ id: TURNO, estado: "confirmada", vaga: { id: VAGA_ID } }], response: new Response(null, { status: 200 }) };
      return { data: [], response: new Response(null, { status: 200 }) };
    });
    const loaderData = await carregarVaga(argumentos(`https://frilabr.com/app/vagas/${VAGA_ID}`, true, { vagaId: VAGA_ID }));
    const Tela = createRoutesStub([{ path: "/", Component: () => createElement(DetalheDaVaga as never, { loaderData } as never) }]);
    const html = renderToStaticMarkup(createElement(Tela, { initialEntries: ["/"] }));
    expect(html).toContain("Você foi escolhido para este turno.");
    expect(html).toContain(`/turnos/${TURNO}`);
    expect(html).not.toContain('name="intencao" value="candidatar"');
  });
});

describe("quantos lugares a vaga tem", () => {
  const html = (Componente: unknown, loaderData: unknown) => {
    const Stub = createRoutesStub([{ path: "/", Component: () => createElement(Componente as never, { loaderData } as never) }]);
    return renderToStaticMarkup(createElement(Stub, { initialEntries: ["/"] }));
  };

  it.each([
    [1, "1 lugar · "],
    [3, "3 lugares · "],
    [0, null],
  ])("na lista, com %i", async (abertas, texto) => {
    api.GET.mockResolvedValueOnce({ data: [{ ...naLista, posicoes_abertas: abertas }], response: new Response(null, { status: 200 }) });
    const pagina = html(Vagas, await carregarVagas(argumentos("https://frilabr.com/app/vagas")));
    expect(pagina).not.toContain("lugar(es)");
    if (texto) expect(pagina).toContain(texto);
    else expect(pagina).not.toMatch(/\d+ lugar/);
  });

  it.each([
    [1, " · 1 lugar<"],
    [0, null],
  ])("no detalhe, com %i", async (abertas, texto) => {
    api.GET.mockImplementation(async (rota: string) => ({
      data: rota === "/rpc/detalhe_vaga" ? { ...detalhe, posicoes_abertas: abertas } : [],
      response: new Response(null, { status: 200 }),
    }));
    const pagina = html(DetalheDaVaga, await carregarVaga(argumentos(`https://frilabr.com/app/vagas/${VAGA_ID}`, true, { vagaId: VAGA_ID })));
    expect(pagina).not.toContain("lugar(es)");
    if (texto) expect(pagina).toContain(texto);
    else expect(pagina).not.toMatch(/\d+ lugar/);
  });
});

describe("filtro por função", () => {
  const FUNCAO = "0a1b2c3d-0000-4000-8000-00000000f001";
  const grupos = [{ categoria: "Salão", funcoes: [{ id: FUNCAO, nome: "Garçom", categoria: "Salão" }] }];
  const desenhar = (mudancas: Record<string, unknown>) => {
    const loaderData = { estado: "ok", vagas: [], filtros: { funcaoId: null, data: null, distanciaMaxKm: null, deslocamento: 0 }, grupos, proximo: null, ...mudancas };
    const Stub = createRoutesStub([{ id: "tela", path: "*", Component: () => createElement(Vagas as never, { loaderData } as never) }]);
    return renderToStaticMarkup(createElement(Stub, { initialEntries: ["/vagas"], hydrationData: { loaderData: { tela: loaderData } } }));
  };
  const filtrada = { funcaoId: FUNCAO, data: null, distanciaMaxKm: null, deslocamento: 30 };

  it("mostra as funções do catálogo, com 'Qualquer função' primeiro", () => {
    const html = desenhar({});
    expect(html).toMatch(/<select id="funcao" name="funcao"[^>]*><option value=""[^>]*>Qualquer função<\/option><optgroup label="Salão"><option value="0a1b2c3d[^"]*">Garçom</);
    expect(html).not.toContain("Limpar filtros");
  });

  it("com a função escolhida: fica marcada, dá para limpar e a paginação a leva", () => {
    const html = desenhar({ filtros: filtrada, proximo: 60 });
    expect(html).toContain(`<option value="${FUNCAO}" selected="">`);
    expect(html).toContain("Limpar filtros");
    expect(html).toContain(`href="/vagas?funcao=${FUNCAO}&amp;deslocamento=60"`);
    expect(html).toContain(`href="/vagas?funcao=${FUNCAO}"`);
  });

  it("quando os filtros mudam sem recarregar (Limpar filtros), os campos são montados de novo", async () => {
    const { janela: navegador, documento, corpo } = criarJanela("https://frilabr.com/app/vagas", () => {});
    vi.stubGlobal("window", navegador);
    vi.stubGlobal("document", documento);
    vi.stubGlobal("HTMLIFrameElement", navegador.HTMLIFrameElement);
    vi.stubGlobal("IS_REACT_ACT_ENVIRONMENT", true);
    // Só a função aplicada: o dia e a distância podem ter sido mexidos sem aplicar, e também voltam.
    const com = { funcaoId: FUNCAO, data: null, distanciaMaxKm: null, deslocamento: 0 };
    const ler = (url: string) => ({ estado: "ok", vagas: [], filtros: new URL(url).searchParams.size ? com : { funcaoId: null, data: null, distanciaMaxKm: null, deslocamento: 0 }, grupos, proximo: null });
    function Montada() {
      return createElement(Vagas as never, { loaderData: useLoaderData() } as never);
    }
    const roteador = createMemoryRouter([{ path: "/vagas", element: createElement(Montada), loader: ({ request }) => ler(request.url) }], { initialEntries: ["/vagas?funcao=1"] });
    const { createRoot } = await import("react-dom/client");
    const raiz = createRoot(corpo as unknown as Element);
    await act(async () => raiz.render(createElement(RouterProvider, { router: roteador })));
    type No = { todos: (nome: string) => unknown[] };
    const campos = () => [...(corpo as unknown as No).todos("SELECT"), ...(corpo as unknown as No).todos("INPUT")];
    const antes = campos();
    expect(antes).toHaveLength(3);
    await act(async () => void (await roteador.navigate("/vagas")));
    for (const [indice, campo] of campos().entries()) expect(campo, String(indice)).not.toBe(antes[indice]);
    await act(async () => raiz.unmount());
    roteador.dispose();
    vi.unstubAllGlobals();
  });

  it("sem o catálogo, a lista continua e o filtro que valia segue no formulário", () => {
    const html = desenhar({ filtros: filtrada, grupos: [] });
    expect(html).not.toContain('<select id="funcao"');
    expect(html).toContain(`<input type="hidden" name="funcao" value="${FUNCAO}"/>`);
    expect(desenhar({ grupos: [] })).not.toContain('name="funcao"');
  });
});
