/**
 * Um caso: antes de assumir, aberto só para leitura, passar e mostrar quem denunciou. O relato e os nomes só existem na
 * memória da página. O que se sabe que não está mais com a pessoa não se desenha, seja o que for que a página guarde.
 */
import { type ReactNode, useRef, useState } from "react";
import { Form, Link, useLocation, useNavigation } from "react-router";

import { ErroDoCampo, ErroGeral } from "../componentes/erro-de-formulario";
import type { AcaoNaTela, Campos } from "../servidor/area/acoes";
import type { CasoNaTela } from "../servidor/area/caso";
import type { RetornoDaArea } from "../servidor/area/rota";
import { CamposEscondidos, TelaDaAcao } from "./acoes";
import { type AcaoComDuvida, filaEmDuvida } from "./duvida";
import { Icone } from "./icones";
import { botao, botaoSecundario, Caixa, cartao, link, Nota } from "./pecas";
import { textosDaArea } from "./textos";

const t = textosDaArea.caso;

export type EnvioDoCaso = {
  resposta?: RetornoDaArea;
  /** A intenção do último envio, para a dúvida do envio que caiu falar do que foi tocado. */
  enviado: string;
  enviando: boolean;
  caiu: boolean;
};

const preencher = (texto: string, valores: Record<string, string>) => texto.replace(/\{(\w+)\}/g, (_, nome: string) => valores[nome] ?? "");

function Voltar() {
  return (
    <Link to="/equipe" className={link}>
      {t.voltar}
    </Link>
  );
}

/** "Ver a fila" depois de uma dúvida vai pelo endereço dela: na fila limpa, o sucesso de outra aba viraria a resposta. */
const naFila = (acao: AcaoComDuvida) => (
  <Link to={filaEmDuvida(acao)} reloadDocument className={link}>
    {t.verAFila}
  </Link>
);

function Prazo({ caso, children }: { caso: Extract<CasoNaTela, { situacao: "antes" | "comigo" }>; children?: ReactNode }) {
  const { prazo } = caso;
  return (
    <div className={`${cartao} flex flex-col gap-2`}>
      <p className={`flex items-start gap-2 font-semibold ${prazo.venceu ? "text-erro" : ""}`}>
        <Icone nome={prazo.venceu ? "alerta" : "relogio"} className="mt-0.5 size-5 shrink-0" />
        <span>
          {prazo.resto ? `${prazo.texto}, ${prazo.resto}` : prazo.texto}
          {prazo.porLei ? <span className="block font-normal text-tinta-suave">{prazo.porLei}</span> : null}
        </span>
      </p>
      {children}
    </div>
  );
}

function Antes({ caso, emDuvida, envio }: { caso: Extract<CasoNaTela, { situacao: "antes" }>; emDuvida: boolean; envio: EnvioDoCaso }) {
  const { pathname } = useLocation();
  const nome = caso.assumidoPor ?? "";
  const noLugar = nome !== "" && caso.ultimaHora && caso.possoAssumir;
  const assumir = (rotulo: string, avisos: string[]) => (
    <>
      <ul className="flex list-disc flex-col gap-2 pl-5">
        {avisos.map((aviso) => (
          <li key={aviso}>{aviso}</li>
        ))}
      </ul>
      <Form method="post" action={pathname} data-sem-campos>
        <input type="hidden" name="versao" value={caso.versao} />
        <button type="submit" name="intencao" value="assumir" disabled={envio.enviando} className={botao}>
          {envio.enviando && envio.enviado === "assumir" ? t.assumindo : rotulo}
        </button>
      </Form>
    </>
  );
  let corpo: ReactNode;
  if (caso.decididoPorMim) corpo = <p>{t.voceDecidiu}</p>;
  else if (noLugar)
    corpo = (
      <>
        <p className="font-semibold">{t.ultimaHora}</p>
        <p>{preencher(t.estaCom, { nome, hora: caso.desde ?? "" })}</p>
        {emDuvida ? null : assumir(preencher(t.assumirNoLugar, { nome }), [preencher(t.perde, { nome }), t.continuaValendo, t.registrado, t.conheceNaoAssuma])}
      </>
    );
  else if (nome !== "")
    corpo = (
      <>
        <p className="font-semibold">{preencher(t.cuidando, { nome, hora: caso.desde ?? "" })}</p>
        <p>{preencher(t.voltaComAviso, { hora: caso.voltaAs })}</p>
      </>
    );
  else if (caso.possoAssumir)
    corpo = (
      <>
        <p>{t.livre}</p>
        {emDuvida ? null : assumir(t.assumir, [t.registrado, t.conhece, preencher(t.seParar, { hora: caso.voltaAs })])}
      </>
    );
  else corpo = <p>{t.naoPode}</p>;
  return (
    <>
      <Prazo caso={caso} />
      {caso.foto ? <Nota icone="alerta">{textosDaArea.fila.foto}</Nota> : null}
      {corpo}
    </>
  );
}

