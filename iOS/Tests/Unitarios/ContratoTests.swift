@testable import FrilaDados
import Foundation
import FrilaDominio
import Testing

@Suite("Contrato 0.2.45")
struct ContratoTests {
    static func objeto(_ valor: some Encodable) throws -> NSDictionary {
        let dados = try JSONEncoder().encode(valor)
        return try #require(JSONSerialization.jsonObject(with: dados) as? NSDictionary)
    }

    static func fixture(_ nome: String) throws -> NSDictionary {
        try #require(JSONSerialization.jsonObject(with: FixturesDoContrato.dados(nome)) as? NSDictionary)
    }

    /// O `a_caminho_em` das fixtures do turno, do painel e do resultado do aviso.
    static let aCaminho = ContratoAPI.instante("2026-10-09T19:40:12Z")

    @Test("As fixtures declaram a versão do contrato espelhado")
    func versao() throws {
        struct Versao: Decodable { let version: String }
        #expect(try FixturesDoContrato.carregar("contract-version", como: Versao.self).version == "0.2.125")
    }

    @Test("Fixtures da 0.2.31 cobrem turno cancelado, avaliação dada e servidor anterior")
    func camposOpcionaisDoTurno() throws {
        func primeiro(_ nome: String) throws -> NSDictionary {
            let lista = try #require(JSONSerialization.jsonObject(with: FixturesDoContrato.dados(nome)) as? [NSDictionary])
            return try #require(lista.first)
        }
        let anterior = try primeiro("turnos")
        #expect(anterior["estado"] == nil && anterior["avaliacao"] == nil)
        let cancelado = try primeiro("turnos-cancelados")
        #expect(cancelado["estado"] as? String == "cancelada")
        #expect(cancelado["avaliacao"] is NSNull)
        let avaliado = try primeiro("turnos-avaliados")
        #expect(avaliado["estado"] as? String == "cumprida")
        let avaliacaoEsperada = try Self.fixture("avaliacao")
        #expect(avaliado["avaliacao"] as? NSDictionary == avaliacaoEsperada)
        #expect(avaliado["pode_avaliar"] as? Bool == false)
    }

    @Test("Conta, perfil e estabelecimento do contrato viram domínio")
    func contaEPerfil() throws {
        let conta = try FixturesDoContrato.carregar("usuario", como: ContratoAPI.UsuarioDTO.self).dominio()
        #expect(try conta.nascimento == DataCivil("1998-04-12"))
        #expect(conta.estado == .ativa)

        let perfil = try FixturesDoContrato.carregar("perfil-profissional", como: ContratoAPI.PerfilProfissionalDTO.self).dominio()
        #expect(perfil.usuarioID == conta.id)
        let todasViramANoite = perfil.disponibilidades.allSatisfy(\.atravessaMeiaNoite)
        #expect(todasViramANoite)
        #expect(perfil.reputacao.turnosRealizados == 7)

        let publico = try FixturesDoContrato.carregar("perfil-publico", como: ContratoAPI.PerfilPublicoDTO.self).dominio()
        #expect(publico.tipo == .profissional)

        let casa = try FixturesDoContrato.carregar("estabelecimento", como: ContratoAPI.EstabelecimentoDTO.self).dominio()
        #expect(casa.regiaoAdministrativa == "Plano Piloto")
        let meuEstabelecimento = try FixturesDoContrato.carregar("meu-estabelecimento", como: ContratoAPI.MeuEstabelecimentoDTO.self).dominio()
        #expect(meuEstabelecimento.regiaoAdministrativa == "Plano Piloto")
        #expect(meuEstabelecimento.documento.isEmpty)
        let casas = try FixturesDoContrato.carregar("meus-estabelecimentos", como: [ContratoAPI.EstabelecimentoDaContaDTO].self)
        #expect(casas.map { $0.dominio().papel } == [.administrador])
    }

