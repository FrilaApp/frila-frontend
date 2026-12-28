package br.com.frila.feature.perfil

import br.com.frila.core.dominio.modelo.CodigoErroAPI
import br.com.frila.core.rede.ErroDaApi
import br.com.frila.core.rede.MidiaDto
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/** L1-3b: escolher a foto, preparar, conferir no aparelho e enviar; sem rosto avisa e deixa "enviar mesmo assim". */
class FotoDePerfilViewModelTest {

    private val jpeg = byteArrayOf(9, 8, 7)
    private val midia = MidiaDto(id = "m1", tipo = "foto_perfil", estado = "em_analise", podePedirNovaAnalise = false)

    private class Chamadas {
        val preparos = mutableListOf<String>()
        val envios = mutableListOf<Pair<List<Byte>, Boolean>>()
    }

    private fun viewModel(
        chamadas: Chamadas,
        preparar: suspend (String) -> ByteArray = { jpegPronto -> byteArrayOf(9, 8, 7).also { chamadas.preparos += jpegPronto } },
        enviar: suspend (ByteArray, Boolean) -> SaidaDoEnvioDaFoto,
    ) = FotoDePerfilViewModel(
        prepararJpeg = preparar,
        enviar = { bytes, mesmoAssim ->
            chamadas.envios += bytes.toList() to mesmoAssim
            enviar(bytes, mesmoAssim)
        },
        escopo = CoroutineScope(Dispatchers.Unconfined),
    )

    @Test
    fun `escolher prepara, envia sem forcar e termina em analise`() = runBlocking {
        val c = Chamadas()
        val vm = viewModel(c) { _, _ -> SaidaDoEnvioDaFoto.Enviada(midia) }
        vm.escolher("content://foto/1")
        assertEquals(EtapaDaFoto.Enviada(midia), vm.etapa.value)
        assertEquals(listOf("content://foto/1"), c.preparos)
        assertEquals(listOf(jpeg.toList() to false), c.envios)
    }

    @Test
    fun `durante o envio a etapa e Enviando e um segundo toque nao envia de novo`() = runBlocking {
        val c = Chamadas()
        val porta = CompletableDeferred<SaidaDoEnvioDaFoto>()
        val vm = viewModel(c) { _, _ -> porta.await() }
        vm.escolher("content://foto/1")
        assertEquals(EtapaDaFoto.Enviando, vm.etapa.value)
        vm.escolher("content://foto/2")
        vm.enviarMesmoAssim()
        vm.tentarDeNovo()
        assertEquals(1, c.envios.size)
        assertEquals(listOf("content://foto/1"), c.preparos)
        porta.complete(SaidaDoEnvioDaFoto.Enviada(midia))
        withTimeout(5_000) { while (vm.etapa.value == EtapaDaFoto.Enviando) kotlinx.coroutines.yield() }
        assertEquals(EtapaDaFoto.Enviada(midia), vm.etapa.value)
    }

    @Test
    fun `sem rosto avisa, e enviar mesmo assim manda a mesma foto forcando, sem preparar de novo`() = runBlocking {
        val c = Chamadas()
        var resposta: SaidaDoEnvioDaFoto = SaidaDoEnvioDaFoto.AvisoSemRosto
        val vm = viewModel(c) { _, _ -> resposta }
        vm.escolher("content://foto/1")
        assertEquals(EtapaDaFoto.AvisoSemRosto, vm.etapa.value)
        resposta = SaidaDoEnvioDaFoto.Enviada(midia)
        vm.enviarMesmoAssim()
        assertEquals(EtapaDaFoto.Enviada(midia), vm.etapa.value)
        assertEquals(listOf(jpeg.toList() to false, jpeg.toList() to true), c.envios)
        assertEquals(1, c.preparos.size)
    }

    @Test
    fun `escolher outra no aviso descarta a foto e enviar mesmo assim deixa de valer`() = runBlocking {
        val c = Chamadas()
        val vm = viewModel(c) { _, _ -> SaidaDoEnvioDaFoto.AvisoSemRosto }
        vm.escolher("content://foto/1")
        vm.escolherOutra()
        assertEquals(EtapaDaFoto.Parada, vm.etapa.value)
        vm.enviarMesmoAssim()
        assertEquals(EtapaDaFoto.Parada, vm.etapa.value)
        assertEquals(1, c.envios.size)
    }

    @Test
    fun `mais de um rosto bloqueia e enviar mesmo assim nao faz nada`() = runBlocking {
        val c = Chamadas()
        val vm = viewModel(c) { _, _ -> SaidaDoEnvioDaFoto.Bloqueada(MotivoDeBloqueioLocal.MULTIPLOS_ROSTOS) }
        vm.escolher("content://foto/1")
        assertEquals(EtapaDaFoto.Bloqueada(MotivoDeBloqueioLocal.MULTIPLOS_ROSTOS), vm.etapa.value)
        vm.enviarMesmoAssim()
        assertEquals(1, c.envios.size)
    }

