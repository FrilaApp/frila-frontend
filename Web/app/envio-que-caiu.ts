/**
 * O envio que caiu, guardado junto da marca de dúvida que o representa (`pwa/sem-internet.tsx` guarda,
 * `useUltimoEnvio` lê). Numa queda na hora, a tela não chega a desenhar o envio no ar, e não o saberia de outro jeito.
 */
export const envioQueCaiu = new WeakMap<object, FormData>();
