/** A tela "Profissionais" da casa: contas por pessoa, filtros, ordem, chave, conta encerrada, bloqueio e volume. Dados sintéticos. */
import { createElement } from "react";
import { renderToStaticMarkup } from "react-dom/server";
import { createStaticHandler, createStaticRouter, StaticRouterProvider } from "react-router";
import { beforeEach, describe, expect, it, vi } from "vitest";

import Painel, { loader as carregarPainel } from "../app/rotas/contratante/painel";
import Tela, { loader } from "../app/rotas/contratante/profissionais";
import { filtrarEOrdenar, lerFiltros } from "../app/rotas/contratante/profissionais-filtros";
import { caminhoDeVolta } from "../app/servidor/contratante/perfil-profissional";
import { somarPorProfissional } from "../app/servidor/contratante/profissionais";
import type { TurnoDaCasa } from "../app/servidor/contratante/turno/turnos";
import { contratanteProfissionais } from "../app/textos/contratante-profissionais";
import textoDoWrangler from "../wrangler.jsonc?raw";
import { argumentos, CASA, ok, OUTRA_CASA, recusa, redirecionamento } from "./contratante-apoio";

const t = contratanteProfissionais;
const api = vi.hoisted(() => ({ GET: vi.fn(), POST: vi.fn() }));
const chave = vi.hoisted(() => ({ ligada: true }));
vi.mock("../app/servidor/deste-ambiente", () => ({ apiDoUsuario: () => api, profissionaisDaCasaLigado: () => chave.ligada }));

const AGORA = new Date("2026-12-24T12:00:00Z");
const id = (n: number) => `5d1c2b3a-4e5f-4a6b-8c7d-${String(n).padStart(12, "0")}`;
const [ANA, BIA, CAIO, DUDA, ELI, FABI] = [1, 2, 3, 4, 5, 6].map(id) as [string, string, string, string, string, string];
const PESSOAS: Record<string, { nome: string; funcoes: string[] }> = {
  [ANA]: { nome: "Ana Fictícia", funcoes: ["Garçom"] },
  [BIA]: { nome: "Bia Fictícia", funcoes: ["Barista", "Garçom"] },
  [CAIO]: { nome: "Caio Fictício", funcoes: ["Cozinheiro"] },
  [DUDA]: { nome: "Conta encerrada", funcoes: [] },
  [ELI]: { nome: "Éli Fictício", funcoes: ["Barista"] },
  [FABI]: { nome: "Fabi Fictícia", funcoes: ["Garçom"] },
};

type Extra = { funcao?: string; falta?: boolean; resposta?: boolean; respondidaEm?: string };
let contador = 0;
/** O turno como `privado.turno_em_json` devolve hoje (develop do backend). */
function turno(pessoa: string, estado: "confirmada" | "cumprida" | "cancelada", inicio: string, extra: Extra = {}): TurnoDaCasa {
  const n = ++contador;
  const fim = new Date(Date.parse(inicio) + 5 * 3_600_000).toISOString();
  return {
    id: id(1000 + n), posicao_id: id(5000 + n), confirmado_em: inicio, estado,
    vaga: { id: id(9000 + n), origem: "publicacao", funcao: extra.funcao ?? "Garçom", local: "Rua Fictícia, 1", regiao_administrativa: "Plano Piloto", ponto: null, inicio_em: inicio, fim_em: fim, valor_centavos: 15000 },
    contraparte: { id: pessoa, tipo: "profissional", ...PESSOAS[pessoa], reputacao: { positivas: 0, total: 0, taxa_comparecimento: null, turnos_realizados: 0, turnos_considerados: 0 } },
    contato_visivel_ate: null, a_caminho_em: null, checkin_em: null, checkin_tipo: null, checkin_distancia_m: null, checkin_confirmado_em: null,
    checkout_em: null, checkout_distancia_m: null, verificacao: estado === "cumprida" ? "verificado" : "pendente", valor_acordado_centavos: 15000, pode_avaliar: false,
    avaliacao: extra.resposta === undefined ? null : { turno_id: id(1000 + n), resposta: extra.resposta, criada_em: extra.respondidaEm ?? fim },
    cancelamento: estado === "cancelada" ? { causa: extra.falta ? "no_show_sem_checkin" : "estabelecimento", falta: extra.falta ?? false, cancelada_em: inicio } : null,
  } as TurnoDaCasa;
}

