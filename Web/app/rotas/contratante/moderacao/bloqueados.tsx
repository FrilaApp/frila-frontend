import { semRepetir } from "../../../servidor/sessao";
import { apiDoUsuario } from "../../../servidor/deste-ambiente";
import { exigirSessao } from "../../../servidor/guarda";
import { contratanteModeracao } from "../../../textos/contratante-moderacao";
import { naoDisponivel } from "../../../textos/recusa";
import { carregarBloqueios, desbloquear, TelaDeBloqueados } from "../../bloqueios";
import type { Route } from "./+types/bloqueados";

const t = contratanteModeracao;

/** Grava: já no primeiro envio que cai, a tela diz o que ficou sem confirmação. */
export const handle = { duvidaSemResposta: true, camposDaQueda: ["alvo"] };

export function meta() {
  return [{ title: t.tituloDosBloqueados }, { name: "robots", content: "noindex" }];
}

/** Os profissionais que a casa bloqueou (o bloqueio vale para todo o estabelecimento), com o desbloquear. */
export async function loader({ context }: Route.LoaderArgs) {
  const sessao = exigirSessao(context);
  const lidos = await carregarBloqueios(apiDoUsuario(sessao), "profissional");
  return { ...lidos, ...semRepetir(sessao) };
}

export async function action({ context, request }: Route.ActionArgs) {
  const sessao = exigirSessao(context);
  return desbloquear(apiDoUsuario(sessao), await request.formData(), "profissional");
}

export default function BloqueadosDaCasa({ loaderData, actionData }: Route.ComponentProps) {
  // Recusa que repetir não muda: a frase do envio também não manda tentar de novo.
  const textosDaTela = loaderData.semRepetir ? { ...t, resultado: { ...t.resultado, indisponivel: naoDisponivel } } : t;
  return <TelaDeBloqueados dados={loaderData} resposta={actionData} t={textosDaTela} voltarPara="/casa/turnos" />;
}
