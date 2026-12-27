/**
 * As ações sobre o caso (contratos 0.2.155 a 0.2.157), em dois passos: conferir, que não grava nada, e
 * confirmar. Cada passo é a resposta de um envio; o que foi escrito volta junto, e nada vai no endereço. Sem resposta na
 * confirmação, a chave do envio é procurada no caso; nada é repetido sozinho.
 */
import { textosDaArea } from "../../area/textos";
import { chaveDerivada } from "../chave-derivada";

import { casoNaTela } from "./caso";
import { previaDeDecisaoUsavel } from "./caso-usavel";
import { type CasoAberto, chamarArea, type Resposta, type VisaoDoCaso } from "./chamar";
import { hora, prazoNaTela, quando } from "./fila";
import { lerCaso, type Porta, recusaDoCaso, semResposta } from "./porta";
import type { RetornoDaArea, SaiuDaTela } from "./rota";
import type { Conclusao, EncerramentoFeito, Falta, InformacaoPedida, PedidoMarcado, PreviaEncerrar, PreviaInformacao } from "./tipos-parte-3";
import type { DecisaoFeita, PreviaDeDecisao } from "./tipos-parte-4";
import type { AcaoNoConteudo, EmailDaAcao, Envio, OQueOculta, PreviaOcultar, PreviaReexibir, PreviaSeparar, Separado, SituacaoDoEmail, VagaDoCaso, VagaNaPrevia } from "./tipos-parte-2";

export type NomeDaAcao = "ocultar" | "reexibir" | "separar" | "encerrar" | "informacao" | "reativar" | "manter";
export type CampoDaAcao = "vaga" | "o_que" | "regra" | "frase" | "por_que" | "o_que_viu" | "palavra" | "falta" | "conclusao" | "perigo_no_relato" | "o_que_falta";
export type Campos = Partial<Record<CampoDaAcao, string>>;
export type ErroDoCampoDaAcao = "falta" | "curta" | "revela_denuncia" | "revela_contato" | "revela_nome" | "revela_relato" | "reexibir_antes" | "outra_conclusao";

export type PreviaNaTela = {
  confirmacao: string;
  /** A versão com que foi conferida: é a que a confirmação manda. */
  versao: string;
  envio: Envio;
  emails: { assunto: string; texto: string }[];
  /** Ocultar e reexibir. */
  vaga?: { funcao: string; quando: string; confirmados: number; pendentes: number };
  /** Reexibir: a vaga volta a ser oferecida; o primeiro e-mail não sai mais. */
  oferece?: boolean;
  cancelaPrimeiro?: boolean;
  /** Separar: a denúncia diz o conteúdo, e ele sai do ar. */
  saiDoAr?: boolean;
  /** Pedir informação: o prazo de análise, que a marca de perigo encurta. */
  decidirAte?: string;
  /** Encerrar: o que vai acontecer e os avisos para a equipe. */
  encerrar?: { falta: Falta | null; responderAte: string; passou24h: boolean; sugereInformacao: boolean; vagaOculta: boolean; textoOculto: boolean; contaSuspensa: boolean };
  /** Reativar: o que a suspensão cancelou não volta; o aviso dela, ainda não enviado, é cancelado. */
  reativar?: { naoVolta: boolean; cancelaAviso: boolean };
};

export type AcaoNaTela = {
  nome: NomeDaAcao;
  campos: Campos;
  /** A denúncia não diz a vaga: ela é escolhida antes. */
  qualVaga: boolean;
  /** `null`: a lista não veio. */
  vagas?: { id: string; rotulo: string; observacoes: string | null }[] | null;
  previa?: PreviaNaTela;
  erros?: Partial<Record<CampoDaAcao, ErroDoCampoDaAcao>>;
};

export type FeitoNaTela =
  | { nome: "ocultar" | "reexibir"; oQue: OQueOculta; hora: string; envio: Envio | null; situacao: SituacaoDoEmail | null; oferece?: boolean }
  | { nome: "informacao"; hora: string; envio: Envio | null; situacao: SituacaoDoEmail | null }
  | { nome: "marcacao"; hora: string };

