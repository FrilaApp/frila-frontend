/** Longe do local ou sem posição confiável, a chegada não sai sem a pessoa escolher, como no iPhone e no Android. Posições sintéticas. */
import { isValidElement, type ReactElement, type ReactNode } from "react";
import { afterEach, beforeEach, expect, it, vi } from "vitest";

const tela = vi.hoisted(() => ({ leitura: false as unknown, enviar: vi.fn(async () => {}), campo: { current: { value: "" } }, lendo: { current: undefined as unknown }, focada: { current: false as unknown }, aoSair: [] as Array<() => void>, navegacao: { state: "idle" } as { state: string; formData?: FormData } }));
vi.mock("react", async (original) => ({
  ...(await original<typeof import("react")>()),
  useRef: (inicial: unknown) => (inicial === null ? tela.campo : inicial === false ? tela.focada : tela.lendo),
  // Roda na hora, como se a tela acabasse de aparecer; o que cada efeito devolve é o que roda ao sair dela.
  useEffect: (efeito: () => unknown) => {
    const sair = efeito();
    if (typeof sair === "function") tela.aoSair.push(sair as () => void);
  },
  useState: () => [tela.leitura, (valor: unknown) => void (tela.leitura = valor)],
}));
vi.mock("react-router", async (original) => ({ ...(await original<typeof import("react-router")>()), Form: "form", useSubmit: () => tela.enviar, useNavigation: () => tela.navegacao }));
import { ErroGeral } from "../app/componentes/erro-de-formulario";
import { FormularioDePresenca, type ExigePosicao } from "../app/rotas/profissional/localizacao";
import { profissionalTurno } from "../app/textos/profissional-turno";

const CASA = { latitude: -15.79, longitude: -47.88 };
const avisos = { permissao: "sem permissão", sem_sinal: "sem sinal", imprecisa: "sinal fraco", sem_endereco: "sem endereço" };
const aviseQueEstaLonge = "Você está a {metros} m.";
const PRIMEIRA: ExigePosicao = { avisos, longe: { limiteM: 200, aviso: aviseQueEstaLonge }, semLocalizacao: "Registrar sem localização" };
const DE_NOVO: ExigePosicao = { avisos, longe: { limiteM: 50, aviso: aviseQueEstaLonge } };
const SAIDA: ExigePosicao = { avisos, semLocalizacao: "Registrar saída sem localização" };
const formulario = { nome: "o formulário" };
const botao = { nome: "o botão de registrar sem localização" };

type Elemento = ReactElement<{ children?: ReactNode; role?: string; onClick?: (evento: unknown) => void; onSubmit?: (evento: unknown) => void }>;
const montar = (exigePosicao?: ExigePosicao, destino: typeof CASA | null = CASA) => FormularioDePresenca({ destino, textoLendo: "Lendo", textoCancelar: "Cancelar", exigePosicao }) as Elemento;
const todos = (no: ReactNode): Elemento[] => (Array.isArray(no) ? no.flatMap(todos) : isValidElement(no) ? [no as Elemento, ...todos((no as Elemento).props.children)] : []);
const texto = (no: ReactNode): string => (Array.isArray(no) ? no.map(texto).join("") : isValidElement(no) ? texto((no as Elemento).props.children) : typeof no === "string" ? no : "");
const aviso = (exigePosicao?: ExigePosicao) => texto(todos(montar(exigePosicao)).find((no) => no.type === ErroGeral));
const botaoSemLocalizacao = (exigePosicao?: ExigePosicao) => todos(montar(exigePosicao)).find((no) => no.props.onClick);
const cancelar = (exigePosicao?: ExigePosicao) => todos(montar(exigePosicao)).find((no) => no.props.onClick && texto(no) === "Cancelar");
const respirar = () => vi.advanceTimersByTimeAsync(1);

