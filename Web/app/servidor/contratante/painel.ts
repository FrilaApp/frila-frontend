import type { components } from "../../contrato/tipos.gerado";
import { confirmadaPelaEquipe } from "../presenca-pela-equipe";
import type { Api } from "../api";
import { enderecoNaTela, semMarcaDeTexto } from "../removido";
import { prazo, recusaDaCasa } from "./casa";

export type Painel = components["schemas"]["Painel"];
export type VagaNoPainel = components["schemas"]["VagaNoPainel"];

/** O turno que acabou há pouco ainda aparece. */
export const HORAS_ANTES = 12;
/** Sem fim: o servidor não limita com que antecedência a casa publica, e um corte aqui esconderia dela a própria vaga. */
const SEM_FIM = "9999-12-31T00:00:00.000Z";

export function janelaDoPainel(agora: Date): { de: string; ate: string } {
  const de = new Date(agora.getTime() - HORAS_ANTES * 3_600_000);
  return { de: de.toISOString(), ate: SEM_FIM };
}

export type LeituraDoPainel =
  | { estado: "ok"; painel: Painel }
  | { estado: "sem_permissao" }
  | { estado: "conta_suspensa" }
  | { estado: "sem_sessao" }
  | { estado: "indisponivel" };

export async function lerPainel(api: Api | null, casaId: string, agora: Date, periodo = janelaDoPainel(agora)): Promise<LeituraDoPainel> {
  if (!api) return { estado: "indisponivel" };
  try {
    const { data, error, response } = await api.GET("/rpc/painel_estabelecimento", {
      params: { query: { estabelecimento_id: casaId, ...periodo } },
      signal: prazo(),
    });
    if (data) return { estado: "ok", painel: data };
    if (response.status === 401) return { estado: "sem_sessao" };
    if (response.status === 403) return { estado: recusaDaCasa(error) };
    return { estado: "indisponivel" };
  } catch {
    return { estado: "indisponivel" };
  }
}

const FUSO = "America/Sao_Paulo";
const dia = new Intl.DateTimeFormat("pt-BR", { timeZone: FUSO, weekday: "short", day: "2-digit", month: "2-digit" });
const diaComAno = new Intl.DateTimeFormat("pt-BR", { timeZone: FUSO, weekday: "short", day: "2-digit", month: "2-digit", year: "numeric" });
const ano = new Intl.DateTimeFormat("pt-BR", { timeZone: FUSO, year: "numeric" });
const hora = new Intl.DateTimeFormat("pt-BR", { timeZone: FUSO, hour: "2-digit", minute: "2-digit" });
const real = new Intl.NumberFormat("pt-BR", { style: "currency", currency: "BRL" });

/** Data e hora no fuso do DF, formatadas no servidor (a página não depende do relógio do navegador). O ano só aparece quando não é o corrente. */
export function quandoDaVaga(inicio: string, fim: string, agora = new Date()): { dia: string; horario: string } {
  const comeco = new Date(inicio);
  return { dia: (ano.format(comeco) === ano.format(agora) ? dia : diaComAno).format(comeco), horario: `${hora.format(new Date(inicio))}–${hora.format(new Date(fim))}` };
}

export const valorEmReais = (centavos: number) => real.format(centavos / 100);

/**
 * O que a tela diz da vaga. O servidor só a encerra depois do fim do turno: até lá, com o turno correndo e nenhum lugar em
 * oferta, está em andamento se há gente nela, e encerrada se não há.
 */
export type RotuloDaVaga = VagaNoPainel["estado"] | "em_andamento";

export type VagaNaTela = {
  id: string;
  funcao: string;
  dia: string;
  horario: string;
  valor: string;
  estado: VagaNoPainel["estado"];
  rotulo: RotuloDaVaga;
  /** Aberta ou preenchida no servidor, mas nenhum profissional consegue mais o lugar vazio. */
  naoOferecida: boolean;
  /** Quantos lugares o servidor ainda oferece; `null` se ele não diz. */
  emOferta: number | null;
  /** A casa parou de procurar: os lugares vazios fecharam, e nenhum reabre. */
  buscaEncerrada: boolean;
  oculta: boolean;
  alertaVagaVazia: boolean;
  candidatosPendentes: number;
  /** Chegadas que esperam a confirmação da casa. */
  presencasPendentes: number;
  /** Passaram 15 minutos do início sem check-in: a casa espera, reabre ou encerra. */
  atrasados: number;
  /** Quantos lugares o "republicar em urgência" publicaria agora (calculado pelo servidor); 0 = o botão não aparece. */
  republicavelEmUrgencia: number;
  posicoes: number;
  ocupadas: number;
  /** Nasceu de uma chamada e ninguém foi confirmado: o servidor não a mostra a mais ninguém. Ausente, a origem é a publicação. */
  soPorChamada: boolean;
  inicioEm: string;
  fimEm: string;
  /** Na vaga só por chamada: a última pessoa que aceitou e depois deixou o lugar. */
  saida: SaidaDaVaga | null;
};

