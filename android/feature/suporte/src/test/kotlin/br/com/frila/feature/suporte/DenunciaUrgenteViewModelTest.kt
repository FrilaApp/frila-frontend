package br.com.frila.feature.suporte

import br.com.frila.core.dominio.modelo.CodigoErroAPI
import br.com.frila.core.dominio.modelo.ConteudoDenunciado
import br.com.frila.core.dominio.modelo.MotivoDenuncia
import br.com.frila.core.dominio.modelo.PapelDeQuemAvisa
import br.com.frila.core.dominio.modelo.PareceMenor
import br.com.frila.core.dominio.modelo.RepresentacaoDeQuemAvisa
import br.com.frila.core.dominio.modelo.TipoDeAlvo
import br.com.frila.core.rede.DenunciarDto
import br.com.frila.core.rede.ErroDaApi
import br.com.frila.core.rede.ProtocoloDto
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.runBlocking
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test

class DenunciaUrgenteViewModelTest {
    private val protocolo = ProtocoloDto("6f1c2a4e-1111-2222-3333-444455556666", "denuncia", "2026-11-10T12:00:00Z", "2026-11-12")
    private val comPrazo = protocolo.copy(conteudoOculto = true, decidirAte = "2026-11-12T12:00:00+00:00")
    private val corpos = mutableListOf<DenunciarDto>()

    private fun viewModel(
        ligado: Boolean = true,
        fotoId: String? = "foto",
        chaves: ChavesIncertas = ChavesIncertas.Nenhuma,
        vagaDoTurno: suspend (String) -> String? = { "vaga-do-turno" },
        alvo: TipoDeAlvo = TipoDeAlvo.ESTABELECIMENTO,
        vagaId: String? = null,
        turnoId: String? = null,
        chamadaId: String? = null,
        denunciar: suspend (DenunciarDto) -> ProtocoloDto = { comPrazo },
    ): DenunciaViewModel {
        var numero = 0
        return DenunciaViewModel(
            alvoTipo = alvo,
            alvoId = "11111111-1111-1111-1111-111111111111",
            denunciar = { corpos += it; denunciar(it) },
            bloquear = { _, _ -> error("não bloqueia") },
            turnoId = turnoId,
            chamadaId = chamadaId,
            fotoId = fotoId,
            vagaId = vagaId,
            gerarChave = { "chave-${++numero}-${System.nanoTime()}" },
            escopo = CoroutineScope(Dispatchers.Unconfined),
            denunciaUrgente = ligado,
            vagaDoTurno = vagaDoTurno,
            chavesIncertas = chaves,
        ).also {
            runBlocking { it.acompanharRecursos() }
            it.editarRelato("Relato com mais de dez caracteres.")
        }
    }

    @Test
    fun `desligado, nada de urgente na tela nem no corpo, e nenhum pedido a mais`() {
        val vm = viewModel(ligado = false, turnoId = "t", vagaDoTurno = { error("não pergunta") })
        assertNull(vm.estado.value.urgente)
        vm.marcarSobreAFoto(true)
        vm.responder { it.copy(pareceMenor = PareceMenor.SIM) }
        vm.escolherMotivo(MotivoDenuncia.ASSEDIO)
        vm.enviarDenuncia()
        val corpo = corpos.single()
        assertEquals("foto", corpo.midiaId)
        assertNull(corpo.conteudo)
        assertNull(corpo.papel)
        assertNull(corpo.pareceMenor)
        assertNull(corpo.vagaId)
        assertNull(vm.estado.value.frasesDaUrgente)
        assertEquals(false, vm.estado.value.equipeAvisada)
    }

    @Test
    fun `a foto vai pelo id mostrado, e sem foto identificada nao e oferecida`() {
        val vm = viewModel()
        vm.escolherMotivo(MotivoDenuncia.VIOLENCIA_MULHER)
        vm.responder { it.copy(conteudo = ConteudoDenunciado.FOTO_PERFIL) }
        vm.enviarDenuncia()
        assertEquals("foto_perfil", corpos.single().conteudo)
        assertEquals("foto", corpos.single().midiaId)
        assertEquals(false, ConteudoDenunciado.FOTO_PERFIL in viewModel(fotoId = null).estado.value.urgente!!.opcoes)
    }