    @Test("Vagas, candidatura e turno do contrato viram domínio")
    func vagasETurno() throws {
        let vaga = try FixturesDoContrato.carregar("vaga", como: ContratoAPI.VagaDTO.self).dominio()
        #expect(vaga.estabelecimento.tipo == .estabelecimento)
        #expect(vaga.traje != nil && vaga.observacoes == nil)
        #expect(vaga.regiaoAdministrativa == "Plano Piloto")
        #expect(!vaga.oculta)

        let lista = try FixturesDoContrato.carregar("vagas-abertas", como: [ContratoAPI.VagaNaListaDTO].self).map { try $0.dominio() }
        #expect(lista.first?.id == vaga.id)
        #expect(lista.first?.regiaoAdministrativa == "Plano Piloto")

        let publicada = try FixturesDoContrato.carregar("vaga-publicada", como: ContratoAPI.VagaPublicadaDTO.self).dominio()
        #expect(publicada.posicoes.count == vaga.posicoes)

        let urgencia = try FixturesDoContrato.carregar("candidatura-urgencia", como: ContratoAPI.CandidaturaDTO.self).dominio()
        #expect(urgencia.estado == .confirmada && urgencia.turnoID != nil)
        let selecao = try FixturesDoContrato.carregar("candidatura-selecao", como: ContratoAPI.CandidaturaDTO.self).dominio()
        #expect(selecao.estado == .pendente && selecao.turnoID == nil)

        let turno = try #require(try FixturesDoContrato.carregar("turnos", como: [ContratoAPI.TurnoDTO].self).first?.dominio())
        #expect(turno.checkin?.tipo == .geolocalizado)
        #expect(turno.checkin?.distanciaMetros == 38)
        #expect(turno.checkout == nil)
        #expect(turno.contato == nil)
        #expect(turno.vaga.id == vaga.id)
        #expect(turno.vaga.regiaoAdministrativa == "Plano Piloto")
        #expect(turno.aCaminhoEm == Self.aCaminho)

        #expect(turno.contatoVisivelAte == nil)
    }

    @Test("Painel, registro, avaliação e configuração do contrato viram domínio")
    func painelEOutros() throws {
        let painel = try FixturesDoContrato.carregar("painel", como: ContratoAPI.PainelDTO.self).dominio()
        let noPainel = try #require(painel.vagas.first)
        #expect(!noPainel.oculta)
        #expect(noPainel.vaga.regiaoAdministrativa == "Plano Piloto")
        let posicoes = noPainel.posicoes
        #expect(posicoes.map(\.estado) == [.confirmada, .aberta])
        #expect(posicoes.last?.profissional == nil)
        // Só a posição com turno pode ter o aviso de "a caminho" (0.2.25).
        #expect(posicoes.map(\.aCaminhoEm) == [Self.aCaminho, nil])

        let registro = try FixturesDoContrato.carregar("resultado-registro", como: ContratoAPI.ResultadoRegistroDTO.self).dominio()
        #expect(registro.verificacao == .verificado)
        _ = try FixturesDoContrato.carregar("avaliacao", como: ContratoAPI.AvaliacaoDTO.self).dominio()

        let configuracao = try FixturesDoContrato.carregar("configuracao-do-app", como: ContratoAPI.ConfiguracaoDoAppDTO.self).dominio()
        #expect(configuracao.versaoMinima == "0.1.0")
    }

