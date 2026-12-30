import { atalhos } from "./atalhos";

/** "Por que recebo vagas". Fora do catálogo comum: só a tela dela usa. */
// "Por que recebo vagas" (RF27): as frases seguem as do iOS (TextosPorQueReceboVagas, TextosPerfilConta).
export const profissionalPorQueRecebo = {
  tituloDaAba: "Por que recebo vagas · Frila",
  titulo: "Por que recebo vagas",
  link: atalhos.porQueReceboVagas,
  explicacao:
    "Você recebe notificações de vagas da sua função, a até 15 km do seu ponto base, quando o turno inteiro cabe nos horários em que você marcou disponibilidade. Todas as vagas do DF aparecem na lista.",
  secaoFuncao: "Sua função",
  semFuncao: "Nenhuma função cadastrada.",
  secaoHorarios: "Seus horários",
  horariosExplicacao: "A vaga só chega quando o turno inteiro cabe em um destes horários.",
  semHorarios: "Nenhum horário cadastrado. Sem horários, nenhuma vaga chega por notificação.",
  secaoDistancia: "Distância",
  // "{km}" é trocado pela distância.
  distancia: "Até {km} km do seu ponto base.",
  secaoEquipes: "Equipes de confiança",
  equipesExplicacao: "As vagas destes estabelecimentos chegam mesmo além da distância máxima, desde que a função e os horários batam.",
  semEquipes: "Você ainda não faz parte da equipe de confiança de nenhum estabelecimento.",
  // Sair por conta própria: as mesmas frases do app Android (TextosEquipe), com "{nome}" e "{km}" trocados.
  saida: {
    sair: "Sair da equipe",
    rotuloSair: "Sair da equipe de {nome}",
    pergunta: "Sair da equipe de {nome}?",
    efeito: "Você deixa de receber as vagas desta casa além de {km} km. Sem penalidade nem aviso à casa.",
    confirmar: "Sim, sair",
    saindo: "Saindo…",
    saiu: "Você saiu da equipe de confiança.",
    naoEsta: "Você não faz parte da equipe desta casa.",
    falhas: {
      conta_suspensa: "Sua conta está suspensa. Enquanto a suspensão durar, a equipe não muda.",
      so_profissional: "Só profissionais saem da equipe de confiança.",
      indisponivel: "Não foi possível concluir esta ação. Tente novamente.",
    },
  },
  secaoFrequencia: "Frequência",
  // "{minutos}" é trocado pelo intervalo.
  frequencia: "No máximo uma notificação a cada {minutos} minutos.",
  erroCarregar: "Não foi possível carregar seus critérios. Tente novamente.",
  secaoContestar: "Algo não bate?",
  contestarExplicacao:
    "Se você acha que deveria ter recebido uma vaga, peça a revisão. A Equipe Frila responde por e-mail em até 5 dias úteis.",
  rotuloDoRelato: "O que aconteceu",
  dicaDoRelato: "Mínimo de 10 caracteres.",
  enviar: "Enviar pedido",
  enviando: "Enviando pedido…",
  pedidoEnviado: "Pedido de revisão enviado",
  numero: "Número do protocolo",
  enviadoEm: "Enviado em",
  prazo: "Previsão de resposta até",
  mensagemEnviado: "A Equipe Frila vai responder por e-mail dentro do prazo informado.",
  jaAberta:
    "Já existe uma contestação deste despacho. A resposta da Equipe Frila vai por e-mail. Qualquer recurso adicional deve ser enviado por e-mail.",
  resultado: {
    relato_curto: "O relato deve conter pelo menos 10 caracteres.",
    conta_suspensa: "Sua conta está suspensa. Enquanto a suspensão durar, não é possível pedir a revisão.",
    limite: "Muitos pedidos em pouco tempo. Aguarde antes de tentar novamente.",
    indisponivel: "Não foi possível enviar o pedido. Tente novamente.",
  },
};
