/**
 * Os próprios dados (2.11): exportar (Edge Function `exportar-meus-dados`, o JSON vem no corpo e não fica guardado
 * em lugar nenhum) e excluir a conta (`excluir-conta`, definitivo: anonimiza e apaga a credencial). Só do Worker, com o
 * token de quem entrou e a chave publicável; o JSON exportado é dado pessoal: não vai a log, cookie nem URL.
 */
import createClient from "openapi-fetch";

import type { components, paths } from "../../contrato/tipos.gerado";
import type { AmbienteDoSupabase } from "../ambiente";
import { esquecerAparelhos } from "../push";
import { cookieDoDispositivo, cookiesDeSaida, ehPedidoSeguro, lerCookieDoDispositivo, type AuthDaSessao } from "../sessao";
import { apagarPedidoDaExclusao } from "./apple";
import { cookiesDeExcluida } from "./aviso-de-excluida";

export type MeusDados = components["schemas"]["MeusDados"];

export function criarFuncoesDoUsuario(ambiente: AmbienteDoSupabase, acesso: string, opcoes: { fetch?: typeof fetch } = {}) {
  return createClient<paths>({
    baseUrl: `${ambiente.url}/functions/v1`,
    headers: { apikey: ambiente.chavePublicavel, Authorization: `Bearer ${acesso}` },
    fetch: opcoes.fetch,
  });
}
export type FuncoesDoUsuario = ReturnType<typeof criarFuncoesDoUsuario>;

export type Exportacao = { ok: true; dados: MeusDados } | { ok: false; motivo: "sem_conta" | "sem_sessao" | "indisponivel" };

export async function exportarMeusDados(funcoes: FuncoesDoUsuario | null): Promise<Exportacao> {
  if (!funcoes) return { ok: false, motivo: "indisponivel" };
  try {
    const { data, response } = await funcoes.POST("/exportar-meus-dados", { signal: AbortSignal.timeout(15000) });
    if (data) return { ok: true, dados: data };
    if (response.status === 401) return { ok: false, motivo: "sem_sessao" };
    // Sessão sem conta (antes do cadastro): não há o que exportar.
    if (response.status === 404) return { ok: false, motivo: "sem_conta" };
    return { ok: false, motivo: "indisponivel" };
  } catch {
    return { ok: false, motivo: "indisponivel" };
  }
}

/** `nao_confirmada`: a resposta se perdeu e a conferência também falhou. A conta pode ter sido excluída. */
export type Exclusao = { ok: true; turnosCancelados?: number } | { ok: false; motivo: "administrador_unico" | "indisponivel" | "nao_confirmada" };

/** O servidor termina em até 12 s (10 s de prazo e 2 s para o COMMIT, frila-backend #775); o resto é a ida pela rede. */
const FIM_DA_EXCLUSAO_NO_SERVIDOR_MS = 13_500;

/**
 * `sem_resposta`: o pedido saiu e a conexão caiu ou o prazo venceu; o servidor ainda pode estar excluindo.
 * `sem_sessao` (401) não diz se a conta existe: vem quando ela já foi excluída e também quando o Auth do servidor falha.
 * `codigoDaApple`: autorização nova, só de quem tem "Entrar com a Apple"; o servidor usa para revogar o acesso.
 */
export async function excluirConta(funcoes: FuncoesDoUsuario | null, codigoDaApple?: string): Promise<Exclusao | { ok: false; motivo: "sem_resposta" | "sem_sessao" }> {
  if (!funcoes) return { ok: false, motivo: "indisponivel" };
  try {
    const apple = codigoDaApple ? { apple_authorization_code: codigoDaApple, apple_origem: "web" as const } : {};
    const { data, error, response } = await funcoes.POST("/excluir-conta", { body: { confirmar: true, ...apple }, signal: AbortSignal.timeout(15000) });
    // O reenvio de uma exclusão já feita responde 0: aí o número não diz nada, e a tela não o mostra.
    if (data || response.status === 202) return { ok: true, ...(data?.turnos_cancelados ? { turnosCancelados: data.turnos_cancelados } : {}) };
    if (response.status === 401) return { ok: false, motivo: "sem_sessao" };
    if (response.status === 409 && error?.code === "administrador_unico") return { ok: false, motivo: "administrador_unico" };
    return { ok: false, motivo: "indisponivel" };
  } catch {
    return { ok: false, motivo: "sem_resposta" };
  }
}

/**
 * Exclui e, sem resposta boa do servidor, pergunta ao Auth se a conta ainda existe antes de dizer que falhou: ela
 * pode ter sido excluída com a resposta perdida, ou por outro pedido que chegou junto (duas voltas da Apple, dois envios).
 * Se a conexão caiu antes, espera o servidor acabar: conferir cedo demais diria "não foi excluída" no meio da exclusão.
 */
export async function excluirContaDaSessao(
  funcoes: FuncoesDoUsuario | null,
  auth: Pick<AuthDaSessao, "conferir"> | null,
  acesso: string,
  codigoDaApple?: string,
): Promise<Exclusao> {
  const inicio = Date.now();
  const exclusao = await excluirConta(funcoes, codigoDaApple);
  if (exclusao.ok || exclusao.motivo === "administrador_unico" || exclusao.motivo === "nao_confirmada") return exclusao;
  const semResposta = exclusao.motivo === "sem_resposta";
  const falta = FIM_DA_EXCLUSAO_NO_SERVIDOR_MS - (Date.now() - inicio);
  if (semResposta && falta > 0) await new Promise((seguir) => setTimeout(seguir, falta));
  const sessao = await auth?.conferir(acesso);
  if (sessao && !sessao.ok && sessao.contaApagada) return { ok: true };
  // Só a sessão acabou (a pessoa saiu em outra aba, ou encerrou os dispositivos): isso não diz nada sobre a conta.
  if (sessao && !sessao.ok && sessao.motivo === "recusada") return { ok: false, motivo: "nao_confirmada" };
  // O servidor disse que falhou, ou a conta ainda está de pé: não foi excluída.
  return { ok: false, motivo: exclusao.motivo !== "indisponivel" && !sessao?.ok ? "nao_confirmada" : "indisponivel" };
}

/** Conta excluída: saem os cookies da sessão, do dispositivo, do push (achado A7 do Juiz) e do pedido à Apple, e a entrada fica sabendo. */
export function cabecalhosDaContaExcluida(request: Request, turnosCancelados = 0): Headers {
  const seguro = ehPedidoSeguro(request);
  const cabecalhos = new Headers();
  for (const linha of cookiesDeSaida(seguro)) cabecalhos.append("Set-Cookie", linha);
  if (lerCookieDoDispositivo(request)) cabecalhos.append("Set-Cookie", cookieDoDispositivo(null, seguro));
  for (const linha of esquecerAparelhos(request, seguro)) cabecalhos.append("Set-Cookie", linha);
  for (const linha of cookiesDeExcluida(request, turnosCancelados)) cabecalhos.append("Set-Cookie", linha);
  return apagarPedidoDaExclusao(request, cabecalhos);
}
