/**
 * D15: a vaga que nasce de uma chamada aparecia em "Abertas", como uma vaga anunciada, e a casa esperava por gente que
 * não a vê. Aqui o painel e o detalhe dizem que ela é só por chamada, o que houve, e deixam publicar para todos.
 */
import { createElement } from "react";
import { renderToStaticMarkup } from "react-dom/server";
import { createRoutesStub } from "react-router";
import { beforeEach, describe, expect, it, vi } from "vitest";

import Painel, { loader as carregarPainel } from "../app/rotas/contratante/painel";
import VagaDaCasa, { action as agirNaVaga, loader as carregarVaga } from "../app/rotas/contratante/vaga";
import { contratanteChamadas } from "../app/textos/contratante-chamadas";
import { textos } from "../app/textos/pt-BR";
import { argumentos, CASA, CHAVE, ok, recusa, redirecionamento } from "./contratante-apoio";

const api = vi.hoisted(() => ({ GET: vi.fn(), POST: vi.fn() }));
vi.mock("../app/servidor/deste-ambiente", () => ({ pararDeProcurarLigado: () => false, apiDoUsuario: () => api, profissionaisDaCasaLigado: () => false }));

const DIRETA = "b027f000-0000-4000-8000-0000000000d1";
const ANUNCIADA = "b027f000-0000-4000-8000-0000000000d2";
const EXPLICACAO = textos.contratante.painel.porChamada.explicacao;
const vaga = (id: string, origem?: string, estado = "publicada") => ({
  vaga: { id, origem, funcao: "garçom", local: "Rua Sintética, 1", regiao_administrativa: "Plano Piloto", inicio_em: "2099-11-21T21:00:00Z", fim_em: "2099-11-22T01:00:00Z", valor_centavos: 15000 },
  modo: "urgencia",
  estado,
  oculta: false,
  alerta_vaga_vazia: false,
  candidatos_pendentes: 0,
  posicoes: [{ id: "p", estado: "aberta", profissional: null, turno_id: null, verificacao: null, em_atraso: false, a_caminho_em: null }],
});
const chamada = (estado: string, nome = "Ana Sintética", vaga_id = DIRETA) => ({ id: crypto.randomUUID(), vaga_id, estado, outra_parte: { nome } });

function servidor(vagas: unknown[], chamadas: unknown) {
  const respostas: Record<string, unknown> = {
    "/rpc/meus_estabelecimentos": ok([{ id: CASA, nome: "Bar Sintético", papel: "administrador" }]),
    "/rpc/painel_estabelecimento": ok({ estabelecimento_id: CASA, vagas, checkins_pendentes: [] }),
    "/rpc/minhas_chamadas": chamadas,
  };
  api.GET.mockImplementation(async (caminho: string) => respostas[caminho] ?? recusa(500));
}
const lista = (...itens: unknown[]) => ok({ itens, proximo_cursor: null });
const daVaga = (dados?: Record<string, string>) => ({ ...(argumentos(`/painel/vagas/${DIRETA}?casa=${CASA}`, dados) as object), params: { vagaId: DIRETA } }) as never;

/** O texto da tela, com o que o loader leu. */
async function tela(qual: "painel" | "vaga", actionData?: unknown) {
  const loaderData = qual === "painel" ? await carregarPainel(argumentos("/painel")) : await carregarVaga(daVaga());
  const Stub = createRoutesStub([{ path: "/", Component: () => createElement((qual === "painel" ? Painel : VagaDaCasa) as never, { loaderData, actionData } as never) }]);
  return renderToStaticMarkup(createElement(Stub, { initialEntries: ["/"] }));
}
const titulos = (html: string) => [...html.matchAll(/<h2[^>]*>(.*?)<\/h2>/g)].map((m) => String(m[1]).replace(/<!-- -->/g, ""));

beforeEach(() => {
  api.GET.mockReset();
  api.POST.mockReset();
});

