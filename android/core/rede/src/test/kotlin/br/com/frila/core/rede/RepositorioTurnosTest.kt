package br.com.frila.core.rede

import br.com.frila.core.dominio.modelo.CodigoErroAPI
import java.io.File
import java.time.Instant
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.async
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertSame
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.DynamicTest
import org.junit.jupiter.api.DynamicTest.dynamicTest
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.TestFactory
import org.junit.jupiter.api.io.TempDir

class RepositorioTurnosTest {
    @TempDir lateinit var diretorio: File
    private val arquivo get() = File(diretorio, "turnos.json")

    private val agoraBase = Instant.parse("2026-12-22T15:00:00Z")

    private fun turno(id: String, fimEm: Instant, estado: String = "confirmada") = TurnoDto(
        id = id,
        posicaoId = "pos-$id",
        vaga = VagaResumoDto(
            id = "vaga-$id",
            funcao = "Garçom",
            local = "CLS 405 Bloco C",
            regiaoAdministrativa = "Plano Piloto",
            inicioEm = fimEm.minusSeconds(6 * 3600).toString(),
            fimEm = fimEm.toString(),
            valorCentavos = 16000,
        ),
        contraparte = PerfilPublicoDto(
            id = "casa-1",
            tipo = "estabelecimento",
            nome = "Bar do Zé",
            reputacao = ReputacaoDto(1, 1, turnosConsiderados = 1, turnosRealizados = 1),
        ),
        verificacao = "pendente",
        valorAcordadoCentavos = 16000,
        podeAvaliar = false,
        estado = estado,
    )

    private fun erro(codigo: CodigoErroAPI = CodigoErroAPI.SEM_REDE) =
        ErroDaApi(codigo, codigo.name, null, "Erro sintético")

    @Test
    fun `online persiste sem contato nem quem recebe e reabertura offline recupera`() = runTest {
        val lista = listOf(turno("t1", agoraBase.plusSeconds(3600)))
        val online = RepositorioTurnos(arquivo, agora = { agoraBase }) { lista }.listar()
        assertEquals(ResultadoTurnos(lista, emCache = false), online)
        assertTrue(arquivo.isFile)

        val salvo = arquivo.readText()
        assertFalse(salvo.contains("responsavel_local"), "cache de turnos não pode conter quem recebe")
        assertFalse(salvo.contains("telefone"), "cache de turnos não pode conter contato")
        assertFalse(salvo.contains("whatsapp"), "cache de turnos não pode conter contato")

        val reaberto = RepositorioTurnos(arquivo, agora = { agoraBase }) { throw erro() }.listar()
        assertEquals(ResultadoTurnos(lista, emCache = true), reaberto)
    }

    @Test
    fun `expira 24h apos o fim, apaga vencidos do arquivo sem rede e preserva turno valido`() = runTest {
        val fimRecente = agoraBase.minusSeconds(23 * 3600 + 59 * 60) // 23h59 após fim -> válido
        val fimExpirado = agoraBase.minusSeconds(24 * 3600)          // exatamente 24h após fim -> expirado
        val valido = turno("t-valido", fimRecente)
        val expirado = turno("t-expirado", fimExpirado)

        RepositorioTurnos(arquivo, agora = { agoraBase }) { listOf(valido, expirado) }.listar()
        assertTrue(arquivo.readText().contains("t-expirado"))

        val offline = RepositorioTurnos(arquivo, agora = { agoraBase }) { throw erro() }.listar()
        assertEquals(ResultadoTurnos(listOf(valido), emCache = true), offline)

        // (a) O vencido foi apagado do arquivo mesmo sem rede, e o turno válido permaneceu intacto.
        assertTrue(arquivo.isFile)
        val conteudoAtualizado = arquivo.readText()
        assertFalse(conteudoAtualizado.contains("t-expirado"), "turno vencido deve sair do arquivo ao ler o cache")
        assertTrue(conteudoAtualizado.contains("t-valido"), "turno válido deve ser preservado no arquivo")
    }