/** "Já enviei pelo suporte" é de um passo só: não envia nada. */
const JA_ENVIEI = "ja_enviei_informacao";
export const INTENCOES_NO_CONTEUDO = [...["ocultar", "reexibir", "separar", "encerrar", "informacao", "reativar", "manter"].flatMap((nome) => [`abrir_${nome}`, `conferir_${nome}`, nome]), JA_ENVIEI];

/** A frase que a recusa por texto curto aponta em cada ação. */
const ESCRITO: Record<NomeDaAcao, CampoDaAcao> = { ocultar: "frase", reexibir: "por_que", separar: "o_que_viu", encerrar: "frase", informacao: "o_que_falta", reativar: "por_que", manter: "frase" };
const CAMPOS: Record<NomeDaAcao, CampoDaAcao[]> = {
  ocultar: ["vaga", "o_que", "regra", "frase"],
  reexibir: ["vaga", "o_que", "por_que"],
  separar: ["o_que_viu"],
  encerrar: ["falta", "conclusao", "perigo_no_relato", "frase"],
  informacao: ["o_que_falta", "perigo_no_relato"],
  reativar: ["por_que"],
  manter: ["frase"],
};
const CONCLUSOES: Conclusao[] = ["descumpriu", "nao_descumpriu", "nao_confirmado"];

const lido = (formulario: FormData, nome: string) => String(formulario.get(nome) ?? "").trim();
/** O navegador manda a quebra de linha de um campo de um jeito ou de outro. */
const linhas = (texto = "") => texto.replace(/\r\n?/g, "\n");
type Recusa = Extract<Resposta<unknown>, { tipo: "recusa" }>;
type Volta = RetornoDaArea | SaiuDaTela | null;

/** O que a recusa de um campo (422) diz sobre o que foi escrito. */
function errosDaRecusa(nome: NomeDaAcao, resposta: Recusa): AcaoNaTela["erros"] | null {
  if (resposta.codigo === "justificativa_insuficiente") return { [ESCRITO[nome]]: "curta" };
  if (resposta.codigo === "motivo_revela") return { [ESCRITO[nome]]: `revela_${resposta.detalhe ?? "denuncia"}` as ErroDoCampoDaAcao };
  const campo = CAMPOS[nome].find((campo) => campo === resposta.detalhe);
  return campo && (resposta.codigo === "campo_obrigatorio" || resposta.codigo === "campo_invalido") ? { [campo]: "falta" } : null;
}

/** O que a resposta diz quando o caso saiu das mãos da pessoa, ou a área fechou: com isso, nada de formulário. */
const PERDE = ["nao_esta_com_voce", "encerrado", "precisa_codigo", "termo_pendente"];

/** A tela de quem perdeu o caso, com o que se vê dele agora: sem relato. */
const perdido = (caso: VisaoDoCaso): RetornoDaArea => ({ erro: caso.situacao === "encerrado" ? "encerrado" : "nao_esta_com_voce", caso: casoNaTela(caso, new Date()) });

/**
 * Nada de uma ação volta para a tela sem o caso lido agora e ainda com a pessoa: outra pode ter assumido no meio. Perdido,
 * o que foi escrito se descarta e a tela é a de quem perdeu; sem leitura, vale `semLeitura`. O que foi digitado só sai do
 * Worker dentro de `volta`, com o caso ainda da pessoa: `semLeitura` nunca o leva.
 */
async function soComigo(porta: Porta, id: string, semLeitura: RetornoDaArea, volta: (caso: CasoAberto) => RetornoDaArea | Promise<RetornoDaArea | null>): Promise<RetornoDaArea | null> {
  const agora = await lerCaso(porta, id);
  if (agora.tipo === "sem_resposta") return semLeitura;
  if (agora.tipo === "recusa") {
    const recusa = recusaDoCaso(agora);
    return recusa && (recusa.erro ? recusa : semLeitura);
  }
  return agora.dados.situacao === "comigo" ? volta(agora.dados) : perdido(agora.dados);
}

const NAO_ABRIU: RetornoDaArea = { erro: "abrir_sem_resposta" };

/** Reativar e manter são da contestação: sem ela aberta no caso lido agora, não há passo. */
const semContestacao = (acao: AcaoNaTela, caso: CasoAberto) => (acao.nome === "reativar" || acao.nome === "manter") && !caso.contestacao;

