import { Link, redirect } from "react-router";

import { escolherCasa, lerMinhasCasas } from "../../servidor/contratante/casa";
import { lerVagasPorChamada } from "../../servidor/contratante/chamadas";
import { lerPainel, porSituacao, type Situacao, type VagaNaTela, vagasParaATela } from "../../servidor/contratante/painel";
import { apiDoUsuario, profissionaisDaCasaLigado } from "../../servidor/deste-ambiente";
import { exigirSessao } from "../../servidor/guarda";
import { textos } from "../../textos/pt-BR";
import type { Route } from "./+types/painel";
import { fraseDaChamada, fraseForaDeOferta, oQueFazerSemNinguem, preencher } from "./comum";

const t = textos.contratante.painel;

export function meta() {
  return [{ title: t.tituloDaAba }, { name: "robots", content: "noindex" }];
}

export async function loader({ request, context }: Route.LoaderArgs) {
  const sessao = exigirSessao(context);
  const api = apiDoUsuario(sessao);
  const endereco = new URL(request.url);

  const leitura = await lerMinhasCasas(api);
  if (leitura.estado === "sem_sessao") throw redirect("/entrar");
  if (leitura.estado !== "ok") return { estado: leitura.estado } as const;
  const casa = escolherCasa(leitura.casas, endereco.searchParams.get("casa"));
  if (!casa) return { estado: "sem_casa" } as const;

  const agora = new Date();
  const painel = await lerPainel(api, casa.id, agora);
  if (painel.estado === "sem_sessao") throw redirect("/entrar");
  if (painel.estado !== "ok") return { estado: painel.estado } as const;

  const vagas = vagasParaATela(painel.painel, agora);
  return {
    estado: "ok",
    casa: { id: casa.id, nome: casa.nome },
    outrasCasas: leitura.casas.filter((outra) => outra.id !== casa.id).map(({ id, nome }) => ({ id, nome })),
    grupos: porSituacao(vagas),
    porChamada: await lerVagasPorChamada(api, vagas, agora),
    checkinsPendentes: painel.painel.checkins_pendentes.length,
    publicada: endereco.searchParams.get("publicada") === "1",
    profissionaisLigado: profissionaisDaCasaLigado(),
  } as const;
}

const MENSAGEM = {
  sem_casa: t.semCasa,
  perfil_profissional: t.perfilProfissional,
  conta_suspensa: t.contaSuspensa,
  sem_permissao: t.semPermissao,
  indisponivel: t.indisponivel,
} as const;

const classeDoBotao = "inline-flex min-h-12 items-center justify-center rounded-controle bg-acao px-4 text-xl font-bold text-sobre-acao";

const classeDoSumario = "flex min-h-11 cursor-pointer list-none flex-wrap items-center justify-between gap-x-3 [&::-webkit-details-marker]:hidden";

/** O que já passou nasce recolhido: o número do grupo fica à vista, e o toque abre. */
const RECOLHIDAS: ReadonlySet<Situacao> = new Set(["encerrada", "cancelada"]);
const VAGAS_A_VISTA = 10;

type PorChamada = Extract<Route.ComponentProps["loaderData"], { estado: "ok" }>["porChamada"];

