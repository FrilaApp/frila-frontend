import type { Api } from "../api";
import { prazo } from "./casa";

type Erro = { code?: string; details?: string | null } | undefined;

export type ResultadoDoCancelamento =
  | { ok: true }
  | { ok: false; motivo: "motivo_curto" | "motivo_recusado" | "presenca_confirmada" | "vaga_encerrada" | "nao_encontrada" | "sem_permissao" | "conta_suspensa" | "sem_sessao" | "indisponivel" };

/** Cancela a vaga inteira, com motivo (RN12). O reenvio pelo mesmo autor devolve 200 sem avisar de novo. */
export async function cancelarVaga(api: Api | null, vagaId: string, motivo: string): Promise<ResultadoDoCancelamento> {
  if (!api) return { ok: false, motivo: "indisponivel" };
  try {
    const { data, error, response } = await api.POST("/rpc/cancelar_vaga", { body: { vaga_id: vagaId, motivo }, signal: prazo() });
    if (data) return { ok: true };
    if (response.status === 401) return { ok: false, motivo: "sem_sessao" };
    if (response.status === 403) return { ok: false, motivo: error?.details === "conta_suspensa" ? "conta_suspensa" : "sem_permissao" };
    if (response.status === 404) return { ok: false, motivo: "nao_encontrada" };
    if (response.status === 409) return { ok: false, motivo: error?.details === "presenca_confirmada" ? "presenca_confirmada" : "vaga_encerrada" };
    if (response.status === 422 && error?.details === "motivo") {
      return { ok: false, motivo: error.code === "campo_obrigatorio" ? "motivo_curto" : "motivo_recusado" };
    }
    return { ok: false, motivo: "indisponivel" };
  } catch {
    return { ok: false, motivo: "indisponivel" };
  }
}

/** A operação é da 0.2.138, e o espelho do contrato ainda não a traz: quando trouxer, este tipo sai. */
type ApiComParar = {
  POST(
    rota: "/rpc/parar_de_procurar",
    pedido: { body: { vaga_id: string }; signal: AbortSignal },
  ): Promise<{ data?: { vaga_id: string; estado: string; busca_encerrada_em: string }; error?: Erro; response: Response }>;
};

export type ResultadoDeParar =
  | { ok: true }
  | { ok: false; motivo: "ja_acabou" | "nao_encontrada" | "perfil_incompativel" | "sem_permissao" | "conta_suspensa" | "sem_sessao" | "indisponivel" };

/** Fecha os lugares vazios, as candidaturas e as chamadas; quem já aceitou continua. Repetir devolve 200, sem avisar de novo. */
export async function pararDeProcurar(api: Api | null, vagaId: string): Promise<ResultadoDeParar> {
  if (!api) return { ok: false, motivo: "indisponivel" };
  try {
    const { data, error, response } = await (api as unknown as ApiComParar).POST("/rpc/parar_de_procurar", { body: { vaga_id: vagaId }, signal: prazo() });
    if (data) return { ok: true };
    if (response.status === 401) return { ok: false, motivo: "sem_sessao" };
    if (response.status === 403) return { ok: false, motivo: error?.details === "conta_suspensa" ? "conta_suspensa" : "sem_permissao" };
    if (response.status === 404) return { ok: false, motivo: "nao_encontrada" };
    if (response.status === 409) return { ok: false, motivo: "ja_acabou" };
    if (response.status === 422 && error?.code === "perfil_incompativel") return { ok: false, motivo: "perfil_incompativel" };
    return { ok: false, motivo: "indisponivel" };
  } catch {
    return { ok: false, motivo: "indisponivel" };
  }
}

export type MotivoDaRepublicacao =
  | "horario_invalido"
  | "selecao_sem_antecedencia"
  | "vaga_oculta"
  | "texto_recusado"
  | "valor_recusado"
  | "posicoes_recusadas"
  | "funcao_recusada"
  | "cadastro_da_casa"
  | "sem_endereco_ou_responsavel"
  | "dado_recusado"
  | "ja_republicada"
  | "sem_posicoes_restantes"
  | "republicacao_indisponivel"
  | "nao_encontrada"
  | "sem_permissao"
  | "conta_suspensa"
  | "sem_sessao"
  | "indisponivel";

export type ResultadoDaRepublicacao = { ok: true; vagaId: string } | { ok: false; motivo: MotivoDaRepublicacao };