    @Test
    fun `foto ilegivel falha sem enviar nada`() = runBlocking {
        val c = Chamadas()
        val vm = viewModel(c, preparar = { error("não abriu") }) { _, _ -> SaidaDoEnvioDaFoto.Enviada(midia) }
        vm.escolher("content://foto/1")
        assertEquals(EtapaDaFoto.Falhou(TextosDaFotoDePerfil.ERRO_IMAGEM_INVALIDA), vm.etapa.value)
        assertTrue(c.envios.isEmpty())
        vm.tentarDeNovo() // sem foto guardada, "tentar de novo" volta ao começo para escolher outra
        assertEquals(EtapaDaFoto.Parada, vm.etapa.value)
    }

    @Test
    fun `falha de rede mostra a mensagem e tentar de novo reenvia a mesma foto`() = runBlocking {
        val c = Chamadas()
        var resposta: SaidaDoEnvioDaFoto = SaidaDoEnvioDaFoto.Falhou(erroDaApi(CodigoErroAPI.SEM_REDE, "sem_rede"))
        val vm = viewModel(c) { _, _ -> resposta }
        vm.escolher("content://foto/1")
        assertEquals(EtapaDaFoto.Falhou(TextosDaFotoDePerfil.ERRO_SEM_REDE), vm.etapa.value)
        resposta = SaidaDoEnvioDaFoto.Enviada(midia)
        vm.tentarDeNovo()
        assertEquals(EtapaDaFoto.Enviada(midia), vm.etapa.value)
        assertEquals(1, c.preparos.size)
        assertEquals(2, c.envios.size)
    }

    private fun erroDaApi(codigo: CodigoErroAPI, original: String, detalhes: String? = null) =
        ErroDaApi(codigo, original, detalhes, "")

    @Test
    fun `as recusas do servidor viram o texto do iOS`() {
        assertEquals(
            TextosDaFotoDePerfil.ERRO_RECURSO_DESLIGADO,
            FotoDePerfilViewModel.mensagemDaFalha(erroDaApi(CodigoErroAPI.SEM_PERMISSAO, "sem_permissao", "recurso_desligado")),
        )
        assertEquals(
            TextosDaFotoDePerfil.ERRO_CONTA_SUSPENSA,
            FotoDePerfilViewModel.mensagemDaFalha(erroDaApi(CodigoErroAPI.CONTA_SUSPENSA, "conta_suspensa")),
        )
        assertEquals(
            TextosDaFotoDePerfil.ERRO_CONTA_SUSPENSA,
            FotoDePerfilViewModel.mensagemDaFalha(erroDaApi(CodigoErroAPI.SEM_PERMISSAO, "sem_permissao", "conta_suspensa")),
        )
        assertEquals(
            TextosDaFotoDePerfil.ERRO_RECUSADA_PELO_SERVIDOR,
            FotoDePerfilViewModel.mensagemDaFalha(erroDaApi(CodigoErroAPI.MIDIA_INVALIDA, "midia_invalida", "formato")),
        )
        assertEquals(TextosDaFotoDePerfil.ERRO_INDISPONIVEL_AGORA, FotoDePerfilViewModel.mensagemDaFalha(IllegalStateException("x")))
    }

    @Test
    fun `recurso desligado so vale no par do backend, 403 sem_permissao com details recurso_desligado`() {
        // O mesmo `details` sob outro code, ou o texto solto como code, não é o recurso desligado.
        assertEquals(
            TextosDaFotoDePerfil.ERRO_INDISPONIVEL_AGORA,
            FotoDePerfilViewModel.mensagemDaFalha(erroDaApi(CodigoErroAPI.CAMPO_INVALIDO, "campo_invalido", "recurso_desligado")),
        )
        assertEquals(
            TextosDaFotoDePerfil.ERRO_INDISPONIVEL_AGORA,
            FotoDePerfilViewModel.mensagemDaFalha(erroDaApi(CodigoErroAPI.RECURSO_DESLIGADO, "recurso_desligado")),
        )
        assertEquals(
            TextosDaFotoDePerfil.ERRO_RECURSO_DESLIGADO,
            FotoDePerfilViewModel.mensagemDaFalha(erroDaApi(CodigoErroAPI.SEM_PERMISSAO, "sem_permissao", "recurso_desligado")),
        )
    }

    // ---- Foto recusada ou não publicada: ver o estado e pedir nova análise (cartão 1dRm7FAH, fatia 1) ----

    private fun foto(
        id: String = "m1",
        estado: String = "recusada",
        motivo: String? = "foto_inadequada",
        podePedir: Boolean = true,
        enviadaEm: String = "2026-11-20T10:00:00Z",
        tipo: String = "foto_perfil",
        estabelecimentoId: String? = null,
    ) = MidiaDto(
        id = id, tipo = tipo, estado = estado, motivoRecusa = motivo, podePedirNovaAnalise = podePedir,
        estabelecimentoId = estabelecimentoId, enviadaEm = enviadaEm,
    )

