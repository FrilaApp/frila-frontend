/**
 * As perguntas de imagem íntima e de violência contra a mulher, dentro do formulário de denúncia. Quem mostra e esconde é
 * o CSS, pelo que está marcado: vale sem JavaScript. Onde o navegador não entende `:has`, tudo fica à vista. O formulário
 * precisa da classe `group/denuncia`.
 */
import { useState } from "react";

import type { PerguntasDaUrgente } from "../servidor/denuncia-urgente";
import { type DepoisDaUrgente, IDADES, MOTIVOS_URGENTES, PAPEIS, REPRESENTACOES } from "../servidor/profissional/moderacao";
import { denunciaUrgente as t } from "../textos/denuncia-urgente";
import { ErroDoCampo } from "./erro-de-formulario";

export type FaltaNaUrgente = "conteudo" | "papel" | "representacao";

/**
 * Quem abre um grupo é o botão marcado, pela sua marca `data-abre`. Sem `_` nela: dentro dos colchetes o Tailwind troca
 * `_` por espaço, o seletor sai inválido e o grupo nunca abre.
 */
const MARCAS: Partial<Record<string, string>> = {
  "motivo:conteudo_intimo": "intimo",
  "motivo:violencia_mulher": "violencia",
  "conteudo:recado_chamada": "recado",
  "papel_intimo:representante": "quem-intimo",
  "papel_violencia:representante": "quem-violencia",
  "papel:representante": "quem",
};
export const abreNaUrgente = (nome: string, valor: string) => MARCAS[`${nome}:${valor}`];

const ESCONDE = "supports-[selector(:has(*))]:hidden";
const NOS_DOIS = `flex flex-col gap-4 ${ESCONDE} group-has-[[data-abre=intimo]:checked]/denuncia:flex group-has-[[data-abre=violencia]:checked]/denuncia:flex`;
const NO_INTIMO = `flex flex-col gap-4 ${ESCONDE} group-has-[[data-abre=intimo]:checked]/denuncia:flex`;
const NA_VIOLENCIA = `flex flex-col gap-4 ${ESCONDE} group-has-[[data-abre=violencia]:checked]/denuncia:flex`;
const DO_REPRESENTANTE = {
  intimo: `flex flex-col gap-2 ${ESCONDE} group-has-[[data-abre=quem-intimo]:checked]/denuncia:flex`,
  violencia: `flex flex-col gap-2 ${ESCONDE} group-has-[[data-abre=quem-violencia]:checked]/denuncia:flex`,
};
const DE_POUCA_GENTE = `block ${ESCONDE} group-has-[[data-abre=recado]:checked]/denuncia:block`;

type Campos = Partial<Record<string, string>>;

export function Grupo<Valor extends string>({
  nome,
  titulo,
  ajuda,
  valores,
  rotulos,
  marcado,
  obrigatorio,
  erro,
  aoMarcar,
}: {
  nome: string;
  titulo: string;
  ajuda?: string;
  valores: readonly Valor[];
  rotulos: Record<Valor, string>;
  marcado?: string;
  obrigatorio?: boolean;
  erro?: string;
  aoMarcar?: (valor: Valor) => void;
}) {
  return (
    <fieldset className="flex flex-col gap-2" aria-describedby={[ajuda ? `ajuda-${nome}` : "", erro ? `erro-${nome}` : ""].join(" ").trim() || undefined}>
      <legend className="mb-2 font-semibold">{titulo}</legend>
      {ajuda ? (
        <p id={`ajuda-${nome}`} className="text-sm text-tinta-suave">
          {ajuda}
        </p>
      ) : null}
      {valores.map((valor) => (
        <label key={valor} className="flex min-h-12 items-center gap-3 rounded-controle border border-borda bg-superficie px-4">
          <input type="radio" name={nome} value={valor} data-abre={abreNaUrgente(nome, valor)} required={obrigatorio} defaultChecked={marcado === valor} onChange={aoMarcar ? () => aoMarcar(valor) : undefined} aria-invalid={erro ? true : undefined} className="size-5 shrink-0" />
          <span>{rotulos[valor]}</span>
        </label>
      ))}
      {erro ? <ErroDoCampo id={`erro-${nome}`}>{erro}</ErroDoCampo> : null}
    </fieldset>
  );
}

