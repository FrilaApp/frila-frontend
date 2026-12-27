/**
 * As telas da área restrita: entrada com código, termo e fila. Nada daqui vai para endereço, título, histórico ou
 * armazenamento do navegador, e a tela não consulta o servidor sozinha.
 */
import { type MouseEvent, useEffect, useRef, useState } from "react";
import { Form, Link, useLocation, useNavigation } from "react-router";

import { digitoSobrando, normalizarCodigoOtp } from "../componentes/codigo-otp";
import { emDuvida, useUltimoEnvio } from "../componentes/envio-em-duvida";
import { ErroDoCampo, ErroGeral } from "../componentes/erro-de-formulario";
import { CANAL_DA_SESSAO } from "../pwa/sessao-nas-abas";
import type { CasoDecidido, CasoEncerradoNaFila, CasoSeparado } from "../servidor/area/aviso-de-passado";
import type { DadosDaArea, RetornoDaArea } from "../servidor/area/rota";
import { ACOES_COM_DUVIDA, type AcaoComDuvida, ehDoResponder, enderecoDaDuvida } from "./duvida";
import type { FilaNaTela, LinhaDaFila } from "../servidor/area/fila";
import { avisoSemOCaso, TelaDoCaso } from "./caso";
import { Abas, ListaDaResposta, TelaDaResposta } from "./responder";
import { Icone } from "./icones";
import { botao, Caixa, cartao, link, Nota } from "./pecas";
import { textosDaArea as t } from "./textos";

const DUVIDAS: Record<AcaoComDuvida, { titulo: string; corpo: string }> = { assumir: t.caso.assumirDuvida, passar: t.caso.passarDuvida, ocultar: t.acoes.ocultarDuvida, reexibir: t.acoes.reexibirDuvida, separar: t.acoes.separarDuvida, encerrar: t.acoes.encerrarDuvida, informacao: t.acoes.informarDuvida, marcacao: t.acoes.marcarDuvida, resposta: t.responder.envioDuvida, registro: t.responder.registroDuvida, reativar: t.acoes.reativarDuvida, manter: t.acoes.manterDuvida };

/** O envio que grava, e a dúvida dele quando a conexão cai no navegador: ali não há chave para conferir. */
const GRAVA: Record<string, AcaoComDuvida> = { assumir: "assumir", passar: "passar", ocultar: "ocultar", reexibir: "reexibir", separar: "separar", encerrar: "encerrar", informacao: "informacao", ja_enviei_informacao: "marcacao", enviar_resposta: "resposta", ja_respondi: "registro", dar_baixa: "registro", reativar: "reativar", manter: "manter" };

const AVISAR_APOS_MS = 25 * 60_000;
const FECHAR_APOS_MS = 30 * 60_000;

type Estado = "aberta" | "avisar" | "fechada";

/** Folga para a hora que vem de outra aba: o relógio é o mesmo, e nada legítimo chega do futuro. */
const FOLGA_DO_RELOGIO_MS = 1000;

/**
 * O relógio da área: conta desde a última vez que o servidor falou com qualquer aba deste navegador, sem perguntar nada
 * a ele. Entre as abas passam só essa hora e o aviso de saída, sem dado nenhum. Depois do aviso, do toque em Sair ou de
 * fechar pelo tempo, não volta atrás: nada do que estava na tela se desenha de novo sem abrir a página outra vez.
 */
