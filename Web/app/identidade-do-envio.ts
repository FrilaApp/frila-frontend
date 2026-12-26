/**
 * Uma conta só para "é o mesmo pedido?". Daqui saem a chave que vai ao servidor e o aviso da tela: o pedido efetivo, já
 * normalizado, com o destinatário e o contexto. Vale no servidor e no navegador; campo que muda o que o servidor grava
 * precisa estar aqui.
 */
import { MAXIMO_DE_VAGAS, nomeDoCampo } from "./servidor/contratante/escala";
import { valorEmCentavos } from "./servidor/contratante/publicar-vaga";

const texto = (formulario: FormData, campo: string) => String(formulario.get(campo) ?? "").replace(/\r\n/g, "\n").trim();
const marcado = (formulario: FormData, campo: string) => formulario.get(campo) === "sim";
/** "100", "100,0" e "R$ 100,00" são o mesmo valor; o que não é valor fica como foi digitado. */
const valor = (digitado: string) => String(valorEmCentavos(digitado) ?? digitado);
const numero = (digitado: string) => (/^\d+$/.test(digitado) ? String(Number(digitado)) : digitado);
const INCLUSOS = ["inclui_refeicao", "inclui_transporte", "exige_material_proprio"];

function vaga(formulario: FormData, nome: (campo: string) => string) {
  const campo = (c: string) => texto(formulario, nome(c));
  return [
    ...["funcao_id", "dia", "inicio", "fim"].map(campo),
    valor(campo("valor")),
    numero(campo("posicoes")),
    ...["modo", "responsavel_local", "traje", "observacoes"].map(campo),
    ...INCLUSOS.map((c) => marcado(formulario, nome(c))),
  ];
}

export const identidadeDaVaga = (formulario: FormData): string => JSON.stringify(["vaga", texto(formulario, "casa"), ...vaga(formulario, (campo) => campo)]);

export function identidadeDaEscala(formulario: FormData): string {
  const quantas = Math.min(MAXIMO_DE_VAGAS, Math.max(1, Number.parseInt(texto(formulario, "itens"), 10) || 1));
  const vagas = Array.from({ length: quantas }, (_, i) => vaga(formulario, (campo) => nomeDoCampo(i, campo)));
  return JSON.stringify(["escala", texto(formulario, "casa"), texto(formulario, "nome"), texto(formulario, "data"), vagas]);
}

export const identidadeDoSuporte = (turnoId: string, formulario: FormData): string => JSON.stringify(["suporte", turnoId.toLowerCase(), texto(formulario, "categoria")]);

/** `vagaAberta`: chamando por ela, os termos são os dela, e do formulário só vai o recado. */
export function identidadeDaChamada(formulario: FormData, quem: string, vagaAberta: string | undefined): string {
  const pedido = vagaAberta
    ? [vagaAberta, texto(formulario, "recado")]
    : [
        "",
        ...["funcao_id", "dia", "inicio", "fim"].map((campo) => texto(formulario, campo)),
        valor(texto(formulario, "valor")),
        texto(formulario, "responsavel_local"),
        texto(formulario, "recado"),
        ...INCLUSOS.map((campo) => marcado(formulario, campo)),
      ];
  return JSON.stringify(["chamada", texto(formulario, "casa"), quem, ...pedido]);
}

/** Uma chamada sem resposta. Leva a chave do cartão: a busca refeita devolve a mesma a quem foi chamado. */
export type ChamadaIncerta = { quem: string; vaga?: string; chave: string; identidade: string };

export function lerChamadaIncerta(bruta: string): ChamadaIncerta | null {
  try {
    const lida = JSON.parse(bruta) as ChamadaIncerta;
    return typeof lida?.quem === "string" && typeof lida.chave === "string" && typeof lida.identidade === "string" ? lida : null;
  } catch {
    return null;
  }
}

/** Os envios sem resposta que o formulário carrega (campo `incertas`). Sem JavaScript, é assim que eles sobrevivem. */
export function incertasDoFormulario(formulario: FormData): string[] {
  try {
    const lista: unknown = JSON.parse(String(formulario.get("incertas") ?? "[]"));
    return Array.isArray(lista) ? lista.filter((item): item is string => typeof item === "string").slice(-5) : [];
  } catch {
    return [];
  }
}
