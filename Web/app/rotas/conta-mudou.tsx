import { Link, redirect } from "react-router";

import { FormDeSair } from "../componentes/form-de-sair";
import { contextoDaSessao } from "../contexto";
import { contaDaTela as t } from "../textos/conta-da-tela";
import { textos } from "../textos/pt-BR";
import type { Route } from "./+types/conta-mudou";

export function meta() {
  return [{ title: t.tituloDaAba }, { name: "robots", content: "noindex" }];
}

/** Diz de quem é a conta aberta agora, antes de a pessoa seguir. Não lê nada no servidor: o e-mail é o da sessão. */
export function loader({ context, request }: Route.LoaderArgs) {
  const sessao = context.get(contextoDaSessao);
  if (!sessao) throw redirect("/entrar");
  const parametros = new URL(request.url).searchParams;
  return { email: sessao.email, enviado: parametros.has("envio"), outra: parametros.has("outra"), convite: parametros.has("convite") };
}

// TELA PROVISÓRIA: substituir pelo high-fi do Fabrício
export default function ContaMudou({ loaderData }: Route.ComponentProps) {
  const { email, enviado, outra, convite } = loaderData;
  return (
    <main className="mx-auto flex min-h-dvh max-w-xl flex-col justify-center gap-5 p-6">
      <p className="font-titulo text-xl font-bold">{textos.marca}</p>
      <h1 className="font-titulo text-3xl font-bold">{outra ? t.tituloOutra : t.tituloAberta}</h1>
      {enviado ? <p role="alert" className="font-semibold">{t.nadaFoiEnviado}</p> : null}
      <p>
        {t.contaAberta} <strong className="wrap-anywhere">{email ?? textos.conta.semEmail}</strong>
      </p>
      {convite ? <p>{t.abraOConvite}</p> : null}
      {/* Página inteira: o início é quem sabe o que esta conta ainda tem de resolver. */}
      <Link to="/" reloadDocument className="min-h-12 content-center rounded-controle bg-acao px-4 text-center text-xl font-bold text-sobre-acao">
        {t.continuar}
      </Link>
      <FormDeSair>
        <button type="submit" className="min-h-12 w-full rounded-controle border border-borda bg-superficie px-4 text-lg font-semibold">
          {textos.conta.sair}
        </button>
      </FormDeSair>
    </main>
  );
}
