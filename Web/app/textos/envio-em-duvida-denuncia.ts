/** A chave contra envio repetido nasce com a tela: só vale enquanto este formulário está aberto, e a frase diz isso. */
const SO_NESTA_TELA = "Envie de novo por esta tela, sem sair nem recarregar: assim a denúncia não duplica. Se você já saiu, pode enviar outra vez mesmo assim: a equipe junta as duas.";

/** Onde conferir, na denúncia e nos bloqueios. "{lista}" é o nome da lista de bloqueados daquele lado. */
export const duvidaNaDenuncia = {
  denuncia: `Não dá para saber daqui se a denúncia foi. ${SO_NESTA_TELA}`,
  denunciaEBloqueio: `Não dá para saber daqui se a denúncia e o bloqueio foram. ${SO_NESTA_TELA} Depois, confira o bloqueio em {lista}.`,
  mudou: "Você mudou a denúncia. Ela vai como uma denúncia nova, e a primeira continua valendo se tiver chegado.",
  confiraOBloqueio: "Depois, confira o bloqueio em {lista}.",
  bloqueio: "Não dá para saber daqui se o bloqueio foi feito. Confira em {lista} antes de contar com ele.",
  listaDepoisDeBloquear: "Atualize a lista para conferir se o bloqueio foi feito.",
  listaDepoisDeDesbloquear: "Atualize a lista para conferir se o desbloqueio foi feito.",
  atualizarLista: "Atualizar a lista",
  naoConfirmado: "Não confirmado",
};
