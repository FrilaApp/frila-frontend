/** Textos da página da conta (2.11): exportar os próprios dados e excluir a conta. As frases seguem as do app. */
/** Vale para o envio direto e para a volta da Apple. */
const NAO_CONFIRMADA = "Não deu para confirmar se a sua conta foi excluída. Espere um minuto e tente de novo: se ela já tiver sido excluída, você volta para a tela de entrada.";
const ADMINISTRADOR_UNICO = "Você é o único administrador de um estabelecimento com outros membros. Torne outra pessoa administradora ou retire os outros membros e tente de novo. Se não conseguir, escreva para suporte@frilabr.com.";

export const contaDados = {
  tituloDaAba: "Minha conta · Frila",
  titulo: "Minha conta",
  abrir: "Minha conta: meus dados e exclusão",
  voltar: "Voltar ao início",
  dispositivos: {
    titulo: "Dispositivos conectados",
    corpo: "Encerre todas as sessões ativas e revogue os dispositivos lembrados por 30 dias em todos os aparelhos.",
    botao: "Sair de todos os dispositivos",
    encerrando: "Encerrando sessões…",
    erros: {
      limite: "Muitas tentativas em pouco tempo. Aguarde alguns minutos e tente de novo.",
      indisponivel: "Não foi possível encerrar os dispositivos agora. Tente de novo em instantes.",
    },
  },
  ajuda: "Ajuda e documentos",
  // Vai só no nome acessível, depois do texto do link.
  abreEmOutraAba: "abre em outra aba",
  exportar: {
    titulo: "Exportar meus dados",
    corpo: "Baixe um arquivo com os dados que você deu ao Frila e o que o Frila registrou sobre você. As avaliações recebidas vêm sem o autor.",
    botao: "Baixar meus dados",
    semConta: "Sua conta ainda não tem dados para exportar.",
    falhou: "Não foi possível exportar agora. Tente de novo em instantes.",
  },
  excluir: {
    titulo: "Excluir conta",
    aviso: "Atenção: a exclusão da sua conta é permanente e não poderá ser desfeita.",
    oQueAcontece: "O que acontece ao excluir sua conta:",
    anonimizacao:
      'Seu acesso e seu e-mail são apagados na hora, e seu nome vira "Conta encerrada". Depois de 15 dias, na rotina diária seguinte, saem a foto e o resto do perfil. Turnos, avaliações, dados do estabelecimento e alguns registros ficam: veja a seção 6 da Política de Privacidade.',
    turnos:
      "Os turnos futuros do profissional são cancelados, sem contar como falta. Para quem contrata, as vagas abertas e os turnos futuros são cancelados quando a conta é a única com acesso ao estabelecimento. Turnos em andamento seguem até o fim.",
    prazo: "As cópias de segurança são cifradas. Seus dados saem do armazenamento externo em 14 dias e, do computador da equipe, quando as cópias que ainda os têm forem trocadas pelas mais novas.",
    confirmacao: "Estou ciente das consequências e confirmo a exclusão definitiva da minha conta",
    botao: "Excluir minha conta definitivamente",
    excluindo: "Excluindo conta…",
    passaPelaApple: "Como a sua conta usa o Iniciar sessão com a Apple, antes de excluir você confirma na Apple. Assim o Frila pede o fim do acesso à sua Conta Apple.",
    tentarComApple: "Tentar de novo com a Apple",
    excluirMesmoAssim: "Excluir mesmo assim",
    semApple:
      "Se excluir sem confirmar na Apple, o Frila pode continuar na lista do Iniciar sessão com a Apple. Para tirar, no iPhone: Ajustes, seu nome, Iniciar sessão com a Apple. No navegador: account.apple.com, Início de sessão e segurança, Iniciar sessão com a Apple.",
    sessaoMudou: "Esta conta não foi excluída: a conta ou a sessão neste navegador mudou depois que esta tela foi aberta. Confira e confirme de novo.",
    janelaDaAppleFechou: "Se a janela da Apple fechou sem você confirmar, sua conta NÃO foi excluída. Você pode tentar de novo.",
    voltaDaApple: {
      cancelada: "Você cancelou a confirmação na Apple. Sua conta não foi excluída.",
      falhou: "A confirmação na Apple não foi concluída. Sua conta não foi excluída.",
      indisponivel: "Não foi possível concluir a exclusão da conta. Tente novamente.",
      nao_confirmada: NAO_CONFIRMADA,
      administrador_unico: ADMINISTRADOR_UNICO,
    },
    erros: {
      sem_confirmacao: "Para excluir, marque que está ciente das consequências.",
      administrador_unico: ADMINISTRADOR_UNICO,
      indisponivel: "Não foi possível concluir a exclusão da conta. Tente novamente.",
      nao_confirmada: NAO_CONFIRMADA,
    },
  },
} as const;
