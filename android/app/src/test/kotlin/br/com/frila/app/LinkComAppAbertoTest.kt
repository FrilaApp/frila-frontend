package br.com.frila.app

import android.app.Application
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.test.core.app.ApplicationProvider
import br.com.frila.core.notificacoes.CaixaDoAvisoDoToque
import br.com.frila.core.notificacoes.EntradaDoAvisoActivity
import br.com.frila.core.dominio.modelo.CodigoErroAPI
import br.com.frila.core.rede.ErroDaApi
import br.com.frila.core.rede.MonitorDeConectividade
import br.com.frila.core.rede.MonitorDeConectividadeFalso
import br.com.frila.core.seguranca.ArmazenamentoDeSessao
import br.com.frila.feature.conta.ContaSuspensaViewModel
import br.com.frila.feature.conta.EstadoContaSuspensa
import br.com.frila.feature.entrada.entrada.EntradaViewModel
import br.com.frila.feature.entrada.entrada.EstadoEntrada
import br.com.frila.feature.turnos.EstadoMeusTurnos
import br.com.frila.feature.turnos.MeusTurnosViewModel
import br.com.frila.feature.vagas.feed.EstadoFeed
import br.com.frila.feature.vagas.feed.FeedVagasViewModel
import br.com.frila.feature.vagas.feed.StatusFeed
import io.mockk.every
import io.mockk.mockk
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.After
import org.junit.AfterClass
import org.junit.Assert.assertEquals
import org.robolectric.Robolectric
import org.junit.Before
import org.junit.BeforeClass
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.koin.androidx.viewmodel.dsl.viewModel
import org.koin.core.context.startKoin
import org.koin.core.context.stopKoin
import org.koin.dsl.module
import org.robolectric.RobolectricTestRunner
import org.robolectric.android.controller.ActivityController
import org.robolectric.annotation.Config

