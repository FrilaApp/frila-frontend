/**
 * A área restrita fala só com a Edge Function `equipe` (contrato 0.2.152), com o token de quem entrou. Quem não pode ver
 * recebe o 404 de rota que não existe. Nenhum corpo de resposta vai a log: pode ter relato e nome.
 *
 * Tipos à mão até o espelho do contrato trazer a área.
 */
import { semConclusao } from "../sem-resposta";
import type { AmbienteDoSupabase } from "../ambiente";

export type Operacao = "entrada" | "codigo" | "codigo/confirmar" | "termo" | "sair" | "fila";

export type Entrada = { precisa_codigo: boolean; reenviar_em_segundos: number; termo_aceito: boolean; termo_versao: string };
export type MotivoNaFila = "assedio" | "discriminacao" | "risco_seguranca" | "conteudo_intimo" | "violencia_mulher" | "outro";
export type CasoNaFila = {
  id: string;
  protocolo_curto: string;
  motivo: MotivoNaFila | null;
  tipo: "denuncia" | "foto" | "contestacao";
  /** Instante, ou só o dia quando o prazo é contado em dias. */
  decidir_ate: string;
  vencido: boolean;
  prazo_por_lei_horas: number | null;
  com_voce: boolean;
  assumido_por: string | null;
  assumido_em: string | null;
  posso_assumir: boolean;
  ultima_hora: boolean;
  decidido_por_mim: boolean;
};
export type Fila = { atualizado_em: string; existe_caso_com_roteiro_proprio: boolean; casos: CasoNaFila[] };

export type Resposta<Dados> =
  | { tipo: "ok"; dados: Dados }
  | { tipo: "recusa"; status: number; codigo: string; detalhe: string | null }
  /** Prazo, conexão, 5xx sem código ou sucesso sem corpo: não se sabe se foi feito. */
  | { tipo: "sem_resposta" };

export async function chamarArea<Dados>(
  ambiente: AmbienteDoSupabase,
  acesso: string,
  operacao: Operacao,
  corpo: Record<string, unknown> = {},
  buscar: typeof fetch = fetch,
): Promise<Resposta<Dados>> {
  try {
    const resposta = await buscar(`${ambiente.url}/functions/v1/equipe/${operacao}`, {
      method: "POST",
      headers: { apikey: ambiente.chavePublicavel, Authorization: `Bearer ${acesso}`, "Content-Type": "application/json" },
      body: JSON.stringify(corpo),
      redirect: "manual",
      signal: AbortSignal.timeout(8000),
    });
    const lido = (await resposta.json().catch(() => null)) as { code?: unknown; details?: unknown } | null;
    if (semConclusao(resposta, lido, lido)) return { tipo: "sem_resposta" };
    if (resposta.ok) return { tipo: "ok", dados: lido as Dados };
    return { tipo: "recusa", status: resposta.status, codigo: typeof lido?.code === "string" ? lido.code : "", detalhe: typeof lido?.details === "string" ? lido.details : null };
  } catch {
    return { tipo: "sem_resposta" };
  }
}