/** O primeiro passo, com a lista das vagas quando a denúncia não diz qual. Cada leitura da lista fica registrada. */
const escrever = (porta: Porta, id: string, acao: AcaoNaTela, volta: RetornoDaArea = {}): Promise<RetornoDaArea | null> =>
  soComigo(porta, id, NAO_ABRIU, async (caso) => {
    if (semContestacao(acao, caso)) return { erro: volta.erro ?? "acao_nao_cabe" };
    if (acao.nome !== "ocultar" || !acao.qualVaga) return { ...volta, acao };
    const lista = await chamarArea<{ vagas: VagaDoCaso[] }>(porta.ambiente, porta.acesso, "caso/vagas", { id });
    if (lista.tipo === "recusa") {
      const recusa = recusaDoCaso(lista);
      if (!recusa || PERDE.includes(recusa.erro ?? "")) return recusa;
      return { ...volta, ...recusa, acao: { ...acao, vagas: null } };
    }
    const agora = new Date();
    const vagas = lista.tipo === "ok" ? lista.dados.vagas.map((vaga) => ({ id: vaga.id, rotulo: `${vaga.funcao}, ${quando(vaga.inicio, agora)}`, observacoes: vaga.observacoes })) : null;
    return { ...volta, acao: { ...acao, vagas } };
  });

/** A recusa de um passo: campo errado volta ao texto; o resto, com a frase do código, sem perder o que foi escrito. */
async function recusada(porta: Porta, id: string, acao: AcaoNaTela, resposta: Recusa): Promise<RetornoDaArea | null> {
  const erros = resposta.status === 422 ? errosDaRecusa(acao.nome, resposta) : null;
  if (erros) return escrever(porta, id, { ...acao, erros });
  const recusa = recusaDoCaso(resposta);
  // O que já diz que o caso saiu não precisa de leitura, e não leva o que foi escrito.
  if (!recusa || PERDE.includes(recusa.erro ?? "")) return recusa;
  return escrever(porta, id, acao, recusa);
}

const naPrevia = (vaga: VagaNaPrevia) => ({ funcao: vaga.funcao, quando: quando(vaga.inicio, new Date()), confirmados: vaga.confirmados, pendentes: vaga.candidaturas_pendentes });
const emails = (previstos: { assunto: string; texto: string }[]) => previstos.map(({ assunto, texto }) => ({ assunto, texto }));

function feito(acao: AcaoNaTela, em: string, envio: Envio | null, enviados: EmailDaAcao[] | undefined, oferece: boolean): RetornoDaArea {
  const tipo = acao.nome === "ocultar" ? "ocultacao" : "volta";
  return {
    feito: { nome: acao.nome as "ocultar" | "reexibir", oQue: acao.campos.o_que as OQueOculta, hora: hora.format(new Date(em)), envio, situacao: enviados?.find((email) => email.tipo === tipo)?.situacao ?? null, ...(acao.nome === "reexibir" ? { oferece } : {}) },
  };
}

/** Confirmar ocultar ou reexibir. A chave sai do que será gravado: o mesmo toque repetido não faz nem envia duas vezes. */
async function confirmar(porta: Porta, id: string, acao: AcaoNaTela, pedido: Record<string, unknown>, confirmacao: string, oferece: boolean): Promise<Volta> {
  const nome = acao.nome as "ocultar" | "reexibir";
  const chave = await chaveDerivada(porta.usuarioId, id, nome, JSON.stringify(pedido), confirmacao);
  const resposta = await chamarArea<AcaoNoConteudo>(porta.ambiente, porta.acesso, `caso/${nome}`, { ...pedido, chave, confirmacao });
  if (resposta.tipo === "ok") return feito(acao, resposta.dados.feito_em, resposta.dados.envio, resposta.dados.emails, oferece);
  if (resposta.tipo === "recusa") return recusada(porta, id, acao, resposta);
  const naoFeito = nome === "ocultar" ? "nao_ocultou" : "nao_reexibiu";
  return semResposta(porta, id, nome, chave, (item) => feito(acao, item.em, null, item.emails, oferece), (): RetornoDaArea => ({ erro: naoFeito, rascunho: acao.campos }));
}

