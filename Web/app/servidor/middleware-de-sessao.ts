import type { MiddlewareFunction } from "react-router";

import { TELA_DA_CONTA } from "../conta-da-tela";
import { contextoDaSessao, contextoDoAuth, contextoDoEnvio } from "../contexto";
import { destinoDocumentoPendente } from "./pendencia-documento";
import { marcarFormularios, recusaDaOutraConta } from "./conta-da-tela";
import { marcaDaConta } from "./push";
import { abreSemConta, paginaForaDaSessao } from "./fora-da-sessao";
import { apiDoUsuario, authDesteAmbiente } from "./deste-ambiente";
import { BASE } from "./porteiro";
import { cookiesDeSaida, ehPedidoSeguro, lerClaimsDoToken, resolverSessao, respostaJaGravaSessao } from "./sessao";

const PERMITIDOS_COM_SENHA_PENDENTE = new Set([
  `${BASE}/definir-senha`,
  `${BASE}/definir-senha.data`,
  `${BASE}/sair`,
  `${BASE}/sair.data`,
  `${BASE}${TELA_DA_CONTA}`,
  `${BASE}${TELA_DA_CONTA}.data`,
  `${BASE}/saude`,
  `${BASE}/sem-conexao`,
  `${BASE}/avisos/texto-neutro`,
  `${BASE}/avisos/registro`,
]);

const SO_LEITURA = new Set(["GET", "HEAD", "OPTIONS"]);

/**
 * Roda uma vez por pedido, na raiz: decide a sessão pelo Auth (conferindo ou renovando, uma chamada só), deixa no contexto para loaders e
 * actions e, na volta, regrava os cookies. Se a rota já gravou a sessão (entrar, sair), não passa por cima.
 * Se o JWT validado carregar `app_metadata.precisa_definir_senha = true`, redireciona para `/app/definir-senha` até concluir.
 * Senha e documento pendentes não barram as páginas que abrem sem conta (`fora-da-sessao.ts`).
 */
export const middlewareDeSessao: MiddlewareFunction<Response> = async ({ request, context }, next) => {
  if (paginaForaDaSessao(request)) return next();
  const auth = authDesteAmbiente();
  // Antes de qualquer espera: os cookies são os de agora, e um envio demorado não faz a leitura parecer mais nova.
  const lidaEm = Date.now();
  const { sessao, cookies, auth: respostaDoAuth } = await resolverSessao(request, auth);
  if (sessao?.usuarioId) Object.assign(sessao, { conta: await marcaDaConta(sessao.usuarioId), lidaEm });
  context.set(contextoDaSessao, sessao);
  context.set(contextoDoAuth, respostaDoAuth);
  context.set(contextoDoEnvio, request.method === "POST");

  // Antes de tudo o que age pela sessão, inclusive com senha ou documento pendente: a tela é desta conta? Vale para o que
  // não é leitura: o roteador roda a ação em `PUT`, `PATCH` e `DELETE` também.
  if (sessao && !SO_LEITURA.has(request.method)) {
    const recusa = await recusaDaOutraConta(request, sessao.conta, cookies);
    if (recusa) return recusa;
  }

  const livre = abreSemConta(request);
  if (sessao && !livre && lerClaimsDoToken(sessao.acesso).precisaDefinirSenha) {
    const url = new URL(request.url);
    if (!PERMITIDOS_COM_SENHA_PENDENTE.has(url.pathname)) {
      const destino = new URL(`${BASE}/definir-senha?origem=pendente`, url.origin);
      const cabecalhos = new Headers({ Location: destino.toString(), "Cache-Control": "no-store" });
      for (const linha of cookies) cabecalhos.append("Set-Cookie", linha);
      return new Response(null, { status: 302, headers: cabecalhos });
    }
  }

  const redirecionarDocumento = (destino: string) => {
    const headers = new Headers({ Location: new URL(`${BASE}${destino}`, request.url).toString(), "Cache-Control": "no-store" });
    for (const cookie of cookies) headers.append("Set-Cookie", cookie);
    return new Response(null, { status: 302, headers });
  };
  if (sessao && !livre && auth?.documentoLigado === true) {
    const destino = await destinoDocumentoPendente(apiDoUsuario(sessao), new URL(request.url).pathname);
    if (destino) return redirecionarDocumento(destino);
  }
  const resposta = await next();
  // A resposta que já gravou a sessão (entrar, confirmar o código, sair) vence: o que se leu antes dela era da sessão que
  // saiu, e trocar a resposta apagaria a entrada que acabou de dar certo.
  if (respostaJaGravaSessao(resposta)) return marcarFormularios(request, resposta, sessao?.conta);
  // A guarda do servidor recusou alguma chamada deste pedido: nada foi gravado, e é em outra tela que se resolve.
  if (sessao && !livre && sessao.recusaDaGuarda === "senha_pendente" && !PERMITIDOS_COM_SENHA_PENDENTE.has(new URL(request.url).pathname)) {
    return redirecionarDocumento("/definir-senha?origem=pendente");
  }
  if (sessao && !livre && sessao.recusaDaGuarda === "dispositivo_nao_verificado") {
    // Entrar de novo é o que confere o aparelho, e com a sessão de antes a tela de entrar devolveria ao início.
    const headers = new Headers({ Location: new URL(`${BASE}/entrar${request.method === "POST" ? "?sessao=envio" : ""}`, request.url).toString(), "Cache-Control": "no-store" });
    for (const linha of cookiesDeSaida(ehPedidoSeguro(request))) headers.append("Set-Cookie", linha);
    return new Response(null, { status: 302, headers });
  }
  if (sessao && auth?.documentoLigado === true && request.method === "POST" &&
      /^\/app\/turnos\/[^/]+(?:\.data)?$/.test(new URL(request.url).pathname)) {
    // Reconsulta após mutação: checkout concluído encerra a exceção já nesta resposta.
    const destino = await destinoDocumentoPendente(apiDoUsuario(sessao), "/");
    if (destino === "/conta/documento") return redirecionarDocumento(destino);
  }
  if (cookies.length > 0) {
    for (const linha of cookies) resposta.headers.append("Set-Cookie", linha);
  }
  return marcarFormularios(request, resposta, sessao?.conta);
};