it("no painel, a vaga por chamada sai de 'Abertas' e diz que a pessoa recusou", async () => {
  servidor([vaga(DIRETA, "chamada_direta"), vaga(ANUNCIADA, "publicacao")], lista(chamada("recusada"), chamada("aceita", "Outra Pessoa", ANUNCIADA)));
  const html = await tela("painel");
  expect(titulos(html)).toEqual(["Abertas (1)", "Só por chamada (1)"]);
  expect(html).toContain("Chamada direta");
  expect(html).toContain("Ana Sintética recusou a chamada.");
  expect(html).not.toContain("Outra Pessoa");
});

it.each([
  [[chamada("aberta"), chamada("aberta", "Bia Sintética"), chamada("recusada", "Caio Sintético")], "Esperando a resposta de Ana Sintética e Bia Sintética."],
  [[chamada("expirada"), chamada("recusada", "Bia Sintética")], "Ana Sintética não respondeu a tempo."],
  [[chamada("cancelada")], "A chamada para Ana Sintética foi cancelada."],
  // Aceitou e depois excluiu a conta; ou a chamada já ficou para trás na lista.
  [[chamada("aceita")], "Ninguém confirmado."],
  [[], "Ninguém confirmado."],
])("na vaga, diz em que pé está a chamada e oferece publicar para todos (%#)", async (chamadas, frase) => {
  servidor([vaga(DIRETA, "chamada_direta")], lista(...chamadas));
  const html = await tela("vaga");
  expect(titulos(html)[0]).toBe(frase);
  expect(html).toContain(frase.startsWith("Esperando") ? EXPLICACAO : "Ninguém está vendo esta vaga. Chame outra pessoa ou publique para todos.");
  expect(html).toContain("Publicar para todos</button>");
  expect(html).toContain(`/casa/chamadas?casa=${CASA}`);
  expect(html).not.toContain("Aberta · Urgência");
});

it("sem conseguir ler as chamadas, o painel e a vaga abrem do mesmo jeito", async () => {
  servidor([vaga(DIRETA, "chamada_direta")], recusa(403, "sem_permissao", "recurso_desligado"));
  expect(await tela("painel")).toContain("Ninguém confirmado.");
  expect(await tela("vaga")).toContain(EXPLICACAO);
});

it("vaga anunciada, vaga sem origem e vaga por chamada já completa ficam como eram, sem consultar as chamadas", async () => {
  servidor([vaga(ANUNCIADA, "publicacao"), vaga("v3"), vaga(DIRETA, "chamada_direta", "preenchida")], lista());
  expect(titulos(await tela("painel"))).toEqual(["Abertas (2)", "Completas (1)"]);
  const html = await tela("vaga");
  expect(html).toContain("Completa · Urgência");
  expect(html).not.toContain(EXPLICACAO);
  expect(api.GET.mock.calls.some(([caminho]) => caminho === "/rpc/minhas_chamadas")).toBe(false);
});

it("publicar para todos leva a vaga da chamada; a recusa volta com a mesma chave", async () => {
  api.POST.mockResolvedValueOnce(ok({ id: ANUNCIADA }));
  expect(await redirecionamento(agirNaVaga(daVaga({ intencao: "publicar", casa: CASA, chave: CHAVE })))).toBe(`/painel?casa=${CASA}&publicada=1`);
  expect(api.POST.mock.calls[0]).toMatchObject(["/rpc/publicar_a_partir_da_chamada", { body: { vaga_id: DIRETA, chave: CHAVE } }]);
  api.POST.mockResolvedValueOnce(recusa(409, "vaga_encerrada"));
  const resposta = await agirNaVaga(daVaga({ intencao: "publicar", casa: CASA, chave: CHAVE }));
  expect(resposta).toEqual({ erro: contratanteChamadas.erros.vaga_encerrada, onde: "publicar", chave: CHAVE });
  servidor([vaga(DIRETA, "chamada_direta")], lista(chamada("recusada")));
  const html = await tela("vaga", resposta);
  expect(html).toContain(contratanteChamadas.erros.vaga_encerrada);
  expect(html).toContain(`name="chave" value="${CHAVE}"`);
});