/** Pedir mais informação: o caso continua aberto e com a pessoa. */
async function informar(porta: Porta, id: string, intencao: string, acao: AcaoNaTela, formulario: FormData): Promise<Volta> {
  const versao = lido(formulario, "versao");
  const { o_que_falta, perigo_no_relato } = acao.campos;
  const pedido = { id, versao, o_que_falta, ...(perigo_no_relato ? { perigo_no_relato: true } : {}) };
  if (intencao === "conferir_informacao") {
    const previa = await chamarArea<PreviaInformacao>(porta.ambiente, porta.acesso, "caso/informacao/conferir", pedido);
    if (previa.tipo === "recusa") return recusada(porta, id, acao, previa);
    if (previa.tipo === "sem_resposta") return escrever(porta, id, acao, { erro: "conferir_sem_resposta" });
    const { confirmacao, envio, emails: previstos, decidir_ate } = previa.dados;
    const decidirAte = prazoNaTela({ decidir_ate, vencido: false, tipo: "denuncia", prazo_por_lei_horas: null }, new Date()).texto;
    return soComigo(porta, id, NAO_ABRIU, () => ({ acao: { ...acao, previa: { confirmacao, versao, envio, emails: emails(previstos), decidirAte } } }));
  }
  const confirmacao = lido(formulario, "confirmacao");
  const chave = await chaveDerivada(porta.usuarioId, id, "informacao", JSON.stringify(pedido), confirmacao);
  const resposta = await chamarArea<InformacaoPedida>(porta.ambiente, porta.acesso, "caso/informacao", { ...pedido, chave, confirmacao });
  const pedida = (em: string, envio: Envio | null, enviados: EmailDaAcao[] | undefined): RetornoDaArea => ({
    feito: { nome: "informacao", hora: hora.format(new Date(em)), envio, situacao: enviados?.find((email) => email.tipo === "informacao")?.situacao ?? null },
  });
  if (resposta.tipo === "ok") return pedida(resposta.dados.feito_em, resposta.dados.envio, resposta.dados.emails);
  if (resposta.tipo === "recusa") return recusada(porta, id, acao, resposta);
  return semResposta(porta, id, "informacao", chave, (item) => pedida(item.em, null, item.emails), (): RetornoDaArea => ({ erro: "nao_pediu", rascunho: acao.campos }));
}

/** O pedido que o Frila não enviou saiu pelo suporte: só se anota. */
async function marcarEnviado(porta: Porta, id: string, formulario: FormData): Promise<Volta> {
  const versao = lido(formulario, "versao");
  const chave = await chaveDerivada(porta.usuarioId, id, JA_ENVIEI, versao);
  const resposta = await chamarArea<PedidoMarcado>(porta.ambiente, porta.acesso, "caso/informacao/ja-enviei", { id, versao, chave });
  const marcado = (em: string): RetornoDaArea => ({ feito: { nome: "marcacao", hora: hora.format(new Date(em)) } });
  if (resposta.tipo === "ok") return marcado(resposta.dados.feito_em);
  if (resposta.tipo === "recusa") return recusaDoCaso(resposta);
  return semResposta(porta, id, "marcacao", chave, (item) => marcado(item.em), (): RetornoDaArea => ({ erro: "nao_marcou" }));
}

async function separar(porta: Porta, id: string, intencao: string, acao: AcaoNaTela, formulario: FormData): Promise<Volta> {
  const versao = lido(formulario, "versao");
  const pedido = { id, versao, o_que_viu: acao.campos.o_que_viu };
  const conferir = async (erros?: AcaoNaTela["erros"]) => {
    const previa = await chamarArea<PreviaSeparar>(porta.ambiente, porta.acesso, "caso/separar/conferir", pedido);
    if (previa.tipo === "recusa") return recusada(porta, id, acao, previa);
    if (previa.tipo === "sem_resposta") return escrever(porta, id, acao, { erro: "conferir_sem_resposta" });
    const { confirmacao, envio, sai_do_ar, emails: previstos } = previa.dados;
    return soComigo(porta, id, NAO_ABRIU, () => ({ acao: { ...acao, erros, previa: { confirmacao, versao, envio, emails: emails(previstos), saiDoAr: sai_do_ar !== null } } }));
  };
  if (intencao === "conferir_separar") return conferir();
  // Separar não tem volta: a palavra é conferida aqui, e não só na tela.
  if (lido(formulario, "palavra").toUpperCase() !== textosDaArea.acoes.palavraSeparar) return conferir({ palavra: "falta" });
  const confirmacao = lido(formulario, "confirmacao");
  const chave = await chaveDerivada(porta.usuarioId, id, "separar", JSON.stringify(pedido), confirmacao);
  const resposta = await chamarArea<Separado>(porta.ambiente, porta.acesso, "caso/separar", { ...pedido, chave, confirmacao });
  // Só o `conteudo_oculto` verdadeiro diz que algo saiu do ar.
  if (resposta.tipo === "ok") return { separado: { hora: hora.format(new Date(resposta.dados.separado_em)), oculto: resposta.dados.conteudo_oculto === true } };
  if (resposta.tipo === "recusa") return recusada(porta, id, acao, resposta);
  return semResposta(porta, id, "separar", chave);
}

