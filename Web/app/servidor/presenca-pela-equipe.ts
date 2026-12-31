/**
 * Quem confirmou a presença. Só "equipe_frila" muda a frase; a casa, o campo ausente ou um valor novo ficam na frase
 * neutra, sem dizer quem: a tela nunca atribui à casa o que ela pode não ter feito.
 */
export const confirmadaPelaEquipe = (turno: { checkin_confirmado_por?: string | null }): boolean => turno.checkin_confirmado_por === "equipe_frila";
