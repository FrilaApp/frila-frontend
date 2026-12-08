/** Regra civil do cadastro: 18–100 anos completos; 29/02 completa anos em 01/03. */
function hojeEmSaoPaulo(): string {
  const partes = new Intl.DateTimeFormat("en-CA", {
    timeZone: "America/Sao_Paulo", year: "numeric", month: "2-digit", day: "2-digit",
  }).formatToParts(new Date());
  return ["year", "month", "day"].map((tipo) => partes.find((p) => p.type === tipo)?.value ?? "").join("-");
}

export function validarNascimento(nascimento: string, hoje = hojeEmSaoPaulo()): "invalido" | "menor_de_idade" | null {
  if (!/^[0-9]{4}-[0-9]{2}-[0-9]{2}$/.test(nascimento)) return "invalido";
  const ano = Number(nascimento.slice(0, 4));
  const mes = Number(nascimento.slice(5, 7));
  const dia = Number(nascimento.slice(8, 10));
  const bissexto = ano % 4 === 0 && (ano % 100 !== 0 || ano % 400 === 0);
  const dias = [31, bissexto ? 29 : 28, 31, 30, 31, 30, 31, 31, 30, 31, 30, 31];
  const limiteDoMes = dias[mes - 1] ?? 0;
  if (ano < 1 || dia < 1 || dia > limiteDoMes || nascimento > hoje) return "invalido";
  const idade = Number(hoje.slice(0, 4)) - ano - (hoje.slice(5) < nascimento.slice(5) ? 1 : 0);
  if (idade > 100) return "invalido";
  return idade < 18 ? "menor_de_idade" : null;
}