/**
 * O `frila://` que chega com o app já aberto (`launchMode="singleTop"`) entra por `onNewIntent`, não pela criação da
 * activity. A tela de turnos é a única que pede `MeusTurnosViewModel.carregar()`; o feed não pede.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class LinkComAppAbertoTest {

    @get:Rule
    val rule = createEmptyComposeRule()

    private var cena: ActivityController<MainActivity>? = null
    private val contexto: Context get() = ApplicationProvider.getApplicationContext()

    @Before
    fun antes() {
        cargasDoTurno.set(0)
        logado = true
        conta = DestinoDaConta.Profissional
        semRede = false
        perguntasAoServidor.set(0)
        CaixaDoAvisoDoToque.consumir()
        guardado.limpar()
    }

    @After
    fun depois() {
        cena?.pause()?.stop()?.destroy()
        rule.waitForIdle()
    }

    private fun abrirPeloIcone() {
        val icone = Intent(contexto, MainActivity::class.java).putExtra(PoliticaDaAbertura.EXTRA_PULAR_ABERTURA, true)
        cena = Robolectric.buildActivity(MainActivity::class.java, icone).setup()
        rule.waitForIdle()
    }

    private fun chegarLink(link: String) {
        rule.runOnUiThread { cena!!.newIntent(Intent(Intent.ACTION_VIEW, Uri.parse(link))) }
    }

    /** O caminho do toque num push: a entrada não exportada guarda o aviso, e o app aberto o lê da caixa. */
    private fun tocarAviso() {
        rule.runOnUiThread {
            Robolectric.buildActivity(
                EntradaDoAvisoActivity::class.java,
                Intent(contexto, EntradaDoAvisoActivity::class.java)
                    .setData(Uri.parse("frila://aviso?tipo=confirmacao&turno_id=$TURNO")),
            ).create()
        }
    }

    private fun abriuOsTurnos(prazoMs: Long = 6_000): Boolean =
        try {
            rule.waitUntil(prazoMs) { cargasDoTurno.get() > 0 }
            true
        } catch (_: androidx.compose.ui.test.ComposeTimeoutException) {
            false
        }

    @Test
    fun `profissional com o app aberto segue o link para os turnos`() {
        abrirPeloIcone()

        chegarLink("frila://meus_turnos")

        assertEquals("o link não navegou", true, abriuOsTurnos())
    }

    /** Quem já entrou neste aparelho e abre sem rede: vale o destino guardado, e o app entra nele sem confirmação. */
    private fun entrarSemRede() {
        guardado.salvar(DestinoDaConta.Profissional)
        semRede = true
        abrirPeloIcone()
    }

    // O app entra sem o servidor: o papel é o local e ninguém o confirmou. O link segue assim mesmo, como o app fechado.
    @Test
    fun `sem resposta do servidor o link segue com o papel local, sem perguntar`() {
        entrarSemRede()
        val antesDoLink = perguntasAoServidor.get()

        chegarLink("frila://meus_turnos")

        assertEquals("o link não navegou", true, abriuOsTurnos())
        assertEquals("o link perguntou ao servidor", antesDoLink, perguntasAoServidor.get())
    }

    // No mesmo estado, o toque num aviso continua exigindo a confirmação: pergunta, não tem resposta e não abre.
    @Test
    fun `sem resposta do servidor o toque em aviso pergunta e nao abre`() {
        entrarSemRede()
        val antesDoToque = perguntasAoServidor.get()

        tocarAviso()
        rule.waitUntil(6_000) { CaixaDoAvisoDoToque.link.value == null }

        assertEquals("o aviso abriu sem confirmação", false, abriuOsTurnos(prazoMs = 3_000))
        assertEquals("o aviso não perguntou ao servidor", antesDoToque + 1, perguntasAoServidor.get())
    }

    @Test
    fun `controle - com resposta do servidor o toque em aviso abre`() {
        abrirPeloIcone()

        tocarAviso()

        assertEquals("o aviso não abriu", true, abriuOsTurnos())
    }

    @Test
    fun `sem sessao o link nao abre tela de dentro`() {
        logado = false
        abrirPeloIcone()

        chegarLink("frila://meus_turnos")

        assertEquals(false, abriuOsTurnos(prazoMs = 3_000))
    }

    @Test
    fun `conta suspensa nao sai do bloqueio por um link`() {
        conta = DestinoDaConta.ContaSuspensa
        abrirPeloIcone()

        chegarLink("frila://meus_turnos")

        assertEquals(false, abriuOsTurnos(prazoMs = 3_000))
    }

    @Test
    fun `o link so e seguido por profissional e fora de tela de bloqueio`() {
        assertEquals(true, podeSeguirLinkComAppAberto(PapelDaRaiz.Profissional, Rotas.FEED))
        assertEquals(false, podeSeguirLinkComAppAberto(PapelDaRaiz.Contratante("casa", "minhas_vagas/casa"), Rotas.MINHAS_VAGAS))
        listOf(Rotas.ATUALIZACAO_OBRIGATORIA, Rotas.CONTA_SUSPENSA, Rotas.EXCLUSAO_DE_CONTA, Rotas.CRIAR_PERFIL, Rotas.ENTRADA)
            .forEach { assertEquals(it, false, podeSeguirLinkComAppAberto(PapelDaRaiz.Profissional, it)) }
    }

    companion object {
        private const val TURNO = "60000000-0000-0000-0000-000000000001"
        private val cargasDoTurno = AtomicInteger(0)
        private val perguntasAoServidor = AtomicInteger(0)
        private var semRede = false
        private val guardado = DestinoGuardadoEmMemoria()
        private var logado = true
        private var conta: DestinoDaConta = DestinoDaConta.Profissional

        @JvmStatic @BeforeClass fun iniciarKoin() {
            EscopoPadraoDoKoinCompose.reiniciar()
            val sessao = mockk<ArmazenamentoDeSessao>(relaxed = true) {
                every { estaAutenticado() } answers { logado }
                every { isBiometriaAtivada() } returns false
            }
            val feed = mockk<FeedVagasViewModel>(relaxed = true) {
                every { estado } returns MutableStateFlow(EstadoFeed(status = StatusFeed.SUCESSO))
            }
            val turnos = mockk<MeusTurnosViewModel>(relaxed = true) {
                every { estado } returns MutableStateFlow(EstadoMeusTurnos())
                every { carregar() } answers { cargasDoTurno.incrementAndGet(); Job() }
            }
            val entrada = mockk<EntradaViewModel>(relaxed = true) {
                every { estado } returns MutableStateFlow(EstadoEntrada())
            }
            val suspensa = mockk<ContaSuspensaViewModel>(relaxed = true) {
                every { estado } returns MutableStateFlow(EstadoContaSuspensa())
            }
            startKoin {
                modules(
                    module {
                        single<ArmazenamentoDeSessao> { sessao }
                        single<MonitorDeConectividade> { MonitorDeConectividadeFalso() }
                        single {
                            AvaliadorDeDestino(
                                descobrir = {
                                    perguntasAoServidor.incrementAndGet()
                                    if (semRede) throw ErroDaApi(CodigoErroAPI.SEM_REDE, "sem_rede", null, "x")
                                    conta
                                },
                                guardado = guardado,
                                sessaoGuardada = { logado },
                            )
                        }
                        viewModel { feed }
                        viewModel { turnos }
                        viewModel { entrada }
                        viewModel { suspensa }
                    },
                )
            }
        }

        @JvmStatic @AfterClass fun pararKoin() {
            stopKoin()
            EscopoPadraoDoKoinCompose.reiniciar()
        }
    }
}