/** Encerrar não tem volta: dois passos, a palavra conferida aqui e, sem resposta, só o caso diz se foi feito. */
async function encerrar(porta: Porta, id: string, intencao: string, acao: AcaoNaTela, formulario: FormData): Promise<Volta> {
  const versao = lido(formulario, "versao");
  const { conclusao, falta, frase, perigo_no_relato } = acao.campos;
  const pedido = { id, versao, conclusao, frase, ...(falta ? { falta } : {}), ...(perigo_no_relato ? { perigo_no_relato: true } : {}) };
  // A falta que deixou de existir entre um passo e outro não tem campo onde mostrar o erro.
  const recusar = (resposta: Recusa) =>
    resposta.codigo === "campo_invalido" && resposta.detalhe === "falta" ? escrever(porta, id, acao, { erro: "previa_mudou" }) : recusada(porta, id, acao, resposta);
  const conferir = async (erros?: AcaoNaTela["erros"]) => {
    const previa = await chamarArea<PreviaEncerrar>(porta.ambiente, porta.acesso, "caso/encerrar/conferir", pedido);
    if (previa.tipo === "recusa") return recusar(previa);
    if (previa.tipo === "sem_resposta") return escrever(porta, id, acao, { erro: "conferir_sem_resposta" });
    const { confirmacao, envio, emails: previstos, ...resumo } = previa.dados;
    return soComigo(porta, id, NAO_ABRIU, (caso) => {
      // "Não descumpriu" com algo ainda fora do ar mandaria o texto de quem teve medida: reexibir vem antes.
      if (conclusao === "nao_descumpriu" && caso.ocultado?.length) return { acao: { ...acao, erros: { conclusao: "reexibir_antes" } } };
      const responder = prazoNaTela({ decidir_ate: resumo.responder_ate, vencido: false, tipo: "contestacao", prazo_por_lei_horas: null }, new Date());
      return {
        acao: {
          ...acao,
          erros,
          previa: {
            confirmacao,
            versao,
            envio,
            emails: emails(previstos),
            encerrar: {
              falta: resumo.falta,
              responderAte: responder.texto,
              passou24h: resumo.analise_passou_das_24h === true,
              sugereInformacao: resumo.sugere_pedir_informacao === true,
              vagaOculta: caso.ocultado?.some((item) => item.o_que === "vaga") ?? false,
              textoOculto: caso.ocultado?.some((item) => item.o_que === "texto") ?? false,
              contaSuspensa: caso.denunciado?.conta_estado === "suspensa",
            },
          },
        },
      };
    });
  };
  if (intencao === "conferir_encerrar") {
    // Sem JavaScript o motivo não se apaga quando a conclusão muda: quem compara é o Worker, e pede de novo.
    const antes = lido(formulario, "conclusao_antes");
    if (antes && antes !== conclusao && linhas(lido(formulario, "frase_antes")) === linhas(frase)) {
      return escrever(porta, id, { ...acao, campos: { ...acao.campos, frase: undefined }, erros: { frase: "outra_conclusao" } });
    }
    return conferir();
  }
  if (lido(formulario, "palavra").toUpperCase() !== textosDaArea.acoes.palavraEncerrar) return conferir({ palavra: "falta" });
  const confirmacao = lido(formulario, "confirmacao");
  const chave = await chaveDerivada(porta.usuarioId, id, "encerrar", JSON.stringify(pedido), confirmacao);
  const resposta = await chamarArea<EncerramentoFeito>(porta.ambiente, porta.acesso, "caso/encerrar", { ...pedido, chave, confirmacao });
  const encerrado = (em: string, envio: Envio | null, enviados: EmailDaAcao[] | undefined) => ({
    encerrado: { hora: hora.format(new Date(em)), situacao: envio === "a_mao" || envio === "sem_destinatario" ? envio : (enviados?.find((email) => email.tipo === "resposta")?.situacao ?? null) },
  });
  if (resposta.tipo === "ok") return encerrado(resposta.dados.encerrado_em, resposta.dados.envio, resposta.dados.emails);
  if (resposta.tipo === "recusa") return recusar(resposta);
  return semResposta(porta, id, "encerrar", chave, (item) => encerrado(item.em, null, item.emails));
}