    @Test
    fun `quando todos os turnos venceram apaga o arquivo e trata como sem cache`() = runTest {
        val expirado1 = turno("t-exp-1", agoraBase.minusSeconds(24 * 3600))
        val expirado2 = turno("t-exp-2", agoraBase.minusSeconds(48 * 3600))

        RepositorioTurnos(arquivo, agora = { agoraBase }) { listOf(expirado1, expirado2) }.listar()
        assertTrue(arquivo.isFile)

        // (b) Sem rede e com todos vencidos, obterCache() devolve null, apaga o arquivo e listar() propaga SEM_REDE.
        val erroOriginal = erro(CodigoErroAPI.SEM_REDE)
        val repoOffline = RepositorioTurnos(arquivo, agora = { agoraBase }) { throw erroOriginal }
        val recebido = try {
            repoOffline.listar()
            null
        } catch (e: ErroDaApi) {
            e
        }
        assertSame(erroOriginal, recebido)
        assertFalse(arquivo.exists(), "quando todos venceram, o arquivo de cache deve ser apagado")
        assertNull(repoOffline.obterCache())
    }

    @Test
    fun `copia vazia nao responde no lugar da rede`() = runTest {
        RepositorioTurnos(arquivo, agora = { agoraBase }) { emptyList() }.listar()
        val semRede = erro()

        val subiu = runCatching { RepositorioTurnos(arquivo, agora = { agoraBase }) { throw semRede }.listar() }.exceptionOrNull()

        assertEquals(semRede, subiu)
    }

    @Test
    fun `so SEM_REDE cai no cache e 401 ou 500 sobem`() = runTest {
        val lista = listOf(turno("t1", agoraBase.plusSeconds(3600)))
        RepositorioTurnos(arquivo, agora = { agoraBase }) { lista }.listar()

        for (codigo in listOf(CodigoErroAPI.NAO_AUTENTICADO, CodigoErroAPI.DESCONHECIDO)) {
            val original = erro(codigo)
            val recebido = try {
                RepositorioTurnos(arquivo, agora = { agoraBase }) { throw original }.listar()
                null
            } catch (e: ErroDaApi) {
                e
            }
            assertSame(original, recebido)
        }
    }

    @Test
    fun `invalidar apaga arquivo e barra gravacao de resposta em voo`() = runTest {
        val lista = listOf(turno("t1", agoraBase.plusSeconds(3600)))
        var repositorio: RepositorioTurnos? = null
        repositorio = RepositorioTurnos(arquivo, agora = { agoraBase }) {
            repositorio!!.invalidar()
            lista
        }

        val recebido = try {
            repositorio.listar()
            null
        } catch (e: CancellationException) {
            e
        }
        assertTrue(recebido is CancellationException)
        assertFalse(arquivo.exists())
        assertNull(repositorio.obterCache())
    }

    @Test
    fun `na sessao, a leitura pedida antes que chega depois nao troca a lista nem o arquivo`() = runTest {
        val sessao = ListaDeTurnosDaSessao()
        val pedida = CompletableDeferred<Unit>()
        val portao = CompletableDeferred<Unit>()
        val velha = listOf(turno("t-velho", agoraBase.plusSeconds(3600)))
        val nova = listOf(turno("t-novo", agoraBase.plusSeconds(3600)))
        val primeiro = RepositorioTurnos(arquivo, { agoraBase }, sessao) {
            pedida.complete(Unit)
            portao.await()
            velha
        }

        val atrasada = async { primeiro.listar() }
        pedida.await()
        RepositorioTurnos(arquivo, { agoraBase }, sessao) { nova }.listar()
        portao.complete(Unit)

        assertEquals(ResultadoTurnos(nova, emCache = false), atrasada.await())
        assertTrue(arquivo.readText().contains("t-novo"))
        assertFalse(arquivo.readText().contains("t-velho"))
        val semRede = RepositorioTurnos(arquivo, { agoraBase }, sessao) { throw erro() }.listar()
        assertEquals(ResultadoTurnos(nova, emCache = false, semRede = true), semRede)
    }

