import { type ReactNode, useEffect, useState } from "react";
import { Link, redirect, useLocation } from "react-router";

import { FraseDeFalha } from "../../componentes/frase-de-falha";
import { NaoDeuParaConferir, TentarDeNovo } from "../../componentes/tentar-de-novo";
import { semRepetir } from "../../servidor/sessao";
import { escolherCasa, lerMinhasCasas } from "../../servidor/contratante/casa";
import { lerVagasPorChamada } from "../../servidor/contratante/chamadas";
import { lerPainel, porSituacao, type Situacao, type VagaNaTela, vagasParaATela } from "../../servidor/contratante/painel";
import { apiDoUsuario, profissionaisDaCasaLigado } from "../../servidor/deste-ambiente";
import { exigirSessao } from "../../servidor/guarda";
import { contratanteProfissionais } from "../../textos/contratante-profissionais";
import { duvidaAoPublicar } from "../../textos/envio-em-duvida-publicar";
import { contratanteTurno } from "../../textos/contratante-turno";
import { contratanteCadastro } from "../../textos/contratante-cadastro";
import { contaDados } from "../../textos/conta-dados";
import { textos } from "../../textos/pt-BR";
import { useSeAtualiza } from "../../pwa/se-atualiza";
import type { Route } from "./+types/painel";
import { comDobras, dobrasDoEndereco, enderecoDaVaga, fraseDaChamada, fraseForaDeOferta, historicoDaChamada, oQueFazerSemNinguem, preencher } from "./comum";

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
  if (leitura.estado !== "ok") return { estado: leitura.estado, ...semRepetir(sessao) } as const;
  const casa = escolherCasa(leitura.casas, endereco.searchParams.get("casa"));
  if (!casa) return { estado: "sem_casa" } as const;

  const agora = new Date();
  const painel = await lerPainel(api, casa.id, agora);
  if (painel.estado === "sem_sessao") throw redirect("/entrar");
  if (painel.estado !== "ok") return { estado: painel.estado, ...semRepetir(sessao) } as const;

  const vagas = vagasParaATela(painel.painel, agora);
  return {
    estado: "ok",
    casa: { id: casa.id, nome: casa.nome },
    outrasCasas: leitura.casas.filter((outra) => outra.id !== casa.id).map(({ id, nome }) => ({ id, nome })),
    grupos: porSituacao(vagas),
    porChamada: await lerVagasPorChamada(api, vagas, agora),
    checkinsPendentes: painel.painel.checkins_pendentes.length,
    publicada: endereco.searchParams.get("publicada") === "1",
    conferir: endereco.searchParams.get("conferir") === "1",
    abertas: dobrasDoEndereco(endereco.searchParams.get("abertas")),
    profissionaisLigado: profissionaisDaCasaLigado(),
    // Depois das chamadas: a recusa delas também tira o "Tentar de novo", se nada mais falhou só por agora.
    ...semRepetir(sessao),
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

/** O que a casa precisa fazer nas vagas de um grupo fechado. Fechar a lista não pode esconder um pedido de ação. */
function sinaisDe(vagas: VagaNaTela[], porChamada: PorChamada): string[] {
  const soma = (quanto: (vaga: VagaNaTela) => number) => vagas.reduce((total, vaga) => total + quanto(vaga), 0);
  return (
    [
      [t.candidatos, soma((vaga) => vaga.candidatosPendentes)],
      [t.checkinsPendentes, soma((vaga) => vaga.presencasPendentes)],
      [t.atrasados, soma((vaga) => vaga.atrasados)],
      [t.republicar, soma((vaga) => vaga.republicavelEmUrgencia)],
      [t.vazias, soma((vaga) => Number(vaga.alertaVagaVazia))],
      [t.semNinguemVendo, soma((vaga) => Number(porChamada[vaga.id]?.ninguemVe && porChamada[vaga.id]?.podePublicar))],
    ] as const
  ).flatMap(([frase, n]) => (n > 0 ? [preencher(frase, { n })] : []));
}

type Dobras = { abertas: ReadonlySet<string>; aoAlternar: (dobra: string, aberta: boolean) => void };

/** Um `<details>`: abre com o toque ou o teclado, sem JavaScript. `grupo` é só para quem ouve saber de que grupo é o botão. */
function Dobra({ nome, grupo, fechado, aberto, sinais, dobras, children }: { nome: string; grupo: string; fechado: string; aberto: string; sinais: string[]; dobras: Dobras; children: ReactNode }) {
  const aberta = dobras.abertas.has(nome);
  return (
    <details open={aberta} onToggle={(evento) => dobras.aoAlternar(nome, evento.currentTarget.open)}>
      <summary className={classeDoSumario}>
        <span className="font-semibold underline underline-offset-4 [details[open]>summary_&]:hidden">{fechado}</span>
        <span className="hidden font-semibold underline underline-offset-4 [details[open]>summary_&]:inline">{aberto}</span>
        <span className="sr-only">{grupo}</span>
        {sinais.map((sinal) => (
          <span key={sinal}>{sinal}</span>
        ))}
      </summary>
      <div className="flex flex-col gap-3 pt-3">{children}</div>
    </details>
  );
}

/** As vagas por situação. O que está aberto fica no endereço (nada no aparelho), e volta com a pessoa da página da vaga. */
function Grupos({ grupos, casaId, porChamada, abertasNoEndereco }: { grupos: Array<{ situacao: Situacao; vagas: VagaNaTela[] }>; casaId: string; porChamada: PorChamada; abertasNoEndereco: string[] }) {
  const [abertas, setAbertas] = useState<ReadonlySet<string>>(() => new Set(abertasNoEndereco));
  // Muda a cada navegação, também para este mesmo painel: um link sem `abertas` troca o endereço com os grupos ainda abertos.
  const { key: navegacao } = useLocation();
  const aoAlternar = (dobra: string, aberta: boolean) =>
    setAbertas((antes) => {
      if (antes.has(dobra) === aberta) return antes;
      const depois = new Set(antes);
      if (aberta) depois.add(dobra);
      else depois.delete(dobra);
      return depois;
    });
  useEffect(() => {
    const endereco = new URL(window.location.href);
    const agora = dobrasDoEndereco([...abertas].sort().join(",")).join(",");
    if ((endereco.searchParams.get("abertas") ?? "") === agora) return;
    if (agora) endereco.searchParams.set("abertas", agora);
    else endereco.searchParams.delete("abertas");
    // Sem navegar: abrir um grupo não pode ler o painel de novo. O "voltar" do navegador relê este endereço.
    window.history.replaceState(window.history.state, "", endereco);
  }, [abertas, navegacao]);
  const dobras = { abertas, aoAlternar };
  return grupos.map(({ situacao, vagas }) => {
    const titulo = t.situacao[situacao];
    const recolhida = RECOLHIDAS.has(situacao);
    const lista = <ListaDeVagas vagas={vagas} situacao={situacao} casaId={casaId} porChamada={porChamada} dobras={dobras} />;
    return (
      <section key={situacao} className="flex flex-col gap-3" aria-labelledby={`situacao-${situacao}`}>
        <h2 id={`situacao-${situacao}`} className="font-titulo text-xl font-bold">
          {titulo} ({vagas.length})
        </h2>
        {recolhida ? (
          <Dobra nome={situacao} grupo={titulo} fechado={t.mostrar} aberto={t.esconder} sinais={sinaisDe(vagas, porChamada)} dobras={dobras}>
            {lista}
          </Dobra>
        ) : (
          lista
        )}
      </section>
    );
  });
}

/** As primeiras à vista e o resto no "Ver mais". O link de cada vaga leva o que está aberto e o que foi preciso abrir para chegar nela. */
function ListaDeVagas({ vagas, situacao, casaId, porChamada, dobras }: { vagas: VagaNaTela[]; situacao: Situacao; casaId: string; porChamada: PorChamada; dobras: Dobras }) {
  const doGrupo = RECOLHIDAS.has(situacao) ? [situacao] : [];
  const lista = (quais: VagaNaTela[], caminho: string[]) => (
    <ul className="flex flex-col gap-3">
      {quais.map((vaga) => (
        <CartaoDaVaga key={vaga.id} vaga={vaga} casaId={casaId} porChamada={porChamada} abertas={comDobras([...dobras.abertas, ...caminho])} />
      ))}
    </ul>
  );
  const resto = vagas.slice(VAGAS_A_VISTA);
  const mais = `${situacao}-mais`;
  return (
    <>
      {lista(vagas.slice(0, VAGAS_A_VISTA), doGrupo)}
      {resto.length > 0 ? (
        <Dobra nome={mais} grupo={t.situacao[situacao]} fechado={preencher(t.verMais, { n: resto.length })} aberto={t.verMenos} sinais={sinaisDe(resto, porChamada)} dobras={dobras}>
          {lista(resto, [...doGrupo, mais])}
        </Dobra>
      ) : null}
    </>
  );
}

/** `abertas`: o pedaço do endereço que faz o painel voltar como estava. */
function CartaoDaVaga({ vaga, casaId, porChamada, abertas }: { vaga: VagaNaTela; casaId: string; porChamada: PorChamada; abertas: string }) {
  // Sem saber o que espera resposta, a frase de cima é o aviso, e o que foi lido da chamada vem depois.
  const historico = vaga.soPorChamada && porChamada[vaga.id]?.naoLida ? historicoDaChamada(porChamada[vaga.id] ?? null, vaga.saida) : null;
  return (
    // O toque vale no cartão inteiro: o link da função se estica por cima dele. Não pôr outro link ou botão aqui dentro.
    <li className="relative flex flex-col gap-1 rounded-cartao border border-borda bg-superficie p-4">
      <p className="flex flex-wrap items-baseline justify-between gap-2">
        <Link to={`${enderecoDaVaga(casaId, vaga)}${abertas}`} className="-my-2 py-2 text-lg font-bold underline underline-offset-4 after:absolute after:inset-0 after:rounded-cartao first-letter:uppercase">
          {vaga.funcao}
        </Link>
        <span className="text-sm font-semibold">{vaga.soPorChamada ? t.porChamada.rotulo : t.estado[vaga.rotulo]}</span>
      </p>
      <p>
        {vaga.dia} · {vaga.horario} · {vaga.valor}
      </p>
      {vaga.estado === "cancelada" || ((vaga.posicoes === 0 || (vaga.naoOferecida && vaga.ocupadas === 0)) && !vaga.soPorChamada) ? null : (
        <>
          <p className="text-tinta-suave">{vaga.soPorChamada ? fraseDaChamada(porChamada[vaga.id] ?? null, vaga.saida) : preencher(t.posicoes, { ocupadas: vaga.ocupadas, total: vaga.posicoes })}</p>
          {historico ? <p className="text-tinta-suave">{historico}</p> : null}
        </>
      )}
      {vaga.soPorChamada && oQueFazerSemNinguem(porChamada[vaga.id] ?? null) ? <p>{oQueFazerSemNinguem(porChamada[vaga.id] ?? null)}</p> : null}
      {vaga.candidatosPendentes > 0 ? <p>{preencher(t.candidatos, { n: vaga.candidatosPendentes })}</p> : null}
      {vaga.presencasPendentes > 0 ? <p>{preencher(t.checkinsPendentes, { n: vaga.presencasPendentes })}</p> : null}
      {vaga.atrasados > 0 ? <p>{preencher(t.atrasados, { n: vaga.atrasados })}</p> : null}
      {vaga.republicavelEmUrgencia > 0 ? <p>{preencher(t.republicar, { n: vaga.republicavelEmUrgencia })}</p> : null}
      {fraseForaDeOferta(vaga) ? <p>{fraseForaDeOferta(vaga)}</p> : null}
      {vaga.buscaEncerrada && vaga.estado !== "cancelada" ? <p>{t.buscaEncerrada}</p> : null}
      {vaga.alertaVagaVazia ? <p className="font-semibold">{t.alertaVagaVazia}</p> : null}
      {vaga.oculta ? <p className="font-semibold">{t.oculta}</p> : null}
    </li>
  );
}

// TELA PROVISÓRIA: substituir pelo high-fi do Fabrício
/** Cada vaga por chamada que não foi lida agora fica com o que já se sabia dela; o resto do painel atualiza. */
function comAsChamadas(novo: unknown, antes: unknown) {
  const lido = novo as { porChamada?: PorChamada } | undefined;
  const ja = (antes as { porChamada?: PorChamada } | undefined)?.porChamada ?? {};
  const voltam = Object.entries(lido?.porChamada ?? {}).flatMap(([id, vaga]) => (vaga.naoLida && ja[id] && !ja[id].naoLida ? [[id, ja[id]] as const] : []));
  return voltam.length ? { ...lido, porChamada: { ...lido?.porChamada, ...Object.fromEntries(voltam) } } : null;
}

export default function PainelDaCasa({ loaderData }: Route.ComponentProps) {
  useSeAtualiza({ remendar: comAsChamadas });
  if (loaderData.estado !== "ok") {
    return (
      <main className="mx-auto flex min-h-dvh max-w-2xl flex-col justify-center gap-6 p-6">
        <h1 className="font-titulo text-3xl font-bold">{t.titulo}</h1>
        <p role="status"><FraseDeFalha frase={MENSAGEM[loaderData.estado]} /></p>
        {loaderData.estado === "indisponivel" ? <TentarDeNovo /> : null}
        {loaderData.estado === "sem_casa" ? (
          <Link to="/casa/cadastro" className={classeDoBotao}>
            {contratanteCadastro.abrir}
          </Link>
        ) : null}
        <Link to="/conta" className="inline-flex min-h-11 items-center font-semibold underline underline-offset-4">
          {contaDados.abrir}
        </Link>
        <Link to="/" className="min-h-11 font-semibold underline underline-offset-4">
          {t.voltarAoInicio}
        </Link>
      </main>
    );
  }

  const { casa, outrasCasas, grupos, porChamada, checkinsPendentes, publicada, conferir } = loaderData;
  return (
    <main className="mx-auto flex min-h-dvh max-w-2xl flex-col gap-6 p-6">
      <header className="flex flex-col gap-2">
        <p className="font-titulo text-xl font-bold">{casa.nome}</p>
        <h1 className="font-titulo text-3xl font-bold">{t.titulo}</h1>
        <p className="text-tinta-suave">{t.subtitulo}</p>
      </header>

      {publicada ? <p role="status" className="font-semibold">{t.publicada}</p> : null}
      {publicada && conferir ? <p role="status">{duvidaAoPublicar.confiraVaga}</p> : null}
      {checkinsPendentes > 0 ? <p className="font-semibold">{preencher(t.checkinsPendentes, { n: checkinsPendentes })}</p> : null}

      <Link to={`/painel/publicar?casa=${casa.id}`} className={classeDoBotao}>
        {t.publicar}
      </Link>
      <Link to={`/casa/turnos?casa=${casa.id}`} className="inline-flex min-h-11 items-center font-semibold underline underline-offset-4">
        {contratanteTurno.lista.titulo}
      </Link>
      <Link to={`/painel/escala?casa=${casa.id}`} className="inline-flex min-h-11 items-center font-semibold underline underline-offset-4">
        {textos.contratanteEscala.abrir}
      </Link>
      <Link to={`/casa/busca?casa=${casa.id}`} className="inline-flex min-h-11 items-center font-semibold underline underline-offset-4">
        {textos.contratanteBusca.abrir}
      </Link>
      {loaderData.profissionaisLigado ? (
        <Link to={`/casa/profissionais?casa=${casa.id}`} className="inline-flex min-h-11 items-center font-semibold underline underline-offset-4">
          {contratanteProfissionais.abrir}
        </Link>
      ) : null}
      <Link to={`/casa/membros?casa=${casa.id}`} className="inline-flex min-h-11 items-center font-semibold underline underline-offset-4">
        {textos.contratanteMembros.abrir}
      </Link>
      <Link to={`/casa/equipe?casa=${casa.id}`} className="inline-flex min-h-11 items-center font-semibold underline underline-offset-4">
        {textos.contratanteEquipe.abrir}
      </Link>
      <Link to="/conta" className="inline-flex min-h-11 items-center font-semibold underline underline-offset-4">
        {contaDados.abrir}
      </Link>

      {grupos.length === 0 ? <p>{t.vazio}</p> : null}
      {Object.values(porChamada).some((vaga) => vaga.naoLida) ? <NaoDeuParaConferir frase={loaderData.semRepetir ? t.porChamada.naoConferidas : textos.contratanteChamadas.erros.carregar} /> : null}
      <Grupos key={casa.id} grupos={grupos} casaId={casa.id} porChamada={porChamada} abertasNoEndereco={loaderData.abertas} />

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
