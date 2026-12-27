/**
 * A aba Responder: os encerrados em que quem denunciou ainda não teve resposta. Sem relato nem nome. A resposta vai em
 * dois passos; registrar o que saiu pelo suporte e dar baixa são de um toque, atrás de uma explicação.
 */
import { useRef } from "react";
import { Form, Link, useLocation, useNavigation } from "react-router";

import { ErroGeral } from "../componentes/erro-de-formulario";
import type { ErrosDaResposta, ItemNaTela, ListaNaTela, PassoDaResposta, RespostaNaFila } from "../servidor/area/responder";
import { CampoDeTexto, CamposEscondidos, Emails, Enviar, Gravado, Grupo, MarcaDePerigo, Opcao, ParaOutraConclusao, Passo, perigoNaConferencia, Titulo, useMotivoDaConclusao } from "./acoes";
import type { EnvioDoCaso } from "./caso";
import { Icone } from "./icones";
import { botao, botaoSecundario, Caixa, cartao, link } from "./pecas";
import { textosDaArea } from "./textos";

const t = textosDaArea.responder;
const acoes = textosDaArea.acoes;

/** As duas listas da área. São páginas, e não abas de um mesmo conteúdo: links, com a atual marcada. */
export function Abas({ atual }: { atual: "fila" | "responder" }) {
  const listas = [
    ["fila", "/equipe", textosDaArea.fila.titulo],
    ["responder", "/equipe/responder", t.titulo],
  ] as const;
  return (
    <nav aria-label={t.abas} className="flex gap-6 border-b border-borda">
      {listas.map(([id, para, nome]) => (
        <Link key={id} to={para} aria-current={atual === id ? "page" : undefined} className={`inline-flex min-h-11 items-center border-b-4 font-bold ${atual === id ? "border-tinta" : "border-transparent text-tinta-suave underline underline-offset-4"}`}>
          {nome}
        </Link>
      ))}
    </nav>
  );
}

export function ListaDaResposta({ lista, feito }: { lista: ListaNaTela | null; feito?: RespostaNaFila }) {
  const navegacao = useNavigation();
  const local = useLocation();
  const carregando = navegacao.state === "loading" && navegacao.location?.pathname === local.pathname;
  const atualizar = (
    <Link to="/equipe/responder" className={`${link} text-tinta`}>
      {textosDaArea.fila.atualizar}
    </Link>
  );
  return (
    <>
      <Abas atual="responder" />
      <h1 className="font-titulo text-3xl font-bold">{t.titulo}</h1>
      {feito ? <Caixa titulo={t.feito[feito.tipo].replace("{hora}", feito.hora)} /> : null}
      {/* Guardada não é enviada: é o que não pode passar despercebido. */}
      {feito?.tipo === "guardada" ? <ErroGeral titulo={t.estados.a_mao} /> : null}
      {carregando ? (
        <p role="status" className="text-tinta-suave">
          {t.carregando}
        </p>
      ) : !lista ? (
        <ErroGeral titulo={t.erroTitulo}>
          <p>{t.erro}</p>
          {atualizar}
        </ErroGeral>
      ) : lista.linhas.length === 0 && !lista.naoAbriram ? (
        <>
          <p className="text-lg font-bold">{t.vazia}</p>
          <p className="text-tinta-suave">{t.vaziaCorpo}</p>
          {atualizar}
        </>
      ) : (
        <>
          {lista.naoAbriram ? (
            <ErroGeral titulo={t.naoAbriram.titulo}>
              <p>{t.naoAbriram.corpo}</p>
            </ErroGeral>
          ) : null}
          <p>{t.intro}</p>
          <p className="text-tinta-suave">
            {textosDaArea.fila.atualizadoAs.replace("{hora}", lista.atualizadoAs)} {atualizar}
          </p>
          <ul className="flex flex-col gap-3">
            {lista.linhas.map((linha) => (
              <li key={linha.id}>
                <Link to={`/equipe/responder/${linha.id}`} className={`${cartao} grid gap-1 min-[900px]:grid-cols-[minmax(0,1.5fr)_minmax(0,1.2fr)_minmax(0,1.6fr)_88px] min-[900px]:items-center min-[900px]:gap-x-6`}>
                  <p className="text-lg font-bold">{linha.motivo}</p>
                  <p className={`flex items-start gap-2 font-semibold ${linha.prazo.venceu ? "text-erro" : ""}`}>
                    <Icone nome={linha.prazo.venceu ? "alerta" : "relogio"} className="mt-0.5 size-5 shrink-0" />
                    <span>{linha.prazo.texto}</span>
                  </p>
                  <p>{linha.estado}</p>
                  <p className="text-sm text-tinta-suave">{linha.protocolo}</p>
                </Link>
              </li>
            ))}
          </ul>
        </>
      )}
    </>
  );
}

