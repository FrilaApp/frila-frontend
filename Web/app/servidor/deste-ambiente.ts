import { env } from "cloudflare:workers";

import { ambienteDoSupabase, clienteDoGoogleDireto, listaDeEmailsDeDemonstracao } from "./ambiente";
import { criarAuth } from "./auth";
import { lerConfiguracaoComVariaveis, lerEsperaOtpDiretoSegundos } from "./configuracao";
import { criarFuncoesDoUsuario } from "./conta/dados";
import { fotoDoPerfil } from "./contratante/foto-do-perfil";
import { clienteDaFoto } from "./profissional/foto";
import { chavesDoIp, criarApiDoUsuario } from "./saida-rest";
import type { SessaoAtual } from "./sessao";

/** Cliente do Auth com as variáveis deste Worker. `null` quando o ambiente está sem o endereço do Supabase. */
export function authDesteAmbiente() {
  const ambiente = ambienteDoSupabase(env);
  return ambiente ? criarAuth(ambiente, { chavesIp: chavesDoIpDesteAmbiente(), documentoLigado: (env as { LOGIN_DOCUMENTO?: string }).LOGIN_DOCUMENTO === "ligado" }) : null;
}

/**
 * Chaves da assinatura do IP do visitante (B-116, `saida-rest.ts`): secret opcional `IP_VISITANTE_HMAC` e var
 * `IP_VISITANTE_HMAC_ID`. Sem o secret (local, testes), a chamada sai sem os cabeçalhos.
 */
export function chavesDoIpDesteAmbiente() {
  return chavesDoIp(env as { IP_VISITANTE_HMAC?: string; IP_VISITANTE_HMAC_ID?: string });
}

/** Cliente da API com o token de quem entrou e o IP do visitante assinado na saída (a sessão leva os dois). */
export function apiDoUsuario(sessao: SessaoAtual) {
  const ambiente = ambienteDoSupabase(env);
  return ambiente ? criarApiDoUsuario(ambiente, sessao, { chaves: chavesDoIpDesteAmbiente() }) : null;
}

/** Edge Functions com o token de quem entrou (exportar os dados, excluir a conta). */
export function funcoesDoUsuario(acesso: string) {
  const ambiente = ambienteDoSupabase(env);
  return ambiente ? criarFuncoesDoUsuario(ambiente, acesso) : null;
}

/** A miniatura do perfil do profissional, como `data:` (o Worker busca; o token do link não vai ao navegador). */
export async function fotoDoProfissional(sessao: SessaoAtual, profissionalId: string): Promise<string | null> {
  const ambiente = ambienteDoSupabase(env);
  return ambiente ? fotoDoPerfil(ambiente, sessao, profissionalId, { chaves: chavesDoIpDesteAmbiente() }) : null;
}

/**
 * Enviar e trocar a foto de perfil? Só onde o Worker tem `FOTO_ENVIAR = "ligado"` (dev). No Prod a variável não existe
 * até a análise das fotos voltar a rodar (foto enviada antes disso ficaria presa). Ver e remover não passam por aqui.
 */
export function fotoEnviarLigado(): boolean {
  return (env as { FOTO_ENVIAR?: string }).FOTO_ENVIAR === "ligado";
}

/**
 * A tela "Profissionais" da casa (/casa/profissionais) e o link no painel? Só onde o Worker tem
 * `PROFISSIONAIS_DA_CASA = "ligado"` (dev e Prod).
 */
export function profissionaisDaCasaLigado(): boolean {
  return (env as { PROFISSIONAIS_DA_CASA?: string }).PROFISSIONAIS_DA_CASA === "ligado";
}

/** O aviso do turno confirmado antes de bloquear? Só com `AVISO_BLOQUEIO_COM_TURNO = "ligado"` (dev), até o Prod seguir a regra. */
export function avisoDoBloqueioLigado(): boolean {
  return (env as { AVISO_BLOQUEIO_COM_TURNO?: string }).AVISO_BLOQUEIO_COM_TURNO === "ligado";
}

/**
 * A denúncia aberta de uma vaga manda `vaga_id` (contrato 0.2.139)? Só com `VAGA_ID_NA_DENUNCIA = "ligado"` (teste): o
 * servidor que ainda não aceita o parâmetro recusa a denúncia inteira.
 */
