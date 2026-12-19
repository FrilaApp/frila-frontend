/**
 * O JPEG da foto de perfil (contrato 0.2.54): sem EXIF, lado maior até 1600 px, até 5 MB. O navegador limpa com este
 * módulo depois do canvas (o Safari grava um bloco Exif mesmo em imagem nova, como o ImageIO do iPhone), e o Worker
 * confere com o mesmo leitor antes de enviar. Só bytes: roda nos dois lados.
 */
export const LADO_MAXIMO = 1600;
export const BYTES_MAXIMOS = 5 * 1024 * 1024;

export type ProblemaDoJpeg = "nao_e_jpeg" | "grande" | "metadados" | "dimensoes";

type Segmento = { marcador: number; inicio: number; fim: number };

/** Onde acabam os dados comprimidos de um scan: no próximo marcador (FF00, FFD0 a FFD7 e FFFF ainda são imagem). */
function fimDoScan(bytes: Uint8Array, inicio: number): number {
  for (let i = bytes.indexOf(0xff, inicio); i !== -1; i = bytes.indexOf(0xff, i + 1)) {
    const seguinte = bytes[i + 1];
    if (seguinte === undefined) return -1;
    if (seguinte !== 0x00 && seguinte !== 0xff && (seguinte < 0xd0 || seguinte > 0xd7)) return i;
  }
  return -1;
}

/** Os segmentos entre o SOI e o EOI (o scan vai junto do SOS), ou `null` se não for um JPEG inteiro. */
function lerSegmentos(bytes: Uint8Array): { segmentos: Segmento[]; fim: number } | null {
  if (bytes[0] !== 0xff || bytes[1] !== 0xd8) return null;
  const segmentos: Segmento[] = [];
  let posicao = 2;
  while (posicao + 1 < bytes.length) {
    if (bytes[posicao] !== 0xff) return null;
    const marcador = bytes[posicao + 1] ?? 0;
    if (marcador === 0xff) {
      posicao += 1;
      continue;
    }
    if (marcador === 0xd9) return { segmentos, fim: posicao + 2 };
    if (marcador === 0x00 || marcador === 0x01 || (marcador >= 0xd0 && marcador <= 0xd8)) return null;
    const tamanho = ((bytes[posicao + 2] ?? 0) << 8) | (bytes[posicao + 3] ?? 0);
    let fim = posicao + 2 + tamanho;
    if (tamanho < 2 || fim > bytes.length) return null;
    if (marcador === 0xda) fim = fimDoScan(bytes, fim);
    if (fim < 0) return null;
    segmentos.push({ marcador, inicio: posicao, fim });
    posicao = fim;
  }
  return null;
}

/** EXIF, XMP, IPTC e comentário. Ficam o JFIF (APP0), o perfil de cor (APP2) e o Adobe (APP14), como no iPhone. */
function ehMetadado(marcador: number): boolean {
  return marcador === 0xfe || (marcador >= 0xe1 && marcador <= 0xef && marcador !== 0xe2 && marcador !== 0xee);
}

/** Tira os metadados e o que vier depois do fim da imagem. O que não for JPEG volta como está (a conferência recusa). */
export function limparMetadados(bytes: Uint8Array): Uint8Array<ArrayBuffer> {
  const lido = lerSegmentos(bytes);
  if (!lido) return new Uint8Array(bytes);
  const partes = [
    bytes.subarray(0, 2),
    ...lido.segmentos.filter((s) => !ehMetadado(s.marcador)).map((s) => bytes.subarray(s.inicio, s.fim)),
    Uint8Array.of(0xff, 0xd9),
  ];
  const limpo = new Uint8Array(partes.reduce((soma, parte) => soma + parte.length, 0));
  let posicao = 0;
  for (const parte of partes) {
    limpo.set(parte, posicao);
    posicao += parte.length;
  }
  return limpo;
}

export function conferirJpeg(bytes: Uint8Array): ProblemaDoJpeg | null {
  if (bytes.length > BYTES_MAXIMOS) return "grande";
  const lido = lerSegmentos(bytes);
  if (!lido) return "nao_e_jpeg";
  if (lido.fim !== bytes.length || lido.segmentos.some((s) => ehMetadado(s.marcador))) return "metadados";
  // SOF0 a SOF15, menos DHT (C4), JPG (C8) e DAC (CC): é onde estão altura e largura.
  const quadro = lido.segmentos.find((s) => s.marcador >= 0xc0 && s.marcador <= 0xcf && ![0xc4, 0xc8, 0xcc].includes(s.marcador));
  if (!quadro || !lido.segmentos.some((s) => s.marcador === 0xda)) return "nao_e_jpeg";
  const doisBytes = (deslocamento: number) => ((bytes[quadro.inicio + deslocamento] ?? 0) << 8) | (bytes[quadro.inicio + deslocamento + 1] ?? 0);
  const altura = doisBytes(5);
  const largura = doisBytes(7);
  if (altura === 0 || largura === 0) return "nao_e_jpeg";
  return Math.max(altura, largura) > LADO_MAXIMO ? "dimensoes" : null;
}

/** Reduz mantendo a proporção até o lado maior caber em 1600 px; nunca amplia e nunca devolve zero. */
export function medidasFinais(largura: number, altura: number): { largura: number; altura: number } {
  const escala = Math.min(1, LADO_MAXIMO / Math.max(largura, altura));
  return { largura: Math.max(1, Math.round(largura * escala)), altura: Math.max(1, Math.round(altura * escala)) };
}
