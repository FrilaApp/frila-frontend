import { Fragment, useEffect } from "react";
import { Form, Link, redirect, redirectDocument, useNavigation } from "react-router";

import { EnvioEmDuvida, semDuvida } from "../../componentes/envio-em-duvida";
import { ErroGeral } from "../../componentes/erro-de-formulario";
import { apiDoUsuario } from "../../servidor/deste-ambiente";
import { exigirSessao } from "../../servidor/guarda";
import { BASE } from "../../servidor/porteiro";
import { acompanharEnvio } from "../../servidor/sem-resposta";
import { dataNoDf } from "../../servidor/contratante/publicar-vaga";
import { lerMeuPerfil } from "../../servidor/profissional/perfil";
import { type Antecedencia, ANTECEDENCIAS, salvarPreferencias } from "../../servidor/profissional/preferencias";
import { duvidaNaConta } from "../../textos/envio-em-duvida-pessoa";
import { profissionalCadastro } from "../../textos/profissional-cadastro";
import { textos } from "../../textos/pt-BR";
import type { Route } from "./+types/preferencias";

const t = textos.profissional.preferencias;
const tv = textos.profissional.vagas;

export function meta() {
  return [{ title: t.tituloDaAba }, { name: "robots", content: "noindex" }];
}

/** Ligar ou desligar pode ter valido sem a resposta chegar: a caixa manda ver o que está marcado. */
export const handle = { duvidaSemResposta: true };

export async function loader({ context, request }: Route.LoaderArgs) {
  const sessao = exigirSessao(context);
  const velha = new URL(request.url).searchParams.get("velha") === "1";
  const leitura = await lerMeuPerfil(apiDoUsuario(sessao));
  if (leitura.estado !== "ok") return { estado: leitura.estado, preferencias: null, velha };
  const p = leitura.perfil.preferencia_chamadas;
  // Sem preferência gravada, valem os padrões do contrato.
  return {
    estado: "ok" as const,
    velha,
    preferencias: {
      aceitaChamadas: p?.aceita_chamadas ?? false,
      deQuemJaTrabalhou: p?.aceita_de_quem_ja_trabalhou ?? true,
      antecedencia: p?.antecedencia_minima_h ?? 6,
      // Pausa que já venceu não pausa nada: a caixa aparece desmarcada.
      pausadoAte: p?.pausado_ate && p.pausado_ate >= dataNoDf() ? p.pausado_ate : null,
      // Quem decide é o servidor, e ele só diz com "Aceito chamadas diretas" ligado.
      semAparelho: p?.pendencias_para_busca?.includes("sem_aparelho_atualizado") ?? false,
      semServicoComPreco: p?.pendencias_para_busca?.includes("sem_servico_com_preco") ?? false,
      semRegiao: p?.pendencias_para_busca?.includes("sem_regiao") ?? false,
    },
  };
}

export async function action({ context, request }: Route.ActionArgs) {
  const sessao = exigirSessao(context);
  const formulario = await request.formData();
  // Sem `pausa_antes` e `chamadas_antes`, a tela é de antes desta versão: gravar daqui poderia repor uma pausa ou mudar
  // a chave das chamadas sem a pessoa ver. O código dela não sabe dizer isso, então a página é carregada inteira
  // (endereço completo, como em `volta-ao-inicio`).
  if (!formulario.has("pausa_antes") || !formulario.has("chamadas_antes")) {
    throw redirectDocument(new URL(`${BASE}/preferencias?velha=1`, request.url).toString());
  }
  const antecedencia = Number(formulario.get("antecedencia"));
  const aceitaAgora = formulario.get("aceita_chamadas") === "sim";
  const aceitavaAntes = formulario.get("chamadas_antes") === "sim";
  const pausaAgora = formulario.get("pausar") === "sim" ? String(formulario.get("pausado_ate") ?? "") : null;
  const pausaDaTela = String(formulario.get("pausa_antes") ?? "") || null;
  const envio = acompanharEnvio(apiDoUsuario(sessao));
  const resultado = await salvarPreferencias(envio.api, {
    aceitaDeQuemJaTrabalhou: formulario.get("de_quem_ja_trabalhou") === "sim",
    antecedenciaMinimaH: (ANTECEDENCIAS as readonly number[]).includes(antecedencia) ? (antecedencia as Antecedencia) : 6,
    // Também a pausa só vai quando mexida: uma tela velha, salva por outro motivo, não mexe na do telefone.
    pausadoAte: pausaAgora === pausaDaTela ? undefined : pausaAgora,
    // Só manda a chave quando a pessoa mexeu nela: cada vez que liga, o servidor registra o pedido.
    aceitaChamadas: aceitaAgora === aceitavaAntes ? null : aceitaAgora,
  });
  if (!resultado.ok && resultado.motivo === "sem_sessao") throw redirect("/entrar");
  return envio.comDuvida({ erro: resultado.ok ? null : resultado.motivo === "sem_sessao" ? ("indisponivel" as const) : resultado.motivo });
}

const classeDoBotao = "min-h-12 w-full rounded-controle bg-acao px-6 text-xl font-bold text-sobre-acao disabled:opacity-60";
const classeDaCaixa = "flex min-h-12 items-start gap-3";
const AVISO_DO_ESTADO = {
  sem_perfil: textos.profissional.perfil.semPerfil,
  perfil_incompativel: tv.perfilIncompativel,
  conta_suspensa: tv.contaSuspensa,
  indisponivel: tv.indisponivel,
} as const;