/** `em`: quando saiu, para comparar com as chamadas enviadas depois. */
export type SaidaDaVaga = { causa: components["schemas"]["CausaDoCancelamento"]; em: string };

function ultimaSaida(posicoes: VagaNoPainel["posicoes"]): SaidaDaVaga | null {
  const saidas = posicoes.flatMap(({ profissional, cancelamento }) =>
    profissional && cancelamento ? [{ causa: cancelamento.causa, em: cancelamento.cancelada_em }] : [],
  );
  return saidas.sort((a, b) => Date.parse(b.em) - Date.parse(a.em))[0] ?? null;
}

/** Campos da 0.2.138, que o espelho do contrato ainda não traz: quando trouxer, este tipo sai. */
type CamposNovos = { busca_encerrada_em?: string | null; posicoes_abertas?: number };

/** Quantos lugares o servidor ainda oferece agora. `null`: servidor anterior à 0.2.138, que não diz. */
const lugaresEmOferta = (item: VagaNoPainel): number | null => (item as CamposNovos).posicoes_abertas ?? null;

/**
 * A reserva para quando o servidor não diz. A regra dele (`posicao_candidatavel`): lugar aberto é oferecido até o início; o
 * reaberto por atraso, até 1 hora antes do fim. Sem o número, só dá para ver que houve reabertura, e não qual lugar: na
 * dúvida, a vaga conta como oferecida.
 */
function aindaOferecida({ vaga, posicoes }: VagaNoPainel, agora: Date): boolean {
  if (!posicoes.some((posicao) => posicao.estado === "aberta")) return false;
  const reaberta = posicoes.some((posicao) => posicao.cancelamento?.causa === "reabertura_por_atraso");
  return agora.getTime() < (reaberta ? Math.max(Date.parse(vaga.inicio_em), Date.parse(vaga.fim_em) - 3_600_000) : Date.parse(vaga.inicio_em));
}

/** Ausente vale nulo: ainda procura. */
const buscaEncerrou = (item: VagaNoPainel): boolean => Boolean((item as CamposNovos).busca_encerrada_em);

function rotuloDa({ estado, vaga }: VagaNoPainel, naoOferecida: boolean, ocupadas: number, agora: Date): RotuloDaVaga {
  if (estado !== "preenchida" && !naoOferecida) return estado;
  if (naoOferecida && ocupadas === 0) return "encerrada";
  if (agora.getTime() < Date.parse(vaga.inicio_em)) return estado;
  return agora.getTime() < Date.parse(vaga.fim_em) ? "em_andamento" : "encerrada";
}

