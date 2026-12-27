/**
 * O toque no aviso do navegador, de ponta a ponta: o que o servidor manda, o `sw.js`, a rota de entrada e a tela que abre.
 * Os ids de cada tipo são os que o servidor de fato manda (iOS/Tests/Unitarios/RoteadorDePushTests.swift). Dados sintéticos.
 */
import { beforeEach, describe, expect, it, vi } from "vitest";

import { loader as entrarPeloAviso } from "../app/rotas/aviso";
import { loader as situacaoDaConta } from "../app/rotas/conta/suspensa";
import { loader as turnoDaCasa } from "../app/rotas/contratante/turno/detalhe";
import { loader as vagaDaCasa } from "../app/rotas/contratante/vaga";
import { loader as chamada } from "../app/rotas/profissional/chamada";
import { loader as turno } from "../app/rotas/profissional/turno";
import { loader as turnos } from "../app/rotas/profissional/turnos";
import { loader as vaga } from "../app/rotas/profissional/vaga";
import contrato from "../contrato/openapi.yaml?raw";
import codigoDoServiceWorker from "../public/app/sw.js?raw";
import { argumentos, CASA, ok, OUTRA_CASA, recusa, redirecionamento } from "./contratante-apoio";

const api = vi.hoisted(() => ({ GET: vi.fn(), POST: vi.fn() }));
vi.mock("cloudflare:workers", () => ({ env: {} }));
vi.mock("../app/servidor/deste-ambiente", () => ({ apiDoUsuario: () => api, avisoDoBloqueioLigado: () => false, pararDeProcurarLigado: () => false }));
vi.mock("../app/servidor/eventos", () => ({ registrarEvento: () => undefined }));

const [VAGA, POSICAO, TURNO, CHAMADA] = ["4", "5", "6", "7"].map((n) => `${n}0000000-0000-4000-8000-000000000001`) as [string, string, string, string];
const daVaga = { vaga_id: VAGA };
const doTurno = { turno_id: TURNO };
const daChamada = { chamada_id: CHAMADA, vaga_id: VAGA };
const naCasa = `?casa=${CASA}`;
const [P_VAGA, P_TURNO, P_CHAMADA] = [`/vagas/${VAGA}`, `/turnos/${TURNO}`, `/chamadas/${CHAMADA}`];
const [C_VAGA, C_TURNO] = [`/painel/vagas/${VAGA}${naCasa}`, `/casa/turnos/${TURNO}${naCasa}`];
const [INICIO, CONTA] = ["/", "/conta/suspensa"];

/** tipo, ids, tela do profissional, tela da casa. Início: nos apps, esse aviso não abre tela para esse papel. */
const TABELA: Array<[string, Record<string, string>, string, string]> = [
  ["vaga", daVaga, P_VAGA, INICIO],
  ["vagas_agrupadas", {}, "/vagas", INICIO],
  ["vaga_sem_elegiveis", daVaga, INICIO, C_VAGA],
  ["confirmacao", { ...doTurno, ...daVaga }, P_TURNO, C_TURNO],
  ["lembrete_24h", { ...doTurno, estabelecimento_id: CASA }, P_TURNO, C_TURNO],
  ["lembrete_3h", { ...doTurno, estabelecimento_id: CASA }, P_TURNO, C_TURNO],
  ["inicio_sem_checkin", doTurno, P_TURNO, INICIO],
  ["atraso_15min", { ...doTurno, posicao_id: POSICAO }, INICIO, C_TURNO],
  ["fim_sem_checkout", doTurno, P_TURNO, C_TURNO],
  ["vaga_vazia", { ...daVaga, posicao_id: POSICAO }, INICIO, C_VAGA],
  ["checkin", { ...doTurno, ...daVaga }, INICIO, C_TURNO],
  ["checkin_manual_pendente", { ...doTurno, ...daVaga }, INICIO, C_TURNO],
  // Quem tinha o lugar: vem a posição, e nunca o turno.
  ["cancelamento", { ...daVaga, posicao_id: POSICAO, reaberta: "false" }, "/turnos", C_VAGA],
  // Quem era só candidato de uma vaga recolhida.
  ["cancelamento", { ...daVaga, reaberta: "false" }, P_VAGA, C_VAGA],
  ["avaliacao_disponivel", doTurno, P_TURNO, C_TURNO],
  ["suspensao", {}, CONTA, CONTA],
  ["reativacao", {}, CONTA, CONTA],
  ["candidatura_recusada", daVaga, P_VAGA, INICIO],
  ["selecao_encerrada", daVaga, P_VAGA, C_VAGA],
  ["selecao_lembrete", daVaga, INICIO, C_VAGA],
  ["midia_recusada", { midia_id: VAGA }, INICIO, INICIO],
  ["chamada_recebida", daChamada, P_CHAMADA, INICIO],
  ["chamada_lembrete", daChamada, P_CHAMADA, INICIO],
  ["chamada_aceita", daChamada, INICIO, C_VAGA],
  ["chamada_aceita", { ...daChamada, ...doTurno }, INICIO, C_TURNO],
  ["chamada_recusada", daChamada, INICIO, C_VAGA],
  ["chamada_expirada", daChamada, P_CHAMADA, C_VAGA],
  ["chamada_cancelada", daChamada, P_CHAMADA, INICIO],
  ["chamada_encerrada", daChamada, P_CHAMADA, INICIO],
  ["turno_nao_verificado", doTurno, P_TURNO, C_TURNO],
  ["lembrete_30min_fim_turno", daVaga, INICIO, C_VAGA],
  ["lembrete_fim_turno", daVaga, INICIO, C_VAGA],
];

