import { redirect } from "react-router";

import { diaDeCalendario, ehCasa, ehFormato, exportarTurnos, lerPedido } from "../../servidor/conta/relatorio";
import { funcoesDoUsuario } from "../../servidor/deste-ambiente";
import { exigirSessao } from "../../servidor/guarda";
import type { Route } from "./+types/relatorio-arquivo";

/**
 * O arquivo do relatório: sempre um envio, num formulário que recarrega a página, para o navegador baixar. O arquivo
 * do servidor passa direto, sem ficar guardado. Sem turnos no período, ou recusa, volta à página com o aviso e com o
 * que a pessoa mandou: no endereço só entram a casa, os dias que existem no calendário e o formato conhecido.
 *
 * O campo `casa` só existe no formulário de quem tem casa. Presente e sem uma casa, é casa não escolhida: recusa, para
 * não virar o pedido do profissional, e volta vazio no endereço, para a página não escolher outra no lugar.
 */
export async function action({ context, request }: Route.ActionArgs) {
  const sessao = exigirSessao(context);
  const formulario = await request.formData();
  const campo = (nome: string) => String(formulario.get(nome) ?? "").trim();
  const casa = campo("casa");
  const volta = (erro: string) => {
    const busca = new URLSearchParams({ erro });
    if (formulario.has("casa")) busca.set("casa", ehCasa(casa) ? casa : "");
    for (const nome of ["de", "ate"]) if (diaDeCalendario(campo(nome))) busca.set(nome, campo(nome));
    const formato = campo("formato");
    if (ehFormato(formato)) busca.set("formato", formato);
    return redirect(`/conta/relatorio?${busca}`);
  };
  if (formulario.has("casa") && !ehCasa(casa)) throw volta("casa");
  const pedido = lerPedido({ de: campo("de"), ate: campo("ate"), formato: campo("formato"), casa });
  if (!pedido) throw volta("datas");
  const relatorio = await exportarTurnos(funcoesDoUsuario(sessao.acesso), pedido);
  if (!relatorio.ok) {
    if (relatorio.motivo === "sem_sessao") throw redirect("/entrar");
    throw volta(relatorio.motivo);
  }
  const nome = `frila-turnos-${campo("de")}-a-${campo("ate")}.${pedido.formato}`;
  return new Response(relatorio.corpo, {
    headers: { "Content-Type": relatorio.tipo, "Content-Disposition": `attachment; filename="${nome}"`, "Cache-Control": "no-store" },
  });
}

export function loader() {
  throw redirect("/conta/relatorio");
}