/** Cinco pessoas na lista (Fabi só teve turno cancelado pela casa). */
const HISTORICO = [
  turno(ANA, "confirmada", "2026-12-26T22:00:00Z"),
  turno(ANA, "confirmada", "2026-12-31T22:00:00Z"),
  turno(ANA, "cumprida", "2026-12-20T22:00:00Z", { resposta: true }),
  turno(ANA, "cumprida", "2026-11-10T22:00:00Z", { resposta: false }),
  turno(ANA, "cumprida", "2026-10-10T22:00:00Z", { resposta: true, funcao: "Barista" }),
  turno(ANA, "cancelada", "2026-10-01T22:00:00Z"),
  turno(BIA, "cumprida", "2026-12-22T22:00:00Z", { funcao: "Barista" }),
  turno(BIA, "cancelada", "2026-12-01T22:00:00Z", { falta: true }),
  turno(BIA, "cancelada", "2026-11-01T22:00:00Z", { falta: true }),
  turno(CAIO, "cancelada", "2026-12-15T22:00:00Z", { falta: true, funcao: "Cozinheiro" }),
  turno(DUDA, "cumprida", "2026-09-10T22:00:00Z", { resposta: false }),
  turno(ELI, "cumprida", "2026-12-23T01:30:00Z", { resposta: true, funcao: "Barista" }),
  turno(FABI, "cancelada", "2026-12-05T22:00:00Z"),
];
const somar = (equipe: Set<string> | null = new Set([ANA]), bloqueados: Set<string> | null = new Set([ELI])) => somarPorProfissional(HISTORICO, equipe, bloqueados, AGORA);
const linha = (pessoa: string, linhas = somar()) => linhas.find((l) => l.id === pessoa);

const casas = [
  { id: CASA, nome: "Bar Fictício", papel: "operador" },
  { id: OUTRA_CASA, nome: "Buffet Fictício", papel: "administrador" },
];
function servidor(respostas: Record<string, unknown> = {}) {
  const todas: Record<string, unknown> = {
    "/rpc/meus_estabelecimentos": ok(casas),
    "/rpc/meus_turnos": ok(HISTORICO),
    "/rpc/equipe_de_confianca": ok([{ id: ANA, tipo: "profissional", ...PESSOAS[ANA] }]),
    "/rpc/listar_bloqueios": ok([{ alvo_tipo: "profissional", alvo_id: ELI, nome: "Éli Fictício", criado_em: "2026-12-23T12:00:00Z" }]),
    "/rpc/painel_estabelecimento": ok({ estabelecimento_id: CASA, vagas: [], checkins_pendentes: [] }),
    ...respostas,
  };
  api.GET.mockImplementation(async (caminho: string) => todas[caminho] ?? recusa(500));
}

/** O HTML que o servidor manda, sem JavaScript nenhum no navegador. */
async function html(Componente: unknown, dados: unknown, caminho: string) {
  const rota = { id: "tela", path: "*", Component: () => createElement(Componente as never, { loaderData: dados } as never) };
  const handler = createStaticHandler([rota]);
  const contexto = await handler.query(new Request(`https://frilabr.com${caminho}`));
  if (contexto instanceof Response) throw contexto;
  return renderToStaticMarkup(createElement(StaticRouterProvider, { router: createStaticRouter(handler.dataRoutes, contexto), context: contexto, hydrate: false }));
}
const tela = async (busca = "") => html(Tela, await loader(argumentos(`/casa/profissionais?casa=${CASA}${busca}`)), `/casa/profissionais?casa=${CASA}${busca}`);
const naTabela = (pagina: string) => [...pagina.matchAll(/<th scope="row"[^>]*>(.*?)<\/th>/g)].map((m) => (m[1] ?? "").replace(/<[^>]+>/g, ""));

beforeEach(() => {
  api.GET.mockReset();
  chave.ligada = true;
  vi.useFakeTimers({ now: AGORA, toFake: ["Date"] });
  servidor();
});

