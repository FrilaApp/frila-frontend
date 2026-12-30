import { useEffect, useRef, useState } from "react";
import { data, Form, Link, redirect, useNavigation } from "react-router";

import { falhaAoLer } from "../../textos/falha-ao-ler";
import { FraseDeFalha } from "../../componentes/frase-de-falha";
import { TentarDeNovo } from "../../componentes/tentar-de-novo";
import { ErroDoCampo, ErroGeral } from "../../componentes/erro-de-formulario";
import { focarNoMeioDaTela } from "../../componentes/foco-no-erro";
import { semRepetir } from "../../servidor/sessao";
import { apiDoUsuario } from "../../servidor/deste-ambiente";
import { registrarEvento } from "../../servidor/eventos";
import { exigirSessao } from "../../servidor/guarda";
import { formatarPeriodo, formatarValor } from "../../servidor/profissional/formato";
import { avaliarACasa } from "../../servidor/profissional/avaliacao";
import { distanciaDoFormulario, marcarChegada, marcarSaida, validarCodigo } from "../../servidor/profissional/presenca";
import { avisarACaminho, cancelamentoDoTurno, desistirDoTurno, listarMeusTurnos } from "../../servidor/profissional/turnos";
import { linkDoMapa } from "../../servidor/mapa";
import { enderecoNaoAparece, enderecoNaTela, semMarcaDeTexto } from "../../servidor/removido";
import { acompanharEnvio } from "../../servidor/sem-resposta";
import { EnvioEmDuvida, semDuvida } from "../../componentes/envio-em-duvida";
import { duvidaNaConta } from "../../textos/envio-em-duvida-pessoa";
import { profissionalTurno } from "../../textos/profissional-turno";
import { textos } from "../../textos/pt-BR";
import { FormularioDaAvaliacao } from "../avaliacao-do-turno";
import { digitoSobrando, normalizarCodigoOtp } from "../../componentes/codigo-otp";
import type { Route } from "./+types/turno";
import { FormularioDePresenca } from "./localizacao";

const t = profissionalTurno;
const tt = textos.profissional.turnos;
const tv = textos.profissional.vagas;

/**
 * A resposta desta tela é só uma mensagem: se a rede cai no envio seguinte, a antiga não volta (ver sem-internet.tsx). O
 * envio sem resposta, o primeiro também, mostra a caixa de onde conferir, e não só a faixa.
 */
export const handle = { respostaSoMensagem: true, duvidaSemResposta: true };

export function meta() {
  return [{ title: t.tituloDaAba }, { name: "robots", content: "noindex" }];
}

