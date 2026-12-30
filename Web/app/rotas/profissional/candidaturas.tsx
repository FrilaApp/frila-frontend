import { Link } from "react-router";

import { falhaAoLer } from "../../textos/falha-ao-ler";
import { TentarDeNovo } from "../../componentes/tentar-de-novo";
import { apiDoUsuario } from "../../servidor/deste-ambiente";
import { exigirSessao } from "../../servidor/guarda";
import { listarMinhasCandidaturas, situacoesDasCandidaturas } from "../../servidor/profissional/candidaturas";
import { formatarPeriodo, formatarValor } from "../../servidor/profissional/formato";
import { textos } from "../../textos/pt-BR";
import { useSeAtualiza } from "../../pwa/se-atualiza";
import type { Route } from "./+types/candidaturas";

const t = textos.profissional.candidaturas;
const tv = textos.profissional.vagas;

export function meta() {
  return [{ title: t.tituloDaAba }, { name: "robots", content: "noindex" }];
}

export async function loader({ context }: Route.LoaderArgs) {
  const sessao = exigirSessao(context);
  const api = apiDoUsuario(sessao);
  const leitura = await listarMinhasCandidaturas(api);
  if (leitura.estado !== "ok") return { estado: leitura.estado, candidaturas: [] };
  let incompleta = false;
  const situacoes = await situacoesDasCandidaturas(api, leitura.candidaturas, () => (incompleta = true));
  return {
    estado: "ok" as const,
    incompleta,
    candidaturas: leitura.candidaturas.map((c) => ({
      id: c.id,
      vagaId: c.vaga.id,
      funcao: c.vaga.funcao,
      regiao: c.vaga.regiao_administrativa,
      periodo: formatarPeriodo(c.vaga.inicio_em, c.vaga.fim_em),
      valor: formatarValor(c.vaga.valor_centavos),
      estado: situacoes.get(c.id) ?? c.estado,
    })),
  };
}

const classeDoLink = "inline-flex min-h-11 items-center font-semibold underline underline-offset-4";
const AVISO_DO_ESTADO = {
  perfil_incompativel: tv.perfilIncompativel,
  conta_suspensa: tv.contaSuspensa,
  indisponivel: falhaAoLer.candidaturas,
} as const;

// TELA PROVISÓRIA: substituir pelo high-fi do Fabrício
type Lidas = { incompleta?: boolean; candidaturas?: Array<{ id: string; estado: string }> } | undefined;
/** Os estados que a candidatura já diz sozinha; os outros vêm do turno dela. */
const SEM_O_TURNO = new Set(["pendente", "recusada", "retirada", "expirada", "aceita_sem_conferir"]);
/** A situação de uma aceita vem dos turnos: sem eles, fica a que já tinha sido lida, e o resto atualiza. */
function comAsSituacoes(novo: unknown, antes: unknown) {
  const [lidas, anteriores] = [novo as Lidas, antes as Lidas];
  if (!lidas?.incompleta) return null;
  const ja = new Map(anteriores?.candidaturas?.map((c) => [c.id, c.estado]));
  let aproveitou = false;
  const candidaturas = lidas.candidaturas?.map((c) => {
    const estado = ja.get(c.id);
    if (c.estado !== "aceita_sem_conferir" || !estado || SEM_O_TURNO.has(estado)) return c;
    aproveitou = true;
    return { ...c, estado };
  });
  return aproveitou ? { ...lidas, candidaturas } : null;
}

export default function Candidaturas({ loaderData }: Route.ComponentProps) {
  useSeAtualiza({ remendar: comAsSituacoes });
  const { estado, candidaturas } = loaderData;
  return (
    <main className="mx-auto flex min-h-dvh max-w-xl flex-col gap-5 p-6">
      <p className="font-titulo text-xl font-bold">{textos.marca}</p>
      <h1 className="font-titulo text-3xl font-bold">{t.titulo}</h1>
      {estado !== "ok" ? <p role="alert">{AVISO_DO_ESTADO[estado]}</p> : null}
      {estado === "indisponivel" ? <TentarDeNovo /> : null}
      {estado === "ok" && candidaturas.length === 0 ? <p role="status">{t.vazia}</p> : null}
      <ul className="flex flex-col gap-3">
        {candidaturas.map((c) => (
          <li key={c.id}>
            <Link to={`/vagas/${c.vagaId}`} className="flex flex-col gap-1 rounded-cartao border border-borda bg-superficie p-4">
              <span className="text-lg font-bold first-letter:uppercase">
                {c.funcao} · {c.valor}
              </span>
              <span>{c.periodo}</span>
              <span className="text-tinta-suave">{c.regiao}</span>
              <span className="font-semibold">{t.estado[c.estado]}</span>
            </Link>
          </li>
        ))}
      </ul>
      <Link to="/vagas" className={classeDoLink}>
        {t.verVagas}
      </Link>
    </main>
  );
}
