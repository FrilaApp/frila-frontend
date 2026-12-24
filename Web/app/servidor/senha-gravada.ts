/**
 * A sessão depois que a senha foi gravada (P01). O token velho segue dizendo "falta definir a senha" até ser renovado, e
 * o porteiro devolve quem o usa à mesma tela. A função `definir-senha` costuma mandar a sessão nova; quando não manda,
 * ou quando a resposta dela se perdeu e a pessoa enviou de novo, é aqui que a web renova.
 */
import { lerClaimsDoToken, type AuthDaSessao, type Sessao } from "./sessao";

export type SessaoDaSenha =
  /** Pode seguir. `sessao` nula: a que já está nos cookies serve. */
  | { estado: "livre"; sessao: Sessao | null }
  /** O servidor ainda pede a senha. A sessão renovada tem de ser gravada: o token de renovação velho já foi gasto. */
  | { estado: "pendente"; sessao: Sessao }
  /** O Auth não respondeu. A sessão pode estar boa: os cookies ficam, e a pessoa tenta de novo. */
  | { estado: "indisponivel" }
  /** A renovação foi recusada: só entrando de novo, com a senha gravada. */
  | { estado: "sem_sessao" };

export async function sessaoDepoisDaSenha(auth: Pick<AuthDaSessao, "renovar">, acesso: string, renovacao: string | null): Promise<SessaoDaSenha> {
  if (!lerClaimsDoToken(acesso).precisaDefinirSenha) return { estado: "livre", sessao: null };
  const renovada = renovacao ? await auth.renovar(renovacao) : null;
  if (!renovada?.ok) return { estado: renovada?.motivo === "indisponivel" ? "indisponivel" : "sem_sessao" };
  return { estado: lerClaimsDoToken(renovada.sessao.access_token).precisaDefinirSenha ? "pendente" : "livre", sessao: renovada.sessao };
}
