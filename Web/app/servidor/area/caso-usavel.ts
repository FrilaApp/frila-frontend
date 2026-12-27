/**
 * O `caso` que vem numa recusa só é usado se tiver o que a tela escreve. Faltando algo, vale só a recusa: a página não
 * pode cair por causa dele.
 */
import type { VisaoDoCaso } from "./chamar";

type Campos = Record<string, unknown>;
export const objeto = (valor: unknown): valor is Campos => typeof valor === "object" && valor !== null;
export const textos = (de: Campos, ...nomes: string[]) => nomes.every((nome) => typeof de[nome] === "string");
export const instantes = (de: Campos, ...nomes: string[]) => nomes.every((nome) => typeof de[nome] === "string" && !Number.isNaN(Date.parse(de[nome])));
export const nuloOu = (valor: unknown, serve: (campos: Campos) => boolean) => valor === null || (objeto(valor) && serve(valor));
/** Texto ou nulo, em cada campo: o que a tela escreve como relato ou nome. */
const textosOuNulos = (de: Campos, ...nomes: string[]) => nomes.every((nome) => de[nome] === null || typeof de[nome] === "string");
const intervalo = (de: Campos) => textos(de, "funcao") && instantes(de, "inicio", "fim");

const ENVIOS: unknown[] = ["automatico", "a_mao", "sem_destinatario", "nenhum"];

/** A prévia de reativar ou manter só vira tela com o que a tela escreve. Se é o Frila que envia, o texto tem de vir junto. */
export function previaDeDecisaoUsavel(previa: unknown, reativar: boolean): boolean {
  if (!objeto(previa) || typeof previa.confirmacao !== "string" || !previa.confirmacao || !ENVIOS.includes(previa.envio)) return false;
  if (!Array.isArray(previa.emails) || !previa.emails.every((email) => objeto(email) && textos(email, "assunto", "texto"))) return false;
  if (previa.envio === "automatico" && previa.emails.length === 0) return false;
  return !reativar || (typeof previa.houve_cancelamento === "boolean" && typeof previa.cancela_aviso_de_suspensao === "boolean");
}

export function casoUsavel(caso: unknown): caso is VisaoDoCaso {
  if (!objeto(caso) || !textos(caso, "id", "protocolo_curto")) return false;
  if (caso.situacao === "encerrado") return textos(caso, "encerrado_por") && instantes(caso, "encerrado_em");
  if (!textos(caso, "tipo", "versao") || !instantes(caso, "decidir_ate", "volta_para_a_fila_em")) return false;
  if (caso.prazo_por_lei_horas !== null && typeof caso.prazo_por_lei_horas !== "number") return false;
  if (!textosOuNulos(caso, "assumido_por") || (caso.assumido_em !== null && !instantes(caso, "assumido_em"))) return false;
  if (caso.situacao === "antes_de_assumir") return true;
  if (caso.situacao !== "comigo" || !instantes(caso, "criada_em") || !Array.isArray(caso.feito_por_mim) || !textosOuNulos(caso, "relato")) return false;
  if (caso.ocultado !== undefined && !(Array.isArray(caso.ocultado) && caso.ocultado.every((item) => objeto(item) && textos(item, "vaga", "o_que", "funcao") && instantes(item, "em", "inicio")))) return false;
  const pedido = caso.pedido_de_informacao ?? null;
  if (!nuloOu(pedido, (p) => textos(p, "o_que_falta", "situacao") && instantes(p, "pedido_em") && (p.enviado_a_mao_em === null || instantes(p, "enviado_a_mao_em")))) return false;
  return (
    caso.feito_por_mim.every((item) => objeto(item) && textos(item, "acao") && instantes(item, "em")) &&
    nuloOu(caso.denunciado, (d) => textos(d, "papel", "conta_estado") && textosOuNulos(d, "nome", "publicada_por")) &&
    nuloOu(caso.contestacao, (c) => textos(c, "texto", "suspensa_por", "motivo_lido_pela_pessoa") && instantes(c, "suspensa_em")) &&
    nuloOu(
      caso.conteudo,
      (c) =>
        Array.isArray(c.campos) &&
        c.campos.every((campo) => objeto(campo) && textos(campo, "rotulo", "texto")) &&
        nuloOu(c.vaga, (vaga) => intervalo(vaga) && textos(vaga, "casa", "estado") && typeof vaga.confirmados === "number" && typeof vaga.candidaturas_pendentes === "number") &&
        nuloOu(c.turno, intervalo),
    )
  );
}
