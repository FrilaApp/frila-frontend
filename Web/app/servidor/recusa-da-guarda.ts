/**
 * Recusas da guarda de autenticação do servidor que se resolvem em outra tela. A guarda roda antes de qualquer função,
 * então nada foi gravado. `nao_autenticado` e `limite_excedido`, da mesma guarda, estão no catálogo do contrato.
 */
export const RECUSAS_DA_GUARDA = ["senha_pendente", "dispositivo_nao_verificado"] as const;
export type RecusaDaGuarda = (typeof RECUSAS_DA_GUARDA)[number];

export const ehRecusaDaGuarda = (codigo: unknown): codigo is RecusaDaGuarda => (RECUSAS_DA_GUARDA as readonly unknown[]).includes(codigo);
