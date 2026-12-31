import { aceiteDoBloqueioLigado } from "../../../servidor/configuracao";
import type { Api } from "../../../servidor/api";
import { caminhoDeVolta } from "../../../servidor/contratante/perfil-profissional";
import { listarMinhasCasas, listarTurnosDaCasa } from "../../../servidor/contratante/turno/turnos";
import { perguntasSobreOProfissional } from "../../../servidor/denuncia-urgente";
import { apiDoUsuario } from "../../../servidor/deste-ambiente";
import { exigirSessao } from "../../../servidor/guarda";
import { enderecoDeBloquear } from "../../../servidor/volta-para-bloquear";
import { contratantePerfil } from "../../../textos/contratante-perfil";
import { contratanteModeracao } from "../../../textos/contratante-moderacao";
import { type LeituraDosMarcados, SEM_AVISO, semAtrasar, turnosDePeCom } from "../../bloqueios";
import { agirNaDenuncia, CAMPOS_DA_DENUNCIA, carregarDenuncia, TelaDeDenuncia } from "../../moderacao";
import type { Route } from "./+types/denunciar";

const t = contratanteModeracao;

/** Grava: já no primeiro envio que cai, a tela diz o que ficou sem confirmação. */
export const handle = { duvidaSemResposta: true, camposDaQueda: CAMPOS_DA_DENUNCIA };

export function meta() {
  return [{ title: t.tituloDaAba }, { name: "robots", content: "noindex" }];
}

/**
 * O bloqueio vale para todas as casas de quem bloqueia: procura o turno em todas, e não só na do endereço. Sem conseguir
 * ler alguma, a tela abre com o aviso geral.
 */
async function turnosNasCasas(api: Api | null, alvo: string): Promise<LeituraDosMarcados> {
  const leitura = await listarMinhasCasas(api);
  if (leitura.estado !== "ok") return { turnos: [], completa: false };
  const porCasa = await Promise.all(
    leitura.casas.map(async (casa) => {
      const turnos = await listarTurnosDaCasa(api, casa.id);
      if (turnos.estado !== "ok") return null;
      return turnosDePeCom(turnos.turnos, alvo, ({ id }, daPraCancelar) => `/casa/turnos/${id}?casa=${casa.id}${daPraCancelar ? "#cancelar" : ""}`).map((achado) => ({ ...achado, casa: casa.nome }));
    }),
  );
  return { turnos: porCasa.flatMap((turnos) => turnos ?? []).sort((a, b) => a.inicioEm.localeCompare(b.inicioEm)), completa: !porCasa.includes(null) };
}

/** A casa denuncia ou bloqueia o profissional, pelo turno (3.18), pela busca ou pelo perfil. O bloqueio vale para toda a casa. */
export async function loader({ context, request }: Route.LoaderArgs) {
  const api = apiDoUsuario(exigirSessao(context));
  const parametros = new URL(request.url).searchParams;
  const casa = parametros.get("casa") ?? "";
  const volta = parametros.get("volta");
  const dados = { ...carregarDenuncia(request), casa: /^[0-9a-f-]{36}$/i.test(casa) ? casa : null, volta: volta ? caminhoDeVolta(volta) : null };
  const alvo = dados.alvo;
  // Uma leitura só do recurso: ele liga a frase e o aviso dos turnos, que só então são lidos.
  const ligado = alvo ? aceiteDoBloqueioLigado(api).then((lido) => lido === true) : Promise.resolve(false);
  const [marcados, perguntas, aceite] = await Promise.all([
    ligado.then((sim) => (alvo && sim ? semAtrasar(turnosNasCasas(api, alvo)) : SEM_AVISO)),
    alvo ? perguntasSobreOProfissional(api) : null,
    ligado,
  ]);
  return { ...dados, marcados, perguntas, aceite };
}

export async function action({ context, request }: Route.ActionArgs) {
  const sessao = exigirSessao(context);
  return agirNaDenuncia(apiDoUsuario(sessao), request, "profissional");
}

export default function DenunciarProfissional({ loaderData, actionData }: Route.ComponentProps) {
  const { volta } = loaderData;
  const textosDaTela = loaderData.aceite ? { ...t, sobreBloquear: t.sobreBloquearComAceite } : t;
  const casa = loaderData.casa ? `?casa=${loaderData.casa}` : "";
  const bloquearEm = loaderData.alvo ? enderecoDeBloquear("/casa/denunciar", loaderData.alvo, loaderData.casa) : null;
  return <TelaDeDenuncia dados={loaderData} resposta={actionData} t={volta ? { ...textosDaTela, voltar: contratantePerfil.voltar } : textosDaTela} bloqueadosEm={`/casa/bloqueados${casa}`} turnosEm={`/casa/turnos${casa}`} voltarPara={volta ?? `/casa/turnos${casa}`} bloquearEm={bloquearEm} sobreBloquearNaCaixa={loaderData.aceite === true} />;
}
