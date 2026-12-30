import { Form, Link, redirect, useNavigation } from "react-router";

import { falhaAoLer } from "../../textos/falha-ao-ler";
import { TentarDeNovo } from "../../componentes/tentar-de-novo";
import { EnvioEmDuvida, semDuvida } from "../../componentes/envio-em-duvida";
import { ErroGeral } from "../../componentes/erro-de-formulario";
import { useFocoNoErro } from "../../componentes/foco-no-erro";
import { lerConfiguracaoDoApp } from "../../servidor/configuracao";
import { apiDoUsuario, fotoEnviarLigado } from "../../servidor/deste-ambiente";
import { exigirSessao } from "../../servidor/guarda";
import { temFoto } from "../../servidor/profissional/foto";
import { LIMITE_DA_APRESENTACAO, LIMITE_DE_ONDE_TRABALHEI, lerMeuPerfil, salvarApresentacao } from "../../servidor/profissional/perfil";
import { acompanharEnvio } from "../../servidor/sem-resposta";
import { duvidaNaConta } from "../../textos/envio-em-duvida-pessoa";
import { publico } from "../../textos/publico";
import { profissionalCadastro } from "../../textos/profissional-cadastro";
import { textos } from "../../textos/pt-BR";
import type { Route } from "./+types/perfil";

const t = textos.profissional.perfil;
const tv = textos.profissional.vagas;

export function meta() {
  return [{ title: t.tituloDaAba }, { name: "robots", content: "noindex" }];
}

/**
 * O caminho para a foto só aparece se há o que fazer lá: enviar (recurso ligado para a web e envio liberado neste
 * Worker) ou ver e remover uma foto que já existe.
 */
async function temPaginaDaFoto(api: ReturnType<typeof apiDoUsuario>): Promise<boolean> {
  if (fotoEnviarLigado()) {
    const leitura = await lerConfiguracaoDoApp(api);
    if (leitura.estado === "ok" && leitura.configuracao.recursos?.foto_de_perfil === true) return true;
  }
  return temFoto(api);
}

/** O texto pode ter sido salvo sem a resposta chegar. */
export const handle = { duvidaSemResposta: true };

export async function loader({ context }: Route.LoaderArgs) {
  const sessao = exigirSessao(context);
  const api = apiDoUsuario(sessao);
  const leitura = await lerMeuPerfil(api);
  if (leitura.estado === "sem_perfil") {
    // Quem ainda não tem perfil cria o perfil aqui (/perfil/cadastro) ou no app: o link da loja é o da linha "ios".
    const loja = await lerConfiguracaoDoApp(api, { plataforma: "ios" });
    const link = loja.estado === "ok" ? loja.configuracao.url_da_loja : "";
    return { estado: leitura.estado, perfil: null, linkDaAppStore: /^https:\/\/apps\.apple\.com\//.test(link) ? link : null };
  }
  if (leitura.estado !== "ok") return { estado: leitura.estado, perfil: null, linkDaAppStore: null };
  const { perfil } = leitura;
  // Só o que a tela mostra: nada de ponto base nem de disponibilidade no navegador.
  return {
    estado: "ok" as const,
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
  };
}

export async function action({ context, request }: Route.ActionArgs) {
  const sessao = exigirSessao(context);
  const formulario = await request.formData();
  const apresentacao = String(formulario.get("apresentacao") ?? "");
  const ondeTrabalhei = String(formulario.get("onde_trabalhei") ?? "");
  const envio = acompanharEnvio(apiDoUsuario(sessao));
  const resultado = await salvarApresentacao(envio.api, {
    apresentacao,
    onde_trabalhei: ondeTrabalhei,
  });
  if (!resultado.ok && resultado.motivo === "sem_sessao") throw redirect("/entrar");
  return envio.comDuvida(
    resultado.ok
      ? { resultado: "salvo" as const, campo: null }
      : {
          resultado: resultado.motivo === "sem_sessao" ? ("indisponivel" as const) : resultado.motivo,
          campo: "campo" in resultado ? resultado.campo : null,
          valores: { apresentacao, ondeTrabalhei },
        },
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
  const formulario = useFocoNoErro(certa && certa.resultado !== "salvo" ? certa : null);
  return (
    <main className="mx-auto flex min-h-dvh max-w-xl flex-col gap-5 p-6">
      <p className="font-titulo text-xl font-bold">{textos.marca}</p>
      <h1 className="font-titulo text-3xl font-bold">{t.titulo}</h1>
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
          <p className="text-sm text-tinta-suave">{t.noApp}</p>
          {mostrarFoto ? (
            <Link to="/perfil/foto" className="inline-flex min-h-11 items-center font-semibold underline underline-offset-4">
              {textos.profissional.foto.link}
            </Link>
          ) : null}
          <Form ref={formulario} method="post" className="flex flex-col gap-4">
            <EnvioEmDuvida resposta={actionData} frase={duvidaNaConta.perfil} para="tela" />
            {certa?.resultado === "salvo" ? (
              <p role="status" className="font-semibold">
                {t.resultado[certa.resultado]}
              </p>
            ) : (
              <ErroGeral id="erro-geral">{certa ? t.resultado[certa.resultado] : null}</ErroGeral>
            )}
            <label className="flex flex-col gap-2 font-semibold" htmlFor="apresentacao">
              {t.sobreMim}
              <span id="ajuda-sobre-mim" className="text-sm font-normal text-tinta-suave">
                {t.ajudaDoSobreMim}
              </span>
              <textarea
                id="apresentacao"
                name="apresentacao"
                rows={5}
                maxLength={LIMITE_DA_APRESENTACAO}
                defaultValue={actionData?.valores?.apresentacao ?? perfil.apresentacao}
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
              <textarea
                id="onde_trabalhei"
                name="onde_trabalhei"
                rows={4}
                maxLength={LIMITE_DE_ONDE_TRABALHEI}
                defaultValue={actionData?.valores?.ondeTrabalhei ?? perfil.ondeTrabalhei}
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
