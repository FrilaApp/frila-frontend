import { useEffect, useRef, useState } from "react";

export type CampoDeSenhaProps = {
  id: string;
  name: string;
  autoComplete: "new-password" | "current-password";
  required?: boolean;
  minLength?: number;
  ariaInvalid?: boolean;
  ariaDescribedBy?: string;
  className?: string;
  /** Quando true (ex.: formulário enviando), força retorno imediato para oculto. */
  ocultarAoEnviar?: boolean;
  rotuloMostrar?: string;
  rotuloOcultar?: string;
};

export type AcaoVisibilidadeSenha = "alternar" | "ocultar_envio" | "ocultar_segundo_plano" | "ocultar_saida";

export function reduzirVisibilidadeSenha(visivelAtual: boolean, acao: AcaoVisibilidadeSenha): boolean {
  if (acao === "alternar") return !visivelAtual;
  return false;
}

export function vincularOcultacaoEmSegundoPlano(
  doc: Pick<Document, "hidden" | "addEventListener" | "removeEventListener">,
  win: Pick<Window, "addEventListener" | "removeEventListener">,
  aoOcultar: () => void,
): () => void {
  const aoMudarVisibilidade = () => {
    if (doc.hidden) aoOcultar();
  };
  doc.addEventListener("visibilitychange", aoMudarVisibilidade);
  win.addEventListener("pagehide", aoOcultar);
  return () => {
    doc.removeEventListener("visibilitychange", aoMudarVisibilidade);
    win.removeEventListener("pagehide", aoOcultar);
  };
}

export function restaurarSelecaoAposAlternar(
  el: Pick<HTMLInputElement, "focus" | "setSelectionRange">,
  pendente: { inicio: number | null; fim: number | null; manterFoco: boolean },
): void {
  if (pendente.manterFoco) {
    el.focus({ preventScroll: true });
  }
  if (pendente.inicio !== null && pendente.fim !== null) {
    try {
      el.setSelectionRange(pendente.inicio, pendente.fim);
    } catch {
      // Alguns navegadores antigos podem recusar setSelectionRange em transição; ignorar sem perder o valor.
    }
  }
}

function IconeOlho({ visivel }: { visivel: boolean }) {
  if (visivel) {
    return (
      <svg
        width="20"
        height="20"
        viewBox="0 0 24 24"
        fill="none"
        stroke="currentColor"
        strokeWidth="2"
        strokeLinecap="round"
        strokeLinejoin="round"
        aria-hidden="true"
        focusable="false"
      >
        <path d="M17.94 17.94A10.07 10.07 0 0 1 12 20c-7 0-11-8-11-8a18.45 18.45 0 0 1 5.06-5.94" />
        <path d="M9.9 4.24A9.12 9.12 0 0 1 12 4c7 0 11 8 11 8a18.5 18.5 0 0 1-2.16 3.19" />
        <path d="M14.12 14.12a3 3 0 1 1-4.24-4.24" />
        <line x1="1" y1="1" x2="23" y2="23" />
      </svg>
    );
  }
  return (
    <svg
      width="20"
      height="20"
      viewBox="0 0 24 24"
      fill="none"
      stroke="currentColor"
      strokeWidth="2"
      strokeLinecap="round"
      strokeLinejoin="round"
      aria-hidden="true"
      focusable="false"
    >
      <path d="M1 12s4-8 11-8 11 8 11 8-4 8-11 8-11-8-11-8z" />
      <circle cx="12" cy="12" r="3" />
    </svg>
  );
}

/**
 * Campo de senha reutilizável com botão mostrar/ocultar (padrão sempre oculto).
 * - Sem JavaScript, o botão não é renderizado (progressive enhancement).
 * - Volta para oculto ao sair da tela, ao ir para segundo plano e ao enviar.
 * - Preserva valor, posição do cursor/seleção, autocomplete e desativa autocorreção/spellcheck.
 * - Não replica a senha em atributos ou nós extras do DOM.
 */
export function CampoDeSenha({
  id,
  name,
  autoComplete,
  required,
  minLength,
  ariaInvalid,
  ariaDescribedBy,
  className = "",
  ocultarAoEnviar = false,
  rotuloMostrar = "Mostrar senha",
  rotuloOcultar = "Ocultar senha",
}: CampoDeSenhaProps) {
  const [hidratado, setHidratado] = useState(false);
  const [visivel, setVisivel] = useState(false);
  const inputRef = useRef<HTMLInputElement | null>(null);
  const selecaoPendenteRef = useRef<{ inicio: number | null; fim: number | null; manterFoco: boolean } | null>(null);

  useEffect(() => {
    setHidratado(true);
  }, []);

  // Volta a oculto quando o formulário entra em envio.
  useEffect(() => {
    if (ocultarAoEnviar) {
      setVisivel((atual) => reduzirVisibilidadeSenha(atual, "ocultar_envio"));
    }
  }, [ocultarAoEnviar]);

  // Volta a oculto ao ir para segundo plano ou sair da página.
  useEffect(() => {
    if (!visivel) return;
    return vincularOcultacaoEmSegundoPlano(document, window, () => {
      setVisivel((atual) => reduzirVisibilidadeSenha(atual, "ocultar_segundo_plano"));
    });
  }, [visivel]);

  // Restaura posição do cursor/seleção após alternar type="password" <-> "text".
  useEffect(() => {
    const pendente = selecaoPendenteRef.current;
    const el = inputRef.current;
    if (!pendente || !el) return;
    selecaoPendenteRef.current = null;
    restaurarSelecaoAposAlternar(el, pendente);
  }, [visivel]);

  function alternarVisibilidade() {
    const el = inputRef.current;
    if (el) {
      selecaoPendenteRef.current = {
        inicio: el.selectionStart,
        fim: el.selectionEnd,
        manterFoco: document.activeElement === el,
      };
    }
    setVisivel((atual) => reduzirVisibilidadeSenha(atual, "alternar"));
  }

  return (
    <div className="relative flex items-center">
      <input
        ref={inputRef}
        id={id}
        name={name}
        type={visivel ? "text" : "password"}
        autoComplete={autoComplete}
        autoCorrect="off"
        autoCapitalize="none"
        spellCheck={false}
        required={required}
        minLength={minLength}
        aria-invalid={ariaInvalid ? true : undefined}
        aria-describedby={ariaDescribedBy}
        className={`${className}${hidratado ? " pr-14" : ""}`}
      />
      {hidratado ? (
        <button
          type="button"
          onMouseDown={(event) => {
            // Evita perder o foco do campo ao clicar no botão de alternância.
            event.preventDefault();
          }}
          onClick={alternarVisibilidade}
          aria-label={visivel ? rotuloOcultar : rotuloMostrar}
          aria-pressed={visivel}
          aria-controls={id}
          className="absolute right-1 inline-flex min-h-11 min-w-11 items-center justify-center rounded-controle text-tinta-suave hover:text-tinta focus-visible:outline-2 focus-visible:outline-offset-2"
        >
          <span className="relative inline-flex h-5 w-5 items-center justify-center">
            <span
              className={`absolute inset-0 inline-flex items-center justify-center transition-opacity duration-[120ms] ease-out motion-reduce:transition-none ${visivel ? "opacity-100" : "opacity-0"}`}
            >
              <IconeOlho visivel />
            </span>
            <span
              className={`absolute inset-0 inline-flex items-center justify-center transition-opacity duration-[120ms] ease-out motion-reduce:transition-none ${visivel ? "opacity-0" : "opacity-100"}`}
            >
              <IconeOlho visivel={false} />
            </span>
          </span>
        </button>
      ) : null}
    </div>
  );
}
