/** O caso como a tela o escreve. Só o que a tela mostra desce para o navegador. Horário de Brasília. */
import { textosDaArea } from "../../area/textos";
import type { CasoAberto, VisaoDoCaso } from "./chamar";
import { diaCivil, hora, motivoNaTela, prazoNaTela, type PrazoNaTela, quando } from "./fila";

const t = textosDaArea.caso;

export type ConteudoNaTela = {
  titulo: string;
  linhas: string[];
  campos: { rotulo: string; texto: string }[];
};

type Perigo = { pedePerigo: boolean; perigoMarcado: boolean };
type Cabecalho = { protocolo: string; motivo: string; foto: boolean; contestacao: boolean; prazo: PrazoNaTela };

export type CasoNaTela =
  | (Cabecalho & {
      situacao: "antes";
      versao: string;
      assumidoPor: string | null;
      desde: string | null;
      /** O instante, para saber se quem está com o caso o pegou antes ou depois de ele voltar para a fila. */
      assumidoEm: string | null;
      voltaAs: string;
      possoAssumir: boolean;
      ultimaHora: boolean;
      decididoPorMim: boolean;
    })
  | (Cabecalho & {
      situacao: "comigo";
      versao: string;
      chegou: string;
      desde: string;
      voltaAs: string;
      voltaEm: string;
      ultimaHora: boolean;
      vencido: boolean;
      relato: string | null;
      denunciado: { nome: string; linha: string; publicadaPor: string | null } | null;
      conteudo: ConteudoNaTela | null;
      casa: string | null;
      /** O caso diz qual é a vaga. */
      temVaga: boolean;
      /** A denúncia é de vaga que dá para ocultar; `qual_vaga`: ela não diz qual. */
      ocultar: false | "vaga" | "qual_vaga";
      /** O que está fora do ar por decisão da equipe nas vagas deste caso. */
      ocultado: { vaga: string; oQue: "vaga" | "texto"; rotulo: string; desde: string }[];
      /** Dá para decidir e encerrar, e o que o primeiro passo precisa saber. */
      encerrar: false | ({ faltaParada: boolean; houveMedida: boolean } & Perigo);
      /** Dá para pedir mais informação a quem denunciou. */
      informacao: false | Perigo;
      /** O último pedido; `faltaMarcar`: o Frila não enviou, e ninguém disse que enviou pelo suporte. */
      pedido: null | { quando: string; oQueFalta: string; estado: string; faltaMarcar: boolean };
      suspensao: { quando: string; motivo: string } | null;
      feito: { hora: string; texto: string }[];
    })
  | { situacao: "encerrado"; protocolo: string; frase: string }
  /** O servidor não mostra este caso para esta pessoa. */
  | { situacao: "indisponivel" };

/** "18:30", ou "ontem, 18:30" quando não é hoje. */
const hoje = (instante: string, agora: Date) => quando(instante, agora).replace(/^hoje, /, "");
/** Se o turno vira o dia em Brasília, o fim leva o dia também. */
function periodo({ inicio, fim }: { inicio: string; fim: string }, agora: Date): string {
  const virou = diaCivil.format(new Date(inicio)) !== diaCivil.format(new Date(fim));
  return t.periodo.replace("{inicio}", quando(inicio, agora)).replace("{fim}", virou ? quando(fim, agora) : hora.format(new Date(fim)));
}
const maiuscula = (texto: string) => texto.charAt(0).toUpperCase() + texto.slice(1);

/** Imagem íntima e violência contra a mulher são de retirar ou manter, e turno não tem texto nem vaga a ocultar. */
function cabeOcultar(caso: CasoAberto): false | "vaga" | "qual_vaga" {
  if (caso.tipo !== "denuncia" || caso.motivo === "conteudo_intimo" || caso.motivo === "violencia_mulher") return false;
  const conteudo = caso.conteudo;
  if (conteudo?.turno) return false;
  if (conteudo?.vaga) return caso.ocultado?.length ? false : "vaga";
  return caso.denunciado?.papel === "estabelecimento" && (conteudo?.de_que_se_trata ?? "texto_vaga") === "texto_vaga" ? "qual_vaga" : false;
}

