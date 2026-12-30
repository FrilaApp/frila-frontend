/**
 * A área restrita fala só com a Edge Function `equipe` (contrato 0.2.152), com o token de quem entrou. Quem não pode ver
 * recebe o 404 de rota que não existe. Nenhum corpo de resposta vai a log: pode ter relato e nome.
 */
import { semConclusao } from "../sem-resposta";
import { casoUsavel } from "./caso-usavel";
import type { AmbienteDoSupabase } from "../ambiente";
import type { components, paths } from "../../contrato/tipos.gerado";
import type { EmailDaAcao, Ocultado, OperacaoDaParte2 } from "./tipos-parte-2";
import type { OperacaoDaParte3, PedidoDeInformacao } from "./tipos-parte-3";
import type { OperacaoDaParte4 } from "./tipos-parte-4";

type Esquema = components["schemas"];
/** O que vem depois de `/equipe/` em cada operação do contrato. */
export type Operacao = keyof paths extends infer Caminho ? (Caminho extends `/equipe/${infer Nome}` ? Nome : never) : never;

export type Entrada = Esquema["EquipeEntrada"];
export type MotivoNaFila = Esquema["MotivoDenuncia"];
export type CasoNaFila = Esquema["EquipeCasoNaFila"];
export type Fila = Esquema["EquipeFila"];
export type CasoAntes = Esquema["EquipeCasoAntes"];
export type CasoAberto = Omit<Esquema["EquipeCasoAberto"], "feito_por_mim"> & { ocultado?: Ocultado[]; feito_por_mim: (Esquema["EquipeAcaoFeita"] & { emails?: EmailDaAcao[] })[]; perigo_no_relato?: boolean; pedido_de_informacao?: PedidoDeInformacao | null };
export type CasoEncerrado = Esquema["EquipeCasoEncerrado"] & { feito_por_mim?: CasoAberto["feito_por_mim"] };
export type VisaoDoCaso = CasoAntes | CasoAberto | CasoEncerrado;

export type Resposta<Dados> =
  | { tipo: "ok"; dados: Dados }
  /** `caso`: como ele está agora para quem chamou, quando a recusa o traz (409). */
  | { tipo: "recusa"; status: number; codigo: string; detalhe: string | null; caso?: VisaoDoCaso }
  /** Prazo, conexão, 5xx sem código ou sucesso sem corpo: não se sabe se foi feito. */
  /** `indisponivel`: o próprio servidor respondeu o 503 dele. Só o pedido do código de entrada usa. */
  | { tipo: "sem_resposta"; indisponivel?: true };

export async function chamarArea<Dados>(
  ambiente: AmbienteDoSupabase,
  acesso: string,
  operacao: Operacao | OperacaoDaParte2 | OperacaoDaParte3 | OperacaoDaParte4,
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
    const lido = (await resposta.json().catch(() => null)) as { code?: unknown; details?: unknown; caso?: unknown } | null;
    if (semConclusao(resposta, lido, lido)) return { tipo: "sem_resposta", ...(resposta.status === 503 && lido?.code === "indisponivel" ? { indisponivel: true as const } : {}) };
    if (resposta.ok) return { tipo: "ok", dados: lido as Dados };
    return {
      tipo: "recusa",
      status: resposta.status,
      codigo: typeof lido?.code === "string" ? lido.code : "",
      detalhe: typeof lido?.details === "string" ? lido.details : null,
      ...(casoUsavel(lido?.caso) ? { caso: lido.caso } : {}),
    };
  } catch {
    return { tipo: "sem_resposta" };
  }
}