it("a chamada antiga é achada nas páginas seguintes, sem ler além do que precisa", async () => {
  const pagina = (cursor: string | null, ...itens: unknown[]) => ok({ itens, proximo_cursor: cursor });
  const deOutra = chamada("aceita", "Outra Pessoa", ANUNCIADA);
  const lidas = () => api.GET.mock.calls.filter(([caminho, opcoes]) => caminho === "/rpc/minhas_chamadas" && !opcoes.params.query.estado).map(([, opcoes]) => opcoes.params.query.cursor ?? null);
  const abrir = async (paginas: Record<string, unknown>) => {
    servidor([vaga(DIRETA, "chamada_direta")], null);
    const resto = api.GET.getMockImplementation();
    api.GET.mockClear().mockImplementation(async (caminho: string, opcoes: { params: { query: { cursor?: string } } }) => (caminho === "/rpc/minhas_chamadas" ? paginas[opcoes.params.query.cursor ?? "1"] : resto?.(caminho)));
    return tela("painel");
  };
  // Há mais abertas do que cabe numa página: achar a recusa não basta, a lista geral vai até o fim.
  expect(await abrir({ 1: pagina("2", deOutra), 2: pagina("3", chamada("recusada")), 3: pagina(null) })).toContain("Ana Sintética recusou a chamada.");
  expect(lidas()).toEqual([null, "2", "3"]);
  // Conta com muitas chamadas: para na terceira página com o que há para ler ainda por vir, e não afirma nada.
  const noLimite = await abrir({ 1: pagina("2", deOutra), 2: pagina("3", deOutra), 3: pagina("4", deOutra), 4: pagina(null, chamada("recusada")) });
  expect(noLimite).toContain(textos.contratante.painel.porChamada.naoConferidas);
  expect(noLimite).not.toContain("Ninguém confirmado.");
  expect(lidas()).toEqual([null, "2", "3"]);
  // Há mais abertas do que cabe numa página e a seguinte falha, sem chegar à vaga: não dá para afirmar nada dela.
  expect(await abrir({ 1: pagina("2", deOutra), 2: recusa(500) })).toContain(textos.contratante.painel.porChamada.naoConferidas);
});

it("a menos de 1 hora do fim, o servidor recusaria: sem o botão, e o resto continua", async () => {
  const minutos = (m: number) => new Date(Date.now() + m * 60_000).toISOString();
  for (const [restam, tem] of [[61, true], [59, false], [-600, false]] as const) {
    const base = vaga(DIRETA, "chamada_direta");
    servidor([{ ...base, vaga: { ...base.vaga, inicio_em: minutos(restam - 240), fim_em: minutos(restam) } }], lista(chamada("recusada")));
    const html = await tela("vaga");
    expect(html.includes("Publicar para todos</button>"), `${restam} min`).toBe(tem);
    expect(html).toContain("Ana Sintética recusou a chamada.");
    expect(html).toContain(`/casa/chamadas?casa=${CASA}`);
  }
});

/** D30: quem aceitou a chamada saiu, e o lugar reabriu numa vaga que ninguém mais vê. */
const saiu = (causa: string) => {
  const base = vaga(DIRETA, "chamada_direta");
  const cancelado = { ...base.posicoes[0], id: "c", estado: "cancelada", profissional: { nome: "Ana Sintética" }, turno_id: CHAVE, cancelamento: { causa, falta: false, motivo: "Texto livre", cancelada_em: "2099-11-10T12:00:00Z" } };
  return { ...base, posicoes: [cancelado, ...base.posicoes] };
};
const enviadaEm = (estado: string, criada_em: string, nome = "Bia Sintética") => ({ ...chamada(estado, nome), criada_em });

