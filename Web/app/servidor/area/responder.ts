/**
 * Responder: encerrados em que quem denunciou ainda não teve resposta (contrato 0.2.156). O item não tem relato nem nome,
 * e ninguém o assume. Nada digitado volta para a tela sem o item lido agora e ainda pendente. Um caso separado não
 * aparece aqui: quem garante é o servidor, e a tela só desenha o que ele lista.
 */
import { textosDaArea } from "../../area/textos";
import { chaveDerivada } from "../chave-derivada";

import { chamarArea, type Resposta } from "./chamar";
import { itemUsavel, linhaUsavel, listaUsavel } from "./responder-usavel";
import { hora, motivoNaTela, prazoNaTela, type PrazoNaTela, quando } from "./fila";
import { foraDaArea, type Porta } from "./porta";
import type { RetornoDaArea, SaiuDaTela } from "./rota";
import type { Conclusao, ItemAResponder, LinhaAResponder, PreviaResposta, RegistroFeito, RespostaFeita, SituacaoDeResposta } from "./tipos-parte-3";
import type { Envio } from "./tipos-parte-2";

const t = textosDaArea.responder;

export type LinhaNaTela = { id: string; protocolo: string; motivo: string; prazo: PrazoNaTela; situacao: SituacaoDeResposta; estado: string };
/** `naoAbriram`: veio item sem a forma do contrato. A tela diz que há, sem dizer qual. */
export type ListaNaTela = { atualizadoAs: string; naoAbriram: boolean; linhas: LinhaNaTela[] };
export type ItemNaTela = Omit<LinhaNaTela, "estado"> & {
  encerrado: string;
  versao: string;
  conclusao: Conclusao | null;
  frase: string | null;
  textoTravado: { assunto: string; texto: string } | null;
  pedePerigo: boolean;
  perigoMarcado: boolean;
};

export type CamposDaResposta = { conclusao?: string; frase?: string; perigo_no_relato?: string };
export type ErrosDaResposta = { conclusao?: "falta"; frase?: "falta" | "curta" | "revela_denuncia" | "revela_contato" | "revela_nome" | "revela_relato" | "outra_conclusao" };
/** O passo da resposta: o que foi escrito e, no segundo, o que foi conferido. */
export type PassoDaResposta = {
  campos: CamposDaResposta;
  erros?: ErrosDaResposta;
  previa?: { confirmacao: string; versao: string; envio: Envio; emails: { assunto: string; texto: string }[]; responderAte: string; passou24h: boolean };
};
/** O que a lista diz depois de um envio confirmado. */
export type RespostaNaFila = { tipo: "saindo" | "guardada" | "respondida" | "baixa"; hora: string };

const prazo = (de: Pick<LinhaAResponder, "responder_ate" | "vencido">, agora: Date) =>
  prazoNaTela({ decidir_ate: de.responder_ate, vencido: de.vencido, tipo: "contestacao", prazo_por_lei_horas: null }, agora);
const encerradoPor = (de: LinhaAResponder, agora: Date) => t.encerradoPor.replace("{nome}", de.encerrado_por).replace("{quando}", quando(de.encerrado_em, agora));
const cabecalho = (de: LinhaAResponder, agora: Date) => ({
  id: de.id,
  protocolo: de.protocolo_curto,
  motivo: motivoNaTela({ tipo: "denuncia", motivo: de.motivo }),
  prazo: prazo(de, agora),
  situacao: de.situacao,
});

/** Só o que a tela mostra desce para o navegador. `null`: não deu para ler a lista. */
export function listaNaTela(lista: unknown, agora: Date): ListaNaTela | null {
  if (!listaUsavel(lista)) return null;
  const abrem = lista.itens.filter(linhaUsavel);
  return {
    atualizadoAs: hora.format(new Date(lista.atualizado_em)),
    naoAbriram: abrem.length < lista.itens.length,
    linhas: abrem.map((item) => ({ ...cabecalho(item, agora), estado: item.situacao === "falta" ? encerradoPor(item, agora) : t.estados[item.situacao] })),
  };
}