type Papel = "profissional" | "contratante";
const quando = { inicio_em: "2099-01-10T21:00:00Z", fim_em: "2099-01-11T02:00:00Z" };
const resumo = { id: VAGA, funcao: "garçom", local: "Rua Sintética, 1", regiao_administrativa: "Gama", valor_centavos: 15000, ...quando };
const umTurno = {
  id: TURNO, posicao_id: POSICAO, vaga: resumo, contraparte: { id: CASA, tipo: "estabelecimento", nome: "Fulano", reputacao: {} }, valor_acordado_centavos: 15000, estado: "confirmada",
  checkin_em: null, checkout_em: null, verificacao: "pendente", a_caminho_em: null, pode_avaliar: false,
};
const umaChamada = {
  id: CHAMADA, vaga_id: VAGA, funcao: { nome: "garçom" }, outra_parte: { id: CASA, nome: "Bar" }, valor_centavos: 15000, regiao_administrativa: "Gama", estado: "aberta",
  expira_em: quando.inicio_em, inclui_refeicao: false, inclui_transporte: false, exige_material_proprio: false, ...quando,
};
const noPainel = { vaga: resumo, modo: "urgencia", estado: "publicada", oculta: false, alerta_vaga_vazia: false, candidatos_pendentes: 0, posicoes: [], posicoes_abertas: 1 };
const inteira = { ...resumo, modo: "urgencia", estado: "publicada", posicoes_abertas: 1, inclusos: {}, estabelecimento: { id: CASA, nome: "Bar", reputacao: {} } };

/** O servidor, para uma conta. `casas`: as da conta; `dona`: a que tem o turno e a vaga; `null` é de outra conta. */
function servidor(papel: Papel, { casas = [CASA], dona = CASA as string | null, falha = [] as string[], turnosDaCasa = [umTurno] as Array<typeof umTurno>, daVagaNoPainel = noPainel } = {}) {
  api.GET.mockImplementation(async (rota: string, pedido?: { params?: { query?: Record<string, string> } }) => {
    const casa = pedido?.params?.query?.estabelecimento_id;
    if (falha.includes(rota) || (casa && (falha.includes(casa) || falha.includes(`${rota} de ${casa}`)))) return recusa(503);
    const meu = papel === "profissional" ? dona !== null : casa === dona;
    switch (rota) {
      case "/rpc/minha_conta": return ok({ nome: "Fulano", perfil: papel, estado: "ativa" });
      case "/rpc/meus_estabelecimentos": return papel === "contratante" ? ok(casas.map((id) => ({ id, nome: "Bar", papel: "administrador" }))) : recusa(422, "perfil_incompativel");
      case "/rpc/meus_turnos": return ok(meu ? turnosDaCasa : []);
      case "/rpc/painel_estabelecimento": {
        // Como o servidor: só as vagas que tocam o período pedido.
        const { de = "", ate = "" } = pedido?.params?.query ?? {};
        const { inicio_em, fim_em } = daVagaNoPainel.vaga;
        const noPeriodo = Date.parse(inicio_em) < Date.parse(ate) && Date.parse(fim_em) > Date.parse(de);
        return ok({ estabelecimento_id: casa, vagas: meu && noPeriodo ? [daVagaNoPainel] : [], checkins_pendentes: [] });
      }
      case "/rpc/detalhe_vaga": return papel === "contratante" ? recusa(422, "perfil_incompativel") : meu ? ok(inteira) : recusa(404, "nao_encontrado");
      case "/rpc/detalhe_chamada": return meu ? ok(umaChamada) : recusa(404, "nao_encontrado");
      case "/rpc/minhas_candidaturas": return ok([]);
      default: return ok({ itens: [], proximo_cursor: null });
    }
  });
}