function useRelogioDaArea(dados: DadosDaArea, falou: RetornoDaArea | undefined, dentro: boolean, tocouEmSair: boolean): Estado | "saiu" | "outra_aba" {
  const [estado, mudar] = useState<Estado>("aberta");
  const [deOutraAba, marcarOutraAba] = useState(false);
  const canal = useRef<BroadcastChannel | null>(null);
  const fechou = useRef(false);
  const ouvir = useRef<(hora: number) => void>(() => {});
  const temDados = useRef(dentro);
  temDados.current = dentro;
  const fora = tocouEmSair || deOutraAba;

  useEffect(() => {
    if (typeof BroadcastChannel === "undefined") return;
    // O mesmo canal em que o app avisa que a sessão do Frila acabou.
    const aberto = new BroadcastChannel(CANAL_DA_SESSAO);
    aberto.onmessage = ({ data }: MessageEvent<unknown>) => {
      // Uma hora impossível (NaN, infinita ou do futuro) deixaria a área aberta para sempre.
      if (typeof data === "number") {
        if (Number.isFinite(data) && data <= Date.now() + FOLGA_DO_RELOGIO_MS) ouvir.current(data);
      }
      // Quem está na entrada não tem o que esconder, e segue o passo em que estava.
      else if (data === "saiu" && temDados.current) marcarOutraAba(true);
    };
    canal.current = aberto;
    return () => {
      aberto.close();
      canal.current = null;
    };
  }, []);

  useEffect(() => {
    if (tocouEmSair) canal.current?.postMessage("saiu");
  }, [tocouEmSair]);

  // A aba que mostra a tela do código também avisa: outra conta pode ter entrado neste navegador, e a hora dela não pode
  // segurar aberta a fila de quem estava antes.
  useEffect(() => {
    if (!dentro) canal.current?.postMessage("saiu");
  }, [dados, dentro]);

  useEffect(() => {
    if (fechou.current) return;
    mudar("aberta");
    if (!dentro || fora) return;
    let desde = Date.now();
    let espera: ReturnType<typeof setTimeout>;
    canal.current?.postMessage(desde);
    // Pelo relógio, e não pela soma das esperas: numa aba escondida o navegador atrasa os cronômetros.
    const conferir = () => {
      clearTimeout(espera);
      const passou = Date.now() - desde;
      if (passou >= FECHAR_APOS_MS) {
        fechou.current = true;
        return mudar("fechada");
      }
      mudar(passou >= AVISAR_APOS_MS ? "avisar" : "aberta");
      espera = setTimeout(conferir, (passou >= AVISAR_APOS_MS ? FECHAR_APOS_MS : AVISAR_APOS_MS) - passou);
    };
    // O que outra aba fez depois de esta fechar não a reabre: o que estava na tela já saiu dela.
    ouvir.current = (hora) => {
      if (fechou.current || hora <= desde) return;
      desde = hora;
      conferir();
    };
    conferir();
    document.addEventListener("visibilitychange", conferir);
    return () => {
      ouvir.current = () => {};
      clearTimeout(espera);
      document.removeEventListener("visibilitychange", conferir);
    };
  }, [dados, falou, dentro, fora]);

  return tocouEmSair ? "saiu" : deOutraAba ? "outra_aba" : estado;
}

/**
 * O toque em "Sair" vale na hora, com ou sem resposta do servidor, e não se desfaz. Também quando o envio nem sai, sem
 * internet, e quando a página volta do servidor sem JavaScript no envio.
 */
function useToqueEmSair(resposta: RetornoDaArea | undefined) {
  const [tocou, marcar] = useState(false);
  const saindo = useNavigation().formData?.get("intencao") === "sair";
  const respondeu = resposta?.saiu === true || resposta?.erro === "sair_sem_resposta";
  useEffect(() => {
    if (saindo || respondeu) marcar(true);
  }, [saindo, respondeu]);
  // Um instante depois do clique: o formulário precisa estar na página quando o navegador o envia.
  const tocar = () => void setTimeout(() => marcar(true), 0);
  return { tocou: tocou || saindo || respondeu, saindo, tocar };
}

/**
 * "Voltar" do navegador não pode trazer a página de antes da memória dele. O corpo é escondido antes de a página ser
 * guardada: ao voltar, ela reaparece vazia, sem piscar o que tinha, e se recarrega.
 */
function useSemPaginaGuardada() {
  useEffect(() => {
    const aoSair = (evento: PageTransitionEvent) => {
      if (evento.persisted) document.body.hidden = true;
    };
    const aoMostrar = (evento: PageTransitionEvent) => {
      if (evento.persisted) window.location.reload();
    };
    window.addEventListener("pagehide", aoSair);
    window.addEventListener("pageshow", aoMostrar);
    return () => {
      window.removeEventListener("pagehide", aoSair);
      window.removeEventListener("pageshow", aoMostrar);
    };
  }, []);
}

function Topo({ aoSair }: { aoSair?: () => void }) {
  return (
    <header className="flex flex-wrap items-center justify-between gap-x-4">
      <p className="font-titulo text-xl font-bold">
        {t.marca}
        <span className="ml-2 font-sans text-base font-normal text-tinta-suave">{t.nome}</span>
      </p>
      {aoSair ? (
        <Form method="post" action="/equipe" data-sem-campos>
          <button type="submit" name="intencao" value="sair" onClick={aoSair} className={link}>
            {t.sairDaArea}
          </button>
        </Form>
      ) : null}
    </header>
  );
}

