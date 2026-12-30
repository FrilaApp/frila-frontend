import { useEffect, useRef } from "react";
import { Form, Link, redirect, useNavigation, useSearchParams } from "react-router";

import { falhaAoLer } from "../../textos/falha-ao-ler";
import { EnvioEmDuvida, semDuvida } from "../../componentes/envio-em-duvida";
import { ErroGeral } from "../../componentes/erro-de-formulario";
import { EscreverAoSuporte } from "../../componentes/escrever-ao-suporte";
import { focarNoMeioDaTela } from "../../componentes/foco-no-erro";
import { FraseDeFalha } from "../../componentes/frase-de-falha";
import { TentarDeNovo } from "../../componentes/tentar-de-novo";
import { semRepetir } from "../../servidor/sessao";
import { escolherCandidato, lerCandidatos, candidatosParaATela } from "../../servidor/contratante/candidatos";
import { escolherCasa, lerMinhasCasas } from "../../servidor/contratante/casa";
import { lerVagasPorChamada, publicarParaTodos } from "../../servidor/contratante/chamadas";
import { detalheDaVaga, lerPainelDaVaga, podeCancelarVaga, podePararDeProcurar } from "../../servidor/contratante/painel";
import { dataInicioDentroDoLimite, dataMaximaInicioVaga, dataNoDf, ehUuid, horarioEmUtc } from "../../servidor/contratante/publicar-vaga";
import { cancelarVaga, chaveDaCopia, pararDeProcurar, republicarRestantes, republicarVaga } from "../../servidor/contratante/vagas";
import { apiDoUsuario, pararDeProcurarLigado } from "../../servidor/deste-ambiente";
import { exigirSessao } from "../../servidor/guarda";
import { duvidaNaCasa } from "../../textos/envio-em-duvida-casa";
import { acompanharEnvio } from "../../servidor/sem-resposta";
import { contratanteTurno } from "../../textos/contratante-turno";
import { textos } from "../../textos/pt-BR";
import { PUBLICAR_VAGA_NOVA, SEM_ENDERECO_OU_RESPONSAVEL } from "../../textos/vaga-sem-endereco";
import { useSeAtualiza } from "../../pwa/se-atualiza";
import type { Route } from "./+types/vaga";
import { comDobras, dobrasDoEndereco, enderecoDaVaga, enviandoEste, fraseDaChamada, fraseForaDeOferta, historicoDaChamada, instanteDoEndereco, oQueFazerSemNinguem, preencher, rotuloDosRestantes } from "./comum";

const t = textos.contratante.vaga;
const tp = textos.contratante.painel;
const ta = textos.contratante.acoes;
const tc = textos.contratanteChamadas;

/** O aviso de sucesso vem do endereço: o envio que cai depois dele abre a dúvida e o tira (ver `pwa/sem-internet.tsx`). */
export const handle = { duvidaSemResposta: true };

export function meta() {
  return [{ title: t.tituloDaAba }, { name: "robots", content: "noindex" }];
}

