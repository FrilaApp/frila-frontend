/**
 * A resposta anterior sem a recusa dela, para a tela que grava. Quando o envio se perde (sem-internet.tsx), o servidor
 * pode ter gravado, e a recusa do envio de antes ficaria ao lado do aviso de dúvida. O que foi digitado, o passo, a
 * chave contra envio repetido e a lista ficam. A rota que usa declara `handle = { semRecusa: semARecusa }`; as telas em
 * que a recusa faz parte do estado (denúncia e bloqueio) não usam: sem o `erro`, elas se dariam por concluídas.
 */
const DA_RECUSA = new Set(["erro", "erros", "falha", "falhaDispositivos", "falhaAoSair", "recusa", "campo", "resultado", "cancelamento", "avaliacao", "aviso"]);

type Cartao = { situacao?: { tipo: string } };
const semFalhaNoCartao = (cartao: Cartao) => (cartao.situacao?.tipo === "falha" || cartao.situacao?.tipo === "vaga_aberta_sem_termos" ? { ...cartao, situacao: undefined } : cartao);

export function semARecusa(anterior: unknown): unknown {
  if (!anterior || typeof anterior !== "object") return undefined;
  const resto: Record<string, unknown> = Object.fromEntries(Object.entries(anterior).filter(([chave]) => !DA_RECUSA.has(chave)));
  // Na busca, a lista é o estado da tela, e há recusa dentro dela.
  if ("errosDosTermos" in resto) resto.errosDosTermos = {};
  if (Array.isArray(resto.cartoes)) resto.cartoes = resto.cartoes.map(semFalhaNoCartao);
  // Sem mais nada, não há resposta: um objeto vazio faria a tela ler sucesso ("salvas").
  return Object.keys(resto).length > 0 ? resto : undefined;
}
