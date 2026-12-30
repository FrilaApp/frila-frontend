/**
 * As chamadas da casa (3.8): acompanhar (minhas_chamadas, a mesma leitura do profissional, que para o contratante traz
 * as chamadas de todas as casas de que ele é membro), cancelar uma aberta (cancelar_chamada) e publicar para todos a
 * partir da vaga direta (publicar_a_partir_da_chamada). Quem decide se ainda dá é o servidor (409 com o motivo).
 */
import type { Api } from "../api";
import { type ChamadaResumo, listarChamadas } from "../profissional/chamadas";
import { ehUuid } from "./publicar-vaga";
import { faltaNaVaga } from "./vagas";

const prazo = () => AbortSignal.timeout(8000);

export type FalhaNaChamada = "indisponivel_agora" | "vaga_encerrada" | "selecao_sem_antecedencia" | "recurso_desligado" | "conta_suspensa" | "sem_permissao" | "nao_encontrada" | "sem_sessao" | "indisponivel" | "sem_endereco_ou_responsavel";
export type GestoNaChamada = { ok: true } | { ok: false; motivo: FalhaNaChamada };

function recusa(status: number, erro: { code?: string; details?: string | null } | undefined): FalhaNaChamada {
  if (status === 401) return "sem_sessao";
  if (status === 404) return "nao_encontrada";
  if (status === 403) return erro?.details === "recurso_desligado" ? "recurso_desligado" : erro?.details === "conta_suspensa" ? "conta_suspensa" : "sem_permissao";
  if (status === 409) return erro?.code === "vaga_encerrada" ? "vaga_encerrada" : "indisponivel_agora";
  if (status === 422 && erro?.code === "selecao_sem_antecedencia") return "selecao_sem_antecedencia";
  if (status === 422 && faltaNaVaga(erro)) return "sem_endereco_ou_responsavel";
  return "indisponivel";
}

/** Em que pé está a vaga que só existe para quem foi chamado. `null`: não deu para saber. */
export type AndamentoDaChamada = { situacao: "aberta" | "recusada" | "expirada" | "cancelada"; nomes: string[]; enviadaEm: string } | null;

/** Com chamada aberta, quem falta responder; sem nenhuma, o que houve com a última (a lista vem da mais nova). */
export function andamentoDaChamada(chamadas: ChamadaResumo[], vagaId: string): AndamentoDaChamada {
  const daVaga = chamadas.filter((chamada) => chamada.vaga_id === vagaId);
  const abertas = daVaga.filter((chamada) => chamada.estado === "aberta");
  if (abertas.length > 0) return { situacao: "aberta", nomes: abertas.map((chamada) => chamada.outra_parte.nome), enviadaEm: abertas[0]?.criada_em ?? "" };
  const [ultima] = daVaga;
  // Aceita e a vaga sem ninguém: quem aceitou saiu depois.
  if (!ultima || ultima.estado === "aceita" || ultima.estado === "encerrada" || ultima.estado === "aberta") return null;
  return { situacao: ultima.estado, nomes: [ultima.outra_parte.nome], enviadaEm: ultima.criada_em };
}

/** A lista vem de 20 em 20, com as chamadas de todas as casas da conta: numa conta movimentada, a da vaga fica para trás. */
const PAGINAS_DE_CHAMADAS = 3;

/** O servidor aceita converter a vaga antes do início e, com o turno andando, até 1 hora antes do fim; depois, o toque só daria erro. */
export const aindaPodePublicar = (inicioEm: string, fimEm: string, agora: Date): boolean =>
  agora.getTime() < Math.max(Date.parse(inicioEm), Date.parse(fimEm) - 3_600_000);

/** O servidor só aceita chamar com o início a 2 horas ou mais; o profissional pode pedir mais que isso. */
export const aindaPodeChamar = (inicioEm: string, agora: Date): boolean => agora.getTime() <= Date.parse(inicioEm) - 7_200_000;

/** Quantas chamadas podem esperar resposta ao mesmo tempo numa vaga (contrato, `chamar_profissional`): a seguinte é recusada. */
export const CHAMADAS_ABERTAS_POR_VAGA = 3;

/** O que a tela precisa saber de uma vaga por chamada. */
export type VagaPorChamada = {
  andamento: AndamentoDaChamada;
  /** Certeza de que não há chamada aberta. Se as chamadas não foram lidas, é `false`: a tela não afirma o que não sabe. */
  ninguemVe: boolean;
  /** Não se sabe quantas chamadas esperam resposta: a tela diz que não conferiu, antes do histórico, e não oferece chamar. */
  naoLida: boolean;
  podeChamar: boolean;
  podePublicar: boolean;
};

/**
 * As chamadas que esperam resposta, numa leitura só: na lista geral elas podem estar numa página de trás. Uma casa tem no
 * máximo 10 abertas; `completa: false` se a conta, com muitas casas, passar da página. Sem leitura, o motivo: recurso
 * desligado no servidor ou falha.
 */
export async function lerAbertas(api: Api | null): Promise<Abertas> {
  const leitura = await listarChamadas(api, null, "aberta");
  if (leitura.estado !== "ok") return { motivo: leitura.estado === "recurso_desligado" ? "desligado" : "falha" };
  return { itens: leitura.itens.filter((chamada) => chamada.estado === "aberta"), completa: !leitura.proximoCursor };
}

export type AbertasLidas = { itens: ChamadaResumo[]; completa: boolean };
export type Abertas = AbertasLidas | { motivo: "desligado" | "falha" };

