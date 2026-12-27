/**
 * PROVISÓRIO: tipos à mão do contrato 0.2.156 (área da equipe, parte 3: decidir e encerrar, pedir informação), ainda
 * em rascunho no frila-docs. Saem quando o espelho for atualizado.
 */
import type { EmailDaAcao, EmailPrevisto, Envio } from "./tipos-parte-2";

export type Conclusao = "descumpriu" | "nao_descumpriu" | "nao_confirmado";
export type Falta = "anular" | "voltar";

export type PreviaEncerrar = {
  confirmacao: string;
  falta: Falta | null;
  /** Instante, ou só o dia. */
  responder_ate: string;
  analise_passou_das_24h: boolean;
  sugere_pedir_informacao: boolean;
  envio: Envio;
  emails: EmailPrevisto[];
};
export type EncerramentoFeito = { encerrado_em: string; envio: Envio; emails: EmailDaAcao[] };
/** O último pedido de mais informação do caso, de quem quer que tenha sido. */
export type PedidoDeInformacao = {
  pedido_em: string;
  o_que_falta: string;
  situacao: "na_fila" | "enviado" | "falhou" | "sem_confirmacao" | "a_mao";
  /** Quando alguém marcou que enviou pelo suporte. */
  enviado_a_mao_em: string | null;
};
export type PreviaInformacao = { confirmacao: string; decidir_ate: string; envio: Envio; emails: EmailPrevisto[] };
export type InformacaoPedida = { feito_em: string; envio: Envio; emails: EmailDaAcao[] };
export type PedidoMarcado = { feito_em: string };
export type OperacaoDaParte3 = "caso/encerrar/conferir" | "caso/encerrar" | "caso/informacao/conferir" | "caso/informacao" | "caso/informacao/ja-enviei";