/** Foto e contestação têm outro caminho; imagem íntima e violência contra a mulher são de retirar ou manter. */
function cabeEncerrar(caso: CasoAberto) {
  if (caso.tipo !== "denuncia" || caso.caminho === "foto" || caso.motivo === "conteudo_intimo" || caso.motivo === "violencia_mulher") return false;
  return { faltaParada: caso.falta_parada, houveMedida: caso.houve_medida, ...perigoDe(caso) };
}

/** Nos outros motivos a linha do 190 já vai sempre. */
const perigoDe = (caso: CasoAberto): Perigo => ({
  pedePerigo: (caso.motivo === "discriminacao" || caso.motivo === "outro") && caso.perigo_no_relato !== true,
  perigoMarcado: caso.perigo_no_relato === true,
});

const naoSaiu = (pedido: NonNullable<CasoAberto["pedido_de_informacao"]>) => !pedido.enviado_a_mao_em && ["a_mao", "falhou", "sem_confirmacao"].includes(pedido.situacao);

/** Só na denúncia, dentro do prazo de análise. Um pedido que saiu não se repete; o que não saiu pode ser trocado. */
function cabeInformar(caso: CasoAberto): false | Perigo {
  const pedido = caso.pedido_de_informacao;
  if (caso.tipo !== "denuncia" || caso.caminho === "foto" || caso.vencido || (pedido && !naoSaiu(pedido))) return false;
  return perigoDe(caso);
}

function pedidoNaTela(caso: CasoAberto, agora: Date) {
  const pedido = caso.pedido_de_informacao;
  if (!pedido) return null;
  return {
    quando: t.pedido.quando.replace("{quando}", quando(pedido.pedido_em, agora)),
    oQueFalta: pedido.o_que_falta,
    estado: pedido.enviado_a_mao_em ? t.pedido.marcado.replace("{quando}", quando(pedido.enviado_a_mao_em, agora)) : (t.pedido.situacoes[pedido.situacao] ?? t.pedido.situacoes.sem_confirmacao),
    faltaMarcar: naoSaiu(pedido),
  };
}

/** O que foi feito, e como está o último e-mail daquela ação. */
function feitoNaTela(item: CasoAberto["feito_por_mim"][number]): string {
  const texto = t.feitos[item.acao as keyof typeof t.feitos] ?? t.feitos.outra;
  const situacao = item.emails?.at(-1)?.situacao;
  return situacao ? `${texto} · ${textosDaArea.acoes.email[situacao]}` : texto;
}

function conteudoNaTela(caso: CasoAberto, agora: Date): ConteudoNaTela | null {
  const conteudo = caso.conteudo;
  if (!conteudo) return null;
  const { vaga, turno, campos } = conteudo;
  // O que a equipe ocultou diz desde quando; o resto, só se está no ar.
  const oculto = vaga ? (caso.ocultado?.find((item) => item.o_que === "vaga") ?? caso.ocultado?.[0]) : undefined;
  const noAr = oculto
    ? [(oculto.o_que === "vaga" ? textosDaArea.acoes.ocultaDesde : textosDaArea.acoes.semTextoDesde).replace("{hora}", hoje(oculto.em, agora))]
    : conteudo.no_ar === null
      ? []
      : [conteudo.no_ar ? t.noAr : t.foraDoAr];
  if (vaga) {
    return {
      titulo: t.vagaDe.replace("{funcao}", vaga.funcao),
      linhas: [
        maiuscula(periodo(vaga, agora)),
        vaga.casa,
        ...noAr,
        t.situacaoDaVaga.replace("{estado}", vaga.estado.replaceAll("_", " ")),
        t.naVaga.replace("{confirmados}", String(vaga.confirmados)).replace("{pendentes}", String(vaga.candidaturas_pendentes)),
      ],
      campos,
    };
  }
  if (turno) return { titulo: t.noTurno, linhas: [`${turno.funcao} · ${periodo(turno, agora)}`, ...(campos.length === 0 ? [t.semTexto] : noAr)], campos };
  return campos.length > 0 ? { titulo: t.textoDenunciado, linhas: noAr, campos } : null;
}

