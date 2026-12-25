import { googleDiretoClientId } from "../servidor/deste-ambiente";
import { concluirGoogleDireto, receberGoogleDireto, temReciboDoGoogle } from "../servidor/google-direto";
import { concluirEntradaSocial } from "../servidor/social";
import type { Route } from "./+types/entrar-google-retorno";

/** Conclui a volta direta (recibo gravado pela action) ou a volta pelo Supabase (`code` no endereço). */
export async function loader({ request, context }: Route.LoaderArgs) {
  const clientId = googleDiretoClientId();
  return clientId && temReciboDoGoogle(request)
    ? concluirGoogleDireto(clientId, request, context)
    : concluirEntradaSocial("google", request, context);
}

/** Volta direta do Google (POST). Sem a variável deste ambiente, não existe. */
export async function action({ request }: Route.ActionArgs) {
  const clientId = googleDiretoClientId();
  if (!clientId) return new Response(null, { status: 404, headers: { "Cache-Control": "no-store" } });
  return receberGoogleDireto(clientId, request);
}
