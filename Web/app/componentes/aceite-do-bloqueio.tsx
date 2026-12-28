import { TERMOS } from "../paginas-publicas";
import { aceiteDoBloqueio as t, VERSAO_DA_REGRA_DO_BLOQUEIO } from "../textos/aceite-do-bloqueio";

/** Vai acima do botão que bloqueia. O campo escondido diz ao envio que a frase estava na tela. */
export function AceiteDoBloqueio() {
  return (
    <>
      <p>
        {t.antes}
        <a href={TERMOS} target="_blank" rel="noreferrer" className="font-semibold underline underline-offset-4">
          {t.termos}
        </a>
        {t.depois}
      </p>
      <input type="hidden" name="regra_do_bloqueio" value={VERSAO_DA_REGRA_DO_BLOQUEIO} />
    </>
  );
}
