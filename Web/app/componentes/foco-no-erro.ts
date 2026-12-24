import { useEffect, useRef } from "react";

type Campo = Pick<HTMLElement, "focus" | "scrollIntoView" | "setAttribute">;
type Formulario = { querySelector(seletor: string): Campo | null };

/**
 * Leva a pessoa ao que falta: o primeiro campo com erro ou, sem campo marcado, o aviso (o geral por último).
 * Depois de um envio recusado o React Router mantém a rolagem; num formulário comprido o aviso ficava fora da tela, e
 * o botão parecia não responder. Devolve `false` quando não há erro no formulário.
 */
export function focarNoPrimeiroErro(formulario: Formulario | null): boolean {
  const campo = formulario?.querySelector('[aria-invalid="true"]');
  const alvo = campo ?? formulario?.querySelector('[role="alert"]:not(#erro-geral)') ?? formulario?.querySelector('[role="alert"]');
  if (!alvo) return false;
  if (!campo) alvo.setAttribute("tabindex", "-1");
  // No meio da tela: aparecem o rótulo, o campo e o aviso embaixo dele, também com o teclado do celular aberto.
  alvo.focus({ preventScroll: true });
  alvo.scrollIntoView({ block: "center" });
  return true;
}

/** Ponha o `ref` devolvido no `<Form>`. A cada resposta nova da action, o foco vai ao primeiro erro. */
export function useFocoNoErro(resposta: unknown) {
  const formulario = useRef<HTMLFormElement>(null);
  useEffect(() => {
    if (resposta) focarNoPrimeiroErro(formulario.current);
  }, [resposta]);
  return formulario;
}
