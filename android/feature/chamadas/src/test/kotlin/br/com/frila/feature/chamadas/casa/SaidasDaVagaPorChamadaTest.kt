package br.com.frila.feature.chamadas.casa

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import br.com.frila.core.designsystem.tema.FrilaTheme
import br.com.frila.core.dominio.modelo.CodigoErroAPI
import br.com.frila.core.rede.CancelamentoDaPosicaoDto
import br.com.frila.core.rede.ChamadaDto
import br.com.frila.core.rede.ChamadaResumoDto
import br.com.frila.core.rede.ChamarProfissionalDto
import br.com.frila.core.rede.ErroDaApi
import br.com.frila.core.rede.FuncaoDto
import br.com.frila.core.rede.PaginaDeChamadasDto
import br.com.frila.core.rede.PerfilPublicoDto
import br.com.frila.core.rede.PosicaoNoPainelDto
import br.com.frila.core.rede.ReputacaoDto
import br.com.frila.core.rede.VagaNoPainelDto
import br.com.frila.core.rede.VagaPublicadaDto
import br.com.frila.core.rede.VagaResumoDto
import java.time.Instant
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * vWyU8iDS (F13): vaga de chamada direta que ficou sem ninguém — aviso de saída/sem confirmação,
 * "Publicar para todos" com confirmação (inclusive quando quem aceitou saiu) e "Chamar outra pessoa".
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w411dp-h1200dp")
class SaidasDaVagaPorChamadaTest {

    @get:Rule
    val rule = createComposeRule()

    private val agora = Instant.parse("2026-11-20T18:00:00Z")
    private val rep = ReputacaoDto(positivas = 5, total = 5, turnosConsiderados = 5, turnosRealizados = 5)

    private fun perfil(id: String, nome: String, funcoes: List<String> = listOf("Garçom")) =
        PerfilPublicoDto(id = id, tipo = "profissional", nome = nome, funcoes = funcoes, reputacao = rep)

    private fun vagaDiretaReaberta(
        inicioEm: String = "2026-11-20T21:00:00Z", // 3h depois de `agora` (>= 2h)
        causa: String = "profissional",
    ) = VagaNoPainelDto(
        vaga = VagaResumoDto(
            id = "v1", funcao = "garcom", local = "SQN 108", regiaoAdministrativa = "Asa Norte",
            inicioEm = inicioEm, fimEm = "2026-11-21T03:00:00Z", valorCentavos = 18_000, origem = "chamada_direta",
        ),
        modo = "urgencia",
        estado = "publicada",
        oculta = false,
        alertaVagaVazia = false,
        candidatosPendentes = 0,
        posicoes = listOf(
            PosicaoNoPainelDto(
                id = "pos-canc", estado = "cancelada", profissional = perfil("p-saiu", "Maria S."), emAtraso = false,
                cancelamento = CancelamentoDaPosicaoDto(causa = causa, falta = true, canceladaEm = "2026-11-20T17:30:00Z"),
            ),
            PosicaoNoPainelDto(id = "pos-aberta", estado = "aberta", emAtraso = false),
        ),
    )

    private fun chamadaAceita() = ChamadaResumoDto(
        id = "c1", vagaId = "v1", profissionalId = "p-saiu", estabelecimentoId = "e1", estado = "aceita",
        expiraEm = "2026-11-20T17:00:00Z", criadaEm = "2026-11-20T15:00:00Z", funcao = FuncaoDto("f1", "Garçom", "salao"),
        inicioEm = "2026-11-20T21:00:00Z", fimEm = "2026-11-21T03:00:00Z", valorCentavos = 18_000,
        outraParte = perfil("p-saiu", "Maria S."),
    )

    private fun chamadaDto(id: String = "c-nova") = ChamadaDto(
        id = id, vagaId = "v1", profissionalId = "p2", estabelecimentoId = "e1", estado = "aberta",
        expiraEm = "2026-11-20T20:00:00Z", criadaEm = "2026-11-20T18:01:00Z",
    )

