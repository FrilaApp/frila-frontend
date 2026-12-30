/**
 * A área restrita, do lado do Worker. Devolve `null` para tudo que deve parecer um endereço que não existe: área
 * desligada, ninguém entrou, caminho que não é dela, ou o servidor não confirmou que a pessoa é da lista (inclusive
 * quando ele não responde: sem confirmação, não se conta que a área existe).
 */
import { env } from "cloudflare:workers";
import type { RouterContextProvider } from "react-router";

import type { AcaoComDuvida, TelaEmDuvida } from "../../area/duvida";
import { textosDaArea } from "../../area/textos";
import { contextoDaSessao } from "../../contexto";
import { ambienteDoSupabase } from "../ambiente";
import { chaveDerivada } from "../chave-derivada";
import { areaDaEquipeLigada } from "../deste-ambiente";
import { type CasoNaTela, casoNaTela } from "./caso";
import { chamarArea, type Entrada, type Fila, type VisaoDoCaso } from "./chamar";
import { agirNoConteudo, type AcaoNaTela, type FeitoNaTela, INTENCOES_NO_CONTEUDO } from "./acoes";
import type { CasoDecidido, CasoEncerradoNaFila, CasoSeparado } from "./aviso-de-passado";
import { filaNaTela, type FilaNaTela } from "./fila";
import { agirNaResposta, type ItemNaTela, itemNaTela, lerItem, type ListaNaTela, listaNaTela, type PassoDaResposta, type RespostaNaFila, saiuDeResponder } from "./responder";
import type { AResponder } from "./tipos-parte-3";
import { foraDaArea, lerCaso, type Porta, recusaDoCaso, semResposta } from "./porta";

export type DadosDaArea = { titulo: string } & (
  | { tela: "codigo"; reenviar: number }
  | { tela: "termo"; versao: string }
  /** `passado`: um caso acaba de voltar para a fila. Só na primeira leitura depois do envio. */
  | { tela: "fila"; fila: FilaNaTela | null; passado?: true; separado?: CasoSeparado; encerrado?: CasoEncerradoNaFila; decidido?: CasoDecidido }
  /** `null`: o servidor não respondeu, e não se sabe como o caso está. */
  | { tela: "caso"; caso: CasoNaTela | null }
  /** A aba Responder. `respondido`: o que um envio confirmado fez, só na primeira leitura depois dele. */
  | { tela: "responder"; lista: ListaNaTela | null; respondido?: RespostaNaFila }
  /** `"saiu"`: o item não está mais em Responder. `null`: o servidor não respondeu. */
  | { tela: "resposta"; item: ItemNaTela | "saiu" | null }
  /** Ação sem confirmação: tela sem nada do caso, que pode ter saído da área. */
  | { tela: TelaEmDuvida }
  /** A releitura caiu no navegador. Só existe lá: o Worker nunca manda. */
  | { tela: "sem_leitura" }
);

export type RetornoDaArea = {
  passo?: "digitar";
  saiu?: true;
  erro?:
    | "nao_saiu"
    | "limite"
    | "codigo_errado"
    | "marque"
    | "mudou"
    | "sem_resposta"
    | "sair_sem_resposta"
    | "ja_assumido"
    | "nao_assumiu"
    | "ja_era_seu"
    | "caso_mudou"
    | "nao_esta_com_voce"
    | "nao_passou"
    | "escolha"
    | "conte"
    | "mostrar_sem_resposta"
    | "precisa_codigo"
    | "termo_pendente"
    | "encerrado"
    | "nao_mostrou"
    | "ja_oculto"
    | "nao_oculto"
    | "vaga_nao_se_oculta"
    | "conteudo_em_denuncia"
    | "previa_mudou"
    | "acao_nao_cabe"
    | "abrir_sem_resposta"
    | "conferir_sem_resposta"
    /** Confirmou sem resposta, e a releitura diz que o caso é da pessoa e o envio não está nele. */
    | "nao_ocultou"
    | "nao_reexibiu"
    | "nao_pediu"
    | "nao_marcou"
    | "saiu_de_responder"
    | "conta_ativa"
    | "automatico_pendente"
    | "sem_medida"
    | "falta_exige_medida"
    | "ja_respondida"
    | "conta_excluida"
    | "fora_do_prazo"
    /** Contestação: quem suspendeu não decide; a conta já está ativa; a conta suspensa foi excluída. */
    | "voce_suspendeu"
    | "conta_ja_ativa"
    | "suspensa_excluida";
  /** O passo de uma ação de dois passos, com o que foi escrito. */
  acao?: AcaoNaTela;
  /** O passo de uma resposta em Responder. */
  passoDaResposta?: PassoDaResposta;
  /** O que a ação confirmada fez. */
  feito?: FeitoNaTela;
  /** Depois da dúvida: o que foi escrito, para abrir a ação de novo sem escrever tudo. */
  rascunho?: AcaoNaTela["campos"];
  /** A pessoa disse que conhece uma das partes e o caso não saiu confirmado: ele não volta para a tela. */
  conheco?: true;
  /** O caso que veio na recusa: resposta do servidor a este envio, para quando a releitura cair. */
  caso?: CasoNaTela;
  /** Só na memória da página: não vai para endereço, título nem armazenamento. */
  quemDenunciou?: { nome: string | null };
};


