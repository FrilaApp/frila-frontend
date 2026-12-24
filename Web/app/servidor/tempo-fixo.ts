/** Responde sempre no mesmo instante, para o tempo de espera não dizer nada sobre o que o servidor encontrou. */
export const TEMPO_DA_RESPOSTA_MS = 1500;

/**
 * O resultado, se ele chegou até o instante fixo; senão, `null`, e o trabalho termina em segundo plano (`waitUntil`), sem
 * ser cortado pela resposta. Quem chega antes também espera.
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