type Leitura = { metros: number; erro?: number };
const posicao = ({ metros, erro = 20 }: Leitura) => ({ coords: { latitude: CASA.latitude + metros / 111_195, longitude: CASA.longitude, accuracy: erro } });
const pararDeLer = vi.fn();
/** O navegador: a primeira leitura (ou o código da falha; `null` não responde) e, se ela vier ruim, as que chegam depois. */
function navegador(primeira: Leitura | number | null, ...seguintes: Leitura[]) {
  vi.stubGlobal("navigator", {
    geolocation: {
      getCurrentPosition: (ok: (p: unknown) => void, falhou: (e: unknown) => void) => {
        if (typeof primeira === "number") falhou({ code: primeira });
        else if (primeira) ok(posicao(primeira));
      },
      watchPosition: (ok: (p: unknown) => void) => {
        seguintes.forEach((leitura, i) => setTimeout(() => ok(posicao(leitura)), 1000 * (i + 1)));
        return 7;
      },
      clearWatch: pararDeLer,
    },
  });
}
async function tocar(exigePosicao?: ExigePosicao, destino: typeof CASA | null = CASA) {
  const preventDefault = vi.fn();
  montar(exigePosicao, destino).props.onSubmit?.({ currentTarget: formulario, preventDefault });
  await respirar();
  return preventDefault;
}

beforeEach(() => {
  vi.useFakeTimers();
  tela.leitura = false;
  tela.campo.current.value = "";
  tela.lendo.current = undefined;
  tela.focada.current = false;
  tela.aoSair = [];
  tela.navegacao = { state: "idle" };
  tela.enviar.mockClear();
  pararDeLer.mockClear();
});
afterEach(() => {
  vi.useRealTimers();
  vi.unstubAllGlobals();
});

it("a mais de 200 m nada sai: a tela diz a distância, e quem escolhe registrar vai SEM a distância", async () => {
  navegador({ metros: 5700 });
  await tocar(PRIMEIRA);
  expect(tela.enviar).not.toHaveBeenCalled();
  expect(tela.campo.current.value).toBe("");
  expect(aviso(PRIMEIRA)).toContain("Você está a 5.700 m.");

  const preventDefault = vi.fn();
  botaoSemLocalizacao(PRIMEIRA)?.props.onClick?.({ currentTarget: botao, preventDefault });
  // É um botão de envio: sem barrar o clique, o formulário sairia também pelo caminho que lê a localização.
  expect(preventDefault).toHaveBeenCalledOnce();
  await respirar();
  // O botão vai junto: é o valor dele que diz ao servidor que a pessoa escolheu.
  expect(tela.enviar).toHaveBeenCalledExactlyOnceWith(botao);
  expect(tela.campo.current.value).toBe("");
  expect(aviso(PRIMEIRA)).toBe("");
});

it("até 200 m, com leitura boa, sai no mesmo toque", async () => {
  navegador({ metros: 200, erro: 100 });
  await tocar(PRIMEIRA);
  expect(tela.enviar).toHaveBeenCalledOnce();
  expect(tela.campo.current.value).toBe("200");
  expect(aviso(PRIMEIRA)).toBe("");
});

it.each([
  ["permissão negada", 1, "sem permissão"],
  ["posição indisponível", 2, "sem sinal"],
  ["prazo do navegador", 3, "sem sinal"],
])("%s: nada sai, a tela diz o motivo e oferece registrar sem localização", async (_caso, codigo, frase) => {
  navegador(codigo);
  await tocar(PRIMEIRA);
  expect(tela.enviar).not.toHaveBeenCalled();
  expect(aviso(PRIMEIRA)).toContain(frase);
  expect(botaoSemLocalizacao(PRIMEIRA)).toBeDefined();
});

it("pedido de permissão aberto por mais de 10 segundos: nada sai, e a resposta que chega depois não envia nada", async () => {
  let responder: (p: unknown) => void = () => {};
  vi.stubGlobal("navigator", { geolocation: { getCurrentPosition: (ok: typeof responder) => void (responder = ok) } });
  await tocar(PRIMEIRA);
  await vi.advanceTimersByTimeAsync(10_000);
  expect(aviso(PRIMEIRA)).toContain("sem sinal");
  responder(posicao({ metros: 10 }));
  await respirar();
  expect(tela.enviar).not.toHaveBeenCalled();
});

it("navegador sem localização, ou vaga sem endereço: também pergunta antes", async () => {
  vi.stubGlobal("navigator", {});
  await tocar(PRIMEIRA);
  expect(aviso(PRIMEIRA)).toContain("sem sinal");
  const barrou = await tocar(PRIMEIRA, null);
  expect(barrou).toHaveBeenCalled();
  expect(aviso(PRIMEIRA)).toContain("sem endereço");
  expect(tela.enviar).not.toHaveBeenCalled();
});

