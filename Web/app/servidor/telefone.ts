// DDDs: Anatel, Códigos Nacionais (lista oficial).
// https://www.anatel.gov.br/Portal/verificaDocumentos/documento.asp?documentoPath=telefonia_fixa%2Fstfc%2Fcod_prestadoras%2Flista_csp_codigos_nacionais.pdf&numeroPublicacao=141766&filtro=1
const ddds = new Set([
  11, 12, 13, 14, 15, 16, 17, 18, 19, 21, 22, 24,
  27, 28, 31, 32, 33, 34, 35, 37, 38, 41, 42, 43,
  44, 45, 46, 47, 48, 49, 51, 53, 54, 55, 61, 62,
  63, 64, 65, 66, 67, 68, 69, 71, 73, 74, 75, 77,
  79, 81, 82, 83, 84, 85, 86, 87, 88, 89, 91, 92,
  93, 94, 95, 96, 97, 98, 99,
]);

/**
 * Converte o telefone digitado (com ou sem +55, com qualquer pontuação) para o formato do contrato (E.164).
 * Preserva fixo (8 dígitos, inicial 2–5) e celular (9 dígitos, inicial 9). Não comprova titularidade.
 */
export function telefoneParaE164(digitado: string): string | null {
  let digitos = digitado.replace(/\D/g, "");
  if (digitado.trim().startsWith("+") && !digitos.startsWith("55")) {
    return /^[1-9][0-9]{7,14}$/.test(digitos) && !/^(.)\1+$/.test(digitos) ? `+${digitos}` : null;
  }
  // Zero antes do DDD ("061 9...").
  if ((digitos.length === 11 || digitos.length === 12) && digitos.startsWith("0")) {
    digitos = digitos.slice(1);
  }
  // Código do país. Só com 12 ou 13 dígitos, para não confundir com o DDD 55.
  if ((digitos.length === 12 || digitos.length === 13) && digitos.startsWith("55")) {
    digitos = digitos.slice(2);
  }
  if (!/^[1-9][0-9]{9,10}$/.test(digitos)) {
    return null;
  }
  const numero = digitos.slice(2);
  if (!ddds.has(Number(digitos.slice(0, 2))) || /^(.)\1+$/.test(numero)) return null;
  if (!(numero.length === 9 ? /^9[0-9]{8}$/ : /^[2-5][0-9]{7}$/).test(numero)) return null;
  return `+55${digitos}`;
}
