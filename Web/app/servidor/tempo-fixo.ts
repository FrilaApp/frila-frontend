/** Quanto a tela espera antes de seguir. O envio que passar disso termina em segundo plano. */
export const TEMPO_DA_RESPOSTA_MS = 1500;

/**
 * Resposta em prazo fixo: devolve o resultado que chegou até ele, ou `null`. O trabalho segue em segundo plano
 * (`waitUntil`) e não é cortado pela resposta.
 */
export async function emTempoFixo<T>(trabalho: Promise<T>, ms = TEMPO_DA_RESPOSTA_MS): Promise<T | null> {
  let pronto: T | null = null;
  const terminar = trabalho.then(
    (resultado) => {
      pronto = resultado;
    },
    () => undefined,
  );
  import("cloudflare:workers").then(({ waitUntil }) => waitUntil(terminar)).catch(() => undefined);
  await new Promise((seguir) => setTimeout(seguir, ms));
  return pronto;
}
