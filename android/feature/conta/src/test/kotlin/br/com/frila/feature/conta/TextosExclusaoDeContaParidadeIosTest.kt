package br.com.frila.feature.conta

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

/**
 * Paridade de texto da exclusão de conta com o iOS (`TextosExclusaoDeConta.swift`). Os outros testes citam a constante pelo nome, então
 * mudar o texto não derrubava nada: aqui cada constante é afirmada com o literal do iOS (a linha do .swift vem no comentário).
 */
class TextosExclusaoDeContaParidadeIosTest {

    @Test
    fun `o aviso, as consequencias e o prazo sao os do iOS`() {
        // iOS TextosExclusaoDeConta.swift:4
        assertEquals("Excluir conta", TextosExclusaoDeConta.TITULO)
        // iOS TextosExclusaoDeConta.swift:5
        assertEquals("Atenção: a exclusão da sua conta é permanente e não poderá ser desfeita.", TextosExclusaoDeConta.AVISO)
        // iOS TextosExclusaoDeConta.swift:6
        assertEquals("O que acontece ao excluir sua conta:", TextosExclusaoDeConta.SECAO_O_QUE_ACONTECE)
        // iOS TextosExclusaoDeConta.swift:7
        assertEquals("Seu acesso e seu e-mail são apagados na hora, e seu nome vira \"Conta encerrada\". Depois de 15 dias, na rotina diária seguinte, saem a foto e o resto do perfil. Turnos, avaliações, dados do estabelecimento e alguns registros ficam: veja a seção 6 da Política de Privacidade.", TextosExclusaoDeConta.CONSEQUENCIA_ANONIMIZACAO)
        // iOS TextosExclusaoDeConta.swift:8
        assertEquals("Os turnos futuros do profissional são cancelados, sem contar como falta. Para quem contrata, as vagas abertas e os turnos futuros são cancelados quando a conta é a única com acesso ao estabelecimento. Turnos em andamento seguem até o fim.", TextosExclusaoDeConta.CONSEQUENCIA_TURNOS)
        // iOS TextosExclusaoDeConta.swift:9
        assertEquals("As cópias de segurança são cifradas. Seus dados saem do armazenamento externo em 14 dias e, do computador da equipe, quando as cópias que ainda os têm forem trocadas pelas mais novas.", TextosExclusaoDeConta.CONSEQUENCIA_PRAZO)
    }

    @Test
    fun `a lista de turnos futuros e o botao sao os do iOS`() {
        // iOS TextosExclusaoDeConta.swift:10
        assertEquals("Turnos futuros vinculados à conta", TextosExclusaoDeConta.TITULO_TURNOS_FUTUROS)
        // iOS TextosExclusaoDeConta.swift:11
        assertEquals("Nenhum turno futuro encontrado na consulta.", TextosExclusaoDeConta.SEM_TURNOS_FUTUROS)
        // iOS TextosExclusaoDeConta.swift:12
        assertEquals("A lista pode estar incompleta: consultamos os próximos 12 meses dos estabelecimentos. Você pode continuar com a exclusão.", TextosExclusaoDeConta.LISTA_LIMITADA)
        // iOS TextosExclusaoDeConta.swift:13
        assertEquals("A lista de turnos está indisponível ou desatualizada. Você pode continuar com a exclusão.", TextosExclusaoDeConta.LISTA_TURNOS_INDISPONIVEL)
        // iOS TextosExclusaoDeConta.swift:14
        assertEquals("Verificando turnos futuros…", TextosExclusaoDeConta.CARREGANDO_TURNOS)
        // iOS TextosExclusaoDeConta.swift:15
        assertEquals("Estou ciente das consequências e confirmo a exclusão definitiva da minha conta", TextosExclusaoDeConta.CONFIRMACAO_CHECK)
        // iOS TextosExclusaoDeConta.swift:16
        assertEquals("Excluir minha conta definitivamente", TextosExclusaoDeConta.BOTAO_EXCLUIR)
        // iOS TextosExclusaoDeConta.swift:17
        assertEquals("Excluindo conta…", TextosExclusaoDeConta.EXCLUINDO)
    }

    @Test
    fun `o dialogo de confirmacao e os erros sao os do iOS`() {
        // iOS TextosExclusaoDeConta.swift:18
        assertEquals("Excluir conta definitivamente?", TextosExclusaoDeConta.DIALOGO_TITULO)
        // iOS TextosExclusaoDeConta.swift:19
        assertEquals("Esta ação é irreversível. O que é apagado, o que fica e o cancelamento de turnos seguem as condições informadas antes desta confirmação.", TextosExclusaoDeConta.DIALOGO_MENSAGEM)
        // iOS TextosExclusaoDeConta.swift:20
        assertEquals("Sim, excluir minha conta", TextosExclusaoDeConta.DIALOGO_CONFIRMAR)
        // iOS TextosExclusaoDeConta.swift:21
        assertEquals("Cancelar", TextosExclusaoDeConta.CANCELAR)
        // iOS TextosExclusaoDeConta.swift:22
        assertEquals("Você é o único administrador de um estabelecimento com outros membros. Torne outra pessoa administradora ou retire os outros membros e tente de novo. Se não conseguir, escreva para suporte@frilabr.com.", TextosExclusaoDeConta.ERRO_ADMIN_UNICO)
        // iOS TextosExclusaoDeConta.swift:23
        assertEquals("A conta não foi excluída por falta de conexão. Verifique sua internet e tente novamente.", TextosExclusaoDeConta.ERRO_SEM_REDE)
        // iOS TextosExclusaoDeConta.swift:24
        assertEquals("Não foi possível concluir a exclusão da conta. Tente novamente.", TextosExclusaoDeConta.ERRO_GENERICO)
    }

    @Test
    fun `os avisos da conta trocada e a acao da conta suspensa sao os do iOS`() {
        // iOS TextosExclusaoDeConta.swift, avisoSessaoMudou
        assertEquals("A conta deste aparelho mudou ou a sessão terminou. Nada foi excluído. Entre na conta que quer excluir e tente de novo.", TextosExclusaoDeConta.SESSAO_MUDOU)
        // iOS TextosExclusaoDeConta.swift, excluidaComOutraConta
        assertEquals("A conta foi excluída. O aparelho já está em outra conta, e nada dela foi apagado.", TextosExclusaoDeConta.EXCLUIDA_COM_OUTRA_CONTA)
        // iOS TextosContaSuspensa.swift, excluir
        assertEquals("Excluir conta", TextosContaSuspensa.BOTAO_EXCLUIR)
    }

    @Test
    fun `a tela final nao promete apagar tudo (so existe no Android)`() {
        assertEquals("Turnos cancelados: 2. Seu acesso foi apagado. Os outros dados saem ou ficam conforme a seção 6 da Política de Privacidade.", TextosExclusaoDeConta.concluidaResumo(2))
        assertEquals("Seu acesso foi apagado. Os outros dados saem ou ficam conforme a seção 6 da Política de Privacidade.", TextosExclusaoDeConta.concluidaResumo(0))
        assertEquals("Sua conta foi excluída. Seu acesso foi apagado. Os outros dados saem ou ficam conforme a seção 6 da Política de Privacidade.", TextosExclusaoDeConta.CONCLUIDA_SEM_RESUMO)
    }
}
