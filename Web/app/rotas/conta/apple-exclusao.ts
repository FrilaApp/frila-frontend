import { contextoDaSessao } from "../../contexto";
import { apagarPedidoDaExclusao, ehCodigoDaApple, stateDoPedido } from "../../servidor/conta/apple";
import { cabecalhosDaContaExcluida, excluirContaDaSessao } from "../../servidor/conta/dados";
import { appleServicesId, authDesteAmbiente, funcoesDoUsuario } from "../../servidor/deste-ambiente";
import type { Route } from "./+types/apple-exclusao";

/** O endereço da volta leva o código da Apple: a resposta não fica em cache nem passa o endereço adiante. */
function ir(destino: string, cabecalhos = new Headers()): Response {
  cabecalhos.set("Location", destino);
  cabecalhos.set("Cache-Control", "no-store");
  cabecalhos.set("Referrer-Policy", "no-referrer");
  return new Response(null, { status: 302, headers: cabecalhos });
}

const naConta = (motivo: string) => `/conta?apple=${motivo}#excluir`;

/**
 * Volta da Apple na exclusão. Só rota de recurso (sem componente): nada do endereço vira HTML.
 * Só exclui com o `state` do cookie assinado para a conta e a sessão que estão aqui, dentro do prazo.
 * Toda volta apaga o pedido, dê no que der.
 */
export async function loader({ request, context }: Route.LoaderArgs) {
  if (!appleServicesId()) {
    return new Response(null, { status: 404, headers: { "Cache-Control": "no-store", "Referrer-Policy": "no-referrer" } });
  }

  const cabecalhos = apagarPedidoDaExclusao(request, new Headers());
  const voltar = (motivo: string) => ir(naConta(motivo), cabecalhos);

  const sessao = context.get(contextoDaSessao);
  if (!sessao) return ir("/entrar", cabecalhos);

  const parametros = new URL(request.url).searchParams;
  const state = await stateDoPedido(request, sessao);
  // Sem o pedido deste navegador (volta repetida ou vencida), nada prova que uma volta anterior não excluiu a conta.
  if (!state || parametros.get("state") !== state) return voltar("nao_confirmada");

  const erro = parametros.get("error");
  if (erro) return voltar(erro === "user_cancelled_authorize" ? "cancelada" : "falhou");
  const codigo = parametros.get("code");
  if (!ehCodigoDaApple(codigo)) return voltar("falhou");

  const exclusao = await excluirContaDaSessao(funcoesDoUsuario(sessao.acesso), authDesteAmbiente(), sessao.acesso, codigo);
  if (!exclusao.ok) return voltar(exclusao.motivo);
  return ir("/entrar", cabecalhosDaContaExcluida(request, exclusao.turnosCancelados));
}
