import Foundation
import FrilaDominio
import MapKit
import Testing
@testable import FrilaApresentacao

@MainActor
@Suite("Cadastro do estabelecimento (#99)")
struct CadastroEstabelecimentoTests {
    @Test("Máscara mantém CPF e CNPJ visualmente formatados e envia apenas dígitos")
    func mascara() {
        let vm = CadastroEstabelecimentoViewModel { _ in throw ErroDaApi(codigo: .desconhecido) }
        // CPF completo (11 dígitos)
        vm.atualizarDocumento("12345678901")
        #expect(vm.documentoFormatado == "123.456.789-01")
        #expect(vm.documento == "12345678901")

        // CNPJ completo (14 dígitos)
        vm.atualizarDocumento("12345678000199")
        #expect(vm.documentoFormatado == "12.345.678/0001-99")
        #expect(vm.documento == "12345678000199")

        // Dígitos parciais (digitação progressiva)
        vm.atualizarDocumento("123")
        #expect(vm.documentoFormatado == "123")
        vm.atualizarDocumento("1234")
        #expect(vm.documentoFormatado == "123.4")
        vm.atualizarDocumento("123456")
        #expect(vm.documentoFormatado == "123.456")
        vm.atualizarDocumento("1234567")
        #expect(vm.documentoFormatado == "123.456.7")
        vm.atualizarDocumento("123456789")
        #expect(vm.documentoFormatado == "123.456.789")
        vm.atualizarDocumento("1234567890")
        #expect(vm.documentoFormatado == "123.456.789-0")
        vm.atualizarDocumento("123456789012")
        #expect(vm.documentoFormatado == "12.345.678/9012")
        vm.atualizarDocumento("1234567890123")
        #expect(vm.documentoFormatado == "12.345.678/9012-3")
        vm.atualizarDocumento("12345678901234")
        #expect(vm.documentoFormatado == "12.345.678/9012-34")

        // Filtragem de caracteres não numéricos e teto em 14 dígitos
        vm.atualizarDocumento("12.345.678/0001-99 abc !?")
        #expect(vm.documento == "12345678000199")
        #expect(vm.documentoFormatado == "12.345.678/0001-99")

        vm.atualizarDocumento("1234567800019999999")
        #expect(vm.documento.count == 14)
        #expect(vm.documento == "12345678000199")
    }

    @Test("Binding do documento formatado mantém somente os dígitos no cadastro")
    func bindingDocumentoFormatado() {
        let vm = CadastroEstabelecimentoViewModel { _ in throw ErroDaApi(codigo: .desconhecido) }
        for (formatado, digitos) in [("123.456.789-01", "12345678901"), ("12.345.678/0001-99", "12345678000199")] {
            vm.documentoFormatado = formatado
            #expect(vm.documento == digitos)
            #expect(vm.documentoFormatado == formatado)
        }
    }

    @Test("CNPJ com letras: aceito em maiúsculas nas 12 primeiras posições; as 2 últimas só número, e o CPF segue só número")
    func cnpjComLetras() async {
        let vm = CadastroEstabelecimentoViewModel { _ in throw ErroDaApi(codigo: .desconhecido) }
        vm.documentoFormatado = "12.abc.345/01de-35"
        #expect(vm.documento == "12ABC34501DE35")
        #expect(vm.documentoFormatado == "12.ABC.345/01DE-35")
        vm.atualizarDocumento("12ABC34501DEXY35")
        #expect(vm.documento == "12ABC34501DE35")
        vm.atualizarDocumento("12ABC")
        #expect(vm.documentoFormatado == "12.ABC")
        preencher(vm)
        vm.atualizarDocumento("12ABC34501D")
        await vm.salvar()
        #expect(vm.erro == .campo(.documento, .invalido), "11 caracteres com letra não é CPF nem CNPJ")
        vm.atualizarDocumento("12ABC34501DE35")
        await vm.salvar()
        #expect(vm.erro != .campo(.documento, .invalido))
    }

    @Test("Pega: o rótulo colado junto do documento entrar no número", arguments: [
        ("CPF: 123.456.789-01", "12345678901"),
        ("CPF 12345678901", "12345678901"),
        ("cpf.12345678901", "12345678901"),
        ("CPF\u{00A0}123.456.789-01", "12345678901"),
        ("CNPJ 12.345.678/0001-99", "12345678000199"),
        ("  Cnpj: 12.ABC.345/01DE-35", "12ABC34501DE35")
    ])
    func rotuloColado(colado: String, esperado: String) {
        let vm = CadastroEstabelecimentoViewModel { _ in throw ErroDaApi(codigo: .desconhecido) }
        // O mesmo caminho do campo: a máscara sobre o texto colado, e o resultado no cadastro.
        vm.documentoFormatado = CadastroEstabelecimentoViewModel.formatarDocumento(colado)
        #expect(vm.documento == esperado)
    }

