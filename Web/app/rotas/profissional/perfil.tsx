import { type ComponentProps, useEffect, useState } from "react";
import { Form, Link, redirect, useLocation, useNavigation } from "react-router";

import { falhaAoLer } from "../../textos/falha-ao-ler";
import { NaoDeuParaConferir, TentarDeNovo } from "../../componentes/tentar-de-novo";
import { emDuvida, EnvioEmDuvida, semDuvida } from "../../componentes/envio-em-duvida";
import { ErroGeral } from "../../componentes/erro-de-formulario";
import { useFocoNoErro } from "../../componentes/foco-no-erro";
import { lerConfiguracaoDoApp } from "../../servidor/configuracao";
import { apiDoUsuario, fotoEnviarLigado } from "../../servidor/deste-ambiente";
import { exigirSessao } from "../../servidor/guarda";
import { temFoto } from "../../servidor/profissional/foto";
import { LIMITE_DA_APRESENTACAO, LIMITE_DE_ONDE_TRABALHEI, lerMeuPerfil, salvarApresentacao } from "../../servidor/profissional/perfil";
import { acompanharEnvio } from "../../servidor/sem-resposta";
import { semRepetir } from "../../servidor/sessao";
import { duvidaNaConta } from "../../textos/envio-em-duvida-pessoa";
import { publico } from "../../textos/publico";
import { profissionalCadastro } from "../../textos/profissional-cadastro";
import { profissionalEditar } from "../../textos/profissional-editar";
import { textos } from "../../textos/pt-BR";
import { telaDesatualizada } from "../../textos/tela-desatualizada";
import type { Route } from "./+types/perfil";

const t = textos.profissional.perfil;
const tv = textos.profissional.vagas;

export function meta() {
  return [{ title: t.tituloDaAba }, { name: "robots", content: "noindex" }];
}

/**
 * O caminho para a foto só aparece se há o que fazer lá: enviar (recurso ligado para a web e envio liberado neste
 * Worker) ou ver e remover uma foto que já existe. `null`: uma das leituras falhou e não dá para saber.
 */
async function temPaginaDaFoto(api: ReturnType<typeof apiDoUsuario>): Promise<boolean | null> {
  const leitura = fotoEnviarLigado() ? await lerConfiguracaoDoApp(api) : null;
  if (leitura?.estado === "ok" && leitura.configuracao.recursos?.foto_de_perfil === true) return true;
  const temUma = await temFoto(api);
  if (temUma) return true;
  return temUma === null || (leitura !== null && leitura.estado !== "ok") ? null : false;
}

/** O texto pode ter sido salvo sem a resposta chegar. */
export const handle = { duvidaSemResposta: true };

