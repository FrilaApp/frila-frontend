/**
 * A dúvida de uma ação que ficou sem confirmação vai no endereço da fila, e não em cookie: ali o sucesso de outra aba a
 * trocaria por uma certeza. O Worker redireciona para lá, e a tela usa o mesmo endereço quando a conexão cai. Não leva
 * nada do caso, e um endereço forjado só mostra a dúvida.
 */
export const ACOES_COM_DUVIDA = ["assumir", "passar", "ocultar", "reexibir", "separar", "encerrar", "informacao", "marcacao"] as const;
export type AcaoComDuvida = (typeof ACOES_COM_DUVIDA)[number];
export type TelaEmDuvida = `${AcaoComDuvida}_em_duvida`;
export const filaEmDuvida = (acao: AcaoComDuvida) => `/equipe?aviso=${acao}-em-duvida`;