// A cópia leva tudo da vaga de origem: se uma regra recusar algum dado agora (filtro de texto, piso de valor...), o
// servidor diz qual em `details` e a casa precisa saber o que mudou para publicar uma vaga nova.
const MOTIVO_DO_CAMPO: Partial<Record<string, MotivoDaRepublicacao>> = {
  observacoes: "texto_recusado",
  traje: "texto_recusado",
  responsavel_local: "texto_recusado",
  valor_centavos: "valor_recusado",
  posicoes: "posicoes_recusadas",
  funcao_id: "funcao_recusada",
  ponto: "cadastro_da_casa",
  local: "cadastro_da_casa",
  regiao_administrativa: "cadastro_da_casa",
  inicio_em: "horario_invalido",
  fim_em: "horario_invalido",
};

/**
 * A vaga de origem perdeu o endereço ou quem recebe (exclusão de conta, prazo ou moderação): o servidor recusa a cópia
 * como campo que falta. Repetir nunca adianta.
 */
export const faltaNaVaga = (erro: { code?: string; details?: string | null } | undefined) =>
  erro?.code === "campo_obrigatorio" && (erro.details === "local" || erro.details === "responsavel_local");

function recusaDaRepublicacao(status: number, error: Erro): MotivoDaRepublicacao {
  if (status === 401) return "sem_sessao";
  if (status === 403) return error?.details === "conta_suspensa" ? "conta_suspensa" : "sem_permissao";
  if (status === 404) return "nao_encontrada";
  if (status !== 422 || !error) return "indisponivel";
  if (error.code === "horario_invalido" || error.code === "selecao_sem_antecedencia" || error.code === "vaga_oculta") return error.code;
  if (faltaNaVaga(error)) return "sem_endereco_ou_responsavel";
  if (error.code === "campo_invalido") return MOTIVO_DO_CAMPO[error.details ?? ""] ?? "dado_recusado";
  if (error.code === "republicacao_indisponivel") {
    if (error.details === "ja_republicada" || error.details === "sem_posicoes_restantes") return error.details;
    return "republicacao_indisponivel";
  }
  return "indisponivel";
}

/**
 * A chave da cópia sai da chave da página mais o dia e o horário: os mesmos dados dão sempre a mesma chave, e o reenvio
 * devolve a cópia já gravada; outro horário dá outra chave, e a cópia antiga não volta no lugar da nova. Nada precisa
 * voltar para a página, então a rede pode cair em qualquer ponto.
 */
export async function chaveDaCopia(chaveDaPagina: string, dia: string, inicio: string, fim: string): Promise<string> {
  const resumo = new Uint8Array(await crypto.subtle.digest("SHA-256", new TextEncoder().encode([chaveDaPagina.toLowerCase(), dia, inicio, fim].join("|"))));
  // UUID versão 8: 128 bits do resumo, com a versão e a variante nos lugares do formato.
  const bytes = Array.from(resumo.slice(0, 16), (byte, i) => (i === 6 ? (byte & 0x0f) | 0x80 : i === 8 ? (byte & 0x3f) | 0x80 : byte));
  const hex = bytes.map((byte) => byte.toString(16).padStart(2, "0")).join("");
  return [hex.slice(0, 8), hex.slice(8, 12), hex.slice(12, 16), hex.slice(16, 20), hex.slice(20)].join("-");
}

/** Repete a vaga com outro dia e horário (RF05): o servidor copia todo o resto da origem. */
export async function republicarVaga(
  api: Api | null,
  pedido: { vaga_id: string; inicio_em: string; fim_em: string; chave: string },
): Promise<ResultadoDaRepublicacao> {
  if (!api) return { ok: false, motivo: "indisponivel" };
  try {
    const { data, error, response } = await api.POST("/rpc/republicar_vaga", { body: pedido, signal: prazo() });
    return data ? { ok: true, vagaId: data.vaga_id } : { ok: false, motivo: recusaDaRepublicacao(response.status, error) };
  } catch {
    return { ok: false, motivo: "indisponivel" };
  }
}

/** Publica em urgência os lugares que a seleção deixou vazios, no mesmo turno e valor (RN24). */
export async function republicarRestantes(api: Api | null, vagaId: string, chave: string): Promise<ResultadoDaRepublicacao> {
  if (!api) return { ok: false, motivo: "indisponivel" };
  try {
    const { data, error, response } = await api.POST("/rpc/republicar_posicoes_restantes", { body: { vaga_id: vagaId, chave }, signal: prazo() });
    return data ? { ok: true, vagaId: data.vaga_id } : { ok: false, motivo: recusaDaRepublicacao(response.status, error) };
  } catch {
    return { ok: false, motivo: "indisponivel" };
  }
}