    @Test
    fun `foto por motivo comum pergunta a idade, e o sim avisa que a equipe ja sabe`() {
        val vm = viewModel(denunciar = { protocolo })
        vm.marcarSobreAFoto(true)
        vm.escolherMotivo(MotivoDenuncia.ASSEDIO)
        vm.responder { it.copy(pareceMenor = PareceMenor.SIM) }
        vm.enviarDenuncia()
        assertEquals("sim", corpos.single().pareceMenor)
        assertEquals("foto", corpos.single().midiaId)
        assertNull(corpos.single().conteudo)
        assertEquals(true, vm.estado.value.equipeAvisada)
    }

    /** O que sobra do app fechado: só o que foi ao disco. */
    private class EmDisco : ChavesIncertas {
        val disco = mutableMapOf<String, String>()
        override fun chave(resumo: String) = disco[resumo]
        override fun guardar(resumo: String, chave: String) { disco[resumo] = chave }
        override fun esquecer(resumo: String) { disco.remove(resumo) }
    }

    @Test
    fun `app fechado sem resposta, o mesmo relato repete a chave, tambem depois de uma tentativa sem rede`() {
        val disco = EmDisco()
        var erro: ErroDaApi? = ErroDaApi(CodigoErroAPI.SEM_REDE, ErroDaApi.CODIGO_TEMPO_ESGOTADO, null, "x")
        fun abrirEEnviar(motivo: MotivoDenuncia) {
            val vm = viewModel(chaves = disco, denunciar = { erro?.let { throw it }; protocolo })
            vm.escolherMotivo(motivo)
            vm.enviarDenuncia()
        }
        abrirEEnviar(MotivoDenuncia.ASSEDIO)
        abrirEEnviar(MotivoDenuncia.OUTRO)
        erro = ErroDaApi(CodigoErroAPI.SEM_REDE, "sem_conexao", null, "x")
        abrirEEnviar(MotivoDenuncia.ASSEDIO)
        erro = null
        abrirEEnviar(MotivoDenuncia.ASSEDIO)

        assertEquals(corpos[0].chave, corpos[2].chave)
        assertEquals(corpos[0].chave, corpos[3].chave)
        assertNotEquals(corpos[0].chave, corpos[1].chave)
        // Confirmada a primeira, só a outra continua guardada, e o disco não tem o relato.
        assertEquals(listOf(corpos[1].chave), disco.disco.values.toList())
        assertEquals(false, disco.disco.toString().contains("Relato"))
    }

    @Test
    fun `confirmada, a chave e dada por usada`() {
        val confirmadas = mutableListOf<String>()
        val chaves = object : ChavesIncertas by ChavesIncertas.Nenhuma {
            override fun confirmar(resumo: String, chave: String) { confirmadas += chave }
        }
        val vm = viewModel(chaves = chaves)
        vm.escolherMotivo(MotivoDenuncia.ASSEDIO)
        vm.enviarDenuncia()

        assertEquals(listOf(corpos.single().chave), confirmadas)
    }

    @Test
    fun `a denuncia sai mesmo que o aparelho nao guarde a chave`() {
        val quebrado = object : ChavesIncertas {
            override fun chave(resumo: String): String? = error("disco")
            override fun guardar(resumo: String, chave: String): Unit = error("disco")
            override fun esquecer(resumo: String): Unit = error("disco")
        }
        val vm = viewModel(chaves = quebrado)
        vm.escolherMotivo(MotivoDenuncia.ASSEDIO)
        vm.enviarDenuncia()

        assertEquals(1, corpos.size)
        assertEquals(comPrazo, vm.estado.value.protocolo)
    }

