/**
 * As peças da denúncia urgente (perguntas, textos e frases) só vêm quando há o que mostrar com o recurso ligado: a tela de
 * denúncia de sempre não as baixa. No servidor elas já estão à mão, e a página sai inteira, também sem JavaScript.
 */
import { use } from "react";

const juntar = () => Promise.all([import("./denuncia-urgente"), import("../textos/denuncia-urgente")]).then(([pecas, t]) => ({ ...pecas, textos: t.denunciaUrgente }));
export type PecasDaUrgente = Awaited<ReturnType<typeof juntar>>;

// Só o servidor espera na carga do módulo; no navegador a condição é falsa e a linha some do pacote. Um `import` comum
// aqui juntaria as peças ao pacote da tela.
const noServidor = import.meta.env.SSR ? await juntar() : null;

let pedido: Promise<PecasDaUrgente> | undefined;

/**
 * O pedaço não veio (rede, publicação nova). A página que o servidor mandou funciona sozinha, como sem JavaScript: fica
 * como está. Quem chegou por um link de dentro do app ainda não a tem montada, e o endereço é aberto de novo.
 */
function semOPedaco(): Promise<never> {
  if (!document.querySelector("[data-denuncia]")) window.location.reload();
  return new Promise(() => {});
}

/** Pode ser chamado dentro de condição (`use`). Sem as peças, o React segura o desenho até elas chegarem. */
export function pecasDaUrgente(): PecasDaUrgente {
  return noServidor ?? use((pedido ??= juntar().catch(semOPedaco)));
}
