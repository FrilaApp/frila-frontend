import { redirect, type RouterContextProvider } from "react-router";

import { contextoDaSessao, contextoDoEnvio } from "../contexto";
import type { SessaoAtual } from "./sessao";

/** O que a entrada diz a quem enviou algo depois que a sessão acabou (saiu em outra aba, venceu). */
export type SessaoAcabou = "envio" | "exclusao";

/** Para rota que só existe para quem entrou: sem sessão, manda entrar. Num envio, a entrada diz que ele não foi feito. */
export function exigirSessao(context: Readonly<RouterContextProvider>, noEnvio: SessaoAcabou = "envio"): SessaoAtual {
  const sessao = context.get(contextoDaSessao);
  if (!sessao) {
    throw redirect(context.get(contextoDoEnvio) ? `/entrar?sessao=${noEnvio}` : "/entrar");
  }
  return sessao;
}
