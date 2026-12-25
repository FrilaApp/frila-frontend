/**
 * Só no navegador: transforma a imagem escolhida no JPEG que sobe. O canvas redesenha os pixels (já na orientação
 * certa), sem a localização nem os dados do aparelho; o que ainda sobrar de metadado sai em `limparMetadados`.
 * Não usa `<img>` com `blob:`, que a CSP barra.
 */
import { BYTES_MAXIMOS, limparMetadados, medidasFinais } from "./jpeg";

const QUALIDADES = [0.85, 0.7, 0.5];
const PRAZO_MS = 30_000;

async function preparar(arquivo: Blob): Promise<Blob> {
  // Lança quando o arquivo não é uma imagem que o navegador abre.
  const imagem = await createImageBitmap(arquivo, { imageOrientation: "from-image" });
  try {
    const { largura, altura } = medidasFinais(imagem.width, imagem.height);
    const tela = document.createElement("canvas");
    tela.width = largura;
    tela.height = altura;
    const contexto = tela.getContext("2d");
    if (!contexto) throw new Error("sem canvas");
    // O JPEG não tem transparência: o fundo do PNG vira branco, não preto.
    contexto.fillStyle = "#ffffff";
    contexto.fillRect(0, 0, largura, altura);
    contexto.imageSmoothingQuality = "high";
    contexto.drawImage(imagem, 0, 0, largura, altura);
    for (const qualidade of QUALIDADES) {
      const jpeg = await new Promise<Blob | null>((resolver) => tela.toBlob(resolver, "image/jpeg", qualidade));
      if (!jpeg) break;
      const limpo = limparMetadados(new Uint8Array(await jpeg.arrayBuffer()));
      if (limpo.length <= BYTES_MAXIMOS) return new Blob([limpo], { type: "image/jpeg" });
    }
    throw new Error("não coube");
  } finally {
    imagem.close();
  }
}

/** Com prazo: uma imagem que o navegador não termina de abrir não deixa a tela presa em "preparando". */
export function prepararFoto(arquivo: Blob): Promise<Blob> {
  return new Promise((resolver, recusar) => {
    const prazo = setTimeout(() => recusar(new Error("prazo")), PRAZO_MS);
    preparar(arquivo)
      .then(resolver, recusar)
      .finally(() => clearTimeout(prazo));
  });
}
