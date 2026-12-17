/** Normalização do contrato 0.2.124: não apagar símbolos desconhecidos nem espaços Unicode. */
export function normalizarDocumento(valor: string): string {
  return valor.replace(/[.\-/ ]/g, "").replace(/[a-z]/g, (letra) => letra.toUpperCase());
}

export function formatoDocumentoValido(valor: string, somenteCpf = false): boolean {
  const documento = normalizarDocumento(valor);
  return /^\d{11}$/.test(documento) || (!somenteCpf && /^[0-9A-Z]{12}\d{2}$/.test(documento));
}

export function mascararDocumento(valor: string): string {
  const documento = normalizarDocumento(valor);
  if (/^\d{11}$/.test(documento)) return documento.replace(/^(\d{3})(\d{3})(\d{3})(\d{2})$/, "$1.$2.$3-$4");
  if (/^[0-9A-Z]{12}\d{2}$/.test(documento)) return documento.replace(/^(.{2})(.{3})(.{3})(.{4})(.{2})$/, "$1.$2.$3/$4-$5");
  return valor;
}