    @Test
    fun `a lista da sessao sem rede e a inteira, e esvaziada nao recebe o que foi pedido antes`() = runTest {
        val sessao = ListaDeTurnosDaSessao()
        val vencido = turno("t-vencido", agoraBase.minusSeconds(48 * 3600))
        RepositorioTurnos(arquivo, { agoraBase }, sessao) { listOf(vencido) }.listar()

        val semRede = RepositorioTurnos(arquivo, { agoraBase }, sessao) { throw erro() }.listar()
        val antes = sessao.pedir()
        sessao.limpar()
        sessao.entrar(antes, listOf(vencido))

        assertEquals(ResultadoTurnos(listOf(vencido), emCache = false, semRede = true), semRede)
        assertNull(sessao.atual())
        assertTrue(arquivo.readText().contains("t-vencido"), "ler a lista da sessão não mexe no arquivo")
    }

    @Test
    fun `o aceite entra na lista e no arquivo, e a leitura pedida antes entra ja com ele`() = runTest {
        val sessao = ListaDeTurnosDaSessao()
        val pedida = CompletableDeferred<Unit>()
        val portao = CompletableDeferred<Unit>()
        val lista = listOf(turno("t1", agoraBase.plusSeconds(3600)))
        RepositorioTurnos(arquivo, { agoraBase }, sessao) { lista }.listar()
        val atrasado = RepositorioTurnos(arquivo, { agoraBase }, sessao) {
            pedida.complete(Unit)
            portao.await()
            lista + turno("t3", agoraBase.plusSeconds(3600))
        }
        val leitura = async { atrasado.listar() }
        pedida.await()

        atrasado.aceitar(atrasado.geracaoDaSessao(), "t1") { it.copy(estado = "cancelada") }
        portao.complete(Unit)

        assertEquals(listOf("t1:cancelada", "t3:confirmada"), leitura.await().turnos.map { "${it.id}:${it.estado}" })
        assertTrue(arquivo.readText().contains("cancelada"))
        assertTrue(arquivo.readText().contains("t3"))
        val semRede = RepositorioTurnos(arquivo, { agoraBase }, sessao) { throw erro() }.listar()
        assertEquals(listOf("cancelada", "confirmada"), semRede.turnos.map { it.estado })
        // Pedida depois do aceite, a leitura vale.
        assertEquals(lista, RepositorioTurnos(arquivo, { agoraBase }, sessao) { lista }.listar().turnos)
    }

    @Test
    fun `o aceite de um pedido anterior a limpeza nao entra na sessao seguinte`() = runTest {
        val sessao = ListaDeTurnosDaSessao()
        val repositorio = RepositorioTurnos(arquivo, { agoraBase }, sessao) { listOf(turno("t1", agoraBase.plusSeconds(3600))) }
        val daGeracao = repositorio.geracaoDaSessao()
        sessao.limpar()
        repositorio.listar()

        repositorio.aceitar(daGeracao, "t1") { it.copy(estado = "cancelada") }

        assertEquals(listOf("confirmada"), sessao.atual()?.map { it.estado })
    }

    // ---- A ordem entre o pedido, o aceite e a resposta ----

    private fun t(id: String, estado: String = "confirmada") = turno(id, agoraBase.plusSeconds(3600), estado)

    private fun resumo(turnos: List<TurnoDto>?) = turnos?.joinToString(" ") {
        "${it.id}:${it.estado}" + if (it.aCaminhoEm != null) "+a_caminho" else ""
    } ?: "-"

    private class Leitura(val resposta: CompletableDeferred<List<TurnoDto>>, val resultado: Deferred<Result<ResultadoTurnos>>)

