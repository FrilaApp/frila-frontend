import type { Api } from "../../../servidor/api";
import { DIAS_DEPOIS } from "../../../servidor/contratante/painel";
import { caminhoDeVolta } from "../../../servidor/contratante/perfil-profissional";
import { listarMinhasCasas, listarTurnosDaCasa } from "../../../servidor/contratante/turno/turnos";
import { apiDoUsuario, avisoDoBloqueioLigado } from "../../../servidor/deste-ambiente";
import { exigirSessao } from "../../../servidor/guarda";
import { textos } from "../../../textos/pt-BR";
import { agirNaDenuncia, carregarDenuncia, semAtrasar, TelaDeDenuncia, turnoDePeCom, type TurnoMarcado } from "../../moderacao";
import type { Route } from "./+types/denunciar";

const t = textos.contratanteModeracao;

export function meta() {
  return [{ title: t.tituloDaAba }, { name: "robots", content: "noindex" }];
}

/**
 * O bloqueio vale para todas as casas de quem bloqueia: procura o turno em todas, e não só na do endereço. Antes de
 * começar, o link leva à vaga, que é onde a web cancela; o painel só alcança as próximas duas semanas. Sem conseguir
 * ler, a tela abre sem o aviso.
 */
async function turnoNasCasas(api: Api | null, alvo: string): Promise<TurnoMarcado> {
  const leitura = await listarMinhasCasas(api);
  if (leitura.estado !== "ok") return null;
  const alcanceDoPainel = Date.now() + DIAS_DEPOIS * 86_400_000;
  const achados = await Promise.all(
    leitura.casas.map(async (casa) => {
      const turnos = await listarTurnosDaCasa(api, casa.id);
      if (turnos.estado !== "ok") return null;
      const noPainel = (inicio: string) => Date.parse(inicio) < alcanceDoPainel;
      const achado = turnoDePeCom(turnos.turnos, alvo, ({ id, vaga }, daPraCancelar) =>
        daPraCancelar && noPainel(vaga.inicio_em) ? `/painel/vagas/${vaga.id}?casa=${casa.id}` : `/casa/turnos/${id}?casa=${casa.id}`,
      );
      return achado && { ...achado, casa: casa.nome, semCaminho: !noPainel(achado.inicioEm) };
    }),
  );
  return achados.filter((achado) => achado !== null).sort((a, b) => a.inicioEm.localeCompare(b.inicioEm))[0] ?? null;
}

/** A casa denuncia ou bloqueia o profissional, pelo turno (3.18), pela busca ou pelo perfil. O bloqueio vale para toda a casa. */
export async function loader({ context, request }: Route.LoaderArgs) {
  const api = apiDoUsuario(exigirSessao(context));
  const parametros = new URL(request.url).searchParams;
  const casa = parametros.get("casa") ?? "";
  const volta = parametros.get("volta");
  const dados = { ...carregarDenuncia(request), casa: /^[0-9a-f-]{36}$/i.test(casa) ? casa : null, volta: volta ? caminhoDeVolta(volta) : null };
  return { ...dados, turnoMarcado: dados.alvo && avisoDoBloqueioLigado() ? await semAtrasar(turnoNasCasas(api, dados.alvo)) : null };
}

export async function action({ context, request }: Route.ActionArgs) {
  const sessao = exigirSessao(context);
  return agirNaDenuncia(apiDoUsuario(sessao), await request.formData(), "profissional");
}

export default function DenunciarProfissional({ loaderData, actionData }: Route.ComponentProps) {
  const { volta } = loaderData;
  const casa = loaderData.casa ? `?casa=${loaderData.casa}` : "";
  return <TelaDeDenuncia dados={loaderData} resposta={actionData} t={volta ? { ...t, voltar: textos.contratantePerfil.voltar } : t} bloqueadosEm={`/casa/bloqueados${casa}`} voltarPara={volta ?? `/casa/turnos${casa}`} />;
}