type Envio = { item: ItemNaTela; passo: PassoDaResposta | undefined; envio: EnvioDoCaso };

/** O erro de um campo, nas frases de quem escreve para quem denunciou. */
function erroDe(erros: ErrosDaResposta | undefined, campo: keyof ErrosDaResposta): string | undefined {
  const qual = erros?.[campo];
  if (!qual) return undefined;
  if (qual === "falta") return acoes.faltaAoEncerrar[campo];
  if (qual === "outra_conclusao") return acoes.motivoApagado;
  const frases: Record<string, string> = { ...acoes.frase422, ...acoes.frase422AoEncerrar };
  return frases[qual];
}

function Conclusoes({ marcada, erro, aoMarcar }: { marcada?: string; erro?: string; aoMarcar?: (valor: string) => () => void }) {
  return (
    <Grupo nome="conclusao" titulo={t.decidido} erro={erro}>
      {Object.entries(acoes.conclusoes).map(([valor, rotulo]) => (
        <Opcao key={valor} nome="conclusao" valor={valor} rotulo={rotulo} marcado={marcada === valor} erro={Boolean(erro)} aoMarcar={aoMarcar?.(valor)} />
      ))}
    </Grupo>
  );
}

/** "Já respondi": o caso sai da lista, e por isso o botão fica atrás da explicação. */
function JaRespondi({ envio, aberto }: { envio: EnvioDoCaso; aberto?: boolean }) {
  return (
    <details open={aberto || undefined} className={`${cartao} flex flex-col`}>
      <summary className="flex min-h-11 cursor-pointer items-center font-semibold underline underline-offset-4">{t.jaRespondi}</summary>
      <div className="mt-3 flex flex-col gap-3">
        <p className="text-sm">{t.jaRespondiAjuda}</p>
        <button type="submit" name="intencao" value="ja_respondi" disabled={envio.enviando} className={botaoSecundario}>
          {envio.enviando && envio.enviado === "ja_respondi" ? t.registrando : t.registrar}
        </button>
      </div>
    </details>
  );
}

function Escrever({ item, passo, envio }: Envio) {
  // Depois de um passo vale o que ele trouxe; antes, o que está guardado no item.
  const conclusao = passo ? passo.campos.conclusao : (item.conclusao ?? undefined);
  const frase = passo ? passo.campos.frase : (item.frase ?? undefined);
  const { apagou, aoMarcar } = useMotivoDaConclusao(conclusao, passo);
  return (
    <Passo acao={passo ?? {}}>
      <input type="hidden" name="versao" value={item.versao} />
      <ParaOutraConclusao conclusao={conclusao} frase={frase} />
      <Conclusoes marcada={conclusao} erro={erroDe(passo?.erros, "conclusao")} aoMarcar={aoMarcar} />
      <MarcaDePerigo marcado={passo?.campos.perigo_no_relato} pedePerigo={item.pedePerigo} perigoMarcado={item.perigoMarcado} />
      <CampoDeTexto campo="frase" rotulo={acoes.motivo} ajuda={t.motivoAjuda} valor={frase} erro={erroDe(passo?.erros, "frase")} />
      {apagou ? <p role="status">{acoes.motivoApagado}</p> : null}
      <Enviar envio={envio} intencao="conferir_resposta" rotulo={acoes.continuar} enviando={acoes.conferindo} />
      {/* Depois do botão principal: o "Enter" não registra nada. */}
      <JaRespondi envio={envio} aberto={Boolean(passo?.erros?.conclusao && !passo.erros.frase)} />
    </Passo>
  );
}

