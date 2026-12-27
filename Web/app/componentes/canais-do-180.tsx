import { canaisDo180 } from "../textos/canais-do-180";

/** Vai junto do botão do 180 em toda tela de denúncia. Em outra aba, para não se perder o que foi escrito. */
export function CanaisDo180({ className }: { className: string }) {
  return (
    <a href={canaisDo180.endereco} target="_blank" rel="noreferrer" className={className}>
      {canaisDo180.rotulo}
    </a>
  );
}
