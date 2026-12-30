import { atalhos } from "./atalhos";

/** Preferências de chamadas diretas. Fora do catálogo comum: só a tela delas usa. */
export const profissionalPreferencias = {
  tituloDaAba: "Preferências de chamadas · Frila",
  titulo: "Preferências de chamadas",
  link: atalhos.preferenciasDeChamadas,
  // Texto 'busca-1' (decisão da Bússola, 17/11/2026): o mesmo do iOS, palavra por palavra. Mudou? Vira 'busca-2'.
  aceitoChamadas: "Aceito chamadas diretas",
  aceitoChamadasExplicacao: "Quem contrata pode te achar na busca e te chamar direto, sem publicar uma vaga.",
  // À parte da frase acima, que tem versão. Muda quando os avisos do navegador passarem a contar para a busca.
  semAparelho: "Por enquanto, só aparece na busca quem usa o app do Frila no iPhone, com as notificações ligadas. Usando só a web, você ainda não aparece.",
  // A web só pede serviço e região ao criar o perfil, e quem está nesta tela já o criou.
  semServicoComPreco: "Para aparecer na busca, falta cadastrar ao menos um serviço com preço. Com o perfil já criado, isso se faz só no app do Frila no iPhone.",
  semRegiao: "Para aparecer na busca, falta marcar as regiões onde você atende. Com o perfil já criado, isso se faz só no app do Frila no iPhone.",
  // Os rótulos abaixo são os do iOS (TextosChamadaDireta.swift).
  deQuemJaTrabalhou: "Receber de quem já trabalhou comigo",
  deQuemJaTrabalhouSubtitulo: "Permite que contratantes onde você já realizou turnos te chamem diretamente.",
  antecedencia: "Antecedência mínima",
  horas: { 2: "2 horas antes", 6: "6 horas antes (padrão)", 24: "24 horas antes", 48: "48 horas antes" },
  pausar: "Pausar novas chamadas",
  pausarAte: "Pausar até",
  avisoChamadasExistentes: "Alterações nas preferências não afetam chamadas que você já recebeu; elas continuam disponíveis até o prazo limite.",
  salvar: "Salvar preferências",
  salvando: "Salvando…",
  salvas: "Preferências atualizadas com sucesso.",
  // Depois de uma recusa: os campos voltam ao gravado, e a pessoa precisa saber que a chave não mudou.
  nadaFoiSalvo: "Nada foi salvo: as chamadas diretas ficaram como estavam.",
  resultado: {
    pausa_no_passado: "Escolha um dia de hoje em diante para a pausa.",
    recurso_desligado: "As chamadas diretas ainda não estão ligadas na web.",
    indisponivel: "Não deu para salvar agora. Tente de novo em instantes.",
  },
  // Tela aberta antes de uma publicação: ela é recarregada, e nada é gravado.
  paginaVelha: "A página ficou velha. Ela foi recarregada e nada foi salvo: confira e salve de novo.",
};
