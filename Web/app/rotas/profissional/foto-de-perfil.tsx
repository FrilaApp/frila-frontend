import { type SubmitEvent, useEffect, useRef, useState } from "react";
import { Form, Link, redirect, redirectDocument, useNavigation, useSubmit } from "react-router";

import { FraseDeFalha } from "../../componentes/frase-de-falha";
import { NaoDeuParaConferir, TentarDeNovo } from "../../componentes/tentar-de-novo";
import { EnvioEmDuvida, semDuvida } from "../../componentes/envio-em-duvida";
import { ErroDoCampo, ErroGeral } from "../../componentes/erro-de-formulario";
import { CAMPO_DA_CONTA } from "../../conta-da-tela";
import { prepararFoto } from "../../foto/preparar";
import { marcaDoDocumento } from "../../pwa/conta-da-aba";
import { semRepetir } from "../../servidor/sessao";
import { BASE } from "../../servidor/porteiro";
import { lerConfiguracaoDoApp } from "../../servidor/configuracao";
import { fotoDesteAmbiente, fotoEnviarLigado } from "../../servidor/deste-ambiente";
import { ehUuid } from "../../servidor/contratante/publicar-vaga";
import { exigirSessao } from "../../servidor/guarda";
import { acompanharEnvio } from "../../servidor/sem-resposta";
import { type ClienteDaFoto, enviarFoto, lerFormularioDaFoto, lerFoto, removerFotos, pedirNovaAnalise } from "../../servidor/profissional/foto";
import { lerMeuPerfil } from "../../servidor/profissional/perfil";
import { duvidaNaConta } from "../../textos/envio-em-duvida-pessoa";
import { profissionalCadastro } from "../../textos/profissional-cadastro";
import { falhaAoLer } from "../../textos/falha-ao-ler";
import { profissionalFoto } from "../../textos/profissional-foto";
import { textos } from "../../textos/pt-BR";
import { telaDesatualizada } from "../../textos/tela-desatualizada";
import type { Route } from "./+types/foto-de-perfil";

const t = profissionalFoto;
const tp = textos.profissional.perfil;
const tv = textos.profissional.vagas;

/** O aviso de sucesso vem do endereço: o envio que cai depois dele abre a dúvida e o tira (ver `pwa/sem-internet.tsx`). */
export const handle = { duvidaSemResposta: true };

export function meta() {
  return [{ title: t.tituloDaAba }, { name: "robots", content: "noindex" }];
}

/** `foto_de_perfil` ligada para a web na `configuracao_do_app`; `null` quando não deu para ler. */
async function recursoLigado(cliente: ClienteDaFoto): Promise<boolean | null> {
  const leitura = await lerConfiguracaoDoApp(cliente.api);
  return leitura.estado === "ok" ? leitura.configuracao.recursos?.foto_de_perfil === true : null;
}

const SEM_DADOS = { ligado: false, naoConferido: false, podeEnviar: false, midia: null, publicada: false, foto: null, mostradas: [] as string[], aviso: null, velha: false };

