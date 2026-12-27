/** O que a rota da área e as ações sobre um caso dividem: quem pede, ler o caso e entender a recusa. */
import type { AcaoComDuvida } from "../../area/duvida";
import type { AmbienteDoSupabase } from "../ambiente";
import { casoNaTela } from "./caso";
import { type CasoAberto, chamarArea, type Entrada, type Resposta, type VisaoDoCaso } from "./chamar";
import type { RetornoDaArea } from "./rota";

export type Porta = { ambiente: AmbienteDoSupabase; acesso: string; usuarioId: string; entrada: Entrada; casoId: string | null; responder: boolean };

export const foraDaArea = (resposta: Resposta<unknown>) => resposta.tipo === "recusa" && resposta.status === 404 && resposta.codigo === "NOT_FOUND";

export const lerCaso = (porta: Porta, id: string) => chamarArea<VisaoDoCaso>(porta.ambiente, porta.acesso, "caso", { id });

/** Recusas que têm frase própria na tela, com o mesmo nome do código. */
const RECUSAS_COM_FRASE = ["caso_mudou", "ja_oculto", "nao_oculto", "vaga_nao_se_oculta", "conteudo_em_denuncia", "previa_mudou", "acao_nao_cabe", "sem_medida", "falta_exige_medida", "ja_respondida", "conta_excluida"] as const;

/**
 * O que os envios de um caso têm em comum depois da recusa. `null`: rota que não existe. A recusa que tira o caso da
 * pessoa vem com erro próprio, porque a releitura que confirmaria isso pode cair.
 */
export function recusaDoCaso(resposta: Extract<Resposta<unknown>, { tipo: "recusa" }>): RetornoDaArea | null {
  if (foraDaArea(resposta)) return null;
  const volta = erroDaRecusa(resposta);
  return resposta.caso ? { ...volta, caso: casoNaTela(resposta.caso, new Date()) } : volta;
}

function erroDaRecusa(resposta: Extract<Resposta<unknown>, { tipo: "recusa" }>): RetornoDaArea {
  if (resposta.detalhe === "precisa_codigo" || resposta.detalhe === "termo_pendente") return { erro: resposta.detalhe };
  if (resposta.codigo === "caso_encerrado") return { erro: "encerrado" };
  if (resposta.status === 404 || resposta.codigo === "caso_nao_esta_com_voce") return { erro: "nao_esta_com_voce" };
  if (resposta.codigo === "caso_ja_assumido") return { erro: "ja_assumido" };
  if (resposta.codigo === "acao_nao_cabe" && resposta.detalhe === "prazo") return { erro: "fora_do_prazo" };
  const erro = RECUSAS_COM_FRASE.find((codigo) => codigo === resposta.codigo);
  return erro ? { erro } : {};
}

/**
 * Sem volta: o prazo do envio é curto, e o servidor pode gravar depois da releitura. "Não foi feito" seria uma certeza
 * que a tela não tem. Nas outras, repetir por engano só leva a uma recusa que não faz mal.
 */
const SEM_VOLTA: Record<AcaoComDuvida, boolean> = { assumir: false, passar: false, ocultar: false, reexibir: false, separar: true, encerrar: true, informacao: false, marcacao: false, resposta: true, registro: true, reativar: true, manter: true };

/**
 * A regra da dúvida, num lugar só, para toda ação que grava. Depois de um confirmar sem resposta há dois jeitos de sair
 * dela: a chave deste envio está no caso (feito), ou, na ação que tem volta, o caso ainda é da pessoa e a chave não está
 * (não foi feito). Qualquer outra coisa é dúvida, em tela neutra, sem rascunho nem dado do caso: perdeu o caso, encerrado
 * por outra pessoa, voltou à fila, código, termo, caso que não abre mais e leitura que falha.
 */
export async function semResposta<Feito = never, NaoFeito = never>(
  porta: Porta,
  id: string,
  acao: AcaoComDuvida,
  chave: string,
  /** O separado não abre mais: não há caso em que a chave apareça. */
  feito?: (item: CasoAberto["feito_por_mim"][number]) => Feito,
  naoFeito?: () => NaoFeito,
): Promise<Feito | NaoFeito | { duvida: AcaoComDuvida }> {
  const agora = await lerCaso(porta, id);
  const caso = agora.tipo === "ok" ? agora.dados : null;
  const feitoPorMim = caso?.situacao === "comigo" || (caso?.situacao === "encerrado" && caso.encerrado_por_mim) ? caso.feito_por_mim : undefined;
  const item = feitoPorMim?.find((feito) => feito.chave === chave);
  if (item && feito) return feito(item);
  return caso?.situacao === "comigo" && !SEM_VOLTA[acao] && naoFeito ? naoFeito() : { duvida: acao };
}