const DECISOES = {
  reativar: { em: "reativada_em", tipo: "reativada", email: "reativacao" },
  manter: { em: "decidido_em", tipo: "mantida", email: "suspensao_mantida" },
} as const;

/** Recusas depois das quais não há o que escrever de novo: nenhum formulário volta, e nada do que foi escrito. */
const SEM_FORMULARIO: Partial<Record<string, "voce_suspendeu" | "conta_ja_ativa" | "suspensa_excluida">> = {
  suspensao_decidida_por_voce: "voce_suspendeu",
  conta_ja_ativa: "conta_ja_ativa",
  conta_excluida: "suspensa_excluida",
};

/** A contestação: dar razão e reativar, ou manter. Nenhuma das duas se desfaz, e só manter pede a palavra. */
async function decidir(porta: Porta, id: string, intencao: string, acao: AcaoNaTela, formulario: FormData): Promise<Volta> {
  const nome = acao.nome as "reativar" | "manter";
  const versao = lido(formulario, "versao");
  const { por_que, frase } = acao.campos;
  // Na contestação aberta pelo app, `como` só tem um valor: não se pergunta.
  const pedido = nome === "reativar" ? { id, versao, como: "contestacao", por_que } : { id, versao, frase };
  const recusar = async (resposta: Recusa): Promise<RetornoDaArea | null> => {
    const erro = SEM_FORMULARIO[resposta.codigo];
    if (erro) return { erro };
    // `como` recusado: a contestação já não está aberta.
    if (resposta.codigo === "campo_invalido" && resposta.detalhe === "como") return escrever(porta, id, acao, { erro: "caso_mudou" });
    return recusada(porta, id, acao, resposta);
  };
  const conferir = async (erros?: AcaoNaTela["erros"]) => {
    const previa = await chamarArea<PreviaDeDecisao>(porta.ambiente, porta.acesso, `caso/${nome}/conferir`, pedido);
    if (previa.tipo === "recusa") return recusar(previa);
    if (previa.tipo === "sem_resposta" || !previaDeDecisaoUsavel(previa.dados, nome === "reativar")) return escrever(porta, id, acao, { erro: "conferir_sem_resposta" });
    const { confirmacao, envio, emails: previstos, houve_cancelamento, cancela_aviso_de_suspensao } = previa.dados;
    const reativar = nome === "reativar" ? { naoVolta: houve_cancelamento === true, cancelaAviso: cancela_aviso_de_suspensao === true } : undefined;
    return soComigo(porta, id, NAO_ABRIU, (caso) =>
      semContestacao(acao, caso) ? { erro: "acao_nao_cabe" } : { acao: { ...acao, erros, previa: { confirmacao, versao, envio, emails: emails(previstos), reativar } } },
    );
  };
  if (intencao === `conferir_${nome}`) return conferir();
  if (nome === "manter" && lido(formulario, "palavra").toUpperCase() !== textosDaArea.acoes.palavraManter) return conferir({ palavra: "falta" });
  const confirmacao = lido(formulario, "confirmacao");
  const chave = await chaveDerivada(porta.usuarioId, id, nome, JSON.stringify(pedido), confirmacao);
  const resposta = await chamarArea<DecisaoFeita>(porta.ambiente, porta.acesso, `caso/${nome}`, { ...pedido, chave, confirmacao });
  const { em, tipo, email } = DECISOES[nome];
  const decidido = (quandoFoi: string, envio: Envio | null, enviados: EmailDaAcao[] | undefined) => ({
    decidido: { tipo, hora: hora.format(new Date(quandoFoi)), situacao: envio === "a_mao" || envio === "sem_destinatario" ? envio : ((Array.isArray(enviados) ? enviados.find((enviado) => enviado?.tipo === email)?.situacao : null) ?? null) },
  });
  if (resposta.tipo === "recusa") return recusar(resposta);
  if (resposta.tipo === "ok") {
    const quandoFoi = resposta.dados[em];
    // Sucesso sem o instante não diz nada: é como não ter vindo resposta.
    if (quandoFoi && !Number.isNaN(Date.parse(quandoFoi))) return decidido(quandoFoi, resposta.dados.envio, resposta.dados.emails);
  }
  return semResposta(porta, id, nome, chave, (item) => decidido(item.em, null, item.emails));
}