    /** Uma sessão e um arquivo; cada leitura e cada aceite vem de um repositório próprio, como cada tela tem o seu. */
    private inner class Cenario(private val escopo: CoroutineScope, val copia: File) {
        val sessao = ListaDeTurnosDaSessao()

        private fun repositorio(rede: suspend () -> List<TurnoDto>) = RepositorioTurnos(copia, { agoraBase }, sessao, rede)

        suspend fun pede(): Leitura {
            val pedida = CompletableDeferred<Unit>()
            val resposta = CompletableDeferred<List<TurnoDto>>()
            val repositorio = repositorio { pedida.complete(Unit); resposta.await() }
            val resultado = escopo.async { runCatching { repositorio.listar() } }
            pedida.await()
            return Leitura(resposta, resultado)
        }

        suspend fun Leitura.chega(vararg turnos: TurnoDto) {
            resposta.complete(turnos.toList())
            resultado.await().getOrThrow()
        }

        suspend fun leu(vararg turnos: TurnoDto) = pede().chega(*turnos)

        suspend fun cancela(id: String, daGeracao: Long = sessao.geracao()) =
            repositorio { emptyList() }.aceitar(daGeracao, id) { it.copy(estado = "cancelada") }

        suspend fun avisaQueEstaACaminho(id: String) =
            repositorio { emptyList() }.aceitar(sessao.geracao(), id) { it.copy(aCaminhoEm = agoraBase.toString()) }

        /** Uma cópia que já estava no aparelho, gravada por uma sessão de antes. */
        suspend fun guardadoNoAparelho(vararg turnos: TurnoDto) {
            RepositorioTurnos(copia, { agoraBase }) { turnos.toList() }.listar()
        }

        suspend fun mostradoSemRede(): String =
            runCatching { repositorio { throw erro() }.listar().turnos }.getOrNull().let { resumo(it) }
    }

    /**
     * [naSessao] é a lista que vale na sessão (`-`: nenhuma), [noArquivo] a cópia gravada (`-`: nenhuma) e [semRede] o que a
     * tela mostra sem rede. Nulo: o caso não confere.
     */
    private class Caso(
        val nome: String,
        val naSessao: String,
        val noArquivo: String? = naSessao,
        val semRede: String? = null,
        val roteiro: suspend Cenario.() -> Unit,
    )