// TELA PROVISÓRIA: substituir pelo high-fi do Fabrício
export default function PreferenciasDeChamadas({ loaderData, actionData }: Route.ComponentProps) {
  const { estado, preferencias, velha } = loaderData;
  const salvando = useNavigation().state !== "idle";
  // Mostrado uma vez: o aviso de página velha sai do endereço sem recarregar, e recarregar ou voltar não o repetem.
  useEffect(() => {
    if (velha) window.history.replaceState(window.history.state, "", window.location.pathname);
  }, [velha]);
  return (
    <main className="mx-auto flex min-h-dvh max-w-xl flex-col gap-5 p-6">
      <p className="font-titulo text-xl font-bold">{textos.marca}</p>
      <h1 className="font-titulo text-3xl font-bold">{t.titulo}</h1>
      <EnvioEmDuvida resposta={actionData} frase={duvidaNaConta.preferencias} para="tela" />
      {velha && !actionData ? <ErroGeral focar={loaderData}>{t.paginaVelha}</ErroGeral> : null}
      {actionData?.erro ? (
        semDuvida(actionData) ? <ErroGeral focar={actionData}>{t.resultado[actionData.erro]}</ErroGeral> : null
      ) : semDuvida(actionData) ? (
        <p role="status">{t.salvas}</p>
      ) : null}
      {estado !== "ok" || !preferencias ? (
        <>
          <p role="alert">{AVISO_DO_ESTADO[estado]}</p>
          {estado === "sem_perfil" ? (
            <Link to="/perfil/cadastro" className={`${classeDoBotao} inline-flex items-center justify-center`}>
              {profissionalCadastro.abrir}
            </Link>
          ) : null}
        </>
      ) : (
        /* `action` sem consulta: o roteador ainda tem o `velha=1`, e um envio para o endereço atual o traria de volta. */
        <Form method="post" action="/preferencias" className="flex flex-col gap-5">
          {/* A chave refaz a caixa quando o que está gravado muda: sem isso ela guarda o valor da montagem, e o segundo
              salvar de uma aba velha desfazia a mudança feita no telefone. */}
          <Fragment key={preferencias.aceitaChamadas ? "chamadas-ligadas" : "chamadas-desligadas"}>
            <input type="hidden" name="chamadas_antes" value={preferencias.aceitaChamadas ? "sim" : "nao"} />
            <label className={classeDaCaixa}>
              <input type="checkbox" name="aceita_chamadas" value="sim" defaultChecked={preferencias.aceitaChamadas} className="mt-1 size-5 shrink-0" aria-describedby="explicacao-da-busca" />
              <span className="flex flex-col gap-1">
                <strong>{t.aceitoChamadas}</strong>
                <span id="explicacao-da-busca" className="text-tinta-suave">
                  {t.aceitoChamadasExplicacao}
                </span>
              </span>
            </label>
          </Fragment>
          {preferencias.semAparelho ? <p className="font-semibold">{t.semAparelho}</p> : null}
          {preferencias.semServicoComPreco ? <p className="font-semibold">{t.semServicoComPreco}</p> : null}
          {preferencias.semRegiao ? <p className="font-semibold">{t.semRegiao}</p> : null}
          <label className={classeDaCaixa}>
            <input type="checkbox" name="de_quem_ja_trabalhou" value="sim" defaultChecked={preferencias.deQuemJaTrabalhou} className="mt-1 size-5 shrink-0" aria-describedby="sub-de-quem" />
            <span className="flex flex-col gap-1">
              <strong>{t.deQuemJaTrabalhou}</strong>
              <span id="sub-de-quem" className="text-tinta-suave">
                {t.deQuemJaTrabalhouSubtitulo}
              </span>
            </span>
          </label>
          <label className="flex flex-col gap-2 font-semibold" htmlFor="antecedencia">
            {t.antecedencia}
            <select id="antecedencia" name="antecedencia" defaultValue={preferencias.antecedencia} className="min-h-12 w-full rounded-controle border border-borda bg-superficie px-4 text-lg">
              {ANTECEDENCIAS.map((h) => (
                <option key={h} value={h}>
                  {t.horas[h]}
                </option>
              ))}
            </select>
          </label>
          {/* A chave refaz os dois campos quando a pausa muda no servidor: o que se vê e `pausa_antes` não se separam. */}
          <Fragment key={preferencias.pausadoAte ?? "sem-pausa"}>
            <input type="hidden" name="pausa_antes" value={preferencias.pausadoAte ?? ""} />
            <label className={classeDaCaixa}>
              <input type="checkbox" name="pausar" value="sim" defaultChecked={preferencias.pausadoAte !== null} className="mt-1 size-5 shrink-0" />
              <strong>{t.pausar}</strong>
            </label>
            <label className="flex flex-col gap-2 font-semibold" htmlFor="pausado_ate">
              {t.pausarAte}
              <input id="pausado_ate" name="pausado_ate" type="date" defaultValue={preferencias.pausadoAte ?? ""} className="min-h-12 w-full rounded-controle border border-borda bg-superficie px-4 text-lg" />
            </label>
          </Fragment>
          <p className="text-sm text-tinta-suave">{t.avisoChamadasExistentes}</p>
          <button type="submit" disabled={salvando} className={classeDoBotao}>
            {salvando ? t.salvando : t.salvar}
          </button>
        </Form>
      )}
      <Link to="/chamadas" className="inline-flex min-h-11 items-center font-semibold underline underline-offset-4">
        {textos.profissional.chamadas.voltar}
      </Link>
    </main>
  );
}
