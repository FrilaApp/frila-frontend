/**
 * A tela que o toque num aviso do navegador abre, por tipo e papel, como o `RoteadorDePush` do iPhone. O aviso não diz para
 * quem é (RN15): o papel sai da sessão, e o turno, a vaga ou a chamada só abre se for desta conta. Aviso de outra conta, ou
 * que nos apps não abre tela para este papel, cai no início.
 */
import type { components } from "../contrato/tipos.gerado";
import type { Api } from "./api";
import { lerMinhaConta } from "./conta";
import { type CasaDaConta, lerMinhasCasas } from "./contratante/casa";
import { lerPainel } from "./contratante/painel";
import { listarTurnosDaCasa } from "./contratante/turno/turnos";
import { lerChamada } from "./profissional/chamadas";
import { listarMeusTurnos } from "./profissional/turnos";
import { lerVaga } from "./profissional/vagas";

type Tipo = components["schemas"]["TipoNotificacao"];

/** `turnos`: quem tinha o lugar acha o turno cancelado em Meus turnos; quem era só candidato, na vaga. */
const DO_PROFISSIONAL: Partial<Record<Tipo, "vaga" | "vagas" | "turno" | "turnos_ou_vaga" | "chamada">> = {
  vaga: "vaga",
  candidatura_recusada: "vaga",
  selecao_encerrada: "vaga",
  vagas_agrupadas: "vagas",
  confirmacao: "turno",
  lembrete_24h: "turno",
  lembrete_3h: "turno",
  inicio_sem_checkin: "turno",
  fim_sem_checkout: "turno",
  turno_nao_verificado: "turno",
  // É na página do turno que a web avalia.
  avaliacao_disponivel: "turno",
  // O cancelamento nunca traz o turno.
  cancelamento: "turnos_ou_vaga",
  chamada_recebida: "chamada",
  chamada_lembrete: "chamada",
  chamada_cancelada: "chamada",
  chamada_expirada: "chamada",
  chamada_encerrada: "chamada",
};

const DA_CASA: Partial<Record<Tipo, "turno" | "vaga" | "turno_ou_vaga">> = {
  confirmacao: "turno",
  lembrete_24h: "turno",
  lembrete_3h: "turno",
  checkin: "turno",
  checkin_manual_pendente: "turno",
  atraso_15min: "turno",
  fim_sem_checkout: "turno",
  avaliacao_disponivel: "turno",
  turno_nao_verificado: "turno",
  vaga_sem_elegiveis: "vaga",
  vaga_vazia: "vaga",
  cancelamento: "vaga",
  selecao_encerrada: "vaga",
  selecao_lembrete: "vaga",
  lembrete_30min_fim_turno: "vaga",
  lembrete_fim_turno: "vaga",
  chamada_aceita: "turno_ou_vaga",
  chamada_recusada: "vaga",
  chamada_expirada: "vaga",
};

const INICIO = "/";
const UUID = /^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$/i;

type Aviso = { tipo: string; vaga: string | null; turno: string | null; posicao: string | null; chamada: string | null };

/** O que o `sw.js` repassa no endereço. Id fora do formato é como id ausente. */
export function lerAviso(busca: URLSearchParams): Aviso {
  const id = (chave: string) => {
    const valor = busca.get(chave);
    return valor !== null && UUID.test(valor) ? valor : null;
  };
  return { tipo: busca.get("tipo") ?? "", vaga: id("vaga_id"), turno: id("turno_id"), posicao: id("posicao_id"), chamada: id("chamada_id") };
}

export async function destinoDoAviso(api: Api | null, aviso: Aviso): Promise<string> {
  // A situação da conta decide a tela, para os dois papéis.
  if (aviso.tipo === "suspensao" || aviso.tipo === "reativacao") return "/conta/suspensa";
  const conta = await lerMinhaConta(api);
  if (conta.estado !== "ok") return INICIO;
  return (await (conta.perfil === "contratante" ? telaDaCasa(api, aviso) : telaDoProfissional(api, aviso))) ?? INICIO;
}

