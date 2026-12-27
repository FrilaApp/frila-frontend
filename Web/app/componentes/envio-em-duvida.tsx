/**
 * O envio caiu depois de uma resposta (`pwa/sem-internet.tsx` marca `duvida`). Os dados da resposta continuam valendo
 * (o que foi escrito, a chave contra repetição, o protocolo, o passo); o resultado dela não: a tela não repete a recusa
 * nem o sucesso de antes, e esta caixa diz onde conferir.
 */
import { useState } from "react";
import { Link, useActionData, useLocation, useNavigation } from "react-router";

import { envioQueCaiu } from "../envio-que-caiu";
import { envioEmDuvida as t } from "../textos/envio-em-duvida";
import { ErroGeral } from "./erro-de-formulario";
import { FormDeSair } from "./form-de-sair";

export const emDuvida = (resposta: unknown): boolean => Boolean((resposta as { duvida?: boolean } | null | undefined)?.duvida);

/** A resposta para as frases de resultado e de erro: some quando o envio está em dúvida. Para os dados, use a resposta. */
export const semDuvida = <Resposta,>(resposta: Resposta): Resposta | undefined => (emDuvida(resposta) ? undefined : resposta);

/** O que foi no último envio: quando a resposta volta, o roteador já não diz. */
export function useUltimoEnvio(): FormData | undefined {
  const enviado = useNavigation().formData;
  const resposta = useActionData<object>();
  // Numa queda na hora a tela não desenha o envio, e ficaria com o anterior (ou nenhum): aí vale o guardado.
  const atual = enviado ?? (resposta ? envioQueCaiu.get(resposta) : undefined);
  const [ultimo, setUltimo] = useState(atual);
  if (atual && atual !== ultimo) setUltimo(atual);
  return atual ?? ultimo;
}

const classeDoLink = "inline-flex min-h-11 items-center self-start font-semibold underline underline-offset-4";

const LISTAS = { painel: "/painel", chamadas: "/casa/chamadas", turnos: "/casa/turnos" };

type Props = {
  resposta: unknown;
  /** Onde conferir: uma linha, dizendo o que olhar. */
  frase: string;
  /**
   * O que abre para conferir: uma das listas, a própria tela, sair, ou outro endereço com o rótulo dele (`semAviso`
   * quando ali não há nada digitado a perder). Sem `para`, repetir o envio não duplica e não há o que abrir.
   */
  para?: keyof typeof LISTAS | "tela" | "sair" | { endereco: string; rotulo: string; semAviso?: boolean };
  casa?: string | null;
  /** Os avisos de sucesso que o endereço desta tela carrega, de um envio anterior. */
  avisos?: readonly string[];
  /** Há um envio anterior ainda sem resposta: a caixa continua à vista, sem tirar o foco do que acabou de acontecer. */
  pendente?: boolean;
};

export function EnvioEmDuvida({ resposta, frase, para, casa, avisos, pendente }: Props) {
  const local = useLocation();
  const agora = emDuvida(resposta) && !(resposta as { semCaixa?: boolean }).semCaixa;
  if (!agora && !pendente) return null;
  // Na mesma tela fica o que diz qual lista a pessoa vê (casa, página, filtros): o item em dúvida pode estar na segunda
  // página. Saem só os avisos. Para outra tela, vai a casa.
  const busca = new URLSearchParams(para === "tela" ? local.search : "");
  avisos?.forEach((aviso) => busca.delete(aviso));
  if (casa) busca.set("casa", casa);
  const destino: { endereco: string; rotulo: string; semAviso?: boolean } | null =
    !para || para === "sair"
      ? null
      : typeof para === "object"
        ? para
        : { endereco: `${para === "tela" ? local.pathname : LISTAS[para]}?${busca}`, rotulo: para === "tela" ? t.atualizar : t[para] };
  return (
    <ErroGeral titulo={t.titulo} focar={agora ? resposta : undefined}>
      <p>{frase}</p>
      {para === "sair" ? (
        <FormDeSair>
          <button type="submit" className={classeDoLink}>
            {t.sair}
          </button>
        </FormDeSair>
      ) : destino ? (
        <>
          <Link to={destino.endereco} reloadDocument className={classeDoLink}>
            {destino.rotulo}
          </Link>
          {destino.semAviso ? null : <p className="text-sm">{t.perde}</p>}
        </>
      ) : null}
    </ErroGeral>
  );
}