/** O push chega e a pessoa toca: devolve o endereço que o `sw.js` abre. */
async function tocar(dados: Record<string, unknown>): Promise<string> {
  const abertas: string[] = [];
  const ouvintes = new Map<string, (evento: unknown) => void>();
  let mostrada: { data?: unknown } = {};
  const self = {
    addEventListener: (tipo: string, ouvinte: (evento: unknown) => void) => ouvintes.set(tipo, ouvinte),
    clients: { matchAll: async () => [], openWindow: async (endereco: string) => void abertas.push(endereco) },
    registration: { showNotification: async (_titulo: string, opcoes: { data?: unknown }) => void (mostrada = opcoes) },
  };
  const semRede = () => { throw new Error("o push não vai à rede"); };
  new Function("self", "caches", "fetch", "Request", "Response", codigoDoServiceWorker)(self, { match: async () => undefined }, semRede, Request, Response);
  const esperas: Promise<unknown>[] = [];
  const evento = (extra: object) => ({ ...extra, waitUntil: (p: Promise<unknown>) => esperas.push(p) });
  ouvintes.get("push")?.(evento({ data: { json: () => ({ data: dados }) } }));
  await Promise.all(esperas.splice(0));
  ouvintes.get("notificationclick")?.(evento({ notification: { close: () => undefined, data: mostrada.data } }));
  await Promise.all(esperas);
  return abertas[0] ?? "";
}

/** A tela em que a pessoa para, seguindo a rota de entrada, sem o `/app`. */
async function telaDo(dados: Record<string, unknown>): Promise<string> {
  const aberta = (await tocar(dados)).replace(/^\/app/, "");
  return aberta.startsWith("/aviso?") ? redirecionamento(Promise.resolve(entrarPeloAviso(argumentos(aberta) as never))) : aberta;
}

