/**
 * PROVISÓRIO: tipos à mão do contrato 0.2.156 (área da equipe, parte 3: decidir e encerrar, pedir informação, Responder), ainda
 * em rascunho no frila-docs. Saem quando o espelho for atualizado.
 */
import type { components } from "../../contrato/tipos.gerado";
import type { EmailDaAcao, EmailPrevisto, Envio } from "./tipos-parte-2";

type MotivoNaFila = components["schemas"]["MotivoDenuncia"];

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
export type OperacaoDaParte3 = "caso/encerrar/conferir" | "caso/encerrar" | "caso/informacao/conferir" | "caso/informacao" | "caso/informacao/ja-enviei" | "responder" | "responder/caso" | "responder/conferir" | "responder/enviar" | "responder/ja-respondi" | "responder/baixa";

export type SituacaoDeResposta = "falta" | "automatico_nao_saiu" | "a_mao" | "conta_excluida";
/** Um encerrado em que quem denunciou ainda não teve resposta: sem relato nem nome. */
export type LinhaAResponder = {
  id: string;
  protocolo_curto: string;
  motivo: MotivoNaFila;
  /** Instante, ou só o dia. */
  responder_ate: string;
  vencido: boolean;
  encerrado_por: string;
  encerrado_em: string;
  situacao: SituacaoDeResposta;
};
export type AResponder = { atualizado_em: string; itens: LinhaAResponder[] };
export type ItemAResponder = LinhaAResponder & {
  versao: string;
  conclusao: Conclusao | null;
  frase: string | null;
  /** Só no automático que não saiu. */
  texto_travado: EmailPrevisto | null;
  emails: EmailDaAcao[];
  perigo_no_relato?: boolean;
};
export type PreviaResposta = { confirmacao: string; responder_ate: string; analise_passou_das_24h: boolean; envio: Envio; emails: EmailPrevisto[] };
/** `respondido_em` nulo: o Frila não envia, e o item continua em Responder. */
export type RespostaFeita = { respondido_em: string | null; envio: Envio; emails: EmailDaAcao[] };
export type RegistroFeito = { feito_em: string };