/** As primeiras à vista e o resto num `<details>`, que abre sem JavaScript. Candidato esperando no resto é dito antes de abrir. */
function ListaDeVagas({ vagas, casaId, porChamada }: { vagas: VagaNaTela[]; casaId: string; porChamada: PorChamada }) {
  const lista = (quais: VagaNaTela[]) => (
    <ul className="flex flex-col gap-3">
      {quais.map((vaga) => (
        <CartaoDaVaga key={vaga.id} vaga={vaga} casaId={casaId} porChamada={porChamada} />
      ))}
    </ul>
  );
  const resto = vagas.slice(VAGAS_A_VISTA);
  const candidatos = resto.reduce((soma, vaga) => soma + vaga.candidatosPendentes, 0);
  return (
    <>
      {lista(vagas.slice(0, VAGAS_A_VISTA))}
      {resto.length > 0 ? (
        <details className="group/mais">
          <summary className={classeDoSumario}>
            <span className="font-semibold underline underline-offset-4 group-open/mais:hidden">{preencher(t.verMais, { n: resto.length })}</span>
            <span className="hidden font-semibold underline underline-offset-4 group-open/mais:inline">{t.verMenos}</span>
            {candidatos > 0 ? <span>{preencher(t.candidatos, { n: candidatos })}</span> : null}
          </summary>
          <div className="pt-3">{lista(resto)}</div>
        </details>
      ) : null}
    </>
  );
}

function CartaoDaVaga({ vaga, casaId, porChamada }: { vaga: VagaNaTela; casaId: string; porChamada: PorChamada }) {
  return (
    <li className="flex flex-col gap-1 rounded-cartao border border-borda bg-superficie p-4">
      <p className="flex flex-wrap items-baseline justify-between gap-2">
        <Link to={`/painel/vagas/${vaga.id}?casa=${casaId}`} className="-my-2 py-2 text-lg font-bold underline underline-offset-4 first-letter:uppercase">
          {vaga.funcao}
        </Link>
        <span className="text-sm font-semibold">{vaga.soPorChamada ? t.porChamada.rotulo : t.estado[vaga.rotulo]}</span>
      </p>
      <p>
        {vaga.dia} · {vaga.horario} · {vaga.valor}
      </p>
      {vaga.estado === "cancelada" || ((vaga.posicoes === 0 || (vaga.naoOferecida && vaga.ocupadas === 0)) && !vaga.soPorChamada) ? null : (
        <p className="text-tinta-suave">{vaga.soPorChamada ? fraseDaChamada(porChamada[vaga.id] ?? null, vaga.saida) : preencher(t.posicoes, { ocupadas: vaga.ocupadas, total: vaga.posicoes })}</p>
      )}
      {vaga.soPorChamada && oQueFazerSemNinguem(porChamada[vaga.id] ?? null) ? <p>{oQueFazerSemNinguem(porChamada[vaga.id] ?? null)}</p> : null}
      {vaga.candidatosPendentes > 0 ? <p>{preencher(t.candidatos, { n: vaga.candidatosPendentes })}</p> : null}
      {fraseForaDeOferta(vaga) ? <p>{fraseForaDeOferta(vaga)}</p> : null}
      {vaga.buscaEncerrada && vaga.estado !== "cancelada" ? <p>{t.buscaEncerrada}</p> : null}
      {vaga.alertaVagaVazia ? <p className="font-semibold">{t.alertaVagaVazia}</p> : null}
      {vaga.oculta ? <p className="font-semibold">{t.oculta}</p> : null}
    </li>
  );
}

