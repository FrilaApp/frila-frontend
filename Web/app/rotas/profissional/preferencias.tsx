import { useEffect, useState } from "react";
import { Form, Link, redirect, redirectDocument, useLocation, useNavigation } from "react-router";

import { falhaAoLer } from "../../textos/falha-ao-ler";
import { TentarDeNovo } from "../../componentes/tentar-de-novo";
import { emDuvida, EnvioEmDuvida, semDuvida } from "../../componentes/envio-em-duvida";
import { ErroGeral } from "../../componentes/erro-de-formulario";
import { useSemPaginaGuardada } from "../../componentes/sem-pagina-guardada";
import { apiDoUsuario } from "../../servidor/deste-ambiente";
import { exigirSessao } from "../../servidor/guarda";
import { BASE } from "../../servidor/porteiro";
import { acompanharEnvio } from "../../servidor/sem-resposta";
import { dataNoDf } from "../../servidor/contratante/publicar-vaga";
import { lerMeuPerfil } from "../../servidor/profissional/perfil";
import { type Antecedencia, ANTECEDENCIAS, dataQueExiste, salvarPreferencias } from "../../servidor/profissional/preferencias";
import { duvidaNaConta } from "../../textos/envio-em-duvida-pessoa";
import { profissionalCadastro } from "../../textos/profissional-cadastro";
import { profissionalEditar } from "../../textos/profissional-editar";
import { profissionalPreferencias } from "../../textos/profissional-preferencias";
import { textos } from "../../textos/pt-BR";
import type { Route } from "./+types/preferencias";

const t = profissionalPreferencias;
const tv = textos.profissional.vagas;

export function meta() {
  return [{ title: t.tituloDaAba }, { name: "robots", content: "noindex" }];
}

/** Ligar ou desligar pode ter valido sem a resposta chegar: a caixa manda ver o que está marcado. */
export const handle = { duvidaSemResposta: true };

export async function loader({ context, request }: Route.LoaderArgs) {
  const sessao = exigirSessao(context);
  const parametros = new URL(request.url).searchParams;
  const velha = parametros.get("velha") === "1";
  // Só a volta de um envio que deu certo traz a marca no endereço.
  const salvas = parametros.has("salvas");
  const leitura = await lerMeuPerfil(apiDoUsuario(sessao));
  if (leitura.estado !== "ok") return { estado: leitura.estado, preferencias: null, velha, salvas: false };
  const p = leitura.perfil.preferencia_chamadas;
  // Sem preferência gravada, valem os padrões do contrato.
  return {
    estado: "ok" as const,
    velha,
    salvas,
    preferencias: {
      aceitaChamadas: p?.aceita_chamadas ?? false,
      deQuemJaTrabalhou: p?.aceita_de_quem_ja_trabalhou ?? true,
      // Só o que a lista oferece: outro valor ficaria no campo escondido, e todo salvar seria recusado.
      antecedencia: ANTECEDENCIAS.find((horas) => horas === p?.antecedencia_minima_h) ?? 6,
      // Pausa que já venceu não pausa nada: a caixa aparece desmarcada.
      pausadoAte: p?.pausado_ate && p.pausado_ate >= dataNoDf() ? p.pausado_ate : null,
      // Quem decide é o servidor, e ele só diz com "Aceito chamadas diretas" ligado.
      semAparelho: p?.pendencias_para_busca?.includes("sem_aparelho_atualizado") ?? false,
      semServicoComPreco: p?.pendencias_para_busca?.includes("sem_servico_com_preco") ?? false,
      semRegiao: p?.pendencias_para_busca?.includes("sem_regiao") ?? false,
    },
  };
}

const simOuNao = (valor: string) => valor === "sim" || valor === "nao";
/** Os campos escondidos que dizem o que a tela mostrava, e os valores que ela sabe mostrar em cada um. */
const MOSTRADO_NA_TELA: ReadonlyArray<readonly [string, (valor: string) => boolean]> = [
  ["pausa_antes", (valor) => valor === "" || dataQueExiste(valor)],
  ["chamadas_antes", simOuNao],
  ["de_quem_antes", simOuNao],
  ["antecedencia_antes", (valor) => ANTECEDENCIAS.map(String).includes(valor)],
];