it.each([
  ["profissional", "A pessoa saiu do turno."],
  ["outro", "Posição cancelada."],
  ["estabelecimento", "A casa tirou a pessoa deste turno."],
  ["reabertura_por_atraso", "A pessoa não chegou, e a casa reabriu a vaga."],
  ["no_show_sem_checkin", "A pessoa não registrou a chegada."],
])("quem aceitou saiu (%s): o painel e a vaga dizem isso, com as duas saídas", async (causa, frase) => {
  servidor([saiu(causa)], lista(chamada("aceita")));
  expect(await tela("painel")).toContain(frase);
  const html = await tela("vaga");
  expect(titulos(html)[0]).toBe(frase);
  expect(html).toContain("Ninguém está vendo esta vaga. Chame outra pessoa ou publique para todos.");
  expect(html).toContain("Publicar para todos</button>");
  expect(html).toContain(`href="/casa/busca?casa=${CASA}&amp;vaga=${DIRETA}"`);
});

it("vale o que houve por último: a chamada aberta, ou a respondida depois da saída, passa na frente", async () => {
  const frase = async (...chamadas: unknown[]) => {
    servidor([saiu("profissional")], lista(...chamadas));
    return titulos(await tela("vaga"))[0];
  };
  expect(await frase(enviadaEm("aberta", "2099-11-11T12:00:00Z"), chamada("aceita"))).toBe("Esperando a resposta de Bia Sintética.");
  expect(await frase(enviadaEm("recusada", "2099-11-11T12:00:00Z"), chamada("aceita"))).toBe("Bia Sintética recusou a chamada.");
  expect(await frase(enviadaEm("recusada", "2099-11-09T12:00:00Z"), chamada("aceita"))).toBe("A pessoa saiu do turno.");
});

it("sem conseguir ler as chamadas, conta quem saiu mas não afirma que ninguém vê a vaga", async () => {
  servidor([saiu("profissional")], recusa(500));
  for (const qual of ["painel", "vaga"] as const) {
    const html = await tela(qual);
    expect(html).toContain("A pessoa saiu do turno.");
    expect(html).not.toContain("Ninguém está vendo");
  }
});

it.each([
  [121, 240, "Chame outra pessoa ou publique para todos.", true, true],
  [119, 240, "Publique para todos: já não dá tempo de chamar outra pessoa.", false, true],
  [-200, 240, "já não dá tempo de chamar nem de publicar.", false, false],
  // Turno de 45 minutos que ainda não começou: o servidor aceita publicar.
  [10, 45, "Publique para todos: já não dá tempo de chamar outra pessoa.", false, true],
])("a %i min do início: a vaga e o painel só mandam fazer o que o servidor aceita", async (faltam, dura, frase, chama, publica) => {
  const base = saiu("profissional");
  const instante = (m: number) => new Date(Date.now() + m * 60_000).toISOString();
  servidor([{ ...base, vaga: { ...base.vaga, inicio_em: instante(faltam), fim_em: instante(faltam + dura) } }], lista());
  expect(await tela("painel")).toContain(frase);
  const html = await tela("vaga");
  expect(html).toContain(frase);
  expect(html).not.toContain(EXPLICACAO);
  expect(html.includes("/casa/busca")).toBe(chama);
  expect(html.includes("Publicar para todos</button>")).toBe(publica);
});

it("com 3 chamadas abertas, a vaga espera as respostas e não oferece chamar mais ninguém", async () => {
  const nomes = ["Ana Sintética", "Bia Sintética", "Caio Sintético"];
  servidor([vaga(DIRETA, "chamada_direta")], lista(...nomes.slice(0, 2).map((nome) => chamada("aberta", nome))));
  expect(await tela("vaga")).toContain(`/casa/busca?casa=${CASA}&amp;vaga=${DIRETA}`);
  servidor([vaga(DIRETA, "chamada_direta")], lista(...nomes.map((nome) => chamada("aberta", nome))));
  const html = await tela("vaga");
  expect(html).not.toContain("/casa/busca");
  expect(html).toContain("Esperando a resposta de Ana Sintética, Bia Sintética e Caio Sintético.");
  expect(html).toContain("Publicar para todos</button>");
});

