import { useEffect } from "react";
import { mascararDocumento, normalizarDocumento, formatoDocumentoValido } from "../servidor/documento";
import { data, Form, Link, redirect, useNavigation } from "react-router";

import { contextoDaSessao } from "../contexto";
import { PRIVACIDADE, TERMOS } from "../paginas-publicas";
import { apagarCookiesDeExcluida, lerExcluida } from "../servidor/conta/aviso-de-excluida";
import type { SessaoAcabou } from "../servidor/guarda";
import {
  appleEntrarLigado,
  authDesteAmbiente,
  emailsDeDemonstracao,
  googleLigadoNesteAmbiente,
  lerEsperaOtpDiretoDesteAmbiente,
} from "../servidor/deste-ambiente";
import { BASE } from "../servidor/porteiro";
import { cookieDoAparelhoSolto, lerSoltoDoAparelho } from "../servidor/push";
import {
  cookieDoDispositivo,
  cookiesDaSessao,
  ehPedidoSeguro,
  lerCookieDoDispositivo,
  visitanteDoPedido,
} from "../servidor/sessao";
import { entrarEVoltar, voltaDepoisDeEntrar } from "../servidor/volta-para-bloquear";
import { textos } from "../textos/pt-BR";
import { CampoDeSenha } from "../componentes/campo-de-senha";
import { PassoCodigoOtp } from "./passo-codigo-otp";
import type { Route } from "./+types/entrar";

type Erro = keyof typeof textos.entrar.erros | "documento_invalido";
type Passo = (
  | { passo: "email"; email: string; erro?: Erro; tentativaId?: string }
  | { passo: "codigo"; email: string; reenviado?: boolean; reenviarEmSegundos?: number; erro?: Erro; tentativaId?: string }
  | {
      passo: "desafio";
      email: string;
      desafioId: string;
      reenviado?: boolean;
      reenviarEmSegundos?: number;
      erro?: Erro;
      tentativaId?: string;
    }) & { porDocumento?: boolean };

const FORMATO_DO_EMAIL = /^[^\s@]+@[^\s@]+\.[^\s@]+$/;

export function meta() {
  return [{ title: textos.entrar.tituloDaAba }, { name: "robots", content: "noindex" }];
}

export function loader({ request, context }: Route.LoaderArgs) {
  const volta = voltaDepoisDeEntrar(request);
  if (context.get(contextoDaSessao)) {
    throw redirect(volta ?? "/");
  }
  const acabou = new URL(request.url).searchParams.get("sessao");
  const erroParam = new URL(request.url).searchParams.get("erro");
  const erroUrl: Erro | undefined =
    erroParam && Object.prototype.hasOwnProperty.call(textos.entrar.erros, erroParam)
      ? (erroParam as Erro)
      : undefined;
  const excluida = lerExcluida(request);
  const soltarAvisos = lerSoltoDoAparelho(request);
  const dados = {
    ...(authDesteAmbiente()?.documentoLigado === true ? { documentoLigado: true as const } : {}),
    appleLigado: appleEntrarLigado(),
    googleLigado: googleLigadoNesteAmbiente(),
    erroUrl,
    ...(volta ? { volta } : {}),
    ...(acabou && Object.hasOwn(textos.entrar.sessaoAcabou, acabou) ? { sessaoAcabou: acabou as SessaoAcabou } : {}),
    ...(soltarAvisos ? { soltarAvisos } : {}),
  };
  if (excluida === null && !soltarAvisos) return dados;
  const cabecalhos = new Headers();
  if (excluida !== null) {
    // Uma vez só: quem entrar e sair com outra conta neste navegador não pode ler isto.
    for (const linha of apagarCookiesDeExcluida(request)) cabecalhos.append("Set-Cookie", linha);
  }
  if (soltarAvisos) cabecalhos.append("Set-Cookie", cookieDoAparelhoSolto(null, ehPedidoSeguro(request)));
  return data({ ...dados, ...(excluida !== null ? { excluida } : {}) }, { headers: cabecalhos });
}

function lerEsperaDoFormulario(formulario: FormData): number | undefined {
  const bruto = formulario.get("reenviar_em_segundos");
  if (typeof bruto !== "string") return undefined;
  const texto = bruto.trim();
  if (!/^\d+$/.test(texto)) return undefined;
  const valor = Number(texto);
  if (!Number.isSafeInteger(valor) || valor < 1 || valor > 3600) return undefined;
  return valor;
}

async function esperaDoPassoOuAmbiente(formulario: FormData): Promise<number | undefined> {
  return lerEsperaDoFormulario(formulario) ?? (await lerEsperaOtpDiretoDesteAmbiente());
}