describe("profissionais da casa: as contas de cada pessoa", () => {
  it("cumpridos, último turno, próximos e avaliação batem com a lista de turnos", () => {
    expect(linha(ANA)).toMatchObject({
      nome: "Ana Fictícia", cumpridos: 3, faltas: 0, naEquipe: true, temPerfil: true,
      funcoes: ["Barista", "Garçom"],
      ultimo: { dia: "20/12/2026", funcao: "Garçom" },
      chamaria: { resposta: true, positivas: 2, total: 3 },
      proximos: { total: 2 },
    });
    expect(linha(ANA)?.proximos?.periodo).toContain("26/12");
  });

  it("a data do último turno é a de Brasília, não a de Londres", () => {
    expect(linha(ELI)?.ultimo?.dia).toBe("22/12/2026");
  });

  it("falta só conta quando o servidor marcou; faltar não vira turno cumprido", () => {
    expect(linha(BIA)).toMatchObject({ cumpridos: 1, faltas: 2, chamaria: null, proximos: null, naEquipe: false });
    expect(linha(CAIO)).toMatchObject({ cumpridos: 0, faltas: 1, ultimo: null });
  });

  it("cancelado sem falta não soma nada, e quem só teve isso não aparece", () => {
    expect(linha(ANA)?.faltas).toBe(0);
    expect(linha(FABI)).toBeUndefined();
    expect(somar()).toHaveLength(5);
  });

  it("vale a resposta mais recente da casa, pela data da resposta", () => {
    const linhas = somarPorProfissional(
      [
        turno(BIA, "cumprida", "2026-12-20T22:00:00Z", { resposta: true, respondidaEm: "2026-12-21T10:00:00Z" }),
        turno(BIA, "cumprida", "2026-12-10T22:00:00Z", { resposta: false, respondidaEm: "2026-12-22T10:00:00Z" }),
      ],
      null, null, AGORA,
    );
    expect(linhas[0]?.chamaria).toEqual({ resposta: false, positivas: 1, total: 2 });
  });

  it("cumprido é só o que tem presença verificada, como no perfil; o resto que acabou aparece à parte", () => {
    const de = (estado: "confirmada" | "cumprida", inicio: string, verificacao: string, mudancas: Partial<TurnoDaCasa> = {}) => ({ ...turno(ANA, estado, inicio), verificacao, ...mudancas }) as TurnoDaCasa;
    const somarOs = (...turnos: TurnoDaCasa[]) => somarPorProfissional(turnos, null, null, AGORA)[0];
    expect(somarOs(de("cumprida", "2026-12-20T22:00:00Z", "verificado"), de("cumprida", "2026-12-23T22:00:00Z", "pendente"), de("cumprida", "2026-12-10T22:00:00Z", "nao_verificado"))).toMatchObject({
      cumpridos: 1, aguardando: 1, semPresenca: 1, ultimo: { dia: "20/12/2026" },
    });
    // Acabou há pouco e o agendador ainda não rodou: o estado segue "confirmada", mas o turno não some da tela.
    expect(somarOs(de("confirmada", "2026-12-24T06:00:00Z", "verificado"))).toMatchObject({ cumpridos: 1, aguardando: 0, emAndamento: null, proximos: null });
    expect(somarOs(de("confirmada", "2026-12-24T06:00:00Z", "pendente"))).toMatchObject({ cumpridos: 0, aguardando: 1, emAndamento: null, proximos: null });
    // Em andamento e futuro ainda não são contados, nem com a presença já verificada.
    expect(somarOs(de("confirmada", "2026-12-24T10:00:00Z", "verificado"), de("confirmada", "2026-12-26T10:00:00Z", "pendente"))).toMatchObject({ cumpridos: 0, aguardando: 0, semPresenca: 0 });
    // Saiu antes do fim com a presença verificada: já cumpriu.
    expect(somarOs(de("confirmada", "2026-12-24T10:00:00Z", "verificado", { checkout_em: "2026-12-24T11:30:00Z" }))).toMatchObject({ cumpridos: 1, emAndamento: null });
  });

  it("presença verificada e turno cancelado depois: conta como cumprido, como no perfil, e a pessoa aparece", () => {
    const cancelado = (verificacao: string) => ({ ...turno(FABI, "cancelada", "2026-12-20T22:00:00Z"), verificacao }) as TurnoDaCasa;
    expect(somarPorProfissional([cancelado("verificado")], null, null, AGORA)[0]).toMatchObject({ cumpridos: 1, aguardando: 0, semPresenca: 0, faltas: 0, ultimo: { dia: "20/12/2026" } });
    for (const verificacao of ["pendente", "nao_verificado"]) expect(somarPorProfissional([cancelado(verificacao)], null, null, AGORA)).toEqual([]);
  });

  it("a página mostra os turnos sem confirmação embaixo dos cumpridos", async () => {
    servidor({ "/rpc/meus_turnos": ok([{ ...turno(ANA, "cumprida", "2026-12-23T22:00:00Z"), verificacao: "pendente" }, { ...turno(ANA, "cumprida", "2026-12-10T22:00:00Z"), verificacao: "nao_verificado" }]) });
    const pagina = await tela();
    expect(pagina).toContain(t.aguardando.replace("{n}", "1"));
    expect(pagina).toContain(t.semPresenca.replace("{n}", "1"));
  });

  it("turnos e o resto estouram o prazo juntos: o servidor é que está lento, e dá para tentar de novo", async () => {
    api.GET.mockImplementation((async (rota: string) => {
      if (rota !== "/rpc/meus_estabelecimentos") throw new DOMException("prazo", "TimeoutError");
      return ok(casas);
    }) as never);
    const pagina = await tela();
    expect(pagina).toContain(t.erros.indisponivel);
    expect(pagina).toContain(t.tentarDeNovo);
    expect(pagina).not.toContain(t.erros.demorou);
  });

  it("histórico que estoura o prazo sozinho: diz que é grande e não oferece tentar de novo", async () => {
    const semTempo = async (rota: string) => {
      if (rota === "/rpc/meus_turnos") throw new DOMException("prazo", "TimeoutError");
      return rota === "/rpc/meus_estabelecimentos" ? ok(casas) : ok([]);
    };
    api.GET.mockImplementation(semTempo as never);
    const pagina = await tela();
    expect(pagina).toContain(t.erros.demorou);
    expect(pagina).not.toContain(t.tentarDeNovo);
    expect(pagina).not.toContain(t.vazioTitulo);
  });

  it("na página, em andamento só com a chegada registrada", async () => {
    const agora = turno(ANA, "confirmada", new Date(Date.now() - 3_600_000).toISOString());
    const comeco = (texto: string) => texto.split("{periodo}")[0] ?? "";
    servidor({ "/rpc/meus_turnos": ok([agora]) });
    const semChegada = await tela();
    expect(semChegada).toContain(comeco(t.semChegada));
    expect(semChegada).not.toContain(comeco(t.emAndamento));
    servidor({ "/rpc/meus_turnos": ok([{ ...agora, checkin_em: new Date().toISOString() }]) });
    expect(await tela()).toContain(comeco(t.emAndamento));
  });

  it("turno em andamento aparece como em andamento, e não como próximo; o que já acabou, em nenhum", () => {
    const somarUm = (inicio: string, mudancas: Partial<TurnoDaCasa> = {}) => somarPorProfissional([{ ...turno(ANA, "confirmada", inicio), ...mudancas }], new Set(), new Set(), AGORA)[0];
    // AGORA é 12h UTC e o turno dura 5 horas.
    const chegou = { checkin_em: "2026-12-24T09:50:00Z" };
    expect(somarUm("2026-12-24T10:00:00Z", chegou)).toMatchObject({ emAndamento: { periodo: expect.stringContaining("07:00"), chegou: true }, proximos: null });
    // Começou e ninguém registrou a chegada: a tela não afirma que a pessoa está trabalhando.
    expect(somarUm("2026-12-24T12:00:00Z")).toMatchObject({ emAndamento: { chegou: false }, proximos: null });
    expect(somarUm("2026-12-24T13:00:00Z")).toMatchObject({ emAndamento: null, proximos: { total: 1 } });
    expect(somarUm("2026-12-24T07:00:00Z")).toMatchObject({ emAndamento: null, proximos: null });
    // Quem já registrou a saída não está mais no turno.
    expect(somarUm("2026-12-24T10:00:00Z", { checkout_em: "2026-12-24T11:00:00Z" })).toMatchObject({ emAndamento: null, proximos: null });
  });
});