// TELA PROVISÓRIA: substituir pelo high-fi do Fabrício
export default function PainelDaCasa({ loaderData }: Route.ComponentProps) {
  if (loaderData.estado !== "ok") {
    return (
      <main className="mx-auto flex min-h-dvh max-w-2xl flex-col justify-center gap-6 p-6">
        <h1 className="font-titulo text-3xl font-bold">{t.titulo}</h1>
        <p role="status">{MENSAGEM[loaderData.estado]}</p>
        {loaderData.estado === "sem_casa" ? (
          <Link to="/casa/cadastro" className={classeDoBotao}>
            {textos.contratanteCadastro.abrir}
          </Link>
        ) : null}
        <Link to="/conta" className="inline-flex min-h-11 items-center font-semibold underline underline-offset-4">
          {textos.contaDados.abrir}
        </Link>
        <Link to="/" className="min-h-11 font-semibold underline underline-offset-4">
          {t.voltarAoInicio}
        </Link>
      </main>
    );
  }

  const { casa, outrasCasas, grupos, porChamada, checkinsPendentes, publicada } = loaderData;
  return (
    <main className="mx-auto flex min-h-dvh max-w-2xl flex-col gap-6 p-6">
      <header className="flex flex-col gap-2">
        <p className="font-titulo text-xl font-bold">{casa.nome}</p>
        <h1 className="font-titulo text-3xl font-bold">{t.titulo}</h1>
        <p className="text-tinta-suave">{t.subtitulo}</p>
      </header>

      {publicada ? <p role="status" className="font-semibold">{t.publicada}</p> : null}
      {checkinsPendentes > 0 ? <p className="font-semibold">{preencher(t.checkinsPendentes, { n: checkinsPendentes })}</p> : null}

      <Link to={`/painel/publicar?casa=${casa.id}`} className={classeDoBotao}>
        {t.publicar}
      </Link>
      <Link to={`/casa/turnos?casa=${casa.id}`} className="inline-flex min-h-11 items-center font-semibold underline underline-offset-4">
        {textos.contratanteTurno.lista.titulo}
      </Link>
      <Link to={`/painel/escala?casa=${casa.id}`} className="inline-flex min-h-11 items-center font-semibold underline underline-offset-4">
        {textos.contratanteEscala.abrir}
      </Link>
      <Link to={`/casa/busca?casa=${casa.id}`} className="inline-flex min-h-11 items-center font-semibold underline underline-offset-4">
        {textos.contratanteBusca.abrir}
      </Link>
      {loaderData.profissionaisLigado ? (
        <Link to={`/casa/profissionais?casa=${casa.id}`} className="inline-flex min-h-11 items-center font-semibold underline underline-offset-4">
          {textos.contratanteProfissionais.abrir}
        </Link>
      ) : null}
      <Link to={`/casa/membros?casa=${casa.id}`} className="inline-flex min-h-11 items-center font-semibold underline underline-offset-4">
        {textos.contratanteMembros.abrir}
      </Link>
      <Link to={`/casa/equipe?casa=${casa.id}`} className="inline-flex min-h-11 items-center font-semibold underline underline-offset-4">
        {textos.contratanteEquipe.abrir}
      </Link>
      <Link to="/conta" className="inline-flex min-h-11 items-center font-semibold underline underline-offset-4">
        {textos.contaDados.abrir}
      </Link>

      {grupos.length === 0 ? <p>{t.vazio}</p> : null}
      {grupos.map(({ situacao, vagas }) => {
        const titulo = (
          <h2 id={`situacao-${situacao}`} className="font-titulo text-xl font-bold">
            {t.situacao[situacao]} ({vagas.length})
          </h2>
        );
        const lista = <ListaDeVagas vagas={vagas} casaId={casa.id} porChamada={porChamada} />;
        return RECOLHIDAS.has(situacao) ? (
          <details key={situacao} className="group/situacao">
            <summary className={classeDoSumario}>
              {titulo}
              <span className="font-semibold underline underline-offset-4 group-open/situacao:hidden">{t.mostrar}</span>
              <span className="hidden font-semibold underline underline-offset-4 group-open/situacao:inline">{t.esconder}</span>
            </summary>
            <div className="flex flex-col gap-3 pt-3">{lista}</div>
          </details>
        ) : (
          <section key={situacao} className="flex flex-col gap-3" aria-labelledby={`situacao-${situacao}`}>
            {titulo}
            {lista}
          </section>
        );
      })}

      {outrasCasas.length > 0 ? (
        <nav aria-label={t.trocarDeCasa} className="flex flex-col gap-2">
          <p className="font-semibold">{t.trocarDeCasa}</p>
          {outrasCasas.map((outra) => (
            <Link key={outra.id} to={`/painel?casa=${outra.id}`} className="min-h-11 underline underline-offset-4">
              {outra.nome}
            </Link>
          ))}
        </nav>
      ) : null}
    </main>
  );
}