export async function loader({ request, params, context }: Route.LoaderArgs) {
  const sessao = exigirSessao(context);
  const api = apiDoUsuario(sessao);
  const endereco = new URL(request.url);

  const leitura = await lerMinhasCasas(api);
  if (leitura.estado === "sem_sessao") throw redirect("/entrar");
  const casa = leitura.estado === "ok" ? escolherCasa(leitura.casas, endereco.searchParams.get("casa")) : null;
  // A marca separa a casa que não deu para ler agora da que a pessoa não tem mais.
  if (!casa) throw redirect(leitura.estado === "indisponivel" ? "/painel?falha=1" : "/painel");

  const agora = new Date();
  const painel = await lerPainelDaVaga(api, casa.id, params.vagaId, instanteDoEndereco(endereco.searchParams.get("inicio")), agora);
  if (painel.estado === "sem_sessao") throw redirect("/entrar");
  if (painel.estado !== "ok") return { estado: painel.estado, casaId: casa.id, ...semRepetir(sessao) } as const;
  const vaga = detalheDaVaga(painel.painel, params.vagaId, agora);
  if (!vaga) return { estado: "nao_encontrada", casaId: casa.id } as const;

  // Candidatos só no modo seleção e com a vaga aberta: no urgência quem aceita primeiro já fica com o lugar.
  const comCandidatos = vaga.modo === "selecao" && vaga.estado === "publicada";
  const candidatos = comCandidatos ? await lerCandidatos(api, vaga.id) : null;
  if (candidatos?.estado === "sem_sessao") throw redirect("/entrar");

  return {
    estado: "ok",
    casaId: casa.id,
    vaga,
    porChamada: (await lerVagasPorChamada(api, [vaga], agora))[vaga.id] ?? null,
    candidatos: candidatos?.estado === "ok" ? candidatosParaATela(candidatos.candidatos) : null,
    candidatosIndisponiveis: comCandidatos && candidatos?.estado !== "ok",
    escolhido: endereco.searchParams.get("escolhido") === "1",
    // Só vira link se for um turno desta vaga: o endereço pode ter sido escrito à mão.
    turnoEscolhido: vaga.lista.find((posicao) => posicao.turnoId !== null && posicao.turnoId === endereco.searchParams.get("turno"))?.turnoId ?? null,
    cancelada: endereco.searchParams.get("cancelada") === "1",
    // Com a presença de alguém confirmada, o servidor que tem "Parar de procurar" recusa cancelar a vaga inteira.
    podeCancelar: podeCancelarVaga(vaga, agora) && !(pararDeProcurarLigado() && vaga.lista.some((posicao) => posicao.verificacao === "verificado")),
    podeParar: pararDeProcurarLigado() && podePararDeProcurar(vaga),
    // Uma chave por formulário de republicação: o reenvio devolve a mesma vaga nova.
    chaves: { repetir: crypto.randomUUID(), restantes: crypto.randomUUID(), publicar: crypto.randomUUID() },
    dataMinima: dataNoDf(agora),
    dataMaxima: dataMaximaInicioVaga(agora),
    ...semRepetir(sessao),
  } as const;
}

type Onde = "escolher" | "cancelar" | "parar" | "repetir" | "restantes" | "publicar";
type Retorno = { erro: string; onde: Onde; chave?: string; motivo?: string };

