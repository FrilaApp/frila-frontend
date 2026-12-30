import { type ComponentProps, useEffect, useState } from "react";
import { Form, Link, redirect, redirectDocument, useLocation, useNavigation } from "react-router";

import { emDuvida, EnvioEmDuvida, semDuvida } from "../../componentes/envio-em-duvida";
import { ErroGeral } from "../../componentes/erro-de-formulario";
import { useFocoNoErro } from "../../componentes/foco-no-erro";
import { BASE } from "../../servidor/porteiro";
import { lerConfiguracaoDoApp } from "../../servidor/configuracao";
import { apiDoUsuario, fotoEnviarLigado } from "../../servidor/deste-ambiente";
import { exigirSessao } from "../../servidor/guarda";
import { temFoto } from "../../servidor/profissional/foto";
import { LIMITE_DA_APRESENTACAO, LIMITE_DE_ONDE_TRABALHEI, lerMeuPerfil, salvarApresentacao } from "../../servidor/profissional/perfil";
import { guardarDigitado, lerDigitado } from "../../servidor/profissional/perfil-digitado";
import { acompanharEnvio } from "../../servidor/sem-resposta";
import { duvidaNaConta } from "../../textos/envio-em-duvida-pessoa";
import { publico } from "../../textos/publico";
import { profissionalCadastro } from "../../textos/profissional-cadastro";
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

export async function loader({ context, request }: Route.LoaderArgs) {
  const sessao = exigirSessao(context);
  // Só a volta de um envio que deu certo traz a marca no endereço.
  const salvo = new URL(request.url).searchParams.has("salvo");
  // A volta de um envio de tela desatualizada: nada foi gravado.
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
    digitado: velha ? lerDigitado(request, sessao.usuarioId) : undefined,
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
  // A tela desta versão manda cada texto e o que mostrava dele, uma vez cada. Sem isso não dá para saber o que a pessoa
  // mexeu, e gravar apagaria o que foi escrito em outro aparelho: nada é gravado, e a página vem de novo.
  const inteiro = ["apresentacao", "apresentacao_antes", "onde_trabalhei", "onde_trabalhei_antes"].every((campo) => {
    const valores = formulario.getAll(campo);
    return valores.length === 1 && typeof valores[0] === "string";
  });
  if (!inteiro) {
    const digitado = { apresentacao: String(formulario.get("apresentacao") ?? ""), ondeTrabalhei: String(formulario.get("onde_trabalhei") ?? "") };
    const cookies = guardarDigitado(request, sessao.usuarioId, digitado).map((linha): [string, string] => ["Set-Cookie", linha]);
    // Endereço completo, como nas preferências: o código da tela antiga não sabe dizer isso.
    throw redirectDocument(new URL(`${BASE}/perfil?velha=1`, request.url).toString(), { headers: cookies });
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
function TextoDoPerfil({ salvo, digitado, voltou, ...campo }: { salvo: string; digitado: string | undefined; voltou: string | undefined } & ComponentProps<"textarea"> & { name: string }) {
  const [mostrado] = useState(salvo);
  // O que veio de uma tela desatualizada e difere do salvo: os dois ficam à vista, para a pessoa conferir.
  const difere = voltou !== undefined && semDiferencaDeLinha(voltou) !== semDiferencaDeLinha(mostrado);
  const idDoSalvo = `salvo-${campo.name}`;
  return (
    <>
      <input type="hidden" name={`${campo.name}_antes`} value={mostrado} />
      <textarea {...campo} defaultValue={digitado ?? voltou ?? mostrado} aria-describedby={difere ? `${campo["aria-describedby"]} ${idDoSalvo}` : campo["aria-describedby"]} />
      {difere ? (
        <span id={idDoSalvo} className="text-sm font-normal wrap-anywhere whitespace-pre-wrap">
          {mostrado ? telaDesatualizada.salvoAgora.replace("{texto}", () => mostrado) : telaDesatualizada.salvoVazio}
        </span>
      ) : null}
    </>
  );
}

const classeDoCampo = "w-full rounded-controle border border-borda bg-superficie p-3 text-lg";
const classeDoBotao = "min-h-12 w-full rounded-controle bg-acao px-6 text-xl font-bold text-sobre-acao disabled:opacity-60";
const AVISO_DO_ESTADO = {
  sem_perfil: t.semPerfil,
  perfil_incompativel: tv.perfilIncompativel,
  conta_suspensa: tv.contaSuspensa,
  indisponivel: tv.indisponivel,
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
                // Campo que veio vazio mostra o salvo: salvar sem olhar não apagaria o que foi escrito em outro aparelho.
                voltou={loaderData.digitado?.apresentacao || undefined}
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
                voltou={loaderData.digitado?.ondeTrabalhei || undefined}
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
