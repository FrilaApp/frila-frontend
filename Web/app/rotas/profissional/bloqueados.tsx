import { useEffect, useRef } from "react";
import { Form, Link, redirect, useNavigation } from "react-router";

import { FraseDeFalha } from "../../componentes/frase-de-falha";
import { TentarDeNovo } from "../../componentes/tentar-de-novo";
import { emDuvida, EnvioEmDuvida, semDuvida, useUltimoEnvio } from "../../componentes/envio-em-duvida";
import { ErroGeral } from "../../componentes/erro-de-formulario";
import { focarNoMeioDaTela } from "../../componentes/foco-no-erro";
import { semRepetir } from "../../servidor/sessao";
import { aceiteDoBloqueioLigado } from "../../servidor/configuracao";
import { apiDoUsuario } from "../../servidor/deste-ambiente";
import { exigirSessao } from "../../servidor/guarda";
import { bloquearCasa, ehUuid, listarBloqueios } from "../../servidor/profissional/moderacao";
import { duvidaNaDenuncia } from "../../textos/envio-em-duvida-denuncia";
import { profissionalBloqueio } from "../../textos/profissional-bloqueio";
import { falhaAoLer } from "../../textos/falha-ao-ler";
import { textos } from "../../textos/pt-BR";
import { avisoDoTurno, AvisoDeTurnosConfirmados, BlocoSoBloquear, carregarBloqueios, SEM_AVISO, semAtrasar } from "../bloqueios";
import { turnosNaCasa } from "./denunciar";
import type { Route } from "./+types/bloqueados";

const t = { ...textos.profissional.moderacao, ...profissionalBloqueio };

export type AcaoDeBloqueio = "desbloquear" | "bloquear";
export type EnvioDeBloqueio = "nada_enviado" | "sucesso" | "falha_incerta" | "conta_suspensa" | "nao_encontrado";
export type PresencaNaLista = "presente" | "ausente" | "indisponivel";
export type RecadoDeBloqueio = { texto: string; tom: "status" | "alerta"; desbloqueada: boolean };

/** Fonte única da tela: decide o recado apenas pela ação, pelo envio e pela presença do id enviado na lista relida. */
export function decidirRecadoDeBloqueio(
  acao: AcaoDeBloqueio,
  envio: EnvioDeBloqueio,
  naLista: PresencaNaLista,
  nome: string = t.casaPadrao,
): RecadoDeBloqueio {
  if (acao === "bloquear") {
    return naLista === "presente"
      ? { texto: t.bloqueada, tom: "status", desbloqueada: false }
      : { texto: t.erroAoRelerBloqueio, tom: "alerta", desbloqueada: false };
  }
  if (envio === "nada_enviado" && naLista === "presente") {
    return { texto: t.erroAoConferir, tom: "alerta", desbloqueada: false };
  }
  if (envio === "sucesso" && naLista === "ausente") {
    return { texto: t.desbloqueada.replace("{nome}", nome), tom: "status", desbloqueada: true };
  }
  if ((envio === "conta_suspensa" || envio === "nao_encontrado") && naLista === "presente") {
    return { texto: t.resultado[envio], tom: "alerta", desbloqueada: false };
  }
  return { texto: t.erroAoReler, tom: "alerta", desbloqueada: false };
}

function presencaNaLista(
  loaderData: { estado: string; bloqueios: { alvoId: string }[] },
  alvoId: string,
): PresencaNaLista {
  if (loaderData.estado !== "ok") return "indisponivel";
  return alvoId && loaderData.bloqueios.some((b) => b.alvoId === alvoId) ? "presente" : "ausente";
}

function envioPorFalha(motivo: "relato_curto" | "nao_encontrado" | "conta_suspensa" | "indisponivel"): EnvioDeBloqueio {
  if (motivo === "conta_suspensa" || motivo === "nao_encontrado") return motivo;
  return "falha_incerta";
}

/** Desbloquear e bloquear gravam: já no primeiro envio que cai, a tela não pode parecer a de antes. */
export const handle = { duvidaSemResposta: true, camposDaQueda: ["intencao", "alvo"] };

export function meta() {
  return [{ title: t.tituloDosBloqueados }, { name: "robots", content: "noindex" }];
}

/** Só as casas (o lado do profissional bloqueia casas); também relê sempre depois da ação para ser a fonte única. */
export async function loader({ context, request }: Route.LoaderArgs) {
  const sessao = exigirSessao(context);
  const confirmar = new URL(request.url).searchParams.get("confirmar") ?? "";
  const [leitura, aceite] = await Promise.all([carregarBloqueios(apiDoUsuario(sessao), "estabelecimento"), aceiteDoBloqueioLigado(apiDoUsuario(sessao)).then((lido) => lido === true)]);
  return { ...leitura, confirmar: ehUuid(confirmar) ? confirmar : null, aceite, ...semRepetir(sessao) };
}

