import { naoDisponivel } from "../textos/recusa";
import { useSemRepetir } from "./tentar-de-novo";

// Arquivo à parte: `tentar-de-novo` vai no pacote de toda tela (a tela de erro o usa), e a frase só nas que leem.
/** A frase de uma leitura que falhou. A que manda tentar de novo dá lugar a outra quando repetir não muda nada. */
export function FraseDeFalha({ frase }: { frase: string }) {
  return useSemRepetir() && /de novo|novamente/i.test(frase) ? naoDisponivel : frase;
}