export async function action({ request, params, context }: Route.ActionArgs): Promise<Retorno> {
  const sessao = exigirSessao(context);
  const envio = acompanharEnvio(apiDoUsuario(sessao));
  const api = envio.api;
  const formulario = await request.formData();
  const campo = (nome: string) => String(formulario.get(nome) ?? "").trim();
  const casaId = campo("casa");
  const intencao = campo("intencao") as Onde;
  const chave = campo("chave");
  const vaga = params.vagaId;
  const endereco = new URL(request.url).searchParams;
  const dobras = comDobras(dobrasDoEndereco(endereco.get("abertas")));
  const aqui = `${enderecoDaVaga(casaId, { id: vaga, inicioEm: endereco.get("inicio") })}${dobras}`;
  if (!ehUuid(casaId) || !ehUuid(vaga)) return { erro: ta.erros.formularioVelho, onde: intencao };

  if (intencao === "cancelar") {
    const motivo = campo("motivo");
    if (motivo.length < 3) return { erro: ta.erros.motivo_curto, onde: "cancelar", motivo };
    const cancelamento = await cancelarVaga(api, vaga, motivo);
    if (cancelamento.ok) throw redirect(`${aqui}&cancelada=1`);
    if (cancelamento.motivo === "sem_sessao") throw redirect("/entrar");
    return envio.comDuvida({ erro: ta.erros[cancelamento.motivo], onde: "cancelar", motivo });
  }

  if (intencao === "parar") {
    // Esconder o botão não basta: sem a chave, o envio feito à mão também não sai.
    if (!pararDeProcurarLigado()) return { erro: ta.erros.indisponivel, onde: "parar" };
    const parada = await pararDeProcurar(api, vaga);
    if (parada.ok) throw redirect(aqui);
    if (parada.motivo === "sem_sessao") throw redirect("/entrar");
    return envio.comDuvida({ erro: ta.erros[parada.motivo], onde: "parar" });
  }

  if (intencao === "publicar") {
    // Repetir devolve a mesma vaga nova: o servidor a reconhece pela vaga da chamada.
    const publicacao = await publicarParaTodos(api, vaga, chave);
    if (publicacao.ok) throw redirect(`/painel?casa=${casaId}${dobras}&publicada=1`);
    if (publicacao.motivo === "sem_sessao") throw redirect("/entrar");
    return envio.comDuvida({ erro: tc.erros[publicacao.motivo], onde: "publicar", chave });
  }

  if (intencao === "repetir" || intencao === "restantes") {
    if (!ehUuid(chave)) return { erro: ta.erros.formularioVelho, onde: intencao };
    let resultado;
    if (intencao === "repetir") {
      const quando = [campo("dia"), campo("inicio"), campo("fim")] as const;
      const horario = horarioEmUtc(...quando);
      if (!horario) return { erro: ta.erros.dia, onde: "repetir", chave };
      if (!dataInicioDentroDoLimite(quando[0])) return { erro: textos.contratante.publicar.erros.diaAlemDoLimite, onde: "repetir", chave };
      resultado = await republicarVaga(api, { vaga_id: vaga, ...horario, chave: await chaveDaCopia(chave, ...quando) });
    } else {
      resultado = await republicarRestantes(api, vaga, chave);
    }
    if (resultado.ok) throw redirect(`/painel?casa=${casaId}${dobras}&publicada=1`);
    if (resultado.motivo === "sem_sessao") throw redirect("/entrar");
    // A mesma chave volta para o formulário: o reenvio depois de uma queda não publica duas cópias.
    return envio.comDuvida({ erro: ta.erros[resultado.motivo], onde: intencao, chave });
  }

  const candidatura = campo("candidatura_id");
  if (!ehUuid(candidatura)) return { erro: t.erros.formularioVelho, onde: "escolher" };
  const escolha = await escolherCandidato(api, candidatura);
  if (escolha.ok) throw redirect(`${aqui}&escolhido=1${ehUuid(escolha.turnoId) ? `&turno=${escolha.turnoId}` : ""}`);
  if (escolha.motivo === "sem_sessao") throw redirect("/entrar");
  return envio.comDuvida({ erro: t.erros[escolha.motivo], onde: "escolher" });
}

const MENSAGEM = { sem_permissao: tp.semPermissao, conta_suspensa: tp.contaSuspensa, indisponivel: falhaAoLer.vaga, nao_encontrada: t.naoEncontrada } as const;

// TELA PROVISÓRIA: substituir pelo high-fi do Fabrício
type ParteDaVaga = { candidatos?: unknown; candidatosIndisponiveis?: boolean; porChamada?: { naoLida?: boolean } | null } | undefined;
/** Os candidatos e a chamada que não vieram ficam como estavam; a vaga atualiza. */
function comAsPartesDaVaga(novo: unknown, antes: unknown) {
  const [lido, ja] = [novo as ParteDaVaga, antes as ParteDaVaga];
  const candidatos = lido?.candidatosIndisponiveis && ja?.candidatos ? { candidatos: ja.candidatos, candidatosIndisponiveis: false } : null;
  const chamada = lido?.porChamada?.naoLida && ja?.porChamada && !ja.porChamada.naoLida ? { porChamada: ja.porChamada } : null;
  return candidatos || chamada ? { ...lido, ...candidatos, ...chamada } : null;
}