function Secao({ titulo, children }: { titulo: string; children: ReactNode }) {
  return (
    <section className="flex min-w-0 flex-col gap-3">
      <h2 className="text-xl font-bold">{titulo}</h2>
      {children}
    </section>
  );
}

function QuemDenunciou({ envio }: { envio: EnvioDoCaso }) {
  const { pathname } = useLocation();
  const nome = envio.resposta?.quemDenunciou;
  if (nome)
    return (
      <div role="status" className={`${cartao} flex flex-col gap-2`}>
        <p className="text-sm text-tinta-suave">{t.quemDenunciou}</p>
        <p className="text-lg font-bold">{nome.nome ?? t.quemExcluiu}</p>
        <p className="text-sm">{t.naoConte}</p>
      </div>
    );
  const erro = envio.caiu ? undefined : envio.resposta?.erro;
  const semNome = envio.caiu ? envio.enviado === "mostrar_quem_denunciou" : erro === "mostrar_sem_resposta";
  const falha = semNome ? t.mostrarDuvida : erro === "nao_mostrou" ? `${t.naoMostrou.titulo}. ${t.naoMostrou.corpo}` : null;
  return (
    <details open={Boolean(falha) || undefined} className={`${cartao} flex flex-col`}>
      <summary className="flex min-h-11 cursor-pointer items-center font-semibold underline underline-offset-4">{t.mostrarQuem}</summary>
      <Form method="post" action={pathname} className="mt-3 flex flex-col gap-3">
        <label className="flex flex-col gap-2 font-semibold">
          {t.porQueVer}
          <select name="motivo" className="min-h-12 rounded-controle border border-borda bg-superficie px-3 font-normal">
            {Object.entries(t.motivosParaVer).map(([valor, rotulo]) => (
              <option key={valor} value={valor}>
                {rotulo}
              </option>
            ))}
          </select>
        </label>
        <p className="text-sm text-tinta-suave">{t.ficaRegistrado}</p>
        {falha ? <ErroGeral focar={envio.resposta}>{falha}</ErroGeral> : null}
        <button type="submit" name="intencao" value="mostrar_quem_denunciou" disabled={envio.enviando} className={botaoSecundario}>
          {envio.enviando && envio.enviado === "mostrar_quem_denunciou" ? textosDaArea.enviando : t.mostrar}
        </button>
      </Form>
    </details>
  );
}

