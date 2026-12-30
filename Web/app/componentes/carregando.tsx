import { useNavigation } from "react-router";

import { textos } from "../textos/pt-BR";

/** Enquanto a próxima tela é lida no servidor. Espera um instante para não piscar nas trocas rápidas (`app.css`). */
export function Carregando() {
  const carregando = useNavigation().state === "loading";
  return (
    <p role="status" className={carregando ? "carregando fixed inset-x-0 bottom-0 z-10 bg-tinta p-3 text-center font-semibold text-fundo" : undefined}>
      {carregando ? textos.pwa.carregando : ""}
    </p>
  );
}
