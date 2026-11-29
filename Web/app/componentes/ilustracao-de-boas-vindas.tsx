/**
 * Ilustração decorativa da "Turma" nas telas de login (D-DS-21),
 * reutilizando as mesmas camadas 1376×880 do iOS e Android.
 *
 * - Decorativa para leitores de tela (`aria-hidden="true"`, `alt=""`).
 * - Esmaecimento suave na base fundindo com `--cor-fundo`.
 * - Compacta em telas estreitas (320 px) para não empurrar campos/botões.
 */
export function IlustracaoDeBoasVindas() {
  return (
    <div
      aria-hidden="true"
      className="pointer-events-none relative mx-auto mb-2 w-full max-w-[260px] select-none overflow-hidden sm:max-w-[300px]"
      style={{ aspectRatio: "1376 / 880" }}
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
        src="/app/turma/turma_chave.png"
        alt=""
        width={1376}
        height={880}
        decoding="async"
        className="pointer-events-none absolute inset-0 h-full w-full object-contain motion-safe:animate-[pulse_4s_ease-in-out_infinite]"
      />
      <img
        src="/app/turma/turma_copo.png"
        alt=""
        width={1376}
        height={880}
        decoding="async"
        className="pointer-events-none absolute inset-0 h-full w-full object-contain motion-safe:animate-[pulse_4.6s_ease-in-out_infinite]"
      />
      <div className="pointer-events-none absolute inset-x-0 bottom-0 h-8 bg-gradient-to-t from-fundo to-transparent" />
    </div>
  );
}