    @Test
    fun `quando quem aceitou saiu libera publicar para todos e chamar outra pessoa se faltam 2h ou mais`() = runBlocking {
        val vm = AcompanharChamadasViewModel(
            vagaId = "v1",
            listar = { _, _, _ -> PaginaDeChamadasDto(itens = listOf(chamadaAceita()), proximoCursor = null) },
            cancelarChamada = { error("nao cancela") },
            publicarAPartirDaChamada = { _, _, _ -> VagaPublicadaDto("v-pub", listOf("pos-1")) },
            relogio = { agora },
            escopo = CoroutineScope(Dispatchers.Unconfined),
            estabelecimentoId = "e1",
            buscarVagaNoPainel = { vagaDiretaReaberta(inicioEm = "2026-11-20T21:00:00Z") },
        )

        vm.carregar().join()

        val estado = vm.estado.value
        assertTrue(estado.posicaoReaberta)
        assertTrue(estado.quemAceitouSaiu)
        assertTrue(estado.podePublicarParaTodos)
        assertTrue(estado.podeChamarOutraPessoa)
    }

    @Test
    fun `com menos de 2h ate o inicio nao oferece chamar outra pessoa mas mantem publicar para todos`() = runBlocking {
        val vm = AcompanharChamadasViewModel(
            vagaId = "v1",
            listar = { _, _, _ -> PaginaDeChamadasDto(itens = listOf(chamadaAceita()), proximoCursor = null) },
            cancelarChamada = { error("nao cancela") },
            publicarAPartirDaChamada = { _, _, _ -> VagaPublicadaDto("v-pub", listOf("pos-1")) },
            relogio = { agora },
            escopo = CoroutineScope(Dispatchers.Unconfined),
            estabelecimentoId = "e1",
            buscarVagaNoPainel = { vagaDiretaReaberta(inicioEm = "2026-11-20T19:30:00Z") }, // 1h30 depois
        )

        vm.carregar().join()

        val estado = vm.estado.value
        assertTrue(estado.podePublicarParaTodos)
        assertFalse(estado.podeChamarOutraPessoa)
    }

    @Test
    fun `ChamarOutraPessoaViewModel filtra quem saiu e funcoes diferentes, envia na mesma vaga e trata J7`() = runBlocking {
        val enviados = mutableListOf<ChamarProfissionalDto>()
        var tentativa = 0
        val vm = ChamarOutraPessoaViewModel(
            vaga = vagaDiretaReaberta(),
            estabelecimentoId = "e1",
            buscarEquipe = {
                listOf(
                    perfil("p-saiu", "Maria S.", listOf("Garçom")),
                    perfil("p-cozinha", "João C.", listOf("Cozinheiro")),
                    perfil("p-bom", "Carlos A.", listOf("Garçom")),
                )
            },
            chamarProfissional = { pedido ->
                enviados += pedido
                tentativa++
                if (tentativa == 1) throw ErroDaApi(CodigoErroAPI.RECORRENCIA_NAO_CONFIRMADA, "recorrencia_nao_confirmada", null, "j7", 409)
                chamadaDto()
            },
            novaChave = { "chave-fixa-1" },
            escopo = CoroutineScope(Dispatchers.Unconfined),
        )

        vm.carregar().join()

        val lista = vm.estado.value.lista as EstadoListaChamarOutra.Conteudo
        assertEquals(listOf("p-bom"), lista.pessoas.map { it.id })

        vm.chamar("p-bom").join()
        assertTrue(vm.estado.value.pedeConfirmacaoDeRecorrencia)
        assertFalse(vm.estado.value.enviada)

        vm.confirmarRecorrencia().join()
        assertTrue(vm.estado.value.enviada)
        assertEquals(2, enviados.size)
        assertEquals("v1", enviados[0].vagaId)
        assertEquals("chave-fixa-1", enviados[0].chave)
        assertEquals("chave-fixa-1", enviados[1].chave)
        assertEquals(true, enviados[1].confirmoRecorrencia)
    }

    @Test
    fun `ChamarOutraPessoaViewModel preserva CancellationException`() = runBlocking {
        val vm = ChamarOutraPessoaViewModel(
            vaga = vagaDiretaReaberta(),
            estabelecimentoId = "e1",
            buscarEquipe = { listOf(perfil("p-bom", "Carlos A.")) },
            chamarProfissional = { throw CancellationException("cancelada") },
            escopo = CoroutineScope(Dispatchers.Unconfined),
        )
        vm.carregar().join()

        val job = vm.chamar("p-bom")
        job.join()

        assertTrue(job.isCancelled)
        assertFalse(vm.estado.value.enviada)
    }