/** Se a leitura falha, vai à tela mesmo assim: ela explica, e só mostra o que é da sessão. */
async function telaDoProfissional(api: Api | null, { tipo, vaga, turno, posicao, chamada }: Aviso): Promise<string | null> {
  const alvo = DO_PROFISSIONAL[tipo as Tipo];
  if (alvo === "vagas") return "/vagas";
  if (alvo === "turnos_ou_vaga" && posicao) return "/turnos";
  if ((alvo === "vaga" || alvo === "turnos_ou_vaga") && vaga) return (await lerVaga(api, vaga)).estado === "nao_encontrada" ? null : `/vagas/${vaga}`;
  if (alvo === "chamada" && chamada) return (await lerChamada(api, chamada)).estado === "nao_encontrada" ? null : `/chamadas/${chamada}`;
  if (alvo === "turno" && turno) {
    const leitura = await listarMeusTurnos(api);
    return leitura.estado === "ok" && !leitura.turnos.some(({ id }) => id === turno) ? null : `/turnos/${turno}`;
  }
  return null;
}

async function telaDaCasa(api: Api | null, { tipo, vaga, turno }: Aviso): Promise<string | null> {
  const alvo = DA_CASA[tipo as Tipo];
  const abreTurno = turno !== null && (alvo === "turno" || alvo === "turno_ou_vaga");
  const abreVaga = vaga !== null && (alvo === "vaga" || alvo === "turno_ou_vaga");
  if (!abreTurno && !abreVaga) return null;
  const casas = await lerMinhasCasas(api);
  if (casas.estado !== "ok") return null;
  if (abreTurno) {
    const casa = await casaQueTem(casas.casas, async ({ id }) => {
      const leitura = await listarTurnosDaCasa(api, id);
      return leitura.estado === "ok" ? leitura.turnos.some((item) => item.id === turno) : null;
    });
    return casa && `/casa/turnos/${turno}?casa=${casa.id}`;
  }
  const agora = new Date();
  const casa = await casaQueTem(casas.casas, async ({ id }) => {
    const leitura = await lerPainel(api, id, agora);
    return leitura.estado === "ok" ? leitura.painel.vagas.some((item) => item.vaga.id === vaga) : null;
  });
  const telaDaVaga = casa && `/painel/vagas/${vaga}?casa=${casa.id}`;
  if (casa?.certa) return telaDaVaga;
  // Uma casa que só não respondeu perde para a que com certeza tem os turnos da vaga.
  const antiga = await telaDaVagaAntiga(api, casas.casas, vaga);
  return antiga?.certa ? antiga.tela : (telaDaVaga ?? antiga?.tela ?? null);
}

/**
 * A vaga sai do painel 12 horas depois do fim, e a casa tem 24 para confirmar uma chegada. Os turnos dela continuam: se só
 * falta confirmar um, abre esse, onde está o botão; senão, a lista. Ninguém trabalhou nela, ou é de outra conta: `null`.
 */
async function telaDaVagaAntiga(api: Api | null, casas: CasaDaConta[], vaga: string | null): Promise<{ tela: string; certa: boolean } | null> {
  const respostas = await Promise.all(
    casas.map(async ({ id }) => {
      const leitura = await listarTurnosDaCasa(api, id);
      return { id, turnos: leitura.estado === "ok" ? leitura.turnos.filter((item) => item.vaga.id === vaga) : null };
    }),
  );
  const dona = respostas.find(({ turnos }) => turnos !== null && turnos.length > 0) ?? respostas.find(({ turnos }) => turnos === null);
  if (!dona) return null;
  // A mesma regra do botão "Confirmar presença" do turno. Ter registrado a saída não muda nada.
  const [unico, outro] = (dona.turnos ?? []).filter(({ estado, checkin_em, verificacao }) => estado !== "cancelada" && checkin_em !== null && verificacao === "pendente");
  return { tela: unico && !outro ? `/casa/turnos/${unico.id}?casa=${dona.id}` : `/casa/turnos?casa=${dona.id}`, certa: dona.turnos !== null };
}

/** A conta pode cuidar de várias casas, e o aviso não diz qual. Nenhuma tem: a primeira que não respondeu (`null`), sem certeza. */
async function casaQueTem(casas: CasaDaConta[], tem: (casa: CasaDaConta) => Promise<boolean | null>): Promise<{ id: string; certa: boolean } | null> {
  const respostas = await Promise.all(casas.map(async (casa) => ({ id: casa.id, tem: await tem(casa) })));
  const casa = respostas.find(({ tem }) => tem) ?? respostas.find(({ tem }) => tem === null);
  return casa ? { id: casa.id, certa: casa.tem === true } : null;
}
