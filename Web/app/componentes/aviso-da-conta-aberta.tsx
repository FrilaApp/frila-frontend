import { useEffect, useRef, useState } from "react";
import { Link, useLocation } from "react-router";

import { TELA_DA_CONTA } from "../conta-da-tela";
import { contaDaTela as t } from "../textos/conta-da-tela";

/** O documento veio pelo voltar ou pelo avançar, ou o navegador o reabriu depois de descartar a aba. */
function veioDoHistorico(): boolean {
  const [navegacao] = performance.getEntriesByType("navigation") as PerformanceNavigationTiming[];
  return navegacao?.type === "back_forward" || (document as Document & { wasDiscarded?: boolean }).wasDiscarded === true;
}

/**
 * Página que volta do histórico é carregada de novo, com a conta que estiver aberta agora, e nada diz qual era antes:
 * pede para conferir. Some na primeira troca de tela; o voltar de dentro do app não carrega documento e não a mostra.
 */
export function AvisoDaContaAberta({ temConta }: { temConta: boolean }) {
  const { pathname } = useLocation();
  const primeira = useRef(pathname);
  const [mostrar, mudar] = useState(false);
  useEffect(() => {
    if (veioDoHistorico()) mudar(true);
  }, []);
  useEffect(() => {
    if (pathname !== primeira.current) mudar(false);
  }, [pathname]);
  if (!temConta) return null;
  // A região existe antes do texto, para o leitor de tela anunciar quando ele chegar. Não mexe no foco.
  return (
    <div role="status">
      {mostrar && pathname !== TELA_DA_CONTA ? (
        <p className="border-b border-borda bg-superficie px-4 py-2 text-center font-semibold">
          {t.confira}{" "}
          <Link to={TELA_DA_CONTA} className="inline-flex min-h-11 items-center underline underline-offset-4">
            {t.verConta}
          </Link>
        </p>
      ) : null}
    </div>
  );
}
