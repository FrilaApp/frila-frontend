/** Textos das chamadas da casa (3.8: acompanhar, cancelar, publicar para todos). As frases seguem as do app. */
import { atalhos } from "./atalhos";
import { SEM_ENDERECO_OU_RESPONSAVEL } from "./vaga-sem-endereco";

export const contratanteChamadas = {
  tituloDaAba: "Chamadas enviadas · Frila",
  titulo: "Chamadas enviadas",
  abrir: atalhos.chamadasEnviadas,
  vazio: "Nenhuma chamada desta casa ainda.",
  estado: {
    aberta: "Aguardando resposta",
    aceita: "Aceita",
    recusada: "Recusada",
    expirada: "Expirada",
    cancelada: "Cancelada",
    encerrada: "Encerrada",
  },
  respondaAte: "Resposta até {quando}",
  motivo: "Motivo: {motivo}",
  motivos: { agenda: "Conflito de agenda", distancia: "Distância", valor: "Valor", tipo_de_servico: "Tipo de serviço", outro: "Outro" },
  cancelar: "Cancelar chamada",
  efeitoDoCancelar: "Se você cancelar, o profissional não poderá mais aceitar esta chamada.",
  cancelando: "Cancelando…",
  cancelada: "Chamada cancelada com sucesso.",
  publicar: "Publicar para todos",
  efeitoDoPublicar: "Se você publicar, vira uma vaga aberta para todos, com os mesmos termos, e as chamadas abertas deste trabalho se encerram.",
  publicando: "Publicando…",
  publicada: "Vaga aberta para todos os profissionais da região.",
  chamarOutra: "Chamar outra pessoa",
  // Nome do link para o leitor de tela: há um por vaga.
  chamarOutraPara: "Chamar outra pessoa para {vaga}",
  verMais: "Ver mais chamadas",
  voltar: "Voltar ao painel",
  erros: {
    indisponivel_agora: "Esta chamada já não está aberta. Recarregue a página.",
    vaga_encerrada: "Este trabalho já foi preenchido, cancelado ou começou. Publique uma vaga nova.",
    selecao_sem_antecedencia: "O modo seleção precisa de mais de 24 horas até o início.",
    recurso_desligado: "A chamada direta está indisponível no momento.",
    conta_suspensa: "Sua conta está suspensa e não pode mexer nas chamadas agora.",
    sem_permissao: "Você não faz mais parte desta casa.",
    nao_encontrada: "Esta chamada não está mais disponível.",
    indisponivel: "Não foi possível concluir esta ação. Tente novamente.",
    sem_endereco_ou_responsavel: SEM_ENDERECO_OU_RESPONSAVEL,
    carregar: atalhos.carregarChamadas,
  },
} as const;