    private fun viewModelDeMidias(
        listar: suspend () -> List<MidiaDto>,
        pedir: suspend (String) -> MidiaDto = { throw AssertionError("não devia pedir nova análise") },
    ) = FotoDePerfilViewModel(
        prepararJpeg = { byteArrayOf() },
        enviar = { _, _ -> throw AssertionError("não devia enviar") },
        listarMidias = listar,
        pedirNovaAnaliseMidia = pedir,
        escopo = CoroutineScope(Dispatchers.Unconfined),
    )

    @Test
    fun `carregar mostra a foto recusada e oferece a nova analise`() = runBlocking {
        val vm = viewModelDeMidias(listar = { listOf(foto()) })

        vm.carregar().join()

        assertEquals("m1", vm.situacao.value.midia?.id)
        assertEquals("recusada", vm.situacao.value.midia?.estado)
        assertTrue(vm.situacao.value.podePedirNovaAnalise)
    }

    @Test
    fun `carregar fica com a foto de perfil mais recente da conta, sem a removida nem a da casa`() = runBlocking {
        val vm = viewModelDeMidias(
            listar = {
                listOf(
                    foto(id = "velha", estado = "aprovada", enviadaEm = "2026-11-01T10:00:00Z"),
                    foto(id = "nova", enviadaEm = "2026-11-20T10:00:00Z"),
                    foto(id = "removida", estado = "removida", enviadaEm = "2026-11-25T10:00:00Z"),
                    foto(id = "da-casa", estabelecimentoId = "e1", enviadaEm = "2026-11-26T10:00:00Z"),
                    foto(id = "outro-tipo", tipo = "logo", enviadaEm = "2026-11-27T10:00:00Z"),
                )
            },
        )

        vm.carregar().join()

        assertEquals("nova", vm.situacao.value.midia?.id)
    }

    @Test
    fun `nova analise so vale para recusada ou nao publicada que o servidor deixa pedir`() = runBlocking {
        val casos = listOf(
            foto(estado = "recusada") to true,
            foto(estado = "nao_publicada", motivo = null) to true,
            foto(estado = "nao_publicada", motivo = null, podePedir = false) to false,
            foto(estado = "recusada", podePedir = false) to false,
            foto(estado = "aprovada", motivo = null) to false,
            foto(estado = "em_analise", motivo = null) to false,
            foto(estado = "ocultada", motivo = null) to false,
        )
        for ((midia, esperado) in casos) {
            val pedidos = mutableListOf<String>()
            val vm = viewModelDeMidias(listar = { listOf(midia) }, pedir = { pedidos += it; midia })
            vm.carregar().join()
            val rotulo = "${midia.estado} pode=${midia.podePedirNovaAnalise}"
            assertEquals(esperado, vm.situacao.value.podePedirNovaAnalise, rotulo)

            vm.pedirNovaAnalise().join()

            assertEquals(if (esperado) listOf("m1") else emptyList<String>(), pedidos, rotulo)
        }
    }

    @Test
    fun `pedir a nova analise manda o id da foto e a foto vai a em analise, uma vez so`() = runBlocking {
        val pedidos = mutableListOf<String>()
        val vm = viewModelDeMidias(
            listar = { listOf(foto()) },
            pedir = { pedidos += it; foto(estado = "em_analise", motivo = null, podePedir = false) },
        )
        vm.carregar().join()

        vm.pedirNovaAnalise().join()

        assertEquals(listOf("m1"), pedidos)
        assertEquals("em_analise", vm.situacao.value.midia?.estado)
        assertTrue(vm.situacao.value.novaAnaliseJaPedida)
        assertEquals(false, vm.situacao.value.podePedirNovaAnalise)
        assertEquals(false, vm.situacao.value.pedindoNovaAnalise)
        assertEquals(null, vm.situacao.value.aviso)
    }

    @Test
    fun `a nova analise ja pedida continua valendo se a foto voltar recusada ao reler`() = runBlocking {
        val vm = viewModelDeMidias(
            listar = { listOf(foto()) },
            pedir = { foto(estado = "em_analise", motivo = null, podePedir = false) },
        )
        vm.carregar().join()
        vm.pedirNovaAnalise().join()

        vm.carregar().join() // a análise recusou de novo

        assertEquals("recusada", vm.situacao.value.midia?.estado)
        assertTrue(vm.situacao.value.novaAnaliseJaPedida)
        assertEquals(false, vm.situacao.value.podePedirNovaAnalise)
    }

