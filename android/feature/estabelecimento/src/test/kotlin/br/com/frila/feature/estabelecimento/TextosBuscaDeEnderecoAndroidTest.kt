package br.com.frila.feature.estabelecimento

import org.junit.Assert.assertEquals
import org.junit.Test

/** Textos próprios do Android (sem equivalente no iOS): a redação fica fixada aqui, não só nas constantes. */
class TextosBuscaDeEnderecoAndroidTest {

    @Test
    fun `os textos da busca de endereco sao os fixados`() {
        assertEquals("Buscando…", TextosCadastroEstabelecimento.BUSCANDO_ENDERECO)
        assertEquals("Endereços encontrados", TextosCadastroEstabelecimento.ENDERECOS_ENCONTRADOS)
        assertEquals("Não encontramos esse endereço. Confira o texto e busque de novo.", TextosCadastroEstabelecimento.ENDERECO_SEM_RESULTADO)
        assertEquals("Não foi possível buscar o endereço agora. Tente de novo em instantes.", TextosCadastroEstabelecimento.ENDERECO_ERRO_DA_BUSCA)
        assertEquals("Este aparelho não faz busca de endereço. Informe a latitude e a longitude abaixo.", TextosCadastroEstabelecimento.ENDERECO_BUSCA_INDISPONIVEL)
        assertEquals("Toque em \"Buscar endereço\" e escolha o endereço na lista.", TextosCadastroEstabelecimento.ENDERECO_ESCOLHER_NA_BUSCA)
        assertEquals("Meu endereço não aparece na busca", TextosCadastroEstabelecimento.ENDERECO_FORA_DA_BUSCA)
        assertEquals("Ponto ainda não marcado. Ele sai do endereço que você escolher na busca.", TextosCadastroEstabelecimento.PONTO_NAO_MARCADO)
        assertEquals("Ponto marcado em: %s", TextosCadastroEstabelecimento.PONTO_MARCADO)
    }
}
