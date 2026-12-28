/**
 * A página pública de quem não tem conta, com os textos aprovados: não se reescrevem. Motivos, idade, aviso de pouca gente,
 * o recibo do "Sim" e o que diz que o relato não volta já existem nas telas de denúncia e vêm de lá.
 */
export const denunciaSemConta = {
  tituloDaAba: "Denunciar imagem íntima ou violência contra a mulher · Frila",
  titulo: "Denunciar imagem íntima ou violência contra a mulher",
  intro: "Não precisa ter conta. Vale para imagem ou texto íntimo e para violência contra a mulher.",
  motivo: "O que aconteceu?",
  ajudaDoConteudo: 'Se não souber, marque "Não sei" ou deixe em branco.',
  naoSei: "Não sei",
  // Só nesta página, que vale para os dois motivos: "pessoa exposta" não serve para violência.
  papeis: { vitima: "É sobre mim", representante: "Represento a pessoa", outra_pessoa: "Outra pessoa" },
  nome: "Seu nome",
  ajudaDoNome: "Não contamos a quem publicou quem fez a denúncia.",
  email: "Seu e-mail",
  ajudaDoEmail: "A resposta vai para ele.",
  perfilTipo: "De quem é o perfil? (opcional)",
  perfis: { profissional: "De uma pessoa", estabelecimento: "De um estabelecimento" },
  perfilNome: "Nome do perfil no Frila (opcional)",
  ajudaDoPerfilNome: "Como aparece no perfil. Se não souber o nome nem tiver o link, conte abaixo o que lembrar.",
  regiao: "Região administrativa (opcional)",
  link: "Link da vaga (opcional)",
  relato: "Conte o que aconteceu",
  ajudaDoRelato: "De 10 a 2.000 caracteres. Se não tiver o nome nem o link, diga onde e quando viu e de quem é o conteúdo.",
  enviar: "Enviar",
  enviando: "Enviando…",
  // Termina no link da Política.
  usoDosDados:
    "Usamos o seu nome, e-mail, relato e endereço de internet (IP) para analisar o aviso, responder a você e evitar abuso. O IP fica guardado por 6 meses. O nome, o e-mail e o relato, por 12 meses depois da decisão. Esses prazos só aumentam em três casos: até a equipe analisar a suspeita de que o conteúdo mostra alguém com menos de 18 anos e, quando for o caso, comunicar à autoridade; por 6 meses depois dessa comunicação, ou até a autoridade validar o que recebeu, o que acontecer por último; ou se a lei ou uma autoridade exigir. Quem publicou não fica sabendo quem avisou, salvo se a lei ou uma autoridade obrigar. Veja os seus direitos na",
  politica: "Política de Privacidade",
  confira: "Confira os campos marcados. Nada foi enviado.",
  erros: {
    falta: "Preencha este campo.",
    escolha: "Escolha uma opção.",
    curto: "Escreva pelo menos {n} caracteres.",
    longo: "Use no máximo {n} caracteres.",
    email: "Confira o e-mail.",
    invalido: "Confira este campo.",
  },
  falha: "Tente de novo. Se não der, escreva para suporte@frilabr.com, sem mandar a imagem. Em perigo, ligue 190. Para violência contra a mulher, ligue 180, a qualquer hora.",
  // Igual para todos: nunca diz se o conteúdo foi achado, nem que a equipe já foi avisada.
  recibo: "Recebemos o seu aviso, protocolo {protocolo}. Anote este número agora, porque o recibo por e-mail pode não chegar. Uma pessoa da equipe vai olhar com prioridade, nos prazos das Regras da Comunidade. A resposta, ou o pedido de algum dado que faltar, vai para o seu e-mail. Para saber do caso, escreva para suporte@frilabr.com com este número, sem mandar a imagem.",
  // Com "Sim" na idade: igual em todo aviso, e sem prometer resposta. O de quem tem conta é `denunciaUrgente.comSim`.
  reciboComSim: "Recebemos o seu aviso, protocolo {protocolo}. Anote este número agora, porque o recibo por e-mail pode não chegar. Não salve, não copie e não envie a imagem a ninguém, nem a nós. Se houver perigo agora, ligue 190. Para denunciar às autoridades, ligue 100 (Disque 100), grátis, a qualquer hora. Uma pessoa da equipe vai olhar com prioridade, nos prazos das Regras da Comunidade. Se faltar algum dado, pedimos pelo seu e-mail. Para saber do caso, escreva para suporte@frilabr.com com este número, sem mandar a imagem.",
};