function PedirCodigo({ resposta, enviando }: { resposta?: RetornoDaArea; enviando: boolean }) {
  const erro = resposta?.erro;
  return (
    <>
      {erro === "sem_resposta" || erro === "nao_saiu" || erro === "limite" ? (
        <ErroGeral titulo={t.pedir.falhouTitulo} focar={resposta}>
          <p>{erro === "sem_resposta" ? t.pedir.semResposta : erro === "limite" ? t.digitar.limite : t.pedir.naoSaiu}</p>
        </ErroGeral>
      ) : null}
      <h1 className="font-titulo text-3xl font-bold">{t.pedir.titulo}</h1>
      <p>{t.pedir.corpo}</p>
      <p className="text-tinta-suave">{t.pedir.vale}</p>
      {/* Abre a página de novo: nada do que ficou na memória desta volta a se desenhar. */}
      <Form method="post" action="/equipe" reloadDocument data-sem-campos>
        <button type="submit" name="intencao" value="pedir_codigo" disabled={enviando} className={botao}>
          {enviando ? t.enviando : t.pedir.botao}
        </button>
      </Form>
      <Link to="/" className={link}>
        {t.voltarAoInicio}
      </Link>
    </>
  );
}

/** Conta a espera do reenvio. Sem JavaScript, fica o número que veio do servidor. */
function useEspera(segundos: number, dados: DadosDaArea) {
  const [faltam, mudar] = useState(segundos);
  useEffect(() => {
    mudar(segundos);
    const desde = Date.now();
    const relogio = setInterval(() => mudar(Math.max(0, segundos - Math.floor((Date.now() - desde) / 1000))), 1000);
    return () => clearInterval(relogio);
  }, [segundos, dados]);
  return faltam;
}

function DigitarCodigo({ dados, reenviar, resposta, enviando }: { dados: DadosDaArea; reenviar: number; resposta?: RetornoDaArea; enviando: boolean }) {
  const erro = resposta?.erro;
  const frase = erro === "codigo_errado" ? t.digitar.errado : erro === "limite" ? t.digitar.limite : erro === "sem_resposta" ? t.digitar.semResposta : null;
  const faltam = useEspera(reenviar, dados);
  const tempo = `${Math.floor(faltam / 60)}:${String(faltam % 60).padStart(2, "0")}`;
  return (
    <>
      <h1 className="font-titulo text-3xl font-bold">{t.digitar.titulo}</h1>
      <p className="text-tinta-suave">{t.digitar.corpo}</p>
      <Form method="post" action="/equipe" className="flex flex-col gap-5">
        <label className="flex flex-col gap-2 font-semibold">
          {t.digitar.campo}
          <input
            name="codigo"
            inputMode="numeric"
            autoComplete="one-time-code"
            required
            aria-invalid={erro === "codigo_errado" ? true : undefined}
            aria-describedby={frase ? "erro-codigo" : undefined}
            onBeforeInput={(evento) => {
              if (digitoSobrando(evento.currentTarget, evento.data)) evento.preventDefault();
            }}
            onInput={(evento) => {
              const limpo = normalizarCodigoOtp(evento.currentTarget.value);
              if (limpo !== evento.currentTarget.value) evento.currentTarget.value = limpo;
            }}
            className="min-h-12 w-full rounded-controle border border-borda bg-superficie px-4 text-lg tracking-widest"
          />
        </label>
        {frase ? (
          <ErroGeral id="erro-codigo" focar={resposta}>
            {frase}
          </ErroGeral>
        ) : null}
        <button type="submit" name="intencao" value="confirmar_codigo" disabled={enviando} className={botao}>
          {enviando ? t.enviando : t.digitar.botao}
        </button>
      </Form>
      {faltam > 0 ? (
        <p className="text-sm text-tinta-suave">{t.digitar.reenviarEm.replace("{tempo}", tempo)}</p>
      ) : (
        <Form method="post" action="/equipe" data-sem-campos>
          <button type="submit" name="intencao" value="pedir_codigo" disabled={enviando} className={link}>
            {t.digitar.reenviar}
          </button>
        </Form>
      )}
    </>
  );
}

