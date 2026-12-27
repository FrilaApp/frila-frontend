/** Os ícones da área, no mesmo traço da caixa de erro. Sempre ao lado de texto. */
const DESENHOS = {
  alerta: "M12 3.5 2.5 20.5h19Z M12 10v4.5 M12 17.5h.01",
  relogio: "M12 3a9 9 0 1 0 0 18 9 9 0 0 0 0-18Z M12 7.5V12l3 2",
  cadeado: "M6 11h12v9H6Z M8.5 11V7.5a3.5 3.5 0 0 1 7 0V11",
  ok: "M12 3a9 9 0 1 0 0 18 9 9 0 0 0 0-18Z M8 12.5l2.5 2.5L16 9.5",
} as const;

export function Icone({ nome, className }: { nome: keyof typeof DESENHOS; className?: string }) {
  return (
    <svg aria-hidden="true" focusable="false" viewBox="0 0 24 24" fill="none" stroke="currentColor" strokeWidth={2.25} strokeLinecap="round" strokeLinejoin="round" className={`shrink-0 ${className ?? ""}`}>
      <path d={DESENHOS[nome]} />
    </svg>
  );
}
