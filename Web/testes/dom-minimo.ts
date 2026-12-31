/**
 * DOM mínimo, só o que o React usa para montar e atualizar uma tela, para rodar efeitos de verdade sem dependência nova.
 * Não serve para conferir estilo, foco real nem eventos de clique.
 */
export class No extends EventTarget {
  parentNode: No | null = null;
  childNodes: No[] = [];
  namespaceURI = "http://www.w3.org/1999/xhtml";
  style = {};
  atributos = new Map<string, string>();
  constructor(
    readonly ownerDocument: unknown,
    readonly nodeType: number,
    readonly nodeName: string,
    public nodeValue = "",
  ) {
    super();
  }
  get tagName() {
    return this.nodeName;
  }
  get firstChild(): No | null {
    return this.childNodes[0] ?? null;
  }
  get lastChild(): No | null {
    return this.childNodes.at(-1) ?? null;
  }
  get nextSibling(): No | null {
    return this.parentNode?.childNodes[this.parentNode.childNodes.indexOf(this) + 1] ?? null;
  }
  get textContent(): string {
    return this.nodeType === 3 ? this.nodeValue : this.childNodes.map((filho) => filho.textContent).join("");
  }
  set textContent(texto: string) {
    if (this.nodeType === 3) this.nodeValue = texto;
    else this.childNodes = texto ? [Object.assign(new No(this.ownerDocument, 3, "#text", texto), { parentNode: this })] : [];
  }
  insertBefore(filho: No, antes: No | null) {
    filho.parentNode?.removeChild(filho);
    this.childNodes.splice(antes ? this.childNodes.indexOf(antes) : this.childNodes.length, 0, filho);
    filho.parentNode = this;
    return filho;
  }
  appendChild(filho: No) {
    return this.insertBefore(filho, null);
  }
  removeChild(filho: No) {
    this.childNodes = this.childNodes.filter((outro) => outro !== filho);
    filho.parentNode = null;
    return filho;
  }
  contains(no: No | null): boolean {
    return no === this || (no?.parentNode ? this.contains(no.parentNode) : false);
  }
  setAttribute(nome: string, valor: string) {
    this.atributos.set(nome, String(valor));
  }
  removeAttribute(nome: string) {
    this.atributos.delete(nome);
  }
  hasAttribute(nome: string) {
    return this.atributos.has(nome);
  }
  getAttribute(nome: string) {
    return this.atributos.get(nome) ?? null;
  }
  focus() {}
  scrollIntoView() {}
  /** O `reset` de um formulário (a tela da foto o chama ao mostrar o aviso). */
  reset() {}
  /** O que o React lê de um `<select>`. Como no navegador, o `value` da opção é o do atributo. */
  get options(): No[] {
    return this.todos("OPTION").map((opcao) => Object.assign(opcao, { value: opcao.getAttribute("value") ?? opcao.textContent }));
  }
  /** Só `[atributo="valor"]`, com `:not(#id)` opcional: o primeiro na ordem da página. */
  querySelector(seletor: string): No | null {
    // Um seletor de atributo ou uma lista deles: como no navegador, vence quem vier primeiro na página.
    const partes = seletor.split(/,\s*/).map((parte) => {
      const [, atributo = "", valor, fora] = /^\[([\w-]+)="([^"]*)"\](?::not\(#([\w-]+)\))?$/.exec(parte) ?? [];
      if (!atributo) throw new Error(`seletor que o DOM mínimo não conhece: ${parte}`);
      return { atributo, valor, fora };
    });
    for (const filho of this.childNodes) {
      if (partes.some(({ atributo, valor, fora }) => filho.getAttribute(atributo) === valor && (!fora || filho.getAttribute("id") !== fora))) return filho;
      const dentro = filho.querySelector(seletor);
      if (dentro) return dentro;
    }
    return null;
  }
  todos(nome: string): No[] {
    return this.childNodes.flatMap((filho) => [...(filho.nodeName === nome ? [filho] : []), ...filho.todos(nome)]);
  }
}

/** `document` e `window` de mentira. `aba` diz se a página está à vista e com foco; `assign` é a saída do site. */
export function criarJanela(endereco: string, assign: (destino: string) => void) {
  const aba = { comFoco: true, visivel: true };
  const documento: No = new No(null, 9, "#document");
  const criar = (nome: string) => new No(documento, 1, nome.toUpperCase());
  const corpo = criar("body");
  Object.assign(documento, {
    documentElement: criar("html"),
    body: corpo,
    activeElement: corpo,
    createElement: criar,
    createElementNS: (_espaco: string, nome: string) => criar(nome),
    createTextNode: (texto: string) => new No(documento, 3, "#text", texto),
    hasFocus: () => aba.comFoco,
    getElementById: (id: string) => corpo.querySelector(`[id="${id}"]`),
  });
  Object.defineProperty(documento, "visibilityState", { get: () => (aba.visivel ? "visible" : "hidden") });
  const url = new URL(endereco);
  const janela = Object.assign(new EventTarget(), {
    document: documento,
    location: { href: url.href, origin: url.origin, pathname: url.pathname, hash: url.hash, assign },
    HTMLIFrameElement: class extends No {},
    getSelection: () => null,
  });
  Object.assign(documento, { defaultView: janela });
  const focar = (tem: boolean) => {
    aba.comFoco = tem;
    janela.dispatchEvent(new Event(tem ? "focus" : "blur"));
  };
  return { janela, documento, corpo, aba, focar };
}

/** O `FormData` de um formulário do DOM mínimo, nos `input`: para a tela que lê o próprio formulário. */
export class FormDoDom extends FormData {
  constructor(formulario?: unknown) {
    super();
    if (!(formulario instanceof No)) return;
    for (const no of formulario.todos("INPUT")) {
      const campo = no as No & { value?: string; checked?: boolean; name?: string; type?: string };
      const nome = no.getAttribute("name") ?? campo.name;
      const tipo = no.getAttribute("type") ?? campo.type;
      if (nome && !((tipo === "radio" || tipo === "checkbox") && !campo.checked)) this.append(nome, String(campo.value ?? ""));
    }
  }
}