    @Test
    fun `dois toques seguidos em pedir nova analise mandam um pedido so`() = runBlocking {
        val liberar = CompletableDeferred<Unit>()
        val pedidos = java.util.concurrent.atomic.AtomicInteger(0)
        val vm = FotoDePerfilViewModel(
            prepararJpeg = { byteArrayOf() },
            enviar = { _, _ -> throw AssertionError("não devia enviar") },
            listarMidias = { listOf(foto()) },
            pedirNovaAnaliseMidia = { pedidos.incrementAndGet(); liberar.await(); foto(estado = "em_analise", motivo = null, podePedir = false) },
            escopo = CoroutineScope(Dispatchers.Default),
        )
        vm.carregar().join()

        val primeiro = vm.pedirNovaAnalise()
        val segundo = vm.pedirNovaAnalise() // com o primeiro em voo
        assertTrue(vm.situacao.value.pedindoNovaAnalise)
        liberar.complete(Unit)
        primeiro.join()
        segundo.join()

        assertEquals(1, pedidos.get())
        assertEquals(false, vm.situacao.value.pedindoNovaAnalise)
    }

    @Test
    fun `falha ao pedir mostra o aviso, relê as midias e deixa pedir de novo`() = runBlocking {
        var leituras = 0
        val vm = viewModelDeMidias(
            listar = { leituras++; listOf(foto()) },
            pedir = { throw ErroDaApi(CodigoErroAPI.SEM_REDE, "sem_rede", null, "x") },
        )
        vm.carregar().join()

        vm.pedirNovaAnalise().join()

        assertEquals(TextosDaFotoDePerfil.ERRO_SEM_REDE, vm.situacao.value.aviso)
        assertEquals(2, leituras)
        assertEquals(false, vm.situacao.value.pedindoNovaAnalise)
        assertEquals(false, vm.situacao.value.novaAnaliseJaPedida)
        assertTrue(vm.situacao.value.podePedirNovaAnalise)
    }

    @Test
    fun `falha ao ler as midias nao derruba nada e deixa a tela sem foto`() = runBlocking {
        val vm = viewModelDeMidias(listar = { throw ErroDaApi(CodigoErroAPI.SEM_REDE, "sem_rede", null, "x") })

        vm.carregar().join()

        assertEquals(null, vm.situacao.value.midia)
        assertEquals(false, vm.situacao.value.podePedirNovaAnalise)
    }

    // ---- Fatia 2: o arquivo da foto recusada já foi expurgado (cartão 1dRm7FAH) ----

    private fun midiaIndisponivel(detalhes: String?) = ErroDaApi(CodigoErroAPI.MIDIA_INDISPONIVEL, "midia_indisponivel", detalhes, "x")

    @Test
    fun `409 midia_indisponivel expurgada diz que o arquivo foi apagado e some o pedir nova analise`() = runBlocking {
        val pedidos = mutableListOf<String>()
        // O pior caso: a releitura ainda diz que se pode pedir (o servidor ainda não refletiu o expurgo).
        val vm = viewModelDeMidias(listar = { listOf(foto()) }, pedir = { pedidos += it; throw midiaIndisponivel("expurgada") })
        vm.carregar().join()

        vm.pedirNovaAnalise().join()

        assertEquals(TextosDaFotoDePerfil.ERRO_EXPURGADA, vm.situacao.value.aviso)
        assertTrue(vm.situacao.value.arquivoExpurgado)
        assertEquals(false, vm.situacao.value.podePedirNovaAnalise)
        assertEquals(false, vm.situacao.value.pedindoNovaAnalise)

        vm.pedirNovaAnalise().join()

        assertEquals(listOf("m1"), pedidos) // não pede de novo
    }

    @Test
    fun `so o details expurgada do midia_indisponivel conta como arquivo apagado`() = runBlocking {
        val casos = listOf(
            midiaIndisponivel("estado_invalido"),
            midiaIndisponivel(null),
            ErroDaApi(CodigoErroAPI.SEM_PERMISSAO, "sem_permissao", "expurgada", "x"),
        )
        for (erro in casos) {
            val vm = viewModelDeMidias(listar = { listOf(foto()) }, pedir = { throw erro })
            vm.carregar().join()

            vm.pedirNovaAnalise().join()

            val rotulo = "${erro.codigoOriginal} ${erro.detalhes}"
            assertEquals(TextosDaFotoDePerfil.ERRO_INDISPONIVEL_AGORA, vm.situacao.value.aviso, rotulo)
            assertEquals(false, vm.situacao.value.arquivoExpurgado, rotulo)
            assertTrue(vm.situacao.value.podePedirNovaAnalise, rotulo)
        }
    }

    @Test
    fun `outra foto na releitura limpa o arquivo expurgado`() = runBlocking {
        var lidas = 0
        val vm = viewModelDeMidias(
            listar = { if (lidas++ < 2) listOf(foto(id = "m1")) else listOf(foto(id = "m2", enviadaEm = "2026-11-27T10:00:00Z")) },
            pedir = { throw midiaIndisponivel("expurgada") },
        )
        vm.carregar().join()
        vm.pedirNovaAnalise().join()
        assertTrue(vm.situacao.value.arquivoExpurgado)

        vm.carregar().join() // chegou outra foto, recusada, que ainda tem arquivo

        assertEquals("m2", vm.situacao.value.midia?.id)
        assertEquals(false, vm.situacao.value.arquivoExpurgado)
        assertTrue(vm.situacao.value.podePedirNovaAnalise)
    }

