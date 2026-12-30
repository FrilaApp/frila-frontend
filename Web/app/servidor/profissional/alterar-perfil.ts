/**
 * `atualizar_perfil_profissional` troca o que é enviado e deixa o resto. Cada tela manda um campo só, e nenhuma manda
 * `funcoes`: o tipo não deixa.
 */
import type { Api } from "../api";
import type { Janela } from "./cadastro";
import type { Coordenada } from "./cadastro-centros";

export type Alteracao = { disponibilidades: Janela[] } | { ponto_base: Coordenada };

export type ResultadoDaAlteracao = { ok: true } | { ok: false; motivo: "campo" | "sem_sessao" | "indisponivel" };

export async function alterarPerfil(api: Api | null, alteracao: Alteracao): Promise<ResultadoDaAlteracao> {
  if (!api) return { ok: false, motivo: "indisponivel" };
  try {
    const { data, response } = await api.POST("/rpc/atualizar_perfil_profissional", { body: alteracao, signal: AbortSignal.timeout(8000) });
    if (data) return { ok: true };
    if (response.status === 401) return { ok: false, motivo: "sem_sessao" };
    return { ok: false, motivo: response.status === 422 ? "campo" : "indisponivel" };
  } catch {
    return { ok: false, motivo: "indisponivel" };
  }
}
