import { textos } from "../textos/pt-BR";

/** O que o servidor grava no lugar do endereço e de quem recebe quando uma conta é excluída. Não é texto para a tela. */
const MARCA = "[removido por exclusão de conta]";

/** Tira a marca: `null` quando o dado foi removido ou não veio. */
export const semMarca = (texto: string | null | undefined): string | null => (texto?.trim() === MARCA ? null : (texto ?? null));

/** O endereço, ou a frase de que ele foi removido. Ausente continua ausente: antes do aceite, ele ainda não veio. */
export const enderecoNaTela = (local: string) => semMarca(local) ?? textos.removido.endereco;
export const nomeNaTela = (nome: string) => semMarca(nome) ?? textos.removido.nome;
