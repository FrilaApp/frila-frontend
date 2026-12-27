/** "Parar de procurar" (contrato 0.2.138) e as recusas de cancelamento, uma frase por motivo. Dados sintéticos. */
import { readFileSync } from "node:fs";
import { createElement } from "react";
import { renderToStaticMarkup } from "react-dom/server";
import { createRoutesStub } from "react-router";
import { beforeEach, describe, expect, it, vi } from "vitest";

import { loader as carregarChamadas } from "../app/rotas/contratante/chamadas";
import Painel, { loader as carregarPainel } from "../app/rotas/contratante/painel";
import TurnoDaCasa, { action as agirNoTurno, loader as carregarTurno } from "../app/rotas/contratante/turno/detalhe";
import VagaDaCasa, { action, loader as carregarVaga } from "../app/rotas/contratante/vaga";
import { argumentos, CASA, ok, recusa, redirecionamento, semResposta } from "./contratante-apoio";

const api = vi.hoisted(() => ({ GET: vi.fn(), POST: vi.fn() }));
const chave = vi.hoisted(() => ({ ligada: true }));
const ambiente = vi.hoisted(() => ({}) as { PARAR_DE_PROCURAR?: string });
vi.mock("cloudflare:workers", () => ({ env: ambiente }));
vi.mock("../app/servidor/eventos", () => ({ registrarEvento: vi.fn() }));
vi.mock("../app/servidor/deste-ambiente", () => ({ apiDoUsuario: () => api, profissionaisDaCasaLigado: () => false, pararDeProcurarLigado: () => chave.ligada }));
// Com o recurso do bloqueio ligado, a tela do turno oferece cancelar um profissional só.
vi.mock("../app/servidor/configuracao", async (original) => ({ ...(await original<object>()), aceiteDoBloqueioLigado: async () => true }));

const VAGA = "b027f000-0000-4000-8000-0000000000d1";
const TURNO = "b027f000-0000-4000-8000-0000000000e1";
const POSICAO = "b027f000-0000-4000-8000-0000000000f1";
const PAROU = "A casa parou de procurar gente para esta vaga.";
// Frases exatas, inteiras: não mudam sozinhas.
const PRESENCA = "Esta vaga não pode mais ser cancelada pelo aplicativo, porque alguém já teve a presença confirmada ou a saída registrada.";
const PRESENCA_NO_TURNO = "Este turno não pode mais ser cancelado pelo aplicativo, porque a presença foi confirmada ou a saída foi registrada. Em caso de perigo, ligue 190.";
const AJUDA = "Se houve um problema, toque em &quot;Ajuda no turno&quot;.";
const COMECOU = "Esta vaga já começou, já acabou ou já foi cancelada, e não pode mais ser cancelada.";
const PODE_PARAR = "Você pode parar de procurar gente para os lugares vazios.";
const daqui = (horas: number) => new Date(Date.now() + horas * 3_600_000).toISOString();
const lugar = (estado: string, nome?: string, verificacao: string | null = null) => ({ id: crypto.randomUUID(), estado, profissional: nome ? { nome } : null, turno_id: nome ? TURNO : null, verificacao, em_atraso: false, a_caminho_em: null, cancelamento: null });
/** `emOferta`: o `posicoes_abertas` do servidor; `null` é o servidor anterior, que não manda o campo. */
type Cena = { posicoes: unknown[]; emOferta?: number | null; comeca?: number; acaba?: number; estado?: string; parou?: string | null; origem?: string };

