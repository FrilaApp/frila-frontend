/** O campo que diz de qual conta é a tela que mandou o envio. O valor é o resumo da conta (`marcaDaConta`). */
export const CAMPO_DA_CONTA = "de_conta";
/** Marca o campo que o servidor escreveu no HTML: o navegador o tira antes de o React assumir a página. */
export const DO_SERVIDOR = "data-de-conta";
/** A página que diz qual conta está aberta. As guardas de senha e de documento pendentes deixam passar. */
export const TELA_DA_CONTA = "/conta-mudou";

/** Telas que gravam na conta sem dizer qual: a raiz diz, acima delas. */
const GRAVAM_SEM_DIZER = { "/definir-senha": "definindoASenha", "/convite": "aceitandoOConvite" } as const;

/** A frase da tela deste caminho (sem o `/app`), ou nada. Maiúscula e barra no fim abrem a mesma tela. */
export const fraseDaConta = (caminho: string) => (GRAVAM_SEM_DIZER as Partial<Record<string, (typeof GRAVAM_SEM_DIZER)[keyof typeof GRAVAM_SEM_DIZER]>>)[caminho.toLowerCase().replace(/\/+$/, "")];