/** O turno sai da lista do servidor (não há leitura de um turno só); o que não é da pessoa responde 404. */
export async function loader({ context, params, request }: Route.LoaderArgs) {
  const sessao = exigirSessao(context);
  const leitura = await listarMeusTurnos(apiDoUsuario(sessao));
  if (leitura.estado !== "ok") return { estado: leitura.estado, turno: null, ...semRepetir(sessao) };
  const turno = leitura.turnos.find((item) => item.id === params.turnoId);
  if (!turno) return data({ estado: "nao_encontrado" as const, turno: null }, { status: 404 });
  const confirmado = turno.estado === "confirmada";
  const comecou = Date.now() >= Date.parse(turno.vaga.inicio_em);
  const faltaSair = turno.checkin_em !== null && turno.checkout_em === null && turno.estado !== "cancelada";
  const semEndereco = enderecoNaoAparece(turno.vaga.local);
  // Só o endereço que a tela mostra: a marca que o servidor põe no lugar dele não vai a mapa nenhum.
  const endereco = semMarcaDeTexto(turno.vaga.local);
  return {
    estado: "ok" as const,
    turno: {
      id: turno.id,
      posicaoId: turno.posicao_id,
      funcao: turno.vaga.funcao,
      casa: turno.contraparte.nome,
      casaId: turno.contraparte.id,
      periodo: formatarPeriodo(turno.vaga.inicio_em, turno.vaga.fim_em),
      fim: turno.vaga.fim_em,
      local: `${enderecoNaTela(turno.vaga.local)} · ${turno.vaga.regiao_administrativa}`,
      mapa: confirmado && endereco ? linkDoMapa(endereco, request.headers.get("user-agent") ?? "") : null,
      valor: formatarValor(turno.valor_acordado_centavos),
      estado: turno.estado ?? null,
      cancelamento: cancelamentoDoTurno(turno),
      aCaminho: turno.a_caminho_em !== null,
      presenca: turno.checkin_em !== null,
      // Os botões seguem o estado do turno; a janela e a regra da falta são do servidor.
      podeAvisar: confirmado && turno.a_caminho_em === null && turno.checkin_em === null,
      podeDesistir: confirmado && turno.checkin_em === null,
      // Presença: chegada → código da casa → saída. O ponto da casa só vem enquanto o turno está confirmado.
      // Endereço que não aparece: a pessoa registra a chegada e a saída, e a casa pode confirmar a presença.
      semEndereco,
      ponto: semEndereco ? null : (turno.vaga.ponto ?? null),
      podeChegar: confirmado && turno.checkin_em === null,
      precisaDoCodigo: confirmado && turno.checkin_em !== null && turno.verificacao === "pendente",
      // Até o fim previsto, como no app do iPhone: depois dele o servidor recusa o toque.
      podeChegarDeNovo: confirmado && turno.checkin_em !== null && turno.checkout_em === null && turno.verificacao === "pendente" && Date.now() <= Date.parse(turno.vaga.fim_em),
      verificado: turno.verificacao === "verificado",
      // A saída só vale do início em diante: antes dele, um toque encerrava o turno sem a pessoa ter trabalhado.
      podeEncerrar: faltaSair && comecou,
      encerraDepois: faltaSair && !comecou,
      saiu: turno.checkout_em !== null,
      podeAvaliar: turno.pode_avaliar,
      // Ausente não é o mesmo que nulo (contrato): só mostra a resposta quando ela veio.
      respostaDada: turno.avaliacao ? turno.avaliacao.resposta : null,
    },
  };
}

/** Antes de enviar a chegada de novo, o turno é lido outra vez: a tela pode estar atrasada. */
async function semEnderecoComChegada(api: ReturnType<typeof apiDoUsuario>, turnoId: string) {
  const leitura = await listarMeusTurnos(api);
  const turno = leitura.estado === "ok" ? leitura.turnos.find((item) => item.id === turnoId) : undefined;
  return turno !== undefined && enderecoNaoAparece(turno.vaga.local) && turno.checkin_em !== null;
}

/** O que impede o envio, com o turno lido agora. `null` só com o turno encontrado e sem chegada. */
async function chegadaGravada(api: ReturnType<typeof apiDoUsuario>, turnoId: string) {
  const leitura = await listarMeusTurnos(api);
  // Fora do "tente de novo", a tela relida diz o estado da conta.
  if (leitura.estado !== "ok") return leitura.estado === "indisponivel" ? ("indisponivel" as const) : ("sem_permissao" as const);
  const turno = leitura.turnos.find((item) => item.id === turnoId);
  if (!turno) return "nao_encontrado" as const;
  if (!turno.checkin_em) return null;
  return turno.verificacao === "verificado" ? ("ja_confirmada" as const) : ("ja_registrada" as const);
}