function servidor({ posicoes, emOferta = 0, comeca = 5, acaba = 9, estado = "publicada", parou = null, origem }: Cena) {
  const vaga = { id: VAGA, funcao: "garçom", local: "Rua 1", regiao_administrativa: "Gama", inicio_em: daqui(comeca), fim_em: daqui(acaba), valor_centavos: 15000, origem };
  const vagas = [{ vaga, modo: "urgencia", estado, oculta: false, alerta_vaga_vazia: true, candidatos_pendentes: 0, posicoes, busca_encerrada_em: parou, ...(emOferta === null ? {} : { posicoes_abertas: emOferta }) }];
  const turno = { id: TURNO, posicao_id: POSICAO, vaga: { ...vaga, estabelecimento: { nome: "Bar" } }, contraparte: { id: "p1", nome: "Ana" }, valor_acordado_centavos: 15000, estado: "confirmada", checkin_em: null, checkout_em: null, verificacao: "pendente", confirmado_em: daqui(comeca - 20), pode_avaliar: false };
  const chamada = { id: crypto.randomUUID(), vaga_id: VAGA, estabelecimento_id: CASA, outra_parte: { nome: "Bia" }, funcao: { nome: "garçom" }, inicio_em: vaga.inicio_em, fim_em: vaga.fim_em, valor_centavos: 15000, estado: "cancelada", criada_em: daqui(-1), expira_em: daqui(1) };
  api.GET.mockImplementation(async (rota: string, opcoes?: { params?: { query?: { estado?: string } } }) => {
    if (rota === "/rpc/meus_estabelecimentos") return ok([{ id: CASA, nome: "Bar", papel: "administrador" }]);
    if (rota === "/rpc/meus_turnos") return ok([turno]);
    if (rota === "/rpc/minhas_chamadas") return ok({ itens: opcoes?.params?.query?.estado === "aberta" ? [] : [chamada], proximo_cursor: null });
    return ok({ estabelecimento_id: CASA, vagas, checkins_pendentes: [] });
  });
}
const abrir = (tela: unknown, loaderData: unknown, actionData?: unknown) =>
  renderToStaticMarkup(createElement(createRoutesStub([{ path: "/", Component: () => createElement(tela as never, { loaderData, actionData } as never) }]), { initialEntries: ["/"] }));
const pedido = (dados?: Record<string, string>, params: Record<string, string> = { vagaId: VAGA }) => ({ ...(argumentos(`/x?casa=${CASA}`, dados) as object), params }) as never;
const vagaNaTela = async (cena: Cena, resposta?: unknown) => {
  servidor(cena);
  return abrir(VagaDaCasa, await carregarVaga(pedido()), resposta);
};
const enviar = (dados: Record<string, string>) => action(pedido({ casa: CASA, ...dados }));
const BOTAO = /<summary[^>]*>Parar de procurar<\/summary>/;
const CANCELAR = 'name="intencao" value="cancelar"';

beforeEach(() => {
  chave.ligada = true;
  api.GET.mockReset();
  api.POST.mockReset();
});

/** Da caixa do erro até o texto dela (depois do ícone), e o fecho da caixa. */
const NA_CAIXA = `role="alert"[^>]*><svg(?:(?!</svg>).)*</svg><div[^>]*>`;
const FIM_DA_CAIXA = "</div></div>";

describe("o botão", () => {
  it("com lugar vazio em oferta: pede a confirmação, sem depender de JavaScript", async () => {
    const tela = await vagaNaTela({ posicoes: [lugar("confirmada", "Ana"), lugar("aberta")], emOferta: 1 });
    expect(tela).toMatch(BOTAO);
    const confirmacao = tela.slice(tela.search(BOTAO));
    expect(confirmacao).toMatch(/Parar de procurar\?.*Os lugares vazios fecham e não abrem de novo\. Quem já aceitou continua\..*<button type="submit"/);
    expect(tela).toContain('name="intencao" value="parar"');
  });

  it.each<[string, Cena]>([
    ["sem lugar vazio", { posicoes: [lugar("confirmada", "Ana")], estado: "preenchida" }],
    // Com `emOferta`, para o caso depender só de a busca ter sido encerrada.
    ["a casa já parou", { posicoes: [lugar("confirmada", "Ana"), lugar("cancelada")], emOferta: 1, estado: "preenchida", parou: daqui(-1) }],
    ["o servidor diz que o lugar vazio não está em oferta, mesmo antes do início", { posicoes: [lugar("confirmada", "Ana"), lugar("aberta")], emOferta: 0 }],
    ["servidor anterior, que não diz quantos lugares estão em oferta", { posicoes: [lugar("aberta")], emOferta: null }],
  ])("%s: não aparece", async (_caso, cena) => {
    expect(await vagaNaTela(cena)).not.toMatch(BOTAO);
  });

  it("vale também para a vaga que só existe para quem foi chamado", async () => {
    expect(await vagaNaTela({ posicoes: [lugar("aberta")], emOferta: 1, origem: "chamada_direta" })).toMatch(BOTAO);
  });
});