    @Test
    fun `chave que chega com a tela aberta poe os motivos no fim e guarda o relato`() {
        val vm = DenunciaViewModel(
            alvoTipo = TipoDeAlvo.PROFISSIONAL,
            alvoId = "a",
            denunciar = { error("não envia") },
            bloquear = { _, _ -> error("não bloqueia") },
            denunciaUrgenteDepois = flowOf(false, true),
        )
        vm.editarRelato("Relato já escrito.")
        vm.escolherMotivo(MotivoDenuncia.OUTRO)
        assertNull(vm.estado.value.urgente)

        runBlocking { vm.acompanharRecursos() }

        assertEquals(true, vm.estado.value.urgente!!.noFim)
        assertEquals("Relato já escrito.", vm.estado.value.relato)
        assertEquals(MotivoDenuncia.OUTRO, vm.estado.value.motivo)
    }

    @Test
    fun `a vaga que chega depois de escolhido o motivo nao muda as opcoes`() {
        val vm = viewModel(turnoId = "t", vagaDoTurno = { null })
        vm.escolherMotivo(MotivoDenuncia.CONTEUDO_INTIMO)
        val antes = vm.estado.value.urgente
        runBlocking { vm.acompanharRecursos() }
        assertEquals(antes, vm.estado.value.urgente)
    }

    @Test
    fun `as opcoes sao so as do caminho por onde a pessoa chegou`() {
        assertEquals(
            listOf("foto_perfil", "texto_perfil", "nome", "nenhum"),
            viewModel(alvo = TipoDeAlvo.PROFISSIONAL).estado.value.urgente!!.opcoes.map { it.chave },
        )
        assertEquals(listOf("foto_perfil", "nome", "nenhum"), viewModel().estado.value.urgente!!.opcoes.map { it.chave })
        assertEquals(
            listOf("foto_perfil", "texto_vaga", "recado_chamada", "nome", "nenhum"),
            viewModel(turnoId = "t", chamadaId = "c").estado.value.urgente!!.opcoes.map { it.chave },
        )
    }

    @Test
    fun `sem as respostas obrigatorias nada e enviado`() {
        val vm = viewModel()
        vm.escolherMotivo(MotivoDenuncia.CONTEUDO_INTIMO)
        vm.enviarDenuncia()
        assertEquals(setOf(FaltaNaUrgente.CONTEUDO, FaltaNaUrgente.PAPEL), vm.estado.value.faltam)
        vm.responder { it.copy(conteudo = ConteudoDenunciado.NOME, papelNoIntimo = PapelDeQuemAvisa.REPRESENTANTE) }
        vm.enviarDenuncia()
        assertEquals(setOf(FaltaNaUrgente.REPRESENTACAO), vm.estado.value.faltam)
        assertEquals(emptyList<DenunciarDto>(), corpos)
    }

    @Test
    fun `envia as respostas, o texto da vaga leva a vaga e a tela mostra o prazo`() {
        val vm = viewModel(turnoId = "t")
        vm.marcarSobreAFoto(true)
        vm.escolherMotivo(MotivoDenuncia.CONTEUDO_INTIMO)
        vm.responder {
            it.copy(
                conteudo = ConteudoDenunciado.TEXTO_VAGA,
                papelNoIntimo = PapelDeQuemAvisa.REPRESENTANTE,
                representacaoNoIntimo = RepresentacaoDeQuemAvisa.ADVOGADO,
                pareceMenor = PareceMenor.NAO,
            )
        }
        vm.enviarDenuncia()
        val corpo = corpos.single()
        assertEquals("conteudo_intimo", corpo.motivo)
        assertEquals("texto_vaga", corpo.conteudo)
        assertEquals("representante", corpo.papel)
        assertEquals("advogado", corpo.representacao)
        assertEquals("nao", corpo.pareceMenor)
        assertEquals("vaga-do-turno", corpo.vagaId)
        assertNull(corpo.midiaId)
        val frases = vm.estado.value.frasesDaUrgente!!
        assertEquals(TextosDenunciaUrgente.SAIU_DO_AR.replace("{protocolo}", "6F1C2A4E").replace("{horas}", "48"), frases[0])
        assertEquals(TextosDenunciaUrgente.EM_PERIGO, frases[1])
    }