describe("profissionais da casa: filtro, busca e ordem", () => {
  const nomes = (busca: string, linhas = somar()) => filtrarEOrdenar(linhas, lerFiltros(new URLSearchParams(busca))).map((l) => l.id);

  it("sem pedido, vem pelo último turno, e quem não cumpriu nenhum fica no fim nos dois sentidos", () => {
    expect(nomes("")).toEqual([ELI, BIA, ANA, DUDA, CAIO]);
    expect(nomes("ordem=ultimo&sentido=asc")).toEqual([DUDA, ANA, BIA, ELI, CAIO]);
  });

  it("filtra por função e por parte do nome, sem ligar para acento nem maiúscula", () => {
    expect(nomes("funcao=Cozinheiro")).toEqual([CAIO]);
    expect(nomes("funcao=Barista")).toEqual([ELI, BIA, ANA]);
    expect(nomes("nome=eli")).toEqual([ELI]);
    expect(nomes("nome=FICTICIA&funcao=Barista")).toEqual([BIA, ANA]);
    expect(nomes("nome=ninguem")).toEqual([]);
  });

  it("cada coluna ordena; coluna inventada cai no último turno", () => {
    expect(nomes("ordem=nome")).toEqual([ANA, BIA, CAIO, DUDA, ELI]);
    expect(nomes("ordem=cumpridos")[0]).toBe(ANA);
    expect(nomes("ordem=faltas").slice(0, 2)).toEqual([BIA, CAIO]);
    expect(nomes("ordem=chamaria")).toEqual([ANA, ELI, DUDA, BIA, CAIO]);
    expect(nomes("ordem=proximos")[0]).toBe(ANA);
    expect(nomes("ordem=equipe")[0]).toBe(ANA);
    expect(nomes("ordem=senha&sentido=torto")).toEqual(nomes(""));
  });

  it("a página já sai filtrada do servidor, com a contagem, os campos preenchidos e a ordem marcada", async () => {
    const pagina = await tela("&funcao=Barista&nome=fict&ordem=nome&sentido=desc");
    expect(naTabela(pagina)).toEqual(["Éli Fictício", "Bia Fictícia", "Ana Fictícia"]);
    expect(pagina).toContain("3 de 5 profissionais");
    expect(pagina).toContain('value="fict"');
    expect(pagina).toMatch(/<option selected="">Barista/);
    expect(pagina.match(/aria-sort="descending"/g)).toHaveLength(1);
    expect(await tela("&nome=ninguem")).toContain(t.filtros.semResultado);
  });
});

