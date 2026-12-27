/**
 * Depois de um envio sem resposta, mudar o formulário e enviar grava outra coisa, e a primeira pode estar valendo. A tela
 * avisa antes. A tentativa que ganhou resposta, sucesso ou recusa, sai da lista.
 */
import { type RefObject, useEffect, useState } from "react";
import { Link } from "react-router";

import { emDuvida } from "./envio-em-duvida";

export function useMudouDepoisDaDuvida(
  formulario: RefObject<HTMLFormElement | null>,
  /** A resposta do servidor ao último envio; a lista `incertas` dela é a que vale. */
  resposta: unknown,
  /** A tentativa que caiu no navegador, quando o envio grava. */
  caida: string | undefined,
  /** O que seria enviado agora é outro pedido em relação a esta tentativa? */
  difere: (atual: FormData, incerta: string) => boolean,
) {
  const [estado, guardar] = useState<{ resposta: unknown; lista: readonly string[] }>({ resposta: undefined, lista: [] });
  let { lista } = estado;
  if (resposta !== estado.resposta) {
    const dela = (resposta as { incertas?: readonly string[] } | undefined)?.incertas ?? [];
    // Sem resposta do servidor, o que já estava em dúvida continua.
    lista = emDuvida(resposta) ? [...new Set([...lista, ...dela, ...(caida ? [caida] : [])])] : dela;
    guardar({ resposta, lista });
  }
  const [diferentes, marcar] = useState<readonly string[]>([]);
  // Sem envio em dúvida, não há o que comparar.
  const ler = () => {
    const atual = lista.length > 0 && formulario.current ? new FormData(formulario.current) : null;
    const agora = atual ? lista.filter((incerta) => difere(atual, incerta)) : [];
    // A mesma lista não troca o estado: sem isso, ler depois de cada desenho não pararia.
    marcar((antes) => (antes.length === agora.length && antes.every((incerta, i) => incerta === agora[i]) ? antes : agora));
  };
  // Depois de cada resposta a tela pode remontar os campos.
  useEffect(ler);
  const mudaram = diferentes.filter((incerta) => lista.includes(incerta));
  return { incertas: lista, pendente: lista.length > 0, mudou: mudaram.length > 0, mudaram, ler };
}

/** O aviso e onde conferir, em outra aba para não perder o que foi digitado. */
export function AvisoDeMudanca({ texto, para, rotulo }: { texto: string; para?: string; rotulo?: string }) {
  return (
    <div role="status" className="flex flex-col gap-2 rounded-cartao border-2 border-borda bg-superficie p-4">
      <p className="font-semibold">{texto}</p>
      {para ? (
        <Link to={para} target="_blank" rel="noreferrer" className="inline-flex min-h-11 items-center self-start font-semibold underline underline-offset-4">
          {rotulo}
        </Link>
      ) : null}
    </div>
  );
}