/**
 * Só a intenção explícita de confirmar desbloqueia, conferindo alvo e nome contra a lista da sessão antes de
 * desfazer; envios antigos só com o alvo abrem a confirmação sem desfazer nada. A ação não devolve a lista nova:
 * o loader relê sempre depois (com e sem JavaScript) e `decidirRecadoDeBloqueio` decide o recado pela presença na lista.
 */
export async function action({ context, request }: Route.ActionArgs) {
  const sessao = exigirSessao(context);
  const api = apiDoUsuario(sessao);
  const formulario = await request.formData();
  const alvoId = String(formulario.get("alvo") ?? "");
  const nomeBruto = String(formulario.get("nome") ?? "").trim();
  const intencao = String(formulario.get("intencao") ?? "");

  if (intencao !== "confirmar_desbloqueio" && intencao !== "bloquear_de_novo") {
    if (ehUuid(alvoId)) throw redirect(`/bloqueados?confirmar=${alvoId}`);
    return { acao: "desbloquear" as const, envio: "nada_enviado" as const, alvoId: "", nome: t.casaPadrao, marcados: SEM_AVISO };
  }

  if (intencao === "confirmar_desbloqueio") {
    const antes = await listarBloqueios(api);
    if (antes.estado === "sem_sessao") throw redirect("/entrar");
    if (antes.estado !== "ok") {
      return { acao: "desbloquear" as const, envio: "nada_enviado" as const, alvoId, nome: t.casaPadrao, marcados: SEM_AVISO };
    }
    const naSessao = antes.bloqueios.find((b) => b.alvo_tipo === "estabelecimento" && b.alvo_id === alvoId);
    if (!naSessao) {
      return { acao: "desbloquear" as const, envio: "nada_enviado" as const, alvoId: "", nome: t.casaPadrao, marcados: SEM_AVISO };
    }
    if (nomeBruto && nomeBruto !== naSessao.nome) throw redirect(`/bloqueados?confirmar=${naSessao.alvo_id}`);

    const resultado = await bloquearCasa(api, naSessao.alvo_id, true, "estabelecimento");
    if (!resultado.ok) {
      if (resultado.motivo === "sem_sessao") throw redirect("/entrar");
      return {
        acao: "desbloquear" as const,
        envio: envioPorFalha(resultado.motivo),
        alvoId: naSessao.alvo_id,
        nome: naSessao.nome,
        marcados: SEM_AVISO,
      };
    }
    const marcados = (await aceiteDoBloqueioLigado(api)) ? await semAtrasar(turnosNaCasa(api, naSessao.alvo_id)) : SEM_AVISO;
    return { acao: "desbloquear" as const, envio: "sucesso" as const, alvoId: naSessao.alvo_id, nome: naSessao.nome, marcados };
  }

  const resultado = await bloquearCasa(api, alvoId, false, "estabelecimento", formulario.get("regra_do_bloqueio"));
  if (!resultado.ok) {
    if (resultado.motivo === "sem_sessao") throw redirect("/entrar");
    return {
      acao: "bloquear" as const,
      envio: envioPorFalha(resultado.motivo),
      alvoId,
      nome: t.casaPadrao,
      marcados: SEM_AVISO,
    };
  }
  return { acao: "bloquear" as const, envio: "sucesso" as const, alvoId, nome: t.casaPadrao, marcados: SEM_AVISO };
}

const classeDoLink = "inline-flex min-h-11 items-center font-semibold underline underline-offset-4";
const classeDoBotaoDestaque =
  "inline-flex min-h-12 w-full items-center justify-center rounded-controle bg-acao px-4 py-2 text-center text-xl font-bold text-sobre-acao";
const classeDoBotaoSecundario =
  "min-h-12 w-full rounded-controle border border-borda bg-superficie px-4 py-2 text-lg font-bold disabled:opacity-60";

