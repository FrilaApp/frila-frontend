import { type ReactNode, useEffect, useRef, useSyncExternalStore } from "react";
import { Link, useLocation } from "react-router";

import { assinarInformacaoAntiga, atualizacaoParada, informacaoAntigaDesde, paginaRecarregando } from "../pwa/se-atualiza";
import { textos } from "../textos/pt-BR";

const hora = new Intl.DateTimeFormat("pt-BR", { timeZone: "America/Sao_Paulo", hour: "2-digit", minute: "2-digit" });

const useRecarregando = () => useSyncExternalStore(assinarInformacaoAntiga, paginaRecarregando, () => false);

/** Com a recarga pedida, o que está na tela não recebe toque nem foco. O aviso fica fora, com a saída. */
export function ConteudoDaTela({ children }: { children: ReactNode }) {
  return (
    <div inert={useRecarregando()} className="contents">
      {children}
    </div>
  );
}

/**
 * Depois de uma leitura automática que não veio inteira, de quando é o que está na tela; e, se a atualização parou, que
 * parou. Sempre com o caminho para recarregar. Vem depois do conteúdo e gruda embaixo: no fim da página ocupa o próprio
 * lugar, sem tampar o último item.
 */
export function AvisoDeInformacaoAntiga() {
  const desde = useSyncExternalStore(assinarInformacaoAntiga, informacaoAntigaDesde, () => undefined);
  const parou = useSyncExternalStore(assinarInformacaoAntiga, atualizacaoParada, () => false);
  const { pathname, search, hash } = useLocation();
  const recarregando = useRecarregando();
  const caixa = useRef<HTMLParagraphElement>(null);
  // O foco estava no que ficou inerte: vai para o aviso, de onde se chega ao link.
  useEffect(() => {
    if (recarregando) caixa.current?.focus();
  }, [recarregando]);
  // A região fica sempre na página, para o leitor de tela anunciar o texto quando ele chega.
  return (
    <div role="status" className="sticky bottom-0 z-10">
      {desde === undefined && !parou ? null : (
        <p ref={caixa} tabIndex={-1} className="border-t border-borda bg-superficie p-3 text-center text-sm font-semibold">
          {desde === undefined ? null : `${textos.pwa.informacaoAntiga} `}
          {typeof desde === "number" ? `${textos.pwa.informacaoDas.replace("{hora}", hora.format(desde))} ` : null}
          {parou ? `${textos.pwa.parouDeAtualizar} ` : null}
          <Link
            to={{ pathname, search, hash }}
            reloadDocument
            // Com fragmento, o link para o mesmo endereço só rolaria a página.
            onClick={(evento) => {
              if (!hash) return;
              evento.preventDefault();
              window.location.reload();
            }}
            className="inline-flex min-h-11 items-center underline underline-offset-4"
          >
            {textos.pwa.recarregar}
          </Link>
        </p>
      )}
    </div>
  );
}