describe("o envio", () => {
  it("manda só a vaga, e a tela volta dizendo que parou", async () => {
    api.POST.mockResolvedValue(ok({ vaga_id: VAGA, estado: "preenchida", busca_encerrada_em: daqui(0) }));
    expect(await redirecionamento(enviar({ intencao: "parar" }))).toBe(`/painel/vagas/${VAGA}?casa=${CASA}`);
    expect(api.POST.mock.calls[0]?.[0]).toBe("/rpc/parar_de_procurar");
    expect(api.POST.mock.calls[0]?.[1].body).toEqual({ vaga_id: VAGA });
  });

  it("repetido (toque duplo, ou outra pessoa da casa parou antes): segue igual, sem erro, e a tela diz uma vez só", async () => {
    const parou = daqui(-0.5);
    // O servidor devolve 200 com a hora da primeira vez.
    api.POST.mockImplementation(async () => ok({ vaga_id: VAGA, estado: "preenchida", busca_encerrada_em: parou }));
    for (let vez = 0; vez < 2; vez++) expect(await redirecionamento(enviar({ intencao: "parar" }))).toBe(`/painel/vagas/${VAGA}?casa=${CASA}`);
    expect(api.POST).toHaveBeenCalledTimes(2);
    const tela = await vagaNaTela({ posicoes: [lugar("confirmada", "Ana"), lugar("cancelada")], estado: "preenchida", parou });
    expect(tela.split(PAROU)).toHaveLength(2);
    expect(tela).not.toMatch(BOTAO);
  });

  it.each([
    [recusa(409, "vaga_encerrada"), "Esta vaga já acabou."],
    [recusa(404, "nao_encontrado"), "Esta vaga não existe mais."],
    [recusa(403, "sem_permissao", "conta_suspensa"), "A sua conta está suspensa."],
    [recusa(422, "perfil_incompativel"), "Esta área é de quem contrata. A sua conta é de profissional."],
  ])("cada recusa tem a sua frase, à vista mesmo se o botão sumir", async (resposta, frase) => {
    api.POST.mockResolvedValue(resposta);
    const retorno = await enviar({ intencao: "parar" });
    expect(retorno).toEqual({ erro: frase, onde: "parar" });
    for (const posicoes of [[lugar("aberta")], [lugar("cancelada")]]) {
      const tela = await vagaNaTela(posicoes[0]?.estado === "aberta" ? { posicoes, emOferta: 1 } : { posicoes, estado: "encerrada" }, retorno);
      expect(tela.match(new RegExp(`${NA_CAIXA}<p>${frase.replace(/[.?]/g, "\\$&")}</p>`, "g"))).toHaveLength(1);
    }
  });

  // Sem código de recusa, o pedido pode ter sido gravado: a tela não diz que não deu.
  it("servidor fora: a tela fica em dúvida, e manda conferir", async () => {
    api.POST.mockResolvedValue(semResposta());
    const retorno = await enviar({ intencao: "parar" });
    expect(retorno).toMatchObject({ onde: "parar", duvida: true });
    const tela = await vagaNaTela({ posicoes: [lugar("aberta")], emOferta: 1 }, retorno);
    expect(tela).toContain("Não deu para confirmar");
    expect(tela).not.toContain("Não deu agora. Tente de novo em instantes.");
  });

  it("sessão vencida manda entrar", async () => {
    api.POST.mockResolvedValue(recusa(401));
    expect(await redirecionamento(enviar({ intencao: "parar" }))).toBe("/entrar");
  });
});

