import { Form, Link, redirect, useNavigation } from "react-router";

import { NaoDeuParaConferir, TentarDeNovo } from "../../componentes/tentar-de-novo";
import { EnvioEmDuvida, semDuvida } from "../../componentes/envio-em-duvida";
import { ErroGeral } from "../../componentes/erro-de-formulario";
import { escolherCasa, lerMinhasCasas } from "../../servidor/contratante/casa";
import { abertasLidas, aindaPodeChamar, cancelarChamada, CHAMADAS_ABERTAS_POR_VAGA, type FalhaNaChamada, juntarChamadas, lerAbertas, publicarParaTodos } from "../../servidor/contratante/chamadas";
import { lerPainel, vagasParaATela } from "../../servidor/contratante/painel";
import { apiDoUsuario } from "../../servidor/deste-ambiente";
import { exigirSessao } from "../../servidor/guarda";
import { listarChamadas } from "../../servidor/profissional/chamadas";
import { formatarPeriodo, formatarValor } from "../../servidor/profissional/formato";
import { duvidaNaCasa } from "../../textos/envio-em-duvida-casa";
import { acompanharEnvio } from "../../servidor/sem-resposta";
import { semRepetir } from "../../servidor/sessao";
import { textos } from "../../textos/pt-BR";
import { PUBLICAR_VAGA_NOVA } from "../../textos/vaga-sem-endereco";
import { useSeAtualiza } from "../../pwa/se-atualiza";
import type { Route } from "./+types/chamadas";
import { enviandoEste, preencher } from "./comum";

const t = textos.contratanteChamadas;
const instante = new Intl.DateTimeFormat("pt-BR", { timeZone: "America/Sao_Paulo", weekday: "short", day: "2-digit", month: "2-digit", hour: "2-digit", minute: "2-digit" });

/** O aviso de sucesso vem do endereço: o envio que cai depois dele abre a dúvida e o tira (ver `pwa/sem-internet.tsx`). */
export const handle = { duvidaSemResposta: true };

export function meta() {
  return [{ title: t.tituloDaAba }, { name: "robots", content: "noindex" }];
}

/** Estados em que a vaga direta ainda pode virar vaga para todos (o servidor confere: 409 vaga_encerrada). */
const PODE_PUBLICAR = new Set(["aberta", "recusada", "expirada", "cancelada"]);

export async function loader({ request, context }: Route.LoaderArgs) {
  const sessao = exigirSessao(context);
  const api = apiDoUsuario(sessao);
  const busca = new URL(request.url).searchParams;
  const leitura = await lerMinhasCasas(api);
  if (leitura.estado === "sem_sessao") throw redirect("/entrar");
  // Sem casa, conta de profissional ou servidor fora: o painel explica cada caso.
  const casa = leitura.estado === "ok" ? escolherCasa(leitura.casas, busca.get("casa")) : null;
  if (!casa) throw redirect(leitura.estado === "indisponivel" ? "/painel?falha=1" : "/painel");

  const agora = new Date();
  const [chamadas, painel, abertas] = await Promise.all([listarChamadas(api, busca.get("cursor")), lerPainel(api, casa.id, agora), lerAbertas(api)]);
  const aviso = busca.get("cancelada") === "1" ? t.cancelada : busca.get("publicada") === "1" ? t.publicada : null;
  if (chamadas.estado !== "ok") return { casa: { id: casa.id, nome: casa.nome }, estado: chamadas.estado, itens: [], proximoCursor: null, aviso };
  // A chamada não diz se a vaga dela ainda está sem ninguém: quem sabe é o painel. Sem ele, vale o estado da chamada, e a
  // busca confere a vaga de novo antes de deixar chamar.
  const semNinguem = painel.estado === "ok" ? new Set(vagasParaATela(painel.painel).filter((vaga) => vaga.soPorChamada).map((vaga) => vaga.id)) : null;
  // Quem parou de procurar não publica de novo a mesma vaga por aqui.
  const parou = new Set(painel.estado === "ok" ? vagasParaATela(painel.painel).filter((vaga) => vaga.buscaEncerrada).map((vaga) => vaga.id) : []);
  const jaOferecidas = new Set<string>();
  // Só há prova de quantas esperam resposta com as abertas inteiras ou com todas as chamadas numa página só.
  const abertasConferidas = Boolean(abertasLidas(abertas)?.completa) || (!busca.get("cursor") && !chamadas.proximoCursor);
  let naoConferidas = false;
  const conhecidas = juntarChamadas(abertasLidas(abertas), chamadas.itens);
  const cheia = (vagaId: string) => conhecidas.filter((chamada) => chamada.vaga_id === vagaId && chamada.estado === "aberta").length >= CHAMADAS_ABERTAS_POR_VAGA;
  const podeChamarOutra = ({ vaga_id, estado, inicio_em }: (typeof chamadas.itens)[number]) => {
    const pode = !jaOferecidas.has(vaga_id) && !cheia(vaga_id) && !parou.has(vaga_id) && aindaPodeChamar(inicio_em, agora) && (semNinguem ? semNinguem.has(vaga_id) : PODE_PUBLICAR.has(estado));
    if (!pode) return false;
    if (!abertasConferidas) {
      naoConferidas = true;
      return false;
    }
    jaOferecidas.add(vaga_id);
    return true;
  };
  // A leitura traz as chamadas de todas as casas da conta: a tela mostra as desta.
  const itens = chamadas.itens
    .filter((chamada) => chamada.estabelecimento_id === casa.id)
    .map((chamada) => ({
      id: chamada.id,
      vagaId: chamada.vaga_id,
      nome: chamada.outra_parte.nome,
      funcao: chamada.funcao.nome,
      periodo: formatarPeriodo(chamada.inicio_em, chamada.fim_em),
      valor: formatarValor(chamada.valor_centavos),
      estado: t.estado[chamada.estado],
      respondaAte: chamada.estado === "aberta" ? preencher(t.respondaAte, { quando: instante.format(new Date(chamada.expira_em)) }) : null,
      motivo: chamada.estado === "recusada" && chamada.motivo_recusa ? preencher(t.motivo, { motivo: t.motivos[chamada.motivo_recusa] }) : null,
      podeCancelar: chamada.estado === "aberta",
      podePublicar: PODE_PUBLICAR.has(chamada.estado) && !parou.has(chamada.vaga_id),
      podeChamarOutra: podeChamarOutra(chamada),
      // Uma chave por vaga nesta tela; o servidor também devolve a mesma vaga nova pela vaga direta.
      chave: crypto.randomUUID(),
    }));
  // Sem o painel ou sem as abertas, os botões de cada chamada saem de menos provas.
  const incompleta = painel.estado !== "ok" || !abertasLidas(abertas);
  return { casa: { id: casa.id, nome: casa.nome }, estado: "ok" as const, itens, proximoCursor: chamadas.proximoCursor, aviso, naoConferidas, incompleta, semRepetir: semRepetir(sessao).semRepetir };
}

