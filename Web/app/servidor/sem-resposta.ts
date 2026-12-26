/**
 * Só nega o que tem código de recusa. Sem ele (prazo, conexão, 502, 504) o pedido saiu e pode ter sido gravado: a
 * resposta vai marcada `duvida`, como a do envio que cai no navegador, e a tela diz onde conferir em vez de dizer que
 * não foi (`componentes/envio-em-duvida.tsx`).
 */
export const comDuvida = <Resposta extends object>(resposta: Resposta, motivo: string): Resposta & { duvida?: true } =>
  motivo === "indisponivel" ? { ...resposta, duvida: true } : resposta;