export default function VagaDaCasa({ loaderData, actionData }: Route.ComponentProps) {
  useSeAtualiza({ envio: actionData, remendar: comAsPartesDaVaga });
  const navegacao = useNavigation();
  const enviando = navegacao.state !== "idle";
  const [busca] = useSearchParams();
  // Os grupos que estavam abertos no painel voltam com a pessoa.
  const dobras = comDobras(dobrasDoEndereco(busca.get("abertas")));
  const voltar = (
    <Link to={`/painel?casa=${loaderData.casaId}${dobras}`} className="min-h-11 font-semibold underline underline-offset-4">
      {t.voltar}
    </Link>
  );
  if (loaderData.estado !== "ok") {
    return (
      <main className="mx-auto flex min-h-dvh max-w-2xl flex-col gap-6 p-6">
        {voltar}
        <p role="status"><FraseDeFalha frase={MENSAGEM[loaderData.estado]} /></p>
        {loaderData.estado === "indisponivel" ? <TentarDeNovo /> : null}
      </main>
    );
  }

  const { vaga, porChamada, candidatos, casaId } = loaderData;
  // Sem saber o que espera resposta, o título é o aviso, e o que foi lido da chamada vem depois.
  const historico = porChamada?.naoLida ? historicoDaChamada(porChamada, vaga.saida) : null;
  // Em dúvida, `actionData` guarda só os dados (chave e motivo): os avisos de erro não saem, nem os do endereço.
  const certa = semDuvida(actionData);
  const avisar = certa === actionData;
  // Com gente no turno, a frase vai no lugar vazio; sem ninguém, ou se o servidor já tirou o lugar, no alto.
  const fraseNoLugar = vaga.naoOferecida && vaga.ocupadas > 0;
  const fraseNoAlto = vaga.naoOferecida && !(fraseNoLugar && vaga.lista.some((posicao) => posicao.estado === "aberta"));
  return (
    <main className="mx-auto flex min-h-dvh max-w-2xl flex-col gap-6 p-6">
      {voltar}
      <EnvioEmDuvida resposta={actionData} frase={duvidaNaCasa.vaga} para="painel" casa={casaId} />
      <header className="flex flex-col gap-1">
        <h1 className="font-titulo text-3xl font-bold first-letter:uppercase">{vaga.funcao}</h1>
        <p>
          {vaga.dia} · {vaga.horario} · {vaga.valor}
        </p>
        <p className="text-tinta-suave">
          {vaga.soPorChamada ? tp.porChamada.rotulo : `${tp.estado[vaga.rotulo]} · ${t.modo[vaga.modo]}`} · {t.onde}: {vaga.local}, {vaga.regiao}
        </p>
        {fraseNoAlto && fraseForaDeOferta(vaga) ? <p className="font-semibold">{fraseForaDeOferta(vaga)}</p> : null}
        {vaga.buscaEncerrada && vaga.estado !== "cancelada" ? (
          <p role="status" className="font-semibold">
            {tp.buscaEncerrada}
          </p>
        ) : null}
        {vaga.oculta ? <p className="font-semibold">{tp.oculta}</p> : null}
        {vaga.alertaVagaVazia ? <p className="font-semibold">{tp.alertaVagaVazia}</p> : null}
      </header>

      {vaga.soPorChamada ? (
        <section className="flex flex-col gap-3 rounded-cartao border border-borda bg-superficie p-4" aria-labelledby="titulo-chamada">
          <h2 id="titulo-chamada" className="font-titulo text-xl font-bold">
            {fraseDaChamada(porChamada, vaga.saida)}
          </h2>
          {porChamada?.naoLida ? <TentarDeNovo /> : null}
          {historico ? <p>{historico}</p> : null}
          <p>{oQueFazerSemNinguem(porChamada) ?? tp.porChamada.explicacao}</p>
          {porChamada?.podePublicar ? (
            <Form method="post" className="flex flex-col gap-3">
              <input type="hidden" name="intencao" value="publicar" />
              <input type="hidden" name="casa" value={casaId} />
              <input type="hidden" name="chave" value={(actionData?.onde === "publicar" && actionData.chave) || loaderData.chaves.publicar} />
              <p id="efeito-publicar" className="text-sm text-tinta-suave">
                {tc.efeitoDoPublicar}
              </p>
              <button type="submit" disabled={enviando} aria-describedby="efeito-publicar" className={classeDoBotaoLaranja}>
                {enviandoEste(navegacao, "publicar") ? tc.publicando : tc.publicar}
              </button>
            </Form>
          ) : null}
          <Recusa actionData={actionData} onde="publicar" casaId={casaId} />
          {porChamada?.podeChamar ? (
            <Link to={`/casa/busca?casa=${casaId}&vaga=${vaga.id}`} className="inline-flex min-h-11 items-center font-semibold underline underline-offset-4">
              {tc.chamarOutra}
            </Link>
          ) : null}
          <Link to={`/casa/chamadas?casa=${casaId}`} className="inline-flex min-h-11 items-center font-semibold underline underline-offset-4">
            {tc.abrir}
          </Link>
        </section>
      ) : null}
      {avisar && loaderData.escolhido ? <p role="status" className="font-semibold">{t.escolhido}</p> : null}
      {avisar && loaderData.escolhido && loaderData.turnoEscolhido ? (
        <Link to={`/casa/turnos/${loaderData.turnoEscolhido}?casa=${casaId}`} className="inline-flex min-h-11 items-center font-semibold underline underline-offset-4">
          {contratanteTurno.turno.titulo}
        </Link>
      ) : null}
      {avisar && loaderData.cancelada ? <p role="status" className="font-semibold">{ta.cancelada}</p> : null}
      {certa?.onde === "escolher" ? <ErroGeral focar={certa}>{certa.erro}</ErroGeral> : null}

      {/* Vaga cancelada não tem lugar valendo: seria "0 de 0 confirmados". Quem estava nela segue em Turnos da casa. */}
      {vaga.estado === "cancelada" || vaga.lista.length === 0 ? null : (
        <section className="flex flex-col gap-3" aria-labelledby="titulo-lugares">
          <h2 id="titulo-lugares" className="font-titulo text-xl font-bold">
            {t.posicoes}
            {vaga.posicoes === 0 || (vaga.naoOferecida && vaga.ocupadas === 0) ? null : ` · ${preencher(tp.posicoes, { ocupadas: vaga.ocupadas, total: vaga.posicoes })}`}
          </h2>
          <ul className="flex flex-col gap-2">
            {vaga.lista.map((posicao) => (
              <li key={posicao.id} className="flex flex-col gap-1 rounded-cartao border border-borda bg-superficie p-4">
                <p className="flex flex-wrap justify-between gap-2">
                  {posicao.profissional && posicao.turnoId ? (
                    <Link to={`/casa/turnos/${posicao.turnoId}?casa=${casaId}`} className="inline-flex min-h-11 items-center font-bold underline underline-offset-4">
                      {posicao.profissional}
                    </Link>
                  ) : (
                    <strong>{posicao.profissional ?? t.vazia}</strong>
                  )}
                  {vaga.naoOferecida && posicao.estado === "aberta" ? null : <span className="text-sm font-semibold">{t.posicao[posicao.estado]}</span>}
                </p>
                {fraseNoLugar && posicao.estado === "aberta" ? <p>{tp.lugarNaoOferecido}</p> : null}
                {posicao.aCaminho ? <p>{t.aCaminho}</p> : null}
                {posicao.emAtraso ? <p className="font-semibold">{t.emAtraso}</p> : null}
                {posicao.verificacao ? <p className="text-tinta-suave">{t.verificacao[posicao.verificacao]}</p> : null}
                {posicao.motivoDoCancelamento ? <p className="wrap-anywhere text-tinta-suave">{preencher(t.motivoDoCancelamento, { motivo: posicao.motivoDoCancelamento })}</p> : null}
              </li>
            ))}
          </ul>
        </section>
      )}

      {/* Recusado o cancelamento, o botão vai para junto da frase que o sugere. */}
      {loaderData.podeParar && !cancelamentoRecusado(actionData, loaderData.podeCancelar) ? <PararDeProcurar casaId={casaId} actionData={actionData} navegacao={navegacao} /> : null}
      {loaderData.podeParar ? null : <Recusa actionData={actionData} onde="parar" />}

      {candidatos || loaderData.candidatosIndisponiveis ? (
        <section className="flex flex-col gap-3" aria-labelledby="titulo-candidatos">
          <h2 id="titulo-candidatos" className="font-titulo text-xl font-bold">
            {t.candidatos}
          </h2>
          <p className="text-tinta-suave">{t.ordemDeChegada}</p>
          {loaderData.candidatosIndisponiveis ? <p role="status">{t.candidatosIndisponiveis}</p> : null}
          {candidatos?.length === 0 ? <p>{t.semCandidatos}</p> : null}
          <ol className="flex flex-col gap-2">
            {candidatos?.map((candidato) => (
              <li key={candidato.candidaturaId} className="flex flex-col gap-2 rounded-cartao border border-borda bg-superficie p-4">
                <p className="flex flex-wrap items-baseline justify-between gap-2">
                  <Link
                    to={`/casa/profissionais/${candidato.profissionalId}?volta=${encodeURIComponent(`${enderecoDaVaga(casaId, vaga)}${dobras}`)}`}
                    className="text-lg font-bold underline underline-offset-4"
                  >
                    {candidato.nome}
                  </Link>
                  {candidato.daEquipe ? <span className="text-sm font-semibold">{t.daEquipe}</span> : null}
                </p>
                <p>{candidato.chamariamDeNovo ? preencher(t.chamariamDeNovo, candidato.chamariamDeNovo) : t.semHistorico}</p>
                <p className="text-tinta-suave">
                  {preencher(t.turnosRealizados, { n: candidato.turnosRealizados })}
                  {candidato.comparecimento
                    ? ` · ${preencher(candidato.comparecimento.considerados === 1 ? t.comparecimentoUm : t.comparecimento, { porcento: candidato.comparecimento.porcento, n: candidato.comparecimento.considerados })}`
                    : null}
                </p>
                <p className="text-sm text-tinta-suave">{preencher(t.chegouEm, { quando: candidato.chegouEm })}</p>
                <Form method="post">
                  <input type="hidden" name="intencao" value="escolher" />
                  <input type="hidden" name="casa" value={casaId} />
                  <input type="hidden" name="candidatura_id" value={candidato.candidaturaId} />
                  <button type="submit" disabled={enviando} className="min-h-12 w-full rounded-controle bg-acao px-4 text-xl font-bold text-sobre-acao disabled:opacity-60">
                    {enviandoEste(navegacao, "escolher", candidato.candidaturaId) ? t.escolhendo : t.escolher}
                  </button>
                </Form>
              </li>
            ))}
          </ol>
        </section>
      ) : null}
      <Acoes loaderData={loaderData} actionData={actionData} navegacao={navegacao} />
    </main>
  );
}

