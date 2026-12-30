import { useEffect, useRef } from "react";
import { Form, Link, redirect, useNavigation } from "react-router";

import { TentarDeNovo } from "../../componentes/tentar-de-novo";
import { EnvioEmDuvida, semDuvida } from "../../componentes/envio-em-duvida";
import { ErroGeral } from "../../componentes/erro-de-formulario";
import { apiDoUsuario } from "../../servidor/deste-ambiente";
import { exigirSessao } from "../../servidor/guarda";
import { acompanharEnvio } from "../../servidor/sem-resposta";
import { sairDaEquipe } from "../../servidor/profissional/equipe";
import { dataCivil, dataDoInstante, protocoloCurto } from "../../servidor/protocolo";
import {
  descreverJanela,
  formatarKm,
  lerCriteriosDeNotificacao,
  pedirRevisaoDoDespacho,
  RELATO_MINIMO,
} from "../../servidor/profissional/por-que-recebo-vagas";
import { duvidaNaConta } from "../../textos/envio-em-duvida-pessoa";
import { profissionalCadastro } from "../../textos/profissional-cadastro";
import { profissionalPorQueRecebo } from "../../textos/profissional-por-que-recebo";
import { textos } from "../../textos/pt-BR";
import type { Route } from "./+types/por-que-recebo-vagas";

const t = profissionalPorQueRecebo;
const tv = textos.profissional.vagas;
const tc = profissionalCadastro.horarios;

/** O aviso de sucesso vem do endereço: o envio que cai depois dele abre a dúvida e o tira (ver `pwa/sem-internet.tsx`). */
export const handle = { duvidaSemResposta: true };

export function meta() {
  return [{ title: t.tituloDaAba }, { name: "robots", content: "noindex" }];
}

/** Só o que a tela mostra: as frases já montadas e o protocolo curto. O relato nunca passa por aqui. */
export async function loader({ context, request }: Route.LoaderArgs) {
  const sessao = exigirSessao(context);
  const leitura = await lerCriteriosDeNotificacao(apiDoUsuario(sessao));
  if (leitura.estado === "sem_sessao") throw redirect("/entrar");
  const saiu = new URL(request.url).searchParams.get("saiu");
  const aviso = saiu === "1" ? t.saida.saiu : saiu === "ja" ? t.saida.naoEsta : null;
  if (leitura.estado !== "ok") return { estado: leitura.estado, criterios: null, aviso: null };
  const c = leitura.criterios;
  return {
    estado: "ok" as const,
    aviso,
    criterios: {
      funcoes: c.funcoes.map((funcao) => funcao.nome),
      horarios: c.disponibilidades.map((janela) => descreverJanela(janela, tc.nomesDosDias, tc)),
      distancia: t.distancia.replace("{km}", formatarKm(c.distancia_maxima_km)),
      equipes: c.equipes_de_confianca.map((equipe) => ({
        id: equipe.estabelecimento_id,
        nome: equipe.nome,
        efeito: t.saida.efeito.replace("{km}", formatarKm(c.distancia_maxima_km)),
      })),
      frequencia: t.frequencia.replace("{minutos}", String(c.notificacoes_no_maximo_a_cada_min)),
      contestacao: c.contestacao
        ? { numero: protocoloCurto(c.contestacao.ocorrencia_id), enviadoEm: dataDoInstante(c.contestacao.criada_em), prazo: dataCivil(c.contestacao.prazo_resposta_ate) }
        : null,
    },
  };
}

/**
 * Duas intenções: "sair" (da equipe de uma casa) e o pedido de revisão (o resto).
 * Na saída, deu certo (ou já não estava na equipe): volta a esta tela, que relê a lista, e recarregar não repete o pedido.
 * Na revisão, não devolve o relato: depois de enviado (ou no reenvio, 409), a tela relê os critérios e mostra o protocolo.
 */
export async function action({ context, request }: Route.ActionArgs) {
  const sessao = exigirSessao(context);
  const envio = acompanharEnvio(apiDoUsuario(sessao));
  const formulario = await request.formData();
  if (formulario.get("intencao") === "sair") {
    const saida = await sairDaEquipe(envio.api, String(formulario.get("estabelecimento_id") ?? ""));
    if (saida.ok) throw redirect("/por-que-recebo-vagas?saiu=1#criterio-equipes");
    if (saida.motivo === "nao_esta_na_equipe") throw redirect("/por-que-recebo-vagas?saiu=ja#criterio-equipes");
    if (saida.motivo === "sem_sessao") throw redirect("/entrar");
    return envio.comDuvida({ falhaAoSair: saida.motivo });
  }
  const resultado = await pedirRevisaoDoDespacho(envio.api, String(formulario.get("relato") ?? ""));
  if (resultado.ok) return { resultado: "enviado" as const };
  if (resultado.motivo === "sem_sessao") throw redirect("/entrar");
  return envio.comDuvida({ resultado: resultado.motivo });
}

