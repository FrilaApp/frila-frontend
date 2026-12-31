import { atalhos } from "./atalhos";

/** Textos de denunciar e bloquear do lado da casa (3.18). As frases seguem as do app (TextosDaSeguranca). */
export const contratanteModeracao = {
  link: atalhos.denunciarProfissional,
  tituloDaAba: "Denunciar ou bloquear · Frila",
  titulo: "Denunciar ou bloquear o profissional",
  emergencia: "Em risco imediato, ligue 190 (Polícia Militar) ou 180 (Central de Atendimento à Mulher)",
  // Texto exato, sempre à vista antes do envio: não mude sem pedir.
  violenciaContraAMulher: "Em situações de violência contra a mulher, inclusive pela internet, ligue 180 (Central de Atendimento à Mulher), grátis, a qualquer hora.",
  ligar190: "Ligar 190 — Polícia Militar",
  ligar180: "Ligar 180 — Central de Atendimento à Mulher",
  motivo: "Motivo da denúncia",
  motivos: { assedio: "Assédio", discriminacao: "Discriminação", risco_seguranca: "Risco à segurança", outro: "Outro (fraude, documento falso…)" },
  relato: "Conte o que aconteceu",
  ajudaDoRelato: "Pelo menos 10 letras. A Equipe Frila lê e responde por e-mail.",
  // Só sem JavaScript, quando o envio falha.
  relatoDeNovo: "Por segurança, o relato não volta para a tela. Escreva de novo antes de enviar.",
  bloquearJunto: "Bloquear este profissional também",
  enviar: "Enviar denúncia",
  soBloquear: "Só bloquear, sem denunciar",
  sobreBloquear:
    "Vocês não voltam a se cruzar em notificações, listas ou candidaturas. O bloqueio vale para todo o estabelecimento e você pode desfazer quando quiser.",
  // Com o aceite do bloqueio ligado no servidor. Texto exato: não mude sem pedir.
  sobreBloquearComAceite:
    "Enquanto o bloqueio durar, vocês não se cruzam em novas vagas, buscas, candidaturas e chamadas. O bloqueio vale para todos os estabelecimentos em que você está na equipe, enquanto você estiver nela. Outra pessoa da equipe também pode desfazer.",
  enviando: "Enviando…",
  // "{protocolo}" é trocado pelo protocolo curto; quando vem `prazo_resposta_ate`, mostra a data do servidor.
  denunciaEnviada: "Denúncia enviada. Protocolo {protocolo}. A Equipe Frila vai analisar.",
  denunciaEnviadaComPrazo: "Denúncia enviada. Protocolo {protocolo}. A Equipe Frila responde por e-mail até {prazo}.",
  // A denúncia foi, e só o bloqueio falhou: vêm logo abaixo de `denunciaEnviada`. Frases finais do Design.
  bloqueioFalhou: {
    indisponivel: "Só o bloqueio não foi confirmado. Tente bloquear de novo.",
    conta_suspensa: "O bloqueio não foi feito, porque a sua conta está suspensa. Fale com o suporte para saber mais.",
    nao_encontrado: "O bloqueio não foi feito, porque este profissional não está mais disponível.",
    sem_sessao: "O bloqueio não foi feito, porque a sua sessão acabou. Entre de novo para bloquear este profissional.",
  },
  // O nome do botão depois da denúncia enviada: "sem denunciar" pareceria desfazê-la.
  bloquearDepois: "Bloquear este profissional",
  bloqueada: "Você bloqueou este profissional.",
  alvoInvalido: "Não deu para saber qual profissional denunciar. Volte e abra pelo turno.",
  denunciaNaoEnviada: "A denúncia não foi enviada, porque este profissional não está mais disponível. Para registrar mesmo assim, escreva ao suporte e conte o que aconteceu.",
  escreverAoSuporte: atalhos.escreverAoSuporte,
  resultado: {
    relato_curto: "Conte com pelo menos 10 letras o que aconteceu.",
    nao_encontrado: "Este profissional não está mais disponível.",
    conta_suspensa: "Sua conta está suspensa. Por enquanto, não dá para fazer isso.",
    indisponivel: "Não deu para enviar agora. Tente de novo em instantes.",
  },
  bloqueados: "Profissionais bloqueados",
  tituloDosBloqueados: "Profissionais bloqueados · Frila",
  nenhumBloqueio: "A casa não bloqueou nenhum profissional.",
  desbloquear: "Desbloquear",
  desbloqueada: "Profissional desbloqueado.",
  voltar: "Voltar aos turnos da casa",
  turnoMarcado: "Este profissional tem um turno confirmado na casa {casa}: {periodo}. Ele continua valendo e acontece normalmente, mesmo com o bloqueio.",
  turnoEmAndamento: "O turno deste profissional na casa {casa} já está em andamento: {periodo}. Ele continua normalmente, mesmo com o bloqueio.",
  maisTurnos: "Outros turnos confirmados depois desses: {n}.",
  comoCancelar:
    "Se não quer um turno que ainda não começou, cancele só este profissional na tela do turno, antes ou depois de bloquear. Os outros confirmados da vaga não mudam.",
  verTurno: "Ver o turno de {periodo}",
  // Quando não deu para ler os turnos a tempo.
  talvezHajaTurno: "Se houver turno confirmado com esta pessoa, ele continua valendo. Veja nos seus turnos.",
  verTurnos: "Ver os turnos",
} as const;