/** O que tira o caso da tela e abre a fila em documento novo. */
export type SaiuDaTela = { duvida: AcaoComDuvida } | { separado: CasoSeparado } | { encerrado: CasoEncerradoNaFila } | { decidido: CasoDecidido } | { respondido: RespostaNaFila };

/** `equipe`, a fila; `equipe/{número interno}`, um caso; `equipe/responder` e o item dela. Nenhum outro é da área. */
const CAMINHO = /^equipe(\/responder)?(?:\/([0-9a-f]{8}(?:-[0-9a-f]{4}){3}-[0-9a-f]{12}))?$/;

/** Só passa quem o servidor confirma. A chamada conta como atividade, e só acontece por um toque ou uma página aberta. */
async function passarPelaPorta(context: Readonly<RouterContextProvider>, caminho: string): Promise<Porta | null> {
  const sessao = context.get(contextoDaSessao);
  const partes = CAMINHO.exec(caminho);
  if (!areaDaEquipeLigada() || !partes || !sessao) return null;
  const ambiente = ambienteDoSupabase(env);
  if (!ambiente) return null;
  const entrada = await chamarArea<Entrada>(ambiente, sessao.acesso, "entrada");
  return entrada.tipo === "ok" ? { ambiente, acesso: sessao.acesso, usuarioId: sessao.usuarioId ?? "", entrada: entrada.dados, casoId: partes[2] ?? null, responder: Boolean(partes[1]) } : null;
}

export async function carregarArea(context: Readonly<RouterContextProvider>, caminho: string): Promise<DadosDaArea | null> {
  const porta = await passarPelaPorta(context, caminho);
  if (!porta) return null;
  const titulo = textosDaArea.tituloDaAba;
  const { entrada } = porta;
  if (entrada.precisa_codigo) return { titulo, tela: "codigo", reenviar: entrada.reenviar_em_segundos };
  if (!entrada.termo_aceito) return { titulo, tela: "termo", versao: entrada.termo_versao };
  const lido = porta.responder
    ? porta.casoId
      ? await lerItem(porta, porta.casoId)
      : await chamarArea<AResponder>(porta.ambiente, porta.acesso, "responder")
    : porta.casoId
      ? await lerCaso(porta, porta.casoId)
      : await chamarArea<Fila>(porta.ambiente, porta.acesso, "fila");
  if (foraDaArea(lido)) return null;
  // A entrada pode ter vencido entre uma chamada e outra.
  if (lido.tipo === "recusa" && lido.detalhe === "precisa_codigo") return { titulo, tela: "codigo", reenviar: 0 };
  if (lido.tipo === "recusa" && lido.detalhe === "termo_pendente") return { titulo, tela: "termo", versao: entrada.termo_versao };
  if (porta.responder) {
    if (!porta.casoId) return { titulo, tela: "responder", lista: lido.tipo === "ok" ? listaNaTela(lido.dados, new Date()) : null };
    if (lido.tipo === "ok") return { titulo, tela: "resposta", item: itemNaTela(lido.dados, new Date()) };
    return { titulo, tela: "resposta", item: lido.tipo === "recusa" && (saiuDeResponder(lido) || lido.codigo === "acao_nao_cabe") ? "saiu" : null };
  }
  if (!porta.casoId) return { titulo, tela: "fila", fila: lido.tipo === "ok" ? filaNaTela(lido.dados as Fila, new Date()) : null };
  if (lido.tipo === "ok") return { titulo, tela: "caso", caso: casoNaTela(lido.dados as VisaoDoCaso, new Date()) };
  return { titulo, tela: "caso", caso: lido.tipo === "recusa" && lido.status === 404 ? { situacao: "indisponivel" } : null };
}