export function casoNaTela(visao: VisaoDoCaso, agora: Date): CasoNaTela {
  if (visao.situacao === "encerrado") {
    const frase = (visao.encerrado_por_mim ? t.encerradoPorVoce : t.encerradoPor.replace("{nome}", visao.encerrado_por)).replace("{quando}", maiuscula(quando(visao.encerrado_em, agora)));
    return { situacao: "encerrado", protocolo: visao.protocolo_curto, frase };
  }
  const cabecalho: Cabecalho = {
    protocolo: visao.protocolo_curto,
    motivo: motivoNaTela(visao),
    foto: visao.tipo === "foto",
    contestacao: visao.tipo === "contestacao",
    prazo: prazoNaTela(visao, agora),
  };
  const voltaAs = hoje(visao.volta_para_a_fila_em, agora);
  if (visao.situacao === "antes_de_assumir") {
    return {
      ...cabecalho,
      situacao: "antes",
      versao: visao.versao,
      assumidoPor: visao.assumido_por,
      desde: visao.assumido_em ? hoje(visao.assumido_em, agora) : null,
      assumidoEm: visao.assumido_em,
      voltaAs,
      possoAssumir: visao.posso_assumir,
      ultimaHora: visao.ultima_hora,
      decididoPorMim: visao.decidido_por_mim,
    };
  }
  const denunciado = visao.denunciado;
  return {
    ...cabecalho,
    situacao: "comigo",
    versao: visao.versao,
    chegou: t.chegou.replace("{quando}", quando(visao.criada_em, agora)),
    desde: visao.assumido_em ? hoje(visao.assumido_em, agora) : "",
    voltaAs,
    voltaEm: visao.volta_para_a_fila_em,
    ultimaHora: visao.ultima_hora,
    vencido: visao.vencido,
    relato: visao.contestacao ? visao.contestacao.texto : visao.relato,
    denunciado: denunciado
      ? {
          nome: denunciado.nome ?? t.contaExcluida,
          linha: `${t.papeis[denunciado.papel as keyof typeof t.papeis] ?? maiuscula(denunciado.papel)} · ${t.contas[denunciado.conta_estado]}`,
          publicadaPor: denunciado.publicada_por ? t.publicadaPor.replace("{nome}", denunciado.publicada_por) : null,
        }
      : null,
    conteudo: conteudoNaTela(visao, agora),
    casa: visao.conteudo?.vaga?.casa ?? (denunciado?.papel === "estabelecimento" ? denunciado.nome : null),
    temVaga: Boolean(visao.conteudo?.vaga),
    ocultar: cabeOcultar(visao),
    encerrar: cabeEncerrar(visao),
    informacao: cabeInformar(visao),
    pedido: pedidoNaTela(visao, agora),
    ocultado: (visao.ocultado ?? []).map((item) => ({
      vaga: item.vaga,
      oQue: item.o_que,
      rotulo: `${t.vagaDe.replace("{funcao}", item.funcao)}, ${quando(item.inicio, agora)}`,
      desde: (item.o_que === "vaga" ? textosDaArea.acoes.ocultaDesde : textosDaArea.acoes.semTextoDesde).replace("{hora}", hoje(item.em, agora)),
    })),
    suspensao: visao.contestacao
      ? { quando: t.suspensaPor.replace("{quando}", maiuscula(quando(visao.contestacao.suspensa_em, agora))).replace("{nome}", visao.contestacao.suspensa_por), motivo: visao.contestacao.motivo_lido_pela_pessoa }
      : null,
    feito: visao.feito_por_mim.map((item) => ({ hora: hoje(item.em, agora), texto: feitoNaTela(item) })),
  };
}