/** O que a tela de destino responde a esta conta. */
async function abrir(tela: string): Promise<unknown> {
  const comum = { ...(argumentos(tela) as object), params: { turnoId: TURNO, vagaId: VAGA, chamadaId: CHAMADA } } as never;
  const [caminho = ""] = tela.split("?");
  const rotas: Array<[RegExp, (args: never) => unknown]> = [[/^\/casa\/turnos\//, turnoDaCasa], [/^\/painel\/vagas\//, vagaDaCasa], [/^\/turnos\//, turno], [/^\/turnos$/, turnos], [/^\/vagas\//, vaga], [/^\/chamadas\//, chamada], [/^\/conta\/suspensa$/, situacaoDaConta]];
  const rota = rotas.find(([forma]) => forma.test(caminho))?.[1];
  const resposta = (await rota?.(comum)) as { estado?: string; data?: { estado?: string } } | undefined;
  return resposta?.data?.estado ?? resposta?.estado;
}

beforeEach(() => {
  api.GET.mockReset();
  api.POST.mockReset();
});

describe("cada tipo de aviso, para cada papel", () => {
  it("a tabela cobre todos os tipos do contrato", () => {
    const [, lista = ""] = /\n {4}TipoNotificacao:[\s\S]*?\n {6}enum: \[([^\]]+)\]/.exec(contrato) ?? [];
    expect([...new Set(TABELA.map(([tipo]) => tipo))].sort()).toEqual(lista.split(",").map((tipo) => tipo.trim()).sort());
  });

  const linhas = TABELA.flatMap(([tipo, dados, profissional, casa]) => [[tipo, Object.keys(dados).join(" e ") || "sem ids", "profissional", dados, profissional], [tipo, Object.keys(dados).join(" e ") || "sem ids", "contratante", dados, casa]] as Array<[string, string, Papel, Record<string, string>, string]>);
  it.each(linhas)("%s (%s), %s: abre a tela certa, e ela tem o que mostrar", async (tipo, _ids, papel, dados, destino) => {
    servidor(papel);
    const tela = await telaDo({ tipo, ...dados });
    expect(tela).toBe(destino);
    if (tela !== INICIO && tela !== "/vagas" && tela !== CONTA) expect(await abrir(tela)).toBe("ok");
  });
});

describe("casa com mais de um estabelecimento", () => {
  it("o turno e a vaga abrem na casa deles, e não na primeira da lista", async () => {
    servidor("contratante", { casas: [OUTRA_CASA, CASA] });
    expect(await telaDo({ tipo: "confirmacao", ...doTurno })).toBe(C_TURNO);
    expect(await telaDo({ tipo: "vaga_vazia", ...daVaga })).toBe(C_VAGA);
  });

  it("uma das casas não respondeu: vai à casa que ficou sem resposta, e a tela explica", async () => {
    servidor("contratante", { casas: [OUTRA_CASA, CASA], falha: [CASA] });
    expect(await telaDo({ tipo: "confirmacao", ...doTurno })).toBe(C_TURNO);
    expect(await abrir(C_TURNO)).toBe("indisponivel");
  });
});

describe("aviso de uma vaga que já saiu do painel da casa (acabou há mais de 12 horas)", () => {
  const LISTA = `/casa/turnos${naCasa}`;
  const AVISOS_DA_VAGA = ["lembrete_fim_turno", "lembrete_30min_fim_turno", "cancelamento", "selecao_encerrada", "vaga_vazia", "chamada_expirada"];
  /** A vaga acabou há `horas`; cada turno diz se a chegada espera a confirmação da casa (a pessoa já registrou a saída). */
  function acabouHa(horas: number, esperam: boolean[], extra: object = {}) {
    const fim = Date.now() - horas * 3_600_000;
    const vagaAntiga = { ...resumo, inicio_em: new Date(fim - 5 * 3_600_000).toISOString(), fim_em: new Date(fim).toISOString() };
    const turnosDaCasa = esperam.map((espera, i) => ({ ...umTurno, id: i === 0 ? TURNO : `${POSICAO.slice(0, -1)}${i + 1}`, vaga: vagaAntiga, checkin_em: espera ? vagaAntiga.inicio_em : null, checkout_em: espera ? vagaAntiga.fim_em : null, verificacao: espera ? "pendente" : "nao_verificado" }) as unknown as typeof umTurno);
    servidor("contratante", { turnosDaCasa, daVagaNoPainel: { ...noPainel, vaga: vagaAntiga }, ...extra });
  }

  it("uma chegada a confirmar, 13 horas depois: abre o turno dela, com o botão de confirmar", async () => {
    for (const tipo of AVISOS_DA_VAGA) {
      acabouHa(13, [true, false]);
      expect(await telaDo({ tipo, ...daVaga }), tipo).toBe(C_TURNO);
    }
    const dados = (await turnoDaCasa({ ...(argumentos(C_TURNO) as object), params: { turnoId: TURNO } } as never)) as { turno: { podeConfirmar: boolean } };
    expect(dados.turno.podeConfirmar).toBe(true);
  });

  it("mais de uma chegada a confirmar, ou nenhuma: abre os turnos da casa", async () => {
    acabouHa(13, [true, true]);
    expect(await telaDo({ tipo: "lembrete_fim_turno", ...daVaga })).toBe(LISTA);
    acabouHa(13, [false]);
    expect(await telaDo({ tipo: "cancelamento", ...daVaga })).toBe(LISTA);
  });

  it("com mais de uma casa, vai à dona da vaga; 11 horas depois, a vaga ainda está no painel", async () => {
    acabouHa(13, [true], { casas: [OUTRA_CASA, CASA] });
    expect(await telaDo({ tipo: "lembrete_fim_turno", ...daVaga })).toBe(C_TURNO);
    acabouHa(11, [true]);
    expect(await telaDo({ tipo: "lembrete_fim_turno", ...daVaga })).toBe(C_VAGA);
  });

  it("o painel de outra casa não respondeu: os turnos dizem de quem é a vaga, e o aviso não vai parar na casa errada", async () => {
    const falha = [`/rpc/painel_estabelecimento de ${OUTRA_CASA}`];
    acabouHa(13, [true], { casas: [OUTRA_CASA, CASA], falha });
    expect(await telaDo({ tipo: "lembrete_fim_turno", ...daVaga })).toBe(C_TURNO);
    // Ninguém trabalhou na vaga: resta a casa que não respondeu, e a tela explica.
    acabouHa(13, [], { casas: [OUTRA_CASA, CASA], falha });
    expect(await telaDo({ tipo: "selecao_encerrada", ...daVaga })).toBe(`/painel/vagas/${VAGA}?casa=${OUTRA_CASA}`);
    // Com a vaga ainda no painel da casa dela, nada muda.
    acabouHa(11, [true], { casas: [OUTRA_CASA, CASA], falha });
    expect(await telaDo({ tipo: "lembrete_fim_turno", ...daVaga })).toBe(C_VAGA);
  });

  it("vaga de outra conta, ou que nunca teve ninguém: início; turnos sem resposta: a lista, que explica", async () => {
    acabouHa(13, [true], { dona: null });
    expect(await telaDo({ tipo: "lembrete_fim_turno", ...daVaga })).toBe("/");
    acabouHa(13, []);
    expect(await telaDo({ tipo: "selecao_encerrada", ...daVaga })).toBe("/");
    acabouHa(13, [true], { falha: ["/rpc/meus_turnos"] });
    expect(await telaDo({ tipo: "lembrete_fim_turno", ...daVaga })).toBe(LISTA);
  });
});

describe("o que não abre tela de ninguém", () => {
  it.each(["profissional", "contratante"] as const)("aviso de outra conta, com um %s na sessão: cai no início, sem 'não encontrado'", async (papel) => {
    servidor(papel, { dona: null });
    // Vão a uma lista ou situação da própria conta, sem dado do aviso.
    const daPropriaConta = new Set(["/", "/vagas", "/turnos", "/conta/suspensa"]);
    for (const [tipo, dados] of TABELA) {
      const tela = await telaDo({ tipo, ...dados });
      expect(daPropriaConta.has(tela), `${tipo}: ${tela}`).toBe(true);
    }
  });

  it("sem sessão: Entrar, sem ler nada", async () => {
    servidor("profissional");
    const aberta = (await tocar({ tipo: "confirmacao", ...doTurno })).replace(/^\/app/, "");
    expect(await redirecionamento(Promise.resolve().then(() => entrarPeloAviso(argumentos(aberta, undefined, false) as never)))).toBe("/entrar");
    expect(api.GET).not.toHaveBeenCalled();
  });

  it("tipo desconhecido, sem tipo, sem o id ou com id estranho: início", async () => {
    for (const papel of ["profissional", "contratante"] as const) {
      servidor(papel);
      for (const dados of [{ tipo: "tipo_futuro", ...daVaga }, { tipo: "constructor", ...doTurno }, { tipo: "../sair" }, {}, { tipo: "confirmacao" }, { tipo: "confirmacao", turno_id: "../../sair" }, { tipo: "vaga", vaga_id: "x" }, { tipo: "chamada_recebida" }]) {
        expect(await telaDo(dados), JSON.stringify(dados)).toBe("/");
      }
    }
  });

  it("endereço escrito à mão, sem passar pelo aviso: id estranho não vira caminho, nem com o servidor fora do ar", async () => {
    const direto = (busca: string) => redirecionamento(Promise.resolve(entrarPeloAviso(argumentos(`/aviso?${busca}`) as never)));
    for (const papel of ["profissional", "contratante"] as const) {
      servidor(papel, { falha: ["/rpc/meus_turnos", "/rpc/detalhe_vaga", "/rpc/detalhe_chamada", "/rpc/painel_estabelecimento"] });
      for (const id of ["..%2F..%2Fsair", "%2F%2Ffora.test", `${TURNO}%0A`]) {
        for (const busca of [`tipo=confirmacao&turno_id=${id}`, `tipo=selecao_encerrada&vaga_id=${id}`, `tipo=chamada_expirada&chamada_id=${id}&vaga_id=${id}`]) expect(await direto(busca), busca).toBe("/");
      }
      expect(await direto(`tipo=constructor&turno_id=${TURNO}`)).toBe("/");
      expect(await direto("")).toBe("/");
    }
  });

  it("conta sem cadastro ou servidor fora do ar: início, que explica", async () => {
    servidor("profissional", { falha: ["/rpc/minha_conta"] });
    expect(await telaDo({ tipo: "confirmacao", ...doTurno })).toBe("/");
  });

  it("não deu para conferir de quem é: vai à tela, que explica e só mostra o que é da sessão", async () => {
    servidor("profissional", { falha: ["/rpc/meus_turnos"] });
    expect(await telaDo({ tipo: "confirmacao", ...doTurno })).toBe(P_TURNO);
    expect(await abrir(P_TURNO)).toBe("indisponivel");
  });
});

it("o sw.js só repassa o tipo e os ids que a escolha usa, e nunca o texto do aviso", async () => {
  expect(await tocar({ tipo: "cancelamento", ...daVaga, posicao_id: POSICAO, reaberta: "true", titulo: "PRIVADO", corpo: "PRIVADO", email: "x" })).toBe(`/app/aviso?tipo=cancelamento&vaga_id=${VAGA}&posicao_id=${POSICAO}`);
});