/** `secundario`: há outro botão laranja na tela. */
function Passar({ versao, envio, aoDizerQueConhece, secundario }: { versao: string; envio: EnvioDoCaso; aoDizerQueConhece: () => void; secundario: boolean }) {
  const { pathname } = useLocation();
  const [porQue, setPorQue] = useState("");
  const erro = envio.caiu ? undefined : envio.resposta?.erro;
  const aberto = erro === "escolha" || erro === "conte" || erro === "passar_sem_resposta" || erro === "nao_passou" || (envio.caiu && envio.enviado === "passar");
  const radio = "size-5 shrink-0";
  return (
    <details open={aberto || undefined} className="group">
      <summary className={`${botaoSecundario} cursor-pointer list-none`}>{t.passar}</summary>
      <Form method="post" action={pathname} noValidate className="group/passar mt-3 flex flex-col gap-4">
        <p>{t.passarCorpo}</p>
        <input type="hidden" name="versao" value={versao} />
        <fieldset className="flex flex-col gap-2" aria-describedby={erro === "escolha" ? "erro-por-que" : undefined}>
          <legend className="mb-2 font-semibold">{t.porQue}</legend>
          {Object.entries(t.motivosParaPassar).map(([valor, rotulo]) => (
            <label key={valor} className={`${cartao} flex min-h-12 items-center gap-3`}>
              <input type="radio" name="por_que" value={valor} defaultChecked={erro === "conte" && valor === "outro"} onChange={() => setPorQue(valor)} className={radio} />
              <span>
                <span className="block font-semibold">{rotulo}</span>
                {valor === "conheco" ? <span className="block text-sm text-tinta-suave">{t.conhecoAjuda}</span> : null}
              </span>
            </label>
          ))}
        </fieldset>
        {erro === "escolha" ? <ErroDoCampo id="erro-por-que">{t.escolha}</ErroDoCampo> : null}
        {/* Só com "Outro motivo" marcado, e sem depender de JavaScript. */}
        <label className="hidden flex-col gap-2 font-semibold group-has-[[value=outro]:checked]/passar:flex">
          {t.conte}
          <span className="text-sm font-normal text-tinta-suave">{t.conteAjuda}</span>
          <textarea name="texto" rows={2} maxLength={500} aria-invalid={erro === "conte" ? true : undefined} aria-describedby={erro === "conte" ? "erro-conte" : undefined} className="rounded-controle border border-borda bg-superficie p-3 font-normal" />
        </label>
        {erro === "conte" ? <ErroDoCampo id="erro-conte">{t.faltaContar}</ErroDoCampo> : null}
        <button
          type="submit"
          name="intencao"
          value="passar"
          disabled={envio.enviando}
          // Um instante depois do clique: o formulário precisa estar na página quando o navegador o envia.
          onClick={porQue === "conheco" ? () => void setTimeout(aoDizerQueConhece, 0) : undefined}
          className={secundario ? botaoSecundario : botao}
        >
          {envio.enviando && envio.enviado === "passar" ? textosDaArea.enviando : t.passar}
        </button>
      </Form>
    </details>
  );
}

