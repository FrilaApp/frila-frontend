/**
 * A frase de quando uma leitura falha, uma por assunto. Fica fora do catálogo comum (`pt-BR.ts`), que toda tela baixa.
 */
const naoCarregou = (oQue: string) => `Não deu para carregar ${oQue} agora. Tente de novo em instantes.`;

export const falhaAoLer = {
  turnos: naoCarregou("os turnos"),
  turno: naoCarregou("o turno"),
  candidaturas: naoCarregou("as candidaturas"),
  chamadas: naoCarregou("as chamadas"),
  chamada: naoCarregou("a chamada"),
  perfil: naoCarregou("o seu perfil"),
  preferencias: naoCarregou("as preferências"),
  vaga: naoCarregou("a vaga"),
};
