/**
 * O registro deste navegador para os avisos. A tela de avisos, a de Entrar e a abertura da web perguntam aqui na vez delas
 * na trava (`pwa/assinatura.ts`). O token vai do navegador ao cookie `HttpOnly` e não volta.
 */
import { env } from "cloudflare:workers";

import { contextoDaSessao, contextoDoAuth } from "../contexto";
import { apiDoUsuario } from "../servidor/deste-ambiente";
import { apagarAparelhos, cookieDoRegistro, lerAparelhos, lerConfigDoPush, marcaDaConta, registrarAparelho, removerAparelho, tokenValido } from "../servidor/push";
import { ehPedidoSeguro } from "../servidor/sessao";
import type { Route } from "./+types/avisos-registro";

function responder(corpo: object, cookies: string[] = []): Response {
  const headers = new Headers({ "Cache-Control": "no-store" });
  for (const linha of cookies) headers.append("Set-Cookie", linha);
  return Response.json(corpo, { headers });
}

export async function loader({ context, request }: Route.LoaderArgs) {
  const sessao = context.get(contextoDaSessao);
  // Auth fora do ar não prova que a sessão acabou.
  if (!sessao?.usuarioId) return responder({ dono: context.get(contextoDoAuth) === "indisponivel" ? "nao_sei" : "nao" });
  const marca = await marcaDaConta(sessao.usuarioId);
  // A config do app web do Firebase é pública: vai junto para a web renovar o registro fora da tela de avisos.
  const config = lerConfigDoPush(env);
  return responder({ dono: lerAparelhos(request, marca).some((aparelho) => aparelho.marca === marca) ? "desta" : "nao", marca, ...(config ? { config } : {}) });
}

export async function action({ context, request }: Route.ActionArgs) {
  const sessao = context.get(contextoDaSessao);
  if (!sessao?.usuarioId) return responder({ estado: context.get(contextoDoAuth) === "indisponivel" ? "duvida" : "outra_conta" });
  const formulario = await request.formData();
  const seguro = ehPedidoSeguro(request);
  const marca = await marcaDaConta(sessao.usuarioId);
  const aparelhos = lerAparelhos(request, marca);
  // A tela mostrava outra conta: nada é registrado nem desligado para quem está na sessão agora.
  if (formulario.get("marca") !== marca) return responder({ estado: "outra_conta" });
  if (formulario.get("intencao") === "desligar") {
    // A assinatura já foi cancelada: os cookies saem mesmo que o servidor não confirme.
    await Promise.all(aparelhos.map(({ token }) => removerAparelho(apiDoUsuario(sessao), token)));
    return responder({ estado: "desligado" }, apagarAparelhos(aparelhos, seguro));
  }
  const token = formulario.get("token_fcm");
  if (!tokenValido(token)) return responder({ estado: "duvida" });
  if (formulario.get("intencao") === "registrar") {
    // Avisos desligados no servidor: a aba aberta antes disso também não registra.
    if (!lerConfigDoPush(env)) return responder({ estado: "duvida" });
    const resultado = await registrarAparelho(apiDoUsuario(sessao), token);
    if (resultado.ok) {
      // Saem só os registros que este pedido viu: uma resposta atrasada não apaga um mais novo.
      const velhos = aparelhos.filter((aparelho) => aparelho.token !== token);
      return responder({ estado: "ligado" }, [...apagarAparelhos(velhos, seguro), await cookieDoRegistro(token, marca, seguro)]);
    }
    if (resultado.motivo === "sem_sessao") return responder({ estado: "outra_conta" });
  }
  const confirmado = aparelhos.some((aparelho) => aparelho.token === token && aparelho.marca === marca);
  return responder({ estado: confirmado ? "ligado" : "duvida" });
}