function Aberto({ caso, envio, aoDizerQueConhece, rascunho }: { caso: Extract<CasoNaTela, { situacao: "comigo" }>; envio: EnvioDoCaso; aoDizerQueConhece: () => void; rascunho?: Campos }) {
  return (
    <>
      {caso.vencido || caso.ultimaHora ? (
        <Caixa titulo={caso.vencido ? t.venceu : t.noFim}>
          <p>{t.avisada}</p>
        </Caixa>
      ) : null}
      <Prazo caso={caso}>
        <p className="text-sm text-tinta-suave">{preencher(t.comVoce, { hora: caso.desde, volta: caso.voltaAs })}</p>
      </Prazo>
      <div className="flex flex-col gap-8 min-[900px]:grid min-[900px]:grid-cols-[minmax(0,1fr)_352px] min-[900px]:items-start min-[900px]:gap-12">
        <div className="flex min-w-0 flex-col gap-8">
          {caso.relato ? (
            <Secao titulo={caso.contestacao ? t.escreveu : t.contado}>
              <p className="max-w-[36em] whitespace-pre-line break-words text-lg leading-relaxed">{caso.relato}</p>
            </Secao>
          ) : null}
          {caso.foto ? (
            <Secao titulo={t.denunciado}>
              <div className={`${cartao} flex flex-col gap-2`}>
                <p className="font-bold">{t.fotoDePerfil}</p>
                <p className="text-sm text-tinta-suave">{t.fotoNaoAbre}</p>
              </div>
              <Nota icone="alerta">{textosDaArea.fila.foto}</Nota>
            </Secao>
          ) : null}
          {caso.conteudo ? (
            <Secao titulo={t.denunciado}>
              <div className={`${cartao} flex flex-col gap-4`}>
                <div className="flex flex-col gap-1">
                  <p className="text-lg font-bold">{caso.conteudo.titulo}</p>
                  {caso.conteudo.linhas.map((linha) => (
                    <p key={linha}>{linha}</p>
                  ))}
                </div>
                {caso.conteudo.campos.length > 0 ? (
                  <dl className="flex flex-col gap-3">
                    {caso.conteudo.campos.map((campo) => (
                      <div key={campo.rotulo}>
                        <dt className="text-sm text-tinta-suave">{campo.rotulo}</dt>
                        <dd className="whitespace-pre-line break-words">{campo.texto}</dd>
                      </div>
                    ))}
                  </dl>
                ) : null}
              </div>
            </Secao>
          ) : null}
          {!caso.temVaga && caso.ocultado.length > 0 ? (
            <Secao titulo={textosDaArea.acoes.foraPelaEquipe}>
              <ul className={`${cartao} flex flex-col gap-2`}>
                {caso.ocultado.map((item) => (
                  <li key={`${item.vaga}-${item.oQue}`}>
                    <span className="block font-semibold">{item.rotulo}</span>
                    {item.desde}
                  </li>
                ))}
              </ul>
            </Secao>
          ) : null}
          {caso.suspensao ? (
            <Secao titulo={t.suspensao}>
              <div className={`${cartao} flex flex-col gap-2`}>
                <p>{caso.suspensao.quando}</p>
                <p className="border-l-4 border-tinta pl-3">{caso.suspensao.motivo}</p>
                <p className="text-sm text-tinta-suave">{t.textoLido}</p>
              </div>
            </Secao>
          ) : null}
          {caso.pedido ? (
            <Secao titulo={t.pedido.titulo}>
              <div className={`${cartao} flex flex-col gap-2`}>
                <p className="text-sm text-tinta-suave">{caso.pedido.quando}</p>
                <p className="whitespace-pre-line break-words">{caso.pedido.oQueFalta}</p>
                <p className="font-semibold">{caso.pedido.estado}</p>
              </div>
            </Secao>
          ) : null}
          {caso.denunciado ? (
            <Secao titulo={t.quem}>
              <div className={`${cartao} flex flex-col gap-1`}>
                <p className="text-lg font-bold">{caso.denunciado.nome}</p>
                <p>{caso.denunciado.linha}</p>
                {caso.denunciado.publicadaPor ? <p>{caso.denunciado.publicadaPor}</p> : null}
              </div>
            </Secao>
          ) : null}
          {caso.contestacao ? null : (
            <Secao titulo={t.soSePrecisar}>
              <QuemDenunciou envio={envio} />
            </Secao>
          )}
        </div>
        <aside className="flex min-w-0 flex-col gap-4 min-[900px]:sticky min-[900px]:top-6">
          <h2 className="text-xl font-bold">{t.oQueFazer}</h2>
          {caso.foto ? <p>{t.fotoSemDecisao}</p> : null}
          <NoAr caso={caso} envio={envio} rascunho={rascunho} />
          {caso.encerrar ? <Abrir intencao="abrir_encerrar" rotulo={textosDaArea.acoes.encerrar} envio={envio} estilo={botao} campos={{}} /> : null}
          {caso.pedido?.faltaMarcar ? <MarcarEnviado versao={caso.versao} envio={envio} /> : null}
          {caso.informacao ? <Abrir intencao="abrir_informacao" rotulo={textosDaArea.acoes.pedirInformacao} envio={envio} estilo={link} campos={rascunho?.o_que_falta ? { o_que_falta: rascunho.o_que_falta } : {}} /> : null}
          <Passar versao={caso.versao} envio={envio} aoDizerQueConhece={aoDizerQueConhece} secundario={Boolean(caso.encerrar)} />
          {caso.contestacao ? null : <Abrir intencao="abrir_separar" rotulo={textosDaArea.acoes.crianca} envio={envio} estilo={link} campos={rascunho?.o_que_viu ? { o_que_viu: rascunho.o_que_viu } : {}} />}
          {caso.feito.length > 0 ? (
            <Secao titulo={t.jaFez}>
              <ul className="flex flex-col gap-1">
                {caso.feito.map((item, posicao) => (
                  <li key={posicao} className="flex gap-3">
                    <span className="text-tinta-suave">{item.hora}</span>
                    <span>{item.texto}</span>
                  </li>
                ))}
              </ul>
            </Secao>
          ) : null}
        </aside>
      </div>
    </>
  );
}