const MOTIVOS_PARA_PASSAR = ["conheco", "sem_tempo", "outro"];
const MOTIVOS_PARA_VER = ["entender_relato", "saber_se_repete", "outro"];

async function agirNoCaso(porta: Porta, id: string, intencao: string, formulario: FormData): Promise<RetornoDaArea | "passado" | SaiuDaTela | null> {
  const { ambiente, acesso } = porta;
  const versao = String(formulario.get("versao") ?? "");

  if (INTENCOES_NO_CONTEUDO.includes(intencao)) return agirNoConteudo(porta, id, intencao, formulario);
  if (intencao === "assumir") {
    // A chave sai do que será gravado: repetir o mesmo toque não assume duas vezes.
    const chave = await chaveDerivada(porta.usuarioId, id, "assumir", versao);
    // A aba velha ainda mostra "Assumir". O servidor aceitaria de novo sem dizer nada: quem diz que já era da pessoa é a leitura.
    const antes = await lerCaso(porta, id);
    if (antes.tipo === "ok" && antes.dados.situacao === "comigo") return { erro: "ja_era_seu" };
    const feito = await chamarArea<VisaoDoCaso>(ambiente, acesso, "caso/assumir", { id, versao, chave });
    if (feito.tipo === "ok") return {};
    if (feito.tipo === "recusa") {
      const recusa = recusaDoCaso(feito);
      if (!recusa) return null;
      // A suspensão decidida pela própria pessoa já é dita pelo caso.
      if (feito.codigo === "suspensao_decidida_por_voce") return recusa;
      return recusa.erro && recusa.erro !== "nao_esta_com_voce" ? recusa : { ...recusa, erro: "nao_assumiu" };
    }
    // Estar com a pessoa sem a chave deste envio é ter sido outro que o assumiu.
    return semResposta(porta, id, "assumir", chave, (): RetornoDaArea => ({}), (): RetornoDaArea => ({ erro: "ja_era_seu" }));
  }
  if (intencao === "passar") {
    const volta = await passarOCaso(porta, id, versao, formulario);
    // A tela da dúvida não leva nada do caso: vale também para quem conhece.
    if (volta === null || volta === "passado" || "duvida" in volta || formulario.get("por_que") !== "conheco") return volta;
    // Quem conhece não recebe o caso de volta, nem o que viria na recusa.
    return { erro: volta.erro, conheco: true };
  }
  if (intencao === "mostrar_quem_denunciou") {
    const motivo = String(formulario.get("motivo") ?? "");
    if (!MOTIVOS_PARA_VER.includes(motivo)) return { erro: "escolha" };
    const feito = await chamarArea<{ nome?: unknown }>(ambiente, acesso, "caso/mostrar-quem-denunciou", { id, motivo });
    if (feito.tipo === "recusa") {
      const recusa = recusaDoCaso(feito);
      return recusa && (recusa.erro ? recusa : { ...recusa, erro: "nao_mostrou" });
    }
    // Sem o nome nem o nulo de conta excluída, não há o que afirmar.
    const nome = feito.tipo === "ok" ? feito.dados.nome : undefined;
    return typeof nome === "string" || nome === null ? { quemDenunciou: { nome } } : { erro: "mostrar_sem_resposta" };
  }
  // "Continuar aqui": a chamada da porta já contou como atividade.
  return {};
}

