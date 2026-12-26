/**
 * Uma conta só para "é o mesmo pedido?". Daqui saem a chave que vai ao servidor e o aviso da tela: o pedido como o
 * validador o monta, com o contexto. Vale no servidor e no navegador.
 */
import { lerFormularioDaEscala, valoresDaEscala } from "./servidor/contratante/escala";
import { lerFormularioDaVaga, valoresDoFormulario } from "./servidor/contratante/publicar-vaga";

const texto = (formulario: FormData, campo: string) => String(formulario.get(campo) ?? "").trim();
/** O envio troca a quebra de linha por CRLF, e o `FormData` lido na tela, não. */
const escrever = (partes: unknown[]) => JSON.stringify(partes, (_, v: unknown) => (typeof v === "string" ? v.replace(/\r\n/g, "\n") : v));

// O que o validador não consegue montar não vai ao servidor: ali vale o que foi digitado.
export function identidadeDaVaga(formulario: FormData): string {
  const digitado = valoresDoFormulario(formulario);
  const lido = lerFormularioDaVaga(digitado);
  return escrever(["vaga", texto(formulario, "casa"), lido.ok ? lido.vaga : digitado]);
}

export function identidadeDaEscala(formulario: FormData): string {
  const digitado = valoresDaEscala(formulario);
  const lido = lerFormularioDaEscala(digitado);
  return escrever(["escala", texto(formulario, "casa"), lido.ok ? [lido.evento, lido.itens] : digitado]);
}

export const identidadeDoSuporte = (turnoId: string, formulario: FormData): string => escrever(["suporte", turnoId.toLowerCase(), String(formulario.get("categoria") ?? "")]);

/** Os envios sem resposta que o formulário carrega (campo `incertas`). Sem JavaScript, é assim que eles sobrevivem. */
export function incertasDoFormulario(formulario: FormData): string[] {
  try {
    const lista: unknown = JSON.parse(String(formulario.get("incertas") ?? "[]"));
    return Array.isArray(lista) ? lista.filter((item): item is string => typeof item === "string").slice(-5) : [];
  } catch {
    return [];
  }
}
