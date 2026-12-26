/** As peças que as telas da área dividem. */
import type { ReactNode } from "react";

import { Icone } from "./icones";

export const botao = "flex min-h-12 w-full items-center justify-center rounded-controle bg-acao px-4 text-xl font-bold text-sobre-acao disabled:opacity-60";
export const botaoSecundario = "flex min-h-12 w-full items-center justify-center rounded-controle border-2 border-tinta px-4 font-bold disabled:opacity-60";
export const link = "inline-flex min-h-11 items-center self-start font-semibold underline underline-offset-4";
export const cartao = "rounded-cartao border border-borda bg-superficie p-4";

export function Caixa({ titulo, children, papel = "status" }: { titulo: string; children?: ReactNode; papel?: "status" | "alert" }) {
  return (
    <div role={papel} className="flex gap-3 rounded-cartao border-2 border-tinta bg-superficie p-4">
      <Icone nome={papel === "alert" ? "relogio" : "ok"} className="size-6" />
      <div className="flex min-w-0 flex-col gap-2">
        <p className="text-lg font-bold">{titulo}</p>
        {children}
      </div>
    </div>
  );
}

export function Nota({ icone, children }: { icone: "alerta" | "cadeado"; children: ReactNode }) {
  return (
    <p className="flex gap-2">
      <Icone nome={icone} className="mt-0.5 size-5 shrink-0" />
      <span>{children}</span>
    </p>
  );
}