function Termo({ versao, resposta, enviando, aoSair }: { versao: string; resposta?: RetornoDaArea; enviando: boolean; aoSair: () => void }) {
  const erro = resposta?.erro;
  const temOTexto = versao === t.termo.versao;
  return (
    <>
      <h1 className="font-titulo text-3xl font-bold">{t.termo.titulo}</h1>
      {temOTexto ? (
        <>
          <p>{t.termo.corpo}</p>
          <p className={`${cartao} text-lg`}>{t.termo.texto}</p>
          <Form method="post" action="/equipe" className="flex flex-col gap-4" noValidate>
            <input type="hidden" name="versao" value={versao} />
            <label className={`${cartao} flex min-h-12 items-center gap-3 font-semibold`}>
              <input type="checkbox" name="li" value="sim" aria-invalid={erro === "marque" ? true : undefined} aria-describedby={erro === "marque" ? "erro-li" : undefined} className="size-5 shrink-0" />
              <span>{t.termo.caixa}</span>
            </label>
            {erro === "marque" ? <ErroDoCampo id="erro-li">{t.termo.marque}</ErroDoCampo> : null}
            {erro === "sem_resposta" ? <ErroGeral focar={resposta}>{t.termo.semResposta}</ErroGeral> : null}
            <button type="submit" name="intencao" value="aceitar_termo" disabled={enviando} className={botao}>
              {enviando ? t.enviando : t.termo.botao}
            </button>
          </Form>
        </>
      ) : (
        <ErroGeral>{t.termo.mudou}</ErroGeral>
      )}
      <Form method="post" action="/equipe" data-sem-campos>
        <button type="submit" name="intencao" value="sair" onClick={aoSair} className={link}>
          {t.termo.agoraNao}
        </button>
      </Form>
    </>
  );
}

function Linha({ linha }: { linha: LinhaDaFila }) {
  const { prazo } = linha;
  return (
    <li>
      <Link to={`/equipe/${linha.id}`} className={`${cartao} grid gap-1 min-[900px]:grid-cols-[minmax(0,1.5fr)_minmax(0,1.6fr)_minmax(0,1.3fr)_88px] min-[900px]:items-center min-[900px]:gap-x-6`}>
      <p className="text-lg font-bold">
        {linha.motivo}
        {linha.urgente ? <span className="ml-2 inline-block whitespace-nowrap rounded-controle border border-current px-2 align-middle text-sm font-semibold">{t.fila.urgente}</span> : null}
      </p>
      <p className={`flex items-start gap-2 font-semibold ${prazo.venceu ? "text-erro" : ""}`}>
        <Icone nome={prazo.venceu ? "alerta" : "relogio"} className="mt-0.5 size-5 shrink-0" />
        <span className="flex flex-wrap gap-x-2">
          <span>{prazo.venceu && prazo.resto ? `${prazo.texto}, ${prazo.resto}` : prazo.texto}</span>
          {!prazo.venceu && prazo.resto ? <span className="font-normal text-tinta-suave">{prazo.resto}</span> : null}
          {prazo.porLei ? <span className="basis-full font-normal text-tinta-suave">{prazo.porLei}</span> : null}
        </span>
      </p>
      <p>{linha.quem}</p>
      <p className="text-sm text-tinta-suave">{linha.protocolo}</p>
      {linha.foto ? (
        <div className="min-[900px]:col-span-full">
          <Nota icone="alerta">{t.fila.foto}</Nota>
        </div>
      ) : null}
      {linha.ultimaHora ? (
        <div className="min-[900px]:col-span-full">
          <Nota icone="alerta">{t.fila.ultimaHora}</Nota>
        </div>
      ) : null}
      </Link>
    </li>
  );
}

/** O caso que acabou de sair da fila por um envio confirmado, e como está o e-mail. O que pede ação fica em destaque. */
function Saiu({ titulo, hora, situacao, frases }: { titulo: string; hora: string; situacao: CasoEncerradoNaFila["situacao"]; frases: Partial<Record<string, string>> }) {
  const frase = situacao ? frases[situacao] : null;
  const calma = !situacao || situacao === "na_fila" || situacao === "enviado" || situacao === "sem_destinatario";
  return (
    <>
      <Caixa titulo={titulo.replace("{hora}", hora)}>{calma && frase ? <p>{frase}</p> : null}</Caixa>
      {calma || !frase ? null : <ErroGeral titulo={frase} />}
    </>
  );
}