export async function action({ request, context }: Route.ActionArgs): Promise<{ falha: Exclude<FalhaNaChamada, "sem_sessao"> }> {
  const sessao = exigirSessao(context);
  const envio = acompanharEnvio(apiDoUsuario(sessao));
  const api = envio.api;
  const formulario = await request.formData();
  const intencao = String(formulario.get("intencao") ?? "");
  const casaId = String(formulario.get("casa") ?? "");
  const feito =
    intencao === "cancelar"
      ? await cancelarChamada(api, String(formulario.get("chamada_id") ?? ""))
      : intencao === "publicar"
        ? await publicarParaTodos(api, String(formulario.get("vaga_id") ?? ""), String(formulario.get("chave") ?? ""))
        : ({ ok: false, motivo: "indisponivel" } as const);
  if (feito.ok) throw redirect(`/casa/chamadas?casa=${casaId}&${intencao === "cancelar" ? "cancelada" : "publicada"}=1`);
  if (feito.motivo === "sem_sessao") throw redirect("/entrar");
  return envio.comDuvida({ falha: feito.motivo });
}

const classeDoLink = "inline-flex min-h-11 items-center font-semibold underline underline-offset-4";
const classeDoSecundario = "min-h-11 self-start rounded-controle border border-borda px-4 font-semibold disabled:opacity-60";

/** Por que a lista não veio. Só a falha temporária ganha "Tentar de novo". */
const FRASE_DA_FALHA = {
  indisponivel: t.erros.carregar,
  conta_suspensa: t.erros.conta_suspensa,
  recurso_desligado: t.erros.recurso_desligado,
  perfil_incompativel: textos.contratante.painel.perfilProfissional,
} as const;

// TELA PROVISÓRIA: substituir pelo high-fi do Fabrício
type Botoes = { id: string; estado: string; podeChamarOutra: boolean; podePublicar: boolean };
type ChamadasLidas = { incompleta?: boolean; itens?: Botoes[] } | undefined;
/** Sem o painel ou sem as abertas, a chamada que segue no mesmo estado fica com os botões que tinha. */
function comOsBotoes(novo: unknown, antes: unknown) {
  const [lidas, ja] = [novo as ChamadasLidas, antes as ChamadasLidas];
  if (!lidas?.incompleta || !ja || ja.incompleta) return null;
  const anteriores = new Map(ja.itens?.map((item) => [item.id, item]));
  const itens = lidas.itens?.map((item) => {
    const antigo = anteriores.get(item.id);
    return antigo && antigo.estado === item.estado ? { ...item, podeChamarOutra: antigo.podeChamarOutra, podePublicar: antigo.podePublicar } : item;
  });
  return { ...lidas, incompleta: false, itens };
}

