/**
 * Prova de "esta conta, nesta sessão" para a exclusão: HMAC-SHA256 sobre a conta, o `session_id` e o que mais for dito.
 * O Worker não tem segredo próprio nem onde guardar estado, então a chave é o token de acesso da sessão validada: só o
 * Worker e o cookie `HttpOnly` o têm. Consequência: token renovado invalida a prova antiga, e a pessoa confirma de novo.
 */
import type { SessaoAtual } from "../sessao";

const ASSINATURA = /^[0-9a-f]{64}$/;

/** O `session_id` do token que o Auth já conferiu neste pedido. */
function idDaSessao(acesso: string): string | null {
  try {
    const corpo = (acesso.split(".")[1] ?? "").replace(/-/g, "+").replace(/_/g, "/");
    const id = (JSON.parse(atob(corpo)) as { session_id?: unknown }).session_id;
    return typeof id === "string" && id ? id : null;
  } catch {
    return null;
  }
}

async function montar(sessao: SessaoAtual, partes: string[]) {
  const id = idDaSessao(sessao.acesso);
  if (!id || !sessao.usuarioId) return null;
  const codificar = new TextEncoder();
  const chave = await crypto.subtle.importKey("raw", codificar.encode(sessao.acesso), { name: "HMAC", hash: "SHA-256" }, false, ["sign", "verify"]);
  return { chave, mensagem: codificar.encode(JSON.stringify(["frila-exclusao", sessao.usuarioId, id, ...partes])) };
}

/** Hex de 64 letras, ou texto vazio se a sessão não dá para identificar (nada confere com ele). */
export async function assinar(sessao: SessaoAtual, ...partes: string[]): Promise<string> {
  const montado = await montar(sessao, partes);
  if (!montado) return "";
  const bytes = new Uint8Array(await crypto.subtle.sign("HMAC", montado.chave, montado.mensagem));
  return [...bytes].map((byte) => byte.toString(16).padStart(2, "0")).join("");
}

export async function confere(sessao: SessaoAtual, assinatura: string, ...partes: string[]): Promise<boolean> {
  const montado = ASSINATURA.test(assinatura) ? await montar(sessao, partes) : null;
  if (!montado) return false;
  const bytes = Uint8Array.from(assinatura.match(/../g) ?? [], (par) => parseInt(par, 16));
  return crypto.subtle.verify("HMAC", montado.chave, bytes, montado.mensagem);
}
