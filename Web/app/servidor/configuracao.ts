import type { components } from "../contrato/tipos.gerado";
import { VERSAO_DA_WEB } from "../versao";
import { ambienteDoSupabase, ChaveProibida } from "./ambiente";
import { type Api, criarApi } from "./api";

export type ConfiguracaoDoApp = components["schemas"]["ConfiguracaoDoApp"];

export type LeituraDaConfiguracao =
  | { estado: "ok"; configuracao: ConfiguracaoDoApp }
  /** O servidor respondeu 404: a plataforma `web` ainda não tem linha em `configuracao_do_app`. */
  | { estado: "sem_configuracao" }
  /** Rede, prazo estourado ou resposta inesperada. A abertura da web nunca trava por isso. */
  | { estado: "indisponivel" }
  /** O Worker está sem o endereço ou a chave do Supabase. */
  | { estado: "nao_configurado" }
  /** A chave posta no Worker não é publicável. Nenhum pedido sai com ela. */
  | { estado: "chave_recusada" };

export const PRAZO_MS = 3000;
/** A tela de bloquear não espera por isto: ela traz os telefones de emergência. */
const PRAZO_DO_ACEITE_MS = 2000;

export async function lerConfiguracaoDoApp(
  api: Api | null,
  opcoes: { prazoMs?: number; plataforma?: "web" | "ios" } = {},
): Promise<LeituraDaConfiguracao> {
  if (!api) {
    return { estado: "nao_configurado" };
  }
  try {
    const { data, response } = await api.GET("/rpc/configuracao_do_app", {
      // A linha "ios" só serve para o link da loja (url_da_loja), que o próprio app usa.
      params: { query: { plataforma: opcoes.plataforma ?? "web", versao_app: VERSAO_DA_WEB } },
      signal: AbortSignal.timeout(opcoes.prazoMs ?? PRAZO_MS),
    });
    if (data) {
      return { estado: "ok", configuracao: data };
    }
    return { estado: response.status === 404 ? "sem_configuracao" : "indisponivel" };
  } catch {
    return { estado: "indisponivel" };
  }
}

/** Monta o cliente com as variáveis do Worker e lê a configuração. Chave de serviço vira estado, não erro 500. */
export async function lerConfiguracaoComVariaveis(
  variaveis: Parameters<typeof ambienteDoSupabase>[0],
  opcoes: { fetch?: typeof fetch; plataforma?: "web" | "ios" } = {},
): Promise<LeituraDaConfiguracao> {
  try {
    const ambiente = ambienteDoSupabase(variaveis);
    return await lerConfiguracaoDoApp(ambiente ? criarApi(ambiente, { fetch: opcoes.fetch }) : null, { plataforma: opcoes.plataforma });
  } catch (erro) {
    if (erro instanceof ChaveProibida) {
      console.error(erro.message);
      return { estado: "chave_recusada" };
    }
    throw erro;
  }
}

/**
 * Extrai `reenviar_otp_em_segundos` opcional de `configuracao_do_app` para os fluxos GoTrue direto.
 * Retorna `undefined` quando ausente, não finito, `<= 0` ou leitura indisponível (preserva fallback 60s).
 */
export function lerEsperaOtpDiretoSegundos(leitura: LeituraDaConfiguracao): number | undefined {
  if (leitura.estado !== "ok") return undefined;
  const bruto = (leitura.configuracao as { reenviar_otp_em_segundos?: unknown }).reenviar_otp_em_segundos;
  if (typeof bruto !== "number" || !Number.isFinite(bruto) || bruto <= 0) {
    return undefined;
  }
  return Math.floor(bruto);
}

/**
 * O recurso `aceite_do_bloqueio`: a frase e o aceite na tela de bloquear, o aviso do turno confirmado e o cancelamento de um
 * profissional só. `null`: não deu para ler, o que não é desligado; quem só testa o ligado segue sem eles.
 */
export async function aceiteDoBloqueioLigado(api: Api | null, aoDesistir?: () => void): Promise<boolean | null> {
  let relogio: ReturnType<typeof setTimeout> | undefined;
  const demorou = new Promise<LeituraDaConfiguracao>((seguir) => {
    relogio = setTimeout(() => {
      aoDesistir?.();
      seguir({ estado: "indisponivel" });
    }, PRAZO_DO_ACEITE_MS);
  });
  const leitura = await Promise.race([lerConfiguracaoDoApp(api), demorou]);
  clearTimeout(relogio);
  if (leitura.estado !== "ok") return null;
  return (leitura.configuracao.recursos as { aceite_do_bloqueio?: unknown } | undefined)?.aceite_do_bloqueio === true;
}