/** `motivo`: o marcado, quando o JavaScript sabe; é ele que torna uma resposta obrigatória no navegador. */
export function PerguntasUrgentes({ perguntas, motivo, campos = {}, faltam = [] }: { perguntas: PerguntasDaUrgente; motivo: string; campos?: Campos; faltam?: readonly FaltaNaUrgente[] }) {
  const [papel, marcarPapel] = useState({ intimo: campos.papel_intimo ?? "", violencia: campos.papel_violencia ?? "" });
  const intimo = motivo === "conteudo_intimo";
  const urgente = (MOTIVOS_URGENTES as readonly string[]).includes(motivo);
  const erro = (campo: FaltaNaUrgente) => (faltam.includes(campo) ? t.faltam[campo] : undefined);
  const representante = (qual: "intimo" | "violencia") => (
    <div className={DO_REPRESENTANTE[qual]}>
      <Grupo nome={`representacao_${qual}`} titulo={t.comoRepresenta} valores={REPRESENTACOES} rotulos={t.representacoes} marcado={campos[`representacao_${qual}`]} obrigatorio={(qual === "intimo" ? intimo : motivo === "violencia_mulher") && papel[qual] === "representante"} erro={erro("representacao")} />
    </div>
  );
  return (
    <div className={NOS_DOIS}>
      <Grupo nome="conteudo" titulo={t.oQue} valores={perguntas.opcoes} rotulos={t.conteudos} marcado={campos.conteudo} obrigatorio={urgente} erro={erro("conteudo")} />
      <div className={NO_INTIMO}>
        <Grupo nome="papel_intimo" titulo={t.quemE} valores={PAPEIS} rotulos={t.papeisNoIntimo} marcado={campos.papel_intimo} obrigatorio={intimo} erro={erro("papel")} aoMarcar={(valor) => marcarPapel((antes) => ({ ...antes, intimo: valor }))} />
        {representante("intimo")}
      </div>
      <div className={NA_VIOLENCIA}>
        <Grupo nome="papel_violencia" titulo={t.sobreVoce} valores={PAPEIS} rotulos={t.papeisNaViolencia} marcado={campos.papel_violencia} aoMarcar={(valor) => marcarPapel((antes) => ({ ...antes, violencia: valor }))} />
        {representante("violencia")}
      </div>
      <Grupo nome="parece_menor" titulo={t.idade} ajuda={t.ajudaDaIdade} valores={IDADES} rotulos={t.idades} marcado={campos.parece_menor} />
    </div>
  );
}

/** Antes do botão de enviar, e só com o recado marcado. */
export function AvisoDePoucaGente({ perguntas }: { perguntas: PerguntasDaUrgente }) {
  if (!perguntas.opcoes.includes("recado_chamada")) return null;
  return (
    <div className={NOS_DOIS}>
      <p className={`${DE_POUCA_GENTE} font-semibold`}>{t.poucaGente}</p>
    </div>
  );
}

/** O que a tela diz depois de enviar uma denúncia urgente. */
export function frasesDaUrgente(protocolo: string, { oculto, horas, menor }: DepoisDaUrgente): string[] {
  const preencher = (frase: string) => frase.replace("{protocolo}", protocolo).replace("{horas}", String(horas));
  if (menor) return [preencher(t.comSim).replace("{situacao}", oculto ? t.oConteudoSaiu : t.aEquipeJaSabe)];
  return [preencher(oculto ? t.saiuDoAr : t.aEquipeFoiAvisada), t.emPerigo];
}