const classeDoLink = "inline-flex min-h-11 items-center font-semibold underline underline-offset-4";
const classeDoBotao = "min-h-12 w-full rounded-controle bg-acao px-6 text-xl font-bold text-sobre-acao disabled:opacity-60";
const classeDoCartao = "flex flex-col gap-1 rounded-cartao border border-borda bg-superficie p-4";
const classeDoSecundario = "min-h-11 self-start rounded-controle border border-borda px-4 font-semibold disabled:opacity-60";
const AVISO_DO_ESTADO = {
  sem_perfil: textos.profissional.perfil.semPerfil,
  perfil_incompativel: tv.perfilIncompativel,
  conta_suspensa: tv.contaSuspensa,
  indisponivel: t.erroCarregar,
} as const;

type Equipe = { id: string; nome: string; efeito: string };

/** `<details>` faz a confirmação sem JavaScript: abrir mostra o que muda, fechar desiste. */
function CasaDaEquipe({ equipe, saindo }: { equipe: Equipe; saindo: boolean }) {
  return (
    <li className="flex flex-col gap-1 border-t border-borda pt-2">
      <p className="font-semibold">{equipe.nome}</p>
      <details>
        <summary aria-label={t.saida.rotuloSair.replace("{nome}", equipe.nome)} className={`${classeDoLink} cursor-pointer`}>
          {t.saida.sair}
        </summary>
        <Form method="post" action="/por-que-recebo-vagas" className="flex flex-col gap-2 pt-2">
          <input type="hidden" name="intencao" value="sair" />
          <input type="hidden" name="estabelecimento_id" value={equipe.id} />
          <p className="font-semibold">{t.saida.pergunta.replace("{nome}", equipe.nome)}</p>
          <p id={`efeito-${equipe.id}`}>{equipe.efeito}</p>
          <button type="submit" disabled={saindo} aria-describedby={`efeito-${equipe.id}`} className={classeDoSecundario}>
            {saindo ? t.saida.saindo : t.saida.confirmar}
          </button>
        </Form>
      </details>
    </li>
  );
}

function Lista({ itens, vazio }: { itens: string[]; vazio: string }) {
  return itens.length === 0 ? (
    <p>{vazio}</p>
  ) : (
    <ul className="list-disc pl-5">
      {itens.map((item) => (
        <li key={item}>{item}</li>
      ))}
    </ul>
  );
}

