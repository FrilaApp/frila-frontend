/**
 * PROVISÓRIO: tipos à mão do contrato 0.2.155 (área da equipe, parte 2), que ainda não está na `main` do frila-docs.
 * Quando o espelho for atualizado, este arquivo sai e os nomes passam a vir de `contrato/tipos.gerado`.
 */
export type OQueOculta = "vaga" | "texto";
export type Envio = "automatico" | "a_mao" | "sem_destinatario" | "nenhum";
export type SituacaoDoEmail = "na_fila" | "enviado" | "falhou" | "sem_confirmacao" | "a_mao" | "sem_destinatario" | "cancelado";

export type EmailPrevisto = { para: "quem_publicou" | "quem_denunciou"; tipo: "ocultacao" | "volta" | "resposta" | "informacao" | "reativacao" | "suspensao_mantida"; assunto: string; texto: string };
export type EmailDaAcao = { para: EmailPrevisto["para"]; tipo: EmailPrevisto["tipo"]; situacao: SituacaoDoEmail };
export type VagaDoCaso = { id: string; funcao: string; inicio: string; observacoes: string | null };
export type Ocultado = { vaga: string; o_que: OQueOculta; em: string; funcao: string; inicio: string };
export type VagaNaPrevia = { id: string; funcao: string; inicio: string; confirmados: number; candidaturas_pendentes: number };

export type PreviaOcultar = { confirmacao: string; o_que: OQueOculta; vaga: VagaNaPrevia; envio: Envio; emails: EmailPrevisto[] };
export type AcaoNoConteudo = { feito_em: string; envio: Envio; emails: EmailDaAcao[] };
export type PreviaReexibir = PreviaOcultar & { oferece_de_novo: boolean; cancela_primeiro: boolean };
export type PreviaSeparar = { confirmacao: string; sai_do_ar: string | null; envio: Envio; emails: EmailPrevisto[] };
export type Separado = { separado_em: string; conteudo_oculto: boolean };

/** As operações que o contrato gerado ainda não conhece. */
export type OperacaoDaParte2 = "caso/vagas" | `caso/${"ocultar" | "reexibir" | "separar"}${"" | "/conferir"}`;
