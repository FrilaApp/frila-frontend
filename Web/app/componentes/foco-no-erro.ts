import { useEffect, useRef } from "react";

type Campo = Pick<HTMLElement, "focus" | "getAttribute" | "scrollIntoView" | "setAttribute"> & Partial<Pick<HTMLElement, "getBoundingClientRect">>;
type Formulario = { querySelector(seletor: string): Campo | null };

/**
 * Leva a pessoa ao que falta: o primeiro erro na ordem da página, seja campo marcado ou aviso sem campo (como o de uma
 * escolha entre opções). O aviso geral fica por último.
 * Depois de um envio recusado o React Router mantém a rolagem; num formulário comprido o aviso ficava fora da tela, e
 * o botão parecia não responder. Devolve `false` quando não há erro no formulário.
 */
export function focarNoPrimeiroErro(formulario: Formulario | null): boolean {
  const alvo = formulario?.querySelector('[aria-invalid="true"], [role="alert"]:not(#erro-geral), [data-erro="campo"]') ?? formulario?.querySelector('[role="alert"]');
  if (!alvo) return false;
  // Campo já recebe foco; o aviso só com o `tabindex`.
  if (alvo.getAttribute("aria-invalid") !== "true") alvo.setAttribute("tabindex", "-1");
  const caixa = formulario?.querySelector('[id="erro-geral"]');
  if (caixa && caixa !== alvo && cabemJuntos(caixa, alvo)) {
    // A caixa diz o que houve: centralizar o campo cortaria o título dela em cima.
    alvo.focus({ preventScroll: true });
    caixa.scrollIntoView({ block: "start" });
  } else {
    focarNoMeioDaTela(alvo);
  }
  return true;
}

/** Do alto da caixa ao pé do campo cabe na tela? */
function cabemJuntos(caixa: Campo, alvo: Campo): boolean {
  const topo = caixa.getBoundingClientRect?.().top;
  const base = alvo.getBoundingClientRect?.().bottom;
  return topo !== undefined && base !== undefined && base - topo <= globalThis.innerHeight;
}

/** No meio da tela: aparecem o rótulo, o campo e o aviso embaixo dele, também com o teclado do celular aberto. */
export function focarNoMeioDaTela(alvo: Pick<Campo, "focus" | "scrollIntoView">): void {
  alvo.focus({ preventScroll: true });
  alvo.scrollIntoView({ block: "center" });
}

/** Ponha o `ref` devolvido no `<Form>`. A cada resposta nova da action, o foco vai ao primeiro erro. */
export function useFocoNoErro(resposta: unknown) {
  const formulario = useRef<HTMLFormElement>(null);
  useEffect(() => {
    if (resposta) focarNoPrimeiroErro(formulario.current);
  }, [resposta]);
  return formulario;
}