export async function agirNoConteudo(porta: Porta, id: string, intencao: string, formulario: FormData): Promise<Volta> {
  if (intencao === JA_ENVIEI) return marcarEnviado(porta, id, formulario);
  const nome = intencao.replace(/^(abrir|conferir)_/, "") as NomeDaAcao;
  const campos: Campos = Object.fromEntries(CAMPOS[nome].map((campo) => [campo, lido(formulario, campo)]).filter(([, valor]) => valor));
  const acao: AcaoNaTela = { nome, campos, qualVaga: formulario.get("qual_vaga") === "1" };
  if (intencao === `abrir_${nome}`) return escrever(porta, id, acao);

  const { vaga, o_que, regra, frase, por_que } = campos;
  const oQue = o_que === "vaga" || o_que === "texto";
  const faltam = (
    {
      ocultar: [acao.qualVaga && !vaga && "vaga", !oQue && "o_que", !(regra && regra in textosDaArea.regras) && "regra", !frase && "frase"],
      reexibir: [!por_que && "por_que"],
      separar: [!campos.o_que_viu && "o_que_viu"],
      encerrar: [!CONCLUSOES.includes(campos.conclusao as Conclusao) && "conclusao", !frase && "frase"],
      informacao: [!campos.o_que_falta && "o_que_falta"],
      reativar: [!por_que && "por_que"],
      manter: [!frase && "frase"],
    } satisfies Record<NomeDaAcao, unknown[]>
  )[nome].filter(Boolean) as CampoDaAcao[];
  if (faltam.length > 0) return escrever(porta, id, { ...acao, erros: Object.fromEntries(faltam.map((campo) => [campo, "falta"])) });
  if (nome === "separar") return separar(porta, id, intencao, acao, formulario);
  if (nome === "encerrar") return encerrar(porta, id, intencao, acao, formulario);
  if (nome === "informacao") return informar(porta, id, intencao, acao, formulario);
  if (nome === "reativar" || nome === "manter") return decidir(porta, id, intencao, acao, formulario);

  const versao = lido(formulario, "versao");
  const pedido = nome === "ocultar" ? { id, versao, o_que, regra, frase, ...(acao.qualVaga ? { vaga } : {}) } : { id, versao, vaga, o_que, por_que };
  if (intencao !== `conferir_${nome}`) return confirmar(porta, id, acao, pedido, lido(formulario, "confirmacao"), formulario.get("oferece") === "1");

  const previa = await chamarArea<PreviaOcultar & Partial<PreviaReexibir>>(porta.ambiente, porta.acesso, `caso/${nome}/conferir`, pedido);
  if (previa.tipo === "recusa") return recusada(porta, id, acao, previa);
  if (previa.tipo === "sem_resposta") return escrever(porta, id, acao, { erro: "conferir_sem_resposta" });
  const { confirmacao, vaga: conferida, envio, emails: previstos, oferece_de_novo, cancela_primeiro } = previa.dados;
  return soComigo(porta, id, NAO_ABRIU, () => ({
    acao: {
      ...acao,
      previa: { confirmacao, versao, envio, emails: emails(previstos), vaga: naPrevia(conferida), ...(nome === "reexibir" ? { oferece: oferece_de_novo === true, cancelaPrimeiro: cancela_primeiro === true } : {}) },
    },
  }));
}
