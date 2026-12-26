/**
 * As ações que mexem no que está no ar (contrato 0.2.155), sempre em dois passos: conferir, que não grava nada, e
 * confirmar. Cada passo é a resposta de um envio; o que foi escrito volta junto, e nada vai no endereço. Sem resposta na
 * confirmação, a chave do envio é procurada no caso; nada é repetido sozinho.
 */
import { textosDaArea } from "../../area/textos";
import { chaveDerivada } from "../chave-derivada";
import { casoNaTela } from "./caso";
import { type CasoAberto, chamarArea, type Resposta } from "./chamar";
import { hora, quando } from "./fila";
import { lerCaso, type Porta, recusaDoCaso } from "./porta";
import type { RetornoDaArea } from "./rota";
import type { AcaoNoConteudo, EmailDaAcao, Envio, OQueOculta, PreviaOcultar, SituacaoDoEmail, VagaDoCaso } from "./tipos-parte-2";

export type CampoDaAcao = "vaga" | "o_que" | "regra" | "frase";
export type Campos = Partial<Record<CampoDaAcao, string>>;
export type ErroDoCampoDaAcao = "falta" | "curta" | "revela_denuncia" | "revela_contato" | "revela_nome" | "revela_relato";

export type PreviaNaTela = {
  confirmacao: string;
  /** A versão com que foi conferida: é a que a confirmação manda. */
  versao: string;
  funcao: string;
  quando: string;
  confirmados: number;
  pendentes: number;
  envio: Envio;
  emails: { assunto: string; texto: string }[];
};

export type AcaoNaTela = {
  nome: "ocultar";
  campos: Campos;
  /** A denúncia não diz a vaga: ela é escolhida antes. */
  qualVaga: boolean;
  /** `null`: a lista não veio. */
  vagas?: { id: string; rotulo: string; observacoes: string | null }[] | null;
  previa?: PreviaNaTela;
  erros?: Partial<Record<CampoDaAcao, ErroDoCampoDaAcao>>;
};

export type FeitoNaTela = { nome: "ocultar"; oQue: OQueOculta; hora: string; envio: Envio | null; situacao: SituacaoDoEmail | null };

export const INTENCOES_NO_CONTEUDO = ["abrir_ocultar", "conferir_ocultar", "ocultar"];
const CAMPOS: CampoDaAcao[] = ["vaga", "o_que", "regra", "frase"];

const lido = (formulario: FormData, nome: string) => String(formulario.get(nome) ?? "").trim();

/** O que a recusa de um campo (422) diz sobre o que foi escrito. */
function errosDaRecusa(resposta: Extract<Resposta<unknown>, { tipo: "recusa" }>): AcaoNaTela["erros"] | null {
  if (resposta.codigo === "justificativa_insuficiente") return { frase: "curta" };
  if (resposta.codigo === "motivo_revela") return { frase: `revela_${resposta.detalhe ?? "denuncia"}` as ErroDoCampoDaAcao };
  const campo = CAMPOS.find((nome) => nome === resposta.detalhe);
  return campo && (resposta.codigo === "campo_obrigatorio" || resposta.codigo === "campo_invalido") ? { [campo]: "falta" } : null;
}

/** O que a resposta diz quando o caso saiu das mãos da pessoa, ou a área fechou: com isso, nada de formulário. */
const PERDE = ["nao_esta_com_voce", "encerrado", "precisa_codigo", "termo_pendente"];

/**
 * Nada de uma ação volta para a tela sem o caso lido agora e ainda com a pessoa: outra pode ter assumido no meio. Perdido,
 * o que foi escrito se descarta e a tela é a de quem perdeu; sem leitura, vale `semLeitura`, sem o formulário.
 */
async function soComigo(porta: Porta, id: string, semLeitura: RetornoDaArea, volta: (caso: CasoAberto) => RetornoDaArea | Promise<RetornoDaArea | null>): Promise<RetornoDaArea | null> {
  const agora = await lerCaso(porta, id);
  if (agora.tipo === "sem_resposta") return semLeitura;
  if (agora.tipo === "recusa") {
    const recusa = recusaDoCaso(agora);
    return recusa && (recusa.erro ? recusa : semLeitura);
  }
  if (agora.dados.situacao === "comigo") return volta(agora.dados);
  return { erro: agora.dados.situacao === "encerrado" ? "encerrado" : "nao_esta_com_voce", caso: casoNaTela(agora.dados, new Date()) };
}

/** Sem ler o caso, o passo não abre; o que foi escrito fica escondido, para a próxima tentativa. */
const naoAbriu = (acao: AcaoNaTela): RetornoDaArea => ({ erro: "abrir_sem_resposta", rascunho: acao.campos });

