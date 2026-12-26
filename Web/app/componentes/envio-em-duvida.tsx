/**
 * O envio caiu depois de uma resposta (`pwa/sem-internet.tsx` marca `duvida`). Os dados da resposta continuam valendo
 * (o que foi escrito, a chave contra repetição, o protocolo, o passo); o resultado dela não: a tela não repete a recusa
 * nem o sucesso de antes, e esta caixa diz onde conferir.
 */
import { Form, Link, useLocation } from "react-router";

import { envioEmDuvida as t } from "../textos/envio-em-duvida";
import { ErroGeral } from "./erro-de-formulario";

export const emDuvida = (resposta: unknown): boolean => Boolean((resposta as { duvida?: boolean } | null | undefined)?.duvida);

/** A resposta para as frases de resultado e de erro: some quando o envio está em dúvida. Para os dados, use a resposta. */
export const semDuvida = <Resposta,>(resposta: Resposta): Resposta | undefined => (emDuvida(resposta) ? undefined : resposta);

const classeDoLink = "inline-flex min-h-11 items-center self-start font-semibold underline underline-offset-4";

const LISTAS = { painel: "/painel", chamadas: "/casa/chamadas", turnos: "/casa/turnos" };

type Props = {
  resposta: unknown;
  /** Onde conferir: uma linha, dizendo o que olhar. */
  frase: string;
  /** O que abre para conferir. Sem `para`, repetir o envio não duplica e não há o que abrir. */
  para?: keyof typeof LISTAS | "tela" | "sair";
  casa?: string | null;
  /** Os avisos de sucesso que o endereço desta tela carrega, de um envio anterior. */
  avisos?: readonly string[];
};

export function EnvioEmDuvida({ resposta, frase, para, casa, avisos }: Props) {
  const local = useLocation();
  if (!emDuvida(resposta)) return null;
  // Na mesma tela fica o que diz qual lista a pessoa vê (casa, página, filtros): o item em dúvida pode estar na segunda
  // página. Saem só os avisos. Para outra tela, vai a casa.
  const busca = new URLSearchParams(para === "tela" ? local.search : "");
  avisos?.forEach((aviso) => busca.delete(aviso));
  if (casa) busca.set("casa", casa);
  return (
    <ErroGeral titulo={t.titulo} focar={resposta}>
      <p>{frase}</p>
      {para === "sair" ? (
        <Form method="post" action="/sair">
          <button type="submit" className={classeDoLink}>
            {t.sair}
          </button>
        </Form>
      ) : para ? (
        <>
          <Link to={`${para === "tela" ? local.pathname : LISTAS[para]}?${busca}`} reloadDocument className={classeDoLink}>
            {para === "tela" ? t.atualizar : t[para]}
          </Link>
          <p className="text-sm">{t.perde}</p>
        </>
      ) : null}
    </ErroGeral>
  );
}
