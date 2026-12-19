import { contextoDaSessao } from "../../contexto";
import { cookieDaExclusao, ehCodigoDaApple, lerCookieDaExclusao } from "../../servidor/conta/apple";
import { cabecalhosDaContaExcluida, excluirConta } from "../../servidor/conta/dados";
import { appleServicesId, funcoesDoUsuario } from "../../servidor/deste-ambiente";
import { ehPedidoSeguro } from "../../servidor/sessao";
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
 * Só exclui com o `state` do cookie gravado na confirmação E a mesma conta ainda na sessão.
 */
export async function loader({ request, context }: Route.LoaderArgs) {
  if (!appleServicesId()) return new Response(null, { status: 404, headers: { "Cache-Control": "no-store" } });

  const parametros = new URL(request.url).searchParams;
  const pedido = lerCookieDaExclusao(request);
  // `state` ausente ou errado (link de fora, pedido vencido): não exclui nem apaga o pedido que estiver em andamento.
  if (!pedido || parametros.get("state") !== pedido.state) return ir(naConta("falhou"));

  // Daqui em diante o pedido está gasto: toda resposta apaga o cookie.
  const gasto = cookieDaExclusao(null, ehPedidoSeguro(request));
  const voltar = (motivo: string) => ir(naConta(motivo), new Headers({ "Set-Cookie": gasto }));

  const sessao = context.get(contextoDaSessao);
  if (!sessao) return ir("/entrar", new Headers({ "Set-Cookie": gasto }));
  if (sessao.usuarioId !== pedido.usuarioId) return voltar("falhou");

  const erro = parametros.get("error");
  if (erro) return voltar(erro === "user_cancelled_authorize" ? "cancelada" : "falhou");
  const codigo = parametros.get("code");
  if (!ehCodigoDaApple(codigo)) return voltar("falhou");

  const exclusao = await excluirConta(funcoesDoUsuario(sessao.acesso), codigo);
  if (!exclusao.ok && exclusao.motivo !== "sem_sessao") return voltar(exclusao.motivo);
  return ir("/entrar", cabecalhosDaContaExcluida(request));
}