export async function action({ context, request }: Route.ActionArgs) {
  const sessao = exigirSessao(context);
  const envio = acompanharEnvio(apiDoUsuario(sessao));
  const api = envio.api;
  const formulario = await request.formData();
  const intencao = formulario.get("intencao");
  if (intencao === "avaliar") {
    const resposta = formulario.get("resposta");
    const resultado =
      resposta === "sim" || resposta === "nao"
        ? await avaliarACasa(api, String(formulario.get("turno_id") ?? ""), resposta === "sim")
        : ({ ok: false, motivo: "indisponivel" } as const);
    const avaliacao = resultado.ok ? ("registrada" as const) : resultado.motivo;
    if (avaliacao === "sem_sessao") throw redirect("/entrar");
    if (resultado.ok) registrarEvento(sessao, "avaliacao_enviada", { turno_id: String(formulario.get("turno_id") ?? "") });
    return envio.comDuvida({ avaliacao });
  }
  if (intencao === "chegar" || intencao === "validar" || intencao === "encerrar") {
    const turnoId = String(formulario.get("turno_id") ?? "");
    const distancia = distanciaDoFormulario(formulario.get("distancia_m"));
    // O toque de novo sem posição não sai: o servidor trocaria a distância da chegada boa por nenhuma, e a casa
    // voltaria a não conseguir gerar o código.
    const deNovo = intencao === "chegar" && formulario.get("de_novo") === "sim" ? { deNovo: true as const } : {};
    // A chegada de novo passa por uma conferência antes de sair: a tela pode estar atrasada.
    const daRecusa = formulario.get("depois_da_recusa") === "sim" && distancia === null;
    if ("deNovo" in deNovo && distancia === null && !(daRecusa && (await semEnderecoComChegada(apiDoUsuario(sessao), turnoId)))) return { presenca: "sem_localizacao" as const, ...deNovo };
    // Sem JavaScript, ou com o toque antes de a página carregar, ninguém leu a posição nem perguntou: pergunta aqui.
    // `presenca` é para a tela da versão anterior, aberta durante a publicação: ela não conhece `semPosicao`, e ficaria muda.
    if ((intencao === "chegar" || intencao === "encerrar") && distancia === null && formulario.get("sem_localizacao") !== "sim") return { semPosicao: intencao, presenca: "indisponivel" as const };
    // A tela pode estar atrasada: com chegada já no turno, nada é enviado, e a pessoa vê o que está gravado.
    const gravada = intencao === "chegar" && !("deNovo" in deNovo) && distancia === null ? await chegadaGravada(apiDoUsuario(sessao), turnoId) : null;
    if (gravada) return { presenca: gravada };
    if (intencao === "chegar") registrarEvento(sessao, "checkin_tentado", { turno_id: turnoId });
    const resultado =
      intencao === "chegar"
        ? await marcarChegada(api, turnoId, distancia)
        : intencao === "validar"
          ? await validarCodigo(api, turnoId, normalizarCodigoOtp(String(formulario.get("codigo") ?? "")), distancia)
          : await marcarSaida(api, turnoId, distancia);
    if (!resultado.ok && resultado.motivo === "sem_sessao") throw redirect("/entrar");
    // Como no app: a presença conta como concluída quando fica verificada; a saída, quando o servidor a grava.
    if (resultado.ok && intencao === "encerrar") registrarEvento(sessao, "checkout_concluido", { turno_id: turnoId });
    else if (resultado.ok && resultado.verificado) registrarEvento(sessao, "checkin_concluido", { turno_id: turnoId });
    const presenca = resultado.ok
      ? intencao === "encerrar"
        ? ("saida" as const)
        : resultado.verificado
          ? ("verificada" as const)
          : resultado.semCodigo
            ? ("chegada_sem_codigo" as const)
            : ("chegada" as const)
      : resultado.motivo === "sem_sessao"
        ? ("indisponivel" as const)
        : resultado.motivo;
    return envio.comDuvida({ presenca, ...deNovo });
  }
  if (intencao === "desistir") {
    const motivo = String(formulario.get("motivo") ?? "");
    const desistencia = await desistirDoTurno(api, String(formulario.get("posicao_id") ?? ""), motivo);
    const resultado = desistencia.ok ? (desistencia.falta ? ("desistiu_com_falta" as const) : ("desistiu" as const)) : desistencia.motivo;
    if (resultado === "sem_sessao") throw redirect("/entrar");
    return envio.comDuvida(resultado === "motivo_curto" || resultado === "motivo_recusado" ? { resultado, motivo } : { resultado });
  }
  const aviso = await avisarACaminho(api, String(formulario.get("turno_id") ?? ""));
  const resultado = aviso.ok ? ("a_caminho" as const) : aviso.motivo;
  if (resultado === "sem_sessao") throw redirect("/entrar");
  return envio.comDuvida({ resultado });
}

/** Os limites do contrato (`fazer_checkin`), como nos apps: até 200 m a chegada vale pela distância; o código pede 50 m. */
const CHEGADA = { avisos: t.chegadaNaoEnviada, longe: { limiteM: 200, aviso: t.chegadaNaoEnviada.longe }, semLocalizacao: t.registrarSemLocalizacao };
// De longe ou sem posição, o toque de novo trocaria a distância da chegada boa por uma que não libera o código da casa.
const NOVA_CHEGADA = { avisos: t.novaChegadaNaoEnviada, longe: { limiteM: 50, aviso: t.novaChegadaNaoEnviada.longe } };
// A saída vale de qualquer distância, como nos apps: só a falta de posição pergunta antes.
const SAIDA = { avisos: t.saidaNaoEnviada, semLocalizacao: t.registrarSaidaSemLocalizacao };
// Com o endereço que não aparece, a pessoa registra a chegada e a saída sem passo a mais.
const SEGUE_DIRETO = <input type="hidden" name="sem_localizacao" value="sim" />;

