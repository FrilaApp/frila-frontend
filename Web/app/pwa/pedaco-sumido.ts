/**
 * Depois de uma publicação, a aba aberta ainda pede os pedaços antigos. O React Router então recarrega a tela em que a
 * pessoa está, e o toque parece não ter feito nada. Aqui o destino é lembrado enquanto a tela troca e, depois da
 * recarga, a aba vai até ele, uma vez. A ida é por dentro do app: se o pedaço falhar de novo, o que recarrega é a tela
 * de origem, e não o destino, sem laço. Guarda só caminho e consulta, nunca o que vem depois do `#`, e nada da área
 * restrita.
 */
import { useEffect } from "react";
import { useLocation, useMatches, useNavigate, useNavigation } from "react-router";

const DESTINO = "frila-destino";
const IDA = "frila-destino-ido";
const PRAZO_MS = 30_000;

type Guardado = { de?: string; para?: string; quando?: number };

function ler(bruto: string | null): Guardado {
  try {
    return (JSON.parse(bruto ?? "null") as Guardado | null) ?? {};
  } catch {
    return {};
  }
}

/** O caminho dentro do app: o roteador entrega a navegação com a base (`/app`), e `navigate` a põe de novo. */
export const semBase = (caminho: string) => caminho.replace(/^\/app(?=\/|\?|$)/, "") || "/";

/** Para onde ir depois de carregar em `aqui`; `null` se não foi uma recarga no meio de uma troca de tela recente. */
export function destinoDaRecarga(guardado: string | null, ida: string | null, aqui: string, tipo: string | undefined, agora: number): string | null {
  const { de, para, quando = 0 } = ler(guardado);
  if (tipo !== "reload" || !para || de !== aqui || para === aqui || agora - quando > PRAZO_MS) return null;
  const antes = ler(ida);
  return antes.para === para && agora - (antes.quando ?? 0) < PRAZO_MS ? null : para;
}

/** Sem armazenamento (modo privado, bloqueio), fica o comportamento de antes. */
function guardar<Valor>(mexer: (caixa: Storage) => Valor): Valor | undefined {
  try {
    return mexer(window.sessionStorage);
  } catch {
    return undefined;
  }
}

export function useDestinoDepoisDaRecarga() {
  const navegacao = useNavigation();
  const navegar = useNavigate();
  const local = useLocation();
  const restrita = useMatches().some((rota) => rota.id === "rotas/outras");
  const aqui = local.pathname + local.search;

  // Uma vez, ao abrir: antes do efeito abaixo, que limpa o que estava guardado.
  useEffect(() => {
    const tipo = (performance.getEntriesByType("navigation")[0] as PerformanceNavigationTiming | undefined)?.type;
    const para = guardar((caixa) => {
      const destino = destinoDaRecarga(caixa.getItem(DESTINO), caixa.getItem(IDA), aqui, tipo, Date.now());
      caixa.removeItem(DESTINO);
      if (destino) caixa.setItem(IDA, JSON.stringify({ para: destino, quando: Date.now() }));
      return destino;
    });
    if (para) void navegar(para);
    // Só na carga da página.
  }, []);

  useEffect(() => {
    if (restrita) return;
    const destino = navegacao.location;
    guardar((caixa) => {
      if (destino) caixa.setItem(DESTINO, JSON.stringify({ de: aqui, para: semBase(destino.pathname) + destino.search, quando: Date.now() }));
      else caixa.removeItem(DESTINO);
    });
  }, [navegacao.location, aqui, restrita]);
}
