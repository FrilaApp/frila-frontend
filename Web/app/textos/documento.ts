export const documento = {
  loginCorpo: "Digite seu CPF/CNPJ ou e-mail e a senha da sua conta.",
  identificador: "CPF/CNPJ ou e-mail",
  codigoEnviado: "Enviamos um código ao e-mail da sua conta.",
  cpf: "CPF (obrigatório para profissional)",
  tituloDaAba: "Informe seu documento · Frila",
  titulo: "Informe seu documento",
  corpo: "Precisamos do documento da sua conta para continuar. Profissional informa CPF; contratante pode informar CPF ou CNPJ.",
  /** Apoio do contratante (CPF dele, CNPJ da casa que vai cadastrar, ou CPF pessoal se foi convidado). */
  corpoContratante: "Informe seu CPF. Se você vai cadastrar uma casa, pode informar o CNPJ dela. Se foi convidado para uma casa, use o seu CPF.",
  campo: "CPF ou CNPJ",
  salvar: "Salvar e continuar",
  salvando: "Salvando…",
  sair: "Sair da conta",
  excluir: "Excluir conta",
  suporte: "Falar com o suporte",
  avisoEmail: "Se mais de uma conta usa este documento, entre com o e-mail",
  /** 409 `documento_ja_em_uso` na tela obrigatória. O `erros.documento_ja_em_uso` abaixo segue no cadastro. */
  emUso: {
    profissional: "Este documento já está em uso. Se acha que é engano, fale com suporte@frilabr.com.",
    contratante: "Este documento já está em uso. Se você foi convidado para uma casa, informe o seu CPF pessoal. Se acha que é engano, fale com suporte@frilabr.com.",
  },
  erros: {
    documento_invalido: "Confira o documento informado e tente novamente.",
    documento_ja_em_uso: "Este documento já está em uso. Fale com o suporte para resolver.",
    documento_ja_informado: "Sua conta já tem um documento. Fale com o suporte se precisar corrigir.",
    perfil_incompativel: "Seu perfil não permite informar este documento. Fale com o suporte.",
    nao_encontrado: "Sua conta ainda não está cadastrada.",
    limite_excedido: "Você tentou muitas vezes. Espere uma hora e tente de novo.",
    indisponivel: "Não foi possível salvar o documento agora. Tente novamente.",
  },
} as const;