    private val casos = listOf(
        Caso("resposta, depois o aceite", "t1:cancelada t2:confirmada") {
            leu(t("t1"), t("t2"))
            cancela("t1")
        },
        Caso("pedido, aceite, resposta: entra o turno novo, com o aceite", "t1:cancelada t3:confirmada") {
            leu(t("t1"))
            val a = pede()
            cancela("t1")
            a.chega(t("t1"), t("t3"))
        },
        Caso("pedido, aceite, resposta, sem leitura antes", "t1:cancelada t3:confirmada") {
            val a = pede()
            cancela("t1")
            a.chega(t("t1"), t("t3"))
        },
        Caso("aceite, pedido, resposta: pedida depois, a leitura fala por si", "t1:confirmada") {
            leu(t("t1"))
            cancela("t1")
            leu(t("t1"))
        },
        Caso("duas leituras em ordem", "t2:confirmada") {
            val a = pede()
            val b = pede()
            a.chega(t("t1"))
            b.chega(t("t2"))
        },
        Caso("duas leituras, a pedida depois chega antes", "t2:confirmada") {
            val a = pede()
            val b = pede()
            b.chega(t("t2"))
            a.chega(t("t1"))
        },
        Caso("aceite antes de duas respostas: as duas entram com ele", "t1:cancelada t5:confirmada") {
            val a = pede()
            val b = pede()
            cancela("t1")
            a.chega(t("t1"))
            b.chega(t("t1"), t("t5"))
        },
        Caso("aceite entre dois pedidos, chega a primeira", "t1:cancelada t3:confirmada") {
            val a = pede()
            cancela("t1")
            val b = pede()
            a.chega(t("t1"), t("t3"))
            b.resultado.cancel()
        },
        Caso("aceite entre dois pedidos, chegam em ordem: a segunda fala por si", "t1:confirmada") {
            val a = pede()
            cancela("t1")
            val b = pede()
            a.chega(t("t1"), t("t3"))
            b.chega(t("t1"))
        },
        Caso("aceite entre dois pedidos, a segunda chega antes", "t1:cancelada t4:confirmada") {
            val a = pede()
            cancela("t1")
            val b = pede()
            b.chega(t("t1", "cancelada"), t("t4"))
            a.chega(t("t1"), t("t3"))
        },
        Caso("dois aceites em turnos diferentes", "t1:cancelada t2:cancelada t3:confirmada") {
            val a = pede()
            cancela("t1")
            cancela("t2")
            a.chega(t("t1"), t("t2"), t("t3"))
        },
        Caso("dois aceites no mesmo turno valem os dois", "t1:cancelada+a_caminho") {
            val a = pede()
            avisaQueEstaACaminho("t1")
            cancela("t1")
            a.chega(t("t1"))
        },
        Caso("pedido entre dois aceites: so o de depois se aplica", "t1:cancelada") {
            avisaQueEstaACaminho("t1")
            val a = pede()
            cancela("t1")
            a.chega(t("t1"))
        },
        Caso("sem leitura, o aceite corrige a copia e nao faz dela a lista", "-", noArquivo = "t1:cancelada", semRede = "t1:cancelada") {
            guardadoNoAparelho(t("t1"))
            cancela("t1")
        },
        Caso("sem leitura nem copia, o aceite fica guardado para o que se mostrar", "-", noArquivo = null, semRede = "t1:cancelada") {
            cancela("t1")
            guardadoNoAparelho(t("t1"))
        },
        Caso("sem leitura, a primeira pedida depois do aceite fala por si", "t1:confirmada") {
            guardadoNoAparelho(t("t1"))
            cancela("t1")
            leu(t("t1"))
        },
        Caso("limpeza entre o pedido e a resposta", "-", noArquivo = null) {
            val a = pede()
            sessao.limpar()
            a.chega(t("t1"))
        },
        Caso("limpeza entre dois pedidos, a de antes chega por ultimo", "t2:confirmada") {
            val a = pede()
            sessao.limpar()
            val b = pede()
            b.chega(t("t2"))
            a.chega(t("t1"))
        },
        Caso("limpeza apaga o aceite guardado", "-", noArquivo = null, semRede = "t1:confirmada") {
            cancela("t1")
            sessao.limpar()
            guardadoNoAparelho(t("t1"))
        },
        Caso("aceite de um pedido de antes da limpeza nao entra", "t1:confirmada") {
            val daSessaoDeAntes = sessao.geracao()
            sessao.limpar()
            val a = pede()
            cancela("t1", daSessaoDeAntes)
            a.chega(t("t1"))
        },
    )

    @TestFactory
    fun `a ordem entre pedido, aceite e resposta`(): List<DynamicTest> = casos.mapIndexed { indice, caso ->
        dynamicTest(caso.nome) {
            runTest {
                val cenario = Cenario(this, File(diretorio, "caso-$indice.json"))

                caso.roteiro(cenario)

                assertEquals(caso.naSessao, resumo(cenario.sessao.atual()), "lista da sessão")
                caso.noArquivo?.let { esperado ->
                    val gravado = cenario.copia.takeIf { it.isFile }?.let { Json.decodeFromString<List<TurnoDto>>(it.readText()) }
                    assertEquals(esperado, resumo(gravado), "arquivo")
                }
                caso.semRede?.let { assertEquals(it, cenario.mostradoSemRede(), "sem rede") }
            }
        }
    }
}
