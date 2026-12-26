package br.com.frila.app

import br.com.frila.feature.perfil.RecorteQuadradoDaFoto

/** Lê a foto escolhida no seletor do sistema e devolve o JPEG pronto para subir. Fica atrás de uma interface para o teste do grafo trocar por um falso. */
fun interface PreparadorDaFotoDePerfil {
    suspend fun preparar(referencia: String): ByteArray

    /** Aplica o recorte quadrado 1:1 antes de gerar o JPEG (UdW2cdnZ); implementações de teste simples herdam o padrão centralizado. */
    suspend fun preparar(referencia: String, recorte: RecorteQuadradoDaFoto): ByteArray = preparar(referencia)
}