/** `null`: não deu para abrir, e nada do item chega à tela. */
export function itemNaTela(item: unknown, agora: Date): ItemNaTela | null {
  if (!itemUsavel(item)) return null;
  return {
    ...cabecalho(item, agora),
    encerrado: encerradoPor(item, agora),
    versao: item.versao,
    conclusao: item.conclusao,
    frase: item.frase,
    textoTravado: item.texto_travado ? { assunto: item.texto_travado.assunto, texto: item.texto_travado.texto } : null,
    pedePerigo: (item.motivo === "discriminacao" || item.motivo === "outro") && item.perigo_no_relato !== true,
    perigoMarcado: item.perigo_no_relato === true,
  };
}

export const lerItem = (porta: Porta, id: string) => chamarArea<ItemAResponder>(porta.ambiente, porta.acesso, "responder/caso", { id });

type Recusa = Extract<Resposta<unknown>, { tipo: "recusa" }>;
/** O item não está mais em Responder: já respondido, ou não existe para a pessoa. */
export const saiuDeResponder = (recusa: Recusa) => recusa.status === 404 || recusa.codigo === "ja_respondida";

const RECUSAS = ["caso_mudou", "previa_mudou", "acao_nao_cabe", "sem_medida", "conta_excluida", "conta_ativa", "automatico_pendente"] as const;

/** `null`: rota que não existe. O caso que vier na recusa não é usado: ele pode ter relato, e aqui não entra. */
function recusaDaResposta(recusa: Recusa): RetornoDaArea | null {
  if (foraDaArea(recusa)) return null;
  if (recusa.detalhe === "precisa_codigo" || recusa.detalhe === "termo_pendente") return { erro: recusa.detalhe };
  if (saiuDeResponder(recusa)) return { erro: "saiu_de_responder" };
  const erro = RECUSAS.find((codigo) => codigo === recusa.codigo);
  return erro ? { erro } : {};
}

const NAO_ABRIU: RetornoDaArea = { erro: "abrir_sem_resposta" };

/** O que foi digitado só sai do Worker dentro de `volta`, com o item ainda pendente: `semLeitura` nunca o leva. */
async function comPendente(porta: Porta, id: string, semLeitura: RetornoDaArea, volta: RetornoDaArea): Promise<RetornoDaArea | null> {
  const agora = await lerItem(porta, id);
  if (agora.tipo === "sem_resposta") return semLeitura;
  if (agora.tipo === "recusa") return recusaDaResposta(agora);
  return itemUsavel(agora.dados) ? volta : NAO_ABRIU;
}

function errosDaRecusa(recusa: Recusa): ErrosDaResposta | null {
  if (recusa.status !== 422) return null;
  if (recusa.codigo === "justificativa_insuficiente") return { frase: "curta" };
  if (recusa.codigo === "motivo_revela") return { frase: `revela_${recusa.detalhe ?? "denuncia"}` as NonNullable<ErrosDaResposta["frase"]> };
  if (recusa.codigo !== "campo_obrigatorio" && recusa.codigo !== "campo_invalido") return null;
  return recusa.detalhe === "conclusao" || recusa.detalhe === "frase" ? { [recusa.detalhe]: "falta" } : null;
}

const escrever = (porta: Porta, id: string, passo: PassoDaResposta, mais: RetornoDaArea = {}) => comPendente(porta, id, NAO_ABRIU, { ...mais, passoDaResposta: passo });

/** A recusa de um passo: campo errado volta ao texto; o resto, com a frase do código, sem perder o que foi escrito. */
async function recusada(porta: Porta, id: string, campos: CamposDaResposta, recusa: Recusa): Promise<RetornoDaArea | null> {
  const erros = errosDaRecusa(recusa);
  if (erros) return escrever(porta, id, { campos, erros });
  const volta = recusaDaResposta(recusa);
  // O que já diz que o item saiu, ou que falta entrar, não leva o que foi escrito.
  if (!volta || volta.erro === "saiu_de_responder" || volta.erro === "precisa_codigo" || volta.erro === "termo_pendente") return volta;
  return escrever(porta, id, { campos }, volta);
}

const CONCLUSOES: Conclusao[] = ["descumpriu", "nao_descumpriu", "nao_confirmado"];
const lido = (formulario: FormData, nome: string) => String(formulario.get(nome) ?? "").trim();
const linhas = (texto = "") => texto.replace(/\r\n?/g, "\n");