const classeDoCampo = "min-h-12 w-full rounded-controle border border-borda bg-superficie px-4 text-lg";
const classeDoBotaoLaranja = "min-h-12 w-full rounded-controle bg-acao px-4 text-xl font-bold text-sobre-acao disabled:opacity-60";
const classeDoBotaoDeBorda = "min-h-12 w-full rounded-controle border-2 border-tinta px-4 text-lg font-bold disabled:opacity-60";

type Dados = Extract<Route.ComponentProps["loaderData"], { estado: "ok" }>;

function Erro({ actionData, onde, id }: { actionData: Retorno | undefined; onde: Onde; id?: string }) {
  const certa = semDuvida(actionData);
  return certa?.onde === onde ? <ErroGeral id={id}>{certa.erro}</ErroGeral> : null;
}

/** Leva a pessoa à recusa: o botão do envio pode ter sumido quando a tela releu a vaga, ou a frase sair fora da vista. */
function Recusa({ actionData, onde, casaId }: { actionData: Retorno | undefined; onde: Onde; casaId?: string }) {
  const aviso = useRef<HTMLDivElement>(null);
  useEffect(() => {
    if (actionData && aviso.current) focarNoMeioDaTela(aviso.current);
  }, [actionData]);
  const certa = semDuvida(actionData);
  return certa?.onde === onde ? (
    <ErroGeral ref={aviso} tabIndex={-1}>
      <p>{certa.erro}</p>
      {certa.erro === SEM_ENDERECO_OU_RESPONSAVEL && casaId ? (
        <Link to={`/painel/publicar?casa=${casaId}`} className="inline-flex min-h-11 items-center self-start font-semibold underline underline-offset-4">
          {PUBLICAR_VAGA_NOVA}
        </Link>
      ) : null}
      {certa.erro === ta.erros.cadastro_da_casa ? <EscreverAoSuporte /> : null}
    </ErroGeral>
  ) : null;
}

