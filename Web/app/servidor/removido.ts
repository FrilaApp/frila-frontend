import { textos } from "../textos/pt-BR";

/** O que o servidor grava no lugar do endereço e de quem recebe quando uma conta é excluída. Não é texto para a tela. */
const MARCA = "[removido por exclusão de conta]";
/** A moderação só grava a dela em quem recebe: traje e observações ela apaga, e no endereço ela não mexe. */
const MARCA_DA_MODERACAO = "[removido pela moderação]";
/** Fim do prazo de guarda: vai no endereço e em quem recebe; traje e observações saem. */
const MARCA_DO_PRAZO = "Expurgado (LGPD)";

export const ENDERECO_QUE_NAO_APARECE = MARCA;

export const MARCAS_DE_TEXTO: ReadonlySet<string> = new Set([MARCA, MARCA_DA_MODERACAO, MARCA_DO_PRAZO]);

/** Tira a marca: `null` quando o dado foi removido ou não veio. */
export const semMarca = (texto: string | null | undefined): string | null => (texto?.trim() === MARCA ? null : (texto ?? null));

/** Tira as marcas internas do servidor (`exclusão`, `moderação`, `LGPD`) de textos livres. */
export const semMarcaDeTexto = (texto: string | null | undefined): string | null => {
  const limpo = texto?.trim();
  return !limpo || MARCAS_DE_TEXTO.has(limpo) ? null : (texto ?? null);
};

/** Só essa marca é o endereço que não aparece; endereço vazio ou outro texto seguem como qualquer endereço. */
export const enderecoNaoAparece = (local: string | null | undefined) => local === ENDERECO_QUE_NAO_APARECE;

/** O endereço, ou a frase de que ele foi removido. Ausente continua ausente: antes do aceite, ele ainda não veio. */
export const enderecoNaTela = (local: string) =>
  local === MARCA_DO_PRAZO ? textos.removido.enderecoPeloPrazo : (semMarca(local) ?? textos.removido.endereco);
export function nomeNaTela(nome: string) {
  if (nome === MARCA_DA_MODERACAO) return textos.removido.nomePelaModeracao;
  if (nome === MARCA_DO_PRAZO) return textos.removido.nomePeloPrazo;
  return semMarca(nome) ?? textos.removido.nome;
}