type PropsDaFila = { fila: FilaNaTela | null; passado: boolean; separado?: CasoSeparado; encerrado?: CasoEncerradoNaFila; decidido?: CasoDecidido };

function Fila({ fila, passado, separado, encerrado, decidido }: PropsDaFila) {
  const navegacao = useNavigation();
  const local = useLocation();
  const carregando = navegacao.state === "loading" && navegacao.location?.pathname === local.pathname;
  return (
    <>
      <Abas atual="fila" />
      <h1 className="font-titulo text-3xl font-bold">{t.fila.titulo}</h1>
      {encerrado ? <Saiu titulo={t.acoes.casoEncerrado} hora={encerrado.hora} situacao={encerrado.situacao} frases={t.acoes.respostaDepois} /> : null}
      {decidido ? <Saiu titulo={decidido.tipo === "reativada" ? t.acoes.contaReativada : t.acoes.suspensaoMantida} hora={decidido.hora} situacao={decidido.situacao} frases={t.acoes.decisaoDepois} /> : null}
      {separado ? (
        <>
          <Caixa titulo={t.acoes.separado.replace("{hora}", separado.hora)}>
            <p>{t.acoes.separadoCorpo}</p>
          </Caixa>
          {/* Nada saiu do ar: é o que não pode passar despercebido. */}
          {separado.oculto ? null : <ErroGeral titulo={t.acoes.nadaSaiu} />}
        </>
      ) : null}
      {passado ? (
        <Caixa titulo={t.caso.passado.titulo}>
          <p>{t.caso.passado.corpo}</p>
        </Caixa>
      ) : null}
      {carregando ? (
        <p role="status" className="text-tinta-suave">
          {t.fila.carregando}
        </p>
      ) : !fila ? (
        <ErroGeral titulo={t.fila.erroTitulo}>
          <p>{t.fila.erro}</p>
          <Link to="/equipe" className={link}>
            {t.fila.tentarDeNovo}
          </Link>
        </ErroGeral>
      ) : fila.grupos.length === 0 ? (
        <>
          <p className="text-lg font-bold">{t.fila.vazia}</p>
          <p className="text-tinta-suave">
            {t.fila.atualizadoAs.replace("{hora}", fila.atualizadoAs)} {t.fila.vaziaCorpo}
          </p>
          <Link to="/equipe" className={link}>
            {t.fila.atualizar}
          </Link>
        </>
      ) : (
        <>
          <p className="text-tinta-suave">
            {t.fila.atualizadoAs.replace("{hora}", fila.atualizadoAs)}{" "}
            <Link to="/equipe" className={`${link} text-tinta`}>
              {t.fila.atualizar}
            </Link>
          </p>
          {fila.grupos.map((grupo) => (
            <section key={grupo.nome} className="flex flex-col gap-3">
              <h2 className="text-xl font-bold">
                {grupo.nome} <span className="font-normal text-tinta-suave">{grupo.linhas.length}</span>
              </h2>
              <ul className="flex flex-col gap-3">
                {grupo.linhas.map((linha) => (
                  <Linha key={linha.id} linha={linha} />
                ))}
              </ul>
            </section>
          ))}
        </>
      )}
      {fila?.roteiroProprio ? (
        <div className="border-t border-borda pt-5">
          <Nota icone="cadeado">{t.fila.roteiroProprio}</Nota>
        </div>
      ) : null}
    </>
  );
}

/** O link que recarrega não sabe trocar a entrada do histórico: o navegador acrescentaria, e o "voltar" cairia no caso. */
function trocarDePagina(evento: MouseEvent<HTMLAnchorElement>) {
  if (evento.button !== 0 || evento.metaKey || evento.ctrlKey || evento.shiftKey || evento.altKey) return;
  evento.preventDefault();
  window.location.replace(evento.currentTarget.href);
}