// TELA PROVISÓRIA: substituir pelo high-fi do Fabrício
export default function PorQueReceboVagas({ loaderData, actionData }: Route.ComponentProps) {
  const { estado, criterios, aviso } = loaderData;
  const navegacao = useNavigation();
  const enviando = navegacao.state !== "idle";
  const saindoDe = enviando && navegacao.formData?.get("intencao") === "sair" ? navegacao.formData.get("estabelecimento_id") : null;
  const certa = semDuvida(actionData);
  const resultado = certa && "resultado" in certa ? certa.resultado : undefined;
  const falhaAoSair = certa && "falhaAoSair" in certa ? certa.falhaAoSair : undefined;
  // A casa sai da lista e o botão tocado some junto: o foco vai para o aviso do que aconteceu.
  const avisoDaEquipe = useRef<HTMLParagraphElement>(null);
  const quantasEquipes = criterios?.equipes.length ?? 0;
  useEffect(() => {
    avisoDaEquipe.current?.focus();
  }, [aviso, quantasEquipes]);
  return (
    <main className="mx-auto flex min-h-dvh max-w-xl flex-col gap-5 p-6">
      <p className="font-titulo text-xl font-bold">{textos.marca}</p>
      <h1 className="font-titulo text-3xl font-bold">{t.titulo}</h1>
      <EnvioEmDuvida resposta={actionData} frase={duvidaNaConta.porQueRecebo} para="tela" avisos={["saiu"]} />
      {estado !== "ok" || !criterios ? (
        <>
          <p role="alert">{AVISO_DO_ESTADO[estado]}</p>
          {estado === "indisponivel" ? <TentarDeNovo /> : null}
          {estado === "sem_perfil" ? (
            <Link to="/perfil/cadastro" className={`${classeDoBotao} inline-flex items-center justify-center`}>
              {profissionalCadastro.abrir}
            </Link>
          ) : null}
        </>
      ) : (
        <>
          <p>{t.explicacao}</p>
          <section className={classeDoCartao} aria-labelledby="criterio-funcao">
            <h2 id="criterio-funcao" className="font-semibold">
              {t.secaoFuncao}
            </h2>
            <Lista itens={criterios.funcoes} vazio={t.semFuncao} />
          </section>
          <section className={classeDoCartao} aria-labelledby="criterio-horarios">
            <h2 id="criterio-horarios" className="font-semibold">
              {t.secaoHorarios}
            </h2>
            <Lista itens={criterios.horarios} vazio={t.semHorarios} />
            {criterios.horarios.length > 0 ? <p className="text-sm text-tinta-suave">{t.horariosExplicacao}</p> : null}
          </section>
          <section className={classeDoCartao} aria-labelledby="criterio-distancia">
            <h2 id="criterio-distancia" className="font-semibold">
              {t.secaoDistancia}
            </h2>
            <p>{criterios.distancia}</p>
          </section>
          <section className={classeDoCartao} aria-labelledby="criterio-equipes">
            <h2 id="criterio-equipes" className="font-semibold">
              {t.secaoEquipes}
            </h2>
            {aviso && certa === actionData && !falhaAoSair ? (
              <p ref={avisoDaEquipe} tabIndex={-1} role="status" className="font-semibold">
                {aviso}
              </p>
            ) : null}
            {falhaAoSair ? (
              <ErroGeral focar={actionData}>
                {t.saida.falhas[falhaAoSair]}
              </ErroGeral>
            ) : null}
            {criterios.equipes.length === 0 ? (
              <p>{t.semEquipes}</p>
            ) : (
              <>
                <ul className="flex flex-col gap-3">
                  {criterios.equipes.map((equipe) => (
                    <CasaDaEquipe key={equipe.id} equipe={equipe} saindo={saindoDe === equipe.id} />
                  ))}
                </ul>
                <p className="text-sm text-tinta-suave">{t.equipesExplicacao}</p>
              </>
            )}
          </section>
          <section className={classeDoCartao} aria-labelledby="criterio-frequencia">
            <h2 id="criterio-frequencia" className="font-semibold">
              {t.secaoFrequencia}
            </h2>
            <p>{criterios.frequencia}</p>
          </section>
          <section className="flex flex-col gap-3 rounded-cartao border border-borda p-4" aria-labelledby="contestar">
            <h2 id="contestar" className="font-semibold">
              {t.secaoContestar}
            </h2>
            {resultado && resultado !== "enviado" ? (
              <ErroGeral focar={actionData}>
                {resultado === "ja_aberta" ? t.jaAberta : t.resultado[resultado]}
              </ErroGeral>
            ) : null}
            {criterios.contestacao ? (
              <>
                <p role="status" className="font-semibold">
                  {t.pedidoEnviado}
                </p>
                <dl>
                  <dt className="font-semibold">{t.numero}</dt>
                  <dd className="mb-2">#{criterios.contestacao.numero}</dd>
                  <dt className="font-semibold">{t.enviadoEm}</dt>
                  <dd className="mb-2">{criterios.contestacao.enviadoEm}</dd>
                  <dt className="font-semibold">{t.prazo}</dt>
                  <dd>{criterios.contestacao.prazo}</dd>
                </dl>
                <p>{t.mensagemEnviado}</p>
                <p>{t.jaAberta}</p>
              </>
            ) : (
              <Form method="post" action="/por-que-recebo-vagas" className="flex flex-col gap-3">
                <input type="hidden" name="intencao" value="revisao" />
                <p>{t.contestarExplicacao}</p>
                <label className="flex flex-col gap-2 font-semibold" htmlFor="relato">
                  {t.rotuloDoRelato}
                  <span id="dica-do-relato" className="text-sm font-normal text-tinta-suave">
                    {t.dicaDoRelato}
                  </span>
                  <textarea
                    id="relato"
                    name="relato"
                    required
                    minLength={RELATO_MINIMO}
                    rows={5}
                    autoComplete="off"
                    aria-describedby="dica-do-relato"
                    aria-invalid={resultado === "relato_curto" ? true : undefined}
                    className="w-full rounded-controle border border-borda bg-superficie p-3 text-lg"
                  />
                </label>
                <button type="submit" disabled={enviando} className={classeDoBotao}>
                  {enviando ? t.enviando : t.enviar}
                </button>
              </Form>
            )}
          </section>
        </>
      )}
      <Link to="/perfil" className={classeDoLink}>
        {textos.profissional.perfil.verPerfil}
      </Link>
    </main>
  );
}