/** O que a tela do painel mostra de cada vaga, na ordem do início. */
export function vagasParaATela(painel: Painel, agora = new Date()): VagaNaTela[] {
  const esperam = new Set(painel.checkins_pendentes);
  return [...painel.vagas]
    .sort((a, b) => a.vaga.inicio_em.localeCompare(b.vaga.inicio_em))
    .map((item) => {
      const soPorChamada = item.vaga.origem === "chamada_direta" && item.estado === "publicada";
      const ocupadas = item.posicoes.filter((posicao) => posicao.estado === "confirmada" || posicao.estado === "cumprida").length;
      const emOferta = lugaresEmOferta(item);
      // Encerrado o turno de quem não veio, sem reabrir o lugar, o servidor deixa a vaga sem ninguém como preenchida até o fim.
      const semNinguem = item.estado === "preenchida" && ocupadas === 0 && agora.getTime() >= Date.parse(item.vaga.inicio_em);
      const naoOferecida = semNinguem || (item.estado === "publicada" && !soPorChamada && (emOferta === null ? !aindaOferecida(item, agora) : emOferta === 0));
      return {
        id: item.vaga.id,
        funcao: item.vaga.funcao,
        ...quandoDaVaga(item.vaga.inicio_em, item.vaga.fim_em, agora),
        valor: valorEmReais(item.vaga.valor_centavos),
        estado: item.estado,
        rotulo: rotuloDa(item, naoOferecida, ocupadas, agora),
        naoOferecida,
        emOferta,
        buscaEncerrada: buscaEncerrou(item),
        oculta: item.oculta,
        alertaVagaVazia: item.alerta_vaga_vazia && !naoOferecida && !buscaEncerrou(item),
        candidatosPendentes: item.candidatos_pendentes,
        presencasPendentes: item.posicoes.filter((posicao) => posicao.turno_id && esperam.has(posicao.turno_id)).length,
        atrasados: item.posicoes.filter((posicao) => posicao.em_atraso).length,
        republicavelEmUrgencia: item.republicavel_em_urgencia ?? 0,
        posicoes: item.posicoes.filter((posicao) => posicao.estado !== "cancelada").length,
        ocupadas,
        soPorChamada,
        inicioEm: item.vaga.inicio_em,
        fimEm: item.vaga.fim_em,
        saida: soPorChamada ? ultimaSaida(item.posicoes) : null,
      };
    });
}

const ORDEM_DAS_SITUACOES = ["em_andamento", "publicada", "por_chamada", "preenchida", "encerrada", "cancelada"] as const;
export type Situacao = (typeof ORDEM_DAS_SITUACOES)[number];
export const situacaoDa = (vaga: VagaNaTela): Situacao => (vaga.soPorChamada ? "por_chamada" : vaga.rotulo);

/** A lista por situação: o que está acontecendo agora, as abertas, depois as só por chamada, completas, encerradas e canceladas; grupo vazio não aparece. */
export function porSituacao<V extends VagaNaTela>(vagas: V[]): Array<{ situacao: Situacao; vagas: V[] }> {
  return ORDEM_DAS_SITUACOES.map((situacao) => ({ situacao, vagas: vagas.filter((vaga) => situacaoDa(vaga) === situacao) })).filter(
    (grupo) => grupo.vagas.length > 0,
  );
}

const MOTIVO_NO_LUGAR_DE_SAUDE = "Imprevisto pessoal";

/**
 * A casa não vê dado de saúde: como no iOS (`CancelamentoDaPosicao.semDadoDeSaude`) e no Android
 * (`motivoSemDadoDeSaude`), o motivo antigo "Problema de saúde" vira "Imprevisto pessoal", sem o detalhe.
 */
export function motivoSemDadoDeSaude(motivo: string | null | undefined): string | null {
  const limpo = semMarcaDeTexto(motivo)?.trim();
  if (!limpo) return null;
  // Junta todo tipo de espaço (inclui quebra de linha e espaço que não quebra) antes de comparar.
  const comparavel = limpo.normalize("NFD").replace(/\p{Mn}+/gu, "").replace(/\p{Cf}+/gu, "").replace(/[\s\u00A0\p{Zs}]+/gu, " ").trim().toLowerCase();
  return comparavel.startsWith("problema de saude") ? MOTIVO_NO_LUGAR_DE_SAUDE : limpo;
}

function motivoDaDesistencia(posicao: VagaNoPainel["posicoes"][number]): string | null {
  if (posicao.estado !== "cancelada" || posicao.cancelamento?.causa !== "profissional") return null;
  return motivoSemDadoDeSaude(posicao.cancelamento.motivo);
}

export type PosicaoNaTela = {
  id: string;
  estado: VagaNoPainel["posicoes"][number]["estado"];
  profissional: string | null;
  /** O turno de quem ocupa (ou ocupou) o lugar: é a tela dele que mostra o código e confirma a presença. */
  turnoId: string | null;
  verificacao: VagaNoPainel["posicoes"][number]["verificacao"];
  /** A presença foi confirmada pela Equipe Frila, e não pela casa. */
  pelaEquipe: boolean;
  emAtraso: boolean;
  aCaminho: boolean;
  motivoDoCancelamento: string | null;
};

export type DetalheDaVaga = VagaNaTela & {
  local: string;
  regiao: string;
  modo: VagaNoPainel["modo"];
  lista: PosicaoNaTela[];
};