export async function loader({ context, request }: Route.LoaderArgs) {
  const sessao = exigirSessao(context);
  const cliente = fotoDesteAmbiente(sessao);
  if (!cliente) return { estado: "indisponivel" as const, ...SEM_DADOS, ...semRepetir(sessao) };
  const [perfil, ligado, atual] = await Promise.all([lerMeuPerfil(cliente.api), recursoLigado(cliente), lerFoto(cliente)]);
  if (atual.estado === "sem_sessao") throw redirect("/entrar");
  if (perfil.estado === "sem_perfil" || perfil.estado === "perfil_incompativel") return { estado: perfil.estado, ...SEM_DADOS };
  if (atual.estado !== "ok") return { estado: atual.estado, ...SEM_DADOS, ...semRepetir(sessao) };
  const feito = new URL(request.url).searchParams.get("feito");
  const emAnalise = atual.midia?.estado === "em_analise" || atual.midia?.estado === "enviando";
  const aviso =
    feito === "enviada" && emAnalise
      ? t.enviada
      : feito === "analise" && emAnalise
      ? t.novaAnalisePedida
      : feito === "removida"
      ? // Sobrou foto: chegou depois de a tela ser aberta, e a pessoa precisa saber que ela está lá.
        atual.midia === null
        ? t.removida
        : t.removidaComOutra
      : null;
  return {
    estado: "ok" as const,
    // Sem a configuração lida, nada se libera (falha fechada), e a tela não diz que está desligado: diz que não conferiu.
    ligado: ligado === true,
    naoConferido: ligado === null,
    podeEnviar: ligado === true && fotoEnviarLigado(),
    midia: atual.midia,
    publicada: atual.publicada,
    foto: atual.foto,
    mostradas: atual.mostradas,
    aviso,
    // A volta de um "remover" de tela desatualizada: nada foi removido.
    velha: new URL(request.url).searchParams.get("velha") === "1",
    // Depois das leituras: se a da configuração foi recusada, a tela não oferece repetir.
    semRepetir: semRepetir(sessao).semRepetir,
  };
}

type Falha = keyof typeof t.falhas;

/**
 * "nova_analise" vale com o recurso ligado; "remover" vale sempre; "enviar" só com a chave do Worker e o recurso ligado para a web (o servidor do Frila só recusa
 * quando está desligado em todas as plataformas, então quem confere a plataforma é a web).
 */
export async function action({ context, request }: Route.ActionArgs): Promise<{ de: "enviar" | "remover" | "nova_analise"; falha: Falha; duvida?: true }> {
  const sessao = exigirSessao(context);
  // Só o envio é multipart (remover é urlencoded): com a chave desligada, a foto é recusada sem o corpo ser lido.
  if (!fotoEnviarLigado() && request.headers.get("Content-Type")?.toLowerCase().startsWith("multipart/")) {
    return { de: "enviar", falha: "envio_indisponivel" };
  }
  const formulario = await lerFormularioDaFoto(request);
  if (formulario === "grande") return { de: "enviar", falha: "grande" };
  if (formulario === "ilegivel") return { de: "enviar", falha: "indisponivel" };
  const cliente = fotoDesteAmbiente(sessao);
  const intencao = formulario.get("intencao");
  const de = intencao === "remover" || intencao === "nova_analise" ? intencao : "enviar";
  if (!cliente) return { de, falha: "indisponivel" };

  if (de === "nova_analise") {
    const ligado = await recursoLigado(cliente);
    if (ligado === null) return { de, falha: "indisponivel" };
    if (!ligado) return { de, falha: "recurso_desligado" };
    const envio = acompanharEnvio(cliente.api);
    const feito = await pedirNovaAnalise({ ...cliente, api: envio.api }, String(formulario.get("mostrada") ?? ""));
    if (feito.ok) throw redirect("/perfil/foto?feito=analise");
    if (feito.motivo === "sem_sessao") throw redirect("/entrar");
    return envio.comDuvida({ de, falha: feito.motivo });
  }

  if (de === "remover") {
    // A tela desta versão diz quais fotos mostrava. Sem isso, a que está lá pode não ser a que a pessoa viu: nada sai, e
    // a página vem de novo para ela conferir.
    const mostradas = formulario.getAll("mostradas").map(String);
    if (mostradas.length === 0 || !mostradas.every(ehUuid) || new Set(mostradas).size !== mostradas.length) {
      throw redirectDocument(new URL(`${BASE}/perfil/foto?velha=1`, request.url).toString());
    }
    const envio = acompanharEnvio(cliente.api);
    const feito = await removerFotos({ ...cliente, api: envio.api }, mostradas);
    if (feito.ok) throw redirect("/perfil/foto?feito=removida");
    if (feito.motivo === "sem_sessao") throw redirect("/entrar");
    return envio.comDuvida({ de, falha: feito.motivo });
  }

  if (formulario.get("intencao") !== "enviar") return { de, falha: "indisponivel" };
  if (!fotoEnviarLigado()) return { de, falha: "envio_indisponivel" };
  const ligado = await recursoLigado(cliente);
  if (ligado === null) return { de, falha: "indisponivel" };
  if (!ligado) return { de, falha: "recurso_desligado" };
  const arquivo = formulario.get("foto");
  if (!(arquivo instanceof Blob) || arquivo.size === 0) return { de, falha: "sem_arquivo" };
  const feito = await enviarFoto(cliente, new Uint8Array(await arquivo.arrayBuffer()));
  if (feito.ok) throw redirect("/perfil/foto?feito=enviada");
  if (feito.motivo === "sem_sessao") throw redirect("/entrar");
  return { de, falha: feito.motivo, ...(feito.semResposta ? { duvida: true as const } : {}) };
}

