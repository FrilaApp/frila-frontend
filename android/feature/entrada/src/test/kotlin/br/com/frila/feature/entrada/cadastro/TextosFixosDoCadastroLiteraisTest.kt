package br.com.frila.feature.entrada.cadastro

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

/** Cartão do item 326: os textos fixos do cadastro (idade, CPF, telefone, escolha de perfil) pelo literal, não pelo nome da constante. */
class TextosFixosDoCadastroLiteraisTest {

    @Test
    fun `mensagens de recusa do cadastro`() {
        assertEquals("O Frila é exclusivo para maiores de 18 anos.", MENSAGEM_MENOR_DE_IDADE)
        assertEquals("Informe um CPF válido.", MENSAGEM_CPF_INVALIDO)
        assertEquals("Informe um telefone ou celular válido.", MENSAGEM_TELEFONE_INVALIDO)
    }

    @Test
    fun `textos da escolha do perfil`() {
        assertEquals("Como você quer usar o Frila?", TextosEscolhaDoPerfil.PERGUNTA)
        assertEquals("Quero trabalhar em turnos", TextosEscolhaDoPerfil.PROFISSIONAL_TITULO)
        assertEquals(
            "Perfil de profissional: receba vagas perto de você e candidate-se sem formulário.",
            TextosEscolhaDoPerfil.PROFISSIONAL_DESCRICAO,
        )
        assertEquals("Quero publicar vagas", TextosEscolhaDoPerfil.CONTRATANTE_TITULO)
        assertEquals(
            "Perfil de contratante: publique vagas e acompanhe quem vai trabalhar.",
            TextosEscolhaDoPerfil.CONTRATANTE_DESCRICAO,
        )
    }

    @Test
    fun `aviso de perfil fixo`() {
        assertEquals("O perfil fica fixo nesta conta.", TextosEscolhaDoPerfil.AVISO_FIXO_TITULO)
        assertEquals(
            "Para usar o outro lado, crie outra conta, com outro e-mail. O telefone pode ser o mesmo.",
            TextosEscolhaDoPerfil.AVISO_FIXO,
        )
    }

    @Test
    fun `chaves de fio do perfil da conta`() {
        assertEquals("profissional", PerfilDaConta.PROFISSIONAL.chave)
        assertEquals("contratante", PerfilDaConta.CONTRATANTE.chave)
    }
}