/** A vaga não se cancela mais, por qualquer dos dois motivos: não adianta mostrar o formulário de novo. */
const semVolta = (actionData: Retorno | undefined) =>
  semDuvida(actionData)?.onde === "cancelar" && (actionData?.erro === ta.erros.presenca_confirmada || actionData?.erro === ta.erros.vaga_encerrada);
const cancelamentoRecusado = (actionData: Retorno | undefined, podeCancelar: boolean) => semDuvida(actionData)?.onde === "cancelar" && (!podeCancelar || semVolta(actionData));

/** A ajuda é por turno: um botão para cada pessoa confirmada, com o nome quando há mais de uma. Sem ninguém, não há botão a citar. */
function AjudaDepoisDaRecusa({ vaga, casaId }: { vaga: Dados["vaga"]; casaId: string }) {
  const comTurno = vaga.lista.filter((posicao) => posicao.turnoId && posicao.estado !== "cancelada");
  return comTurno.length > 0 ? (
    <>
      <p>{textos.suporte.depoisDaRecusa}</p>
      {comTurno.map((posicao) => (
        <Link key={posicao.id} to={`/suporte/${posicao.turnoId}?casa=${casaId}`} className="inline-flex min-h-11 items-center font-semibold underline underline-offset-4">
          {comTurno.length > 1 && posicao.profissional ? `${textos.suporte.link} · ${posicao.profissional}` : textos.suporte.link}
        </Link>
      ))}
    </>
  ) : null;
}

