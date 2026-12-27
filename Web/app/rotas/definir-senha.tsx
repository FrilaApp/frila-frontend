import { data, Form, redirect, useNavigation } from "react-router";

import { EnvioEmDuvida, semDuvida } from "../componentes/envio-em-duvida";
import { ehErroDoCampo, ErroGeral } from "../componentes/erro-de-formulario";
import { CampoDeSenha } from "../componentes/campo-de-senha";
import { lerMinhaConta } from "../servidor/conta";
import { apiDoUsuario, authDesteAmbiente, emailsDeDemonstracao } from "../servidor/deste-ambiente";
import { exigirSessao } from "../servidor/guarda";
import { sessaoDepoisDaSenha } from "../servidor/senha-gravada";
import {
  cookieDoDispositivo,
  cookiesDaSessao,
  cookiesDeSaida,
  ehPedidoSeguro,
  lerClaimsDoToken,
  lerCookieDoDispositivo,
  lerCookiesDaSessao,
  sessaoAtualDe,
} from "../servidor/sessao";
import { duvidaNaConta } from "../textos/envio-em-duvida-pessoa";
import { textos } from "../textos/pt-BR";
import type { Route } from "./+types/definir-senha";

type Erro = keyof typeof textos.definirSenha.erros;
type Origem = "cadastro" | "recuperacao" | "pendente" | "alteracao";
type Estado = { erro?: Erro; origem?: Origem; duvida?: true };

/** A senha nova pode ter sido gravada sem a resposta chegar: a antiga já não valeria. */
export const handle = { duvidaSemResposta: true };

function lerOrigem(url: URL): Origem {
  const valor = url.searchParams.get("origem");
  if (valor === "cadastro" || valor === "recuperacao" || valor === "pendente") return valor;
  return "alteracao";
}

function textoPorOrigem(origem: Origem) {
  if (origem === "recuperacao") {
    return { titulo: textos.definirSenha.tituloRecuperacao, corpo: textos.definirSenha.corpoRecuperacao };
  }
  if (origem === "alteracao") {
    return { titulo: textos.definirSenha.tituloAlteracao, corpo: textos.definirSenha.corpoAlteracao };
  }
  return { titulo: textos.definirSenha.titulo, corpo: textos.definirSenha.corpo };
}

export function meta() {
  return [{ title: textos.definirSenha.tituloDaAba }, { name: "robots", content: "noindex" }];
}

export function loader({ request, context }: Route.LoaderArgs) {
  const sessao = exigirSessao(context);
  if (sessao.email && emailsDeDemonstracao().has(sessao.email.toLowerCase())) {
    throw redirect("/");
  }
  return { origem: lerOrigem(new URL(request.url)) };
}

export async function action({ request, context }: Route.ActionArgs): Promise<Estado | ReturnType<typeof data<Estado>>> {
  const sessao = exigirSessao(context);
  const formulario = await request.formData();
  const origemCampo = String(formulario.get("origem") ?? "");
  const origem: Origem =
    origemCampo === "cadastro" || origemCampo === "recuperacao" || origemCampo === "pendente" || origemCampo === "alteracao"
      ? origemCampo
      : lerOrigem(new URL(request.url));

  if (sessao.email && emailsDeDemonstracao().has(sessao.email.toLowerCase())) {
    return { erro: "conta_demo", origem };
  }

  const senha = String(formulario.get("senha") ?? "");
  const confirmacao = String(formulario.get("confirmacao") ?? "");

  if (senha.length < 8) {
    return { erro: "senha_curta", origem };
  }
  if (senha !== confirmacao) {
    return { erro: "senhas_diferentes", origem };
  }

  const auth = authDesteAmbiente();
  if (!auth) {
    return { erro: "indisponivel", origem };
  }

  const seguro = ehPedidoSeguro(request);
  const { renovacao } = lerCookiesDaSessao(request);
  const deviceTokenAtual = lerCookieDoDispositivo(request);
  const claims = lerClaimsDoToken(sessao.acesso);
  // Segurança: em troca real de senha (claim precisa_definir_senha === false ou origem === alteracao), nunca preservar device_token.
  const ehFluxoPendente = claims.temClaimSenhaPendente
    ? claims.precisaDefinirSenha
    : origem === "cadastro" || origem === "recuperacao" || origem === "pendente";
  const manterDispositivoAtual = ehFluxoPendente && Boolean(deviceTokenAtual);

  const resultado = await auth.definirSenha({
    acesso: sessao.acesso,
    novaSenha: senha,
    manterDispositivoAtual,
    deviceTokenAtual,
    refreshToken: renovacao,
    visitante: sessao.visitante,
  });
  // Na primeira definição, "igual à atual" quer dizer que esta senha já foi gravada: o envio anterior deu certo e a
  // resposta se perdeu, ou a pessoa tocou de novo. Não é erro dela.
  const jaGravada = !resultado.ok && resultado.motivo === "senha_igual" && (origem === "cadastro" || origem === "pendente" || claims.precisaDefinirSenha);
  let sessaoNova = resultado.ok ? resultado.sessao : null;
  if (jaGravada || (resultado.ok && !resultado.sessao)) {
    const depois = await sessaoDepoisDaSenha(auth, sessao.acesso, renovacao);
    // Tocar em Salvar de novo resolve: a senha igual, com a definição pendente, é tratada como já gravada.
    if (depois.estado === "indisponivel") return { erro: "gravada_sem_resposta", origem };
    if (depois.estado === "sem_sessao") {
      const cabecalhos = new Headers();
      for (const linha of cookiesDeSaida(seguro)) cabecalhos.append("Set-Cookie", linha);
      throw redirect("/entrar", { headers: cabecalhos });
    }
    if (depois.estado === "pendente" && jaGravada) {
      const cabecalhos = new Headers();
      for (const linha of cookiesDaSessao(depois.sessao, seguro)) cabecalhos.append("Set-Cookie", linha);
      // O servidor ainda pede a senha: "deu certo" seria falso, e só uma senha diferente tira a pessoa daqui.
      return data({ erro: "igual_e_pendente", origem }, { headers: cabecalhos });
    }
    sessaoNova = depois.sessao;
  }
  if (!resultado.ok && !jaGravada) {
    if (resultado.motivo === "sessao_invalida") {
      // Apaga cookies locais ao invalidar sessão para impedir loop de redirecionamento com /entrar.
      const cabecalhos = new Headers();
      for (const linha of cookiesDeSaida(seguro)) cabecalhos.append("Set-Cookie", linha);
      throw redirect("/entrar", { headers: cabecalhos });
    }
    return { erro: resultado.motivo, origem, ...(resultado.incerto ? { duvida: true as const } : {}) };
  }

  const sessaoAtualizada = sessaoNova
    ? sessaoAtualDe(sessaoNova.access_token, sessao.visitante)
    : sessao;
  const conta = await lerMinhaConta(apiDoUsuario(sessaoAtualizada));
  const destino = conta.estado === "sem_conta" ? "/cadastro" : "/";

  const cabecalhos = new Headers();
  if (sessaoNova) {
    for (const linha of cookiesDaSessao(sessaoNova, seguro)) cabecalhos.append("Set-Cookie", linha);
  }
  // Senha que já estava gravada não esquece o aparelho: quem decidiu isso foi o envio que a gravou.
  if (!jaGravada && !manterDispositivoAtual && deviceTokenAtual) {
    cabecalhos.append("Set-Cookie", cookieDoDispositivo(null, seguro));
  }
  const init = [...cabecalhos.entries()].length > 0 ? { headers: cabecalhos } : undefined;
  throw redirect(destino, init);
}