it("chamada aberta que ficou numa página de trás: conta para o limite, e a tela não diz que ninguém vê a vaga", async () => {
  const nova = chamada("recusada", "Duda Sintética");
  const abertas = ["Ana Sintética", "Bia Sintética", "Caio Sintético"].map((nome) => chamada("aberta", nome));
  const abrir = async (esperando: unknown[], cursorDasAbertas: string | null = null) => {
    servidor([vaga(DIRETA, "chamada_direta")], null);
    const resto = api.GET.getMockImplementation();
    // A primeira página só tem a mais nova; as abertas vêm inteiras na leitura filtrada.
    api.GET.mockImplementation(async (caminho: string, opcoes: { params: { query: { estado?: string } } }) =>
      caminho !== "/rpc/minhas_chamadas" ? resto?.(caminho) : opcoes.params.query.estado === "aberta" ? ok({ itens: esperando, proximo_cursor: cursorDasAbertas }) : ok({ itens: [nova], proximo_cursor: "2" }),
    );
    return tela("vaga");
  };
  const cheia = await abrir(abertas);
  expect(titulos(cheia)[0]).toBe("Esperando a resposta de Ana Sintética, Bia Sintética e Caio Sintético.");
  expect(cheia).not.toMatch(/Ninguém está vendo|casa\/busca/);
  const comEspaco = await abrir(abertas.slice(0, 1));
  expect(titulos(comEspaco)[0]).toBe("Esperando a resposta de Ana Sintética.");
  expect(comEspaco).toContain("/casa/busca");
  expect(await abrir([])).toContain("Ninguém está vendo esta vaga.");
});

it("mais de 20 abertas na conta: a que só veio na lista geral continua valendo, sem contar ninguém duas vezes", async () => {
  const [ana, bia, caio] = ["Ana Sintética", "Bia Sintética", "Caio Sintético"].map((nome) => chamada("aberta", nome));
  const abrir = async (daLeituraDasAbertas: unknown[], daListaGeral: unknown[]) => {
    servidor([vaga(DIRETA, "chamada_direta")], null);
    const resto = api.GET.getMockImplementation();
    api.GET.mockImplementation(async (caminho: string, opcoes: { params: { query: { estado?: string } } }) =>
      caminho !== "/rpc/minhas_chamadas" ? resto?.(caminho) : opcoes.params.query.estado === "aberta" ? ok({ itens: daLeituraDasAbertas, proximo_cursor: "tem-mais" }) : lista(...daListaGeral),
    );
    return tela("vaga");
  };
  const antiga = await abrir([chamada("aberta", "Outra Pessoa", ANUNCIADA)], [chamada("recusada", "Duda Sintética"), ana]);
  expect(titulos(antiga)[0]).toBe("Esperando a resposta de Ana Sintética.");
  // Duas repetidas nas duas listas são duas, e ainda cabe mais uma; com a terceira, não.
  expect(await abrir([ana, bia], [ana, bia])).toContain("/casa/busca");
  const cheia = await abrir([ana, bia], [bia, caio]);
  expect(titulos(cheia)[0]).toBe("Esperando a resposta de Ana Sintética, Bia Sintética e Caio Sintético.");
  expect(cheia).not.toContain("/casa/busca");
});

