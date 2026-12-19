/**
 * O profissional sai por conta própria da equipe de confiança de um estabelecimento (sair_da_equipe, contrato 0.2.72,
 * LGPD art. 18). Sem penalidade nem aviso à casa. Quem decide é o servidor; aqui só se traduz a recusa.
 */
import type { Api } from "../api";
import { ehUuid } from "../contratante/publicar-vaga";

export type FalhaAoSair = "conta_suspensa" | "so_profissional" | "sem_sessao" | "indisponivel";
export type SaidaDaEquipe =
  | { ok: true }
  /** 422 campo_invalido: já não está na equipe (saiu em outro aparelho, ou a casa removeu). A tela só relê a lista. */
  | { ok: false; motivo: "nao_esta_na_equipe" }
  | { ok: false; motivo: FalhaAoSair };

export async function sairDaEquipe(api: Api | null, estabelecimentoId: string): Promise<SaidaDaEquipe> {
  if (!ehUuid(estabelecimentoId)) return { ok: false, motivo: "nao_esta_na_equipe" };
  if (!api) return { ok: false, motivo: "indisponivel" };
  try {
    const { error, response } = await api.POST("/rpc/sair_da_equipe", {
      body: { estabelecimento_id: estabelecimentoId },
      signal: AbortSignal.timeout(8000),
    });
    // A resposta é vazia: o que diz que deu certo é o status.
    if (response.ok) return { ok: true };
    if (response.status === 401) return { ok: false, motivo: "sem_sessao" };
    if (response.status === 403) return { ok: false, motivo: error?.details === "conta_suspensa" ? "conta_suspensa" : "so_profissional" };
    if (response.status === 422 && error?.code === "campo_invalido") return { ok: false, motivo: "nao_esta_na_equipe" };
    return { ok: false, motivo: "indisponivel" };
  } catch {
    return { ok: false, motivo: "indisponivel" };
  }
}
