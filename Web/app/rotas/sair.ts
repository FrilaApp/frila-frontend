import { redirect } from "react-router";

import { contextoDaSessao, contextoDoAuth } from "../contexto";
import { apagarPedidoDaExclusao } from "../servidor/conta/apple";
import { apiDoUsuario, authDesteAmbiente } from "../servidor/deste-ambiente";
import { cookieDoAparelho, cookieDoAparelhoCancelado, cookieDoAparelhoSolto, removerAparelho, situacaoDoAparelho } from "../servidor/push";
import { cookiesDeSaida, ehPedidoSeguro } from "../servidor/sessao";
import type { Route } from "./+types/sair";

/**
 * Sair é sempre um envio (POST): um link de outro site não desloga ninguém. Só se dá por concluído com a sessão
 * encerrada no Auth (revogação confirmada) ou já inexistente. Se o Auth falhar, os cookies ficam e a pessoa tenta de
 * novo: apagar só os cookies deixaria a sessão viva no Auth, e uma resposta atrasada a traria de volta.
 */
export async function action({ request, context }: Route.ActionArgs) {
  const sessao = context.get(contextoDaSessao);
  const respostaDoAuth = context.get(contextoDoAuth);
  // Push na web (RN15): antes de encerrar, o token deste navegador deixa de ser da conta. Se isso falhar, o Sair falha
  // como na falha do Auth (achado A4 do Juiz): não diz que saiu com o aparelho ainda registrado para a conta.
  const situacao = await situacaoDoAparelho(request, sessao?.usuarioId ?? null);
  if (sessao && situacao.token && !(await removerAparelho(apiDoUsuario(sessao), situacao.token))) {
    throw redirect("/?sair=falhou");
  }
  const encerrada = sessao
    ? (await authDesteAmbiente()?.encerrar(sessao.acesso))?.ok === true
    : respostaDoAuth === "recusou" || respostaDoAuth === "sem_cookie";
  if (!encerrada) {
    throw redirect("/?sair=falhou");
  }
  const seguro = ehPedidoSeguro(request);
  const cabecalhos = new Headers();
  for (const linha of cookiesDeSaida(seguro)) cabecalhos.append("Set-Cookie", linha);
  if (situacao.marca) {
    cabecalhos.append("Set-Cookie", cookieDoAparelhoCancelado(situacao.marca, seguro));
    cabecalhos.append("Set-Cookie", cookieDoAparelhoSolto(situacao.marca, seguro));
  } else if (situacao.token) {
    cabecalhos.append("Set-Cookie", cookieDoAparelho(null, seguro));
  }
  throw redirect("/entrar", { headers: apagarPedidoDaExclusao(request, cabecalhos) });
}

export function loader() {
  throw redirect("/");
}
