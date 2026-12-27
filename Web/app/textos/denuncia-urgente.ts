/**
 * Imagem íntima e violência contra a mulher na tela de denúncia. Motivos, perguntas, o aviso de pouca gente e a tela do
 * "Sim" são os aprovados em frila-docs (arquitetura/desenho-denuncia-urgente.md e juridico/textos-da-denuncia-urgente.md):
 * não mude sem pedir. As frases de depois do envio são as do e-mail aprovado (T11), sem o "Acompanhe aqui", que ainda
 * não tem página. Os rótulos das opções de conteúdo e de "Quem é você" não estão nos documentos.
 */
export const denunciaUrgente = {
  motivos: { conteudo_intimo: "Imagem ou texto íntimo sem autorização", violencia_mulher: "Violência contra a mulher" },
  oQue: "O que você está denunciando?",
  conteudos: {
    foto_perfil: "A foto de perfil",
    texto_perfil: "O texto do perfil",
    texto_vaga: "O texto da vaga",
    recado_chamada: "O recado da chamada",
    motivo_cancelamento: "O motivo do cancelamento",
    nome: "O nome",
    nenhum: "Não é algo publicado no Frila",
  },
  quemE: "Quem é você neste caso?",
  papeisNoIntimo: { vitima: "Sou a pessoa exposta", representante: "Represento a pessoa exposta", outra_pessoa: "Outra pessoa" },
  sobreVoce: "Este conteúdo é sobre você?",
  papeisNaViolencia: { vitima: "Sim", representante: "Represento a pessoa", outra_pessoa: "Não" },
  comoRepresenta: "Como você representa essa pessoa?",
  representacoes: { advogado: "Advogado", autoridade: "Autoridade", responsavel_legal: "Responsável legal", pessoa_autorizada: "Pessoa autorizada por ela" },
  idade: "A pessoa que aparece no conteúdo parece ter menos de 18 anos?",
  ajudaDaIdade: "Na dúvida, escolha “Não sei”. Isso não atrasa a denúncia.",
  idades: { sim: "Sim", nao: "Não", nao_sei: "Não sei" },
  poucaGente: "Pouca gente leu este texto. Não contamos quem avisou, mas quem escreveu pode desconfiar. Em perigo, ligue 190.",
  faltamTitulo: "Falta responder uma pergunta. Nada foi enviado.",
  faltam: {
    conteudo: "Escolha o que você está denunciando.",
    papel: "Diga quem é você neste caso.",
    representacao: "Diga como você representa essa pessoa.",
  },
  // "{protocolo}" é o protocolo curto e "{horas}", o prazo que o servidor deu.
  saiuDoAr: "Recebemos a sua denúncia, protocolo {protocolo}. O conteúdo já saiu do ar, e uma pessoa da equipe decide em até {horas} horas. Não contamos a quem publicou quem fez a denúncia.",
  aEquipeFoiAvisada: "Recebemos a sua denúncia, protocolo {protocolo}. A equipe já foi avisada e responde em até {horas} horas. Não contamos a quem publicou quem fez a denúncia.",
  emPerigo: "Em perigo, ligue 190. Para violência contra a mulher, ligue 180, a qualquer hora.",
  // A tela de quem respondeu "Sim" à idade. "{situacao}" é uma das duas frases abaixo.
  comSim:
    "Recebemos o seu aviso, protocolo {protocolo}. {situacao} Uma pessoa da equipe vai olhar com prioridade. Não salve, não copie e não envie a imagem a ninguém, nem a nós. Se houver perigo agora, ligue 190. Para denunciar às autoridades, ligue 100 (Disque 100), grátis, a qualquer hora. Guarde o número do protocolo.",
  oConteudoSaiu: "O conteúdo já saiu do ar.",
  aEquipeJaSabe: "A equipe já foi avisada.",
};