it("depois de parar, o painel e a vaga dizem, e nada oferece procurar de novo", async () => {
  servidor({ posicoes: [lugar("cancelada")], estado: "encerrada", parou: daqui(-1), origem: "chamada_direta" });
  const painel = abrir(Painel, await carregarPainel(argumentos("/painel")));
  const vaga = abrir(VagaDaCasa, await carregarVaga(pedido()));
  for (const tela of [painel, vaga]) {
    expect(tela.split(PAROU)).toHaveLength(2);
    expect(tela).not.toMatch(/Chamar outra pessoa|Publicar para todos|ainda tem lugar vazio/);
  }
  // A chamada fechada junto não vira vaga nova pela lista de chamadas.
  const { itens } = await carregarChamadas(argumentos(`/casa/chamadas?casa=${CASA}`));
  expect(itens).toEqual([expect.objectContaining({ podePublicar: false, podeChamarOutra: false })]);
});

describe("cancelar a vaga", () => {
  it("com alguém de presença confirmada, o botão some; com a presença pendente, fica", async () => {
    expect(await vagaNaTela({ posicoes: [lugar("confirmada", "Ana", "verificado")], estado: "preenchida" })).not.toContain(CANCELAR);
    expect(await vagaNaTela({ posicoes: [lugar("confirmada", "Ana", "pendente")], estado: "preenchida" })).toContain(CANCELAR);
  });

  it.each([
    [recusa(409, "posicao_nao_cancelavel", "presenca_confirmada"), PRESENCA],
    [recusa(409, "vaga_encerrada"), COMECOU],
  ])("uma frase por motivo", async (resposta, frase) => {
    api.POST.mockResolvedValue(resposta);
    expect(await enviar({ intencao: "cancelar", motivo: "imprevisto" })).toEqual({ erro: frase, onde: "cancelar", motivo: "imprevisto" });
  });

  it("recusada, a frase continua à vista depois que a tela relê a vaga; com lugar em oferta, oferece parar, uma vez", async () => {
    const recusada = { erro: PRESENCA, onde: "cancelar", motivo: "imprevisto" };
    const comVazio = await vagaNaTela({ posicoes: [lugar("confirmada", "Ana", "verificado"), lugar("aberta")], emOferta: 1 }, recusada);
    expect(comVazio).not.toContain(CANCELAR);
    expect(comVazio.split(PRESENCA)).toHaveLength(2);
    expect(comVazio).toMatch(new RegExp(`${PRESENCA}.*${PODE_PARAR}.*Parar de procurar</summary>`));
    expect(comVazio.match(/Parar de procurar<\/summary>/g)).toHaveLength(1);
    const cheia = await vagaNaTela({ posicoes: [lugar("confirmada", "Ana", "verificado")], estado: "preenchida" }, recusada);
    expect(cheia).toContain(PRESENCA);
    expect(cheia).not.toContain(PODE_PARAR);
  });

  it("recusada pela presença: a ajuda vem logo abaixo, com um botão por pessoa; sem ninguém na lista, não cita botão", async () => {
    const recusada = { erro: PRESENCA, onde: "cancelar", motivo: "imprevisto" };
    const botao = (nome: string) => `<a[^>]*href="/suporte/${TURNO}\\?casa=${CASA}"[^>]*>${nome}</a>`;
    const uma = await vagaNaTela({ posicoes: [lugar("confirmada", "Ana", "verificado"), lugar("cancelada", "Caio")], estado: "preenchida" }, recusada);
    expect(uma).toMatch(new RegExp(`${NA_CAIXA}<p>${PRESENCA}</p>${FIM_DA_CAIXA}<p>${AJUDA}</p>${botao("Ajuda no turno")}`));
    expect(uma).not.toContain("Ajuda no turno · Caio");
    const duas = await vagaNaTela({ posicoes: [lugar("confirmada", "Ana", "verificado"), lugar("confirmada", "Bia")], estado: "preenchida" }, recusada);
    expect(duas).toMatch(new RegExp(`${AJUDA}</p>${botao("Ajuda no turno · Ana")}${botao("Ajuda no turno · Bia")}`));
    expect(await vagaNaTela({ posicoes: [lugar("cancelada", "Caio")], estado: "encerrada" }, recusada)).not.toContain(AJUDA);
    // A outra recusa não é de presença: segue sem a linha.
    expect(await vagaNaTela({ posicoes: [lugar("confirmada", "Ana")], estado: "preenchida" }, { ...recusada, erro: COMECOU })).not.toContain(AJUDA);
  });
});

