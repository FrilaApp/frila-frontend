import { aceiteDoBloqueioLigado } from "../../servidor/configuracao";
import type { Api } from "../../servidor/api";
import { perguntasSobreACasa } from "../../servidor/denuncia-urgente";
import { apiDoUsuario, avisoDoBloqueioLigado, vagaNaDenunciaLigada } from "../../servidor/deste-ambiente";
import { exigirSessao } from "../../servidor/guarda";
import { listarMeusTurnos } from "../../servidor/profissional/turnos";
import { enderecoDeBloquear } from "../../servidor/volta-para-bloquear";
import { profissionalBloqueio } from "../../textos/profissional-bloqueio";
import { textos } from "../../textos/pt-BR";
import { type LeituraDosMarcados, SEM_AVISO, semAtrasar, turnosDePeCom } from "../bloqueios";
import { agirNaDenuncia, CAMPOS_DA_DENUNCIA, carregarDenuncia, TelaDeDenuncia } from "../moderacao";
import type { Route } from "./+types/denunciar";

const t = { ...textos.profissional.moderacao, sobreBloquear: profissionalBloqueio.sobreBloquear };

/** Grava: já no primeiro envio que cai, a tela diz o que ficou sem confirmação. */
export const handle = { duvidaSemResposta: true, camposDaQueda: CAMPOS_DA_DENUNCIA };

export function meta() {
  return [{ title: t.tituloDaAba }, { name: "robots", content: "noindex" }];
}

/** Sem conseguir ler os turnos, a denúncia abre do mesmo jeito, com o aviso geral. */
export async function turnosNaCasa(api: Api | null, alvo: string): Promise<LeituraDosMarcados> {
  const leitura = await listarMeusTurnos(api);
  if (leitura.estado !== "ok") return { turnos: [], completa: false };
  return { turnos: turnosDePeCom(leitura.turnos, alvo, (turno, daPraCancelar) => `/turnos/${turno.id}${daPraCancelar ? "#desistir" : ""}`), completa: true };
}

/** O profissional denuncia ou bloqueia a casa (o `id` público que a vaga ou o turno mostrou). */
export async function loader({ context, request }: Route.LoaderArgs) {
  const sessao = exigirSessao(context);
  const dados = carregarDenuncia(request);
  const [marcados, perguntas, aceite] = await Promise.all([
    dados.alvo && avisoDoBloqueioLigado() ? semAtrasar(turnosNaCasa(apiDoUsuario(sessao), dados.alvo)) : SEM_AVISO,
    dados.alvo ? perguntasSobreACasa(apiDoUsuario(sessao), new URL(request.url), dados) : null,
    dados.alvo ? aceiteDoBloqueioLigado(apiDoUsuario(sessao)) : false,
  ]);
  return { ...dados, marcados, perguntas, aceite };
}

export async function action({ context, request }: Route.ActionArgs) {
  const sessao = exigirSessao(context);
  return agirNaDenuncia(apiDoUsuario(sessao), request, "estabelecimento", vagaNaDenunciaLigada());
}

export default function Denunciar({ loaderData, actionData }: Route.ComponentProps) {
  const bloquearEm = loaderData.alvo ? enderecoDeBloquear("/denunciar", loaderData.alvo) : null;
  return <TelaDeDenuncia dados={loaderData} resposta={actionData} t={t} bloqueadosEm="/bloqueados" turnosEm="/turnos" voltarPara="/" bloquearEm={bloquearEm} sobreBloquearNaCaixa />;
}
