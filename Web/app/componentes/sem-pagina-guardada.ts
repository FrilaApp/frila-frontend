import { useEffect } from "react";

/**
 * "Voltar" do navegador não pode trazer a página de antes da memória dele. O corpo é escondido antes de a página ser
 * guardada: ao voltar, ela reaparece vazia, sem piscar o que tinha, e se recarrega.
 */
export function useSemPaginaGuardada() {
  useEffect(() => {
    const aoSair = (evento: PageTransitionEvent) => {
      if (evento.persisted) document.body.hidden = true;
    };
    const aoMostrar = (evento: PageTransitionEvent) => {
      if (evento.persisted) window.location.reload();
    };
    window.addEventListener("pagehide", aoSair);
    window.addEventListener("pageshow", aoMostrar);
    return () => {
      window.removeEventListener("pagehide", aoSair);
      window.removeEventListener("pageshow", aoMostrar);
    };
  }, []);
}