export default function ChamadasDaCasa({ loaderData, actionData }: Route.ComponentProps) {
  useSeAtualiza({ envio: actionData, remendar: comOsBotoes });
  const navegacao = useNavigation();
  const ocupado = navegacao.state !== "idle";
  const { casa, itens } = loaderData;
  const certa = semDuvida(actionData);
  const deste = (campo: string, valor: string) => navegacao.formData?.get(campo) === valor;
  return (
    <main className="mx-auto flex min-h-dvh max-w-xl flex-col gap-5 p-6">
      <Link to={`/painel?casa=${casa.id}`} className={classeDoLink}>
        {t.voltar}
      </Link>
      <p className="font-titulo text-xl font-bold">{casa.nome}</p>
      <h1 className="font-titulo text-3xl font-bold">{t.titulo}</h1>
      {loaderData.aviso && !actionData ? (
        <p role="status" className="font-semibold">
          {loaderData.aviso}
        </p>
      ) : null}
      <EnvioEmDuvida resposta={actionData} frase={duvidaNaCasa.chamadas} para="tela" avisos={["cancelada", "publicada"]} casa={casa.id} />
      {certa ? (
        <ErroGeral focar={certa}>
          <p>{t.erros[certa.falha]}</p>
          {certa.falha === "sem_endereco_ou_responsavel" ? (
            <Link to={`/painel/publicar?casa=${casa.id}`} className={classeDoLink}>
              {PUBLICAR_VAGA_NOVA}
            </Link>
          ) : null}
        </ErroGeral>
      ) : null}
      {loaderData.estado !== "ok" ? <p role="alert">{FRASE_DA_FALHA[loaderData.estado]}</p> : null}
      {loaderData.estado === "indisponivel" ? <TentarDeNovo /> : null}
      {loaderData.estado === "ok" && itens.length === 0 ? <p>{t.vazio}</p> : null}
      {loaderData.estado === "ok" && loaderData.naoConferidas ? <NaoDeuParaConferir frase={textos.contratante.painel.porChamada.naoConferidas} /> : null}

      <ul className="flex flex-col gap-3">
        {itens.map((item) => (
          <li key={item.id} className="flex flex-col gap-2 rounded-cartao border border-borda bg-superficie p-4">
            <p className="text-lg font-semibold">{item.nome}</p>
            <p className="first-letter:uppercase">
              {item.funcao} · {item.periodo} · {item.valor}
            </p>
            <p className="font-semibold">{item.estado}</p>
            {item.respondaAte ? <p className="text-tinta-suave">{item.respondaAte}</p> : null}
            {item.motivo ? <p className="text-tinta-suave">{item.motivo}</p> : null}
            {item.podeCancelar ? (
              <Form method="post" className="flex flex-col gap-1">
                <input type="hidden" name="casa" value={casa.id} />
                <input type="hidden" name="chamada_id" value={item.id} />
                <p id={`efeito-cancelar-${item.id}`} className="text-sm text-tinta-suave">
                  {t.efeitoDoCancelar}
                </p>
                <button type="submit" name="intencao" value="cancelar" disabled={ocupado} aria-describedby={`efeito-cancelar-${item.id}`} className={classeDoSecundario}>
                  {enviandoEste(navegacao, "cancelar") && deste("chamada_id", item.id) ? t.cancelando : t.cancelar}
                </button>
              </Form>
            ) : null}
            {item.podePublicar ? (
              <Form method="post" className="flex flex-col gap-1">
                <input type="hidden" name="casa" value={casa.id} />
                <input type="hidden" name="vaga_id" value={item.vagaId} />
                <input type="hidden" name="chave" value={item.chave} />
                <p id={`efeito-publicar-${item.id}`} className="text-sm text-tinta-suave">
                  {t.efeitoDoPublicar}
                </p>
                <button type="submit" name="intencao" value="publicar" disabled={ocupado} aria-describedby={`efeito-publicar-${item.id}`} className={classeDoSecundario}>
                  {enviandoEste(navegacao, "publicar") && deste("vaga_id", item.vagaId) ? t.publicando : t.publicar}
                </button>
              </Form>
            ) : null}
            {item.podeChamarOutra ? (
              <Link
                to={`/casa/busca?casa=${casa.id}&vaga=${item.vagaId}`}
                aria-label={preencher(t.chamarOutraPara, { vaga: `${item.funcao}, ${item.periodo}` })}
                className={classeDoLink}
              >
                {t.chamarOutra}
              </Link>
            ) : null}
          </li>
        ))}
      </ul>

      {loaderData.proximoCursor ? (
        <Link to={`/casa/chamadas?casa=${casa.id}&cursor=${encodeURIComponent(loaderData.proximoCursor)}`} className={classeDoLink}>
          {t.verMais}
        </Link>
      ) : null}
      {/* Daqui nasce uma vaga nova: por isso não se chama "Chamar outra pessoa". */}
      <Link to={`/casa/busca?casa=${casa.id}`} className={classeDoLink}>
        {textos.contratanteBusca.abrir}
      </Link>
    </main>
  );
}
