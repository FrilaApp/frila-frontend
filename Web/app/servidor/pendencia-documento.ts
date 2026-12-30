import { TELA_DA_CONTA } from "../conta-da-tela";
import type { Api } from "./api";
import { lerMinhaConta } from "./conta";
import { listarMeusTurnos, type Turno } from "./profissional/turnos";

/** Mesmos estados da tela de turno; janelas explícitas do contrato (60min antes/até fim; checkout até fim+60min). */
export function turnoAdiaDocumento(turno: Turno, agora = Date.now()): boolean {
  if (turno.estado === "cancelada" || turno.checkout_em !== null) return false;
  const inicio = Date.parse(turno.vaga.inicio_em);
  const fim = Date.parse(turno.vaga.fim_em);
  if (!Number.isFinite(inicio) || !Number.isFinite(fim)) return false;
  if (turno.checkin_em !== null) return agora <= fim + 60 * 60_000;
  return turno.estado === "confirmada" && agora >= inicio - 60 * 60_000 && agora <= fim;
}

const SAIDAS = new Set(["/conta/suspensa", "/conta/documento", "/conta", "/conta/meus-dados", "/conta/apple-exclusao", "/sair", "/definir-senha", "/aceitar-termos", "/saude", "/sem-conexao", "/avisos/registro", TELA_DA_CONTA]);

/** Só é chamado com flag ligada e sessão validada. Nenhum documento bruto entra em URL/cookie/contexto. */
export async function destinoDocumentoPendente(api: Api | null, caminho: string): Promise<string | null> {
  const rota = caminho.replace(/^\/app/, "").replace(/\.data$/, "") || "/";
  if (SAIDAS.has(rota)) return null;
  const conta = await lerMinhaConta(api);
  if (conta.estado !== "ok" || conta.faltaDocumento !== true) return null;
  if (conta.perfil === "profissional") {
    const leitura = await listarMeusTurnos(api);
    // Sem leitura, não presumir que nenhum turno precisa de presença; liberar só o caminho de presença/turnos.
    if (leitura.estado !== "ok") return /^\/turnos(?:\/[^/]+)?$/.test(rota) ? null : "/turnos";
    const ativos = leitura.turnos.filter((turno) => turnoAdiaDocumento(turno));
    if (ativos.length > 0) {
      if (rota === "/turnos" || ativos.some((turno) => rota === `/turnos/${turno.id}` || rota === `/suporte/${turno.id}`)) return null;
      return "/turnos";
    }
  }
  return "/conta/documento";
}
