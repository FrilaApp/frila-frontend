import { redirect, type RouterContextProvider } from "react-router";

import { contextoDaSessao, contextoDoAuth, contextoDoEnvio } from "../contexto";
import type { SessaoAtual } from "./sessao";

/** O que a entrada diz a quem enviou algo sem sessão: ela acabou (saiu em outra aba, venceu), ou o Auth não respondeu e ela continua valendo. */
export type SessaoAcabou = "envio" | "exclusao" | "sem_resposta" | "exclusao_sem_resposta";

/** Para rota que só existe para quem entrou: sem sessão, manda entrar. Num envio, a entrada diz que ele não foi feito. */
export function exigirSessao(context: Readonly<RouterContextProvider>, noEnvio: "envio" | "exclusao" = "envio"): SessaoAtual {
  const sessao = context.get(contextoDaSessao);
  if (!sessao) {
    if (!context.get(contextoDoEnvio)) throw redirect("/entrar");
    // Com o Auth fora do ar, a exclusão tem frase própria: o envio repetido pode vir depois de a conta já ter saído.
    const semResposta = noEnvio === "exclusao" ? "exclusao_sem_resposta" : "sem_resposta";
    throw redirect(`/entrar?sessao=${context.get(contextoDoAuth) === "indisponivel" ? semResposta : noEnvio}`);
  }
  return sessao;
}
