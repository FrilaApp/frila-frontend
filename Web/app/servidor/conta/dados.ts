/**
 * Os próprios dados (2.11): exportar (Edge Function `exportar-meus-dados`, o JSON vem no corpo e não fica guardado
 * em lugar nenhum) e excluir a conta (`excluir-conta`, definitivo: anonimiza e apaga a credencial). Só do Worker, com o
 * token de quem entrou e a chave publicável; o JSON exportado é dado pessoal: não vai a log, cookie nem URL.
 */
import createClient from "openapi-fetch";

import type { components, paths } from "../../contrato/tipos.gerado";
import type { AmbienteDoSupabase } from "../ambiente";
import { cookieDoAparelho } from "../push";
import { cookieDoDispositivo, cookiesDeSaida, ehPedidoSeguro, lerCookieDoDispositivo, type AuthDaSessao } from "../sessao";
import { apagarPedidoDaExclusao } from "./apple";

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

export type Exclusao = { ok: true } | { ok: false; motivo: "administrador_unico" | "sem_sessao" | "indisponivel" };

/**
 * Idempotente no servidor: reenviar depois de uma resposta perdida devolve 202 de novo.
 * `codigoDaApple`: autorização nova, só de quem tem "Entrar com a Apple"; o servidor usa para revogar o acesso.
 */
export async function excluirConta(funcoes: FuncoesDoUsuario | null, codigoDaApple?: string): Promise<Exclusao> {
  if (!funcoes) return { ok: false, motivo: "indisponivel" };
  try {
    const apple = codigoDaApple ? { apple_authorization_code: codigoDaApple, apple_origem: "web" as const } : {};
    const { data, error, response } = await funcoes.POST("/excluir-conta", { body: { confirmar: true, ...apple }, signal: AbortSignal.timeout(15000) });
    if (data || response.status === 202) return { ok: true };
    if (response.status === 401) return { ok: false, motivo: "sem_sessao" };
    if (response.status === 409 && error?.code === "administrador_unico") return { ok: false, motivo: "administrador_unico" };
    return { ok: false, motivo: "indisponivel" };
  } catch {
    return { ok: false, motivo: "indisponivel" };
  }
}

/**
 * Exclui e, sem resposta boa do servidor, pergunta ao Auth se a sessão ainda existe. De dois pedidos juntos (duas voltas
 * da Apple, dois envios), o segundo recebe 502 porque a credencial já saiu: sem isto, mostraria falha depois de excluída.
 */
export async function excluirContaDaSessao(
  funcoes: FuncoesDoUsuario | null,
  auth: Pick<AuthDaSessao, "conferir"> | null,
  acesso: string,
  codigoDaApple?: string,
): Promise<Exclusao> {
  const exclusao = await excluirConta(funcoes, codigoDaApple);
  if (exclusao.ok || exclusao.motivo !== "indisponivel") return exclusao;
  const sessao = await auth?.conferir(acesso);
  return sessao && !sessao.ok && sessao.motivo === "recusada" ? { ok: true } : exclusao;
}

/** Conta excluída: saem os cookies da sessão, do dispositivo, do push (achado A7 do Juiz) e do pedido à Apple. */
export function cabecalhosDaContaExcluida(request: Request): Headers {
  const seguro = ehPedidoSeguro(request);
  const cabecalhos = new Headers();
  for (const linha of cookiesDeSaida(seguro)) cabecalhos.append("Set-Cookie", linha);
  if (lerCookieDoDispositivo(request)) cabecalhos.append("Set-Cookie", cookieDoDispositivo(null, seguro));
  cabecalhos.append("Set-Cookie", cookieDoAparelho(null, seguro));
  return apagarPedidoDaExclusao(request, cabecalhos);
}