/**
 * As ações de um item. O item não diz o que cada pessoa fez nele, então não há chave para conferir: confirmar sem
 * resposta é sempre dúvida, em tela neutra (a regra de `semResposta`, sem os dois jeitos de sair dela).
 */
export async function agirNaResposta(porta: Porta, id: string, intencao: string, formulario: FormData): Promise<RetornoDaArea | SaiuDaTela | null> {
  const versao = lido(formulario, "versao");
  const campos: CamposDaResposta = Object.fromEntries((["conclusao", "frase", "perigo_no_relato"] as const).map((campo) => [campo, lido(formulario, campo)]).filter(([, valor]) => valor));
  const { conclusao, frase, perigo_no_relato } = campos;
  const respondido = (tipo: RespostaNaFila["tipo"], em: string | null) => ({ respondido: { tipo, hora: hora.format(em ? new Date(em) : new Date()) } });

  if (intencao === "escrever_resposta") return escrever(porta, id, { campos });
  if (intencao === "dar_baixa") {
    const chave = await chaveDerivada(porta.usuarioId, id, "baixa", versao);
    const resposta = await chamarArea<RegistroFeito>(porta.ambiente, porta.acesso, "responder/baixa", { id, versao, chave });
    if (resposta.tipo === "ok") return respondido("baixa", resposta.dados.feito_em);
    return resposta.tipo === "recusa" ? recusaDaResposta(resposta) : { duvida: "registro" };
  }
  if (intencao === "ja_respondi") {
    const chave = await chaveDerivada(porta.usuarioId, id, "ja_respondi", versao, conclusao ?? "");
    const resposta = await chamarArea<RegistroFeito>(porta.ambiente, porta.acesso, "responder/ja-respondi", { id, versao, chave, ...(conclusao ? { conclusao } : {}) });
    if (resposta.tipo === "ok") return respondido("respondida", resposta.dados.feito_em);
    return resposta.tipo === "recusa" ? recusada(porta, id, campos, resposta) : { duvida: "registro" };
  }
  if (intencao !== "conferir_resposta" && intencao !== "enviar_resposta") return {};

  const erros: ErrosDaResposta = { ...(CONCLUSOES.includes(conclusao as Conclusao) ? {} : { conclusao: "falta" }), ...(frase ? {} : { frase: "falta" }) };
  if (erros.conclusao || erros.frase) return escrever(porta, id, { campos, erros });
  const pedido = { id, versao, conclusao, frase, ...(perigo_no_relato ? { perigo_no_relato: true } : {}) };

  if (intencao === "enviar_resposta") {
    const confirmacao = lido(formulario, "confirmacao");
    const chave = await chaveDerivada(porta.usuarioId, id, "responder", JSON.stringify(pedido), confirmacao);
    const resposta = await chamarArea<RespostaFeita>(porta.ambiente, porta.acesso, "responder/enviar", { ...pedido, chave, confirmacao });
    if (resposta.tipo === "ok") return respondido(resposta.dados.respondido_em ? "saindo" : "guardada", resposta.dados.respondido_em);
    return resposta.tipo === "recusa" ? recusada(porta, id, campos, resposta) : { duvida: "resposta" };
  }

  // Sem JavaScript o motivo não se apaga quando a conclusão muda: quem compara é o Worker, e pede de novo.
  const antes = lido(formulario, "conclusao_antes");
  if (antes && antes !== conclusao && linhas(lido(formulario, "frase_antes")) === linhas(frase)) {
    return escrever(porta, id, { campos: { ...campos, frase: undefined }, erros: { frase: "outra_conclusao" } });
  }
  const previa = await chamarArea<PreviaResposta>(porta.ambiente, porta.acesso, "responder/conferir", pedido);
  if (previa.tipo === "recusa") return recusada(porta, id, campos, previa);
  if (previa.tipo === "sem_resposta") return escrever(porta, id, { campos }, { erro: "conferir_sem_resposta" });
  const { confirmacao, envio, emails, responder_ate, analise_passou_das_24h } = previa.dados;
  return escrever(porta, id, {
    campos,
    previa: {
      confirmacao,
      versao,
      envio,
      emails: emails.map(({ assunto, texto }) => ({ assunto, texto })),
      responderAte: prazo({ responder_ate, vencido: false }, new Date()).texto,
      passou24h: analise_passou_das_24h === true,
    },
  });
}
