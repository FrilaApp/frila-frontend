/** As abas do mesmo navegador. Por este canal passam só uma hora e o aviso de saída, sem dado nenhum. */
export const CANAL_DA_SESSAO = "frila-sessao";

/** A sessão acabou neste navegador: a aba que ainda mostre algo dela precisa tirar da tela. */
export function avisarFimDaSessao(): void {
  if (typeof BroadcastChannel === "undefined") return;
  const canal = new BroadcastChannel(CANAL_DA_SESSAO);
  canal.postMessage("saiu");
  canal.close();
}