describe("profissionais da casa: a tela", () => {
  it("lê o histórico inteiro da casa: com a casa e sem período", async () => {
    const dados = await loader(argumentos(`/casa/profissionais?casa=${CASA}`));
    expect(dados).toMatchObject({ estado: "ok", casa: { id: CASA, nome: "Bar Fictício" }, semEquipe: false, semPerfis: false });
    const consulta = api.GET.mock.calls.find(([caminho]) => caminho === "/rpc/meus_turnos")?.[1];
    expect(consulta.params.query).toEqual({ estabelecimento_id: CASA });
  });

  it("tabela só a partir de 1024 px e cartões abaixo, com as mesmas pessoas", async () => {
    const pagina = await tela();
    expect(naTabela(pagina)).toEqual(["Éli Fictício", "Bia Fictícia", "Ana Fictícia", "Conta encerrada", "Caio Fictício"]);
    expect(pagina).toMatch(/<table class="hidden [^"]*lg:table"/);
    expect(pagina).toMatch(/<ul class="[^"]*lg:hidden"/);
    expect(pagina.match(/<li /g)).toHaveLength(5);
    expect(pagina).toContain("Sim em 2 de 3 respostas");
  });

  it("conta encerrada e bloqueio ficam sem link; os outros abrem o perfil que já existe, com volta para cá", async () => {
    const pagina = await tela("&funcao=&ordem=nome");
    for (const pessoa of [DUDA, ELI]) expect(pagina).not.toContain(pessoa);
    expect(pagina).toContain("Conta encerrada");
    for (const pessoa of [ANA, BIA, CAIO]) expect(pagina).toContain(`/casa/profissionais/${pessoa}?volta=`);
    const volta = new URL(`https://x${/href="(\/casa\/profissionais\/[^"]+)"/.exec(pagina)?.[1]?.replace(/&amp;/g, "&")}`).searchParams.get("volta");
    expect(volta).toContain(`/casa/profissionais?casa=${CASA}&ordem=nome`);
    expect(caminhoDeVolta(volta)).toBe(volta);
  });

  it("o voltar do perfil guarda a função com acento e espaço, e nunca o nome procurado", async () => {
    const comEspaco = turno(BIA, "cumprida", "2026-12-22T22:00:00Z", { funcao: "Auxiliar de salão" });
    servidor({ "/rpc/meus_turnos": ok([comEspaco]) });
    const pagina = await tela("&nome=bia&funcao=Auxiliar%20de%20sal%C3%A3o");
    const volta = new URL(`https://x${/href="(\/casa\/profissionais\/[^"]+)"/.exec(pagina)?.[1]?.replace(/&amp;/g, "&")}`).searchParams.get("volta") ?? "";
    expect(caminhoDeVolta(volta)).toBe(volta);
    expect(new URL(`https://x${volta}`).searchParams.get("funcao")).toBe("Auxiliar de salão");
    expect(volta).not.toContain("nome=bia");
  });

  it("nada de contato, endereço, valor ou reputação de fora vai para o navegador", async () => {
    const dados = JSON.stringify(await loader(argumentos("/casa/profissionais")));
    for (const proibido of ["contato", "telefone", "email", "local", "valor", "reputacao", "ponto"]) expect(dados).not.toContain(`"${proibido}`);
  });

  it("casa sem turno mostra o vazio com os dois atalhos", async () => {
    servidor({ "/rpc/meus_turnos": ok([]) });
    const pagina = await tela();
    expect(pagina).toContain("Ninguém trabalhou aqui ainda");
    expect(pagina).toMatch(new RegExp(`href="/painel/publicar\\?casa=${CASA}"[^>]*>Publicar vaga<`));
    expect(pagina).toMatch(new RegExp(`href="/casa/busca\\?casa=${CASA}"[^>]*>Buscar profissionais<`));
    expect(pagina).not.toContain("<table");
  });

  it("servidor fora avisa e não diz que ninguém trabalhou", async () => {
    servidor({ "/rpc/meus_turnos": recusa(500) });
    const pagina = await tela();
    expect(pagina).toContain(t.erros.indisponivel);
    expect(pagina).toContain(t.tentarDeNovo);
    expect(pagina).not.toContain(t.vazioTitulo);
    servidor({ "/rpc/meus_turnos": recusa(403) });
    expect(await tela()).toContain(t.erros.sem_permissao);
  });

  it("sem os bloqueios, ninguém ganha link; sem a equipe, a tela não afirma nada sobre ela", async () => {
    servidor({ "/rpc/listar_bloqueios": recusa(500), "/rpc/equipe_de_confianca": recusa(500) });
    const pagina = await tela();
    expect(pagina).not.toContain("?volta=");
    expect(pagina).toContain(t.avisoDosPerfis);
    expect(pagina).toContain(t.avisoDaEquipe);
    expect(pagina).toContain(t.equipeDesconhecida);
    expect(pagina).not.toContain(`>${t.naEquipe}<`);
  });
});

