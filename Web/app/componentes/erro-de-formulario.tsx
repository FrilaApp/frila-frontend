/**
 * O erro de formulário da web, em dois tamanhos. Sempre com ícone e texto, nunca só cor; a borda do campo errado vem
 * do `aria-invalid` (app.css). Sem conteúdo, nenhum dos dois aparece.
 */
import { type ComponentProps, createContext, type ReactNode, useContext, useEffect, useRef } from "react";

/** Traço, cor e tamanho vêm das classes `erro-geral` e `erro-campo` (app.css): a entrada está no limite do pacote. */
function IconeDeErro() {
  return (
    <svg aria-hidden="true" focusable="false" viewBox="0 0 24 24">
      <path d="M12 3.5 2.5 20.5h19Z" />
      <path d="M12 10v4.5M12 17.5h.01" />
    </svg>
  );
}

type PropsDaCaixa = Omit<ComponentProps<"div">, "title" | "className" | "role"> & {
  titulo?: string;
  /**
   * Para a tela que não leva o foco ao erro por conta própria: a resposta do envio. A cada resposta nova a caixa vai ao
   * meio da tela, porque o envio recusado mantém a rolagem.
   */
  focar?: unknown;
};

/** O erro do envio inteiro: caixa destacada, com título (quando há) e o que fazer. */
export function ErroGeral({ titulo, children, focar, ref, tabIndex, ...resto }: PropsDaCaixa) {
  const caixa = useRef<HTMLDivElement>(null);
  // As duas linhas de `focarNoMeioDaTela`, sem importar o módulo: a entrada está no limite do orçamento de pacote.
  useEffect(() => {
    if (!focar) return;
    caixa.current?.focus({ preventScroll: true });
    caixa.current?.scrollIntoView({ block: "center" });
  }, [focar]);
  if (!titulo && !children) return null;
  const focaSozinha = focar !== undefined;
  return (
    <div
      {...resto}
      ref={focaSozinha ? caixa : ref}
      tabIndex={focaSozinha ? -1 : tabIndex}
      role="alert"
      className="erro-geral"
    >
      <IconeDeErro />
      <div className={`flex min-w-0 flex-col gap-2 ${titulo ? "" : "font-semibold"}`}>
        {titulo ? <p className="text-lg font-bold">{titulo}</p> : null}
        {typeof children === "string" ? <p>{children}</p> : children}
      </div>
    </div>
  );
}

/** Nas telas de entrada o erro é um só: os campos só ficam marcados quando ele é sobre o que foi digitado. */
export const ehErroDoCampo = (codigo: string | null | undefined) => /^(email|documento|credenciais|codigo|senhas?|igual)_(?!apenas)/.test(codigo ?? "");

/** `true` no formulário que já mostra a caixa: o alerta é ela, e o texto do campo não é um segundo. */
export const ComCaixa = createContext(false);

/** O erro de um campo, logo abaixo dele. O campo se liga a ele por `aria-describedby`; sem caixa, ele é o alerta. */
export function ErroDoCampo({ id, children }: { id?: string; children?: ReactNode }) {
  const comCaixa = useContext(ComCaixa);
  return children ? (
    <p id={id} role={comCaixa ? undefined : "alert"} data-erro="campo" className="erro-campo">
      <IconeDeErro />
      <span>{children}</span>
    </p>
  ) : null;
}