/** Cancelar a vaga inteira só faz sentido antes do turno começar, como no iOS: depois disso o servidor responde 409. */
export function podeCancelarVaga(vaga: { estado: DetalheDaVaga["estado"]; inicioEm: string }, agora: Date): boolean {
  return (vaga.estado === "publicada" || vaga.estado === "preenchida") && new Date(vaga.inicioEm).getTime() > agora.getTime();
}

/** Há o que parar? Só com um lugar em oferta, dito pelo servidor: o que não diz também não tem a operação. */
export function podePararDeProcurar(vaga: Pick<VagaNaTela, "buscaEncerrada" | "emOferta">): boolean {
  return !vaga.buscaEncerrada && vaga.emOferta !== null && vaga.emOferta > 0;
}

/** Só as vagas de pé no instante: o servidor devolve a que começa antes de `ate` e acaba depois de `de`. */
function lerPainelNoInstante(api: Api | null, casaId: string, instante: string): Promise<LeituraDoPainel> {
  const inicio = new Date(instante);
  return lerPainel(api, casaId, inicio, { de: inicio.toISOString(), ate: new Date(inicio.getTime() + 1000).toISOString() });
}

/**
 * O painel de onde sai o detalhe. Com a hora da vaga, lê só aquele instante: numa casa com muitos lugares, o painel inteiro
 * leva segundos. A hora vem do endereço: se a vaga não está nela, vale a leitura inteira.
 */
export async function lerPainelDaVaga(api: Api | null, casaId: string, vagaId: string, inicioEm: string | null, agora: Date): Promise<LeituraDoPainel> {
  if (inicioEm) {
    const leitura = await lerPainelNoInstante(api, casaId, inicioEm);
    if (leitura.estado !== "ok" || leitura.painel.vagas.some(({ vaga }) => vaga.id === vagaId)) return leitura;
  }
  return lerPainel(api, casaId, agora);
}

/**
 * A casa parou de procurar gente para a vaga deste turno? A lista de turnos não diz: quem diz é o painel, pedido só no
 * instante em que a vaga começa. `null`: a leitura falhou, demorou ou não trouxe a vaga. É "não sei", e não "não parou".
 */
export async function buscaEncerradaNaVaga(api: Api | null, casaId: string, vaga: { id: string; inicio_em: string }): Promise<boolean | null> {
  const leitura = await lerPainelNoInstante(api, casaId, vaga.inicio_em);
  const item = leitura.estado === "ok" ? leitura.painel.vagas.find((outra) => outra.vaga.id === vaga.id) : undefined;
  return item ? buscaEncerrou(item) : null;
}

/**
 * O detalhe da vaga para a casa sai do painel: o `detalhe_vaga` do contrato é do profissional e recusa a conta de
 * contratante (`422 perfil_incompativel`). Vaga fora da janela do painel, ou de outra casa, não aparece.
 */
export function detalheDaVaga(painel: Painel, vagaId: string, agora = new Date()): DetalheDaVaga | null {
  const item = painel.vagas.find((vaga) => vaga.vaga.id === vagaId);
  const [resumo] = item ? vagasParaATela({ ...painel, vagas: [item] }, agora) : [];
  if (!item || !resumo) return null;
  return {
    ...resumo,
    local: enderecoNaTela(item.vaga.local),
    regiao: item.vaga.regiao_administrativa,
    modo: item.modo,
    // Lugar cancelado que ninguém ocupou não diz nada à casa, e não entra na conta de "1 de 2".
    lista: item.posicoes.filter((posicao) => posicao.estado !== "cancelada" || posicao.profissional).map((posicao) => ({
      id: posicao.id,
      estado: posicao.estado,
      profissional: posicao.profissional?.nome ?? null,
      turnoId: posicao.turno_id,
      // Lugar vazio não tem presença a confirmar, mesmo que o banco devolva verificacao = "pendente".
      verificacao: posicao.profissional ? posicao.verificacao : null,
      pelaEquipe: posicao.profissional ? confirmadaPelaEquipe(posicao) : false,
      emAtraso: posicao.em_atraso,
      aCaminho: posicao.a_caminho_em != null,
      motivoDoCancelamento: motivoDaDesistencia(posicao),
    })),
  };
}