    // ---- UdW2cdnZ: remover foto (inclusive com chave desligada), situacao e recorte ----

    @Test
    fun `remover foto apaga a midia mesmo com a chave foto_de_perfil desligada`() = runBlocking {
        val removidas = mutableListOf<String>()
        var existe = true
        val vm = FotoDePerfilViewModel(
            prepararJpeg = { byteArrayOf() },
            enviar = { _, _ -> throw AssertionError("não devia enviar") },
            listarMidias = { if (existe) listOf(foto(id = "m-aprovada", estado = "aprovada", motivo = null, podePedir = false)) else emptyList() },
            removerMidia = { id ->
                removidas += id
                existe = false
                foto(id = id, estado = "removida", motivo = null, podePedir = false)
            },
            recursoLigado = false,
            escopo = CoroutineScope(Dispatchers.Unconfined),
        )
        vm.carregar().join()

        assertEquals(false, vm.situacao.value.podeEscolherFoto)
        assertTrue(vm.situacao.value.podeRemover)

        vm.remover().join()

        assertEquals(listOf("m-aprovada"), removidas)
        assertEquals(null, vm.situacao.value.midia)
        assertEquals(false, vm.situacao.value.podeRemover)
        assertEquals(null, vm.situacao.value.aviso)
    }

    @Test
    fun `falha ao remover mostra aviso e mantem a foto atual`() = runBlocking {
        val vm = FotoDePerfilViewModel(
            prepararJpeg = { byteArrayOf() },
            enviar = { _, _ -> throw AssertionError("não devia enviar") },
            listarMidias = { listOf(foto(id = "m-aprovada", estado = "aprovada", motivo = null, podePedir = false)) },
            removerMidia = { throw ErroDaApi(CodigoErroAPI.SEM_REDE, "sem_rede", null, "x") },
            escopo = CoroutineScope(Dispatchers.Unconfined),
        )
        vm.carregar().join()

        vm.remover().join()

        assertEquals("m-aprovada", vm.situacao.value.midia?.id)
        assertEquals(TextosDaFotoDePerfil.ERRO_SEM_REDE, vm.situacao.value.aviso)
        assertEquals(false, vm.situacao.value.removendo)
    }

    @Test
    fun `selecionarParaRecorte abre ajuste e confirmarRecorte envia o recorte escolhido ao preparador`() = runBlocking {
        val recortes = mutableListOf<Pair<String, RecorteQuadradoDaFoto>>()
        val vm = FotoDePerfilViewModel(
            prepararJpeg = { throw AssertionError("devia usar prepararJpegComRecorte") },
            prepararJpegComRecorte = { ref, recorte ->
                recortes += ref to recorte
                jpeg
            },
            enviar = { _, _ -> SaidaDoEnvioDaFoto.Enviada(midia) },
            escopo = CoroutineScope(Dispatchers.Unconfined),
        )

        vm.selecionarParaRecorte("content://foto/ficticia")
        assertEquals(EtapaDaFoto.AjustandoRecorte("content://foto/ficticia"), vm.etapa.value)

        val recorteEscolhido = RecorteQuadradoDaFoto(zoom = 2.0, deslocamentoX = 0.25, deslocamentoY = -0.5)
        vm.confirmarRecorte(recorteEscolhido)

        assertEquals(EtapaDaFoto.Enviada(midia), vm.etapa.value)
        assertEquals(listOf("content://foto/ficticia" to recorteEscolhido), recortes)
    }

    @Test
    fun `cancelarRecorte volta para Parada sem preparar nem enviar`() = runBlocking {
        val vm = FotoDePerfilViewModel(
            prepararJpeg = { throw AssertionError("não devia preparar") },
            enviar = { _, _ -> throw AssertionError("não devia enviar") },
            escopo = CoroutineScope(Dispatchers.Unconfined),
        )
        vm.selecionarParaRecorte("content://foto/ficticia")
        vm.cancelarRecorte()
        assertEquals(EtapaDaFoto.Parada, vm.etapa.value)
    }

