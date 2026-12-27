/**
 * A página pública de quem não tem conta. Motivos, "quem é você", idade, aviso de pouca gente, o recibo do "Sim" e o que
 * diz que o relato não volta já existem nas telas de denúncia; o que está aqui é o que falta, o mais curto que serve.
 */
export const denunciaSemConta = {
  tituloDaAba: "Denunciar imagem íntima · Frila",
  titulo: "Denunciar imagem íntima",
  intro: "Não precisa ter conta. Vale para imagem ou texto íntimo e para violência contra a mulher.",
  motivo: "O que aconteceu?",
  ajudaDoConteudo: "Se não souber, pode deixar sem marcar.",
  nome: "Seu nome",
  email: "Seu e-mail",
  ajudaDoEmail: "A resposta vai para ele.",
  perfilTipo: "De quem é o perfil? (opcional)",
  perfis: { profissional: "De uma pessoa", estabelecimento: "De um estabelecimento" },
  perfilNome: "Nome no Frila",
  ajudaDoPerfilNome: "Como aparece no perfil. Preencha este campo ou o link.",
  regiao: "Região administrativa (opcional)",
  link: "Link da vaga (opcional)",
  relato: "Conte o que aconteceu",
  ajudaDoRelato: "De 10 a 2.000 caracteres.",
  enviar: "Enviar",
  enviando: "Enviando…",
  usoDosDados: "Usamos estes dados para tratar o seu aviso.",
  politica: "Política de Privacidade",
  confira: "Confira os campos marcados. Nada foi enviado.",
  erros: {
    falta: "Preencha este campo.",
    escolha: "Escolha uma opção.",
    curto: "Escreva pelo menos {n} caracteres.",
    longo: "Use no máximo {n} caracteres.",
    email: "Confira o e-mail.",
    nomeOuLink: "Preencha o nome no Frila ou o link.",
    invalido: "Confira este campo.",
  },
  falha: "Tente de novo. Se não der, ligue 180 ou 190, ou escreva para suporte@frilabr.com.",
  // Do e-mail aprovado (o recibo), que aqui serve a todos: nunca diz se o conteúdo foi achado.
  recibo: "Recebemos o seu aviso, protocolo {protocolo}. Uma pessoa da equipe vai olhar com prioridade. Guarde este número.",
};