function VerComoEsta() {
  return (
    <Link to={useLocation().pathname} className={link}>
      {textosDaArea.acoes.verComoEsta}
    </Link>
  );
}

/** O que a ação confirmada fez, e como está o e-mail. */
function Feito({ feito }: { feito: NonNullable<RetornoDaArea["feito"]> }) {
  const acoes = textosDaArea.acoes;
  if (feito.nome === "marcacao") return <Caixa titulo={preencher(acoes.pedidoMarcado, { hora: feito.hora })} />;
  if (feito.nome === "informacao") {
    const situacao = feito.envio === "a_mao" || feito.envio === "sem_destinatario" ? feito.envio : feito.situacao;
    return (
      <Caixa titulo={preencher(acoes.pedidoRegistrado, { hora: feito.hora })}>
        {situacao ? <p>{acoes.pedidoDepois[situacao]}</p> : null}
        <p>{acoes.casoSegueAberto}</p>
      </Caixa>
    );
  }
  const soTexto = feito.oQue === "texto";
  const ocultou = feito.nome === "ocultar";
  const titulo = ocultou ? (soTexto ? acoes.textoOculto : acoes.vagaOculta) : soTexto ? acoes.textoDevolvido : feito.oferece ? acoes.vagaVoltou : acoes.vagaDeixouOculta;
  const situacao = feito.envio === "a_mao" || feito.envio === "sem_destinatario" ? feito.envio : feito.situacao;
  const email = !ocultou && feito.envio === "nenhum" ? acoes.nadaEnviado : situacao ? acoes.emailDepois[situacao] : null;
  return (
    <Caixa titulo={preencher(titulo, { hora: feito.hora })}>
      {!ocultou && !soTexto && feito.oferece ? <p>{acoes.vaiOferecer}</p> : null}
      {email ? <p>{email}</p> : null}
      <p>{acoes.faltaEncerrar}</p>
    </Caixa>
  );
}

/** Um botão que abre o primeiro passo de uma ação. Depois de uma dúvida, leva o que já tinha sido escrito. */
function Abrir({ intencao, rotulo, envio, estilo, campos, qualVaga = false }: { intencao: string; rotulo: string; envio: EnvioDoCaso; estilo: string; campos: Campos; qualVaga?: boolean }) {
  const { pathname } = useLocation();
  return (
    <Form method="post" action={pathname} data-sem-campos>
      <CamposEscondidos campos={campos} qualVaga={qualVaga} />
      <button type="submit" name="intencao" value={intencao} disabled={envio.enviando} className={estilo}>
        {rotulo}
      </button>
    </Form>
  );
}

/** "Já enviei pelo suporte", de um toque só: o Frila não envia nada, só anota. */
function MarcarEnviado({ versao, envio }: { versao: string; envio: EnvioDoCaso }) {
  const { pathname } = useLocation();
  const acoes = textosDaArea.acoes;
  return (
    <Form method="post" action={pathname} data-sem-campos className="flex flex-col gap-2">
      <p className="text-sm text-tinta-suave">{acoes.marqueDepois}</p>
      <input type="hidden" name="versao" value={versao} />
      <button type="submit" name="intencao" value="ja_enviei_informacao" disabled={envio.enviando} className={botaoSecundario}>
        {envio.enviando && envio.enviado === "ja_enviei_informacao" ? acoes.marcando : acoes.jaEnviei}
      </button>
    </Form>
  );
}

