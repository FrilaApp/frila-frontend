import { redirect } from "react-router";

import { destinoDoAviso, lerAviso } from "../servidor/destino-do-aviso";
import { apiDoUsuario } from "../servidor/deste-ambiente";
import { exigirSessao } from "../servidor/guarda";
import type { Route } from "./+types/aviso";

/** Onde o toque num aviso do navegador entra (`public/app/sw.js`): decide a tela pelo papel da sessão e pelo tipo, e leva até ela. */
export async function loader({ context, request }: Route.LoaderArgs) {
  const api = apiDoUsuario(exigirSessao(context));
  throw redirect(await destinoDoAviso(api, lerAviso(new URL(request.url).searchParams)), { headers: { "Cache-Control": "no-store" } });
}
