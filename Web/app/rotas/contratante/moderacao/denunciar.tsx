import type { Api } from "../../../servidor/api";
import { caminhoDeVolta } from "../../../servidor/contratante/perfil-profissional";
import { listarMinhasCasas, listarTurnosDaCasa } from "../../../servidor/contratante/turno/turnos";
import { apiDoUsuario } from "../../../servidor/deste-ambiente";
import { exigirSessao } from "../../../servidor/guarda";
import { textos } from "../../../textos/pt-BR";
import { agirNaDenuncia, carregarDenuncia, semAtrasar, TelaDeDenuncia, turnoDePeCom, type TurnoMarcado } from "../../moderacao";
import type { Route } from "./+types/denunciar";

const t = textos.contratanteModeracao;

export function meta() {
  return [{ title: t.tituloDaAba }, { name: "robots", content: "noindex" }];
}

/** Pelo perfil, o endereço não diz a casa: procura nas primeiras da conta. Sem conseguir ler, a tela abre sem o aviso. */
async function turnoNasCasas(api: Api | null, alvo: string, casa: string | null): Promise<TurnoMarcado> {
  const casas = casa ? null : await listarMinhasCasas(api);
  const ids = casa ? [casa] : casas?.estado === "ok" ? casas.casas.slice(0, 3).map(({ id }) => id) : [];
  const achados = await Promise.all(
    ids.map(async (id) => {
      const leitura = await listarTurnosDaCasa(api, id);
      return leitura.estado === "ok" ? turnoDePeCom(leitura.turnos, alvo, (turnoId) => `/casa/turnos/${turnoId}?casa=${id}`) : null;
    }),
  );
  return achados.find((achado) => achado !== null) ?? null;
}

/** A casa denuncia ou bloqueia o profissional, pelo turno (3.18), pela busca ou pelo perfil. O bloqueio vale para toda a casa. */
export async function loader({ context, request }: Route.LoaderArgs) {
  const api = apiDoUsuario(exigirSessao(context));
  const parametros = new URL(request.url).searchParams;
  const casa = parametros.get("casa") ?? "";
  const volta = parametros.get("volta");
  const dados = { ...carregarDenuncia(request), casa: /^[0-9a-f-]{36}$/i.test(casa) ? casa : null, volta: volta ? caminhoDeVolta(volta) : null };
  return { ...dados, turnoMarcado: dados.alvo ? await semAtrasar(turnoNasCasas(api, dados.alvo, dados.casa)) : null };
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