/** Ocultar e reexibir: o que há no ar para tirar, e o que a equipe tirou e pode devolver. */
function NoAr({ caso, envio, rascunho }: { caso: Extract<CasoNaTela, { situacao: "comigo" }>; envio: EnvioDoCaso; rascunho?: Campos }) {
  const acoes = textosDaArea.acoes;
  // O que sobrou de uma ação não entra no formulário de outra.
  const deOcultar = rascunho && !rascunho.por_que && !rascunho.o_que_viu && !rascunho.conclusao && !rascunho.o_que_falta ? rascunho : {};
  return (
    <>
      {caso.ocultar ? <Abrir intencao="abrir_ocultar" rotulo={acoes.abrirOcultar} envio={envio} estilo={botaoSecundario} campos={deOcultar} qualVaga={caso.ocultar === "qual_vaga"} /> : null}
      {caso.ocultado.map((item) => (
        <div key={`${item.vaga}-${item.oQue}`} className="flex flex-col gap-1">
          {caso.ocultado.length > 1 ? <p className="text-sm text-tinta-suave">{item.rotulo}</p> : null}
          <Abrir
            intencao="abrir_reexibir"
            rotulo={item.oQue === "texto" ? acoes.devolverOTexto : acoes.reexibirAVaga}
            envio={envio}
            estilo={botaoSecundario}
            campos={{ vaga: item.vaga, o_que: item.oQue, ...(rascunho?.por_que && rascunho.vaga === item.vaga && rascunho.o_que === item.oQue ? { por_que: rascunho.por_que } : {}) }}
          />
        </div>
      ))}
    </>
  );
}

/** A caixa do que impediu ou interrompeu. `null` quando não houve nada. */
export function aviso(caso: CasoNaTela | null, envio: EnvioDoCaso): { titulo: string; corpo: string; saida?: ReactNode } | null {
  const caiuEm = envio.caiu ? envio.enviado : null;
  const erro = envio.caiu ? undefined : envio.resposta?.erro;
  // O caso está com a pessoa, mas não por este envio: a dúvida é só sobre ele.
  if (erro === "assumir_sem_resposta" && caso?.situacao === "comigo") return t.envioDuvida;
  if (caiuEm === "assumir" || erro === "assumir_sem_resposta") return { ...t.assumirDuvida, saida: naFila("assumir") };
  if (caiuEm === "passar" || erro === "passar_sem_resposta") return { ...t.passarDuvida, saida: naFila("passar") };
  if (erro === "ja_assumido") {
    const nome = caso?.situacao === "antes" && caso.assumidoPor ? caso.assumidoPor : t.outraPessoa;
    return { titulo: preencher(t.antesDeVoce, { nome }), corpo: t.nadaAberto };
  }
  if (erro === "caso_mudou") return t.mudou;
  if (erro === "nao_assumiu") return t.naoAssumiu;
  if (erro === "ja_era_seu" && caso?.situacao === "comigo") return t.jaEraSeu;
  if (erro === "nao_passou") return t.naoPassou;
  // As ações de dois passos.
  const acoes = textosDaArea.acoes;
  if (caiuEm?.startsWith("abrir_") || erro === "abrir_sem_resposta") return acoes.naoAbriu;
  if (caiuEm?.startsWith("conferir_") || erro === "conferir_sem_resposta") return acoes.naoConferiu;
  if (caiuEm === "ocultar" || erro === "ocultar_sem_resposta") return { ...acoes.ocultarDuvida, saida: <VerComoEsta /> };
  if (caiuEm === "reexibir" || erro === "reexibir_sem_resposta") return { ...acoes.reexibirDuvida, saida: <VerComoEsta /> };
  if (caiuEm === "informacao" || erro === "informacao_sem_resposta") return { ...acoes.informarDuvida, saida: <VerComoEsta /> };
  if (caiuEm === "ja_enviei_informacao" || erro === "marcacao_sem_resposta") return { ...acoes.marcarDuvida, saida: <VerComoEsta /> };
  if (erro && erro in acoes.recusas) return acoes.recusas[erro as keyof typeof acoes.recusas];
  return null;
}

/** O que o envio deixou dito quando não há caso para mostrar junto. */
export function avisoSemOCaso(envio: EnvioDoCaso): { titulo: string; corpo: string; saida?: ReactNode } | null {
  // Quem disse que conhece fica só com a dúvida do passar: nenhuma outra frase fala de um caso que a tela não mostra.
  if (envio.resposta?.conheco) return { ...t.passarDuvida, saida: naFila("passar") };
  const erro = envio.caiu ? undefined : envio.resposta?.erro;
  // Estas falam do que "a tela já mostra": sem o caso, não valem.
  if (erro === "caso_mudou") return null;
  if (erro === "nao_mostrou") return t.naoMostrou;
  if (erro === "mostrar_sem_resposta") return { titulo: textosDaArea.caiu.titulo, corpo: t.mostrarDuvida };
  return aviso(null, envio);
}

