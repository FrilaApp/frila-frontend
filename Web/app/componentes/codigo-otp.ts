/** Utilitários puros para campos de código OTP de 6 dígitos (mantidos fora de `passo-codigo-otp.tsx` para não puxar o componente inteiro para rotas que só validam o campo). */
export function normalizarCodigoOtp(valor: string): string {
  return valor.replace(/\D/g, "").slice(0, 6);
}

/** Com os 6 números no campo, mais um dígito no meio empurraria o último para fora. Trocar um trecho selecionado pode. */
export function digitoSobrando(campo: Pick<HTMLInputElement, "value" | "selectionStart" | "selectionEnd">, digitado: string): boolean {
  return /^\d$/.test(digitado) && campo.selectionStart === campo.selectionEnd && campo.value.replace(/\D/g, "").length >= 6;
}
