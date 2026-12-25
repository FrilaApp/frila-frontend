/**
 * Vagas que o servidor acabou de recusar com `409 vaga_encerrada` (cartão OiL8roRZ; paridade com
 * `FeedVagasViewModel.retiradas` do iOS e Android). O agendador fecha a vaga em até 1 minuto:
 * nesse intervalo `vagas_abertas` ainda pode trazê-la. Um cookie curto (`Max-Age=120`, `HttpOnly`,
 * `SameSite=Lax`) mantém essas vagas fora da lista por 2 minutos; depois volta a valer o servidor.
 */
import { ehPedidoSeguro } from "../sessao";

const NOME_BASE = "frila-vagas-encerradas";
const PRAZO_S = 120;
const MAX_ENTRADAS = 20;
const UUID = /^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$/i;

const nomeDoCookie = (seguro: boolean) => (seguro ? `__Host-${NOME_BASE}` : NOME_BASE);

function lerEntradasValidas(request: Request, agoraS: number): Map<string, number> {
  const nome = nomeDoCookie(ehPedidoSeguro(request));
  const bruto = new RegExp(`(?:^|;\\s*)${nome}=([^;]+)(?:;|$)`).exec(request.headers.get("Cookie") ?? "")?.[1];
  const mapa = new Map<string, number>();
  if (!bruto) return mapa;
  for (const item of bruto.split(",")) {
    const [id, expStr] = item.split(":");
    const exp = Number(expStr);
    if (id && UUID.test(id) && Number.isFinite(exp) && agoraS < exp) {
      mapa.set(id.toLowerCase(), exp);
    }
  }
  return mapa;
}

/** IDs (em minúsculas) das vagas recusadas como `vaga_encerrada` cujo prazo de 2 minutos ainda não venceu. */
export function lerVagasEncerradas(request: Request, agoraMs: number = Date.now()): Set<string> {
  const agoraS = Math.floor(agoraMs / 1000);
  return new Set(lerEntradasValidas(request, agoraS).keys());
}

/**
 * Grava (ou renova) `vagaId` no cookie curto de vagas encerradas, preservando outras ainda dentro do prazo.
 * Devolve `null` se `vagaId` não for um UUID válido.
 */
export function cookieVagaEncerrada(request: Request, vagaId: string, agoraMs: number = Date.now()): string | null {
  if (!UUID.test(vagaId)) return null;
  const seguro = ehPedidoSeguro(request);
  const agoraS = Math.floor(agoraMs / 1000);
  const entradas = lerEntradasValidas(request, agoraS);
  const idNormalizado = vagaId.toLowerCase();
  entradas.delete(idNormalizado);
  entradas.set(idNormalizado, agoraS + PRAZO_S);
  while (entradas.size > MAX_ENTRADAS) {
    const primeiro = entradas.keys().next().value;
    if (primeiro === undefined) break;
    entradas.delete(primeiro);
  }
  const valor = Array.from(entradas.entries())
    .map(([id, exp]) => `${id}:${exp}`)
    .join(",");
  return `${nomeDoCookie(seguro)}=${valor}; Path=/; Max-Age=${PRAZO_S}; HttpOnly; SameSite=Lax${seguro ? "; Secure" : ""}`;
}