async function passarOCaso(porta: Porta, id: string, versao: string, formulario: FormData): Promise<RetornoDaArea | "passado" | Extract<SaiuDaTela, { duvida: unknown }> | null> {
  const { ambiente, acesso } = porta;
  const porQue = String(formulario.get("por_que") ?? "");
  if (!MOTIVOS_PARA_PASSAR.includes(porQue)) return { erro: "escolha" };
  const texto = porQue === "outro" ? String(formulario.get("texto") ?? "").trim().slice(0, 500) : "";
  if (porQue === "outro" && !texto) return { erro: "conte" };
  const chave = await chaveDerivada(porta.usuarioId, id, "passar", versao, porQue, texto);
  const feito = await chamarArea<{ passado?: unknown }>(ambiente, acesso, "caso/passar", { id, versao, chave, por_que: porQue, ...(texto ? { texto } : {}) });
  // Só `passado: true` é feito. Qualquer outro sucesso é dúvida, como a falta de resposta.
  if (feito.tipo === "ok" && feito.dados.passado === true) return "passado";
  if (feito.tipo === "recusa") {
    const recusa = recusaDoCaso(feito);
    if (!recusa) return null;
    return recusa.erro ? recusa : { ...recusa, erro: "nao_passou" };
  }
  return semResposta(porta, id, "passar", chave, () => "passado" as const, (): RetornoDaArea => ({ erro: "nao_passou" }));
}

export async function agirNaArea(context: Readonly<RouterContextProvider>, caminho: string, formulario: FormData): Promise<RetornoDaArea | "passado" | SaiuDaTela | null> {
  const porta = await passarPelaPorta(context, caminho);
  if (!porta) return null;
  const { ambiente, acesso } = porta;
  const intencao = String(formulario.get("intencao") ?? "");

  if (intencao === "pedir_codigo") {
    const pedido = await chamarArea(ambiente, acesso, "codigo");
    if (foraDaArea(pedido)) return null;
    if (pedido.tipo === "ok") return { passo: "digitar" };
    // No 503 do servidor o código já foi desfeito: o e-mail não saiu, e a pessoa pede outro. Só o silêncio é dúvida.
    if (pedido.tipo === "sem_resposta") return { erro: pedido.indisponivel ? "nao_saiu" : "sem_resposta" };
    return { erro: pedido.status === 429 ? "limite" : "nao_saiu" };
  }
  if (intencao === "confirmar_codigo") {
    const codigo = String(formulario.get("codigo") ?? "").replace(/\D/g, "");
    if (codigo.length !== 6) return { passo: "digitar", erro: "codigo_errado" };
    const feito = await chamarArea(ambiente, acesso, "codigo/confirmar", { codigo });
    if (foraDaArea(feito)) return null;
    if (feito.tipo === "ok") return {};
    if (feito.tipo === "sem_resposta") return { passo: "digitar", erro: "sem_resposta" };
    return { passo: "digitar", erro: feito.status === 429 ? "limite" : "codigo_errado" };
  }
  if (intencao === "aceitar_termo") {
    if (formulario.get("li") !== "sim") return { erro: "marque" };
    const feito = await chamarArea(ambiente, acesso, "termo", { termo_versao: String(formulario.get("versao") ?? "") });
    if (foraDaArea(feito)) return null;
    if (feito.tipo === "ok") return {};
    return { erro: feito.tipo === "sem_resposta" ? "sem_resposta" : "mudou" };
  }
  if (intencao === "sair") {
    const feito = await chamarArea(ambiente, acesso, "sair");
    if (foraDaArea(feito)) return null;
    return feito.tipo === "ok" ? { saiu: true } : { erro: "sair_sem_resposta" };
  }
  // Em Responder, a lista não tem envio próprio: o que chega sem item é o "continuar aqui".
  if (porta.responder) return porta.casoId ? agirNaResposta(porta, porta.casoId, intencao, formulario) : {};
  if (porta.casoId) return agirNoCaso(porta, porta.casoId, intencao, formulario);
  // "Continuar aqui": a chamada da porta já contou como atividade.
  return {};
}
