import { describe, expect, it, vi } from "vitest";
import { validarNascimento } from "~/servidor/nascimento";

describe("nascimento no cadastro — idade civil em São Paulo", () => {
  const hoje = "2026-12-03";
  it.each(["2008-12-03", "1926-12-03", "1925-12-04", "1996-02-29"])("aceita %s", (data) => {
    expect(validarNascimento(data, hoje)).toBeNull();
  });
  it.each(["1000-01-01", "1925-12-03", "2026-12-04", "2026-02-29", "1995-04-31", "0000-01-01", "1995-1-01", "infinity"])("recusa %s", (data) => {
    expect(validarNascimento(data, hoje)).toBe("invalido");
  });
  it("usa a data de São Paulo mesmo depois da meia-noite UTC", () => {
    vi.useFakeTimers();
    try {
      vi.setSystemTime(new Date("2026-12-04T01:00:00Z"));
      expect(validarNascimento("2008-12-04")).toBe("menor_de_idade");
      vi.setSystemTime(new Date("2026-12-04T03:00:00Z"));
      expect(validarNascimento("2008-12-04")).toBeNull();
    } finally { vi.useRealTimers(); }
  });
  it("preserva a recusa de menor e o aniversário de 29/02 em 01/03", () => {
    expect(validarNascimento("2008-12-04", hoje)).toBe("menor_de_idade");
    expect(validarNascimento("2008-02-29", "2026-02-28")).toBe("menor_de_idade");
    expect(validarNascimento("2008-02-29", "2026-03-01")).toBeNull();
    expect(validarNascimento("1924-02-29", "2025-02-28")).toBeNull();
    expect(validarNascimento("1924-02-29", "2025-03-01")).toBe("invalido");
  });
});