/** A hora em que o caso voltaria para a fila, se ficasse parado, na última vez em que esteve com a pessoa. */
type Volta = { em: string; as: string };

/** O que sobra quando o caso não é mais da pessoa: quem está com ele, sem relato nem nome. */
function Perdido({ caso, volta, talvezPassou }: { caso: CasoNaTela | null; volta: Volta | null; talvezPassou: boolean }) {
  const tomado = caso?.situacao === "antes" && caso.assumidoPor ? caso : null;
  const nome = tomado?.assumidoPor ?? "";
  const hora = tomado?.desde ?? "";
  // Pego depois da hora da volta: ele ficou parado, e não foi a última hora que o tirou. Se a pessoa pode tê-lo passado,
  // não há essa prova.
  const depoisDaVolta = tomado && volta && tomado.assumidoEm && Date.parse(tomado.assumidoEm) >= Date.parse(volta.em);
  const parado = depoisDaVolta && !talvezPassou;
  return (
    <>
      <ErroGeral titulo={depoisDaVolta || !tomado ? t.naoEsta : preencher(t.tomaram, { nome, hora })}>
        {parado ? (
          <p>{preencher(t.voltouParado, { volta: volta.as, nome, hora })}</p>
        ) : (
          <p>{!tomado || depoisDaVolta ? t.naoEstaCorpo : tomado.ultimaHora ? `${t.tomaramNaUltimaHora} ${t.tomaramCorpo}` : t.tomaramCorpo}</p>
        )}
      </ErroGeral>
      <Voltar />
    </>
  );
}

/**
 * Por que o caso deixou de ser desenhado. A tela segue a resposta mais nova do servidor: o "perdido" se desfaz se ela
 * diz que o caso é da pessoa outra vez. Os outros valem até ela sair dele.
 */
type Perda = "perdido" | "encerrado" | "precisa_codigo" | "termo_pendente";