    @Test
    fun `desligar a chave antes de enviarMesmoAssim bloqueia o despacho e preserva remocao`() = runBlocking {
        val envios = mutableListOf<Boolean>()
        val removidas = mutableListOf<String>()
        val vm = FotoDePerfilViewModel(
            prepararJpeg = { jpeg },
            enviar = { _, mesmoAssim ->
                envios += mesmoAssim
                SaidaDoEnvioDaFoto.AvisoSemRosto
            },
            listarMidias = { listOf(foto(id = "m-guardada", estado = "aprovada", motivo = null, podePedir = false)) },
            removerMidia = { id ->
                removidas += id
                foto(id = id, estado = "removida", motivo = null, podePedir = false)
            },
            recursoLigado = true,
            escopo = CoroutineScope(Dispatchers.Unconfined),
        )
        vm.carregar().join()
        vm.escolher("content://foto/ficticia")
        assertEquals(EtapaDaFoto.AvisoSemRosto, vm.etapa.value)
        assertEquals(1, envios.size)

        vm.definirRecursoLigado(false)
        vm.enviarMesmoAssim()

        assertEquals(1, envios.size)
        assertEquals(EtapaDaFoto.Parada, vm.etapa.value)
        assertEquals(TextosDaFotoDePerfil.ERRO_RECURSO_DESLIGADO, vm.situacao.value.aviso)
        assertTrue(vm.situacao.value.podeRemover)

        vm.remover().join()
        assertEquals(listOf("m-guardada"), removidas)
    }

    @Test
    fun `desligar a chave antes de tentarDeNovo bloqueia o retry e preserva remocao`() = runBlocking {
        val envios = mutableListOf<Boolean>()
        val vm = FotoDePerfilViewModel(
            prepararJpeg = { jpeg },
            enviar = { _, mesmoAssim ->
                envios += mesmoAssim
                SaidaDoEnvioDaFoto.Falhou(erroDaApi(CodigoErroAPI.SEM_REDE, "sem_rede"))
            },
            listarMidias = { listOf(foto(id = "m-guardada", estado = "aprovada", motivo = null, podePedir = false)) },
            recursoLigado = true,
            escopo = CoroutineScope(Dispatchers.Unconfined),
        )
        vm.carregar().join()
        vm.escolher("content://foto/ficticia")
        assertTrue(vm.etapa.value is EtapaDaFoto.Falhou)
        assertEquals(1, envios.size)

        vm.definirRecursoLigado(false)
        vm.tentarDeNovo()

        assertEquals(1, envios.size)
        assertEquals(EtapaDaFoto.Parada, vm.etapa.value)
        assertEquals(TextosDaFotoDePerfil.ERRO_RECURSO_DESLIGADO, vm.situacao.value.aviso)
        assertTrue(vm.situacao.value.podeRemover)
    }

    // ---- fsidGZJ9 (parecer Prumo): limpeza do JPEG temporario da camera em todos os desfechos ----

    @Test
    fun `temporario da camera e apagado logo apos confirmar recorte e preparar JPEG`() = runBlocking {
        val temp = kotlin.io.path.createTempFile("camera-sucesso-", ".jpg").toFile()
        var existiaDurantePreparo = false
        val vm = FotoDePerfilViewModel(
            prepararJpeg = { throw AssertionError("devia usar prepararJpegComRecorte") },
            prepararJpegComRecorte = { _, _ ->
                existiaDurantePreparo = temp.exists()
                jpeg
            },
            enviar = { _, _ -> SaidaDoEnvioDaFoto.Enviada(midia) },
            escopo = CoroutineScope(Dispatchers.Unconfined),
        )

        vm.selecionarParaRecorte("content://camera/1", aoEncerrarReferencia = { temp.delete() })
        assertTrue(temp.exists())

        vm.confirmarRecorte(RecorteQuadradoDaFoto.CENTRALIZADO)

        assertTrue(existiaDurantePreparo)
        assertEquals(false, temp.exists())
        assertEquals(EtapaDaFoto.Enviada(midia), vm.etapa.value)
    }

    @Test
    fun `temporario da camera e apagado tambem quando o preparo falha`() = runBlocking {
        val temp = kotlin.io.path.createTempFile("camera-falha-", ".jpg").toFile()
        val vm = FotoDePerfilViewModel(
            prepararJpeg = { throw AssertionError("devia usar prepararJpegComRecorte") },
            prepararJpegComRecorte = { _, _ -> error("imagem corrompida") },
            enviar = { _, _ -> throw AssertionError("nao devia enviar") },
            escopo = CoroutineScope(Dispatchers.Unconfined),
        )

        vm.selecionarParaRecorte("content://camera/2", aoEncerrarReferencia = { temp.delete() })
        vm.confirmarRecorte(RecorteQuadradoDaFoto.CENTRALIZADO)

        assertEquals(false, temp.exists())
        assertTrue(vm.etapa.value is EtapaDaFoto.Falhou)
    }