    @Test("Guarda: sem separador depois, as letras são o começo de um CNPJ com letras", arguments: ["CPF12", "CNPJ12", "cpfab1"])
    func semSeparadorNadaSai(texto: String) {
        let vm = CadastroEstabelecimentoViewModel { _ in throw ErroDaApi(codigo: .desconhecido) }
        vm.atualizarDocumento(texto)
        #expect(vm.documento == texto.uppercased())
    }

    @Test("Guarda: digitar um caractere por vez não perde o começo", arguments: ["CPF12", "CNPJ12"])
    func digitacaoDeCnpjComLetras(digitado: String) {
        var campo = ""
        for caractere in digitado {
            campo = CadastroEstabelecimentoViewModel.formatarDocumento(campo + String(caractere))
        }
        #expect(CadastroEstabelecimentoViewModel.normalizarDocumento(campo) == digitado)
    }

    @Test("Validação de documento recusa tamanhos diferentes de 11 e 14 dígitos")
    func validacaoDocumento() async {
        for docInvalido in ["", "1", "1234567890", "123456789012", "1234567890123"] {
            let vm = CadastroEstabelecimentoViewModel { _ in throw ErroDaApi(codigo: .desconhecido) }
            preencher(vm)
            vm.atualizarDocumento(docInvalido)
            await vm.salvar()
            #expect(vm.erro == .campo(.documento, .invalido), "Documento '\(docInvalido)' deveria ser inválido")
            #expect(!vm.concluido)
        }
    }

    @Test("Lista oficial contém exatamente as 35 Regiões Administrativas do DF sem repetição")
    func lista35RegioesAdministrativasOficiais() {
        let ras = CadastroEstabelecimentoViewModel.regioesAdministrativas
        #expect(ras.count == 35, "Devem existir exatamente 35 RAs oficiais do DF")
        #expect(Set(ras).count == 35, "A lista não pode conter RAs repetidas")

        // Contém RAs clássicas e recentes do GDF (leis 7.190 e 7.191 de 2022)
        let esperadas = [
            "Água Quente", "Águas Claras", "Arapoanga", "Arniqueira", "Brazlândia",
            "Candangolândia", "Ceilândia", "Cruzeiro", "Fercal", "Gama",
            "Guará", "Itapoã", "Jardim Botânico", "Lago Norte", "Lago Sul",
            "Núcleo Bandeirante", "Paranoá", "Park Way", "Planaltina", "Plano Piloto",
            "Recanto das Emas", "Riacho Fundo", "Riacho Fundo II", "Samambaia", "Santa Maria",
            "São Sebastião", "SCIA / Estrutural", "SIA", "Sobradinho", "Sobradinho II",
            "Sol Nascente/Pôr do Sol", "Sudoeste/Octogonal", "Taguatinga", "Varjão", "Vicente Pires"
        ]
        for esperada in esperadas {
            #expect(ras.contains(esperada), "Deveria conter a RA \(esperada)")
        }
        #expect(ras == ras.sorted { $0.localizedStandardCompare($1) == .orderedAscending }, "A lista deve estar em ordem alfabética para facilitar a seleção")
    }