    @Test("Painel decodifica com e sem campos de checkin e cancelamento (contrato 0.2.31)")
    func painelCheckinECancelamento() throws {
        // 1. Fixture legado (servidor anterior à 0.2.31)
        let painelLegado = try FixturesDoContrato.carregar("painel", como: ContratoAPI.PainelDTO.self).dominio()
        let posicoesLegado = try #require(painelLegado.vagas.first?.posicoes)
        #expect(posicoesLegado[0].checkinEm == nil)
        #expect(posicoesLegado[0].checkinTipo == nil)
        #expect(posicoesLegado[0].checkinConfirmadoEm == nil)
        #expect(posicoesLegado[0].cancelamento == nil)

        // 2. Fixture com presença
        let painelPresenca = try FixturesDoContrato.carregar("painel-com-presenca", como: ContratoAPI.PainelDTO.self).dominio()
        let posicoesPresenca = try #require(painelPresenca.vagas.first?.posicoes)
        #expect(posicoesPresenca[0].checkinEm != nil)
        #expect(posicoesPresenca[0].checkinTipo == .geolocalizado)
        #expect(posicoesPresenca[0].checkinConfirmadoEm == nil)
        #expect(posicoesPresenca[0].cancelamento == nil)

        // 3. Fixture com cancelamento
        let painelCancelamento = try FixturesDoContrato.carregar("painel-com-cancelamento", como: ContratoAPI.PainelDTO.self).dominio()
        let posicoesCancelamento = try #require(painelCancelamento.vagas.first?.posicoes)
        let cancelada = posicoesCancelamento[0]
        #expect(cancelada.estado == .cancelada)
        #expect(cancelada.checkinEm != nil)
        #expect(cancelada.checkinTipo == .geolocalizado)
        let detCancelamento = try #require(cancelada.cancelamento)
        #expect(detCancelamento.causa == .profissional)
        #expect(detCancelamento.falta == false)
        #expect(detCancelamento.motivo == "Não poderei comparecer.")

        // 4. Causa desconhecida decodifica como .outro sem derrubar o app
        let jsonCausaDesconhecida = """
        {
            "causa": "mudanca_futura_do_backend",
            "falta": true,
            "motivo": null,
            "cancelada_em": "2026-10-08T18:00:00Z"
        }
        """
        let decodificado = try ContratoAPI.decodificador().decode(ContratoAPI.CancelamentoDaPosicaoDTO.self, from: Data(jsonCausaDesconhecida.utf8))
        #expect(decodificado.causa == .outro)
        #expect(decodificado.dominio().causa == .outro)
        #expect(decodificado.falta == true)

        // 5. checkin_tipo com valor desconhecido não derruba o painel inteiro e vira nil
        let dadosPresenca = try FixturesDoContrato.dados("painel-com-presenca")
        let textoPresenca = try #require(String(data: dadosPresenca, encoding: .utf8))
        let textoComTipoDesconhecido = textoPresenca.replacingOccurrences(
            of: "\"checkin_tipo\": \"geolocalizado\"",
            with: "\"checkin_tipo\": \"tipo_futuro_desconhecido\""
        )
        let painelComTipoDesconhecido = try ContratoAPI.decodificador().decode(
            ContratoAPI.PainelDTO.self,
            from: Data(textoComTipoDesconhecido.utf8)
        ).dominio()
        let posicoesDesconhecido = try #require(painelComTipoDesconhecido.vagas.first?.posicoes)
        #expect(posicoesDesconhecido[0].checkinEm != nil)
        #expect(posicoesDesconhecido[0].checkinTipo == nil)
    }

    @Test("Todo erro de erros.json tem código conhecido pelo app")
    func erros() throws {
        let envelopes = try FixturesDoContrato.carregar("erros", como: [EnvelopeErroAPI].self)
        let desconhecidos = envelopes.filter { DecodificadorErroAPI.mapear(codigo: $0.code, detalhes: $0.details).codigo == .desconhecido }
        #expect(desconhecidos.map(\.code) == [])
    }

    @Test("criar_conta manda termos_versao e nenhuma data de aceite")
    func criarConta() throws {
        let cadastro = CadastroConta(nome: "Ana Cunha", nascimento: try DataCivil("1998-04-12"), perfil: .profissional, versaoTermos: "2026-09-22")
        let corpo = try Self.objeto(ContratoAPI.CriarConta(cadastro))
        #expect(corpo == (try Self.fixture("requisicao-criar-conta")))
        #expect(corpo["documento"] == nil)
        #expect(corpo["plataforma"] == nil)
        #expect(corpo["versao_app"] == nil)
    }