export async function loader({ context, request }: Route.LoaderArgs) {
  const sessao = exigirSessao(context);
  // Só a volta de um envio que deu certo traz a marca no endereço.
  const salvo = new URL(request.url).searchParams.has("salvo");
  // A volta de um envio sem JavaScript vindo de uma tela desatualizada: nada foi gravado.
  const velha = new URL(request.url).searchParams.get("velha") === "1";
  const api = apiDoUsuario(sessao);
  const leitura = await lerMeuPerfil(api);
  if (leitura.estado === "sem_perfil") {
    // Quem ainda não tem perfil cria o perfil aqui (/perfil/cadastro) ou no app: o link da loja é o da linha "ios".
    const loja = await lerConfiguracaoDoApp(api, { plataforma: "ios" });
    const link = loja.estado === "ok" ? loja.configuracao.url_da_loja : "";
    return { estado: leitura.estado, perfil: null, linkDaAppStore: /^https:\/\/apps\.apple\.com\//.test(link) ? link : null, salvo: false };
  }
  if (leitura.estado !== "ok") return { estado: leitura.estado, perfil: null, linkDaAppStore: null, salvo: false };
  const { perfil } = leitura;
  // Só o que a tela mostra: nada de ponto base nem de disponibilidade no navegador.
  return {
    estado: "ok" as const,
    salvo,
    velha,
    linkDaAppStore: null,
    mostrarFoto: await temPaginaDaFoto(api),
    perfil: {
      funcoes: perfil.funcoes.map((funcao) => funcao.nome),
      regioes: perfil.atende_todo_df ? null : perfil.regioes.map((regiao) => regiao.nome),
      positivas: perfil.reputacao.positivas,
      total: perfil.reputacao.total,
      apresentacao: perfil.apresentacao ?? "",
      ondeTrabalhei: perfil.onde_trabalhei ?? "",
    },
    // Depois das leituras: se a da foto foi recusada, a tela não oferece repetir.
    semRepetir: semRepetir(sessao).semRepetir,
  };
}

export async function action({ context, request }: Route.ActionArgs) {
  const sessao = exigirSessao(context);
  const formulario = await request.formData();
  // A tela desta versão manda cada texto e o que mostrava dele, uma vez cada. Sem isso não dá para saber o que a pessoa
  // mexeu, e gravar apagaria o que foi escrito em outro aparelho: nada é gravado.
  const inteiro = ["apresentacao", "apresentacao_antes", "onde_trabalhei", "onde_trabalhei_antes"].every((campo) => formulario.getAll(campo).length === 1 && typeof formulario.get(campo) === "string");
  if (!inteiro) {
    // Sem JavaScript a resposta é outra página, sem o que foi digitado: ela vem de novo e diz isso.
    if (request.headers.get("Accept")?.includes("text/html")) throw redirect("/perfil?velha=1", 303);
    // Com JavaScript a tela antiga continua aberta e já sabe mostrar a dúvida: o digitado fica nos campos, o campo sem
    // mexer passa a mostrar o salvo, e a saída é atualizar a tela. Nada do texto volta na resposta.
    return { resultado: "indisponivel" as const, campo: null, valores: undefined, duvida: true as const };
  }
  // Só o campo que a pessoa mexeu: o outro pode ter mudado em outro aparelho depois que a tela abriu.
  const mexido = (campo: string) => {
    const agora = String(formulario.get(campo));
    return semDiferencaDeLinha(agora) !== semDiferencaDeLinha(String(formulario.get(`${campo}_antes`))) ? agora : undefined;
  };
  const apresentacao = mexido("apresentacao");
  const ondeTrabalhei = mexido("onde_trabalhei");
  const envio = acompanharEnvio(apiDoUsuario(sessao));
  const resultado = await salvarApresentacao(envio.api, {
    ...(apresentacao === undefined ? {} : { apresentacao }),
    ...(ondeTrabalhei === undefined ? {} : { onde_trabalhei: ondeTrabalhei }),
  });
  // Depois do sucesso, outra página: recarregar ou voltar não manda o mesmo texto de novo.
  if (resultado.ok) throw redirect("/perfil?salvo=1", 303);
  if (resultado.motivo === "sem_sessao") throw redirect("/entrar");
  return envio.comDuvida({
    resultado: resultado.motivo,
    campo: "campo" in resultado ? resultado.campo : null,
    // Só o mexido volta para o campo; o outro mostra o que está gravado.
    valores: { apresentacao, ondeTrabalhei },
  });
}

/** O navegador e o servidor nem sempre escrevem a quebra de linha do mesmo jeito. */
const semDiferencaDeLinha = (texto: string) => texto.replace(/\r\n?/g, "\n").trim();

/** Um dos textos, com o que ele mostrava ao ser montado: é contra isso que se vê se a pessoa mexeu. */
function TextoDoPerfil({ salvo, digitado, ...campo }: { salvo: string; digitado: string | undefined } & ComponentProps<"textarea"> & { name: string }) {
  const [mostrado] = useState(salvo);
  return (
    <>
      <input type="hidden" name={`${campo.name}_antes`} value={mostrado} />
      <textarea {...campo} defaultValue={digitado ?? mostrado} />
    </>
  );
}

const classeDoCampo = "w-full rounded-controle border border-borda bg-superficie p-3 text-lg";
const classeDoBotao = "min-h-12 w-full rounded-controle bg-acao px-6 text-xl font-bold text-sobre-acao disabled:opacity-60";
const AVISO_DO_ESTADO = {
  sem_perfil: t.semPerfil,
  perfil_incompativel: tv.perfilIncompativel,
  conta_suspensa: tv.contaSuspensa,
  indisponivel: falhaAoLer.perfil,
} as const;

// TELA PROVISÓRIA: substituir pelo high-fi do Fabrício
export default function Perfil({ loaderData, actionData }: Route.ComponentProps) {
  const { estado, perfil, linkDaAppStore, mostrarFoto } = loaderData;
  const salvando = useNavigation().state !== "idle";
  const certa = semDuvida(actionData);
  const formulario = useFocoNoErro(certa ?? null);
  const local = useLocation();
  const [salvou, setSalvou] = useState("aberta");
  if (loaderData.salvo && salvou !== local.key) setSalvou(local.key);
  // Mostrado uma vez: o aviso de tela desatualizada sai do endereço sem recarregar, e recarregar ou voltar não o repetem.
  const { velha } = loaderData;
  useEffect(() => {
    if (velha) window.history.replaceState(window.history.state, "", window.location.pathname);
  }, [velha]);
  return (
    <main className="mx-auto flex min-h-dvh max-w-xl flex-col gap-5 p-6">
      <p className="font-titulo text-xl font-bold">{textos.marca}</p>
      <h1 className="font-titulo text-3xl font-bold">{t.titulo}</h1>
      {loaderData.velha && !actionData ? <ErroGeral focar={loaderData}>{telaDesatualizada.perfil}</ErroGeral> : null}
      {estado !== "ok" || !perfil ? (
        <>
          <p role="alert">{AVISO_DO_ESTADO[estado]}</p>
          {estado === "indisponivel" ? <TentarDeNovo /> : null}
          {estado === "sem_perfil" ? (
            <Link to="/perfil/cadastro" className={`${classeDoBotao} inline-flex items-center justify-center`}>
              {profissionalCadastro.abrir}
            </Link>
          ) : null}
          {linkDaAppStore ? (
            <a href={linkDaAppStore} className="inline-flex min-h-11 items-center font-semibold underline underline-offset-4">
              {publico.rodape.appStore}
            </a>
          ) : null}
        </>
      ) : (
        <>
          <dl className="rounded-cartao border border-borda bg-superficie p-4">
            <dt className="font-semibold">{t.funcoes}</dt>
            <dd className="mb-2">{perfil.funcoes.join(", ")}</dd>
            <dt className="font-semibold">{t.regioes}</dt>
            <dd className="mb-2">{perfil.regioes ? perfil.regioes.join(", ") : t.todoDF}</dd>
            <dt className="font-semibold">{t.reputacao}</dt>
            <dd>
              {perfil.total > 0
                ? t.avaliacoes.replace("{positivas}", String(perfil.positivas)).replace("{total}", String(perfil.total))
                : t.semAvaliacoes}
            </dd>
          </dl>
          <Link to="/perfil/regioes" className="inline-flex min-h-11 items-center font-semibold underline underline-offset-4">
            {profissionalEditar.regioes.link}
          </Link>
          <Link to="/perfil/servicos" className="inline-flex min-h-11 items-center font-semibold underline underline-offset-4">
            {profissionalEditar.servicos.link}
          </Link>
          <Link to="/perfil/horarios" className="inline-flex min-h-11 items-center font-semibold underline underline-offset-4">
            {profissionalEditar.horarios.link}
          </Link>
          <Link to="/perfil/ponto" className="inline-flex min-h-11 items-center font-semibold underline underline-offset-4">
            {profissionalEditar.ponto.link}
          </Link>
          <p className="text-sm text-tinta-suave">{t.noApp}</p>
          {mostrarFoto === null ? <NaoDeuParaConferir frase={falhaAoLer.opcoesDaFoto} /> : null}
          {mostrarFoto ? (
            <Link to="/perfil/foto" className="inline-flex min-h-11 items-center font-semibold underline underline-offset-4">
              {textos.profissional.foto.link}
            </Link>
          ) : null}
          {/* `action` sem consulta. A chave muda só quando salva: num envio que falha, o que foi digitado fica. */}
          <Form key={salvou} ref={formulario} method="post" action="/perfil" className="flex flex-col gap-4">
            <EnvioEmDuvida resposta={actionData} frase={duvidaNaConta.perfil} para="tela" />
            {loaderData.salvo && !emDuvida(actionData) && !actionData?.resultado ? (
              <p role="status" className="font-semibold">
                {t.resultado.salvo}
              </p>
            ) : (
              <ErroGeral id="erro-geral">{certa ? t.resultado[certa.resultado] : null}</ErroGeral>
            )}
            <label className="flex flex-col gap-2 font-semibold" htmlFor="apresentacao">
              {t.sobreMim}
              <span id="ajuda-sobre-mim" className="text-sm font-normal text-tinta-suave">
                {t.ajudaDoSobreMim}
              </span>
              <TextoDoPerfil
                salvo={perfil.apresentacao}
                digitado={actionData?.valores?.apresentacao}
                id="apresentacao"
                name="apresentacao"
                rows={5}
                maxLength={LIMITE_DA_APRESENTACAO}
                aria-invalid={certa?.campo === "apresentacao" ? true : undefined}
                aria-describedby="ajuda-sobre-mim"
                className={classeDoCampo}
              />
            </label>
            <label className="flex flex-col gap-2 font-semibold" htmlFor="onde_trabalhei">
              {t.ondeTrabalhei}
              <span id="ajuda-onde-trabalhei" className="text-sm font-normal text-tinta-suave">
                {t.ajudaDeOndeTrabalhei}
              </span>
              <TextoDoPerfil
                salvo={perfil.ondeTrabalhei}
                digitado={actionData?.valores?.ondeTrabalhei}
                id="onde_trabalhei"
                name="onde_trabalhei"
                rows={4}
                maxLength={LIMITE_DE_ONDE_TRABALHEI}
                aria-invalid={certa?.campo === "onde_trabalhei" ? true : undefined}
                aria-describedby="ajuda-onde-trabalhei"
                className={classeDoCampo}
              />
            </label>
            <button type="submit" disabled={salvando} className={classeDoBotao}>
              {salvando ? t.salvando : t.salvar}
            </button>
          </Form>
        </>
      )}
      <Link to="/por-que-recebo-vagas" className="inline-flex min-h-11 items-center font-semibold underline underline-offset-4">
        {textos.profissional.porQueRecebo.link}
      </Link>
      <Link to="/bloqueados" className="inline-flex min-h-11 items-center font-semibold underline underline-offset-4">
        {textos.profissional.moderacao.bloqueados}
      </Link>
      <Link to="/" className="inline-flex min-h-11 items-center font-semibold underline underline-offset-4">
        {tv.voltarAoInicio}
      </Link>
    </main>
  );
}