function Conferir({ item, passo, previa, envio }: Envio & { passo: PassoDaResposta; previa: NonNullable<PassoDaResposta["previa"]> }) {
  const { pathname } = useLocation();
  const envia = previa.envio === "automatico";
  const perigo = perigoNaConferencia(passo.campos.perigo_no_relato, item);
  return (
    <>
      <Gravado titulo={acoes.suaConclusao} texto={acoes.conclusoes[passo.campos.conclusao as keyof typeof acoes.conclusoes]} />
      <Gravado titulo={acoes.seuMotivo} texto={passo.campos.frase} />
      {perigo ? <p className="font-semibold">{perigo}</p> : null}
      {previa.passou24h ? <ErroGeral titulo={acoes.passou24h} /> : null}
      <p>{previa.responderAte}.</p>
      <section className="flex flex-col gap-3">
        <h2 className="text-xl font-bold">{acoes.quemAvisado}</h2>
        <p>{previa.envio === "automatico" ? acoes.soQuemDenunciou : t.semEnvio[previa.envio]}</p>
        <Emails emails={previa.emails} para={acoes.emailParaQuemDenunciou} />
      </section>
      {envia ? <p className="text-sm text-tinta-suave">{t.semVolta}</p> : null}
      <Form method="post" action={pathname} replace data-sem-campos className="flex flex-col gap-3">
        <input type="hidden" name="versao" value={previa.versao} />
        <input type="hidden" name="confirmacao" value={previa.confirmacao} />
        <CamposEscondidos campos={passo.campos} qualVaga={false} />
        <Enviar envio={envio} intencao="enviar_resposta" rotulo={envia ? t.enviar : t.guardar} enviando={envia ? textosDaArea.enviando : t.guardando} />
        <button type="submit" name="intencao" value="escrever_resposta" disabled={envio.enviando} className={link}>
          {acoes.mudar}
        </button>
      </Form>
    </>
  );
}

/** O que não se escreve: o automático que não saiu e o que o Frila não envia. Só se registra. */
function SoRegistrar({ item, passo, envio }: Envio) {
  const pede = item.situacao === "a_mao" && !item.conclusao;
  return (
    <Passo acao={passo ?? {}} semCampos={!pede} trocaNoHistorico>
      <input type="hidden" name="versao" value={item.versao} />
      {pede ? <Conclusoes marcada={passo?.campos.conclusao} erro={erroDe(passo?.erros, "conclusao")} /> : null}
      <JaRespondi envio={envio} aberto={Boolean(passo?.erros)} />
    </Passo>
  );
}

function Conteudo(props: Envio) {
  const { item, passo, envio } = props;
  const { pathname } = useLocation();
  if (item.situacao === "conta_excluida")
    return (
      <Form method="post" action={pathname} replace data-sem-campos className="flex flex-col gap-3">
        <input type="hidden" name="versao" value={item.versao} />
        <p>{t.excluida}</p>
        <p className="text-sm text-tinta-suave">{t.baixaAjuda}</p>
        <button type="submit" name="intencao" value="dar_baixa" disabled={envio.enviando} className={botao}>
          {envio.enviando && envio.enviado === "dar_baixa" ? t.dandoBaixa : t.darBaixa}
        </button>
      </Form>
    );
  if (item.situacao === "automatico_nao_saiu")
    return (
      <>
        <p className="font-semibold">{t.textoTravado}</p>
        {item.textoTravado ? <Emails emails={[item.textoTravado]} para={acoes.emailParaQuemDenunciou} nota={t.notaTravado} /> : null}
        <SoRegistrar {...props} />
      </>
    );
  if (item.situacao === "a_mao")
    return (
      <>
        <p className="font-semibold">{t.estados.a_mao}</p>
        {item.conclusao ? <Gravado titulo={t.decidido} texto={acoes.conclusoes[item.conclusao]} /> : null}
        {item.frase ? <Gravado titulo={t.motivoGuardado} texto={item.frase} /> : null}
        <SoRegistrar {...props} />
      </>
    );
  return passo?.previa ? <Conferir {...props} passo={passo} previa={passo.previa} /> : <Escrever {...props} />;
}