describe("o turno de uma pessoa", () => {
  const doTurno = (dados?: Record<string, string>) => pedido(dados, { turnoId: TURNO });
  const turnoNaTela = async (cena: Cena, resposta?: unknown) => {
    servidor(cena);
    return abrir(TurnoDaCasa, await carregarTurno(doTurno()), resposta);
  };

  it("presença confirmada: diz por que não cancela, com o caminho de ajuda logo abaixo", async () => {
    api.POST.mockResolvedValue(recusa(409, "posicao_nao_cancelavel", "presenca_confirmada"));
    const resposta = await agirNoTurno(doTurno({ intencao: "cancelar", posicao_id: POSICAO, motivo: "imprevisto" }));
    expect(resposta).toEqual({ cancelamento: "presenca_confirmada" });
    expect(await turnoNaTela({ posicoes: [] }, resposta)).toMatch(
      new RegExp(`tabindex="-1" ${NA_CAIXA}<p>${PRESENCA_NO_TURNO}</p>${FIM_DA_CAIXA}<p>${AJUDA}</p><a[^>]*href="/suporte/${TURNO}\\?casa=${CASA}"[^>]*>Ajuda no turno</a>`),
    );
  });

  it("com a busca encerrada, cancelar uma pessoa ou marcar a falta não promete outra", async () => {
    const parou = daqui(-1);
    for (const cena of [{ posicoes: [], comeca: 5, parou }, { posicoes: [], comeca: -1, acaba: 4, parou }]) {
      const tela = await turnoNaTela(cena);
      expect(tela).toContain("A casa parou de procurar gente, então o lugar não reabre.");
      expect(tela).not.toMatch(/volta a ficar aberto|volta a ser oferecida|Reabrir/);
      expect(await turnoNaTela({ ...cena, parou: null })).toMatch(/volta a ficar aberto|volta a ser oferecida/);
    }
  });

  it.each<[string, () => Promise<unknown>]>([
    ["o prazo estourou", () => Promise.reject(new DOMException("prazo", "TimeoutError"))],
    ["o servidor falhou", async () => recusa(500)],
    ["a vaga não veio no painel", async () => ok({ estabelecimento_id: CASA, vagas: [], checkins_pendentes: [] })],
  ])("sem saber se a busca parou (%s), a tela diz que não conferiu e não promete que o lugar reabre", async (_caso, painel) => {
    for (const cena of [{ posicoes: [], comeca: 5 }, { posicoes: [], comeca: -1, acaba: 4 }]) {
      servidor(cena);
      const normal = api.GET.getMockImplementation();
      api.GET.mockImplementation((rota: string, ...resto: unknown[]) => (rota === "/rpc/painel_estabelecimento" ? painel() : normal?.(rota, ...resto)));
      const tela = abrir(TurnoDaCasa, await carregarTurno(doTurno()));
      expect(tela).toContain("Não deu para conferir agora se o lugar volta a ficar aberto.");
      expect(tela).not.toMatch(/O lugar volta a ficar aberto|volta a ser oferecida|Reabrir|parou de procurar|menos de 1 hora/);
      // Depois do toque, quem diz se reabriu é o servidor; se não reabriu, a frase não inventa o motivo.
      if (cena.comeca < 0) expect(tela).toContain('name="reabria" value="sim"');
    }
  });

  it("para saber de uma vaga, pede ao painel só o instante em que ela começa, e não todo o futuro", async () => {
    servidor({ posicoes: [], comeca: 5 });
    await carregarTurno(doTurno());
    const { de, ate } = api.GET.mock.calls.filter(([rota]) => rota === "/rpc/painel_estabelecimento").map(([, opcoes]) => opcoes.params.query)[0];
    const inicio = Date.parse((await api.GET("/rpc/meus_turnos")).data[0].vaga.inicio_em);
    // O servidor devolve a vaga que começa antes de `ate` e acaba depois de `de`.
    expect(Date.parse(de)).toBeLessThanOrEqual(inicio);
    expect(Date.parse(ate)).toBeGreaterThan(inicio);
    expect(Date.parse(ate) - Date.parse(de)).toBeLessThanOrEqual(60_000);
  });

  it.each([
    [{ busca_encerrada: "sim" }, true, "Falta registrada. A casa parou de procurar gente, e o lugar não reabriu."],
    [{ busca_encerrada: "sim" }, false, "Turno encerrado. Não conta como falta para o profissional. A casa parou de procurar gente, e o lugar não reabriu."],
  ])("o resultado diz o motivo certo de o lugar não reabrir", async (extra, falta, frase) => {
    api.POST.mockResolvedValue(ok({ posicao_id: POSICAO, falta, reaberta: false, nova_posicao_id: null }));
    const resposta = await agirNoTurno(doTurno({ intencao: "reabrir", posicao_id: POSICAO, ...extra } as Record<string, string>));
    expect(await turnoNaTela({ posicoes: [] }, resposta)).toContain(frase);
  });
});