it("leitura com erro acima de 100 m espera uma melhor, e para de ler quando ela chega", async () => {
  navegador({ metros: 3000, erro: 2500 }, { metros: 900, erro: 800 }, { metros: 30, erro: 15 });
  await tocar(PRIMEIRA);
  expect(tela.enviar).not.toHaveBeenCalled();
  await vi.advanceTimersByTimeAsync(3000);
  expect(tela.campo.current.value).toBe("30");
  expect(tela.enviar).toHaveBeenCalledOnce();
  expect(pararDeLer).toHaveBeenCalledWith(7);
});

it("se nenhuma leitura boa vier em 10 segundos, a tela fala do sinal, e não de uma distância", async () => {
  for (const exigePosicao of [PRIMEIRA, DE_NOVO]) {
    navegador({ metros: 3000, erro: 2500 });
    await tocar(exigePosicao);
    await vi.advanceTimersByTimeAsync(10_000);
    expect(aviso(exigePosicao)).toContain("sinal fraco");
    expect(aviso(exigePosicao)).not.toMatch(/\d/);
  }
  expect(tela.enviar).not.toHaveBeenCalled();
  expect(pararDeLer).toHaveBeenCalledTimes(2);
});

it("registrar de novo, longe ou sem posição: não sai e não oferece enviar, para não trocar a chegada boa por uma pior", async () => {
  navegador({ metros: 60 });
  await tocar(DE_NOVO);
  expect(aviso(DE_NOVO)).toBe("Você está a 60 m.");
  navegador(1);
  await tocar(DE_NOVO);
  expect(aviso(DE_NOVO)).toBe("sem permissão");
  expect(tela.enviar).not.toHaveBeenCalled();
  expect(botaoSemLocalizacao(DE_NOVO)).toBeUndefined();
});

it("saída: de longe sai no mesmo toque, com a distância; sem posição, pergunta antes e vai sem ela", async () => {
  navegador({ metros: 5700 });
  await tocar(SAIDA);
  expect(tela.campo.current.value).toBe("5700");
  expect(tela.enviar).toHaveBeenCalledOnce();
  navegador(1);
  await tocar(SAIDA);
  expect(tela.enviar).toHaveBeenCalledOnce();
  expect(aviso(SAIDA)).toContain("sem permissão");
  const preventDefault = vi.fn();
  botaoSemLocalizacao(SAIDA)?.props.onClick?.({ currentTarget: botao, preventDefault });
  expect(preventDefault).toHaveBeenCalledOnce();
  await respirar();
  expect(tela.enviar).toHaveBeenCalledTimes(2);
  expect(tela.campo.current.value).toBe("");
});

it("o código da casa sai no mesmo toque, e a leitura ruim vai como sem posição: quem decide é o servidor", async () => {
  navegador({ metros: 5700 });
  await tocar();
  expect(tela.campo.current.value).toBe("5700");
  navegador({ metros: 40, erro: 900 });
  await tocar();
  await vi.advanceTimersByTimeAsync(10_000);
  expect(tela.campo.current.value).toBe("");
  expect(tela.enviar).toHaveBeenCalledTimes(2);
});

it("cancelar a espera: para de ler, nada sai, e o foco volta ao botão do envio", async () => {
  const foco = vi.fn();
  const focoErrado = vi.fn();
  // O formulário com os dois botões de envio, o "sem localização" (com `name`) primeiro, como na página.
  const querySelector = (seletor: string) => [{ name: "sem_localizacao", focus: focoErrado }, { name: "", focus: foco }].find(({ name }) => !(name && seletor.includes(":not([name])")));
  for (const exigePosicao of [PRIMEIRA, DE_NOVO, SAIDA, undefined]) {
    navegador({ metros: 3000, erro: 2500 }, { metros: 30, erro: 15 });
    expect(cancelar(exigePosicao)).toBeUndefined();
    await tocar(exigePosicao);
    cancelar(exigePosicao)?.props.onClick?.({ currentTarget: { form: { querySelector } } });
    await vi.advanceTimersByTimeAsync(10_000);
    expect(aviso(exigePosicao)).toBe("");
    expect(texto(montar(exigePosicao))).not.toContain("Lendo");
  }
  expect(tela.enviar).not.toHaveBeenCalled();
  expect(pararDeLer).toHaveBeenCalledTimes(4);
  expect(foco).toHaveBeenCalledTimes(4);
  expect(focoErrado).not.toHaveBeenCalled();
});