it("chamada respondida entre as duas leituras: a lista geral ainda diz aberta, e vale a leitura das abertas, que veio inteira", async () => {
  const [ana, bia, caio] = ["Ana Sintética", "Bia Sintética", "Caio Sintético"].map((nome) => chamada("aberta", nome));
  const abrir = async (dasAbertas: unknown[] | null, proximo: string | null) => {
    servidor([vaga(DIRETA, "chamada_direta")], null);
    const resto = api.GET.getMockImplementation();
    api.GET.mockImplementation(async (caminho: string, opcoes: { params: { query: { estado?: string } } }) =>
      caminho !== "/rpc/minhas_chamadas" ? resto?.(caminho) : opcoes.params.query.estado !== "aberta" ? lista(ana, bia, caio) : dasAbertas ? ok({ itens: dasAbertas, proximo_cursor: proximo }) : recusa(500),
    );
    return tela("vaga");
  };
  const umaRespondeu = await abrir([ana, bia], null);
  expect(titulos(umaRespondeu)[0]).toBe("Esperando a resposta de Ana Sintética e Bia Sintética.");
  expect(umaRespondeu).toContain("/casa/busca");
  expect(await abrir([], null)).not.toContain("Esperando a resposta");
  // Leitura das abertas incompleta ou perdida: a lista geral continua valendo.
  for (const cheia of [await abrir([ana, bia], "tem-mais"), await abrir(null, null)]) {
    expect(titulos(cheia)[0]).toBe("Esperando a resposta de Ana Sintética, Bia Sintética e Caio Sintético.");
    expect(cheia).not.toContain("/casa/busca");
  }
});

/** A leitura das abertas e a lista geral são chamadas separadas: cada uma com a sua resposta. */
function servidorDasChamadas(vagas: unknown[], abertas: unknown, geral: unknown) {
  servidor(vagas, geral);
  const resto = api.GET.getMockImplementation() as (caminho: string) => Promise<unknown>;
  api.GET.mockImplementation(async (caminho: string, opcoes?: { params?: { query?: { estado?: string } } }) =>
    caminho === "/rpc/minhas_chamadas" && opcoes?.params?.query?.estado === "aberta" ? abertas : resto(caminho),
  );
}

it.each(["painel", "vaga"] as const)("com as chamadas sem leitura, %s diz que não conferiu, oferece ler de novo e não oferece chamar", async (qual) => {
  servidor([vaga(DIRETA, "chamada_direta")], recusa(500));
  const html = await tela(qual);
  expect(html).toContain(textos.contratante.painel.porChamada.naoConferidas);
  expect(html).toContain("Tentar de novo");
  expect(html).not.toContain("Ninguém confirmado.");
  expect(html).not.toContain("Ninguém está vendo");
  // O link da vaga para chamar; o do topo do painel, para buscar profissionais, continua.
  expect(html).not.toContain(`vaga=${DIRETA}&amp;`);
  expect(html).not.toContain(`&amp;vaga=${DIRETA}`);
  // O que só depende das datas continua.
  if (qual === "vaga") expect(html).toContain("Publicar para todos</button>");
  if (qual === "painel") expect(html).toContain(contratanteChamadas.erros.carregar);
});

it("com quem saiu e as chamadas sem leitura, o aviso vem antes da saída, com ler de novo", async () => {
  servidor([saiu("profissional")], recusa(500));
  const html = await tela("vaga");
  expect(titulos(html)[0]).toBe(textos.contratante.painel.porChamada.naoConferidas);
  expect(html.indexOf("A pessoa saiu do turno.")).toBeGreaterThan(html.indexOf(textos.contratante.painel.porChamada.naoConferidas));
  expect(html).toContain("Tentar de novo");
  expect(html).not.toContain("/casa/busca");
});

it.each([
  ["só a lista geral falha", lista(), recusa(500)],
  ["só a leitura das abertas falha", recusa(500), lista()],
])("quando %s, a outra basta para conferir", async (_qual, abertas, geral) => {
  servidorDasChamadas([vaga(DIRETA, "chamada_direta")], abertas, geral);
  const html = await tela("vaga");
  expect(titulos(html)[0]).toBe("Ninguém confirmado.");
  expect(html).toContain("/casa/busca");
  expect(html).not.toContain("Tentar de novo");
});

