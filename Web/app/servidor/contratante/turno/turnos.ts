/**
 * O dia do turno, do lado da casa: as casas da conta (meus_estabelecimentos) e os turnos de uma casa
 * (meus_turnos?estabelecimento_id). Os gestos do dia (código, confirmação, atraso) ficam em `presenca.ts`.
 */
import type { components } from "../../../contrato/tipos.gerado";
import type { Api } from "../../api";
import { recusaDaCasa } from "../casa";

export type CasaDaConta = components["schemas"]["EstabelecimentoDaConta"];
export type TurnoDaCasa = components["schemas"]["Turno"];

export const UUID = /^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$/i;
export const prazo = (ms: number) => AbortSignal.timeout(ms);

export type LeituraDasCasas =
  | { estado: "ok"; casas: CasaDaConta[] }
  | { estado: "perfil_incompativel" | "conta_suspensa" | "indisponivel" };

/** Lista vazia é legítima (conta nova, antes do primeiro cadastro); conta de profissional recebe 422. */
export async function listarMinhasCasas(api: Api | null): Promise<LeituraDasCasas> {
  if (!api) return { estado: "indisponivel" };
  try {
    const { data, response } = await api.GET("/rpc/meus_estabelecimentos", { signal: prazo(5000) });
    if (data) return { estado: "ok", casas: data };
    if (response.status === 422) return { estado: "perfil_incompativel" };
    return { estado: response.status === 403 ? "conta_suspensa" : "indisponivel" };
  } catch {
    return { estado: "indisponivel" };
  }
}

/** `demorou`: o prazo venceu. É o sinal de histórico grande demais: repetir na hora tende a dar no mesmo. */
export type LeituraDosTurnosDaCasa = { estado: "ok"; turnos: TurnoDaCasa[] } | { estado: "sem_permissao" | "conta_suspensa" | "indisponivel"; demorou?: true };

/** Hoje e os próximos primeiro (ordem do servidor). Quem não é membro da casa recebe 403. */
export async function listarTurnosDaCasa(api: Api | null, casaId: string, prazoMs = 5000): Promise<LeituraDosTurnosDaCasa> {
  if (!UUID.test(casaId)) return { estado: "sem_permissao" };
  if (!api) return { estado: "indisponivel" };
  try {
    const { data, error, response } = await api.GET("/rpc/meus_turnos", {
      params: { query: { estabelecimento_id: casaId } },
      signal: prazo(prazoMs),
    });
    if (data) return { estado: "ok", turnos: data };
    return { estado: response.status === 403 ? recusaDaCasa(error) : "indisponivel" };
  } catch (erro) {
    return { estado: "indisponivel", ...((erro as Error | null)?.name === "TimeoutError" ? { demorou: true as const } : {}) };
  }
}

/** A casa da tela: a do endereço (?casa=), se for da conta; senão a primeira (a lista vem por nome). */
export function casaDaTela(casas: CasaDaConta[], pedida: string | null): CasaDaConta | null {
  return casas.find((casa) => casa.id === pedida) ?? casas[0] ?? null;
}

/** Começou, não acabou e a pessoa não saiu. Só o turno de pé: cancelado ou já cumprido não está em andamento. */
export function emAndamento(turno: TurnoDaCasa, agora: Date): boolean {
  const [inicio, fim] = [Date.parse(turno.vaga.inicio_em), Date.parse(turno.vaga.fim_em)];
  return turno.estado === "confirmada" && !turno.checkout_em && inicio <= agora.getTime() && agora.getTime() < fim;
}

/** Já acabou: passou do fim ou a pessoa saiu. O agendador do servidor leva uns minutos para trocar o estado. */
export const acabou = (turno: TurnoDaCasa, agora: Date): boolean =>
  turno.estado === "cumprida" || (turno.estado === "confirmada" && (Boolean(turno.checkout_em) || Date.parse(turno.vaga.fim_em) <= agora.getTime()));

const QUINZE_MIN = 15 * 60_000;

/**
 * A reabertura por atraso, pelas regras do servidor (contrato 0.2.107): abre 15 minutos depois do início ou do aceite, o
 * que vier por último; quem aceitou a 15 minutos do início, ou depois, não leva falta; na última hora, a vaga não reabre.
 * Sem `confirmado_em`, vale a regra comum. É para a tela avisar antes; quem decide é o servidor.
 */
export function reaberturaPorAtraso(turno: TurnoDaCasa, agora: Date): { pode: boolean; desdeOAceite: boolean; semFalta: boolean; reabre: boolean } {
  const inicio = Date.parse(turno.vaga.inicio_em);
  const aceite = turno.confirmado_em ? Date.parse(turno.confirmado_em) : null;
  const desdeOAceite = aceite !== null && aceite > inicio;
  return {
    pode: turno.estado === "confirmada" && turno.checkin_em === null && agora.getTime() >= (desdeOAceite ? aceite : inicio) + QUINZE_MIN,
    desdeOAceite,
    semFalta: aceite !== null && aceite >= inicio - QUINZE_MIN,
    reabre: agora.getTime() < Date.parse(turno.vaga.fim_em) - 4 * QUINZE_MIN,
  };
}

/**
 * Em que pé está a chegada, pelo que o turno diz; quem decide a verificação é o servidor. No turno cancelado só vale o que já
 * foi registrado: sem isso, `null`, porque a casa não espera mais a chegada nem tem presença a confirmar.
 */
export function chegadaDo(turno: TurnoDaCasa): "saiu" | "verificada" | "naoVerificada" | "pendente" | "aCaminho" | "aguardando" | null {
  if (turno.checkout_em) return "saiu";
  if (turno.verificacao === "verificado") return "verificada";
  if (turno.verificacao === "nao_verificado") return "naoVerificada";
  if (turno.estado === "cancelada") return null;
  if (turno.checkin_em) return "pendente";
  return turno.a_caminho_em ? "aCaminho" : "aguardando";
}
