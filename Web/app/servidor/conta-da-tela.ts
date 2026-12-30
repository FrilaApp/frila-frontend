/**
 * O envio confere a conta da tela. Todo envio de quem está na sessão leva o resumo da conta que a tela mostrava, e nada
 * roda se ele não for o dela.
 *
 * O campo entra em dois lugares, sem mexer em formulário nenhum: o servidor o escreve em cada formulário do HTML (vale
 * sem JavaScript), e o navegador o põe em cada envio (`pwa/conta-da-aba.ts`).
 */
import { redirectDocument } from "react-router";

import { CAMPO_DA_CONTA, DO_SERVIDOR, TELA_DA_CONTA } from "../conta-da-tela";
import { lerAteOLimite } from "./contratante/foto-do-perfil";
import { rotaDe } from "./fora-da-sessao";
import { BASE } from "./porteiro";
import { LIMITE_DO_PEDIDO } from "./profissional/foto";

/**
 * Envios que não agem sobre a conta da sessão: a entrada (e a volta do Google), o registro dos avisos, que já confere a
 * conta, e a denúncia de quem não tem conta. Rota nova fica de fora desta lista e, portanto, confere.
 */
export const ISENTAS: ReadonlySet<string> = new Set(["/entrar", "/criar-conta", "/recuperar-senha", "/entrar/google/retorno", "/avisos/registro", "/denunciar-imagem-intima"]);

/** Os campos do envio, lidos de uma cópia e com teto: a ação ainda lê o corpo inteiro. */
async function camposDoEnvio(request: Request): Promise<FormData | "grande" | "ilegivel"> {
  if (Number(request.headers.get("Content-Length") ?? 0) > LIMITE_DO_PEDIDO) return "grande";
  try {
    const corpo = await lerAteOLimite(request.clone(), LIMITE_DO_PEDIDO);
    if (!corpo) return request.body ? "grande" : "ilegivel";
    return await new Response(corpo, { headers: { "Content-Type": request.headers.get("Content-Type") ?? "" } }).formData();
  } catch {
    return "ilegivel";
  }
}

/**
 * `null`: o envio segue. Senão, a recusa: a página da conta aberta vem, inteira, e os cookies da sessão vão junto. A
 * resposta é a mesma em toda rota.
 */
export async function recusaDaOutraConta(request: Request, conta: string | undefined, cookies: string[]): Promise<Response | null> {
  const rota = rotaDe(request).slice(BASE.length) || "/";
  if (ISENTAS.has(rota)) return null;
  const campos = await camposDoEnvio(request);
  // Foto acima do limite: a própria ação lê com o mesmo teto, não grava nada e diz que é o tamanho.
  if (campos === "grande" && rota === "/perfil/foto") return null;
  const enviadas = campos instanceof FormData ? campos.getAll(CAMPO_DA_CONTA) : [];
  if (conta && enviadas.length === 1 && enviadas[0] === conta) return null;

  // Sem o campo (tela de antes desta versão), não se afirma que a conta é outra.
  const destino = new URLSearchParams({ envio: "1", ...(enviadas.length > 0 ? { outra: "1" } : {}), ...(rota === "/convite" ? { convite: "1" } : {}) });
  const headers = new Headers({ "Cache-Control": "no-store" });
  for (const cookie of cookies) headers.append("Set-Cookie", cookie);
  return redirectDocument(new URL(`${BASE}${TELA_DA_CONTA}?${destino}`, request.url).toString(), { status: 303, headers });
}

/** Escreve a conta em cada formulário de envio do documento. A página sem conexão fica guardada no aparelho: nunca leva. */
export function marcarFormularios(request: Request, resposta: Response, conta: string | undefined): Response {
  if (!conta || !resposta.headers.get("Content-Type")?.startsWith("text/html") || rotaDe(request) === `${BASE}/sem-conexao`) return resposta;
  if (typeof HTMLRewriter === "undefined") return resposta;
  const campo = `<input type="hidden" name="${CAMPO_DA_CONTA}" value="${conta}" ${DO_SERVIDOR}="">`;
  return new HTMLRewriter().on('form[method="post" i]', { element: (formulario) => void formulario.append(campo, { html: true }) }).transform(resposta);
}