const classeDoLink = "inline-flex min-h-11 items-center font-semibold underline underline-offset-4";
const classeDoBotao = "min-h-12 w-full rounded-controle bg-acao px-6 text-xl font-bold text-sobre-acao disabled:opacity-60";
const classeDoBotaoSecundario = "min-h-12 w-full rounded-controle border border-borda bg-superficie px-6 text-lg font-bold disabled:opacity-60";
const AVISO_DO_ESTADO = {
  perfil_incompativel: tv.perfilIncompativel,
  conta_suspensa: tv.contaSuspensa,
  indisponivel: falhaAoLer.turno,
} as const;

/** O próprio lugar do toque mostra o resultado: o campo do código, "Presença confirmada", "Saída registrada", "Sua resposta". */
const JA_APARECE_ONDE_TOCOU = new Set<string>(["chegada", "verificada", "saida", "registrada"]);

/** As respostas que não são recusa (presença, avaliação e envios do turno): o resto aparece como erro. */
const DEU_CERTO = new Set<string>(["chegada", "ja_registrada", "chegada_sem_codigo", "verificada", "ja_confirmada", "saida", "registrada", "a_caminho", "desistiu", "desistiu_com_falta"]);

/** Por quanto tempo a chegada libera o código da casa (contrato, `fazer_checkin`: 900 segundos). */
const CHEGADA_LIBERA_O_CODIGO_MS = 900_000;

