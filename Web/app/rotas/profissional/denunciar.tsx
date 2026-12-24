import type { Api } from "../../servidor/api";
import { apiDoUsuario, avisoDoBloqueioLigado } from "../../servidor/deste-ambiente";
import { exigirSessao } from "../../servidor/guarda";
import { listarMeusTurnos } from "../../servidor/profissional/turnos";
import { textos } from "../../textos/pt-BR";
import { agirNaDenuncia, carregarDenuncia, semAtrasar, TelaDeDenuncia, turnosDePeCom, type TurnoMarcado } from "../moderacao";
import type { Route } from "./+types/denunciar";

const t = textos.profissional.moderacao;

export function meta() {
  return [{ title: t.tituloDaAba }, { name: "robots", content: "noindex" }];
}

/** Sem conseguir ler os turnos, a denúncia abre do mesmo jeito, só sem o aviso. */
async function turnosNaCasa(api: Api | null, alvo: string): Promise<TurnoMarcado[]> {
  const leitura = await listarMeusTurnos(api);
  return leitura.estado === "ok" ? turnosDePeCom(leitura.turnos, alvo, (turno, daPraCancelar) => `/turnos/${turno.id}${daPraCancelar ? "#desistir" : ""}`) : [];
}

/** O profissional denuncia ou bloqueia a casa (o `id` público que a vaga ou o turno mostrou). */
export async function loader({ context, request }: Route.LoaderArgs) {
  const sessao = exigirSessao(context);
  const dados = carregarDenuncia(request);
  return { ...dados, turnosMarcados: dados.alvo && avisoDoBloqueioLigado() ? await semAtrasar(turnosNaCasa(apiDoUsuario(sessao), dados.alvo)) : [] };
}

export async function action({ context, request }: Route.ActionArgs) {
  const sessao = exigirSessao(context);
  return agirNaDenuncia(apiDoUsuario(sessao), await request.formData(), "estabelecimento");
}

export default function Denunciar({ loaderData, actionData }: Route.ComponentProps) {
  return <TelaDeDenuncia dados={loaderData} resposta={actionData} t={t} bloqueadosEm="/bloqueados" voltarPara="/" />;
}