    @Test
    fun `Publicar para todos exige confirmacao antes de publicar e mostra aviso de saida e Chamar outra pessoa`() {
        var publicou = 0
        var abriuOutra = 0
        val estado = EstadoAcompanharChamadas(
            chamadas = listOf(chamadaAceita()),
            posicaoReaberta = true,
            quemAceitouSaiu = true,
            leuAsChamadas = true,
            podeChamarOutraPessoa = true,
        )

        rule.setContent {
            FrilaTheme {
                ConteudoAcompanharChamadas(
                    tela = estado,
                    aoCancelar = {},
                    aoPublicarParaTodos = { publicou++ },
                    aoVoltar = {},
                    aoChamarOutraPessoa = { abriuOutra++ },
                )
            }
        }

        rule.onNodeWithText(TextosChamadaCasa.QUEM_ACEITOU_SAIU).assertIsDisplayed()
        rule.onNodeWithText(TextosChamadaCasa.SO_QUEM_FOI_CHAMADO_VE).assertIsDisplayed()
        rule.onNodeWithTag("chamar-outra-pessoa").performClick()
        assertEquals(1, abriuOutra)

        // 1º toque abre confirmação sem publicar ainda.
        rule.onNodeWithTag("publicar-para-todos-chamada").performClick()
        assertEquals(0, publicou)
        rule.onNodeWithText(TextosChamadaCasa.CONFIRMAR_PUBLICACAO_TITULO).assertIsDisplayed()
        rule.onNodeWithText(TextosChamadaCasa.CONFIRMAR_PUBLICACAO_MENSAGEM).assertIsDisplayed()

        // Confirmar no diálogo dispara publicação.
        rule.onAllNodesWithText(TextosChamadaCasa.PUBLICAR_PARA_TODOS).assertCountEquals(2)
        rule.onAllNodesWithText(TextosChamadaCasa.PUBLICAR_PARA_TODOS)[1].performClick()
        assertEquals(1, publicou)
    }

    @Test
    fun `reabrir TelaChamarOutraPessoa no mesmo ViewModel nao fecha sozinha e permite nova chamada`() {
        var chaveSeq = 0
        val enviados = mutableListOf<ChamarProfissionalDto>()
        val vm = ChamarOutraPessoaViewModel(
            vaga = vagaDiretaReaberta(),
            estabelecimentoId = "e1",
            buscarEquipe = {
                listOf(
                    perfil("p-carlos", "Carlos A.", listOf("Garçom")),
                    perfil("p-ana", "Ana B.", listOf("Garçom")),
                )
            },
            chamarProfissional = { pedido ->
                enviados += pedido
                chamadaDto("c-${enviados.size}")
            },
            novaChave = { "chave-${++chaveSeq}" },
            escopo = CoroutineScope(Dispatchers.Unconfined),
        )
        var aberta by mutableStateOf(true)
        var envios = 0

        rule.setContent {
            FrilaTheme {
                if (aberta) {
                    TelaChamarOutraPessoa(
                        viewModel = vm,
                        aoFechar = { aberta = false },
                        aoEnviar = {
                            envios++
                            aberta = false
                        },
                    )
                }
            }
        }

        // 1ª abertura: envia para Carlos A., consome `enviada` e fecha.
        rule.onNodeWithTag("chamar-para-a-vaga-p-carlos").performClick()
        rule.onNodeWithText(TextosChamadaCasa.ENVIAR).performClick()
        rule.waitForIdle()
        assertEquals(1, envios)
        assertFalse(aberta)
        assertFalse(vm.estado.value.enviada)

        // Reabertura no mesmo dono/instância de ViewModel: permanece aberta e permite nova chamada com nova chave.
        rule.runOnUiThread { aberta = true }
        rule.waitForIdle()
        assertTrue(aberta)
        assertEquals(1, envios)
        rule.onNodeWithTag("chamar-para-a-vaga-p-ana").assertIsDisplayed().performClick()
        rule.onNodeWithText(TextosChamadaCasa.ENVIAR).performClick()
        rule.waitForIdle()

        assertEquals(2, envios)
        assertFalse(aberta)
        assertEquals(listOf("p-carlos", "p-ana"), enviados.map { it.profissionalId })
        assertEquals(listOf("chave-1", "chave-2"), enviados.map { it.chave })
    }

