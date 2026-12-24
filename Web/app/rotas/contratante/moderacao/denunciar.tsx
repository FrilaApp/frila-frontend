import { caminhoDeVolta } from "../../../servidor/contratante/perfil-profissional";
import { apiDoUsuario } from "../../../servidor/deste-ambiente";
import { exigirSessao } from "../../../servidor/guarda";
import { textos } from "../../../textos/pt-BR";
import { agirNaDenuncia, carregarDenuncia, TelaDeDenuncia } from "../../moderacao";
import type { Route } from "./+types/denunciar";

const t = textos.contratanteModeracao;

export function meta() {
  return [{ title: t.tituloDaAba }, { name: "robots", content: "noindex" }];
}

/** A casa denuncia ou bloqueia o profissional, pelo turno (3.18), pela busca ou pelo perfil. O bloqueio vale para toda a casa. */
export function loader({ context, request }: Route.LoaderArgs) {
  exigirSessao(context);
  const parametros = new URL(request.url).searchParams;
  const casa = parametros.get("casa") ?? "";
  const volta = parametros.get("volta");
  return { ...carregarDenuncia(request), casa: /^[0-9a-f-]{36}$/i.test(casa) ? casa : null, volta: volta ? caminhoDeVolta(volta) : null };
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