const classeDoCampo = "min-h-12 w-full rounded-controle border border-borda bg-superficie px-4 text-lg";
const classeDoBotao = "min-h-12 w-full rounded-controle bg-acao px-4 text-xl font-bold text-sobre-acao disabled:opacity-60";

// TELA PROVISÓRIA: substituir pelo high-fi do Fabrício
export default function DefinirSenha({ loaderData, actionData }: Route.ComponentProps) {
  const navegacao = useNavigation();
  const enviando = navegacao.state !== "idle";
  const origem: Origem = actionData?.origem ?? loaderData?.origem ?? "alteracao";
  const textosDaTela = textoPorOrigem(origem);
  const codigoDoErro = semDuvida(actionData)?.erro;
  const erro = codigoDoErro ? textos.definirSenha.erros[codigoDoErro] : null;

  return (
    <main className="mx-auto flex min-h-dvh max-w-md flex-col justify-center gap-6 p-6">
      <p className="font-titulo text-xl font-bold">{textos.marca}</p>
      {/* Fora do formulário: a caixa tem o seu, para sair. */}
      <EnvioEmDuvida resposta={actionData} frase={duvidaNaConta.senha} para="sair" />

      <Form
        method="post"
        className="flex flex-col gap-4"
        noValidate
        // Um envio por vez, também pela tecla Enter ou pelo gerenciador de senhas.
        onSubmit={(evento) => {
          if (enviando) evento.preventDefault();
        }}
      >
        <input type="hidden" name="origem" value={origem} />
        <h1 className="font-titulo text-3xl font-bold">{textosDaTela.titulo}</h1>
        <p className="text-tinta-suave">{textosDaTela.corpo}</p>

        <label className="flex flex-col gap-2 font-semibold" htmlFor="senha">
          {textos.definirSenha.rotuloDaSenha}
          <CampoDeSenha
            id="senha"
            name="senha"
            autoComplete="new-password"
            required
            minLength={8}
            ariaInvalid={ehErroDoCampo(codigoDoErro)}
            ariaDescribedBy={erro ? "erro" : "ajuda-senha"}
            className={classeDoCampo}
            ocultarAoEnviar={enviando}
            rotuloMostrar={textos.definirSenha.mostrarSenha}
            rotuloOcultar={textos.definirSenha.ocultarSenha}
          />
          <span id="ajuda-senha" className="text-sm font-normal text-tinta-suave">
            {textos.definirSenha.ajudaDaSenha}
          </span>
        </label>

        <label className="flex flex-col gap-2 font-semibold" htmlFor="confirmacao">
          {textos.definirSenha.rotuloDaConfirmacao}
          <CampoDeSenha
            id="confirmacao"
            name="confirmacao"
            autoComplete="new-password"
            required
            minLength={8}
            ariaInvalid={ehErroDoCampo(codigoDoErro)}
            ariaDescribedBy={erro ? "erro" : undefined}
            className={classeDoCampo}
            ocultarAoEnviar={enviando}
            rotuloMostrar={textos.definirSenha.mostrarSenha}
            rotuloOcultar={textos.definirSenha.ocultarSenha}
          />
        </label>

        {erro ? (
          <ErroGeral id="erro">
            {erro}
          </ErroGeral>
        ) : null}

        <button type="submit" disabled={enviando} className={classeDoBotao}>
          {enviando ? textos.definirSenha.salvando : textos.definirSenha.salvar}
        </button>
      </Form>
    </main>
  );
}
