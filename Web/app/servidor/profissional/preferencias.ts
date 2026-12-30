/**
 * Preferências do profissional para receber chamadas (definir_preferencia_chamadas). A leitura vem do perfil
 * detalhado (`preferencia_chamadas`). Ligar "Aceito chamadas diretas" manda a versão do texto que a tela mostrou
 * ('busca-1', decisão da Bússola de 17/11/2026: o mesmo texto do iOS), porque o servidor guarda esse registro (LGPD).
 */
import type { components } from "../../contrato/tipos.gerado";
import type { Api } from "../api";

export type Preferencias = components["schemas"]["PreferenciaChamadas"];
export const VERSAO_DO_TEXTO_DA_BUSCA = "busca-1";
export const ANTECEDENCIAS = [2, 6, 24, 48] as const;
export type Antecedencia = (typeof ANTECEDENCIAS)[number];

/** Data civil que existe: o JavaScript lê 31 de fevereiro como 3 de março. */
export function dataQueExiste(texto: string): boolean {
  const lida = new Date(`${texto}T00:00:00Z`);
  return /^\d{4}-\d{2}-\d{2}$/.test(texto) && !Number.isNaN(lida.getTime()) && lida.toISOString().startsWith(texto);
}

export type Alteracao = {
  /** Como a pausa e a chave: `null` quando a pessoa não mexeu, e aí o servidor fica com o que tem. */
  aceitaDeQuemJaTrabalhou: boolean | null;
  antecedenciaMinimaH: Antecedencia | null;
  /** Só quando a pessoa mexeu na pausa: `null` tira a pausa no servidor, inclusive a posta em outro aparelho. */
  pausadoAte?: string | null;
  /** Só quando a pessoa mudou a chave nesta tela (cada vez que liga, o servidor registra). */
  aceitaChamadas: boolean | null;
};

export type ResultadoDasPreferencias =
  | { ok: true }
  | { ok: false; motivo: "pausa_no_passado" | "recurso_desligado" | "sem_sessao" | "indisponivel" };

export async function salvarPreferencias(api: Api | null, alteracao: Alteracao): Promise<ResultadoDasPreferencias> {
  if (typeof alteracao.pausadoAte === "string" && !dataQueExiste(alteracao.pausadoAte)) return { ok: false, motivo: "pausa_no_passado" };
  const corpo = {
    ...(alteracao.aceitaDeQuemJaTrabalhou === null ? {} : { aceita_de_quem_ja_trabalhou: alteracao.aceitaDeQuemJaTrabalhou }),
    ...(alteracao.antecedenciaMinimaH === null ? {} : { antecedencia_minima_h: alteracao.antecedenciaMinimaH }),
    ...(alteracao.pausadoAte === undefined ? {} : { pausado_ate: alteracao.pausadoAte }),
    ...(alteracao.aceitaChamadas === null
      ? {}
      : alteracao.aceitaChamadas
        ? { aceita_chamadas: true, versao_texto_busca: VERSAO_DO_TEXTO_DA_BUSCA }
        : { aceita_chamadas: false }),
  };
  // Nada mexido, nada enviado: o servidor recusa pedido sem campo, e não há o que mudar.
  if (Object.keys(corpo).length === 0) return { ok: true };
  if (!api) return { ok: false, motivo: "indisponivel" };
  try {
    const { data, error, response } = await api.POST("/rpc/definir_preferencia_chamadas", {
      body: corpo,
      signal: AbortSignal.timeout(8000),
    });
    if (data) return { ok: true };
    if (response.status === 401) return { ok: false, motivo: "sem_sessao" };
    if (response.status === 403 && error?.details === "recurso_desligado") return { ok: false, motivo: "recurso_desligado" };
    if (response.status === 422 && error?.details === "pausado_ate") return { ok: false, motivo: "pausa_no_passado" };
    return { ok: false, motivo: "indisponivel" };
  } catch {
    return { ok: false, motivo: "indisponivel" };
  }
}