/** A caixa do que impediu o passo. `null` quando não houve nada. */
function aviso(envio: EnvioDoCaso): { titulo: string; corpo: string } | null {
  if (envio.caiu) return envio.enviado.startsWith("conferir_") ? acoes.naoConferiu : null;
  const erro = envio.resposta?.erro;
  if (erro === "conferir_sem_resposta") return acoes.naoConferiu;
  if (erro === "abrir_sem_resposta") return acoes.naoAbriu;
  return erro && erro in t.recusas ? t.recusas[erro as keyof typeof t.recusas] : null;
}

export function TelaDaResposta({ item, envio }: { item: ItemNaTela | "saiu" | null; envio: EnvioDoCaso }) {
  const { pathname } = useLocation();
  // Na queda, a resposta anterior não volta: o passo aberto fica guardado aqui, com o que foi escrito.
  const passo = useRef<PassoDaResposta | undefined>(undefined);
  if (envio.resposta?.passoDaResposta) passo.current = envio.resposta.passoDaResposta;
  else if (!envio.caiu) passo.current = undefined;
  const voltar = (
    <Link to="/equipe/responder" className={link}>
      {t.voltar}
    </Link>
  );
  if (item === "saiu" || envio.resposta?.erro === "saiu_de_responder")
    return (
      <>
        {voltar}
        <Caixa titulo={t.recusas.saiu_de_responder.titulo}>
          <p>{t.recusas.saiu_de_responder.corpo}</p>
        </Caixa>
      </>
    );
  const caixa = aviso(envio);
  if (item === null)
    return (
      <>
        {voltar}
        {/* O "não deu para abrir" do envio é o mesmo desta tela: uma vez só. */}
        {caixa && envio.resposta?.erro !== "abrir_sem_resposta" ? <ErroGeral titulo={caixa.titulo}>{caixa.corpo}</ErroGeral> : null}
        <ErroGeral titulo={textosDaArea.caso.naoAbriu.titulo}>
          <p>{textosDaArea.caso.naoAbriu.corpo}</p>
          <Link to={pathname} className={link}>
            {textosDaArea.caso.tentarDeNovo}
          </Link>
        </ErroGeral>
      </>
    );
  const conferindo = item.situacao === "falta" && Boolean(passo.current?.previa);
  return (
    <>
      {voltar}
      <div key={conferindo ? "conferir" : "escrever"} className="flex flex-col gap-1">
        <p className="text-sm text-tinta-suave">{`${item.motivo} · ${item.protocolo}`}</p>
        <Titulo>{conferindo ? t.confira : t.responder}</Titulo>
      </div>
      {caixa ? (
        <ErroGeral titulo={caixa.titulo} focar={envio.resposta}>
          <p>{caixa.corpo}</p>
        </ErroGeral>
      ) : null}
      {conferindo ? null : (
        <div className={`${cartao} flex flex-col gap-2`}>
          <p className={`flex items-start gap-2 font-semibold ${item.prazo.venceu ? "text-erro" : ""}`}>
            <Icone nome={item.prazo.venceu ? "alerta" : "relogio"} className="mt-0.5 size-5 shrink-0" />
            <span>{item.prazo.texto}</span>
          </p>
          <p className="text-sm text-tinta-suave">{item.encerrado}</p>
        </div>
      )}
      <Conteudo item={item} passo={passo.current} envio={envio} />
    </>
  );
}
