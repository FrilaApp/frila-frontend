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
  bloqueios: naoCarregou("os bloqueios"),
  vaga: naoCarregou("a vaga"),
  // A configuração não foi lida: não se sabe se o recurso está ligado, e a tela não afirma nem um nem outro.
  opcoesDaFoto: "Não deu para conferir as opções da sua foto agora.",
  cancelarTurno: "Não deu para conferir se dá para cancelar este turno agora.",
  casasDoRelatorio: "Não deu para conferir as suas casas agora.",
};
