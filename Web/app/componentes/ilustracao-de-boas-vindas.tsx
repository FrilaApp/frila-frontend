/**
 * Ilustração decorativa da "Turma" nas telas de login (D-DS-21),
 * reutilizando as mesmas camadas e coordenadas 1376×880 do iOS e Android.
 *
 * - Sem `style` inline (100% compatível com CSP sem `unsafe-inline`).
 * - Decorativa para leitores de tela (`aria-hidden="true"`, `alt=""`).
 * - Esmaecimento suave na base fundindo com `--cor-fundo`.
 */
export function IlustracaoDeBoasVindas() {
  return (
    <div
      aria-hidden="true"
      className="ilustracao-boas-vindas pointer-events-none relative mx-auto mb-2 aspect-[1376/880] w-full max-w-[260px] select-none overflow-hidden sm:max-w-[300px]"
    >
      <img
        src="/app/turma/turma_boas_vindas.png"
        alt=""
        width={1376}
        height={880}
        decoding="async"
        className="block h-full w-full object-contain"
      />
      <img
        src="/app/turma/turma_copo.png"
        alt=""
        width={74}
        height={99}
        decoding="async"
        className="pointer-events-none absolute left-[34.1%] top-[6.76%] h-[11.25%] w-[5.38%] object-contain motion-safe:animate-[pulse_4.2s_ease-in-out_infinite]"
      />
      <img
        src="/app/turma/turma_chave.png"
        alt=""
        width={113}
        height={131}
        decoding="async"
        className="pointer-events-none absolute left-[57.2%] top-[0.11%] h-[14.89%] w-[8.21%] object-contain motion-safe:animate-[pulse_3.6s_ease-in-out_infinite]"
      />
      <div className="pointer-events-none absolute inset-x-0 bottom-0 h-8 bg-gradient-to-t from-fundo to-transparent" />
    </div>
  );
}