/** A leitura das abertas, quando houve; `null` sem ela. */
export const abertasLidas = (abertas: Abertas): AbertasLidas | null => ("itens" in abertas ? abertas : null);

/**
 * As abertas mais o que a lista geral trouxe, sem repetir. Com a leitura das abertas inteira, só vale a aberta que está
 * nela: a da lista geral pode ter sido respondida entre as duas leituras. Incompleta (mais de 20 abertas na conta) ou
 * perdida, uma aberta pode vir só na lista geral.
 */
export function juntarChamadas(abertas: AbertasLidas | null, geral: ChamadaResumo[]): ChamadaResumo[] {
  if (!abertas) return geral;
  const jaVeio = new Set(abertas.itens.map((chamada) => chamada.id));
  return [...abertas.itens, ...geral.filter((chamada) => !jaVeio.has(chamada.id) && !(abertas.completa && chamada.estado === "aberta"))];
}

/** Só consulta se houver alguma vaga por chamada; se a leitura falhar, a tela segue e diz o que não foi lido (`naoLida`). */
export async function lerVagasPorChamada(
  api: Api | null,
  vagas: Array<{ id: string; soPorChamada: boolean; inicioEm: string; fimEm: string }>,
  agora: Date,
): Promise<Record<string, VagaPorChamada>> {
  const porChamada = vagas.filter((vaga) => vaga.soPorChamada);
  if (porChamada.length === 0) return {};
  const lendoAbertas = lerAbertas(api);
  const chamadas: ChamadaResumo[] = [];
  const daVaga = (lista: ChamadaResumo[], vagaId: string) => lista.filter((chamada) => chamada.vaga_id === vagaId);
  /** Com três abertas em mãos a vaga está cheia, venha o que vier depois. */
  const cheia = (lista: ChamadaResumo[], vagaId: string) => daVaga(lista, vagaId).filter((chamada) => chamada.estado === "aberta").length >= CHAMADAS_ABERTAS_POR_VAGA;
  let cursor: string | null = null;
  let leuTudo = false;
  let geralDesligada = false;
  for (let pagina = 0; pagina < PAGINAS_DE_CHAMADAS; pagina++) {
    const leitura = await listarChamadas(api, cursor);
    if (leitura.estado !== "ok") {
      geralDesligada = leitura.estado === "recurso_desligado";
      break;
    }
    chamadas.push(...leitura.itens);
    cursor = leitura.proximoCursor;
    leuTudo = !cursor;
    const lidas = abertasLidas(await lendoAbertas);
    // Com todas as abertas em mãos, a lista geral só serve para o histórico: basta chegar à vaga. Sem isso, achar uma
    // chamada dela não prova nada, e a leitura segue.
    const basta = ({ id }: { id: string }) => (lidas?.completa ? daVaga(chamadas, id).length > 0 : cheia(juntarChamadas(lidas, chamadas), id));
    if (leuTudo || porChamada.every(basta)) break;
  }
  const abertas = await lendoAbertas;
  const lidas = abertasLidas(abertas);
  const todas = juntarChamadas(lidas, chamadas);
  // Desligado é quando as duas dizem. Uma desligada e a outra com falha continua sendo não ter lido.
  const desligado = !lidas && "motivo" in abertas && abertas.motivo === "desligado" && geralDesligada;
  return Object.fromEntries(
    porChamada.map((vaga) => {
      const andamento = andamentoDaChamada(todas, vaga.id);
      const lotada = cheia(todas, vaga.id);
      // Só há três provas do que espera resposta: todas as abertas, a lista geral inteira ou a vaga já cheia.
      const conferida = Boolean(lidas?.completa) || leuTudo || lotada;
      const ninguemVe = conferida && andamento?.situacao !== "aberta";
      const naoLida = !desligado && !conferida;
      return [vaga.id, { andamento, ninguemVe, naoLida, podeChamar: !naoLida && !lotada && aindaPodeChamar(vaga.inicioEm, agora), podePublicar: aindaPodePublicar(vaga.inicioEm, vaga.fimEm, agora) }];
    }),
  );
}

/** Sem efeito para ninguém; o profissional é avisado. Chamada que já não está aberta: 409. */
export async function cancelarChamada(api: Api | null, chamadaId: string): Promise<GestoNaChamada> {
  if (!ehUuid(chamadaId)) return { ok: false, motivo: "nao_encontrada" };
  if (!api) return { ok: false, motivo: "indisponivel" };
  try {
    const { data, error, response } = await api.POST("/rpc/cancelar_chamada", { body: { chamada_id: chamadaId }, signal: prazo() });
    return data ? { ok: true } : { ok: false, motivo: recusa(response.status, error) };
  } catch {
    return { ok: false, motivo: "indisponivel" };
  }
}

/** A vaga direta vira uma vaga normal nova, com os mesmos termos, em urgência. Repetir devolve a mesma vaga. */
export async function publicarParaTodos(api: Api | null, vagaId: string, chave: string): Promise<GestoNaChamada> {
  if (!ehUuid(vagaId) || !ehUuid(chave)) return { ok: false, motivo: "nao_encontrada" };
  if (!api) return { ok: false, motivo: "indisponivel" };
  try {
    const { data, error, response } = await api.POST("/rpc/publicar_a_partir_da_chamada", { body: { vaga_id: vagaId, chave }, signal: prazo() });
    return data ? { ok: true } : { ok: false, motivo: recusa(response.status, error) };
  } catch {
    return { ok: false, motivo: "indisponivel" };
  }
}
