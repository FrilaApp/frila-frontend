/** Textos do suporte a partir de um turno. As frases seguem as do app (TextosDoSuporte). */
export const suporte = {
  tituloDaAba: "Ajuda no turno · Frila",
  titulo: "Ajuda no turno",
  link: "Ajuda no turno",
  /** Vai junto da recusa de cancelar. Repete o nome do `link`: se um mudar, o outro muda. */
  depoisDaRecusa: 'Se houve um problema, toque em "Ajuda no turno".',
  avisoDoPrazo: "Respondemos o mais breve possível, com triagem em até 5 dias úteis.",
  emergencia: "Em risco imediato, ligue 190 (Polícia Militar) ou 180 (Central de Atendimento à Mulher)",
  ligar190: "Ligar 190 — Polícia Militar",
  ligar180: "Ligar 180 — Central de Atendimento à Mulher",
  motivo: "Motivo do suporte",
  categorias: {
    seguranca: "Risco à segurança ou emergência",
    atraso: "Atraso ou imprevisto no comparecimento",
    endereco: "Problema no local ou atividade",
    conduta: "Dificuldade com check-in ou confirmação",
    outro: "Outro imprevisto ou dúvida",
  },
  comoFunciona: "Registramos o chamado e abrimos o seu e-mail para suporte@frilabr.com com os dados do turno. Você descreve o ocorrido no próprio e-mail.",
  // O hífen U+2011 não deixa o botão partir "e-mail" no meio.
  registrar: "Registrar e escrever o e\u2011mail",
  enviando: "Registrando…",
  protocolo: "Protocolo #{numero} gerado. Prazo de resposta até {prazo}.",
  abrirEmail: "Abrir e-mail de suporte",
  copiar: "Se o e-mail não abrir, copie os dados abaixo e envie de outro aplicativo para suporte@frilabr.com.",
  para: "Para",
  assunto: "Assunto",
  voltar: "Voltar ao turno",
  naoEncontrado: "Não encontramos este turno.",
  resultado: {
    categoria: "Escolha o motivo do suporte.",
    conta_suspensa: "Sua conta está suspensa. Acesse a contestação ou envie um e-mail para suporte@frilabr.com.",
    limite: "Limite de 5 chamados por dia atingido. Em caso de urgência, escreva diretamente para suporte@frilabr.com.",
    nao_encontrado: "Não encontramos este turno.",
    indisponivel: "Não foi possível registrar o chamado. Tente novamente.",
  },
  indisponivel: "Não deu para carregar o turno agora. Tente de novo em instantes.",
} as const;
