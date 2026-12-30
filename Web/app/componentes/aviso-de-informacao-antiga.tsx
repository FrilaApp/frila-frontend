import { useSyncExternalStore } from "react";
import { Link, useLocation } from "react-router";

import { assinarInformacaoAntiga, atualizacaoParada, informacaoAntigaDesde } from "../pwa/se-atualiza";
import { textos } from "../textos/pt-BR";

const hora = new Intl.DateTimeFormat("pt-BR", { timeZone: "America/Sao_Paulo", hour: "2-digit", minute: "2-digit" });

/**
 * Depois de uma leitura automática que não veio inteira, de quando é o que está na tela; e, se a atualização parou, que
 * parou. Sempre com o caminho para recarregar. Embaixo, sem empurrar nada.
 */
export function AvisoDeInformacaoAntiga() {
  const desde = useSyncExternalStore(assinarInformacaoAntiga, informacaoAntigaDesde, () => undefined);
  const parou = useSyncExternalStore(assinarInformacaoAntiga, atualizacaoParada, () => false);
  const { pathname, search } = useLocation();
  // A região fica sempre na página, para o leitor de tela anunciar o texto quando ele chega.
  return (
    <div role="status">
      {desde === undefined && !parou ? null : (
        <p className="fixed inset-x-0 bottom-0 z-10 border-t border-borda bg-superficie p-3 text-center text-sm font-semibold">
          {desde === undefined ? null : `${textos.pwa.informacaoAntiga} `}
          {typeof desde === "number" ? `${textos.pwa.informacaoDas.replace("{hora}", hora.format(desde))} ` : null}
          {parou ? `${textos.pwa.parouDeAtualizar} ` : null}
          <Link to={{ pathname, search }} reloadDocument className="inline-flex min-h-11 items-center underline underline-offset-4">
            {textos.pwa.recarregar}
          </Link>
        </p>
      )}
    </div>
  );
}
