/**
 * A conta deste documento, no navegador. Vale a primeira: o que está na tela, e o que a pessoa digitou, é dela. Cada
 * envio a leva (o servidor confere); se o documento passar a ser de outra conta, carrega tudo de novo.
 */
import { useEffect } from "react";
import { useNavigation, useRevalidator } from "react-router";

import { CAMPO_DA_CONTA, DO_SERVIDOR } from "../conta-da-tela";

let marca: string | null = null;

export const marcaDoDocumento = () => marca ?? "";

/** `false`: veio a marca de outra conta. */
export function fixarMarca(nova: string | undefined): boolean {
  if (!nova) return true;
  marca ??= nova;
  return marca === nova;
}

/** O evento `formdata`: todo envio montado a partir de um formulário, com ou sem o React Router. Nunca num `GET`. */
export function porAContaNoEnvio(evento: Event): void {
  const formulario = evento.target as HTMLFormElement | null;
  if (marca && formulario?.method === "post") (evento as FormDataEvent).formData.set(CAMPO_DA_CONTA, marca);
}

/** Antes de o React assumir a página: o envio já passa a levar a conta, e os campos que o servidor escreveu saem. */
export function prepararContaDaAba(janela: Pick<Window, "addEventListener">, documento: Pick<Document, "querySelectorAll">): void {
  janela.addEventListener("formdata", porAContaNoEnvio, true);
  const campos = [...documento.querySelectorAll<HTMLInputElement>(`input[${DO_SERVIDOR}]`)];
  fixarMarca(campos[0]?.value);
  for (const campo of campos) campo.remove();
}

/** Uma tela abriu com conta: as outras releem, e a que for de outra conta carrega de novo. Pelo canal não passa dado nenhum. */
const CANAL = "frila-conta";

export function useContaDaAba(daRaiz: string | undefined): void {
  const parada = useNavigation().state === "idle";
  const releitura = useRevalidator();
  const temConta = daRaiz !== undefined;
  useEffect(() => {
    // Com um envio no ar, espera ele terminar.
    if (!fixarMarca(daRaiz) && parada) window.location.reload();
  }, [daRaiz, parada]);
  useEffect(() => {
    if (!temConta || typeof BroadcastChannel === "undefined") return;
    const canal = new BroadcastChannel(CANAL);
    canal.postMessage("entrou");
    canal.onmessage = () => void releitura.revalidate();
    return () => canal.close();
  }, [temConta, releitura.revalidate]);
}