    @Test("Casamento de RA por texto identifica regiões, numerais romanos e bairros do Plano Piloto")
    func casamentoDeRegiaoPorTexto() {
        // Casamentos diretos e com acentuação/maiúsculas
        #expect(CadastroEstabelecimentoViewModel.casarRegiaoAdministrativa(noTexto: "Águas Claras, Brasília - DF") == "Águas Claras")
        #expect(CadastroEstabelecimentoViewModel.casarRegiaoAdministrativa(noTexto: "Av. das Castanheiras - aguas claras") == "Águas Claras")
        #expect(CadastroEstabelecimentoViewModel.casarRegiaoAdministrativa(noTexto: "Taguatinga Sul") == "Taguatinga")
        #expect(CadastroEstabelecimentoViewModel.casarRegiaoAdministrativa(noTexto: "Ceilândia Centro") == "Ceilândia")
        #expect(CadastroEstabelecimentoViewModel.casarRegiaoAdministrativa(noTexto: "Guará II") == "Guará")
        #expect(CadastroEstabelecimentoViewModel.casarRegiaoAdministrativa(noTexto: "Gama Leste") == "Gama")

        // Bairros clássicos que casam com Plano Piloto
        #expect(CadastroEstabelecimentoViewModel.casarRegiaoAdministrativa(noTexto: "Asa Sul") == "Plano Piloto")
        #expect(CadastroEstabelecimentoViewModel.casarRegiaoAdministrativa(noTexto: "Asa Norte, Brasília - DF") == "Plano Piloto")
        #expect(CadastroEstabelecimentoViewModel.casarRegiaoAdministrativa(noTexto: "Noroeste") == "Plano Piloto")
        #expect(CadastroEstabelecimentoViewModel.casarRegiaoAdministrativa(noTexto: "Vila Planalto") == "Plano Piloto")
        #expect(CadastroEstabelecimentoViewModel.casarRegiaoAdministrativa(noTexto: "Plano Piloto") == "Plano Piloto")

        // Distinção de numerais romanos (II antes de I)
        #expect(CadastroEstabelecimentoViewModel.casarRegiaoAdministrativa(noTexto: "Riacho Fundo II, QN 14") == "Riacho Fundo II")
        #expect(CadastroEstabelecimentoViewModel.casarRegiaoAdministrativa(noTexto: "Riacho Fundo 2") == "Riacho Fundo II")
        #expect(CadastroEstabelecimentoViewModel.casarRegiaoAdministrativa(noTexto: "Riacho Fundo I") == "Riacho Fundo")
        #expect(CadastroEstabelecimentoViewModel.casarRegiaoAdministrativa(noTexto: "Riacho Fundo") == "Riacho Fundo")
        #expect(CadastroEstabelecimentoViewModel.casarRegiaoAdministrativa(noTexto: "Sobradinho II") == "Sobradinho II")
        #expect(CadastroEstabelecimentoViewModel.casarRegiaoAdministrativa(noTexto: "Sobradinho") == "Sobradinho")

        // Nomes compostos com barra
        #expect(CadastroEstabelecimentoViewModel.casarRegiaoAdministrativa(noTexto: "Sudoeste") == "Sudoeste/Octogonal")
        #expect(CadastroEstabelecimentoViewModel.casarRegiaoAdministrativa(noTexto: "Octogonal") == "Sudoeste/Octogonal")
        #expect(CadastroEstabelecimentoViewModel.casarRegiaoAdministrativa(noTexto: "Estrutural") == "SCIA / Estrutural")
        #expect(CadastroEstabelecimentoViewModel.casarRegiaoAdministrativa(noTexto: "SCIA Trecho 2") == "SCIA / Estrutural")
        #expect(CadastroEstabelecimentoViewModel.casarRegiaoAdministrativa(noTexto: "Sol Nascente") == "Sol Nascente/Pôr do Sol")
        #expect(CadastroEstabelecimentoViewModel.casarRegiaoAdministrativa(noTexto: "Pôr do Sol") == "Sol Nascente/Pôr do Sol")

        // RAs recentes
        #expect(CadastroEstabelecimentoViewModel.casarRegiaoAdministrativa(noTexto: "Arapoanga") == "Arapoanga")
        #expect(CadastroEstabelecimentoViewModel.casarRegiaoAdministrativa(noTexto: "Água Quente") == "Água Quente")
        #expect(CadastroEstabelecimentoViewModel.casarRegiaoAdministrativa(noTexto: "Arniqueiras") == "Arniqueira")

        // SIA (não deve casar falso-positivo com Brasília)
        #expect(CadastroEstabelecimentoViewModel.casarRegiaoAdministrativa(noTexto: "SIA Trecho 3") == "SIA")
        #expect(CadastroEstabelecimentoViewModel.casarRegiaoAdministrativa(noTexto: "Setor de Indústria e Abastecimento") == "SIA")
        #expect(CadastroEstabelecimentoViewModel.casarRegiaoAdministrativa(noTexto: "Brasília, DF") == nil)

        // Casos que não devem casar
        #expect(CadastroEstabelecimentoViewModel.casarRegiaoAdministrativa(noTexto: "Goiânia, GO") == nil)
        #expect(CadastroEstabelecimentoViewModel.casarRegiaoAdministrativa(noTexto: "Rua 12, Casa 3") == nil)
        #expect(CadastroEstabelecimentoViewModel.casarRegiaoAdministrativa(noTexto: "") == nil)
    }

