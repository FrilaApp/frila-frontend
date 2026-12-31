import { redirect } from "react-router";

import { contextoDaSessao, contextoDoAuth } from "../contexto";
import { CAMPO_SEM_ASSINATURA } from "../pwa/avisos";
import { apagarPedidoDaExclusao } from "../servidor/conta/apple";
import { apiDoUsuario, authDesteAmbiente } from "../servidor/deste-ambiente";
import { apagarAparelhos, lerAparelhos, marcaDaConta, removerAparelho } from "../servidor/push";
import { cookiesDeSaida, ehPedidoSeguro } from "../servidor/sessao";
import { voltarAoInicio } from "../servidor/volta-ao-inicio";
import type { Route } from "./+types/sair";

/**
 * Sair é sempre um envio (POST): um link de outro site não desloga ninguém. Só se dá por concluído com a sessão
 * encerrada no Auth (revogação confirmada) ou já inexistente. Se o Auth falhar, os cookies ficam e a pessoa tenta de
 * novo: apagar só os cookies deixaria a sessão viva no Auth, e uma resposta atrasada a traria de volta.
 */
export async function action({ request, context }: Route.ActionArgs) {
  const sessao = context.get(contextoDaSessao);
  const respostaDoAuth = context.get(contextoDoAuth);
  // Push na web (RN15): antes de encerrar, os aparelhos deste navegador deixam de ser da conta. Se isso falhar, o Sair
  // falha como na falha do Auth (achado A4 do Juiz): não diz que saiu com o aparelho ainda registrado. A exceção é o
  // navegador que já cancelou a assinatura e conferiu: ali nada chega, e a remoção é pedida sem segurar a saída.
  const aparelhos = lerAparelhos(request, sessao?.usuarioId ? await marcaDaConta(sessao.usuarioId) : undefined);
  let sessaoRevogadaNaRemocao = false;
  if (sessao && aparelhos.length > 0) {
    const semAssinatura = (await request.formData().catch(() => null))?.get(CAMPO_SEM_ASSINATURA) === "sim";
    const removidos = await Promise.all(aparelhos.map(({ token }) => removerAparelho(apiDoUsuario(sessao), token)));
    sessaoRevogadaNaRemocao = removidos.includes("sem_sessao");
    if (!sessaoRevogadaNaRemocao && !semAssinatura && removidos.includes(null)) throw voltarAoInicio(request, "sair=falhou");
  }
  const encerrada = sessaoRevogadaNaRemocao
    ? true
    : sessao
      ? (await authDesteAmbiente()?.encerrar(sessao.acesso))?.ok === true
      : respostaDoAuth === "recusou" || respostaDoAuth === "sem_cookie";
  if (!encerrada) {
    throw voltarAoInicio(request, "sair=falhou");
  }
  const cabecalhos = new Headers();
  for (const linha of cookiesDeSaida(ehPedidoSeguro(request))) cabecalhos.append("Set-Cookie", linha);
  for (const linha of apagarAparelhos(aparelhos, ehPedidoSeguro(request))) cabecalhos.append("Set-Cookie", linha);
  throw redirect("/entrar", { headers: apagarPedidoDaExclusao(request, cabecalhos) });
}

export function loader() {
  throw redirect("/");
}
