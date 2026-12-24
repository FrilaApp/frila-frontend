import { data, redirect } from "react-router";

import { contextoDaSessao, contextoDoAuth } from "../contexto";
import { apagarPedidoDaExclusao } from "../servidor/conta/apple";
import { apiDoUsuario, authDesteAmbiente } from "../servidor/deste-ambiente";
import { cookieDoAparelho, cookieDoAparelhoSolto, lerTokenDoAparelho, removerAparelho } from "../servidor/push";
import { cookiesDeSaida, ehPedidoSeguro } from "../servidor/sessao";
import type { Route } from "./+types/sair";

/**
 * Sair é sempre um envio (POST): um link de outro site não desloga ninguém. Só se dá por concluído com a sessão
 * encerrada no Auth (revogação confirmada) ou já inexistente. Se o Auth falhar, os cookies ficam e a pessoa tenta de
 * novo: apagar só os cookies deixaria a sessão viva no Auth, e uma resposta atrasada a traria de volta.
 */
export async function action({ request, context }: Route.ActionArgs) {
  const seguro = ehPedidoSeguro(request);
  // A entrada cancelou a assinatura deste navegador: só o registro do aparelho some. Nunca mexe na sessão.
  if (new URL(request.url).searchParams.get("aparelho") === "solto") {
    return data(null, { headers: { "Set-Cookie": cookieDoAparelho(null, seguro) } });
  }
  const sessao = context.get(contextoDaSessao);
  const respostaDoAuth = context.get(contextoDoAuth);
  // Push na web (RN15): antes de encerrar, o token deste navegador deixa de ser da conta. Se isso falhar, o Sair falha
  // como na falha do Auth (achado A4 do Juiz): não diz que saiu com o aparelho ainda registrado para a conta.
  const tokenDoAparelho = lerTokenDoAparelho(request);
  // Com a sessão já vencida, não há como pedir a remoção: vale o mesmo que o servidor não achar o aparelho nesta conta.
  const remocao = !tokenDoAparelho ? "removido" : sessao ? await removerAparelho(apiDoUsuario(sessao), tokenDoAparelho) : "sem_vinculo";
  if (remocao === null) throw redirect("/?sair=falhou");
  const encerrada = sessao
    ? (await authDesteAmbiente()?.encerrar(sessao.acesso))?.ok === true
    : respostaDoAuth === "recusou" || respostaDoAuth === "sem_cookie";
  if (!encerrada) {
    throw redirect("/?sair=falhou");
  }
  const cabecalhos = new Headers();
  for (const linha of cookiesDeSaida(seguro)) cabecalhos.append("Set-Cookie", linha);
  // Fora desta conta, o aparelho pode seguir na anterior: o Sair conclui, e o registro só some se o navegador cancelar a assinatura.
  if (remocao === "sem_vinculo") cabecalhos.append("Set-Cookie", cookieDoAparelhoSolto(true, seguro));
  else if (tokenDoAparelho) cabecalhos.append("Set-Cookie", cookieDoAparelho(null, seguro));
  throw redirect("/entrar", { headers: apagarPedidoDaExclusao(request, cabecalhos) });
}

export function loader() {
  throw redirect("/");
}
