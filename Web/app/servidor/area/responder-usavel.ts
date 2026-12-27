/**
 * O item de Responder só entra na tela com a forma e a situação que o contrato conhece, como o caso em `caso-usavel.ts`.
 * Campo novo não o recusa, senão o contrato não cresce. A exceção é marca de separação, com qualquer nome e em qualquer
 * nível: caso separado não aparece nunca.
 */
import { textosDaArea } from "../../area/textos";
import { instantes, nuloOu, objeto, textos } from "./caso-usavel";
import type { AResponder, ItemAResponder, LinhaAResponder } from "./tipos-parte-3";

const SITUACOES: unknown[] = ["falta", "automatico_nao_saiu", "a_mao", "conta_excluida"];
const CONCLUSOES: unknown[] = [null, "descumpriu", "nao_descumpriu", "nao_confirmado"];
/** O número vai no endereço da tela. */
const NUMERO = /^[0-9a-f]{8}(?:-[0-9a-f]{4}){3}-[0-9a-f]{12}$/;

/** Uma marca vazia (`null` ou `false`) não marca nada. */
const separado = (valor: unknown): boolean =>
  objeto(valor) && Object.entries(valor).some(([chave, dentro]) => (/separa/i.test(chave) && dentro !== null && dentro !== false) || separado(dentro));

export function linhaUsavel(linha: unknown): linha is LinhaAResponder {
  if (!objeto(linha) || separado(linha) || !textos(linha, "id", "protocolo_curto", "motivo", "encerrado_por") || !instantes(linha, "responder_ate", "encerrado_em")) return false;
  if (!NUMERO.test(linha.id as string) || !/^[0-9A-F]{8}$/.test(linha.protocolo_curto as string)) return false;
  return typeof linha.vencido === "boolean" && SITUACOES.includes(linha.situacao) && Object.hasOwn(textosDaArea.fila.motivos, linha.motivo as string);
}

export function itemUsavel(item: unknown): item is ItemAResponder {
  if (!linhaUsavel(item)) return false;
  const campos = item as unknown as Record<string, unknown>;
  return (
    textos(campos, "versao") &&
    CONCLUSOES.includes(campos.conclusao) &&
    (campos.frase === null || typeof campos.frase === "string") &&
    nuloOu(campos.texto_travado, (email) => textos(email, "assunto", "texto")) &&
    Array.isArray(campos.emails) &&
    (campos.perigo_no_relato === undefined || typeof campos.perigo_no_relato === "boolean")
  );
}

/** As linhas são conferidas uma a uma: uma ruim não derruba as outras. */
export const listaUsavel = (lista: unknown): lista is Omit<AResponder, "itens"> & { itens: unknown[] } => objeto(lista) && instantes(lista, "atualizado_em") && Array.isArray(lista.itens);
