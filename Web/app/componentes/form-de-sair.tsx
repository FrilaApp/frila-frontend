import type { FormEvent, ReactNode } from "react";
import { Form, useSubmit } from "react-router";

import { CAMPO_SEM_ASSINATURA } from "../pwa/avisos";

/**
 * Todo "Sair" da web. No navegador, cancela antes a assinatura dos avisos, e o campo só entra depois de conferir que não
 * sobrou nenhuma. Sem JavaScript, o formulário vai sem ele, e o servidor exige a remoção do aparelho.
 */
export function FormDeSair({ children }: { children: ReactNode }) {
  const enviar = useSubmit();
  async function aoEnviar(evento: FormEvent<HTMLFormElement>) {
    evento.preventDefault();
    const dados = new FormData(evento.currentTarget);
    const semAssinatura = await import("../pwa/assinatura").then((modulo) => modulo.limparAoSair()).catch(() => false);
    if (semAssinatura) dados.set(CAMPO_SEM_ASSINATURA, "sim");
    await enviar(dados, { method: "post", action: "/sair" });
  }
  return (
    <Form method="post" action="/sair" onSubmit={(evento) => void aoEnviar(evento)}>
      {children}
    </Form>
  );
}