/** O primeiro passo, com a lista das vagas quando a denúncia não diz qual. Cada leitura da lista fica registrada. */
const escrever = (porta: Porta, id: string, acao: AcaoNaTela, volta: RetornoDaArea = {}): Promise<RetornoDaArea | null> =>
  soComigo(porta, id, naoAbriu(acao), async () => {
    if (!acao.qualVaga) return { ...volta, acao };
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
async function recusada(porta: Porta, id: string, acao: AcaoNaTela, resposta: Extract<Resposta<unknown>, { tipo: "recusa" }>): Promise<RetornoDaArea | null> {
  const erros = resposta.status === 422 ? errosDaRecusa(resposta) : null;
  if (erros) return escrever(porta, id, { ...acao, erros });
  const recusa = recusaDoCaso(resposta);
  // O que já diz que o caso saiu não precisa de leitura, e não leva o que foi escrito.
  if (!recusa || PERDE.includes(recusa.erro ?? "")) return recusa;
  return escrever(porta, id, acao, recusa);
}

const feito = (oQue: OQueOculta, em: string, envio: Envio | null, emails: EmailDaAcao[] | undefined): RetornoDaArea => ({
  feito: { nome: "ocultar", oQue, hora: hora.format(new Date(em)), envio, situacao: emails?.find((email) => email.tipo === "ocultacao")?.situacao ?? null },
});

/** Sem resposta da confirmação: só o que está em `feito_por_mim` com a chave deste envio foi feito. */
function peloCaso(porta: Porta, id: string, chave: string, oQue: OQueOculta, rascunho: Campos): Promise<RetornoDaArea | null> {
  const duvida: RetornoDaArea = { erro: "ocultar_sem_resposta", rascunho };
  return soComigo(porta, id, duvida, (caso) => {
    const item = caso.feito_por_mim.find((feito) => feito.chave === chave);
    return item ? feito(oQue, item.em, null, item.emails) : duvida;
  });
}

export async function agirNoConteudo(porta: Porta, id: string, intencao: string, formulario: FormData): Promise<RetornoDaArea | null> {
  const campos: Campos = Object.fromEntries(CAMPOS.map((nome) => [nome, lido(formulario, nome)]).filter(([, valor]) => valor));
  const acao: AcaoNaTela = { nome: "ocultar", campos, qualVaga: formulario.get("qual_vaga") === "1" };
  if (intencao === "abrir_ocultar") return escrever(porta, id, acao);

  const { vaga, o_que, regra, frase } = campos;
  const faltam = [acao.qualVaga && !vaga && "vaga", o_que !== "vaga" && o_que !== "texto" && "o_que", !(regra && regra in textosDaArea.regras) && "regra", !frase && "frase"].filter(Boolean) as CampoDaAcao[];
  if (faltam.length > 0) return escrever(porta, id, { ...acao, erros: Object.fromEntries(faltam.map((campo) => [campo, "falta"])) });
  const oQue = o_que as OQueOculta;
  const versao = lido(formulario, "versao");
  const pedido = { id, versao, o_que: oQue, regra, frase, ...(acao.qualVaga ? { vaga } : {}) };

  if (intencao === "conferir_ocultar") {
    const previa = await chamarArea<PreviaOcultar>(porta.ambiente, porta.acesso, "caso/ocultar/conferir", pedido);
    if (previa.tipo === "recusa") return recusada(porta, id, acao, previa);
    if (previa.tipo === "sem_resposta") return escrever(porta, id, acao, { erro: "conferir_sem_resposta" });
    const { confirmacao, vaga: conferida, envio, emails } = previa.dados;
    return soComigo(porta, id, naoAbriu(acao), () => ({
      acao: {
        ...acao,
        previa: {
          confirmacao,
          versao,
          funcao: conferida.funcao,
          quando: quando(conferida.inicio, new Date()),
          confirmados: conferida.confirmados,
          pendentes: conferida.candidaturas_pendentes,
          envio,
          emails: emails.map(({ assunto, texto }) => ({ assunto, texto })),
        },
      },
    }));
  }

  const confirmacao = lido(formulario, "confirmacao");
  // A chave sai do que será gravado: o mesmo toque repetido não oculta nem envia duas vezes.
  const chave = await chaveDerivada(porta.usuarioId, id, "ocultar", JSON.stringify(pedido), confirmacao);
  const resposta = await chamarArea<AcaoNoConteudo>(porta.ambiente, porta.acesso, "caso/ocultar", { ...pedido, chave, confirmacao });
  if (resposta.tipo === "ok") return feito(oQue, resposta.dados.feito_em, resposta.dados.envio, resposta.dados.emails);
  if (resposta.tipo === "recusa") return recusada(porta, id, acao, resposta);
  return peloCaso(porta, id, chave, oQue, campos);
}
