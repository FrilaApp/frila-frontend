import { googleDiretoClientId } from "../servidor/deste-ambiente";
import { iniciarGoogleDireto } from "../servidor/google-direto";
import { iniciarEntradaSocial } from "../servidor/social";
import type { Route } from "./+types/entrar-google";

export async function loader({ request, context }: Route.LoaderArgs) {
  const clientId = googleDiretoClientId();
  return clientId ? iniciarGoogleDireto(clientId, request, context) : iniciarEntradaSocial("google", request, context);
}