export async function action({ context, request }: Route.ActionArgs) {
  const sessao = exigirSessao(context);
  const formulario = await request.formData();
  // Sem os campos que dizem o que a tela mostrava, ela é de antes desta versão: gravar daqui poderia repor o que a pessoa
  // mudou em outro aparelho. O código dela não sabe dizer isso, então a página é carregada inteira (endereço completo,
  // como em `volta-ao-inicio`).
  // Referência que falta, repetida ou com valor que a tela não oferece vale o mesmo que tela de antes.
  const incompleta = MOSTRADO_NA_TELA.some(([campo, oferecido]) => {
    const valores = formulario.getAll(campo);
    return valores.length !== 1 || !oferecido(String(valores[0]));
  });
  if (incompleta) {
    throw redirectDocument(new URL(`${BASE}/preferencias?velha=1`, request.url).toString());
  }
  const antecedencia = Number(formulario.get("antecedencia"));
  const deQuemAgora = formulario.get("de_quem_ja_trabalhou") === "sim";
  const deQuemAntes = formulario.get("de_quem_antes") === "sim";
  const mexeuNaAntecedencia = formulario.get("antecedencia") !== formulario.get("antecedencia_antes");
  const aceitaAgora = formulario.get("aceita_chamadas") === "sim";
  const aceitavaAntes = formulario.get("chamadas_antes") === "sim";
  const pausaAgora = formulario.get("pausar") === "sim" ? String(formulario.get("pausado_ate") ?? "") : null;
  const pausaDaTela = String(formulario.get("pausa_antes") ?? "") || null;
  const envio = acompanharEnvio(apiDoUsuario(sessao));
  const resultado = await salvarPreferencias(envio.api, {
    // Cada campo só vai quando mexido: uma tela velha, salva por outro motivo, não mexe no que está no telefone.
    aceitaDeQuemJaTrabalhou: deQuemAgora === deQuemAntes ? null : deQuemAgora,
    antecedenciaMinimaH: mexeuNaAntecedencia && (ANTECEDENCIAS as readonly number[]).includes(antecedencia) ? (antecedencia as Antecedencia) : null,
    pausadoAte: pausaAgora === pausaDaTela ? undefined : pausaAgora,
    // Só manda a chave quando a pessoa mexeu nela: cada vez que liga, o servidor registra o pedido.
    aceitaChamadas: aceitaAgora === aceitavaAntes ? null : aceitaAgora,
  });
  // Depois do sucesso, outra página: recarregar ou voltar não manda a mesma escolha de novo.
  if (resultado.ok) throw redirect("/preferencias?salvas=1", 303);
  if (resultado.motivo === "sem_sessao") throw redirect("/entrar");
  return envio.comDuvida({ erro: resultado.motivo });
}

const classeDoBotao = "min-h-12 w-full rounded-controle bg-acao px-6 text-xl font-bold text-sobre-acao disabled:opacity-60";
const classeDaCaixa = "flex min-h-12 items-start gap-3";
const AVISO_DO_ESTADO = {
  sem_perfil: textos.profissional.perfil.semPerfil,
  perfil_incompativel: tv.perfilIncompativel,
  conta_suspensa: tv.contaSuspensa,
  indisponivel: falhaAoLer.preferencias,
} as const;