    @Test
    fun `timeout apos commit no servidor preserva chave ao fechar e reabrir e recupera o mesmo id sem duplicar`() {
        var chaveSeq = 0
        var chamadasCriadasNoServidor = 0
        val gravadasPorChave = mutableMapOf<String, ChamadaDto>()
        val chavesRecebidas = mutableListOf<String>()
        val retornos = mutableListOf<ChamadaDto>()
        var primeiraTentativa = true

        val vm = ChamarOutraPessoaViewModel(
            vaga = vagaDiretaReaberta(),
            estabelecimentoId = "e1",
            buscarEquipe = { listOf(perfil("p-carlos", "Carlos A.", listOf("Garçom"))) },
            chamarProfissional = { pedido ->
                chavesRecebidas += pedido.chave
                val existente = gravadasPorChave[pedido.chave]
                val resposta = existente ?: run {
                    chamadasCriadasNoServidor++
                    chamadaDto("c-srv-$chamadasCriadasNoServidor").also { gravadasPorChave[pedido.chave] = it }
                }
                if (primeiraTentativa) {
                    primeiraTentativa = false
                    // Simula resposta perdida após commit no servidor (withTimeout estoura TimeoutCancellationException).
                    delay(120L)
                }
                retornos += resposta
                resposta
            },
            novaChave = { "chave-${++chaveSeq}" },
            prazoMs = 30L,
            escopo = CoroutineScope(Dispatchers.Unconfined),
        )
        var aberta by mutableStateOf(true)
        var envios = 0

        rule.setContent {
            FrilaTheme {
                if (aberta) {
                    TelaChamarOutraPessoa(
                        viewModel = vm,
                        aoFechar = { aberta = false },
                        aoEnviar = {
                            envios++
                            aberta = false
                        },
                    )
                }
            }
        }

        // 1ª tentativa: servidor grava c-srv-1 com chave-1, mas cliente sofre timeout e mostra erro.
        rule.onNodeWithTag("chamar-para-a-vaga-p-carlos").performClick()
        rule.onNodeWithText(TextosChamadaCasa.ENVIAR).performClick()
        rule.waitUntil(2_000L) { vm.estado.value.erro != null && !vm.estado.value.enviando }
        assertEquals(0, envios)
        assertEquals(1, chamadasCriadasNoServidor)
        assertTrue(aberta)

        // Fecha e reabre no mesmo ViewModel (mesmo NavBackStackEntry): NÃO perde a chave incerta!
        rule.runOnUiThread { aberta = false }
        rule.waitForIdle()
        rule.runOnUiThread { aberta = true }
        rule.waitForIdle()

        // Reenvio usa exatamente chave-1 e recupera c-srv-1 sem criar segunda chamada no servidor.
        rule.onNodeWithTag("chamar-para-a-vaga-p-carlos").assertIsDisplayed().performClick()
        rule.onNodeWithText(TextosChamadaCasa.ENVIAR).performClick()
        rule.waitUntil(2_000L) { envios == 1 }

        assertEquals(1, envios)
        assertFalse(aberta)
        assertEquals(listOf("chave-1", "chave-1"), chavesRecebidas)
        assertEquals(1, chamadasCriadasNoServidor)
        assertEquals(listOf("c-srv-1"), retornos.map { it.id })
        assertFalse(vm.estado.value.enviada)
    }

    @Test
    fun `timeout antes do commit no servidor preserva chave ao reabrir e cria chamada uma unica vez no retry`() = runBlocking {
        var chaveSeq = 0
        var chamadasCriadasNoServidor = 0
        val chavesRecebidas = mutableListOf<String>()
        var primeiraTentativa = true

        val vm = ChamarOutraPessoaViewModel(
            vaga = vagaDiretaReaberta(),
            estabelecimentoId = "e1",
            buscarEquipe = { listOf(perfil("p-carlos", "Carlos A.", listOf("Garçom"))) },
            chamarProfissional = { pedido ->
                chavesRecebidas += pedido.chave
                if (primeiraTentativa) {
                    primeiraTentativa = false
                    // Timeout antes de gravar no servidor.
                    delay(120L)
                }
                chamadasCriadasNoServidor++
                chamadaDto("c-apos-retry-$chamadasCriadasNoServidor")
            },
            novaChave = { "chave-${++chaveSeq}" },
            prazoMs = 30L,
            escopo = CoroutineScope(Dispatchers.Unconfined),
        )

        vm.carregar().join()
        vm.chamar("p-carlos").join()
        assertEquals(0, chamadasCriadasNoServidor)
        assertEquals(TextosChamadaCasa.ERRO, vm.estado.value.erro)
        assertFalse(vm.estado.value.enviada)

        // Simula reabertura no mesmo ViewModel (carregar novamente) + retry com a mesma chave.
        vm.carregar().join()
        vm.chamar("p-carlos").join()
        assertTrue(vm.estado.value.enviada)
        assertEquals(listOf("chave-1", "chave-1"), chavesRecebidas)
        assertEquals(1, chamadasCriadasNoServidor)

        // Após sucesso definitivo, consumirEnvio() limpa pedidos e próxima chamada ganha chave nova.
        vm.consumirEnvio()
        vm.chamar("p-carlos").join()
        assertEquals(listOf("chave-1", "chave-1", "chave-2"), chavesRecebidas)
    }