/** `<details>` pede a confirmação também sem JavaScript: abrir mostra o que acontece, fechar desiste. */
function PararDeProcurar({ casaId, actionData, navegacao }: { casaId: string; actionData: Retorno | undefined; navegacao: ReturnType<typeof useNavigation> }) {
  return (
    <details open={actionData?.onde === "parar" || undefined}>
      <summary className={`flex cursor-pointer list-none items-center justify-center [&::-webkit-details-marker]:hidden ${classeDoBotaoDeBorda}`}>{ta.parar}</summary>
      <Form method="post" className="flex flex-col gap-3 pt-3">
        <h2 className="font-titulo text-xl font-bold">{ta.pararPergunta}</h2>
        <p id="efeito-de-parar">{ta.pararEfeito}</p>
        <input type="hidden" name="intencao" value="parar" />
        <input type="hidden" name="casa" value={casaId} />
        <button type="submit" disabled={navegacao.state !== "idle"} aria-describedby="efeito-de-parar" className={classeDoBotaoDeBorda}>
          {enviandoEste(navegacao, "parar") ? ta.parando : ta.pararAgora}
        </button>
        <Recusa actionData={actionData} onde="parar" />
      </Form>
    </details>
  );
}

function Acoes({ loaderData, actionData, navegacao }: { loaderData: Dados; actionData: Retorno | undefined; navegacao: ReturnType<typeof useNavigation> }) {
  const enviando = navegacao.state !== "idle";
  const { vaga, casaId, chaves, podeCancelar, podeParar } = loaderData;
  const chaveDe = (onde: "repetir" | "restantes") => (actionData?.onde === onde && actionData.chave) || chaves[onde];
  const erroDoMotivo = semDuvida(actionData)?.onde === "cancelar" && (actionData?.erro === ta.erros.motivo_curto || actionData?.erro === ta.erros.motivo_recusado);
  const campoMotivo = useRef<HTMLInputElement>(null);
  useEffect(() => {
    if (erroDoMotivo && campoMotivo.current) focarNoMeioDaTela(campoMotivo.current);
  }, [actionData, erroDoMotivo]);
  return (
    <>
      {vaga.republicavelEmUrgencia > 0 ? (
        <section className="flex flex-col gap-3" aria-labelledby="titulo-restantes">
          <h2 id="titulo-restantes" className="font-titulo text-xl font-bold">
            {ta.restantesTitulo}
          </h2>
          <p className="text-tinta-suave">{ta.restantesAjuda}</p>
          <Form method="post">
            <input type="hidden" name="intencao" value="restantes" />
            <input type="hidden" name="casa" value={casaId} />
            <input type="hidden" name="chave" value={chaveDe("restantes")} />
            <button type="submit" disabled={enviando} className={classeDoBotaoLaranja}>
              {rotuloDosRestantes(vaga.republicavelEmUrgencia)}
            </button>
          </Form>
          <Recusa actionData={actionData} onde="restantes" casaId={casaId} />
        </section>
      ) : null}

      <section className="flex flex-col gap-3" aria-labelledby="titulo-repetir">
        <h2 id="titulo-repetir" className="font-titulo text-xl font-bold">
          {ta.repetirTitulo}
        </h2>
        <p className="text-tinta-suave">{ta.repetirAjuda}</p>
        <Form method="post" className="flex flex-col gap-3" noValidate>
          <input type="hidden" name="intencao" value="repetir" />
          <input type="hidden" name="casa" value={casaId} />
          <input type="hidden" name="chave" value={chaveDe("repetir")} />
          <label className="flex flex-col gap-2 font-semibold">
            {textos.contratante.publicar.dia}
            <input name="dia" type="date" min={loaderData.dataMinima} max={loaderData.dataMaxima} required className={classeDoCampo} />
          </label>
          <div className="grid grid-cols-2 gap-3">
            <label className="flex flex-col gap-2 font-semibold">
              {textos.contratante.publicar.inicio}
              <input name="inicio" type="time" required className={classeDoCampo} />
            </label>
            <label className="flex flex-col gap-2 font-semibold">
              {textos.contratante.publicar.fim}
              <input name="fim" type="time" required className={classeDoCampo} />
            </label>
          </div>
          <p className="text-sm text-tinta-suave">{textos.contratante.publicar.ajudaDoHorario}</p>
          <button type="submit" disabled={enviando} className={classeDoBotaoDeBorda}>
            {enviandoEste(navegacao, "repetir") ? ta.repetindo : ta.repetir}
          </button>
        </Form>
        <Recusa actionData={actionData} onde="repetir" casaId={casaId} />
      </section>

      {cancelamentoRecusado(actionData, podeCancelar) ? (
        <section className="flex flex-col gap-3" aria-labelledby="titulo-cancelar">
          <h2 id="titulo-cancelar" className="font-titulo text-xl font-bold">
            {ta.cancelarTitulo}
          </h2>
          <Recusa actionData={actionData} onde="cancelar" />
          {actionData?.erro === ta.erros.presenca_confirmada ? <AjudaDepoisDaRecusa vaga={vaga} casaId={casaId} /> : null}
          {podeParar && semVolta(actionData) ? <p>{ta.podeParar}</p> : null}
          {podeParar ? <PararDeProcurar casaId={casaId} actionData={actionData} navegacao={navegacao} /> : null}
        </section>
      ) : podeCancelar ? (
        <section className="flex flex-col gap-3" aria-labelledby="titulo-cancelar">
          <h2 id="titulo-cancelar" className="font-titulo text-xl font-bold">
            {ta.cancelarTitulo}
          </h2>
          <p className="text-tinta-suave">{ta.cancelarAjuda}</p>
          <Form method="post" className="flex flex-col gap-3">
            <input type="hidden" name="intencao" value="cancelar" />
            <input type="hidden" name="casa" value={casaId} />
            <label className="font-semibold" htmlFor="motivo">
              {ta.motivo}
            </label>
            <p id="sem-dado-de-saude" className="font-semibold">
              {ta.semDadoDeSaude}
            </p>
            <input
              ref={campoMotivo}
              id="motivo"
              name="motivo"
              type="text"
              required
              minLength={3}
              defaultValue={actionData?.motivo ?? ""}
              aria-invalid={erroDoMotivo ? true : undefined}
              aria-describedby="sem-dado-de-saude"
              className={classeDoCampo}
            />
            <button type="submit" disabled={enviando} className={classeDoBotaoDeBorda}>
              {enviandoEste(navegacao, "cancelar") ? ta.cancelando : ta.cancelar}
            </button>
          </Form>
          <Erro actionData={actionData} onde="cancelar" id="erro-cancelar" />
        </section>
      ) : null}
    </>
  );
}