    @Test
    fun `temporario da camera e apagado ao cancelar recorte, ao desligar chave e no onCleared`() = runBlocking {
        val vm = FotoDePerfilViewModel(
            prepararJpeg = { jpeg },
            enviar = { _, _ -> SaidaDoEnvioDaFoto.Enviada(midia) },
            escopo = CoroutineScope(Dispatchers.Unconfined),
        )

        val tempCancelar = kotlin.io.path.createTempFile("camera-cancelar-", ".jpg").toFile()
        vm.selecionarParaRecorte("content://camera/3", aoEncerrarReferencia = { tempCancelar.delete() })
        vm.cancelarRecorte()
        assertEquals(false, tempCancelar.exists())

        val tempChave = kotlin.io.path.createTempFile("camera-chave-", ".jpg").toFile()
        vm.selecionarParaRecorte("content://camera/4", aoEncerrarReferencia = { tempChave.delete() })
        vm.definirRecursoLigado(false)
        assertEquals(false, tempChave.exists())

        vm.definirRecursoLigado(true)
        val tempCleared = kotlin.io.path.createTempFile("camera-cleared-", ".jpg").toFile()
        vm.selecionarParaRecorte("content://camera/5", aoEncerrarReferencia = { tempCleared.delete() })
        val onCleared = androidx.lifecycle.ViewModel::class.java.getDeclaredMethod("onCleared")
        onCleared.isAccessible = true
        onCleared.invoke(vm)
        assertEquals(false, tempCleared.exists())
    }

    @Test
    fun `falha recuperavel de memoria no preparo mostra erro, limpa temporario e permite escolher outra`() = runBlocking {
        val temp = kotlin.io.path.createTempFile("camera-oom-", ".jpg").toFile()
        val vm = FotoDePerfilViewModel(
            prepararJpeg = { jpeg },
            prepararJpegComRecorte = { _, _ ->
                PreparadorDeJpegDaFoto.executarComLimiteDeMemoria {
                    throw OutOfMemoryError("simulado no preparo")
                }
            },
            enviar = { _, _ -> SaidaDoEnvioDaFoto.Enviada(midia) },
            escopo = CoroutineScope(Dispatchers.Unconfined),
        )

        vm.selecionarParaRecorte("content://camera/oom", aoEncerrarReferencia = { temp.delete() })
        vm.confirmarRecorte(RecorteQuadradoDaFoto(zoom = 8.0))

        assertEquals(EtapaDaFoto.Falhou(TextosDaFotoDePerfil.ERRO_IMAGEM_INVALIDA), vm.etapa.value)
        assertEquals(false, temp.exists())
        vm.escolherOutra()
        assertEquals(EtapaDaFoto.Parada, vm.etapa.value)
    }

    @Test
    fun `UdW2cdnZ - remover aciona limpeza da foto local apos sucesso no servidor e nao limpa em falha`() = runBlocking {
        var limpezasLocais = 0
        var falharNoServidor = true
        var existeNoServidor = true
        val vm = FotoDePerfilViewModel(
            prepararJpeg = { jpeg },
            enviar = { _, _ -> SaidaDoEnvioDaFoto.Enviada(midia) },
            listarMidias = {
                if (existeNoServidor) listOf(foto(id = "m-local", estado = "aprovada", motivo = null, podePedir = false)) else emptyList()
            },
            removerMidia = { id ->
                if (falharNoServidor) {
                    throw ErroDaApi(CodigoErroAPI.SEM_REDE, "sem_rede", null, "offline")
                }
                existeNoServidor = false
                foto(id = id, estado = "removida", motivo = null, podePedir = false)
            },
            aoRemoverFotoLocal = {
                limpezasLocais++
                true
            },
            escopo = CoroutineScope(Dispatchers.Unconfined),
        )
        vm.carregar().join()

        vm.remover().join()
        assertEquals(0, limpezasLocais)

        falharNoServidor = false
        vm.remover().join()
        assertEquals(1, limpezasLocais)
        assertEquals(null, vm.situacao.value.midia)
        assertEquals(null, vm.situacao.value.aviso)
    }

    @Test
    fun `UdW2cdnZ - limpeza local retornando false propaga aviso e nao declara remocao integral sem erro`() = runBlocking {
        var existeNoServidor = true
        val vm = FotoDePerfilViewModel(
            prepararJpeg = { jpeg },
            enviar = { _, _ -> SaidaDoEnvioDaFoto.Enviada(midia) },
            listarMidias = {
                if (existeNoServidor) listOf(foto(id = "m-local-falso", estado = "aprovada", motivo = null, podePedir = false)) else emptyList()
            },
            removerMidia = { id ->
                existeNoServidor = false
                foto(id = id, estado = "removida", motivo = null, podePedir = false)
            },
            aoRemoverFotoLocal = { false },
            escopo = CoroutineScope(Dispatchers.Unconfined),
        )
        vm.carregar().join()

        vm.remover().join()

        assertEquals(null, vm.situacao.value.midia)
        assertEquals(TextosDaFotoDePerfil.ERRO_REMOCAO_LOCAL_PENDENTE, vm.situacao.value.aviso)
        assertEquals(false, vm.situacao.value.removendo)
    }

