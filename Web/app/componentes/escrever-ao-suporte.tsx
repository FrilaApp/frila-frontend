import { textos } from "../textos/pt-BR";

/** O e-mail do suporte, para a recusa que nenhuma tela conserta. */
export function EscreverAoSuporte() {
  return (
    <a href="mailto:suporte@frilabr.com" className="inline-flex min-h-11 items-center self-start font-semibold underline underline-offset-4">
      {textos.contratanteModeracao.escreverAoSuporte}
    </a>
  );
}