export async function action({ request }: Route.ActionArgs) {
  const formulario = await request.formData();
  const bruto = String(formulario.get("email") ?? "");
  let email = bruto.trim().toLowerCase();
  const senha = String(formulario.get("senha") ?? "");
  const codigo = String(formulario.get("codigo") ?? "").trim();
  const desafioId = String(formulario.get("desafio_id") ?? "").trim();
  const intencao = String(formulario.get("intencao") ?? "");
  const tentativaId = String(formulario.get("tentativa_id") ?? "").trim() || undefined;
  const auth = authDesteAmbiente();
  const porDocumento = auth?.documentoLigado === true && !email.includes("@") && !["pedir", "confirmar"].includes(intencao);
  const desafioDocumento = porDocumento && ["confirmar_desafio", "reenviar_desafio"].includes(intencao);
  if (porDocumento || (auth?.documentoLigado && !email.includes("@"))) email = ""; // não ecoar documento no retorno
  const comTentativa = <T extends Passo>(passo: T): T => ({ ...passo, ...(tentativaId ? { tentativaId } : {}), ...(porDocumento ? { porDocumento: true } : {}) });
  const seguro = ehPedidoSeguro(request);
  // O formulário envia para o próprio endereço, e o `volta` segue nele até o fim da entrada.
  const depois = voltaDepoisDeEntrar(request) ?? "/";
  const visitante = visitanteDoPedido(request);
  if (porDocumento && !desafioDocumento && !formatoDocumentoValido(bruto)) {
    return comTentativa({ passo: "email", email, erro: "documento_invalido" }) satisfies Passo;
  }
  if (!porDocumento && (!FORMATO_DO_EMAIL.test(email) || email.length > 254)) {
    return { passo: "email", email, erro: "email_invalido" } satisfies Passo;
  }
  if (!auth) return { passo: "email", email, erro: "indisponivel" } satisfies Passo;
  const ehDemonstracao = emailsDeDemonstracao().has(email);

  if (intencao === "pedir") {
    // Apenas contas de demonstração usam código em /entrar; contas reais entram com senha (ou criam conta em /criar-conta).
    if (!ehDemonstracao) {
      return { passo: "email", email, erro: "codigo_apenas_demo" } satisfies Passo;
    }
    const reenviarEmSegundos = await lerEsperaOtpDiretoDesteAmbiente();
    return {
      passo: "codigo",
      email,
      ...(reenviarEmSegundos !== undefined ? { reenviarEmSegundos } : {}),
    } satisfies Passo;
  }

  if (intencao === "confirmar") {
    if (!ehDemonstracao) {
      return { passo: "email", email, erro: "codigo_apenas_demo" } satisfies Passo;
    }
    if (codigo.length === 0 || codigo.length > 64) {
      const reenviarEmSegundos = await lerEsperaOtpDiretoDesteAmbiente();
      return {
        passo: "codigo",
        email,
        erro: "codigo_incompleto",
        ...(reenviarEmSegundos !== undefined ? { reenviarEmSegundos } : {}),
      } satisfies Passo;
    }
    const entrada = await auth.entrarDemonstracao(email, codigo);
    if (!entrada.ok) {
      const reenviarEmSegundos = await lerEsperaOtpDiretoDesteAmbiente();
      return {
        passo: "codigo",
        email,
        erro: entrada.motivo,
        ...(reenviarEmSegundos !== undefined ? { reenviarEmSegundos } : {}),
      } satisfies Passo;
    }

    const cabecalhos = new Headers();
    for (const linha of cookiesDaSessao(entrada.sessao, seguro)) cabecalhos.append("Set-Cookie", linha);
    throw redirect(depois, { headers: cabecalhos });
  }

  if (intencao === "confirmar_desafio") {
    if (ehDemonstracao) {
      return { passo: "email", email, erro: "conta_demo" } satisfies Passo;
    }
    if (!/^\d{6}$/.test(codigo)) {
      const reenviarEmSegundos = await esperaDoPassoOuAmbiente(formulario);
      return comTentativa({
        passo: "desafio",
        email,
        desafioId,
        erro: "codigo_incompleto",
        ...(reenviarEmSegundos !== undefined ? { reenviarEmSegundos } : {}),
      }) satisfies Passo;
    }
    const lembrarDispositivo = formulario.get("lembrar_dispositivo") === "sim";
    const res = await auth.confirmarDispositivoOtp({
      tipo: "login_dispositivo",
      desafioId,
      codigo,
      lembrarDispositivo,
      visitante,
    });
    if (!res.ok) {
      if (res.motivo === "desafio_expirado" || res.motivo === "desafio_ja_usado") {
        return comTentativa({ passo: "email", email, erro: res.motivo }) satisfies Passo;
      }
      const reenviarEmSegundos = await esperaDoPassoOuAmbiente(formulario);
      return comTentativa({
        passo: "desafio",
        email,
        desafioId,
        erro: res.motivo,
        ...(reenviarEmSegundos !== undefined ? { reenviarEmSegundos } : {}),
      }) satisfies Passo;
    }
    const cabecalhos = new Headers();
    for (const linha of cookiesDaSessao(res.sessao, seguro)) cabecalhos.append("Set-Cookie", linha);
    if (res.deviceToken) cabecalhos.append("Set-Cookie", cookieDoDispositivo(res.deviceToken, seguro));
    throw redirect(res.precisaDefinirSenha ? "/definir-senha?origem=pendente" : depois, { headers: cabecalhos });
  }

  if (intencao === "reenviar_desafio") {
    if (ehDemonstracao) {
      return { passo: "email", email, erro: "conta_demo" } satisfies Passo;
    }
    const res = await auth.reenviarDispositivoOtp({ desafioId, visitante });
    if (!res.ok) {
      if (res.motivo === "desafio_expirado" || res.motivo === "desafio_ja_usado") {
        return comTentativa({ passo: "email", email, erro: res.motivo }) satisfies Passo;
      }
      const reenviarEmSegundos = await esperaDoPassoOuAmbiente(formulario);
      return comTentativa({
        passo: "desafio",
        email,
        desafioId,
        erro: res.motivo,
        ...(reenviarEmSegundos !== undefined ? { reenviarEmSegundos } : {}),
      }) satisfies Passo;
    }
    return comTentativa({
      passo: "desafio",
      email,
      desafioId,
      reenviado: true,
      reenviarEmSegundos: res.reenviarEmSegundos,
    }) satisfies Passo;
  }

  // Intenção padrão: login habitual por e-mail e senha com validação server-side de dispositivo confiável
  if (ehDemonstracao) {
    return { passo: "email", email, erro: "conta_demo" } satisfies Passo;
  }
  if (senha.length === 0) {
    return comTentativa({ passo: "email", email, erro: "senha_invalida" }) satisfies Passo;
  }
  const deviceToken = lerCookieDoDispositivo(request);
  const entrada = await auth.autenticarSenha({ ...(porDocumento ? { identificador: normalizarDocumento(bruto) } : { email }), senha, deviceToken, visitante });
  if (!entrada.ok) {
    return comTentativa({ passo: "email", email, erro: entrada.motivo }) satisfies Passo;
  }

  if (entrada.status === "desafio_otp") {
    const passoDesafio: Passo = {
      passo: "desafio",
      ...(porDocumento ? { porDocumento: true } : {}),
      email,
      desafioId: entrada.desafioId,
      ...(entrada.reenviarEmSegundos !== undefined ? { reenviarEmSegundos: entrada.reenviarEmSegundos } : {}),
    };
    if (entrada.descartarDeviceToken) {
      return data(passoDesafio, { headers: { "Set-Cookie": cookieDoDispositivo(null, seguro) } });
    }
    return passoDesafio;
  }

  const cabecalhos = new Headers();
  for (const linha of cookiesDaSessao(entrada.sessao, seguro)) cabecalhos.append("Set-Cookie", linha);
  throw redirect(entrada.precisaDefinirSenha ? "/definir-senha?origem=pendente" : depois, { headers: cabecalhos });
}