describe("profissionais da casa: quem abre e a chave", () => {
  it("sem sessão ou com sessão vencida manda entrar; profissional e conta sem casa voltam ao painel", async () => {
    expect(await redirecionamento(loader(argumentos("/casa/profissionais", undefined, false)))).toBe("/entrar");
    servidor({ "/rpc/meus_estabelecimentos": recusa(401) });
    expect(await redirecionamento(loader(argumentos("/casa/profissionais")))).toBe("/entrar");
    servidor({ "/rpc/equipe_de_confianca": recusa(401) });
    expect(await redirecionamento(loader(argumentos("/casa/profissionais")))).toBe("/entrar");
    servidor({ "/rpc/meus_estabelecimentos": recusa(422, "perfil_incompativel") });
    expect(await redirecionamento(loader(argumentos("/casa/profissionais")))).toBe("/painel");
    servidor({ "/rpc/meus_estabelecimentos": ok([]) });
    expect(await redirecionamento(loader(argumentos("/casa/profissionais")))).toBe("/painel");
  });

  it("casa de que a conta não é membro nunca é lida: cai na primeira da conta", async () => {
    const alheia = "00000000-0000-4000-8000-000000000000";
    expect((await loader(argumentos(`/casa/profissionais?casa=${alheia}`))).casa.id).toBe(CASA);
    expect(JSON.stringify(api.GET.mock.calls)).not.toContain(alheia);
  });

  it("chave desligada: volta ao painel sem falar com o servidor", async () => {
    chave.ligada = false;
    expect(await redirecionamento(loader(argumentos(`/casa/profissionais?casa=${CASA}`)))).toBe(`/painel?casa=${CASA}`);
    expect(await redirecionamento(loader(argumentos("/casa/profissionais?casa=//fora")))).toBe("/painel");
    expect(api.GET).not.toHaveBeenCalled();
  });

  it("o link do painel aparece com a chave e some sem ela", async () => {
    const painel = async () => html(Painel, await carregarPainel(argumentos("/painel")), "/painel");
    expect(await painel()).toContain(`href="/casa/profissionais?casa=${CASA}"`);
    chave.ligada = false;
    const semChave = await painel();
    expect(semChave).toContain("Bar Fictício");
    expect(semChave).not.toContain("/casa/profissionais");
  });

  it("no wrangler.jsonc: ligada no teste e em producao, onde só existem as variáveis desta lista", () => {
    const semComentarios = textoDoWrangler.replace(/^\/\*[\s\S]*?\*\//, "").replace(/^\s*\/\/.*$/gm, "");
    const config = JSON.parse(semComentarios) as { vars: Record<string, string>; env: { producao: { vars: Record<string, string> } } };
    expect(config.vars.PROFISSIONAIS_DA_CASA).toBe("ligado");
    const { vars } = config.env.producao;
    expect(vars.PROFISSIONAIS_DA_CASA).toBe("ligado");
    // Pelos nomes, e não pelo valor: variável nova em producao, com o valor que for, só passa se alguém a puser aqui de propósito.
    expect(Object.keys(vars).sort()).toEqual([
      "AMBIENTE",
      "APPLE_SERVICES_ID",
      "DENUNCIA_SEM_CONTA",
      "GOOGLE_DIRETO_CLIENT_ID",
      "IP_VISITANTE_HMAC_ID",
      "PARAR_DE_PROCURAR",
      "PROFISSIONAIS_DA_CASA",
      "VAGA_ID_NA_DENUNCIA",
      "VAGA_PUBLICA_NO_INDICE",
      "VALOR_PARA_COMPARAR",
      "WEB_LIGADA",
    ]);
  });
});

describe("profissionais da casa: volume", () => {
  it("200 turnos de 40 pessoas: contas certas, e leitura mais página em menos de 1 segundo", async () => {
    for (let n = 0; n < 40; n++) PESSOAS[id(100 + n)] = { nome: `Pessoa Fictícia ${n}`, funcoes: ["Garçom"] };
    // Por pessoa: 3 cumpridos, 1 falta e 1 confirmado.
    const muitos = Array.from({ length: 200 }, (_, n) => {
      const pessoa = id(100 + (n % 40));
      const dia = new Date(AGORA.getTime() - (n + 1) * 86_400_000).toISOString();
      if (n < 120) return turno(pessoa, "cumprida", dia, { resposta: n % 2 === 0 });
      return n < 160 ? turno(pessoa, "cancelada", dia, { falta: true }) : turno(pessoa, "confirmada", "2026-12-30T22:00:00Z");
    });
    servidor({ "/rpc/meus_turnos": ok(muitos) });
    const comeco = performance.now();
    const dados = await loader(argumentos(`/casa/profissionais?casa=${CASA}`));
    const leitura = performance.now() - comeco;
    const pagina = await html(Tela, dados, `/casa/profissionais?casa=${CASA}`);
    const total = performance.now() - comeco;
    console.log(`volume: 200 turnos, 40 pessoas: contas em ${leitura.toFixed(1)} ms, contas e página em ${total.toFixed(1)} ms, HTML de ${(pagina.length / 1024).toFixed(0)} KB`);
    expect(dados.profissionais).toHaveLength(40);
    for (const pessoa of dados.profissionais) expect(pessoa).toMatchObject({ cumpridos: 3, faltas: 1, proximos: { total: 1 } });
    expect(naTabela(pagina)).toHaveLength(40);
    expect(total).toBeLessThan(1000);
  });
});
