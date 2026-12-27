/** O que a rota da área e as ações sobre um caso dividem: quem pede, ler o caso e entender a recusa. */
import type { AmbienteDoSupabase } from "../ambiente";
import { casoNaTela } from "./caso";
import { chamarArea, type Entrada, type Resposta, type VisaoDoCaso } from "./chamar";
import type { RetornoDaArea } from "./rota";

export type Porta = { ambiente: AmbienteDoSupabase; acesso: string; usuarioId: string; entrada: Entrada; casoId: string | null };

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

/** A releitura pede o código ou o termo. Depois de um envio sem resposta, isso não o desmente: a dúvida vem antes. */
export const pedeEntrada = (resposta: Resposta<unknown>) => resposta.tipo === "recusa" && (resposta.detalhe === "precisa_codigo" || resposta.detalhe === "termo_pendente");

/** A chave deste envio está no que a pessoa já fez: foi ele que o servidor gravou. */
export const feitoPorEsteEnvio = (caso: VisaoDoCaso, chave: string) => caso.situacao === "comigo" && caso.feito_por_mim.some((item) => item.chave === chave);