const classeDoCampo = "min-h-12 w-full rounded-controle border border-borda bg-superficie px-4 text-lg";
const classeDoBotao = "min-h-12 w-full rounded-controle bg-acao px-4 text-xl font-bold text-sobre-acao disabled:opacity-60";
const classeDoBotaoSecundario =
  "inline-flex min-h-12 w-full items-center justify-center rounded-controle border border-borda bg-superficie px-4 text-lg font-semibold";
const classeDoLink = "min-h-11 font-semibold underline underline-offset-4";

// TELA PROVISÓRIA: substituir pelo high-fi do Fabrício
export default function Entrar({ actionData, loaderData }: Route.ComponentProps) {
  const navegacao = useNavigation();
  const enviando = navegacao.state !== "idle";
  const estado: Passo = actionData ?? { passo: "email", email: "", erro: loaderData?.erroUrl };
  const erro = estado.erro === "documento_invalido" ? textos.documento.erros.documento_invalido : estado.erro ? textos.entrar.erros[estado.erro] : null;
  const documentoLigado = loaderData?.documentoLigado === true;
  const appleLigado = loaderData?.appleLigado === true;
  const googleLigado = loaderData?.googleLigado === true;
  const soltarAvisos = loaderData && "soltarAvisos" in loaderData ? loaderData.soltarAvisos : undefined;

  useEffect(() => {
    if (!soltarAvisos || !("serviceWorker" in navigator)) return;
    void navigator.serviceWorker.ready
      .then((reg) => reg.active?.postMessage({ tipo: "frila-avisos", soltar: soltarAvisos }))
      .catch(() => {});
  }, [soltarAvisos]);

  return (
    <main className="mx-auto flex min-h-dvh max-w-md flex-col justify-center gap-6 p-6">
      <p className="font-titulo text-xl font-bold">{textos.marca}</p>

      {estado.passo === "email" ? (
        <Form method="post" className="flex flex-col gap-4" noValidate>
          <h1 className="font-titulo text-3xl font-bold">{textos.entrar.titulo}</h1>
          {loaderData && "excluida" in loaderData && typeof loaderData.excluida === "number" && !actionData ? (
            <div role="status" className="flex flex-col gap-1">
              <p className="font-semibold">{textos.entrar.contaExcluida.titulo}</p>
              <p>
                {loaderData.excluida > 0 ? `${textos.entrar.contaExcluida.turnos.replace("{n}", String(loaderData.excluida))} ` : ""}
                {textos.entrar.contaExcluida.corpo}
              </p>
            </div>
          ) : loaderData?.sessaoAcabou && !actionData ? (
            <p role="status" className="font-semibold">
              {textos.entrar.sessaoAcabou[loaderData.sessaoAcabou]}
            </p>
          ) : null}
          <p className="text-tinta-suave">{documentoLigado ? textos.documento.loginCorpo : textos.entrar.corpo}</p>
          <label className="flex flex-col gap-2 font-semibold" htmlFor="email">
            {documentoLigado ? textos.documento.identificador : textos.entrar.rotuloDoEmail}
            <input
              id="email"
              name="email"
              type={documentoLigado ? "text" : "email"}
              placeholder={documentoLigado ? textos.documento.identificador : undefined}
              autoComplete={documentoLigado ? "username" : "email"}
              inputMode={documentoLigado ? "text" : "email"}
              onBlur={documentoLigado ? (evento) => { evento.currentTarget.value = mascararDocumento(evento.currentTarget.value); } : undefined}
              autoCapitalize="none"
              spellCheck={false}
              required
              defaultValue={estado.email}
              aria-invalid={erro ? true : undefined}
              aria-describedby={erro ? "erro" : undefined}
              className={classeDoCampo}
            />
          </label>
          <label className="flex flex-col gap-2 font-semibold" htmlFor="senha">
            {textos.entrar.rotuloDaSenha}
            <CampoDeSenha
              id="senha"
              name="senha"
              autoComplete="current-password"
              required
              ariaInvalid={Boolean(erro)}
              ariaDescribedBy={erro ? "erro" : undefined}
              className={classeDoCampo}
              ocultarAoEnviar={enviando}
              rotuloMostrar={textos.definirSenha.mostrarSenha}
              rotuloOcultar={textos.definirSenha.ocultarSenha}
            />
          </label>
          {erro ? (
            <div id="erro" role="alert" className="flex flex-col gap-2 font-semibold">
              <p>{erro}</p>
              {estado.porDocumento ? <p>{textos.documento.avisoEmail}</p> : null}
              {estado.erro === "codigo_apenas_demo" ? (
                <Link to="/recuperar-senha" className={classeDoLink}>
                  {textos.entrar.esqueciSenha}
                </Link>
              ) : null}
            </div>
          ) : null}
          <button type="submit" name="intencao" value="entrar" disabled={enviando} className={classeDoBotao}>
            {enviando ? textos.entrar.entrando : textos.entrar.entrarComSenha}
          </button>

          {appleLigado || googleLigado ? (
            <div className="botoes-login-social">
              {appleLigado ? (
                <a href={`${BASE}/entrar/apple`} className={`${classeDoBotaoSecundario} botao-login-apple`}>
                  <img src={`${BASE}/marcas/apple-siwa-logo-only-branco.svg`} alt="" aria-hidden="true" className="logo-login-apple logo-login-apple-claro" width="56" height="56" />
                  <img src={`${BASE}/marcas/apple-siwa-logo-only-preto.svg`} alt="" aria-hidden="true" className="logo-login-apple logo-login-apple-escuro" width="56" height="56" />
                  <span>{textos.entrar.entrarComApple}</span>
                </a>
              ) : null}

              {googleLigado ? (
                // Link (GET) e não formulário: a política de conteúdo (`form-action 'self'`) barraria o redirecionamento ao Google.
                <a href={`${BASE}/entrar/google`} className={`${classeDoBotaoSecundario} botao-login-google`}>
                  <img src={`${BASE}/marcas/google-g-oficial.png`} alt="" aria-hidden="true" className="logo-login-google" width="200" height="204" />
                  {textos.entrar.entrarComGoogle}
                </a>
              ) : null}
            </div>
          ) : null}

          {appleLigado || googleLigado ? (
            <p className="text-xs text-tinta-suave">{textos.entrar.avisoVinculoSocial}</p>
          ) : null}

          <div className="flex flex-wrap items-center justify-between gap-2 pt-1 text-sm">
            <Link to="/recuperar-senha" className={classeDoLink}>
              {textos.entrar.esqueciSenha}
            </Link>
            <Link to="/criar-conta" className={classeDoLink}>
              {textos.entrar.criarConta}
            </Link>
          </div>

          <div className="border-t border-borda pt-3">
            <button
              type="submit"
              name="intencao"
              value="pedir"
              disabled={enviando}
              className={`${classeDoLink} text-sm text-tinta-suave`}
            >
              {textos.entrar.pedirCodigo}
            </button>
          </div>
        </Form>
      ) : estado.passo === "desafio" ? (
        <PassoCodigoOtp
          titulo={textos.entrar.tituloDoDesafio}
          descricao={
            <>
              {estado.porDocumento ? textos.documento.codigoEnviado : <>{textos.entrar.corpoDoDesafio} <strong className="break-all text-tinta">{estado.email}</strong></>}
            </>
          }
          email={estado.email}
          desafioId={estado.desafioId}
          rotuloDoCodigo={textos.entrar.rotuloDoCodigo}
          textoConfirmar={textos.entrar.confirmar}
          textoConferindo={textos.entrar.conferindo}
          textoReenviar={textos.entrar.reenviar}
          intencaoConfirmar="confirmar_desafio"
          intencaoReenviar="reenviar_desafio"
          enviando={enviando}
          erro={erro && estado.porDocumento ? `${erro} ${textos.documento.avisoEmail}` : erro}
          reenviado={estado.reenviado}
          reenviarEmSegundos={estado.reenviarEmSegundos}
          tentativaId={estado.tentativaId}
          mensagemReenvio={textos.entrar.mensagemReenvioDesafio}
          mostrarLembrarDispositivo
          textoLembrarDispositivo={textos.entrar.lembrarDispositivo}
          acaoVoltar={
            <Link to={entrarEVoltar(loaderData?.volta)} className={`${classeDoLink} inline-flex items-center`}>
              {textos.entrar.voltarAoLogin}
            </Link>
          }
        />
      ) : (
        <div className="flex flex-col gap-4">
          <PassoCodigoOtp
            titulo={textos.entrar.tituloDoCodigo}
            descricao={
              <>
                {textos.entrar.corpoDoCodigo} <strong className="break-all text-tinta">{estado.email}</strong>.
              </>
            }
            email={estado.email}
            rotuloDoCodigo={textos.entrar.rotuloDoCodigo}
            textoConfirmar={textos.entrar.confirmar}
            textoConferindo={textos.entrar.conferindo}
            textoReenviar={textos.entrar.reenviar}
            intencaoConfirmar="confirmar"
            intencaoReenviar="pedir"
            enviando={enviando}
            erro={erro}
            reenviado={estado.reenviado}
            reenviarEmSegundos={estado.reenviarEmSegundos}
            acaoVoltar={
              <a href="" className={`${classeDoLink} inline-flex items-center`}>
                {textos.entrar.trocarEmail}
              </a>
            }
          />
          <div className="pt-2">
            <Link to={entrarEVoltar(loaderData?.volta)} className={`${classeDoLink} text-sm`}>
              {textos.entrar.voltarAoLogin}
            </Link>
          </div>
        </div>
      )}

      <footer className="text-sm text-tinta-suave">
        {textos.entrar.termosComeco}{" "}
        <a href={TERMOS} target="_blank" rel="noopener noreferrer" className={classeDoLink}>
          {textos.entrar.linkDosTermos}
        </a>{" "}
        e a{" "}
        <a href={PRIVACIDADE} target="_blank" rel="noopener noreferrer" className={classeDoLink}>
          {textos.entrar.linkDaPrivacidade}
        </a>{" "}
        {textos.entrar.termosFim}
      </footer>
    </main>
  );
}