export function vagaNaDenunciaLigada(): boolean {
  return (env as { VAGA_ID_NA_DENUNCIA?: string }).VAGA_ID_NA_DENUNCIA === "ligado";
}

/** "Parar de procurar" na vaga da casa (contrato 0.2.138)? Só com `PARAR_DE_PROCURAR = "ligado"` (dev e Prod). */
export function pararDeProcurarLigado(): boolean {
  return (env as { PARAR_DE_PROCURAR?: string }).PARAR_DE_PROCURAR === "ligado";
}

/**
 * O texto "Para comparar" ao publicar (contrato 0.2.142)? Só com `VALOR_PARA_COMPARAR = "ligado"` (dev), e ainda depende do
 * recurso `valor_sugerido` do servidor.
 */
export function valorParaCompararLigado(): boolean {
  return (env as { VALOR_PARA_COMPARAR?: string }).VALOR_PARA_COMPARAR === "ligado";
}

/** O que a tela da própria foto de perfil usa para falar com o servidor (`profissional/foto.ts`). */
export function fotoDesteAmbiente(sessao: SessaoAtual) {
  const ambiente = ambienteDoSupabase(env);
  return ambiente ? clienteDaFoto(ambiente, sessao, { chaves: chavesDoIpDesteAmbiente() }) : null;
}

/**
 * A área restrita (`/app/equipe`) existe? Só com `EQUIPE_AREA = "ligado"`, que no `wrangler.jsonc` está só no ambiente de
 * teste. Sem a chave, o endereço é um "não encontrado" como qualquer outro.
 */
/**
 * A página pública de denúncia, para quem não tem conta: chave própria do Worker, e não recurso do servidor. Depois de
 * ligada fica ligada: o aviso vale mesmo que o esconder automático se desligue. Desligada em todo ambiente até o dia.
 */
export function paginaSemContaLigada(): boolean {
  return (env as { DENUNCIA_SEM_CONTA?: string }).DENUNCIA_SEM_CONTA === "ligado";
}

export function areaDaEquipeLigada(): boolean {
  return (env as { EQUIPE_AREA?: string }).EQUIPE_AREA === "ligado";
}

/** E-mails da conta de demonstração aceitos neste ambiente: vêm do segredo opcional EMAILS_DE_DEMONSTRACAO (sem ele, lista vazia). */
export function emailsDeDemonstracao(): Set<string> {
  return listaDeEmailsDeDemonstracao((env as { EMAILS_DE_DEMONSTRACAO?: string }).EMAILS_DE_DEMONSTRACAO);
}

/** "Continuar com a Apple" só fica visível/ativo quando APPLE_ENTRAR === "ligado" (DEV; ausente em produção). */
export function appleEntrarLigado(): boolean {
  return (env as { APPLE_ENTRAR?: string }).APPLE_ENTRAR === "ligado";
}

/**
 * Services ID da Apple: com ele, excluir a conta de quem entra com a Apple passa pela Apple antes (`conta/apple.ts`).
 * Sem a variável (Prod, até o endereço de volta estar cadastrado na Apple), a exclusão segue direta.
 */
export function appleServicesId(): string | null {
  return (env as { APPLE_SERVICES_ID?: string }).APPLE_SERVICES_ID?.trim() || null;
}

/** O "Entrar com Google" está ligado neste Worker? Só o ambiente de dev tem `GOOGLE_ENTRAR = "ligado"`; no Prod a variável não existe. */
export function googleLigadoNesteAmbiente(): boolean {
  return (env as { GOOGLE_ENTRAR?: string }).GOOGLE_ENTRAR === "ligado";
}

/** O `client_id` do Google quando a entrada direta está ligada neste Worker (`google-direto.ts`); senão `null`. */
export function googleDiretoClientId(): string | null {
  return clienteDoGoogleDireto(env);
}

export function socialEntrarLigado(provedor: "apple" | "google"): boolean {
  return provedor === "apple" ? appleEntrarLigado() : googleLigadoNesteAmbiente();
}

/** Lê a espera opcional de reenvio OTP para fluxos GoTrue direto, com fallback seguro (`undefined` -> 60s). */
export async function lerEsperaOtpDiretoDesteAmbiente(): Promise<number | undefined> {
  try {
    return lerEsperaOtpDiretoSegundos(await lerConfiguracaoComVariaveis(env));
  } catch {
    return undefined;
  }
}