    @Test
    fun `UdW2cdnZ - excecao na limpeza local propaga aviso sem mascarar sucesso integral`() = runBlocking {
        var existeNoServidor = true
        val vm = FotoDePerfilViewModel(
            prepararJpeg = { jpeg },
            enviar = { _, _ -> SaidaDoEnvioDaFoto.Enviada(midia) },
            listarMidias = {
                if (existeNoServidor) listOf(foto(id = "m-local-erro", estado = "aprovada", motivo = null, podePedir = false)) else emptyList()
            },
            removerMidia = { id ->
                existeNoServidor = false
                foto(id = id, estado = "removida", motivo = null, podePedir = false)
            },
            aoRemoverFotoLocal = { throw java.io.IOException("disco bloqueado") },
            escopo = CoroutineScope(Dispatchers.Unconfined),
        )
        vm.carregar().join()

        vm.remover().join()

        assertEquals(null, vm.situacao.value.midia)
        assertEquals(TextosDaFotoDePerfil.ERRO_REMOCAO_LOCAL_PENDENTE, vm.situacao.value.aviso)
        assertEquals(false, vm.situacao.value.removendo)
    }

    @Test
    fun `UdW2cdnZ - CancellationException na limpeza local e propagada sem virar aviso`() = runBlocking {
        val vm = FotoDePerfilViewModel(
            prepararJpeg = { jpeg },
            enviar = { _, _ -> SaidaDoEnvioDaFoto.Enviada(midia) },
            listarMidias = { listOf(foto(id = "m-local-cancel", estado = "aprovada", motivo = null, podePedir = false)) },
            removerMidia = { id -> foto(id = id, estado = "removida", motivo = null, podePedir = false) },
            aoRemoverFotoLocal = { throw kotlinx.coroutines.CancellationException("cancelado no teste") },
            escopo = CoroutineScope(Dispatchers.Unconfined),
        )
        vm.carregar().join()

        val job = vm.remover()
        job.join()

        assertTrue(job.isCancelled)
        assertEquals(null, vm.situacao.value.aviso)
        assertEquals(false, vm.situacao.value.removendo)
    }

    @Test
    fun `UdW2cdnZ - tentarLimparFotoLocalNovamente com chave desligada e midia nula repete somente limpeza local`() = runBlocking {
        var existeNoServidor = true
        var chamadasRemotas = 0
        var chamadasLocais = 0
        var modoLocal = "false"
        val vm = FotoDePerfilViewModel(
            prepararJpeg = { jpeg },
            enviar = { _, _ -> throw AssertionError("não devia enviar") },
            listarMidias = {
                if (existeNoServidor) listOf(foto(id = "m-retry-local", estado = "aprovada", motivo = null, podePedir = false)) else emptyList()
            },
            removerMidia = { id ->
                chamadasRemotas++
                existeNoServidor = false
                foto(id = id, estado = "removida", motivo = null, podePedir = false)
            },
            aoRemoverFotoLocal = {
                chamadasLocais++
                when (modoLocal) {
                    "false" -> false
                    "erro" -> throw java.io.IOException("falha de E/S")
                    else -> true
                }
            },
            recursoLigado = false,
            escopo = CoroutineScope(Dispatchers.Unconfined),
        )
        vm.carregar().join()

        vm.remover().join()
        assertEquals(1, chamadasRemotas)
        assertEquals(1, chamadasLocais)
        assertEquals(null, vm.situacao.value.midia)
        assertEquals(false, vm.situacao.value.podeEscolherFoto)
        assertEquals(false, vm.situacao.value.podeRemover)
        assertTrue(vm.situacao.value.remocaoLocalPendente)
        assertTrue(vm.situacao.value.podeTentarLimpezaLocalNovamente)
        assertEquals(TextosDaFotoDePerfil.ERRO_REMOCAO_LOCAL_PENDENTE, vm.situacao.value.aviso)

        modoLocal = "erro"
        vm.tentarLimparFotoLocalNovamente().join()
        assertEquals(1, chamadasRemotas)
        assertEquals(2, chamadasLocais)
        assertEquals(false, vm.situacao.value.podeEscolherFoto)
        assertTrue(vm.situacao.value.remocaoLocalPendente)
        assertTrue(vm.situacao.value.podeTentarLimpezaLocalNovamente)
        assertEquals(TextosDaFotoDePerfil.ERRO_REMOCAO_LOCAL_PENDENTE, vm.situacao.value.aviso)

        modoLocal = "ok"
        vm.tentarLimparFotoLocalNovamente().join()
        assertEquals(1, chamadasRemotas)
        assertEquals(3, chamadasLocais)
        assertEquals(false, vm.situacao.value.podeEscolherFoto)
        assertEquals(false, vm.situacao.value.remocaoLocalPendente)
        assertEquals(false, vm.situacao.value.podeTentarLimpezaLocalNovamente)
        assertEquals(null, vm.situacao.value.aviso)

        // Sem pendência, nova chamada é no-op.
        vm.tentarLimparFotoLocalNovamente().join()
        assertEquals(1, chamadasRemotas)
        assertEquals(3, chamadasLocais)
    }
}
