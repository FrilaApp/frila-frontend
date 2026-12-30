/**
 * O envio confere a conta da tela: quem manda é o cookie, e a tela pode ter sido montada com a sessão de outra conta.
 * Todo `POST` de quem está na sessão leva o resumo da conta que a tela mostrava, e nada roda se ele não for o dela.
 *
 * O campo entra em dois lugares, sem mexer em formulário nenhum: o servidor o escreve em cada formulário do HTML (vale
 * sem JavaScript), e o navegador o põe em cada envio (`pwa/conta-da-aba.ts`).
 */
import { redirectDocument } from "react-router";

import { CAMPO_DA_CONTA, DO_SERVIDOR } from "../conta-da-tela";
import { lerAteOLimite } from "./contratante/foto-do-perfil";
import { rotaDe } from "./fora-da-sessao";
import { BASE } from "./porteiro";
import { LIMITE_DO_PEDIDO } from "./profissional/foto";

/**
 * Envios que não agem sobre a conta da sessão: a entrada (e a volta do Google), o registro dos avisos, que já confere a
 * conta, e a denúncia de quem não tem conta. Rota nova fica de fora desta lista e, portanto, confere.
 */
export const ISENTAS: ReadonlySet<string> = new Set(["/entrar", "/criar-conta", "/recuperar-senha", "/entrar/google/retorno", "/avisos/registro", "/denunciar-imagem-intima"]);

const CODIGO_DO_CONVITE = /^[0-9a-f]{64}$/i;

/** Os campos do envio, lidos de uma cópia e com teto: a ação ainda lê o corpo inteiro. `null`: grande demais ou ilegível. */
async function camposDoEnvio(request: Request): Promise<FormData | null> {
  if (Number(request.headers.get("Content-Length") ?? 0) > LIMITE_DO_PEDIDO) return null;
  try {
    const corpo = await lerAteOLimite(request.clone(), LIMITE_DO_PEDIDO);
    return corpo ? await new Response(corpo, { headers: { "Content-Type": request.headers.get("Content-Type") ?? "" } }).formData() : null;
  } catch {
    return null;
  }
}

/**
 * `null`: o envio segue. Senão, a recusa: a página vem de novo, inteira, com o aviso, e os cookies da sessão vão junto. A
 * resposta é a mesma em toda rota. O código do convite, que fica depois do `#`, volta para o endereço.
 */
export async function recusaDaOutraConta(request: Request, conta: string | undefined, cookies: string[]): Promise<Response | null> {
  const rota = rotaDe(request).slice(BASE.length) || "/";
  if (ISENTAS.has(rota)) return null;
  const campos = await camposDoEnvio(request);
  const enviadas = campos?.getAll(CAMPO_DA_CONTA) ?? [];
  if (conta && enviadas.length === 1 && enviadas[0] === conta) return null;

  const codigo = rota === "/convite" ? String(campos?.get("token") ?? "").trim() : "";
  const destino = rota === "/convite" ? `/convite?conta=mudou${CODIGO_DO_CONVITE.test(codigo) ? `#${codigo}` : ""}` : "/?conta=mudou";
  const headers = new Headers({ "Cache-Control": "no-store" });
  for (const cookie of cookies) headers.append("Set-Cookie", cookie);
  return redirectDocument(new URL(`${BASE}${destino}`, request.url).toString(), { status: 303, headers });
}

/** Escreve a conta em cada formulário de envio do documento. A página sem conexão fica guardada no aparelho: nunca leva. */
export function marcarFormularios(request: Request, resposta: Response, conta: string | undefined): Response {
  if (!conta || !resposta.headers.get("Content-Type")?.startsWith("text/html") || rotaDe(request) === `${BASE}/sem-conexao`) return resposta;
  if (typeof HTMLRewriter === "undefined") return resposta;
  const campo = `<input type="hidden" name="${CAMPO_DA_CONTA}" value="${conta}" ${DO_SERVIDOR}="">`;
  return new HTMLRewriter().on('form[method="post" i]', { element: (formulario) => void formulario.append(campo, { html: true }) }).transform(resposta);
}