// TELA PROVISÓRIA: substituir pelo high-fi do Fabrício
export default function PreferenciasDeChamadas({ loaderData, actionData }: Route.ComponentProps) {
  const { estado, preferencias, velha, salvas } = loaderData;
  const local = useLocation();
  const salvando = useNavigation().state !== "idle";
  // O que se marcou vale para um envio: a cada resposta os campos são refeitos com o que está gravado.
  const [envios, setEnvios] = useState({ resposta: actionData, volta: 0 });
  if (envios.resposta !== actionData) setEnvios({ resposta: actionData, volta: envios.volta + 1 });
  // Página trazida de volta pelo navegador ainda tem o que foi marcado (um envio interrompido nem chegou a responder):
  // ela é lida de novo antes de aparecer.
  useSemPaginaGuardada();
  // Cada sucesso é outra página: os campos também são refeitos, ainda que o gravado já tenha voltado ao de antes.
  const [salvou, setSalvou] = useState("");
  if (salvas && salvou !== local.key) setSalvou(local.key);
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
        semDuvida(actionData) ? (
          <ErroGeral focar={actionData}>
            {t.resultado[actionData.erro]} {t.nadaFoiSalvo}
          </ErroGeral>
        ) : null
      ) : salvas && !emDuvida(actionData) ? (
        <p role="status">{t.salvas}</p>
      ) : null}
      {estado !== "ok" || !preferencias ? (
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
        /* `action` sem consulta: o roteador ainda tem o `velha=1`, e um envio para o endereço atual o traria de volta. */
        <Form
          /* Muda a cada envio e quando o gravado muda: caixa não controlada guarda o valor da montagem, e um envio
             seguinte levaria junto o que se marcou antes. */
          key={[envios.volta, salvou, preferencias.aceitaChamadas, preferencias.deQuemJaTrabalhou, preferencias.antecedencia, preferencias.pausadoAte].join("|")}
          method="post"
          action="/preferencias"
          // Numa página lida de novo, o navegador não repõe o que estava marcado.
          autoComplete="off"
          className="flex flex-col gap-5"
        >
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
          {preferencias.semAparelho ? <p className="font-semibold">{t.semAparelho}</p> : null}
          {preferencias.semServicoComPreco ? (
            <p className="font-semibold">
              {t.semServicoComPreco}{" "}
              <Link to="/perfil/servicos" className="inline-flex min-h-11 items-center underline underline-offset-4">
                {profissionalEditar.servicos.link}
              </Link>
            </p>
          ) : null}
          {preferencias.semRegiao ? (
            <p className="font-semibold">
              {t.semRegiao}{" "}
              <Link to="/perfil/regioes" className="inline-flex min-h-11 items-center underline underline-offset-4">
                {profissionalEditar.regioes.link}
              </Link>
            </p>
          ) : null}
          <input type="hidden" name="de_quem_antes" value={preferencias.deQuemJaTrabalhou ? "sim" : "nao"} />
          <label className={classeDaCaixa}>
            <input type="checkbox" name="de_quem_ja_trabalhou" value="sim" defaultChecked={preferencias.deQuemJaTrabalhou} className="mt-1 size-5 shrink-0" aria-describedby="sub-de-quem" />
            <span className="flex flex-col gap-1">
              <strong>{t.deQuemJaTrabalhou}</strong>
              <span id="sub-de-quem" className="text-tinta-suave">
                {t.deQuemJaTrabalhouSubtitulo}
              </span>
            </span>
          </label>
          <input type="hidden" name="antecedencia_antes" value={preferencias.antecedencia} />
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
          <input type="hidden" name="pausa_antes" value={preferencias.pausadoAte ?? ""} />
          <label className={classeDaCaixa}>
            <input type="checkbox" name="pausar" value="sim" defaultChecked={preferencias.pausadoAte !== null} className="mt-1 size-5 shrink-0" />
            <strong>{t.pausar}</strong>
          </label>
          <label className="flex flex-col gap-2 font-semibold" htmlFor="pausado_ate">
            {t.pausarAte}
            <input id="pausado_ate" name="pausado_ate" type="date" defaultValue={preferencias.pausadoAte ?? ""} className="min-h-12 w-full rounded-controle border border-borda bg-superficie px-4 text-lg" />
          </label>
          <p className="text-sm text-tinta-suave">{t.avisoChamadasExistentes}</p>
          {/* Sem saber se o envio valeu, só se salva de novo depois de ler a tela outra vez ("Atualizar a tela", acima). */}
          <button type="submit" disabled={salvando || emDuvida(actionData)} className={classeDoBotao}>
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
