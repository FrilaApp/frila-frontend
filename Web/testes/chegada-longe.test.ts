/** Longe do local, a chegada não sai sem a pessoa saber: é o que o iPhone e o Android fazem. Posições sintéticas. */
import { isValidElement, type ReactElement, type ReactNode } from "react";
import { afterEach, beforeEach, expect, it, vi } from "vitest";

const tela = vi.hoisted(() => ({ leitura: false as boolean | number, enviar: vi.fn(async () => {}), campo: { current: { value: "" } } }));
vi.mock("react", async (original) => ({
  ...(await original<typeof import("react")>()),
  useRef: () => tela.campo,
  useState: () => [tela.leitura, (valor: boolean | number) => void (tela.leitura = valor)],
}));
vi.mock("react-router", async (original) => ({ ...(await original<typeof import("react-router")>()), Form: "form", useSubmit: () => tela.enviar }));
import { FormularioDePresenca, type LongeDoLocal } from "../app/rotas/profissional/localizacao";

const CASA = { latitude: -15.79, longitude: -47.88 };
const PRIMEIRA: LongeDoLocal = { limiteM: 200, aviso: "Você está a {metros} m.", assimMesmo: "Registrar assim mesmo" };
const DE_NOVO: LongeDoLocal = { limiteM: 50, aviso: "Chegue mais perto ({metros} m)." };
const formulario = { nome: "o formulário" };

type Elemento = ReactElement<{ children?: ReactNode; role?: string; onClick?: (evento: unknown) => void; onSubmit?: (evento: unknown) => void }>;
const montar = (longe?: LongeDoLocal) => FormularioDePresenca({ destino: CASA, textoLendo: "Lendo", longe }) as Elemento;
const todos = (no: ReactNode): Elemento[] => (Array.isArray(no) ? no.flatMap(todos) : isValidElement(no) ? [no as Elemento, ...todos((no as Elemento).props.children)] : []);
const texto = (no: ReactNode): string => (Array.isArray(no) ? no.map(texto).join("") : isValidElement(no) ? texto((no as Elemento).props.children) : typeof no === "string" ? no : "");
const aviso = (longe?: LongeDoLocal) => texto(todos(montar(longe)).find((no) => no.props.role === "alert"));

/** Toca no botão com a pessoa a tantos metros ao norte da casa. */
async function tocar(metros: number | null, longe?: LongeDoLocal) {
  vi.stubGlobal("navigator", {
    geolocation: {
      getCurrentPosition: (ok: (posicao: unknown) => void, falhou: () => void) =>
        metros === null ? falhou() : ok({ coords: { latitude: CASA.latitude + metros / 111_195, longitude: CASA.longitude } }),
    },
  });
  montar(longe).props.onSubmit?.({ currentTarget: formulario, preventDefault: vi.fn() });
  await new Promise((seguir) => setTimeout(seguir));
}

beforeEach(() => {
  tela.leitura = false;
  tela.campo.current.value = "";
  tela.enviar.mockClear();
});
afterEach(() => vi.unstubAllGlobals());

it("a mais de 200 m nada sai: a tela diz a distância e deixa a pessoa escolher", async () => {
  await tocar(5700, PRIMEIRA);
  expect(tela.enviar).not.toHaveBeenCalled();
  expect(tela.campo.current.value).toBe("");
  expect(aviso(PRIMEIRA)).toContain("Você está a 5.700 m.");

  todos(montar(PRIMEIRA)).find((no) => no.props.onClick)?.props.onClick?.({ currentTarget: { form: formulario } });
  await new Promise((seguir) => setTimeout(seguir));
  expect(tela.enviar).toHaveBeenCalledExactlyOnceWith(formulario);
  expect(tela.campo.current.value).toBe("5700");
  expect(aviso(PRIMEIRA)).toBe("");
});

it("até 200 m, ou sem conseguir a posição, sai no mesmo toque, como antes", async () => {
  await tocar(200, PRIMEIRA);
  expect(tela.campo.current.value).toBe("200");
  await tocar(null, PRIMEIRA);
  expect(tela.campo.current.value).toBe("");
  expect(tela.enviar).toHaveBeenCalledTimes(2);
  expect(aviso(PRIMEIRA)).toBe("");
});

it("tocar de novo já perto do local limpa o aviso e envia", async () => {
  await tocar(5700, PRIMEIRA);
  await tocar(20, PRIMEIRA);
  expect(tela.enviar).toHaveBeenCalledOnce();
  expect(tela.campo.current.value).toBe("20");
  expect(aviso(PRIMEIRA)).toBe("");
});

it("registrar de novo, longe: não sai e não oferece enviar, para não trocar a chegada boa por uma pior", async () => {
  await tocar(60, DE_NOVO);
  expect(tela.enviar).not.toHaveBeenCalled();
  expect(aviso(DE_NOVO)).toBe("Chegue mais perto (60 m).");
  expect(todos(montar(DE_NOVO)).some((no) => no.props.onClick)).toBe(false);
});

it("código e saída não têm limite na tela: quem decide é o servidor", async () => {
  await tocar(5700);
  expect(tela.enviar).toHaveBeenCalledOnce();
});