describe("a chave PARAR_DE_PROCURAR", () => {
  it("desligada: sem botão, o envio feito à mão não sai, e o resto fica como está no ar", async () => {
    chave.ligada = false;
    expect(await vagaNaTela({ posicoes: [lugar("confirmada", "Ana", "verificado"), lugar("aberta")], emOferta: 1 })).not.toMatch(BOTAO);
    expect(await vagaNaTela({ posicoes: [lugar("confirmada", "Ana", "verificado")], estado: "preenchida" })).toContain(CANCELAR);
    expect(await enviar({ intencao: "parar" })).toMatchObject({ onde: "parar" });
    expect(api.POST).not.toHaveBeenCalled();
  });

  it("a leitura da chave: só 'ligado' liga; ausente, como em producao, é desligada", async () => {
    const { pararDeProcurarLigado } = await vi.importActual<typeof import("../app/servidor/deste-ambiente")>("../app/servidor/deste-ambiente");
    expect(ambiente).not.toHaveProperty("PARAR_DE_PROCURAR");
    expect(pararDeProcurarLigado()).toBe(false);
    for (const [valor, liga] of [["ligado", true], ["", false], ["1", false], ["desligado", false]] as const) {
      ambiente.PARAR_DE_PROCURAR = valor;
      expect(pararDeProcurarLigado(), valor).toBe(liga);
    }
    delete ambiente.PARAR_DE_PROCURAR;
  });

  it("no wrangler.jsonc: ligada no teste e em producao", () => {
    const semComentarios = readFileSync(new URL("../wrangler.jsonc", import.meta.url), "utf8").replace(/^\/\*[\s\S]*?\*\//, "").replace(/^\s*\/\/.*$/gm, "");
    const config = JSON.parse(semComentarios) as { vars: Record<string, string>; env: { producao: { vars: Record<string, string> } } };
    expect(config.vars.PARAR_DE_PROCURAR).toBe("ligado");
    expect(config.env.producao.vars.PARAR_DE_PROCURAR).toBe("ligado");
  });
});