export default function TelaDaArea({ dados, resposta }: { dados: DadosDaArea; resposta?: RetornoDaArea }) {
  const navegacao = useNavigation();
  const { pathname } = useLocation();
  const enviando = navegacao.state === "submitting";
  const enviado = String(useUltimoEnvio()?.get("intencao") ?? "");
  // O envio caiu no navegador: não se sabe se chegou.
  const caiu = emDuvida(resposta);
  const certa = caiu ? undefined : resposta;
  const dentro = dados.tela !== "codigo";
  const sair = useToqueEmSair(resposta);
  // A última resposta que o servidor de fato deu: o envio que cai no navegador não conta como atividade.
  const falou = useRef<RetornoDaArea | undefined>(undefined);
  if (!caiu) falou.current = resposta;
  const relogio = useRelogioDaArea(dados, falou.current, dentro, sair.tocou);
  useSemPaginaGuardada();
  // A saída confirmada continua confirmada: o "voltar" do navegador perde a resposta, e a saída já tinha acontecido.
  const confirmou = useRef(false);
  if (resposta?.saiu === true) confirmou.current = true;
  const aberta = relogio === "aberta" || relogio === "avisar";
  // A dúvida da queda fica até a página abrir de novo: uma resposta que chegue depois não redesenha o caso neste endereço.
  // Os ganchos ficam todos antes das saídas antecipadas.
  const presa = useRef<{ acao: AcaoComDuvida; em: string } | null>(null);
  if (caiu && GRAVA[enviado]) presa.current = { acao: GRAVA[enviado], em: pathname };
  // A tela segue a resposta mais nova do servidor sobre o caso: a releitura; sem ela (o navegador caiu, ou o Worker ficou
  // sem resposta), o caso que veio na recusa daquele envio. Dado de antes não volta.
  const semReleitura = dados.tela === "sem_leitura" || (dados.tela === "caso" && dados.caso === null);
  const doCaso = (semReleitura ? resposta?.caso : undefined) ?? (dados.tela === "caso" ? dados.caso : undefined);
  // A releitura que cai não apaga o que o envio deixou em dúvida ou recusado.
  const doEnvio = dados.tela === "sem_leitura" && doCaso === undefined ? avisoSemOCaso({ resposta, enviado, enviando, caiu }) : null;
  // Os passos de uma ação vão numa coluna só.
  const largura = !aberta ? "max-w-xl" : dados.tela === "fila" || dados.tela === "responder" ? "max-w-[960px]" : doCaso?.situacao === "comigo" && !resposta?.acao ? "max-w-[1040px]" : "max-w-xl";

  // Fechada, nada do que estava na tela continua nela.
  if (relogio === "fechada") {
    return (
      <main className={`mx-auto flex min-h-dvh ${largura} flex-col gap-5 p-6`}>
        <Topo />
        <Caixa titulo={t.fechou.titulo} papel="alert">
          <p>{t.fechou.corpo}</p>
        </Caixa>
        <PedirCodigo enviando={enviando} />
      </main>
    );
  }
  // Saiu, ou tocou em Sair: daqui em diante a fila não se desenha, seja o que for que a página ainda tenha na memória.
  if (relogio === "saiu" || relogio === "outra_aba") {
    const confirmada = confirmou.current;
    const caixa = relogio === "outra_aba" ? t.outraAba : t.saiu;
    return (
      <main className={`mx-auto flex min-h-dvh ${largura} flex-col gap-5 p-6`}>
        <Topo aoSair={relogio === "saiu" && !confirmada && !sair.saindo ? sair.tocar : undefined} />
        {relogio === "outra_aba" || confirmada ? (
          <>
            <Caixa titulo={caixa.titulo}>
              <p>{caixa.corpo}</p>
            </Caixa>
            <PedirCodigo enviando={enviando} />
          </>
        ) : sair.saindo ? (
          <p role="status" className="text-tinta-suave">
            {t.saindo}
          </p>
        ) : (
          <ErroGeral focar={resposta}>{t.sairSemResposta}</ErroGeral>
        )}
      </main>
    );
  }
  // A regra da dúvida no navegador: o Worker mandou a tela neutra, ou a conexão caiu num envio que grava. Nada do caso é
  // desenhado de novo, nem o que foi escrito, e o que a releitura mostrar depois não toma o lugar da dúvida.
  const caiuSemVolta = presa.current?.em === pathname ? presa.current.acao : undefined;
  const naDuvida = ACOES_COM_DUVIDA.find((acao) => dados.tela === `${acao}_em_duvida`) ?? caiuSemVolta;
  if (naDuvida) {
    const duvida = DUVIDAS[naDuvida];
    return (
      <main className="mx-auto flex min-h-dvh max-w-xl flex-col gap-5 p-6">
        <Topo aoSair={sair.tocar} />
        <ErroGeral titulo={duvida.titulo} focar={resposta ?? dados}>
          <p>{duvida.corpo}</p>
        </ErroGeral>
        {/* Se a conexão caiu, o documento ainda é o do caso: a fila abre em um novo, no lugar dele no histórico, e no
            endereço da dúvida, para o sucesso de outra aba não virar a resposta deste envio. */}
        <Link to={caiuSemVolta ? enderecoDaDuvida(caiuSemVolta) : ehDoResponder(naDuvida) ? "/equipe/responder" : "/equipe"} reloadDocument onClick={trocarDePagina} className={botao}>
          {ehDoResponder(naDuvida) ? t.responder.voltar : t.caso.voltar}
        </Link>
      </main>
    );
  }
  // Depois do envio que pediu o código, ou enquanto o reenvio ainda espera, o passo é digitar.
  const digitando = dados.tela === "codigo" && (resposta?.passo === "digitar" || dados.reenviar > 0);
  const indoPara = navegacao.state === "loading" && navegacao.location.pathname !== pathname ? navegacao.location.pathname : null;
  return (
    <main className={`mx-auto flex min-h-dvh ${largura} flex-col gap-5 p-6`}>
      <Topo aoSair={dentro && dados.tela !== "termo" ? sair.tocar : undefined} />
      {indoPara ? (
        <p role="status" className="font-semibold">
          {indoPara === "/equipe" ? t.fila.carregando : indoPara.startsWith("/equipe/responder") ? t.responder.carregando : t.caso.abrindo}
        </p>
      ) : null}
      {/* No caso, a dúvida fala do que foi tocado. */}
      {caiu && dados.tela !== "caso" && dados.tela !== "resposta" ? (
        <ErroGeral titulo={t.caiu.titulo} focar={resposta}>
          {t.caiu.corpo}
        </ErroGeral>
      ) : null}
      {dados.tela === "sem_leitura" && doCaso === undefined ? (
        <>
          {doEnvio ? (
            <ErroGeral titulo={doEnvio.titulo} focar={resposta}>
              <p>{doEnvio.corpo}</p>
              {doEnvio.saida}
            </ErroGeral>
          ) : null}
          <ErroGeral titulo={t.semLeitura.titulo}>
            <Link to={pathname} reloadDocument className={link}>
              {t.semLeitura.atualizar}
            </Link>
          </ErroGeral>
        </>
      ) : dados.tela === "fila" ? (
        <Fila fila={dados.fila} passado={Boolean(dados.passado) && !caiu} separado={caiu ? undefined : dados.separado} encerrado={caiu ? undefined : dados.encerrado} decidido={caiu ? undefined : dados.decidido} />
      ) : doCaso !== undefined ? (
        <TelaDoCaso key={pathname} caso={doCaso} envio={{ resposta, enviado, enviando, caiu }} />
      ) : dados.tela === "responder" ? (
        <ListaDaResposta lista={dados.lista} feito={caiu ? undefined : dados.respondido} />
      ) : dados.tela === "resposta" ? (
        <TelaDaResposta key={pathname} item={dados.item} envio={{ resposta, enviado, enviando, caiu }} />
      ) : dados.tela === "termo" ? (
        <Termo versao={dados.versao} resposta={certa} enviando={enviando} aoSair={sair.tocar} />
      ) : digitando ? (
        <DigitarCodigo dados={dados} reenviar={dados.reenviar} resposta={certa} enviando={enviando} />
      ) : (
        <PedirCodigo resposta={certa} enviando={enviando} />
      )}
      {relogio === "avisar" ? (
        <div role="alertdialog" aria-labelledby="titulo-cinco" className="fixed inset-x-4 bottom-4 mx-auto flex max-w-[544px] flex-col gap-2 rounded-cartao border-2 border-tinta bg-superficie p-4 shadow-lg">
          <p id="titulo-cinco" className="text-lg font-bold">
            {t.cincoMinutos.titulo}
          </p>
          <p>{t.cincoMinutos.corpo}</p>
          {/* No próprio endereço: continuar não tira a pessoa do caso. */}
          <Form method="post" action={pathname} data-sem-campos>
            <button type="submit" name="intencao" value="continuar" className={botao}>
              {t.cincoMinutos.botao}
            </button>
          </Form>
        </div>
      ) : null}
    </main>
  );
}