    @Test("Selecionar endereço pré-seleciona a RA correspondente ou deixa vazio se não houver casamento")
    func preSelecaoAoSelecionarItem() {
        let vm = CadastroEstabelecimentoViewModel { _ in throw ErroDaApi(codigo: .desconhecido) }
        let coord = CLLocationCoordinate2D(latitude: -15.83, longitude: -48.02)

        // Item com nome casando com Águas Claras
        let itemAguasClaras = MKMapItem(placemark: MKPlacemark(coordinate: coord))
        itemAguasClaras.name = "Restaurante Águas Claras"
        vm.selecionar(itemAguasClaras)
        #expect(vm.regiaoAdministrativa == "Águas Claras")

        // Item com endereço que não casa com nenhuma RA: deve limpar para não gravar RA não visualizada
        let itemDesconhecido = MKMapItem(placemark: MKPlacemark(coordinate: coord))
        itemDesconhecido.name = "Loja em Valparaíso de Goiás"
        vm.selecionar(itemDesconhecido)
        #expect(vm.regiaoAdministrativa.isEmpty, "Quando o endereço não traz RA conhecida, deve deixar vazio")
    }

    @Test("Selecionar endereço usa o texto sem nome repetido (ligação com o MapKit)")
    func selecionarUsaOTextoSemRepeticao() {
        let vm = CadastroEstabelecimentoViewModel { _ in throw ErroDaApi(codigo: .desconhecido) }
        let item = MKMapItem(placemark: MKPlacemark(coordinate: CLLocationCoordinate2D(latitude: -15.83, longitude: -48.02)))
        item.name = "Padaria Central"
        vm.selecionar(item)
        #expect(vm.endereco == CadastroEstabelecimentoViewModel.textoDoEndereco(nome: item.name, titulo: item.placemark.title, atual: ""))
        #expect(vm.endereco.hasPrefix("Padaria Central"))
        #expect(!vm.endereco.hasSuffix(", "))
    }

    @Test("Texto do endereço: nome repetido some, nome diferente fica, sem título usa o nome")
    func textoDoEnderecoSemRepeticao() {
        typealias VM = CadastroEstabelecimentoViewModel
        #expect(VM.textoDoEndereco(nome: "S1", titulo: "S1, Gama, DF", atual: "x") == "S1, Gama, DF")
        #expect(VM.textoDoEndereco(nome: "Águas Claras", titulo: "aguas claras, DF", atual: "x") == "aguas claras, DF")
        #expect(VM.textoDoEndereco(nome: "Padaria Central", titulo: "QNN 12, Ceilândia, DF", atual: "x") == "Padaria Central, QNN 12, Ceilândia, DF")
        #expect(VM.textoDoEndereco(nome: "Padaria", titulo: nil, atual: "x") == "Padaria")
        #expect(VM.textoDoEndereco(nome: nil, titulo: "QNN 12, Ceilândia", atual: "x") == "QNN 12, Ceilândia")
        #expect(VM.textoDoEndereco(nome: " ", titulo: "", atual: "texto digitado") == "texto digitado")
    }

    @Test("A busca de endereço é inclinada para o DF e pede só endereços e locais")
    func buscaInclinadaParaODF() {
        let request = CadastroEstabelecimentoViewModel.requisicaoDeBusca(para: "70000-000")
        #expect(request.naturalLanguageQuery == "70000-000")
        #expect(request.resultTypes == [.address, .pointOfInterest])
        // Os extremos do DF (Planaltina ao norte, Gama ao sul, Brazlândia a oeste) cabem na região.
        let regiao = request.region
        for ponto in [(-15.62, -47.65), (-16.02, -48.06), (-15.65, -48.20)] {
            #expect(abs(ponto.0 - regiao.center.latitude) <= regiao.span.latitudeDelta / 2)
            #expect(abs(ponto.1 - regiao.center.longitude) <= regiao.span.longitudeDelta / 2)
        }
    }

    @Test("Selecionar um segundo endereço atualiza o ponto e o alvo da câmera")
    func cameraAcompanhaNovaSelecao() {
        let vm = CadastroEstabelecimentoViewModel { _ in throw ErroDaApi(codigo: .desconhecido) }
        let primeiroPonto = CLLocationCoordinate2D(latitude: -15.78, longitude: -47.93)
        let segundoPonto = CLLocationCoordinate2D(latitude: -15.80, longitude: -47.88)
        vm.selecionar(MKMapItem(placemark: MKPlacemark(coordinate: primeiroPonto)))
        #expect(vm.ponto?.latitude == primeiroPonto.latitude)
        #expect(vm.alvoDaCamera?.longitude == primeiroPonto.longitude)
        vm.selecionar(MKMapItem(placemark: MKPlacemark(coordinate: segundoPonto)))
        #expect(vm.ponto?.latitude == segundoPonto.latitude)
        #expect(vm.ponto?.longitude == segundoPonto.longitude)
        #expect(vm.alvoDaCamera?.latitude == segundoPonto.latitude)
        #expect(vm.alvoDaCamera?.longitude == segundoPonto.longitude)
    }