    @Test
    fun `chamadaEnviada bloqueia acoes enquanto releitura esta suspensa e em falha ate nova leitura bem-sucedida`() = runBlocking {
        var chamadasPublicar = 0
        var leitura = 0
        val liberarReleitura = CompletableDeferred<Unit>()
        val chamadaNovaAberta = chamadaAceita().copy(id = "c-nova", profissionalId = "p-carlos", estado = "aberta")

        val vm = AcompanharChamadasViewModel(
            vagaId = "v1",
            listar = { _, _, _ ->
                leitura++
                when (leitura) {
                    1 -> PaginaDeChamadasDto(itens = listOf(chamadaAceita()), proximoCursor = null)
                    2 -> {
                        liberarReleitura.await()
                        throw ErroDaApi(CodigoErroAPI.SEM_REDE, "sem_rede", null, "sem rede", 0)
                    }
                    else -> PaginaDeChamadasDto(itens = listOf(chamadaAceita(), chamadaNovaAberta), proximoCursor = null)
                }
            },
            cancelarChamada = { error("nao cancela") },
            publicarAPartirDaChamada = { _, _, _ ->
                chamadasPublicar++
                VagaPublicadaDto("v-pub", listOf("pos-1"))
            },
            relogio = { agora },
            escopo = CoroutineScope(Dispatchers.Unconfined),
            estabelecimentoId = "e1",
            buscarVagaNoPainel = { vagaDiretaReaberta(inicioEm = "2026-11-20T21:00:00Z") },
        )

        // Estado inicial elegível: quem aceitou saiu, ambos os botões disponíveis.
        vm.carregar().join()
        assertTrue(vm.estado.value.podePublicarParaTodos)
        assertTrue(vm.estado.value.podeChamarOutraPessoa)

        // Após chamadaEnviada() com releitura suspensa: bloqueia ações imediatamente (0 RPCs de publicar).
        val jobReleitura = vm.chamadaEnviada()
        assertTrue(vm.estado.value.carregando)
        assertTrue(vm.estado.value.aguardandoReleituraAposEnvio)
        assertFalse(vm.estado.value.podePublicarParaTodos)
        assertFalse(vm.estado.value.podeChamarOutraPessoa)
        vm.publicarParaTodos().join()
        assertEquals(0, chamadasPublicar)

        // Releitura falha: mantém condição segura sem reutilizar a lista antiga para ações.
        liberarReleitura.complete(Unit)
        jobReleitura.join()
        assertFalse(vm.estado.value.carregando)
        assertTrue(vm.estado.value.aguardandoReleituraAposEnvio)
        assertTrue(vm.estado.value.falhaAoCarregar != null)
        assertFalse(vm.estado.value.podePublicarParaTodos)
        assertFalse(vm.estado.value.podeChamarOutraPessoa)
        vm.publicarParaTodos().join()
        assertEquals(0, chamadasPublicar)

        // Nova leitura bem-sucedida ("Tentar novamente") traz a chamada nova aberta e limpa a trava.
        vm.carregar().join()
        assertFalse(vm.estado.value.aguardandoReleituraAposEnvio)
        assertTrue(vm.estado.value.falhaAoCarregar == null)
        assertTrue(vm.estado.value.temChamadaAberta)
        assertFalse(vm.estado.value.podePublicarParaTodos)
        assertFalse(vm.estado.value.podeChamarOutraPessoa)
    }
}
