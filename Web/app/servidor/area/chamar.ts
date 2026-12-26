/**
 * A área restrita fala só com a Edge Function `equipe` (contrato 0.2.152), com o token de quem entrou. Quem não pode ver
 * recebe o 404 de rota que não existe. Nenhum corpo de resposta vai a log: pode ter relato e nome.
 *
 * Tipos à mão até o espelho do contrato trazer a área.
 */
import { semConclusao } from "../sem-resposta";
import type { AmbienteDoSupabase } from "../ambiente";

export type Operacao = "entrada" | "codigo" | "codigo/confirmar" | "termo" | "sair" | "fila" | "caso" | "caso/assumir" | "caso/passar" | "caso/mostrar-quem-denunciou";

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

type Intervalo = { funcao: string; inicio: string; fim: string };
export type CasoAntes = CasoNaFila & { situacao: "antes_de_assumir"; versao: string; volta_para_a_fila_em: string };
export type CasoAberto = CasoNaFila & {
  situacao: "comigo";
  versao: string;
  volta_para_a_fila_em: string;
  criada_em: string;
  caminho: "comum" | "conteudo" | "foto" | "contestacao";
  relato: string | null;
  conteudo: {
    de_que_se_trata: string | null;
    campos: { rotulo: string; texto: string }[];
    no_ar: boolean | null;
    vaga: (Intervalo & { casa: string; estado: string; confirmados: number; candidaturas_pendentes: number }) | null;
    turno: Intervalo | null;
  } | null;
  denunciado: { nome: string | null; papel: string; conta_estado: "ativa" | "suspensa" | "anonimizada"; publicada_por: string | null } | null;
  contestacao: { texto: string; suspensa_em: string; suspensa_por: string; motivo_lido_pela_pessoa: string; houve_cancelamento: boolean; suspensa_ate: string | null } | null;
  tem_foto: boolean;
  /** `chave` é nula no que não se repete, como ver quem denunciou. A lista de ações cresce. */
  feito_por_mim: { em: string; acao: string; chave: string | null }[];
};
export type CasoEncerrado = { situacao: "encerrado"; id: string; protocolo_curto: string; encerrado_por: string; encerrado_por_mim: boolean; encerrado_em: string };
export type VisaoDoCaso = CasoAntes | CasoAberto | CasoEncerrado;

export type Resposta<Dados> =
  | { tipo: "ok"; dados: Dados }
  /** `caso`: como ele está agora para quem chamou, quando a recusa o traz (409). */
  | { tipo: "recusa"; status: number; codigo: string; detalhe: string | null; caso?: VisaoDoCaso }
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
    const lido = (await resposta.json().catch(() => null)) as { code?: unknown; details?: unknown; caso?: { situacao?: unknown } } | null;
    if (semConclusao(resposta, lido, lido)) return { tipo: "sem_resposta" };
    if (resposta.ok) return { tipo: "ok", dados: lido as Dados };
    return {
      tipo: "recusa",
      status: resposta.status,
      codigo: typeof lido?.code === "string" ? lido.code : "",
      detalhe: typeof lido?.details === "string" ? lido.details : null,
      ...(typeof lido?.caso?.situacao === "string" ? { caso: lido.caso as VisaoDoCaso } : {}),
    };
  } catch {
    return { tipo: "sem_resposta" };
  }
}