const classeDoLink = "inline-flex min-h-11 items-center font-semibold underline underline-offset-4";
const classeDoBotao = "min-h-12 w-full rounded-controle bg-acao px-6 text-xl font-bold text-sobre-acao disabled:opacity-60";
const classeDoSecundario = "min-h-11 self-start rounded-controle border border-borda px-4 font-semibold disabled:opacity-60";
const classeDoCartao = "flex flex-col gap-2 rounded-cartao border border-borda bg-superficie p-4";
const AVISO_DO_ESTADO = {
  sem_perfil: tp.semPerfil,
  perfil_incompativel: tv.perfilIncompativel,
  conta_suspensa: t.falhas.conta_suspensa,
  indisponivel: t.falhas.indisponivel,
} as const;

// TELA PROVISÓRIA: substituir pelo high-fi do Fabrício
export default function FotoDePerfil({ loaderData, actionData }: Route.ComponentProps) {
  const { estado, ligado, naoConferido, podeEnviar, midia, publicada, foto, mostradas, aviso, velha } = loaderData;
  // Mostrado uma vez: recarregar ou voltar não repetem o aviso.
  useEffect(() => {
    if (velha) window.history.replaceState(window.history.state, "", window.location.pathname);
  }, [velha]);
  const navegacao = useNavigation();
  const enviar = useSubmit();
  const formulario = useRef<HTMLFormElement>(null);
  const campo = useRef<HTMLInputElement>(null);
  const avisoDoFeito = useRef<HTMLParagraphElement>(null);
  const emAndamento = useRef(false);
  // Sem JavaScript o envio não existe: o campo só liga depois que a página ganha vida.
  const [pronto, setPronto] = useState(false);
  const [preparando, setPreparando] = useState(false);
  // `vez` muda a cada recusa: o mesmo erro, de novo, é um aviso novo (lido outra vez) e devolve o foco.
  const [falhaLocal, setFalhaLocal] = useState<{ falha: "sem_arquivo" | "nao_e_imagem" | "sem_rede"; vez: number } | null>(null);
  const recusas = useRef(0);
  // A resposta do servidor que a pessoa já deixou para trás ao escolher outro arquivo.
  const [dispensada, setDispensada] = useState<typeof actionData>(undefined);
  const recusar = (falha: "sem_arquivo" | "nao_e_imagem" | "sem_rede") => setFalhaLocal({ falha, vez: ++recusas.current });

  const indo = navegacao.formData?.get("intencao");
  const ocupado = preparando || navegacao.state !== "idle";
  const certa = semDuvida(actionData);
  const falhaDoServidor = actionData !== dispensada && certa?.de === "enviar" ? certa.falha : null;
  const falhaDoEnvio = ocupado ? null : (falhaLocal?.falha ?? falhaDoServidor);
  const falhaDaRemocao = !ocupado && certa?.de === "remover" ? certa.falha : null;
  const falhaDaAnalise = !ocupado && certa?.de === "nova_analise" ? certa.falha : null;
  const semAprovacao = ligado && (midia?.estado === "recusada" || midia?.estado === "nao_publicada");
  const cabeAnalise = semAprovacao && midia?.novaAnalise !== undefined;
  const situacao = !midia ? null : ligado || naoConferido ? t.estado[midia.estado as keyof typeof t.estado] : { titulo: t.guardada, texto: t.recursoDesligadoComFoto };

  useEffect(() => setPronto(true), []);
  useEffect(() => {
    if (!aviso) return;
    formulario.current?.reset();
    avisoDoFeito.current?.focus();
  }, [aviso, loaderData]);
  useEffect(() => {
    if (falhaDoEnvio) campo.current?.focus();
  }, [falhaDoEnvio, falhaLocal, actionData]);

  /** Converte no aparelho e só então envia ao Worker: o arquivo original nunca sai do navegador. */
  async function aoEnviar(evento: SubmitEvent<HTMLFormElement>) {
    evento.preventDefault();
    if (emAndamento.current) return;
    setFalhaLocal(null);
    const arquivo = campo.current?.files?.[0];
    if (!arquivo) return recusar("sem_arquivo");
    if (!navigator.onLine) return recusar("sem_rede");
    emAndamento.current = true;
    setPreparando(true);
    try {
      let jpeg: Blob;
      try {
        jpeg = await prepararFoto(arquivo);
      } catch {
        recusar("nao_e_imagem");
        return;
      } finally {
        setPreparando(false);
      }
      const dados = new FormData();
      // Montado à mão: o evento `formdata` de um formulário não passa por aqui.
      dados.set(CAMPO_DA_CONTA, marcaDoDocumento());
      dados.set("intencao", "enviar");
      // Nome fixo: o nome do arquivo no aparelho não interessa a ninguém.
      dados.set("foto", jpeg, "foto.jpg");
      await enviar(dados, { method: "post", encType: "multipart/form-data", action: "/perfil/foto" });
    } finally {
      emAndamento.current = false;
    }
  }

  return (
    <main className="mx-auto flex min-h-dvh max-w-xl flex-col gap-5 p-6">
      <p className="font-titulo text-xl font-bold">{textos.marca}</p>
      <h1 className="font-titulo text-3xl font-bold">{t.titulo}</h1>
      {velha && !actionData ? <ErroGeral focar={loaderData}>{telaDesatualizada.foto}</ErroGeral> : null}
      <EnvioEmDuvida resposta={actionData} frase={duvidaNaConta.foto} para="tela" avisos={["feito"]} />
      {estado !== "ok" ? (
        <>
          <p role="alert"><FraseDeFalha frase={AVISO_DO_ESTADO[estado]} /></p>
          {estado === "indisponivel" ? <TentarDeNovo /> : null}
          {estado === "sem_perfil" ? (
            <Link to="/perfil/cadastro" className={`${classeDoBotao} inline-flex items-center justify-center`}>
              {profissionalCadastro.abrir}
            </Link>
          ) : null}
        </>
      ) : (
        <>
          {aviso && !actionData ? (
            <p ref={avisoDoFeito} tabIndex={-1} role="status" className="font-semibold">
              {aviso}
            </p>
          ) : null}
          <p>{t.explicacao}</p>
          <section className={classeDoCartao} aria-labelledby="situacao-da-foto">
            {foto ? (
              <img src={foto} alt={t.descricaoDaImagem} width={160} height={160} className="size-40 self-center rounded-full border border-borda object-cover" />
            ) : null}
            <h2 id="situacao-da-foto" className="font-semibold">
              {situacao ? situacao.titulo : t.semFoto}
            </h2>
            {situacao ? <p>{cabeAnalise && midia?.estado === "nao_publicada" ? t.naoPublicadaComNovaAnalise : situacao.texto}</p> : null}
            {ligado && midia?.estado === "recusada" && midia.motivo ? <p>{t.motivos[midia.motivo]}</p> : null}
            {foto && publicada && midia?.estado !== "aprovada" ? <p className="text-sm text-tinta-suave">{t.anteriorVale}</p> : null}
            {/* Sem JavaScript funciona igual: é um formulário sem campo nenhum para a pessoa preencher. */}
            {cabeAnalise ? (
              <Form method="post" action="/perfil/foto" className="flex flex-col">
                <input type="hidden" name="intencao" value="nova_analise" />
                <input type="hidden" name="mostrada" value={midia?.novaAnalise} />
                <button type="submit" disabled={ocupado} className={classeDoSecundario}>
                  {indo === "nova_analise" ? t.pedindoNovaAnalise : t.pedirNovaAnalise}
                </button>
              </Form>
            ) : semAprovacao ? (
              <p>{t.falarComSuporte}</p>
            ) : null}
            {falhaDaAnalise ? (
              <ErroGeral>
                {t.falhas[falhaDaAnalise]}
              </ErroGeral>
            ) : null}
          </section>

          {podeEnviar ? (
            <Form ref={formulario} method="post" action="/perfil/foto" encType="multipart/form-data" onSubmit={aoEnviar} noValidate data-avisa-sem-internet className="flex flex-col gap-3">
              <label className="flex flex-col gap-2 font-semibold" htmlFor="foto">
                {midia ? t.trocar : t.escolher}
                <input
                  ref={campo}
                  id="foto"
                  type="file"
                  accept="image/*"
                  disabled={!pronto || ocupado}
                  onChange={() => {
                    setFalhaLocal(null);
                    setDispensada(actionData);
                  }}
                  aria-invalid={falhaDoEnvio ? true : undefined}
                  aria-describedby={falhaDoEnvio ? "erro-da-foto" : undefined}
                  className="min-h-11 w-full rounded-controle border border-borda bg-superficie p-3 text-lg font-normal"
                />
              </label>
              {falhaDoEnvio ? (
                <ErroDoCampo key={falhaLocal?.vez ?? "servidor"} id="erro-da-foto">
                  {t.falhas[falhaDoEnvio]}
                </ErroDoCampo>
              ) : null}
              <noscript>
                <p className="font-semibold">{t.semJavaScript}</p>
              </noscript>
              <button type="submit" disabled={!pronto || ocupado} className={classeDoBotao}>
                {preparando ? t.preparando : indo === "enviar" ? t.enviando : t.enviar}
              </button>
              <p role="status" className="sr-only">
                {preparando ? t.preparando : indo === "enviar" ? t.enviando : ""}
              </p>
            </Form>
          ) : (
            <>
              {/* Com o recurso desligado e uma foto guardada, o cartão acima já explica. */}
              {!ligado && !naoConferido && !midia ? <p>{t.falhas.recurso_desligado}</p> : null}
              {naoConferido ? <NaoDeuParaConferir frase={falhaAoLer.opcoesDaFoto} /> : null}
              {ligado ? <p>{t.envioIndisponivel}</p> : null}
              {falhaDoEnvio ? (
                <ErroGeral>
                  {t.falhas[falhaDoEnvio]}
                </ErroGeral>
              ) : null}
            </>
          )}

          {midia ? (
            // Outras fotos, outra pergunta: depois de remover, ela volta fechada sobre a que sobrou.
            <details key={mostradas.join()}>
              <summary className={`${classeDoLink} cursor-pointer`}>{t.remover}</summary>
              <Form method="post" action="/perfil/foto" className="flex flex-col gap-2 pt-2">
                <input type="hidden" name="intencao" value="remover" />
                {mostradas.map((id) => (
                  <input key={id} type="hidden" name="mostradas" value={id} />
                ))}
                <p className="font-semibold">{t.perguntaRemover}</p>
                <p id="efeito-de-remover">{podeEnviar ? `${t.efeitoRemover} ${t.outraDepois}` : t.efeitoRemover}</p>
                <button type="submit" disabled={ocupado} aria-describedby="efeito-de-remover" className={classeDoSecundario}>
                  {indo === "remover" ? t.removendo : t.confirmarRemover}
                </button>
              </Form>
            </details>
          ) : null}
          {/* Sem JavaScript o <details> volta fechado: o motivo da recusa fica à vista. */}
          {falhaDaRemocao ? (
            <ErroGeral>
              {t.falhas[falhaDaRemocao]}
            </ErroGeral>
          ) : null}
        </>
      )}
      <Link to="/perfil" className={classeDoLink}>
        {tp.verPerfil}
      </Link>
    </main>
  );
}