    @Test("Cadastro bem-sucedido conclui o formulário")
    func sucesso() async throws {
        let vm = CadastroEstabelecimentoViewModel { cadastro in
            #expect(cadastro.documento == "12345678901")
            #expect(cadastro.tipo == .foodService)
            return Self.criado(cadastro)
        }
        preencher(vm)
        await vm.salvar()
        #expect(vm.concluido)
        #expect(vm.erro == nil)
    }

    @Test("Geocodificador que não responde: o prazo solta o botão, o digitado fica, a resposta atrasada não salva e outro toque tenta de novo",
          .timeLimit(.minutes(1)))
    func geocodificadorQueNaoResponde() async throws {
        let enviados = Enviados()
        let servico = ServicoDeMapaMudo()
        let vm = CadastroEstabelecimentoViewModel(
            cadastrar: { cadastro in
                await enviados.guardar(cadastro)
                return Self.criado(cadastro)
            },
            consultarLocal: { _, _ in await servico.consultar() },
            prazoDoMapa: .milliseconds(50)
        )
        preencher(vm)
        // Marcador movido: sem o que a busca disse do endereço, salvar precisa perguntar ao geocodificador.
        vm.ponto = .init(latitude: -15.7900, longitude: -47.8800)

        await vm.salvar()

        #expect(!vm.enviando)
        #expect(!vm.concluido)
        #expect(vm.erro == .coberturaNaoConfirmada)
        #expect(!vm.foraDoDF, "estourar o prazo não é estar fora da área")
        #expect(vm.nome == "Bar Frila")
        #expect(vm.endereco == "Brasília, DF")

        servico.responder(MetadadosDeLocal(area: "DF", codigoDoPais: "BR"))
        try await Task.sleep(for: .milliseconds(100))
        #expect(!vm.concluido)
        #expect(vm.erro == .coberturaNaoConfirmada)
        #expect(await enviados.todos.isEmpty, "a resposta atrasada não salva sozinha")

        await vm.salvar()
        #expect(vm.concluido)
        #expect(servico.consultas == 2)
        #expect(await enviados.todos.count == 1)
    }

    @Test("Endereço mexido durante a consulta do lugar não vai junto com o ponto de antes", .timeLimit(.minutes(1)))
    func enviaOQueEstavaNoToque() async {
        let enviados = Enviados()
        let servico = ServicoDeMapaMudo()
        let vm = CadastroEstabelecimentoViewModel(
            cadastrar: { cadastro in
                await enviados.guardar(cadastro)
                return Self.criado(cadastro)
            },
            consultarLocal: { _, _ in await servico.consultar() },
            prazoDoMapa: .seconds(30)
        )
        preencher(vm)
        vm.ponto = .init(latitude: -15.7900, longitude: -47.8800)

        let salvando = Task { await vm.salvar() }
        while servico.consultas == 0 { await Task.yield() }
        vm.endereco = "Outro endereço"
        vm.nome = "Outro nome"
        servico.responder(MetadadosDeLocal(area: "DF", codigoDoPais: "BR"))
        await salvando.value

        #expect(await enviados.todos.map(\.endereco) == ["Brasília, DF"])
        #expect(await enviados.todos.map(\.nome) == ["Bar Frila"])
    }

    @Test("O prazo vencido cancela o pedido em voo")
    func prazoCancelaOPedido() async {
        let servico = ServicoDeMapaMudo()
        var cancelamentos = 0

        await #expect(throws: ErroDaApi(codigo: .semRede, codigoOriginal: "prazo_do_mapa")) {
            try await ConsultaAoServicoDeMapas.comPrazo(.milliseconds(50), cancelar: { cancelamentos += 1 }) {
                await servico.consultar()
            }
        }

