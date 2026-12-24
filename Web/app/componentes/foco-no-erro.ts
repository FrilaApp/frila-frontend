import { useEffect, useRef } from "react";

type Campo = Pick<HTMLElement, "focus" | "getAttribute" | "scrollIntoView" | "setAttribute">;
type Formulario = { querySelector(seletor: string): Campo | null };

/**
 * Leva a pessoa ao que falta: o primeiro erro na ordem da página, seja campo marcado ou aviso sem campo (como o de uma
 * escolha entre opções). O aviso geral fica por último.
 * Depois de um envio recusado o React Router mantém a rolagem; num formulário comprido o aviso ficava fora da tela, e
 * o botão parecia não responder. Devolve `false` quando não há erro no formulário.
 */
export function focarNoPrimeiroErro(formulario: Formulario | null): boolean {
  const alvo = formulario?.querySelector('[aria-invalid="true"], [role="alert"]:not(#erro-geral)') ?? formulario?.querySelector('[role="alert"]');
  if (!alvo) return false;
  // Campo já recebe foco; o aviso só com o `tabindex`.
  if (alvo.getAttribute("aria-invalid") !== "true") alvo.setAttribute("tabindex", "-1");
  focarNoMeioDaTela(alvo);
  return true;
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