/** Achar uma chamada da vaga não prova que se leu tudo: pode haver três abertas numa página que não veio. */
describe("sem saber quantas chamadas esperam resposta, não se oferece chamar", () => {
  const pagina = (cursor: string | null, ...itens: unknown[]) => ok({ itens, proximo_cursor: cursor });
  const t = textos.contratante.painel.porChamada;
  const desligado = recusa(403, "sem_permissao", "recurso_desligado");
  const tresAbertas = [chamada("aberta", "Bia Sintética"), chamada("aberta", "Caio Sintético"), chamada("aberta", "Dora Sintética")];
  /** As abertas com uma resposta; a lista geral, uma por página. */
  function paginado(abertas: unknown, gerais: Record<string, unknown>) {
    servidor([vaga(DIRETA, "chamada_direta")], null);
    const resto = api.GET.getMockImplementation() as (caminho: string) => Promise<unknown>;
    api.GET.mockImplementation(async (caminho: string, opcoes?: { params?: { query?: { estado?: string; cursor?: string } } }) => {
      if (caminho !== "/rpc/minhas_chamadas") return resto(caminho);
      return opcoes?.params?.query?.estado === "aberta" ? abertas : gerais[opcoes?.params?.query?.cursor ?? "1"];
    });
  }
  const paginasLidas = () => api.GET.mock.calls.filter(([caminho, opcoes]) => caminho === "/rpc/minhas_chamadas" && !opcoes.params.query.estado).length;

  it("as abertas falham e a primeira página só traz uma recusa: segue até as três abertas", async () => {
    paginado(recusa(500), { 1: pagina("2", chamada("recusada")), 2: pagina(null, ...tresAbertas) });
    const html = await tela("vaga");
    expect(paginasLidas()).toBe(2);
    expect(titulos(html)[0]).toBe("Esperando a resposta de Bia Sintética, Caio Sintético e Dora Sintética.");
    expect(html).not.toContain("/casa/busca");
  });

  it.each<[string, unknown, Record<string, unknown>, string]>([
    ["a geral só traz uma das três e o resto não chega", recusa(500), { 1: pagina("2", chamada("aberta", "Bia Sintética")), 2: recusa(500) }, "Esperando a resposta de Bia Sintética."],
    ["a geral traz uma recusa e a página seguinte falha", recusa(500), { 1: pagina("2", chamada("recusada")), 2: recusa(500) }, "Ana Sintética recusou a chamada."],
    ["há mais abertas do que cabe na página e a geral falha depois", pagina("x", chamada("aberta", "Bia Sintética")), { 1: pagina("2", chamada("recusada")), 2: recusa(500) }, "Esperando a resposta de Bia Sintética."],
    ["as três páginas acabam com cursor", recusa(500), { 1: pagina("2", chamada("recusada")), 2: pagina("3"), 3: pagina("4") }, "Ana Sintética recusou a chamada."],
    ["as abertas dizem desligado e a geral falha", desligado, { 1: recusa(500) }, ""],
  ])("%s: o aviso vem antes do histórico, sem chamar", async (_caso, abertas, gerais, historico) => {
    for (const qual of ["painel", "vaga"] as const) {
      paginado(abertas, gerais);
      const html = await tela(qual);
      expect(html).toContain(t.naoConferidas);
      expect(html).toContain("Tentar de novo");
      expect(html).not.toContain("Ninguém está vendo");
      expect(html).not.toContain("Ninguém confirmado.");
      expect(html).not.toContain(`vaga=${DIRETA}&amp;`);
      expect(html).not.toContain(`&amp;vaga=${DIRETA}`);
      if (historico) expect(html.indexOf(historico)).toBeGreaterThan(html.indexOf(t.naoConferidas));
    }
  });

  it("as abertas falham, mas a geral é lida inteira: há prova, e a tela segue normal", async () => {
    paginado(recusa(500), { 1: pagina("2", chamada("recusada")), 2: pagina(null) });
    const html = await tela("vaga");
    expect(titulos(html)[0]).toBe("Ana Sintética recusou a chamada.");
    expect(html).toContain("/casa/busca");
    expect(html).not.toContain(t.naoConferidas);
  });

  it("com as duas leituras desligadas, fica como era", async () => {
    paginado(desligado, { 1: desligado });
    const html = await tela("painel");
    expect(html).toContain("Ninguém confirmado.");
    expect(html).not.toContain("Tentar de novo");
  });
});