    @Test
    fun `quem responde sim a idade le a frase propria`() {
        val frase = frasesDaUrgente(comPrazo.copy(conteudoOculto = false), PareceMenor.SIM)!!.single()
        assertEquals(
            TextosDenunciaUrgente.COM_SIM.replace("{protocolo}", "6F1C2A4E").replace("{situacao}", TextosDenunciaUrgente.A_EQUIPE_JA_SABE),
            frase,
        )
        assertNull(frasesDaUrgente(protocolo, PareceMenor.SIM))
    }

    @Test
    fun `resposta mudada vira chave nova, e a mesma repete a chave`() {
        val vm = viewModel(denunciar = { throw ErroDaApi(CodigoErroAPI.SEM_REDE, ErroDaApi.CODIGO_TEMPO_ESGOTADO, null, "x") })
        vm.escolherMotivo(MotivoDenuncia.VIOLENCIA_MULHER)
        vm.responder { it.copy(conteudo = ConteudoDenunciado.NOME) }
        vm.enviarDenuncia()
        vm.enviarDenuncia()
        vm.responder { it.copy(pareceMenor = PareceMenor.NAO_SEI) }
        vm.enviarDenuncia()
        assertEquals(corpos[0].chave, corpos[1].chave)
        assertNotEquals(corpos[1].chave, corpos[2].chave)
        assertNull(corpos[0].papel)
    }

    @Test
    fun `recusada so a vaga do vinculo, a denuncia vai sem ela`() {
        var vezes = 0
        val vm = DenunciaViewModel(
            alvoTipo = TipoDeAlvo.ESTABELECIMENTO,
            alvoId = "a",
            denunciar = {
                corpos += it
                if (++vezes == 1) throw ErroDaApi(CodigoErroAPI.CAMPO_INVALIDO, "campo_invalido", "vaga_id", "x")
                comPrazo
            },
            bloquear = { _, _ -> error("não bloqueia") },
            vagaId = "v",
            enviarVagaId = true,
            escopo = CoroutineScope(Dispatchers.Unconfined),
            denunciaUrgente = true,
        )
        vm.editarRelato("Relato com mais de dez caracteres.")
        vm.escolherMotivo(MotivoDenuncia.VIOLENCIA_MULHER)
        vm.responder { it.copy(conteudo = ConteudoDenunciado.NOME) }
        vm.enviarDenuncia()
        assertEquals(listOf("v", null), corpos.map { it.vagaId })
        assertEquals(corpos[0].chave, corpos[1].chave)
    }

    @Test
    fun `na denuncia comum, recusada so a vaga, ela vai sem a vaga uma vez so`() {
        listOf(1, 2).forEach { recusas ->
            corpos.clear()
            var vezes = 0
            val vm = DenunciaViewModel(
                alvoTipo = TipoDeAlvo.ESTABELECIMENTO,
                alvoId = "a",
                denunciar = {
                    corpos += it
                    if (++vezes <= recusas) throw ErroDaApi(CodigoErroAPI.CAMPO_INVALIDO, "campo_invalido", "vaga_id", "x")
                    comPrazo
                },
                bloquear = { _, _ -> error("não bloqueia") },
                vagaId = "v",
                enviarVagaId = true,
                escopo = CoroutineScope(Dispatchers.Unconfined),
                denunciaUrgente = false,
            )
            vm.escolherMotivo(MotivoDenuncia.ASSEDIO)
            vm.editarRelato("Relato com mais de dez caracteres.")

            vm.enviarDenuncia()

            assertEquals(listOf("v", null), corpos.map { it.vagaId })
            assertEquals(corpos[0].chave, corpos[1].chave)
            assertEquals(recusas == 1, vm.estado.value.protocolo != null)
        }
    }
}
