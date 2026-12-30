import { atalhos } from "./atalhos";

/** A tela da foto de perfil. Fora do catálogo comum: só ela usa. */
// Foto de perfil: as frases do iPhone (TextosFotoDePerfil).
export const profissionalFoto = {
  link: atalhos.fotoDePerfil,
  tituloDaAba: "Foto de perfil · Frila",
  titulo: "Foto de perfil",
  explicacao:
    "Use uma foto sua, com o rosto visível, sem texto nem dados pessoais. Ela só aparece para quem tem vínculo com você, depois de aprovada.",
  descricaoDaImagem: "Sua foto de perfil",
  semFoto: "Você ainda não tem foto de perfil.",
  anteriorVale: "A foto acima continua valendo até a nova ser aprovada.",
  estado: {
    enviando: { titulo: "Enviando sua foto", texto: "Aguarde um instante." },
    em_analise: {
      titulo: "Foto em análise",
      texto: "Estamos conferindo sua foto. Ela só aparece para outras pessoas depois de aprovada.",
    },
    aprovada: { titulo: "Foto publicada", texto: "Quem tem vínculo com você vê esta foto no seu perfil." },
    recusada: { titulo: "Foto não publicada", texto: "Essa foto não foi aprovada." },
    nao_publicada: { titulo: "Foto não publicada", texto: "Não conseguimos analisar sua foto agora." },
    ocultada: { titulo: "Foto oculta", texto: "Sua foto foi ocultada depois de denúncias." },
  },
  motivos: {
    foto_inadequada: "Use uma foto sua, com o rosto visível.",
    texto_ou_dado_pessoal: "Use uma foto sem texto, telefone, Pix, QR code ou documento.",
    nao_e_pessoa_ou_servico: "A foto precisa mostrar você. Logos, desenhos e paisagens não servem como foto de perfil.",
    nao_analisada: "Não conseguimos analisar agora. Tente de novo.",
  },
  pedirNovaAnalise: "Pedir nova análise",
  pedindoNovaAnalise: "Pedindo…",
  novaAnalisePedida: "Nova análise pedida.",
  // Só com o botão à vista; o iPhone diz o mesmo.
  naoPublicadaComNovaAnalise: "Não conseguimos analisar sua foto agora. Peça uma nova análise ou tente outra foto.",
  // Sem o botão (já pedida, ou o arquivo saiu), o caminho é o suporte. Não promete revisão por pessoa (contrato 0.2.54).
  falarComSuporte: "Se achar que houve engano, escreva para suporte@frilabr.com.",
  guardada: "Foto guardada",
  recursoDesligadoComFoto:
    "Fotos de perfil estão indisponíveis por enquanto. Sua foto fica guardada, e você pode removê-la quando quiser.",
  envioIndisponivel: "Por enquanto, não dá para enviar foto pela web.",
  escolher: "Escolher foto",
  trocar: "Trocar foto",
  enviar: "Enviar foto",
  preparando: "Preparando a foto…",
  enviando: "Enviando a foto…",
  semJavaScript: "Para enviar uma foto, ative o JavaScript do navegador.",
  remover: "Remover foto",
  perguntaRemover: "Remover sua foto?",
  efeitoRemover: "Ela deixa de aparecer na hora.",
  outraDepois: "Você pode enviar outra quando quiser.",
  confirmarRemover: "Sim, remover",
  removendo: "Removendo…",
  enviada: "Foto enviada. Ela está em análise.",
  removida: "Foto removida.",
  removidaComOutra: "A foto que você viu foi removida. Há uma mais nova, que continua.",
  falhas: {
    sem_arquivo: "Escolha uma foto antes de enviar.",
    nao_e_imagem: "Não conseguimos abrir essa foto. Tente outra.",
    nao_e_jpeg: "Esse arquivo não é uma foto que dá para enviar. Escolha outra.",
    grande: "Essa foto é grande demais. Escolha outra.",
    metadados: "Essa foto ainda leva dados escondidos, como a localização, e não foi enviada. Tente outra foto.",
    dimensoes: "Essa foto passou do tamanho máximo e não foi enviada. Tente outra foto.",
    recusada_pelo_servidor: "Essa foto não pôde ser enviada. Tente outra foto.",
    nao_cabe: "Não dá mais para pedir nova análise dessa foto.",
    mudou: "Sua foto mudou desde que esta tela abriu. Nada foi pedido: confira a foto antes de pedir a análise.",
    recurso_desligado: "Fotos de perfil estão indisponíveis por enquanto. Quando voltarem, você poderá enviar a sua.",
    envio_indisponivel: "Por enquanto, não dá para enviar foto pela web.",
    nao_gravada: "A foto não foi gravada. Escolha a foto de novo.",
    conta_suspensa: "Sua conta está suspensa. Enquanto a suspensão durar, não é possível mudar a foto.",
    sem_rede: "Sem conexão. Verifique sua internet e tente novamente.",
    indisponivel: "Não foi possível concluir agora. Tente novamente em instantes.",
  },
};
