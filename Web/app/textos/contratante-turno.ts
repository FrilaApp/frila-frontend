import { semDadoDeSaude } from "./sem-dado-de-saude";
import { TEXTO_RECUSADO_ENVIAR } from "./texto-recusado";
import { PRESENCA_PELA_EQUIPE } from "./presenca-pela-equipe";

/**
 * Textos do dia do turno do lado da casa (lista dos turnos, código de chegada, confirmação manual, atraso e falta, avaliação).
 * As frases seguem as do app (TextosDoAcompanhamento e TextosDoCheckinPorCodigoCasa).
 */
export const contratanteTurno = {
  lista: {
    tituloDaAba: "Turnos da casa · Frila",
    titulo: "Turnos da casa",
    vazia: "Nenhum turno por aqui ainda. Os turnos aparecem quando alguém é confirmado numa vaga.",
    semCasa: "Sua conta ainda não tem uma casa cadastrada.",
    trocarDeCasa: "Ver os turnos de",
    emAndamento: "Em andamento",
    voltar: "Voltar ao painel",
  },
  turno: {
    tituloDaAba: "Acompanhar turno · Frila",
    titulo: "Acompanhar turno",
    naoEncontrado: "Não encontramos este turno.",
    profissional: "Profissional confirmado",
    profissionalDoCancelado: "Profissional",
    quando: "Quando",
    valor: "Valor combinado",
    situacao: "Situação",
    chegada: "Chegada",
    ajuda: "Ajuda no turno",
    voltar: "Voltar aos turnos da casa",
    enviando: "Enviando…",
  },
  chegada: {
    aguardando: "Ainda não fez o check-in.",
    aCaminho: "Avisou que está a caminho.",
    pendente: "Chegou ao local. Falta confirmar a presença.",
    verificada: "Presença verificada.",
    naoVerificada: "Presença não verificada.",
    saiu: "Saída registrada.",
  },
  confirmadaPelaEquipe: `${PRESENCA_PELA_EQUIPE}.`,
  estado: {
    aberta: "Aberto",
    confirmada: "Confirmado",
    cumprida: "Cumprido",
    cancelada: "Cancelado",
  },
  codigo: {
    titulo: "Código de chegada",
    explicacao: "Mostre este código de 6 números ao profissional que chegou. Ele digitará no aplicativo para confirmar a presença.",
    mostrar: "Mostrar o código",
    deNovo: "Ver o código de novo",
    validade: "Vale por mais {minutos} min. Se vencer, peça outro.",
    porExtenso: "Código de chegada: {digitos}",
  },
  manual: {
    explicacao: "Confirme se a pessoa chegou. Sem a sua confirmação, o turno fica como não verificado.",
    confirmar: "Confirmar presença",
  },
  atraso: {
    aviso: "Passaram 15 minutos do início e não há check-in. Você pode esperar ou reabrir a vaga.",
    avisoDesdeOAceite: "Passaram 15 minutos do aceite e não há check-in. Você pode esperar ou reabrir a vaga.",
    pergunta: "Reabrir a vaga?",
    regra: "Conta como falta para {nome}, e a vaga volta a ser oferecida a outros profissionais.",
    // Vaga direta (origem chamada_direta): o servidor não a oferece de novo. Provisório, até o texto do Fabrício.
    regra_direta:
      "Conta como falta para {nome}. A posição volta a ficar aberta, mas não é oferecida a outros profissionais: você pode chamar outra pessoa ou publicar para todos.",
    regra_sem_falta: "{nome} aceitou em cima da hora, então não conta como falta. A vaga volta a ser oferecida a outros profissionais.",
    regra_direta_sem_falta:
      "{nome} aceitou em cima da hora, então não conta como falta. A posição volta a ficar aberta, mas não é oferecida a outros profissionais: você pode chamar outra pessoa ou publicar para todos.",
    reabrir: "Reabrir vaga",
    // Na última hora do turno, o servidor encerra sem reabrir.
    encerrar: {
      aviso: "Passaram 15 minutos do início e não há check-in. Você pode esperar ou encerrar o turno.",
      avisoDesdeOAceite: "Passaram 15 minutos do aceite e não há check-in. Você pode esperar ou encerrar o turno.",
      pergunta: "Encerrar o turno?",
      regra: "Conta como falta para {nome}. Resta menos de 1 hora de turno, então a vaga não reabre.",
      regra_sem_falta: "{nome} aceitou em cima da hora, então não conta como falta. Resta menos de 1 hora de turno, então a vaga não reabre.",
      // A casa parou de procurar: o lugar não reabre, a qualquer hora.
      regra_busca: "Conta como falta para {nome}. A casa parou de procurar gente, então o lugar não reabre.",
      regra_busca_sem_falta: "{nome} aceitou em cima da hora, então não conta como falta. A casa parou de procurar gente, então o lugar não reabre.",
      // A leitura que diz se a casa parou de procurar falhou: não promete nem nega.
      regra_incerta: "Conta como falta para {nome}. Não deu para conferir agora se o lugar volta a ficar aberto.",
      regra_incerta_sem_falta: "{nome} aceitou em cima da hora, então não conta como falta. Não deu para conferir agora se o lugar volta a ficar aberto.",
      botao: "Encerrar o turno",
    },
  },
  // Tira uma pessoa só (`cancelar_posicao`); a tela da vaga cancela todos os lugares.
  cancelar: {
    titulo: "Cancelar só este profissional",
    explicacao: "O turno desta pessoa é cancelado, e ela recebe um aviso. Não conta como falta. O lugar volta a ficar aberto para outra pessoa, e os outros confirmados da vaga não mudam.",
    explicacaoSemReabrir: "O turno desta pessoa é cancelado, e ela recebe um aviso. Não conta como falta. A casa parou de procurar gente, então o lugar não reabre. Os outros confirmados da vaga não mudam.",
    explicacaoIncerta: "O turno desta pessoa é cancelado, e ela recebe um aviso. Não conta como falta. Não deu para conferir agora se o lugar volta a ficar aberto. Os outros confirmados da vaga não mudam.",
    motivo: "Motivo do cancelamento",
    ajudaDoMotivo: "O profissional não lê este texto. Pelo menos 3 letras.",
    semDadoDeSaude,
    botao: "Cancelar este profissional",
    resultado: {
      cancelado: "Turno cancelado. O profissional foi avisado, e não conta como falta.",
      motivo_curto: "Escreva o motivo com pelo menos 3 letras.",
      motivo_recusado: TEXTO_RECUSADO_ENVIAR,
      // Texto exato: não mude sem pedir. A mesma recusa vale com a saída registrada sem presença confirmada.
      presenca_confirmada:
        "Este turno não pode mais ser cancelado pelo aplicativo, porque a presença foi confirmada ou a saída foi registrada. Em caso de perigo, ligue 190.",
      nao_cancelavel: "Este turno não pode mais ser cancelado.",
      nao_encontrada: "Não encontramos este turno.",
      sem_permissao: "Você não faz mais parte desta casa.",
      indisponivel: "Não deu para cancelar agora. Tente de novo em instantes.",
    },
  },
  resultado: {
    confirmada: "Presença confirmada.",
    reaberta: "Vaga reaberta. A falta foi registrada, e a posição voltou a ser oferecida.",
    reaberta_direta: "Vaga reaberta. A falta foi registrada, e a posição ficou aberta só para você chamar outra pessoa ou publicar para todos.",
    falta_sem_reabertura: "Falta registrada. Falta menos de 1 hora para o fim do turno, e a vaga não foi reaberta.",
    sem_falta_reaberta: "Vaga reaberta, e a posição voltou a ser oferecida. Não conta como falta para o profissional.",
    sem_falta_reaberta_direta:
      "Vaga reaberta, e a posição ficou aberta só para você chamar outra pessoa ou publicar para todos. Não conta como falta para o profissional.",
    sem_falta_sem_reabertura: "Turno encerrado. Não conta como falta para o profissional. Resta menos de 1 hora de turno, e a vaga não foi reaberta.",
    falta_busca_encerrada: "Falta registrada. A casa parou de procurar gente, e o lugar não reabriu.",
    sem_falta_busca_encerrada: "Turno encerrado. Não conta como falta para o profissional. A casa parou de procurar gente, e o lugar não reabriu.",
    // A tela previa reabrir e o servidor não reabriu: pode ter passado da hora, ou outra pessoa da casa parou de procurar.
    falta_nao_reabriu: "Falta registrada. O lugar não reabriu.",
    sem_falta_nao_reabriu: "Turno encerrado. Não conta como falta para o profissional. O lugar não reabriu.",
    sem_codigo: "O check-in foi feito longe do local ou há mais de 15 min. Confirme a presença pelo botão abaixo.",
    aguardando_chegada: "O profissional ainda não registrou a chegada.",
    ja_confirmada: "A presença já está confirmada.",
    codigo_encerrado: "O código não vale mais neste turno. Confirme a presença pelo botão de confirmação manual abaixo.",
    fora_da_janela: "Fora da janela de check-in deste turno.",
    antes_da_tolerancia: "Ainda não passaram 15 minutos do início do turno.",
    situacao_mudou: "A situação deste turno mudou. Atualizamos a tela.",
    nao_encontrado: "Não encontramos este turno.",
    sem_permissao: "Só quem faz parte da casa pode fazer isso.",
    sem_sessao: "Sua sessão terminou. Entre de novo para continuar.",
    indisponivel: "Não deu para falar com o servidor. Tente de novo em instantes.",
  },
  avaliacao: {
    titulo: "Como foi?",
    pergunta: "Chamaria este profissional de novo?",
    sim: "Sim",
    nao: "Não",
    enviar: "Enviar avaliação",
    dica: "Escolha Sim ou Não para avaliar.",
    respondeu: "Resposta da casa:",
    resultado: {
      registrada: "Obrigado. Sua resposta foi registrada.",
      antes_do_fim: "A avaliação abre depois do fim do turno.",
      sem_presenca_verificada: "Só turno com presença confirmada pode ser avaliado.",
      ja_registrada: "A casa já respondeu sobre este turno.",
      conta_suspensa: "Sua conta está suspensa. Por enquanto, não dá para acompanhar turnos.",
      sem_permissao: "Só quem faz parte da casa pode avaliar.",
      indisponivel: "Não deu para enviar agora. Tente de novo em instantes.",
    },
  },
  avisos: {
    perfil_incompativel: "Esta área é de quem contrata. A sua conta é de profissional.",
    conta_suspensa: "Sua conta está suspensa. Por enquanto, não dá para acompanhar turnos.",
    sem_permissao: "Só quem faz parte da casa vê os turnos dela.",
    indisponivel: "Não deu para carregar os turnos agora. Tente de novo em instantes.",
  },
} as const;