    @Test("criar_conta envia CPF opcional, plataforma iOS e versão do app")
    func criarContaComDocumento() throws {
        let cadastro = CadastroConta(
            nome: "Ana Cunha",
            nascimento: try DataCivil("1998-04-12"),
            perfil: .profissional,
            versaoTermos: "2026-11-16",
            documento: "529.982.247-25",
            documentoProfissionalObrigatorio: true
        )
        let corpo = try Self.objeto(ContratoAPI.CriarConta(cadastro))
        #expect(corpo["documento"] as? String == "529.982.247-25")
        #expect(corpo["plataforma"] as? String == "ios")
        #expect(corpo["versao_app"] != nil)
    }

    @Test("recurso de documento profissional ausente permanece desligado e reconhece o valor explícito")
    func recursoDocumentoProfissionalComPadraoDesligado() throws {
        let ausente = try JSONDecoder().decode(
            ContratoAPI.RecursosDoAppDTO.self,
            from: Data(#"{}"#.utf8)
        )
        let ligado = try JSONDecoder().decode(
            ContratoAPI.RecursosDoAppDTO.self,
            from: Data(#"{"documento_profissional_obrigatorio":true}"#.utf8)
        )

        #expect(!ausente.dominio().documentoProfissionalObrigatorio)
        #expect(ligado.dominio().documentoProfissionalObrigatorio)
    }

    @Test("Usuario decodifica sem o campo, com nulo, com texto vazio e com o telefone legado", arguments: [
        ("", nil as String?), (#""telefone":null,"#, nil), (#""telefone":"","#, nil), (#""telefone":"+5561988887777","#, "+5561988887777"),
    ])
    func usuarioComOuSemTelefone(campo: String, esperado: String?) throws {
        let json = #"{"id":"10000000-0000-0000-0000-000000000001","perfil":"profissional","nome":"Ana",\#(campo)"email":"ana@frila.app","nascimento":"1998-04-12","estado":"ativa"}"#
        let conta = try ContratoAPI.decodificador().decode(ContratoAPI.UsuarioDTO.self, from: Data(json.utf8)).dominio()
        #expect(conta.telefone == esperado)
        #expect(conta.documentoMascarado == nil)
        #expect(conta.faltaDocumento == nil)
        // O mesmo vale para o que fica guardado no aparelho.
        #expect(try JSONDecoder().decode(Conta.self, from: JSONEncoder().encode(conta)) == conta)
    }

    @Test("Usuario preserva máscara e pendência do documento, inclusive ao trocar termos")
    func usuarioComDocumentoMascarado() throws {
        let json = #"{"id":"10000000-0000-0000-0000-000000000001","perfil":"profissional","nome":"Teste","email":"teste@exemplo.test","nascimento":"1998-04-12","estado":"ativa","falta_documento":false,"documento_mascarado":"***.***.***-**"}"#
        let conta = try ContratoAPI.decodificador().decode(ContratoAPI.UsuarioDTO.self, from: Data(json.utf8)).dominio()
        #expect(conta.documentoMascarado == "***.***.***-**")
        #expect(conta.faltaDocumento == false)
        let atualizada = conta.comTermosVersao("2026-11-16")
        #expect(atualizada.documentoMascarado == conta.documentoMascarado)
        #expect(atualizada.faltaDocumento == conta.faltaDocumento)
        #expect(try JSONDecoder().decode(Conta.self, from: JSONEncoder().encode(conta)) == conta)
    }

    @Test("criar_conta codifica sinal_idade com cada um dos 3 valores e omite a chave sem sinal")
    func criarContaSinalIdade() throws {
        let base = CadastroConta(
            nome: "Ana Cunha",
            nascimento: try DataCivil("1998-04-12"),
            perfil: .profissional,
            versaoTermos: "2026-09-22"
        )

        // Sem sinal: a chave é omitida do corpo JSON
        let semSinal = try Self.objeto(ContratoAPI.CriarConta(base))
        #expect(semSinal["sinal_idade"] == nil)

        // Com cada um dos 3 valores do contrato 0.2.45
        let dezoitoOuMais = CadastroConta(
            nome: base.nome, nascimento: base.nascimento,
            perfil: base.perfil, versaoTermos: base.versaoTermos, sinalIdade: .dezoitoOuMais
        )
        let objDezoito = try Self.objeto(ContratoAPI.CriarConta(dezoitoOuMais))
        #expect(objDezoito["sinal_idade"] as? String == "dezoito_ou_mais")

        let recusou = CadastroConta(
            nome: base.nome, nascimento: base.nascimento,
            perfil: base.perfil, versaoTermos: base.versaoTermos, sinalIdade: .recusou
        )
        let objRecusou = try Self.objeto(ContratoAPI.CriarConta(recusou))
        #expect(objRecusou["sinal_idade"] as? String == "recusou")

        let indisponivel = CadastroConta(
            nome: base.nome, nascimento: base.nascimento,
            perfil: base.perfil, versaoTermos: base.versaoTermos, sinalIdade: .indisponivel
        )
        let objIndisponivel = try Self.objeto(ContratoAPI.CriarConta(indisponivel))
        #expect(objIndisponivel["sinal_idade"] as? String == "indisponivel")
    }

    @Test("Perfil profissional sai no formato do contrato, com janela que atravessa a meia-noite")
    func perfilProfissional() throws {
        let garcom = try #require(UUID(uuidString: "20000000-0000-0000-0000-000000000001"))
        let bartender = try #require(UUID(uuidString: "20000000-0000-0000-0000-000000000002"))
        let noite = { (dia: Int) throws in JanelaDeDisponibilidade(diaDaSemana: dia, inicio: try HoraDoDia("18:00"), fim: try HoraDoDia("02:00")) }
        let dados = DadosPerfilProfissional(funcoes: [garcom], pontoBase: try Coordenada(latitude: -15.8267, longitude: -47.9218), disponibilidades: [try noite(5), try noite(6)])
        #expect(try Self.objeto(ContratoAPI.DadosPerfilProfissionalDTO(dados)) == Self.fixture("requisicao-criar-perfil-profissional"))

        let alteracao = AlteracaoPerfilProfissional(funcoes: [garcom, bartender])
        #expect(try Self.objeto(ContratoAPI.AlteracaoPerfilProfissionalDTO(alteracao)) == Self.fixture("requisicao-atualizar-perfil-profissional"))
    }

    @Test("Cadastro do estabelecimento e publicação da vaga saem no formato do contrato")
    func estabelecimentoEVaga() throws {
        let ponto = try Coordenada(latitude: -15.8121, longitude: -47.8997)
        let endereco = "CLS 405, Asa Sul, Brasília - DF"
        let cadastro = CadastroEstabelecimento(
            nome: "Bistrô Ipê", documento: "12345678000190", tipo: .foodService, endereco: endereco,
            regiaoAdministrativa: "Plano Piloto", ponto: ponto
        )
        #expect(try Self.objeto(ContratoAPI.CadastroEstabelecimentoDTO(cadastro)) == Self.fixture("requisicao-cadastrar-estabelecimento"))

        let inicio = Date(timeIntervalSince1970: 1_791_579_600)
        let publicacao = PublicacaoVaga(
            estabelecimentoID: try #require(UUID(uuidString: "30000000-0000-0000-0000-000000000001")),
            funcaoID: try #require(UUID(uuidString: "20000000-0000-0000-0000-000000000001")),
            periodo: try Periodo(inicio: inicio, fim: inicio.addingTimeInterval(14_400)),
            local: endereco, regiaoAdministrativa: "Plano Piloto", ponto: ponto, valor: Dinheiro(centavos: 12000), posicoes: 2,
            inclusos: Inclusos(refeicao: true, transporte: false, exigeMaterialProprio: false),
            responsavelLocal: "Marina", traje: "Camisa preta e calça escura", participaRateio: true,
            chave: try #require(UUID(uuidString: "90000000-0000-0000-0000-000000000001"))
        )
        #expect(try Self.objeto(ContratoAPI.NovaVaga(publicacao)) == Self.fixture("requisicao-publicar-vaga"))
    }

    @Test("Vaga ocultada pela moderação chega com oculta e com o estado do ciclo de vida (0.2.23)")
    func vagaOculta() throws {
        let vaga = try FixturesDoContrato.carregar("vaga-oculta", como: ContratoAPI.VagaDTO.self).dominio()
        #expect(vaga.oculta)
        #expect(vaga.estado == .publicada)
    }

    @Test("O modo seleção sai em publicar_vaga como o contrato escreve (0.2.24)")
    func modoSelecao() throws {
        let inicio = Date(timeIntervalSince1970: 1_791_579_600)
        let publicacao = PublicacaoVaga(
            estabelecimentoID: UUID(), funcaoID: UUID(), periodo: try Periodo(inicio: inicio, fim: inicio.addingTimeInterval(14_400)),
            local: "CLS 405", regiaoAdministrativa: "Plano Piloto", ponto: try Coordenada(latitude: -15.8121, longitude: -47.8997),
            valor: Dinheiro(centavos: 12000), posicoes: 1,
            inclusos: Inclusos(refeicao: false, transporte: false, exigeMaterialProprio: false),
            responsavelLocal: "Marina", modo: .selecao, chave: UUID()
        )
        #expect(try Self.objeto(ContratoAPI.NovaVaga(publicacao))["modo"] as? String == "selecao")
    }

    @Test("avisar_a_caminho manda só o turno e devolve o instante gravado (0.2.25)")
    func aCaminho() throws {
        let turno = try #require(UUID(uuidString: "60000000-0000-0000-0000-000000000001"))
        #expect(try Self.objeto(ContratoAPI.ID("turno_id", turno)) == Self.fixture("requisicao-avisar-a-caminho"))

        let resultado = try FixturesDoContrato.carregar("resultado-a-caminho", como: ContratoAPI.ResultadoACaminhoDTO.self).dominio()
        #expect(resultado == ResultadoACaminho(turnoID: turno, aCaminhoEm: try #require(Self.aCaminho)))
    }

    @Test("Registro de presença manda distancia_m nulo, e avaliar não manda chave")
    func presencaEAvaliacao() throws {
        let turno = try #require(UUID(uuidString: "60000000-0000-0000-0000-000000000001"))
        let presenca = ContratoAPI.RegistroDePresenca(turnoID: turno, distanciaMetros: nil, registradoEm: ContratoAPI.texto(Date(timeIntervalSince1970: 1_791_579_151)))
        #expect(try Self.objeto(presenca) == Self.fixture("requisicao-registro-de-presenca"))
        #expect(try Self.objeto(ContratoAPI.Avaliar(turnoID: turno, resposta: true)) == Self.fixture("requisicao-avaliar"))
    }

    @Test("Instantes do Postgres, com fração de segundo e offset, chegam iguais", arguments: [
        "2026-10-09T21:00:00Z", "2026-10-09T21:00:00+00:00", "2026-10-09T21:00:00.000+00:00",
        "2026-10-09T21:00:00.000000Z", "2026-10-09T18:00:00-03:00",
    ])
    func instantes(texto: String) {
        #expect(ContratoAPI.instante(texto) == Date(timeIntervalSince1970: 1_791_579_600))
    }

    @Test("Valor fora do domínio vira erro de conversão, nunca queda do app")
    func conversao() throws {
        let janela = Data(#"{"dia_semana":7,"hora_inicio":"18:00","hora_fim":"02:00"}"#.utf8)
        #expect(throws: ErroDeConversao(campo: "dia_semana")) {
            try ContratoAPI.decodificador().decode(ContratoAPI.JanelaDTO.self, from: janela).dominio()
        }
        let usuario = Data(#"{"id":"10000000-0000-0000-0000-000000000001","perfil":"profissional","nome":"Ana","telefone":"+5561988887777","email":"ana@frila.app","nascimento":"1998-02-30","estado":"ativa"}"#.utf8)
        #expect(throws: ErroDeConversao(campo: "nascimento")) {
            try ContratoAPI.decodificador().decode(ContratoAPI.UsuarioDTO.self, from: usuario).dominio()
        }
    }

    @Test("Centavos fora do contrato viram erro de conversão, e não o precondition do Dinheiro", arguments: [0, -1])
    func centavosForaDoContrato(centavos: Int) throws {
        let decodificador = ContratoAPI.decodificador()
        let vaga = try Self.fixture("vaga", trocandoNoPrimeiro: { $0["valor_centavos"] = centavos })
        #expect(throws: ErroDeConversao(campo: "valor_centavos")) {
            try decodificador.decode(ContratoAPI.VagaDTO.self, from: vaga).dominio()
        }
        let lista = try Self.fixture("vagas-abertas", trocandoNoPrimeiro: { $0["valor_centavos"] = centavos })
        #expect(throws: ErroDeConversao(campo: "valor_centavos")) {
            try decodificador.decode([ContratoAPI.VagaNaListaDTO].self, from: lista).map { try $0.dominio() }
        }
        let acordado = try Self.fixture("turnos", trocandoNoPrimeiro: { $0["valor_acordado_centavos"] = centavos })
        #expect(throws: ErroDeConversao(campo: "valor_acordado_centavos")) {
            try decodificador.decode([ContratoAPI.TurnoDTO].self, from: acordado).map { try $0.dominio() }
        }
        // A vaga resumida dentro do turno é o `VagaResumoDTO`.
        let resumo = try Self.fixture("turnos", trocandoNoPrimeiro: { turno in
            var vaga = turno["vaga"] as? [String: Any] ?? [:]
            vaga["valor_centavos"] = centavos
            turno["vaga"] = vaga
        })
        #expect(throws: ErroDeConversao(campo: "valor_centavos")) {
            try decodificador.decode([ContratoAPI.TurnoDTO].self, from: resumo).map { try $0.dominio() }
        }
    }

    @Test("Protocolo decodifica tipo suporte (contrato 0.2.40)")
    func protocoloSuporte() throws {
        let json = """
        {
            "ocorrencia_id": "6f1c2a4e-2b7d-4c5e-9a1f-3d2e1c0b9a88",
            "tipo": "suporte",
            "criada_em": "2026-10-08T14:00:00Z",
            "prazo_resposta_ate": "2026-10-15"
        }
        """
        let dto = try ContratoAPI.decodificador().decode(ContratoAPI.ProtocoloDTO.self, from: Data(json.utf8))
        #expect(dto.tipo == .suporte)
        let dominio = try dto.dominio()
        #expect(dominio.tipo == .suporte)
        let prazoEsperado = try DataCivil("2026-10-15")
        #expect(dominio.prazoRespostaAte == prazoEsperado)
    }

    /// A fixture com um campo trocado no objeto, ou no primeiro item quando ela é uma lista.
    static func fixture(_ nome: String, trocandoNoPrimeiro troca: (inout [String: Any]) -> Void) throws -> Data {
        let json = try JSONSerialization.jsonObject(with: FixturesDoContrato.dados(nome))
        if var lista = json as? [[String: Any]] {
            var primeiro = try #require(lista.first)
            troca(&primeiro)
            lista[0] = primeiro
            return try JSONSerialization.data(withJSONObject: lista)
        }
        var objeto = try #require(json as? [String: Any])
        troca(&objeto)
        return try JSONSerialization.data(withJSONObject: objeto)
    }
}