it("com a leitura pronta e o envio a caminho, não há mais o que cancelar", async () => {
  let terminar: () => void = () => {};
  tela.enviar.mockImplementationOnce(() => new Promise<void>((resolver) => void (terminar = resolver)));
  navegador({ metros: 30 });
  await tocar(PRIMEIRA);
  expect(tela.enviar).toHaveBeenCalledOnce();
  expect(cancelar(PRIMEIRA)).toBeUndefined();
  expect(texto(montar(PRIMEIRA))).not.toContain("Lendo");
  terminar();
  await respirar();
});

it.each([
  ["saiu da tela", () => tela.aoSair.forEach((sair) => sair())],
  ["tocou num link, e a tela nova ainda carrega", () => void (tela.navegacao = { state: "loading" })],
])("%s com a leitura em curso: a posição boa que chega depois não envia nada", async (_caso, sair) => {
  navegador({ metros: 3000, erro: 2500 }, { metros: 30, erro: 15 });
  await tocar(PRIMEIRA);
  sair();
  montar(PRIMEIRA);
  await vi.advanceTimersByTimeAsync(10_000);
  expect(tela.enviar).not.toHaveBeenCalled();
  expect(pararDeLer).toHaveBeenCalledWith(7);
});

it("outro formulário da tela enviando (Estou a caminho) não cancela a leitura", async () => {
  navegador({ metros: 3000, erro: 2500 }, { metros: 30, erro: 15 });
  await tocar(PRIMEIRA);
  tela.navegacao = { state: "loading", formData: new FormData() };
  montar(PRIMEIRA);
  await vi.advanceTimersByTimeAsync(1000);
  expect(tela.enviar).toHaveBeenCalledOnce();
});

it("código recusado por falta de posição: a tela não afirma a causa, que pode ser permissão, sinal, vaga sem ponto ou falta de JavaScript", () => {
  const frase = profissionalTurno.presenca.sem_localizacao;
  expect(frase).toContain("Não deu para conferir a sua posição");
  expect(frase).not.toMatch(/está sem permissão|sinal fraco|libere/i);
  expect(frase).toContain("peça à casa para confirmar a sua presença");
});

it("recusa do código: o foco vai ao campo uma vez por resposta, e só depois de o formulário destravar", () => {
  const campo = { focus: vi.fn(), scrollIntoView: vi.fn() };
  vi.stubGlobal("document", { getElementById: (id: string) => (id === "codigo" ? campo : null) });
  const comRecusa = (resposta: object) => FormularioDePresenca({ destino: CASA, textoLendo: "Lendo", textoCancelar: "Cancelar", focoNaRecusa: { resposta, campo: "codigo" } });
  const primeira = {};
  tela.leitura = "enviando";
  comRecusa(primeira);
  expect(campo.focus).not.toHaveBeenCalled();
  tela.leitura = false;
  comRecusa(primeira);
  comRecusa(primeira);
  expect(campo.focus).toHaveBeenCalledOnce();
  // Uma segunda recusa igual é outra resposta.
  comRecusa({});
  expect(campo.focus).toHaveBeenCalledTimes(2);
});

it("todo aviso diz que nada foi enviado e dá a saída de quem já está no local", () => {
  const { chegadaNaoEnviada, novaChegadaNaoEnviada, saidaNaoEnviada, registrarSemLocalizacao } = profissionalTurno;
  for (const frase of Object.values(chegadaNaoEnviada)) {
    expect(frase).toContain("a chegada não foi enviada");
    expect(frase).toMatch(/sem localização: ela fica pendente até a casa confirmar/);
  }
  for (const frase of Object.values(novaChegadaNaoEnviada)) {
    expect(frase).toContain("a chegada não foi enviada");
    expect(frase).toContain("peça à casa para confirmar a sua presença");
    // Quem a casa já confirmou, com a tela parada, também cai aqui.
    expect(frase).toMatch(/recarregue a página para ver se ela já confirmou\.$/);
  }
  for (const frase of Object.values(saidaNaoEnviada)) expect(frase).toMatch(/a saída não foi enviada.*registrar a saída sem localização/);
  // Sem o endereço, recarregar pode trazê-lo: quem ainda não foi confirmado precisa saber disso.
  expect(novaChegadaNaoEnviada.sem_endereco).toContain("Recarregue a página e tente de novo.");
  // Depois do fim do turno o servidor pode não mandar mais o endereço: recarregar não o traz de volta.
  expect(saidaNaoEnviada.sem_endereco).not.toMatch(/recarregue|tente de novo/i);
  expect(registrarSemLocalizacao).toBe("Registrar sem localização");
});