// TELA PROVISÓRIA: substituir pelo high-fi do Fabrício
export default function Bloqueados({ loaderData, actionData }: Route.ComponentProps) {
  const enviando = useNavigation().state !== "idle";
  const bloqueios = loaderData.estado === "ok" ? loaderData.bloqueios : [];
  // Envio que caiu: nenhum recado de resultado (a lista na tela é a de antes), e a casa enviada fica marcada.
  const duvida = emDuvida(actionData);
  const certa = semDuvida(actionData);
  const ultimo = useUltimoEnvio();
  const recado = certa ? decidirRecadoDeBloqueio(certa.acao, certa.envio, presencaNaLista(loaderData, certa.alvoId), certa.nome) : null;
  // Quem acabou de desbloquear mantém o "Bloquear de novo", também se o envio dele é que caiu.
  const ofereceBloquearDeNovo = recado?.desbloqueada || (duvida && actionData?.acao === "desbloquear" && actionData.envio === "sucesso");
  const alvoConfirmado =
    !actionData && loaderData.estado === "ok" && loaderData.confirmar ? bloqueios.find((b) => b.alvoId === loaderData.confirmar) ?? null : null;
  const confirmacao = useRef<HTMLElement>(null);
  useEffect(() => {
    if (alvoConfirmado && confirmacao.current) focarNoMeioDaTela(confirmacao.current);
  }, [alvoConfirmado]);

  return (
    <main className="mx-auto flex min-h-dvh max-w-xl flex-col gap-5 p-6">
      <p className="font-titulo text-xl font-bold">{textos.marca}</p>
      <h1 className="font-titulo text-3xl font-bold">{t.bloqueados}</h1>

      {!recado ? null : recado.desbloqueada ? (
        <div role="status" className="rounded-cartao border border-borda bg-superficie p-4">
          <p>{recado.texto}</p>
        </div>
      ) : recado.tom === "alerta" ? (
        <ErroGeral focar={actionData}>{recado.texto}</ErroGeral>
      ) : (
        <p role="status">{recado.texto}</p>
      )}
      <EnvioEmDuvida
        resposta={actionData}
        frase={ultimo?.get("intencao") === "bloquear_de_novo" ? duvidaNaDenuncia.listaDepoisDeBloquear : duvidaNaDenuncia.listaDepoisDeDesbloquear}
        para={{ endereco: "/bloqueados", rotulo: duvidaNaDenuncia.atualizarLista, semAviso: true }}
      />
      {ofereceBloquearDeNovo && actionData ? (
        <>
          <AvisoDeTurnosConfirmados marcados={actionData.marcados} temAlvo turnosEm="/turnos" t={t} />
          <BlocoSoBloquear
            alvo={actionData.alvoId}
            nome={actionData.nome}
            intencao="bloquear_de_novo"
            sobreBloquear={t.sobreBloquear}
            rotulo={t.bloquearDeNovo.replace("{nome}", actionData.nome)}
            enviando={enviando}
            enviandoTexto={t.enviando}
            descricao={avisoDoTurno(actionData.marcados, true) ? "aviso-do-turno" : undefined}
            aceite={loaderData.aceite}
          />
        </>
      ) : null}

      {!actionData && loaderData.estado !== "ok" ? <p role="alert"><FraseDeFalha frase={loaderData.estado === "indisponivel" ? falhaAoLer.bloqueios : t.resultado[loaderData.estado]} /></p> : null}
      {!actionData && loaderData.estado === "indisponivel" ? <TentarDeNovo /> : null}

      {loaderData.estado === "ok" && bloqueios.length === 0 && !duvida ? <p role="status">{t.nenhumBloqueio}</p> : null}

      {loaderData.estado === "ok" && bloqueios.length > 0 ? (
        <>
          <p>{t.avisoBloqueados}</p>

          {alvoConfirmado ? (
            <section
              ref={confirmacao}
              tabIndex={-1}
              aria-labelledby="confirmar-desbloqueio"
              className="flex flex-col gap-3 rounded-cartao border border-borda bg-superficie p-4"
            >
              <p id="confirmar-desbloqueio">{t.confirmarDesbloqueio.replace("{nome}", alvoConfirmado.nome)}</p>
              <Link to="/bloqueados" className={classeDoBotaoDestaque}>
                {t.manterBloqueio}
              </Link>
              <Form method="post">
                <input type="hidden" name="alvo" value={alvoConfirmado.alvoId} />
                <input type="hidden" name="nome" value={alvoConfirmado.nome} />
                <input type="hidden" name="intencao" value="confirmar_desbloqueio" />
                <button type="submit" disabled={enviando} className={classeDoBotaoSecundario}>
                  {enviando ? t.enviando : t.desbloquear}
                </button>
              </Form>
            </section>
          ) : null}

          <ul className="flex flex-col gap-3">
            {bloqueios.map((b) => (
              <li
                key={b.alvoId}
                className="flex flex-wrap items-center justify-between gap-3 rounded-cartao border border-borda bg-superficie p-4"
              >
                <span className="font-semibold">{b.nome}</span>
                {duvida && ultimo?.get("alvo") === b.alvoId ? <span className="font-semibold text-erro">{duvidaNaDenuncia.naoConfirmado}</span> : null}
                <Form method="get">
                  <input type="hidden" name="confirmar" value={b.alvoId} />
                  <button type="submit" className="min-h-11 px-3 font-semibold underline underline-offset-4">
                    {t.desbloquear}
                  </button>
                </Form>
              </li>
            ))}
          </ul>
        </>
      ) : null}

      <Link to="/" className={classeDoLink}>
        {t.voltar}
      </Link>
    </main>
  );
}
