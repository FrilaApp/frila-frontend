package br.com.frila.app

import br.com.frila.core.seguranca.ArmazenamentoOAuthPendente
import br.com.frila.core.seguranca.ArmazenamentoOAuthPendenteEmMemoria
import br.com.frila.core.rede.ServicoAutenticacao
import br.com.frila.core.rede.ServicoConta
import br.com.frila.core.seguranca.ArmazenamentoDeSessao
import br.com.frila.core.seguranca.ArmazenamentoDeSessaoEmMemoria
import br.com.frila.feature.entrada.cadastro.CadastroViewModel
import br.com.frila.feature.entrada.cadastro.PerfilDaConta
import br.com.frila.feature.entrada.senha.EntradaComSenhaViewModel
import io.mockk.mockk
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import org.koin.dsl.koinApplication
import org.koin.dsl.module

/** Rodado em Debug e Release, com o build real OFF/ON. */
class KoinLoginDocumentoTest {
    @Test
    fun flagDoBuildChegaAEntradaEAoCadastroPeloGrafoReal() {
        val app = koinApplication {
            modules(moduloFeatures, module {
                single { mockk<ServicoAutenticacao>() }
                single { mockk<ServicoConta>() }
                single { mockk<br.com.frila.core.rede.RegistradorDeTelemetria>(relaxed = true) }
                single<ArmazenamentoDeSessao> { ArmazenamentoDeSessaoEmMemoria() }
                single<ArmazenamentoOAuthPendente> { ArmazenamentoOAuthPendenteEmMemoria() }
            })
        }
        try {
            val entrada = app.koin.get<EntradaComSenhaViewModel>()
            assertEquals(BuildConfig.LOGIN_DOCUMENTO_ATIVO, entrada.estado.value.loginDocumentoAtivo)
            val cadastro = app.koin.get<CadastroViewModel>()
            assertEquals(BuildConfig.LOGIN_DOCUMENTO_ATIVO, cadastro.estado.value.loginDocumentoAtivo)
            assertEquals(BuildConfig.LOGIN_DOCUMENTO_ATIVO, cadastro.estado.value.exigeCpf)
            cadastro.aoEscolherPerfil(PerfilDaConta.CONTRATANTE)
            assertEquals(false, cadastro.estado.value.exigeCpf)
        } finally { app.close() }
    }
}