// TELA PROVISÓRIA: substituir pelo high-fi do Fabrício
export default function DetalheDoTurno({ loaderData, actionData }: Route.ComponentProps) {
  const { estado, turno } = loaderData;
  const enviando = useNavigation().state !== "idle";
  const semPosicao = actionData && "semPosicao" in actionData ? actionData.semPosicao : undefined;
  // Sem a resposta do servidor, nada do que o envio faria é afirmado nem negado.
  const certa = semDuvida(actionData);
  const presenca = certa && "presenca" in certa && !semPosicao ? certa.presenca : undefined;
  // Com a tela parada além do prazo, a casa já não consegue gerar o código, e quem espera na porta precisa do botão.
  const [respostaVencida, setRespostaVencida] = useState<typeof actionData>();
  const fim = turno?.fim;
  const semEndereco = turno?.semEndereco === true;
  useEffect(() => {
    // Com o endereço que não aparece, a tela parada não oferece a chegada de novo.
    if (presenca !== "chegada" || semEndereco) return;
    const espera = setTimeout(() => {
      // Depois do fim o servidor não aceita chegada: o botão só daria erro.
      if (!fim || Date.now() <= Date.parse(fim)) setRespostaVencida(actionData);
    }, CHEGADA_LIBERA_O_CODIGO_MS);
    return () => clearTimeout(espera);
  }, [actionData, presenca, fim, semEndereco]);
  const chegadaVencida = presenca === "chegada" && respostaVencida === actionData;
  // Ou o servidor acabou de dizer que a casa já pode gerar o código, ou o código está bloqueado por tentativas, e aí só
  // esperar ou a casa confirmar.
  const chegarDeNovoNaoResolve = (presenca === "chegada" && !chegadaVencida) || presenca === "codigo_bloqueado";
  // Com o endereço que não aparece, o botão vem depois de o código ser recusado; fora isso, quem confirma é a casa.
  const ofereceNovaChegada = Boolean(turno?.podeChegarDeNovo) && (semEndereco ? presenca === "checkin_pendente" : !chegarDeNovoNaoResolve);
  const levaANovaChegada = semEndereco && ofereceNovaChegada;
  // O erro do código fica junto do campo, que no celular está quase uma tela abaixo do topo.
  // Sem posição ou longe, a recusa também é dele, mas o código digitado pode estar certo.
  const codigoErrado = presenca === "codigo_invalido" || presenca === "codigo_bloqueado";
  const deNovo = Boolean(actionData && "deNovo" in actionData);
  const semDistancia = (presenca === "sem_localizacao" || presenca === "fora_do_raio") && !deNovo;
  // Com o endereço que não aparece, as frases mandam pedir à casa que confirme a presença.
  const fraseDaPresenca = (qual: keyof typeof t.presenca) => {
    if (!semEndereco) return t.presenca[qual];
    if (qual === "checkin_pendente" && turno?.precisaDoCodigo) return turno.podeChegarDeNovo ? t.semEndereco.prazoDaChegada : t.semEndereco.peloCodigo;
    if (qual === "sem_localizacao" || qual === "fora_do_raio") return t.semEndereco.peloCodigo;
    return qual === "chegada_sem_codigo" ? t.semEndereco.chegada : t.presenca[qual];
  };
  const erroDoCodigo = turno?.precisaDoCodigo && (codigoErrado || semDistancia || (semEndereco && presenca === "checkin_pendente")) ? fraseDaPresenca(presenca) : null;
  // Duas recusas iguais seguidas: com o mesmo elemento na tela, o leitor de tela fica mudo na segunda.
  const [recusas, setRecusas] = useState({ ultima: actionData, vez: 0 });
  if (recusas.ultima !== actionData) setRecusas({ ultima: actionData, vez: recusas.vez + 1 });
  const avaliacao = certa && "avaliacao" in certa ? certa.avaliacao : undefined;
  const resultado = certa && "resultado" in certa ? certa.resultado : undefined;
  const erroDoMotivo = resultado === "motivo_recusado";
  const mostrarMotivoNoCampo = erroDoMotivo && Boolean(turno?.podeDesistir);
  const motivoDigitado = actionData && "motivo" in actionData ? actionData.motivo : "";
  const avisoDoTopo =
    erroDoCodigo || chegadaVencida || mostrarMotivoNoCampo ? null : presenca ? fraseDaPresenca(presenca) : avaliacao ? t.avaliacao[avaliacao] : resultado ? t.resultado[resultado] : null;
  // Os formulários ficam abaixo do aviso, e a página mantém a rolagem: sem isto, no celular o toque parecia não responder.
  const aviso = useRef<HTMLParagraphElement & HTMLDivElement>(null);
  const campoMotivo = useRef<HTMLTextAreaElement>(null);
  const botaoDeNovo = useRef<HTMLButtonElement>(null);
  // Na nova chegada, o botão tocado some, e o campo do código fica acima dele.
  const jaAparece = !deNovo && JA_APARECE_ONDE_TOCOU.has(presenca ?? avaliacao ?? "");
  useEffect(() => {
    const alvo = mostrarMotivoNoCampo ? campoMotivo.current : !jaAparece ? aviso.current : null;
    if (actionData && alvo) focarNoMeioDaTela(alvo);
  }, [actionData, mostrarMotivoNoCampo, jaAparece]);
  // A resposta chega com a tela ainda relendo e o botão desligado: o foco espera ele ligar, uma vez por resposta.
  const focouNaNovaChegada = useRef<unknown>(null);
  useEffect(() => {
    if (!levaANovaChegada || enviando || focouNaNovaChegada.current === actionData || !botaoDeNovo.current) return;
    focouNaNovaChegada.current = actionData;
    focarNoMeioDaTela(botaoDeNovo.current);
  }, [actionData, levaANovaChegada, enviando]);
  return (
    <main className="mx-auto flex min-h-dvh max-w-xl flex-col gap-5 p-6">
      <p className="font-titulo text-xl font-bold">{textos.marca}</p>
      {estado === "nao_encontrado" ? (
        <>
          <h1 className="font-titulo text-3xl font-bold">{t.naoEncontradoTitulo}</h1>
          <p>{t.naoEncontradoCorpo}</p>
        </>
      ) : estado !== "ok" || !turno ? (
        <>
          <p role="alert"><FraseDeFalha frase={AVISO_DO_ESTADO[estado]} /></p>
          {estado === "indisponivel" ? <TentarDeNovo /> : null}
        </>
      ) : (
        <>
          <h1 className="font-titulo text-3xl font-bold first-letter:uppercase">{turno.funcao}</h1>
          <EnvioEmDuvida resposta={actionData} frase={duvidaNaConta.turno} para="tela" />
          {avisoDoTopo && DEU_CERTO.has(presenca ?? avaliacao ?? resultado ?? "") ? (
            <p key={recusas.vez} ref={aviso} tabIndex={-1} role="status" className="font-semibold">
              {avisoDoTopo}
            </p>
          ) : avisoDoTopo ? (
            <ErroGeral key={recusas.vez} ref={aviso} tabIndex={-1}>
              {avisoDoTopo}
            </ErroGeral>
          ) : null}
          {resultado === "presenca_confirmada" ? (
            <>
              <p>{textos.suporte.depoisDaRecusa}</p>
              <Link to={`/suporte/${turno.id}`} className={classeDoLink}>
                {textos.suporte.link}
              </Link>
            </>
          ) : null}
          <dl className="rounded-cartao border border-borda bg-superficie p-4">
            <dt className="font-semibold">{t.quando}</dt>
            <dd className="mb-2">{turno.periodo}</dd>
            <dt className="font-semibold">{t.casa}</dt>
            <dd className="mb-2">{turno.casa}</dd>
            <dt className="font-semibold">{t.onde}</dt>
            <dd className="mb-2">{turno.local}</dd>
            <dt className="font-semibold">{t.valor}</dt>
            <dd className="mb-2">{turno.valor}</dd>
            {turno.estado ? (
              <>
                <dt className="font-semibold">{t.situacao}</dt>
                <dd>
                  {turno.cancelamento ? `${tt.cancelamento[turno.cancelamento.causa]}. ${turno.cancelamento.falta ? tt.contouFalta : tt.naoContouFalta}` : tt.estado[turno.estado]}
                  {turno.presenca ? ` · ${tt.presencaRegistrada}` : turno.aCaminho ? ` · ${tt.aCaminhoDesde}` : ""}
                </dd>
              </>
            ) : null}
          </dl>
          {turno.podeChegar || turno.precisaDoCodigo || turno.podeEncerrar || turno.encerraDepois ? (
            <section className="flex flex-col gap-3 rounded-cartao border border-borda p-4">
              <h2 className="font-semibold">{t.presencaTitulo}</h2>
              {!semEndereco && (turno.podeChegar || turno.precisaDoCodigo || turno.podeEncerrar) ? <p className="text-sm text-tinta-suave">{t.sobreALocalizacao}</p> : null}
              {turno.podeChegar ? (
                <FormularioDePresenca destino={turno.ponto} textoLendo={t.lendoLocalizacao} textoCancelar={t.cancelarLeitura} exigePosicao={semEndereco ? undefined : CHEGADA} voltouSemPosicao={semPosicao === "chegar"} className="flex flex-col gap-3">
                  <input type="hidden" name="intencao" value="chegar" />
                  {semEndereco ? SEGUE_DIRETO : null}
                  <input type="hidden" name="turno_id" value={turno.id} />
                  <button type="submit" disabled={enviando} className={classeDoBotao}>
                    {enviando ? t.enviando : t.cheguei}
                  </button>
                </FormularioDePresenca>
              ) : null}
              {turno.precisaDoCodigo ? (
                <FormularioDePresenca
                  destino={turno.ponto}
                  textoLendo={t.lendoLocalizacao}
                  textoCancelar={t.cancelarLeitura}
                  focoNaRecusa={erroDoCodigo && !levaANovaChegada ? { resposta: actionData, campo: "codigo" } : undefined}
                  className="flex flex-col gap-3"
                >
                  <input type="hidden" name="intencao" value="validar" />
                  <input type="hidden" name="turno_id" value={turno.id} />
                  <label className="flex flex-col gap-2 font-semibold" htmlFor="codigo">
                    {t.codigo}
                    <span id="ajuda-do-codigo" className="text-sm font-normal text-tinta-suave">
                      {t.ajudaDoCodigo}
                    </span>
                    <input
                      id="codigo"
                      name="codigo"
                      inputMode="numeric"
                      autoComplete="one-time-code"
                      // Sem maxLength: ele corta o texto colado ("123 456") antes da limpeza, e o código perdia um número.
                      pattern="\D*([0-9]\D*){6}"
                      onBeforeInput={(evento) => {
                        if (digitoSobrando(evento.currentTarget, evento.data)) evento.preventDefault();
                      }}
                      onInput={(evento) => {
                        const limpo = normalizarCodigoOtp(evento.currentTarget.value);
                        // Gravar o mesmo valor levaria o cursor para o fim no meio de um acerto.
                        if (limpo !== evento.currentTarget.value) evento.currentTarget.value = limpo;
                      }}
                      required
                      aria-invalid={erroDoCodigo && codigoErrado ? true : undefined}
                      aria-describedby={erroDoCodigo ? "erro-do-codigo ajuda-do-codigo" : "ajuda-do-codigo"}
                      className="min-h-12 w-full rounded-controle border border-borda bg-superficie px-4 text-[min(1.5rem,calc((100vw-116px)/5))] leading-[2rem] tracking-widest"
                    />
                  </label>
                  {erroDoCodigo ? (
                    <ErroDoCampo key={recusas.vez} id="erro-do-codigo">
                      {erroDoCodigo}
                    </ErroDoCampo>
                  ) : null}
                  <button type="submit" disabled={enviando} className={classeDoBotao}>
                    {enviando ? t.enviando : t.confirmarPresenca}
                  </button>
                  <p className="text-sm">{semEndereco ? t.semEndereco.semCodigo : t.semCodigo}</p>
                </FormularioDePresenca>
              ) : null}
              {/* A chegada tocada longe ou há muito tempo não libera o código da casa. O servidor aceita o toque de novo
                  e refaz a leitura da distância, sem mudar a hora da primeira chegada (como o app do iPhone). */}
              {ofereceNovaChegada ? (
                <FormularioDePresenca destino={turno.ponto} textoLendo={t.lendoLocalizacao} textoCancelar={t.cancelarLeitura} exigePosicao={semEndereco ? undefined : NOVA_CHEGADA} className="flex flex-col gap-3">
                  <input type="hidden" name="intencao" value="chegar" />
                  <input type="hidden" name="de_novo" value="sim" />
                  {semEndereco ? SEGUE_DIRETO : null}
                  {semEndereco ? <input type="hidden" name="depois_da_recusa" value="sim" /> : null}
                  <input type="hidden" name="turno_id" value={turno.id} />
                  <p id="ajuda-da-nova-chegada" role={chegadaVencida ? "status" : undefined} className={chegadaVencida ? "font-semibold" : "text-sm"}>
                    {chegadaVencida ? t.chegadaVencida : semEndereco ? t.semEndereco.ajudaDaNovaChegada : t.ajudaDaNovaChegada}
                  </p>
                  <button ref={botaoDeNovo} type="submit" disabled={enviando} aria-describedby="ajuda-da-nova-chegada" className={classeDoBotaoSecundario}>
                    {enviando ? t.enviando : t.chegarDeNovo}
                  </button>
                </FormularioDePresenca>
              ) : null}
              {turno.verificado ? <p>{t.presencaConfirmada}</p> : null}
              {turno.encerraDepois ? <p className="text-sm">{t.encerrarDepois}</p> : null}
              {/* `<details>` pede a confirmação também sem JavaScript: abrir mostra o que acontece, fechar desiste. */}
              {turno.podeEncerrar ? (
                <details open={semPosicao === "encerrar" || undefined}>
                  <summary className="flex min-h-12 cursor-pointer list-none items-center justify-center rounded-controle border border-borda bg-superficie px-6 text-lg font-bold [&::-webkit-details-marker]:hidden">
                    {t.encerrar}
                  </summary>
                  <FormularioDePresenca destino={turno.ponto} textoLendo={t.lendoLocalizacao} textoCancelar={t.cancelarLeitura} exigePosicao={semEndereco ? undefined : SAIDA} voltouSemPosicao={semPosicao === "encerrar"} className="flex flex-col gap-3 pt-3">
                    <input type="hidden" name="intencao" value="encerrar" />
                    {semEndereco ? SEGUE_DIRETO : null}
                    <input type="hidden" name="turno_id" value={turno.id} />
                    <p id="regra-do-encerrar">{t.regraDoEncerrar}</p>
                    <button type="submit" disabled={enviando} aria-describedby="regra-do-encerrar" className={classeDoBotaoSecundario}>
                      {enviando ? t.enviando : t.encerrarAgora}
                    </button>
                  </FormularioDePresenca>
                </details>
              ) : null}
            </section>
          ) : null}
          {turno.saiu ? <p>{t.saidaRegistrada}</p> : null}
          {turno.respostaDada !== null ? (
            <p>
              {t.respondeu} <strong>{turno.respostaDada ? t.sim : t.nao}</strong>
            </p>
          ) : turno.podeAvaliar ? (
            <FormularioDaAvaliacao
              turnoId={turno.id}
              enviando={enviando}
              textos={{ titulo: t.avaliacaoTitulo, pergunta: t.pergunta, sim: t.sim, nao: t.nao, enviar: t.enviarAvaliacao, dica: t.dicaDaAvaliacao, enviando: t.enviando }}
            />
          ) : null}
          {turno.podeAvisar ? (
            <Form method="post">
              <input type="hidden" name="intencao" value="a_caminho" />
              <input type="hidden" name="turno_id" value={turno.id} />
              {/* Uma ação principal por tela: com "Cheguei" à vista, este fica de borda, como no iPhone. */}
              <button type="submit" disabled={enviando} className={turno.podeChegar ? classeDoBotaoSecundario : classeDoBotao}>
                {enviando ? t.enviando : t.aCaminho}
              </button>
            </Form>
          ) : null}
          {turno.mapa ? (
            <section className="flex flex-col gap-3 rounded-cartao border border-borda p-4">
              <h2 className="font-semibold">{t.comoChegar}</h2>
              {/* Outra aba, sem dizer ao mapa de que página a pessoa veio. */}
              <a href={turno.mapa} target="_blank" rel="noopener noreferrer" className={`flex items-center justify-center text-center ${classeDoBotaoSecundario}`}>
                {t.abrirNoMapa}
              </a>
            </section>
          ) : null}
          {turno.podeDesistir ? (
            <Form id="desistir" method="post" className="flex flex-col gap-3 rounded-cartao border border-borda p-4">
              <h2 className="font-semibold">{t.desistirTitulo}</h2>
              <p id="regra-da-desistencia">{t.regraDaDesistencia}</p>
              <input type="hidden" name="intencao" value="desistir" />
              <input type="hidden" name="posicao_id" value={turno.posicaoId} />
              <label className="font-semibold" htmlFor="motivo">
                {t.motivo}
              </label>
              {/* Fora do rótulo por causa do link: dentro dele, tocar no texto levaria ao campo. */}
              <p id="quem-le-o-motivo">
                {t.quemLeOMotivo}{" "}
                <Link to={`/denunciar?alvo=${turno.casaId}&turno=${turno.id}`} className="font-semibold underline underline-offset-4">
                  {t.denunciar}
                </Link>
                .
              </p>
              <p id="sem-dado-de-saude" className="font-semibold">
                {t.semDadoDeSaude}
              </p>
              <textarea
                ref={campoMotivo}
                id="motivo"
                name="motivo"
                required
                minLength={3}
                rows={3}
                defaultValue={motivoDigitado}
                aria-invalid={mostrarMotivoNoCampo ? true : undefined}
                aria-describedby="regra-da-desistencia quem-le-o-motivo sem-dado-de-saude"
                className="w-full rounded-controle border border-borda bg-superficie p-3 text-lg"
              />
              {mostrarMotivoNoCampo ? (
                <ErroDoCampo id="erro-do-motivo">
                  {t.resultado.motivo_recusado}
                </ErroDoCampo>
              ) : null}
              <button type="submit" disabled={enviando} className={classeDoBotaoSecundario}>
                {enviando ? t.enviando : t.desistir}
              </button>
            </Form>
          ) : null}
        </>
      )}
      {turno ? (
        <Link to={`/suporte/${turno.id}`} className={classeDoLink}>
          {textos.suporte.link}
        </Link>
      ) : null}
      {turno ? (
        <Link to={`/denunciar?alvo=${turno.casaId}&turno=${turno.id}`} className={classeDoLink}>
          {textos.profissional.moderacao.link}
        </Link>
      ) : null}
      <Link to="/turnos" className={classeDoLink}>
        {t.voltar}
      </Link>
    </main>
  );
}
