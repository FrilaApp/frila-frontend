/**
 * PROVISÓRIO: tipos à mão do contrato 0.2.157 (área da equipe, parte 4: contestação de suspensão), ainda em rascunho no
 * frila-docs. Saem quando o espelho for atualizado.
 */
import type { EmailDaAcao, Envio } from "./tipos-parte-2";

export type PreviaDeDecisao = {
  confirmacao: string;
  envio: Envio;
  /** O texto como vai sair: vem do servidor, e a web nunca o monta. */
  emails: { assunto: string; texto: string }[];
  /** Só ao reativar. */
  houve_cancelamento?: boolean;
  cancela_aviso_de_suspensao?: boolean;
};
export type DecisaoFeita = { reativada_em?: string; decidido_em?: string; envio: Envio; emails: EmailDaAcao[] };
export type OperacaoDaParte4 = `caso/${"reativar" | "manter"}${"" | "/conferir"}`;
