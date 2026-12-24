/** Textos da página da conta (2.11): exportar os próprios dados e excluir a conta. As frases seguem as do app. */
/** Vale para o envio direto e para a volta da Apple. */
const NAO_CONFIRMADA = "Não deu para confirmar se a sua conta foi excluída. Espere um minuto e tente de novo: se ela já tiver sido excluída, você volta para a tela de entrada.";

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
    anonimizacao: "Seus dados pessoais cadastrados serão anonimizados definitivamente.",
    turnos: "Os turnos futuros do profissional são cancelados sem falta. Para contratantes, o cancelamento ocorre quando a conta é o único membro do estabelecimento. Turnos em andamento seguem até o fim.",
    prazo: "O prazo para a exclusão completa das cópias de backup é de até 15 dias.",
    confirmacao: "Estou ciente das consequências e confirmo a exclusão definitiva da minha conta",
    botao: "Excluir minha conta definitivamente",
    excluindo: "Excluindo conta…",
    passaPelaApple: "Como a sua conta usa o Entrar com a Apple, antes de excluir você confirma na Apple. Assim o Frila pede o fim do acesso à sua Conta Apple.",
    tentarComApple: "Tentar de novo com a Apple",
    excluirMesmoAssim: "Excluir mesmo assim",
    semApple: "Se excluir sem confirmar na Apple, o Frila pode continuar na lista do Entrar com a Apple. Você pode removê-lo nos ajustes da sua Conta Apple.",
    sessaoMudou: "Nada foi excluído: a conta ou a sessão neste navegador mudou depois que esta tela foi aberta. Confira e confirme de novo.",
    janelaDaAppleFechou: "Se a janela da Apple fechou sem você confirmar, sua conta NÃO foi excluída. Você pode tentar de novo.",
    voltaDaApple: {
      cancelada: "Você cancelou a confirmação na Apple. Sua conta não foi excluída.",
      falhou: "A confirmação na Apple não foi concluída. Sua conta não foi excluída.",
      indisponivel: "Não foi possível concluir a exclusão da conta. Tente novamente.",
      nao_confirmada: NAO_CONFIRMADA,
      administrador_unico: "Você é o único administrador deste estabelecimento. Não é possível excluir a conta enquanto houver outros membros.",
    },
    erros: {
      sem_confirmacao: "Para excluir, marque que está ciente das consequências.",
      administrador_unico: "Você é o único administrador deste estabelecimento. Não é possível excluir a conta enquanto houver outros membros.",
      indisponivel: "Não foi possível concluir a exclusão da conta. Tente novamente.",
      nao_confirmada: NAO_CONFIRMADA,
    },
  },
} as const;