export function TelaDoCaso({ caso, envio }: { caso: CasoNaTela | null; envio: EnvioDoCaso }) {
  const { pathname } = useLocation();
  const navegacao = useNavigation();
  const noAr = navegacao.formData;
  // Se este caso já esteve aberto aqui e deixou de estar, a pessoa o perdeu.
  const tive = useRef(false);
  const volta = useRef<Volta | null>(null);
  if (caso?.situacao === "comigo") {
    tive.current = true;
    volta.current = { em: caso.voltaEm, as: caso.voltaAs };
  }
  const perda = useRef<Perda | null>(null);
  const talvezPassou = useRef(false);
  const erro = envio.resposta?.erro;
  // Na queda, a resposta anterior não volta: o passo aberto fica guardado aqui, com o que foi escrito.
  const passo = useRef<AcaoNaTela | undefined>(undefined);
  if (envio.resposta?.acao) passo.current = envio.resposta.acao;
  else if (!envio.caiu) passo.current = undefined;
  if (envio.resposta?.talvezPassou || (envio.caiu && envio.enviado === "passar")) talvezPassou.current = true;
  // Recusado e com a releitura ainda no ar, o "comigo" que está na tela é de antes: quem perdeu o caso perde na hora.
  if (caso?.situacao === "comigo" && !(navegacao.state === "loading" && erro === "nao_esta_com_voce")) {
    // Posse confirmada agora: o que se perdeu antes voltou, e o passar em dúvida não passou. No envio que caiu no
    // navegador, o que está na tela é de antes e não confirma nada.
    if (!envio.caiu) {
      if (perda.current === "perdido") perda.current = null;
      talvezPassou.current = false;
    }
  } else if (erro === "nao_esta_com_voce" || (tive.current && caso !== null)) perda.current ??= "perdido";
  if (erro === "encerrado" || erro === "precisa_codigo" || erro === "termo_pendente") perda.current = erro;
  // "Conheço uma das pessoas": o relato e os nomes saem no toque, com ou sem resposta do servidor.
  const [tocou, marcar] = useState(false);
  const conhece = useRef(false);
  if (tocou || envio.resposta?.conheco || (noAr?.get("intencao") === "passar" && noAr.get("por_que") === "conheco")) conhece.current = true;

  if (caso?.situacao === "encerrado")
    return (
      <>
        <Voltar />
        <Caixa titulo={t.encerrado.titulo}>
          <p>{caso.frase}</p>
          <p>{t.encerrado.corpo}</p>
        </Caixa>
      </>
    );
  if (perda.current === "precisa_codigo" || perda.current === "termo_pendente" || perda.current === "encerrado")
    return (
      <>
        <Voltar />
        <Caixa titulo={perda.current === "encerrado" ? t.encerrado.titulo : perda.current === "precisa_codigo" ? t.pedeCodigo : t.pedeTermo}>
          {perda.current === "encerrado" ? (
            <p>{t.encerrado.corpo}</p>
          ) : (
            <Link to={pathname} reloadDocument className={link}>
              {textosDaArea.semLeitura.atualizar}
            </Link>
          )}
        </Caixa>
      </>
    );
  if (perda.current === "perdido") return <Perdido caso={caso} volta={volta.current} talvezPassou={talvezPassou.current} />;
  if (conhece.current) {
    const caixa = t.passarDuvida;
    return (
      <>
        <Voltar />
        {/* Até a releitura acabar: antes dela não há o que dizer sobre o envio. */}
        {noAr?.get("intencao") === "passar" ? (
          <p role="status" className="text-tinta-suave">
            {t.passando}
          </p>
        ) : (
          <ErroGeral titulo={caixa.titulo} focar={envio.resposta}>
            <p>{caixa.corpo}</p>
            {naFila("passar")}
          </ErroGeral>
        )}
      </>
    );
  }
  if (caso === null) {
    const doEnvio = avisoSemOCaso(envio);
    return (
      <>
        <Voltar />
        {doEnvio ? (
          <ErroGeral titulo={doEnvio.titulo} focar={envio.resposta}>
            <p>{doEnvio.corpo}</p>
            {doEnvio.saida}
          </ErroGeral>
        ) : null}
        <ErroGeral titulo={t.naoAbriu.titulo}>
          <p>{t.naoAbriu.corpo}</p>
          <Link to={pathname} className={link}>
            {t.tentarDeNovo}
          </Link>
        </ErroGeral>
      </>
    );
  }
  if (caso.situacao === "indisponivel")
    return (
      <>
        <Voltar />
        <Caixa titulo={t.indisponivel} />
      </>
    );
  const caixa = aviso(caso, envio);
  // Sem confirmação do que grava, a pessoa olha o caso antes de tocar de novo.
  const confirmando = envio.caiu && ["ocultar", "reexibir", "informacao"].includes(envio.enviado);
  if (passo.current && !confirmando && caso.situacao === "comigo") return <TelaDaAcao caso={caso} acao={passo.current} envio={envio} aviso={caixa} />;
  return (
    <>
      <Voltar />
      <div className="flex flex-col gap-1">
        <p className="text-sm text-tinta-suave">{caso.situacao === "comigo" ? `${caso.protocolo} · ${caso.chegou}` : caso.protocolo}</p>
        <h1 className="font-titulo text-3xl font-bold">{caso.motivo}</h1>
      </div>
      {caixa ? (
        <ErroGeral titulo={caixa.titulo} focar={envio.resposta}>
          <p>{caixa.corpo}</p>
          {caixa.saida}
        </ErroGeral>
      ) : null}
      {envio.resposta?.feito && !envio.caiu ? <Feito feito={envio.resposta.feito} /> : null}
      {caso.situacao === "antes" ? <Antes caso={caso} envio={envio} emDuvida={Boolean(caixa?.saida)} /> : <Aberto caso={caso} envio={envio} rascunho={envio.resposta?.rascunho ?? passo.current?.campos} aoDizerQueConhece={() => marcar(true)} />}
    </>
  );
}