        #expect(cancelamentos == 1)
        servico.responder(nil)
    }

    @Test("Quem responde dentro do prazo não é cancelado")
    func respostaNoPrazo() async throws {
        var cancelamentos = 0
        let resposta = try await ConsultaAoServicoDeMapas.comPrazo(.seconds(30), cancelar: { cancelamentos += 1 }) { "DF" }
        #expect(resposta == "DF")
        #expect(cancelamentos == 0)
    }

    @Test("O cadastro envia a região administrativa, sem os espaços das pontas (contrato 0.2.20)")
    func enviaARegiaoAdministrativa() async throws {
        let enviados = Enviados()
        let vm = CadastroEstabelecimentoViewModel { cadastro in
            await enviados.guardar(cadastro)
            return Self.criado(cadastro)
        }
        preencher(vm)
        vm.regiaoAdministrativa = "  Águas Claras \n"
        await vm.salvar()
        #expect(vm.concluido)
        #expect(await enviados.todos.map(\.regiaoAdministrativa) == ["Águas Claras"])
    }

    private func itemFora(cidade: String, estado: String, latitude: Double, longitude: Double) -> MKMapItem {
        let marca = MKPlacemark(
            coordinate: CLLocationCoordinate2D(latitude: latitude, longitude: longitude),
            addressDictionary: ["City": cidade, "State": estado, "CountryCode": "BR"]
        )
        return MKMapItem(placemark: marca)
    }

    @Test("Endereço dentro do DF não mostra o aviso de cobertura")
    func dentroDoDFSemAviso() {
        let vm = CadastroEstabelecimentoViewModel { _ in throw ErroDaApi(codigo: .desconhecido) }
        #expect(!vm.foraDoDF)
        preencher(vm)
        #expect(!vm.foraDoDF)
        let marca = MKPlacemark(
            coordinate: CLLocationCoordinate2D(latitude: -15.7942, longitude: -47.8822),
            addressDictionary: ["City": "Brasília", "State": "Distrito Federal", "CountryCode": "BR"]
        )
        vm.selecionar(MKMapItem(placemark: marca))
        #expect(!vm.foraDoDF)
    }

    @Test("Endereço fora do DF avisa e bloqueia a conclusão do cadastro")
    func foraDoDFAvisaEBloqueia() async {
        let enviados = Enviados()
        let vm = CadastroEstabelecimentoViewModel { cadastro in
            await enviados.guardar(cadastro)
            return Self.criado(cadastro)
        }
        vm.nome = "Bar Frila"
        vm.atualizarDocumento("12345678901")
        vm.selecionar(itemFora(cidade: "Goiânia", estado: "GO", latitude: -16.6869, longitude: -49.2648))
        #expect(vm.foraDoDF)
        #expect(vm.regiaoAdministrativa.isEmpty)

        await vm.salvar()

        #expect(!vm.concluido)
        #expect(vm.erro == .foraDoDF)
        #expect(vm.mensagem(.foraDoDF) == TextosDeCobertura.estabelecimento)
        #expect(await enviados.todos.isEmpty)
    }

    @Test("Fora do DF por unidade federativa, mesmo com o ponto dentro do retângulo do DF (Entorno), bloqueia sem enviar")
    func entornoEmGoias() async {
        let enviados = Enviados()
        let vm = CadastroEstabelecimentoViewModel { cadastro in
            await enviados.guardar(cadastro)
            return Self.criado(cadastro)
        }
        vm.nome = "Bar Entorno"
        vm.atualizarDocumento("12345678901")
        vm.selecionar(itemFora(cidade: "Águas Lindas de Goiás", estado: "GO", latitude: -15.9000, longitude: -48.2800))
        #expect(vm.foraDoDF)

        await vm.salvar()

        #expect(!vm.concluido)
        #expect(vm.erro == .foraDoDF)
        #expect(await enviados.todos.isEmpty)
    }

    @Test("Marcador movido para o Entorno com reverse geocode GO bloqueia sem enviar")
    func marcadorArrastadoNoEntornoComReverseGeocodeGOBloqueia() async {
        let enviados = Enviados()
        let vm = CadastroEstabelecimentoViewModel(
            cadastrar: { cadastro in
                await enviados.guardar(cadastro)
                return Self.criado(cadastro)
            },
            consultarLocal: { _, _ in MetadadosDeLocal(area: "GO", codigoDoPais: "BR") }
        )
        preencher(vm)
        vm.ponto = .init(latitude: -15.9000, longitude: -48.2800)

        await vm.salvar()

        #expect(!vm.concluido)
        #expect(vm.foraDoDF)
        #expect(vm.erro == .foraDoDF)
        #expect(await enviados.todos.isEmpty)
    }

    @Test("Marcador movido para o Entorno sem metadados de reverse geocode falha fechado e não envia")
    func marcadorArrastadoNoEntornoSemReverseGeocodeFalhaFechado() async {
        let enviados = Enviados()
        let vm = CadastroEstabelecimentoViewModel { cadastro in
            await enviados.guardar(cadastro)
            return Self.criado(cadastro)
        }
        preencher(vm)
        vm.ponto = .init(latitude: -15.9000, longitude: -48.2800)

        await vm.salvar()

        #expect(!vm.concluido)
        #expect(vm.erro == .coberturaNaoConfirmada)
        #expect(vm.mensagem(.coberturaNaoConfirmada) == TextosDeCobertura.coberturaNaoConfirmada)
        #expect(await enviados.todos.isEmpty)
    }

    @Test("Ponto fora do DF sem cidade nem estado também bloqueia a conclusão do cadastro")
    func foraDoDFSemCidadeBloqueia() async {
        let enviados = Enviados()
        let vm = CadastroEstabelecimentoViewModel { cadastro in
            await enviados.guardar(cadastro)
            return Self.criado(cadastro)
        }
        preencher(vm)
        vm.regiaoAdministrativa = ""
        vm.ponto = .init(latitude: -16.6869, longitude: -49.2648)
        #expect(vm.foraDoDF)
        await vm.salvar()
        #expect(!vm.concluido)
        #expect(vm.erro == .foraDoDF)
        #expect(await enviados.todos.isEmpty)
    }

    @Test("Arrastar o marcador para dentro do DF tira o aviso e permite concluir com reverse geocode DF, e para fora volta a bloquear")
    func arrastarMarcador() async {
        let enviados = Enviados()
        let vm = CadastroEstabelecimentoViewModel(
            cadastrar: { cadastro in
                await enviados.guardar(cadastro)
                return Self.criado(cadastro)
            },
            consultarLocal: { _, _ in MetadadosDeLocal(area: "DF", codigoDoPais: "BR") }
        )
        vm.nome = "Bar Frila"
        vm.atualizarDocumento("12345678901")
        vm.selecionar(itemFora(cidade: "Goiânia", estado: "GO", latitude: -16.6869, longitude: -49.2648))
        #expect(vm.foraDoDF)
        vm.ponto = .init(latitude: -15.7942, longitude: -47.8822)
        #expect(!vm.foraDoDF)
        vm.regiaoAdministrativa = "Plano Piloto"
        await vm.salvar()
        #expect(vm.concluido)
        #expect(await enviados.todos.map(\.regiaoAdministrativa) == ["Plano Piloto"])

        vm.ponto = .init(latitude: -16.6869, longitude: -49.2648)
        #expect(vm.foraDoDF)
    }

    @Test("Sem região administrativa, o erro fica no campo e nada é enviado", arguments: ["", "   "])
    func regiaoAdministrativaObrigatoria(regiao: String) async {
        let enviados = Enviados()
        let vm = CadastroEstabelecimentoViewModel { cadastro in
            await enviados.guardar(cadastro)
            return Self.criado(cadastro)
        }
        preencher(vm)
        vm.regiaoAdministrativa = regiao
        await vm.salvar()
        #expect(vm.erro == .campo(.regiaoAdministrativa, .obrigatorio))
        #expect(!vm.concluido)
        #expect(await enviados.todos.isEmpty)
    }

    @Test("409 de documento duplicado mostra estado próprio")
    func duplicado() async {
        let vm = CadastroEstabelecimentoViewModel { _ in throw ErroDaApi(codigo: .documentoJaCadastrado) }
        preencher(vm)
        await vm.salvar()
        #expect(vm.erro == .documentoDuplicado)
    }

    @Test("Erro de falta de conexão mostra mensagem própria de rede")
    func semRede() async {
        let vm = CadastroEstabelecimentoViewModel { _ in throw ErroDaApi(codigo: .semRede) }
        preencher(vm)
        await vm.salvar()
        #expect(vm.erro == .semRede)
        #expect(vm.mensagem(vm.erro!) == MensagemDoErroAPI.texto(ErroDaApi(codigo: .semRede)))
    }

    @Test("Limite de tentativas diz para esperar e mantém o que foi digitado")
    func muitasTentativas() async throws {
        let vm = CadastroEstabelecimentoViewModel { _ in throw ErroDaApi(codigo: .limiteExcedido) }
        preencher(vm)
        await vm.salvar()
        let erro = try #require(vm.erro)
        #expect(vm.mensagem(erro) == "Você tentou muitas vezes. Espere uma hora e tente de novo.")
        #expect(vm.nome == "Bar Frila")
        #expect(vm.endereco == "Brasília, DF")
        #expect(vm.regiaoAdministrativa == "Plano Piloto")
        #expect(!vm.documento.isEmpty && vm.ponto != nil)
        #expect(!vm.enviando && !vm.concluido)
    }

    @Test("422 campo obrigatório e inválido focam o campo indicado")
    func errosPorCampo() async {
        for (regra, codigo) in [(RegraCampoCadastro.obrigatorio, CodigoErroAPI.campoObrigatorio), (.invalido, .campoInvalido)] {
            let vm = CadastroEstabelecimentoViewModel { _ in throw ErroDaApi(codigo: codigo, detalhes: "documento") }
            preencher(vm)
            await vm.salvar()
            #expect(vm.erro == .campo(.documento, regra))
        }
    }

    @Test("422 do servidor na região administrativa destaca o campo da região")
    func errosNaRegiaoAdministrativa() async {
        // `campo_invalido` aqui é o filtro de texto da diretriz 1.2, que só o servidor aplica.
        for (regra, codigo) in [(RegraCampoCadastro.obrigatorio, CodigoErroAPI.campoObrigatorio), (.invalido, .campoInvalido)] {
            let vm = CadastroEstabelecimentoViewModel { _ in throw ErroDaApi(codigo: codigo, detalhes: "regiao_administrativa") }
            preencher(vm)
            await vm.salvar()
            #expect(vm.erro == .campo(.regiaoAdministrativa, regra))
        }
    }

    private func preencher(_ vm: CadastroEstabelecimentoViewModel) {
        vm.nome = "Bar Frila"
        vm.atualizarDocumento("12345678901")
        vm.selecionar(itemFora(cidade: "Brasília", estado: "DF", latitude: -15.78, longitude: -47.93))
        vm.endereco = "Brasília, DF"
        vm.regiaoAdministrativa = "Plano Piloto"
    }

    private static func criado(_ cadastro: CadastroEstabelecimento) -> Estabelecimento {
        Estabelecimento(
            id: UUID(), nome: cadastro.nome, documento: cadastro.documento, tipo: cadastro.tipo, endereco: cadastro.endereco,
            regiaoAdministrativa: cadastro.regiaoAdministrativa, ponto: cadastro.ponto
        )
    }

    @Test(
        "Buscar endereço com texto vazio ou composto apenas de espaços não dispara busca nem altera sugestões",
        arguments: ["", "   ", "   \n\t  "]
    )
    func buscarEnderecoComTextoVazioNaoDisparaBusca(entrada: String) async {
        let vm = CadastroEstabelecimentoViewModel { _ in throw ErroDaApi(codigo: .desconhecido) }
        vm.endereco = entrada
        await vm.buscarEndereco()
        #expect(!vm.carregandoBusca)
        #expect(vm.sugestoes.isEmpty)
    }

    @Test("Buscar endereço com espaços em branco preserva sugestões existentes sem ativar carregamento")
    func buscarEnderecoComEspacosPreservaSugestoes() async {
        let vm = CadastroEstabelecimentoViewModel { _ in throw ErroDaApi(codigo: .desconhecido) }
        let ponto = CLLocationCoordinate2D(latitude: -15.78, longitude: -47.93)
        let item = MKMapItem(placemark: MKPlacemark(coordinate: ponto))
        vm.sugestoes = [item]
        vm.endereco = "   \n  "
        await vm.buscarEndereco()
        #expect(!vm.carregandoBusca)
        #expect(vm.sugestoes.count == 1)
    }
}

/// Serviço de mapas que só responde quando o teste manda, e que ignora o cancelamento.
@MainActor
private final class ServicoDeMapaMudo {
    private(set) var consultas = 0
    private var resposta: MetadadosDeLocal??
    private var esperas: [CheckedContinuation<MetadadosDeLocal?, Never>] = []

    func consultar() async -> MetadadosDeLocal? {
        consultas += 1
        if let resposta { return resposta }
        return await withCheckedContinuation { esperas.append($0) }
    }

    func responder(_ nova: MetadadosDeLocal?) {
        resposta = .some(nova)
        esperas.forEach { $0.resume(returning: nova) }
        esperas = []
    }
}

/// O que a tela mandou para `cadastrar_estabelecimento`.
private actor Enviados {
    private(set) var todos: [CadastroEstabelecimento] = []
    func guardar(_ cadastro: CadastroEstabelecimento) { todos.append(cadastro) }
}
