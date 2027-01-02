import Foundation
import FrilaDominio
import OSLog

/// Valor que chegou no formato do contrato, mas não cabe no domínio (dia da semana 9, hora 25:00…).
struct ErroDeConversao: Error, Equatable {
    let campo: String
}

/// Item de uma lista do contrato que pode não decodificar (enum com valor novo, campo fora do
/// formato). Em vez de a resposta inteira falhar, o item sai da lista e os outros seguem: um estado
/// novo numa vaga não pode esconder as demais. Quem lê conta os descartados e registra só a
/// quantidade e a rota, nunca o conteúdo.
struct ItemTolerante<Valor: Decodable>: Decodable {
    let valor: Valor?

    init(from decoder: Decoder) throws {
        valor = try? Valor(from: decoder)
    }
}

extension Array {
    /// Os itens que decodificaram e converteram; o que falhou em qualquer das duas etapas sai.
    func validos<Valor, Dominio>(_ converter: (Valor) throws -> Dominio) -> (itens: [Dominio], descartados: Int)
    where Element == ItemTolerante<Valor> {
        var descartados = 0
        let itens = compactMap { item -> Dominio? in
            guard let valor = item.valor, let dominio = try? converter(valor) else { descartados += 1; return nil }
            return dominio
        }
        return (itens, descartados)
    }
}

/// Tipos do contrato 0.2.27 (`Contrato/openapi.yaml`), um para cada schema usado pelo app.
enum ContratoAPI {
    /// Instantes em ISO-8601 com ou sem fração de segundo, com `Z` ou `+00:00`, como o Postgres
    /// devolve. O `.iso8601` da Foundation do iOS 17 não aceita fração de segundo.
    static func decodificador() -> JSONDecoder {
        let decoder = JSONDecoder()
        decoder.dateDecodingStrategy = .custom { decoder in
            let container = try decoder.singleValueContainer()
            let texto = try container.decode(String.self)
            guard let data = instante(texto) else {
                throw DecodingError.dataCorruptedError(in: container, debugDescription: "Instante fora do ISO-8601")
            }
            return data
        }
        return decoder
    }

    static func instante(_ texto: String) -> Date? {
        FormatosDeInstante.comFracao.date(from: texto) ?? FormatosDeInstante.semFracao.date(from: texto)
    }

    static func texto(_ instante: Date) -> String {
        FormatosDeInstante.semFracao.string(from: instante)
    }

    /// O instante em UTC com três casas de fração (`2026-11-01T02:59:59.999Z`). Arredonda para o
    /// milissegundo mais próximo antes de formatar: o `Date` guarda segundos em `Double`, e
    /// formatar direto poderia truncar .999 para .998.
    static func textoComMilissegundos(_ instante: Date) -> String {
        let milissegundos = Int64((instante.timeIntervalSince1970 * 1000).rounded())
        let segundos = Int64((Double(milissegundos) / 1000).rounded(.down))
        let fracao = milissegundos - segundos * 1000
        let texto = FormatosDeInstante.semFracao.string(from: Date(timeIntervalSince1970: TimeInterval(segundos)))
        return String(texto.dropLast()) + String(format: ".%03lldZ", fracao)
    }

    // MARK: Conta

    struct UsuarioDTO: Decodable {
        let id: UUID
        let perfil: PerfilConta
        let nome: String
        let telefone: String?
        let email: String
        let nascimento: String
        let estado: EstadoConta
        /// 0.2.90. Opcional: ausente, o app trata como não aceita.
        let faltaDocumento: Bool?
        let documentoMascarado: String?
        let termosVersao: String?
        /// 0.2.112. Opcional: indica se a conta ainda precisa definir senha.
        let precisaDefinirSenha: Bool?

        func dominio() throws -> Conta {
            guard let data = try? DataCivil(nascimento) else { throw ErroDeConversao(campo: "nascimento") }
            // Sem telefone, o servidor manda texto vazio (compatível com os apps da loja); aqui é o mesmo que ausente.
            return Conta(id: id, perfil: perfil, nome: nome, telefone: telefone.flatMap { $0.isEmpty ? nil : $0 },
                         email: email, nascimento: data,
                         estado: estado, termosVersao: termosVersao, faltaDocumento: faltaDocumento, documentoMascarado: documentoMascarado)
        }

        enum CodingKeys: String, CodingKey {
            case id, perfil, nome, telefone, email, nascimento, estado
            case faltaDocumento = "falta_documento"
            case documentoMascarado = "documento_mascarado"
            case termosVersao = "termos_versao"
            case precisaDefinirSenha = "precisa_definir_senha"
        }
    }

    /// Corpo de `aceitar_termos` (0.2.90). O instante do aceite é do servidor: o cliente só manda a versão.
    struct InformarDocumento: Encodable { let documento: String }

    struct AceitarTermos: Encodable {
        let termosVersao: String

        enum CodingKeys: String, CodingKey { case termosVersao = "termos_versao" }
    }

    /// Resposta 200 de `aceitar_termos`.
    struct AceiteDeTermosDTO: Decodable {
        let termosVersao: String
        let aceitoEm: Date

        enum CodingKeys: String, CodingKey {
            case termosVersao = "termos_versao"
            case aceitoEm = "aceito_em"
        }

        func dominio() -> AceiteDeTermos { AceiteDeTermos(termosVersao: termosVersao, aceitoEm: aceitoEm) }
    }

    struct CriarConta: Encodable {
        let perfil: PerfilConta
        let nome: String
        let nascimento: String
        let termosVersao: String
        let sinalIdade: SinalIdade?
        let documento: String?
        let plataforma: String?
        let versaoApp: String?

        init(_ cadastro: CadastroConta) {
            perfil = cadastro.perfil
            nome = cadastro.nome
            nascimento = cadastro.nascimento.contrato
            termosVersao = cadastro.versaoTermos
            sinalIdade = cadastro.sinalIdade
            documento = cadastro.documento
            // Os metadados só acompanham o cadastro quando a coleta de documento está ativa.
            // Com o recurso desligado, omiti-los preserva a assinatura legada de seis argumentos da RPC.
            plataforma = cadastro.documentoProfissionalObrigatorio ? "ios" : nil
            versaoApp = !cadastro.documentoProfissionalObrigatorio
                ? nil
                : Bundle.main.object(forInfoDictionaryKey: "CFBundleShortVersionString") as? String
        }

        enum CodingKeys: String, CodingKey {
            case perfil, nome, nascimento, documento, plataforma
            case termosVersao = "termos_versao"
            case sinalIdade = "sinal_idade"
            case versaoApp = "versao_app"
        }
    }

    struct SessaoDTO: Decodable {
        let accessToken: String
        let refreshToken: String
        let tokenType: String?
        let expiresIn: Int?

        enum CodingKeys: String, CodingKey {
            case accessToken = "access_token"
            case refreshToken = "refresh_token"
            case tokenType = "token_type"
            case expiresIn = "expires_in"
        }
    }

    struct EntrarDemonstracao: Encodable {
        let email: String
        let codigo: String
    }

    struct AutenticarSenhaRequisicao: Encodable {
        let email: String?
        let identificador: String?
        let senha: String
        let plataforma: String = "ios"
        let deviceToken: String?

        init(email: String? = nil, identificador: String? = nil, senha: String, deviceToken: String?) {
            self.email = email
            self.identificador = identificador
            self.senha = senha
            self.deviceToken = deviceToken
        }

        enum CodingKeys: String, CodingKey {
            case email, identificador, senha, plataforma
            case deviceToken = "device_token"
        }
    }

    struct AutenticarSenhaRespostaDTO: Decodable {
        let status: String
        let sessao: SessaoDTO?
        let precisaDefinirSenha: Bool?
        let dispositivoExpiraEm: String?
        let desafioID: String?
        let expiraEm: String?
        let descartarDeviceToken: Bool?
        let reenviarEmSegundos: Int?

        enum CodingKeys: String, CodingKey {
            case status, sessao
            case precisaDefinirSenha = "precisa_definir_senha"
            case dispositivoExpiraEm = "dispositivo_expira_em"
            case desafioID = "desafio_id"
            case expiraEm = "expira_em"
            case descartarDeviceToken = "descartar_device_token"
            case reenviarEmSegundos = "reenviar_em_segundos"
        }
    }

    struct ConfirmarDispositivoOTPRequisicao: Encodable {
        let tipo: String
        let desafioID: String?
        let email: String?
        let codigo: String
        let plataforma: String = "ios"
        let lembrarDispositivo: Bool

        enum CodingKeys: String, CodingKey {
            case tipo, email, codigo, plataforma
            case desafioID = "desafio_id"
            case lembrarDispositivo = "lembrar_dispositivo"
        }
    }

    struct ConfirmarDispositivoOTPRespostaDTO: Decodable {
        let sessao: SessaoDTO
        let precisaDefinirSenha: Bool?
        let deviceToken: String?
        let dispositivoExpiraEm: String?

        enum CodingKeys: String, CodingKey {
            case sessao
            case precisaDefinirSenha = "precisa_definir_senha"
            case deviceToken = "device_token"
            case dispositivoExpiraEm = "dispositivo_expira_em"
        }
    }

    struct ReenviarDispositivoOTPRequisicao: Encodable {
        let desafioID: String

        enum CodingKeys: String, CodingKey {
            case desafioID = "desafio_id"
        }
    }

    struct ReenviarDispositivoOTPRespostaDTO: Decodable {
        let ok: Bool
        let desafioID: String
        let expiraEm: String?
        let reenviarEmSegundos: Int?

        enum CodingKeys: String, CodingKey {
            case ok
            case desafioID = "desafio_id"
            case expiraEm = "expira_em"
            case reenviarEmSegundos = "reenviar_em_segundos"
        }
    }

    struct DefinirSenhaRequisicao: Encodable {
        let novaSenha: String
        let manterDispositivoAtual: Bool
        let deviceTokenAtual: String?
        let refreshToken: String?

        enum CodingKeys: String, CodingKey {
            case novaSenha = "nova_senha"
            case manterDispositivoAtual = "manter_dispositivo_atual"
            case deviceTokenAtual = "device_token_atual"
            case refreshToken = "refresh_token"
        }
    }

    struct DefinirSenhaRespostaDTO: Decodable {
        let ok: Bool
        let precisaDefinirSenha: Bool?
        let dispositivosRevogados: Int?
        let sessao: SessaoDTO?

        enum CodingKeys: String, CodingKey {
            case ok, sessao
            case precisaDefinirSenha = "precisa_definir_senha"
            case dispositivosRevogados = "dispositivos_revogados"
        }
    }

    struct RevogarDispositivosRequisicao: Encodable {}

    struct RevogarDispositivosRespostaDTO: Decodable {
        let ok: Bool
        let dispositivosRevogados: Int

        enum CodingKeys: String, CodingKey {
            case ok
            case dispositivosRevogados = "dispositivos_revogados"
        }
    }

    struct EstadoAutenticacaoDTO: Decodable {
        let autenticado: Bool
        let dispositivoVerificado: Bool
        let precisaDefinirSenha: Bool
        let temConta: Bool

        enum CodingKeys: String, CodingKey {
            case autenticado
            case dispositivoVerificado = "dispositivo_verificado"
            case precisaDefinirSenha = "precisa_definir_senha"
            case temConta = "tem_conta"
        }

        func dominio() -> EstadoAutenticacao {
            EstadoAutenticacao(
                autenticado: autenticado,
                dispositivoVerificado: dispositivoVerificado,
                precisaDefinirSenha: precisaDefinirSenha,
                temConta: temConta
            )
        }
    }

    // MARK: Perfil profissional

    struct CoordenadaDTO: Codable {
        let latitude: Double
        let longitude: Double

        init(_ valor: Coordenada) {
            latitude = valor.latitude
            longitude = valor.longitude
        }

        func dominio() throws -> Coordenada {
            try Coordenada(latitude: latitude, longitude: longitude)
        }
    }

    struct JanelaDTO: Codable {
        let diaSemana: Int
        let horaInicio: String
        let horaFim: String

        init(_ janela: JanelaDeDisponibilidade) {
            diaSemana = janela.diaDaSemana
            horaInicio = janela.inicio.contrato
            horaFim = janela.fim.contrato
        }

        enum CodingKeys: String, CodingKey {
            case diaSemana = "dia_semana"
            case horaInicio = "hora_inicio"
            case horaFim = "hora_fim"
        }

        func dominio() throws -> JanelaDeDisponibilidade {
            guard (0...6).contains(diaSemana) else { throw ErroDeConversao(campo: "dia_semana") }
            guard let inicio = try? HoraDoDia(horaInicio), let fim = try? HoraDoDia(horaFim) else {
                throw ErroDeConversao(campo: "hora_inicio")
            }
            return JanelaDeDisponibilidade(diaDaSemana: diaSemana, inicio: inicio, fim: fim)
        }
    }

    struct FuncaoDTO: Codable {
        let id: UUID
        let nome: String
        let categoria: String
        let formatoPadrao: FormatoDeTrabalho?
        let grupoBusca: String?
        let dicaPerfil: String?
        let exemploPerfil: String?

        enum CodingKeys: String, CodingKey {
            case id, nome, categoria
            case formatoPadrao = "formato_padrao"
            case grupoBusca = "grupo_busca"
            case dicaPerfil = "dica_perfil"
            case exemploPerfil = "exemplo_perfil"
        }

        func dominio() -> Funcao {
            Funcao(
                id: id,
                nome: nome,
                categoria: categoria,
                formatoPadrao: formatoPadrao,
                grupoBusca: grupoBusca,
                dicaPerfil: dicaPerfil,
                exemploPerfil: exemploPerfil
            )
        }
    }

    struct RegiaoAdministrativaDTO: Codable {
        let id: Int
        let numero: String
        let nome: String
        let ativo: Bool?

        func dominio() -> RegiaoAdministrativa {
            RegiaoAdministrativa(id: id, numero: numero, nome: nome, ativo: ativo)
        }
    }

    struct EspecialidadeDTO: Codable {
        let id: UUID
        let funcaoID: UUID
        let nome: String
        let ativo: Bool?

        enum CodingKeys: String, CodingKey {
            case id
            case funcaoID = "funcao_id"
            case nome
            case ativo
        }

        func dominio() -> Especialidade {
            Especialidade(id: id, funcaoID: funcaoID, nome: nome, ativo: ativo)
        }
    }

    struct ServicoOferecidoDTO: Encodable {
        let funcaoID: UUID
        let unidade: UnidadePreco
        let valorCentavos: Int?
        let valorMaxCentavos: Int?
        let horasIncluidas: Int?
        let minimoHoras: Int?
        let duracaoTipicaH: Int?
        let atePessoas: Int?
        let minimoPessoas: Int?
        let descricaoPacote: String?
        let itensInclusos: String?
        let levaMaterial: LevaMaterial?
        let especialidadeIDs: [UUID]?

        enum CodingKeys: String, CodingKey {
            case funcaoID = "funcao_id"
            case unidade
            case valorCentavos = "valor_centavos"
            case valorMaxCentavos = "valor_max_centavos"
            case horasIncluidas = "horas_incluidas"
            case minimoHoras = "minimo_horas"
            case duracaoTipicaH = "duracao_tipica_h"
            case atePessoas = "ate_pessoas"
            case minimoPessoas = "minimo_pessoas"
            case descricaoPacote = "descricao_pacote"
            case itensInclusos = "inclui"
            case levaMaterial = "leva_material"
            case especialidadeIDs = "especialidade_ids"
        }

        init(_ servico: ServicoOferecido) {
            funcaoID = servico.funcaoID
            unidade = servico.unidade
            valorCentavos = servico.valorCentavos
            valorMaxCentavos = servico.valorMaxCentavos
            horasIncluidas = servico.horasIncluidas
            minimoHoras = servico.minimoHoras
            duracaoTipicaH = servico.duracaoTipicaH
            atePessoas = servico.atePessoas
            minimoPessoas = servico.minimoPessoas
            descricaoPacote = servico.descricaoPacote
            itensInclusos = servico.itensInclusos
            levaMaterial = servico.levaMaterial
            especialidadeIDs = servico.especialidadeIDs
        }
    }

    struct ServicoNoPerfilDTO: Decodable {
        let funcao: FuncaoDTO
        let unidade: UnidadePreco
        let valorCentavos: Int?
        let valorMaxCentavos: Int?
        let horasIncluidas: Int?
        let minimoHoras: Int?
        let duracaoTipicaH: Int?
        let atePessoas: Int?
        let minimoPessoas: Int?
        let descricaoPacote: String?
        let itensInclusos: String?
        let levaMaterial: LevaMaterial?
        let especialidades: [EspecialidadeDTO]?

        enum CodingKeys: String, CodingKey {
            case funcao
            case unidade
            case valorCentavos = "valor_centavos"
            case valorMaxCentavos = "valor_max_centavos"
            case horasIncluidas = "horas_incluidas"
            case minimoHoras = "minimo_horas"
            case duracaoTipicaH = "duracao_tipica_h"
            case atePessoas = "ate_pessoas"
            case minimoPessoas = "minimo_pessoas"
            case descricaoPacote = "descricao_pacote"
            case itensInclusos = "inclui"
            case levaMaterial = "leva_material"
            case especialidades
        }

        func dominio() -> ServicoNoPerfil {
            ServicoNoPerfil(funcao: funcao.dominio(), servico: ServicoOferecido(
                funcaoID: funcao.id, unidade: unidade, valorCentavos: valorCentavos, valorMaxCentavos: valorMaxCentavos, horasIncluidas: horasIncluidas, minimoHoras: minimoHoras, duracaoTipicaH: duracaoTipicaH, atePessoas: atePessoas, minimoPessoas: minimoPessoas, descricaoPacote: descricaoPacote, levaMaterial: levaMaterial, itensInclusos: itensInclusos,
                especialidadeIDs: especialidades?.map(\.id)
            ), especialidades: especialidades?.map { $0.dominio() } ?? [])
        }
    }

    struct ServicosDoPerfil: Decodable {
        let servicos: [ServicoNoPerfilDTO]
        let versaoDosServicos: String?

        enum CodingKeys: String, CodingKey {
            case servicos
            case versaoDosServicos = "versao_dos_servicos"
        }

        func dominio() -> ServicosComVersao {
            ServicosComVersao(servicos: servicos.map { $0.dominio() }, versao: versaoDosServicos)
        }
    }

    struct DefinirServicosDTO: Encodable {
        let servicos: [ServicoOferecidoDTO]
        let versaoVista: String?

        enum CodingKeys: String, CodingKey {
            case servicos
            case versaoVista = "versao_vista"
        }
    }

    struct ReputacaoDTO: Codable {
        let positivas: Int
        let total: Int
        let taxaComparecimento: Double?
        let turnosConsiderados: Int
        let turnosRealizados: Int

        enum CodingKeys: String, CodingKey {
            case positivas, total
            case taxaComparecimento = "taxa_comparecimento"
            case turnosConsiderados = "turnos_considerados"
            case turnosRealizados = "turnos_realizados"
        }

        func dominio() -> Reputacao {
            Reputacao(
                positivas: positivas,
                total: total,
                taxaComparecimento: taxaComparecimento,
                turnosConsiderados: turnosConsiderados,
                turnosRealizados: turnosRealizados
            )
        }
    }

    struct PerfilPublicoDTO: Decodable {
        let id: UUID
        let tipo: TipoPerfilPublico
        let nome: String
        let funcoes: [String]?
        let reputacao: ReputacaoDTO
        /// 0.2.54: só vêm para leitor com vínculo de leitura, com o recurso ligado e o titular ativo.
        let fotoURL: URL?
        let fotoID: UUID?
        let apresentacao: String?
        let experienciaFaixa: ExperienciaFaixa?
        let ondeTrabalhei: String?
        let cursos: [String]?
        let idiomas: [Idioma]?
        let servicos: [ServicoNoPerfilDTO]?
        let regioes: [RegiaoAdministrativaDTO]?
        let atendeTodoDF: Bool?
        let noFrilaDesde: String?

        enum CodingKeys: String, CodingKey {
            case id, tipo, nome, funcoes, reputacao
            case fotoURL = "foto_url"
            case fotoID = "foto_id"
            case apresentacao
            case experienciaFaixa = "experiencia_faixa"
            case ondeTrabalhei = "onde_trabalhei"
            case cursos
            case idiomas
            case servicos
            case regioes
            case atendeTodoDF = "atende_todo_df"
            case noFrilaDesde = "no_frila_desde"
        }

        func dominio() -> PerfilPublico {
            PerfilPublico(
                id: id,
                tipo: tipo,
                nome: nome,
                funcoes: funcoes ?? [],
                reputacao: reputacao.dominio(),
                fotoURL: fotoURL,
                fotoID: fotoID,
                apresentacao: apresentacao,
                experienciaFaixa: experienciaFaixa,
                ondeTrabalhei: ondeTrabalhei,
                cursos: cursos ?? [],
                idiomas: idiomas ?? [],
                servicos: servicos?.map { $0.dominio() } ?? [],
                regioes: regioes?.map { $0.dominio() } ?? [],
                atendeTodoDF: atendeTodoDF ?? false,
                noFrilaDesde: noFrilaDesde
            )
        }
    }

    struct PerfilProfissionalDTO: Decodable {
        let id: UUID
        let usuarioID: UUID
        let funcoes: [FuncaoDTO]
        let pontoBase: CoordenadaDTO
        let disponibilidades: [JanelaDTO]
        let reputacao: ReputacaoDTO

        enum CodingKeys: String, CodingKey {
            case id, funcoes, disponibilidades, reputacao
            case usuarioID = "usuario_id"
            case pontoBase = "ponto_base"
        }

        func dominio() throws -> PerfilProfissional {
            try PerfilProfissional(
                id: id,
                usuarioID: usuarioID,
                funcoes: funcoes.map { $0.dominio() },
                pontoBase: pontoBase.dominio(),
                disponibilidades: disponibilidades.map { try $0.dominio() },
                reputacao: reputacao.dominio()
            )
        }
    }

    struct ApresentacaoDoProfissionalDTO: Encodable {
        let apresentacao: String?
        let ondeTrabalhei: String?
        let experienciaFaixa: ExperienciaFaixa?
        let cursos: [String]?
        let idiomas: [Idioma]?
        let manter: Set<CampoDaApresentacaoDoProfissional>

        enum CodingKeys: String, CodingKey {
            case apresentacao
            case ondeTrabalhei = "onde_trabalhei"
            case experienciaFaixa = "experiencia_faixa"
            case cursos
            case idiomas
        }

        init(_ apresentacao: ApresentacaoDoProfissional) {
            self.manter = apresentacao.manter
            self.apresentacao = apresentacao.apresentacao
            self.ondeTrabalhei = apresentacao.ondeTrabalhei
            self.experienciaFaixa = apresentacao.experienciaFaixa
            self.cursos = apresentacao.cursos
            self.idiomas = apresentacao.idiomas
        }

        func encode(to encoder: Encoder) throws {
            var container = encoder.container(keyedBy: CodingKeys.self)
            // Campo omitido fica como está no servidor; `null` limpa.
            if !manter.contains(.apresentacao) { try container.encode(apresentacao, forKey: .apresentacao) }
            if !manter.contains(.ondeTrabalhei) { try container.encode(ondeTrabalhei, forKey: .ondeTrabalhei) }
            if !manter.contains(.experienciaFaixa) { try container.encode(experienciaFaixa, forKey: .experienciaFaixa) }
            if !manter.contains(.cursos) { try container.encode(cursos, forKey: .cursos) }
            if !manter.contains(.idiomas) { try container.encode(idiomas, forKey: .idiomas) }
        }
    }

    struct RegioesAtendidasDTO: Encodable {
        let regioes: [Int]
        let atendeTodoDF: Bool
        let versaoVista: String?

        enum CodingKeys: String, CodingKey {
            case regioes
            case atendeTodoDF = "atende_todo_df"
            case versaoVista = "versao_vista"
        }

        init(regioes: [Int], atendeTodoDF: Bool, versaoVista: String? = nil) {
            self.versaoVista = versaoVista
            self.regioes = regioes
            self.atendeTodoDF = atendeTodoDF
        }
    }

    struct PerfilProfissionalDetalhadoDTO: Decodable {
        let id: UUID
        let usuarioID: UUID
        let funcoes: [FuncaoDTO]
        let pontoBase: CoordenadaDTO
        let disponibilidades: [JanelaDTO]
        let reputacao: ReputacaoDTO
        let apresentacao: String?
        let ondeTrabalhei: String?
        let experienciaFaixa: ExperienciaFaixa?
        let cursos: [String]?
        let idiomas: [Idioma]?
        let servicos: [ServicoNoPerfilDTO]?
        let regioes: [RegiaoAdministrativaDTO]?
        let atendeTodoDF: Bool?
        let preferenciaChamadas: PreferenciaChamadasDTO?
        let versaoDosServicos: String?
        let versaoDasRegioes: String?

        enum CodingKeys: String, CodingKey {
            case versaoDosServicos = "versao_dos_servicos"
            case versaoDasRegioes = "versao_das_regioes"
            case id
            case usuarioID = "usuario_id"
            case funcoes
            case pontoBase = "ponto_base"
            case disponibilidades
            case reputacao
            case apresentacao
            case ondeTrabalhei = "onde_trabalhei"
            case experienciaFaixa = "experiencia_faixa"
            case cursos
            case idiomas
            case servicos
            case regioes
            case atendeTodoDF = "atende_todo_df"
            case preferenciaChamadas = "preferencia_chamadas"
        }

        func dominio() throws -> PerfilProfissionalDetalhado {
            let base = try PerfilProfissional(
                id: id,
                usuarioID: usuarioID,
                funcoes: funcoes.map { $0.dominio() },
                pontoBase: pontoBase.dominio(),
                disponibilidades: disponibilidades.map { try $0.dominio() },
                reputacao: reputacao.dominio()
            )
            return PerfilProfissionalDetalhado(
                perfil: base,
                apresentacao: apresentacao,
                ondeTrabalhei: ondeTrabalhei,
                experienciaFaixa: experienciaFaixa,
                cursos: cursos ?? [],
                idiomas: idiomas ?? [],
                regioes: regioes?.map { $0.dominio() } ?? [],
                atendeTodoDF: atendeTodoDF ?? false,
                preferenciaChamadas: preferenciaChamadas?.dominio(),
                versaoDosServicos: versaoDosServicos,
                versaoDasRegioes: versaoDasRegioes
            )
        }
    }

    struct DadosPerfilProfissionalDTO: Encodable {
        let funcoes: [UUID]
        let pontoBase: CoordenadaDTO
        let disponibilidades: [JanelaDTO]

        init(_ dados: DadosPerfilProfissional) {
            funcoes = dados.funcoes
            pontoBase = CoordenadaDTO(dados.pontoBase)
            disponibilidades = dados.disponibilidades.map(JanelaDTO.init)
        }

        enum CodingKeys: String, CodingKey {
            case funcoes, disponibilidades
            case pontoBase = "ponto_base"
        }
    }

    struct AlteracaoPerfilProfissionalDTO: Encodable {
        let funcoes: [UUID]?
        let pontoBase: CoordenadaDTO?
        let disponibilidades: [JanelaDTO]?

        init(_ alteracao: AlteracaoPerfilProfissional) {
            funcoes = alteracao.funcoes
            pontoBase = alteracao.pontoBase.map(CoordenadaDTO.init)
            disponibilidades = alteracao.disponibilidades?.map(JanelaDTO.init)
        }

        enum CodingKeys: String, CodingKey {
            case funcoes, disponibilidades
            case pontoBase = "ponto_base"
        }
    }

    // MARK: Estabelecimento

    struct EstabelecimentoDTO: Codable {
        let id: UUID
        let nome: String
        let documento: String
        let tipo: TipoEstabelecimento
        let endereco: String
        let regiaoAdministrativa: String
        let ponto: CoordenadaDTO
        let papel: PapelMembro

        enum CodingKeys: String, CodingKey {
            case id, nome, documento, tipo, endereco, ponto, papel
            case regiaoAdministrativa = "regiao_administrativa"
        }

        func dominio() throws -> Estabelecimento {
            try Estabelecimento(
                id: id, nome: nome, documento: documento, tipo: tipo, endereco: endereco,
                regiaoAdministrativa: regiaoAdministrativa, ponto: ponto.dominio(), papel: papel
            )
        }
    }

    /// `MeuEstabelecimento` do contrato 0.2.29: devolve o estabelecimento sem o `documento`.
    struct MeuEstabelecimentoDTO: Codable {
        let id: UUID
        let nome: String
        let tipo: TipoEstabelecimento
        let endereco: String
        let regiaoAdministrativa: String
        let ponto: CoordenadaDTO
        let papel: PapelMembro

        enum CodingKeys: String, CodingKey {
            case id, nome, tipo, endereco, ponto, papel
            case regiaoAdministrativa = "regiao_administrativa"
        }

        func dominio() throws -> Estabelecimento {
            try Estabelecimento(
                id: id, nome: nome, documento: "", tipo: tipo, endereco: endereco,
                regiaoAdministrativa: regiaoAdministrativa, ponto: ponto.dominio(), papel: papel
            )
        }
    }

    /// `NovoEstabelecimento` do contrato: `regiao_administrativa` é obrigatória desde a 0.2.20.
    struct CadastroEstabelecimentoDTO: Encodable {
        let nome: String
        let documento: String
        let tipo: TipoEstabelecimento
        let endereco: String
        let regiaoAdministrativa: String
        let ponto: CoordenadaDTO

        init(_ cadastro: CadastroEstabelecimento) {
            nome = cadastro.nome
            documento = cadastro.documento
            tipo = cadastro.tipo
            endereco = cadastro.endereco
            regiaoAdministrativa = cadastro.regiaoAdministrativa
            ponto = CoordenadaDTO(cadastro.ponto)
        }

        enum CodingKeys: String, CodingKey {
            case nome, documento, tipo, endereco, ponto
            case regiaoAdministrativa = "regiao_administrativa"
        }
    }

    struct EstabelecimentoDaContaDTO: Decodable {
        let id: UUID
        let nome: String
        let papel: PapelMembro
        let tipo: TipoEstabelecimento?
        let reputacao: ReputacaoDTO?

        func dominio() -> EstabelecimentoDaConta {
            EstabelecimentoDaConta(id: id, nome: nome, papel: papel, tipo: tipo, reputacao: reputacao?.dominio())
        }
    }

    // MARK: Vagas

    /// `Centavos` do contrato tem `minimum: 1`. O `Dinheiro` do domínio para no `precondition`
    /// com valor negativo: vindo do servidor, o valor fora do contrato é resposta inválida, e não
    /// motivo para fechar o app.
    static func dinheiro(_ centavos: Int, campo: String) throws -> Dinheiro {
        guard centavos >= 1 else { throw ErroDeConversao(campo: campo) }
        return Dinheiro(centavos: centavos)
    }

    struct InclusosDTO: Codable {
        let incluiRefeicao: Bool
        let incluiTransporte: Bool
        let exigeMaterialProprio: Bool

        enum CodingKeys: String, CodingKey {
            case incluiRefeicao = "inclui_refeicao"
            case incluiTransporte = "inclui_transporte"
            case exigeMaterialProprio = "exige_material_proprio"
        }

        func dominio() -> Inclusos {
            Inclusos(refeicao: incluiRefeicao, transporte: incluiTransporte, exigeMaterialProprio: exigeMaterialProprio)
        }
    }

    struct VagaDTO: Decodable {
        let origem: OrigemVaga?
        let vagaOrigemId: UUID?
        let id: UUID
        let estabelecimento: PerfilPublicoDTO
        let funcao: FuncaoDTO
        let inicioEm: Date
        let fimEm: Date
        let local: String
        let regiaoAdministrativa: String
        let ponto: CoordenadaDTO
        let distanciaKm: Double?
        let valorCentavos: Int
        let posicoes: Int
        let posicoesAbertas: Int
        let inclusos: InclusosDTO
        let responsavelLocal: String
        let traje: String?
        let participaRateio: Bool?
        let observacoes: String?
        let modo: ModoPreenchimento
        let estado: EstadoVaga
        let oculta: Bool
        let publicadoEm: Date
        let enderecoLiberado: Bool?

        enum CodingKeys: String, CodingKey {
            case origem
            case vagaOrigemId = "vaga_origem_id"
            case id, estabelecimento, funcao, local, ponto, posicoes, inclusos, traje, observacoes, modo, estado, oculta
            case inicioEm = "inicio_em"
            case fimEm = "fim_em"
            case regiaoAdministrativa = "regiao_administrativa"
            case distanciaKm = "distancia_km"
            case valorCentavos = "valor_centavos"
            case posicoesAbertas = "posicoes_abertas"
            case responsavelLocal = "responsavel_local"
            case participaRateio = "participa_rateio"
            case publicadoEm = "publicado_em"
            case enderecoLiberado = "endereco_liberado"
        }

        func dominio() throws -> Vaga {
            try Vaga(
                id: id,
                estabelecimento: estabelecimento.dominio(),
                funcao: funcao.dominio(),
                periodo: Periodo(inicio: inicioEm, fim: fimEm),
                local: local,
                regiaoAdministrativa: regiaoAdministrativa,
                ponto: ponto.dominio(),
                distanciaKm: distanciaKm,
                valor: ContratoAPI.dinheiro(valorCentavos, campo: "valor_centavos"),
                posicoes: posicoes,
                posicoesAbertas: posicoesAbertas,
                inclusos: inclusos.dominio(),
                responsavelLocal: responsavelLocal,
                traje: traje,
                participaRateio: participaRateio,
                observacoes: observacoes,
                modo: modo,
                estado: estado,
                oculta: oculta,
                publicadoEm: publicadoEm, origem: origem, vagaOrigemId: vagaOrigemId, enderecoLiberado: enderecoLiberado
            )
        }
    }

    struct VagaNaListaDTO: Decodable {
        let id: UUID
        let funcao: FuncaoDTO
        let estabelecimento: PerfilPublicoDTO
        let inicioEm: Date
        let fimEm: Date
        let local: String
        let regiaoAdministrativa: String
        let distanciaKm: Double
        let valorCentavos: Int
        let posicoesAbertas: Int
        let inclusos: InclusosDTO
        let modo: ModoPreenchimento
        let enderecoLiberado: Bool?

        enum CodingKeys: String, CodingKey {
            case id, funcao, estabelecimento, local, inclusos, modo
            case inicioEm = "inicio_em"
            case fimEm = "fim_em"
            case regiaoAdministrativa = "regiao_administrativa"
            case distanciaKm = "distancia_km"
            case valorCentavos = "valor_centavos"
            case posicoesAbertas = "posicoes_abertas"
            case enderecoLiberado = "endereco_liberado"
        }

        func dominio() throws -> VagaNaLista {
            try VagaNaLista(
                id: id,
                funcao: funcao.dominio(),
                estabelecimento: estabelecimento.dominio(),
                periodo: Periodo(inicio: inicioEm, fim: fimEm),
                local: local,
                regiaoAdministrativa: regiaoAdministrativa,
                distanciaKm: distanciaKm,
                valor: ContratoAPI.dinheiro(valorCentavos, campo: "valor_centavos"),
                posicoesAbertas: posicoesAbertas,
                inclusos: inclusos.dominio(),
                modo: modo,
                enderecoLiberado: enderecoLiberado
            )
        }
    }

    struct VagaResumoDTO: Decodable {
        let origem: OrigemVaga?
        let vagaOrigemId: UUID?
        let id: UUID
        let funcao: String
        let local: String
        let regiaoAdministrativa: String
        let inicioEm: Date
        let fimEm: Date
        let valorCentavos: Int

        enum CodingKeys: String, CodingKey {
            case origem
            case vagaOrigemId = "vaga_origem_id"
            case id, funcao, local
            case regiaoAdministrativa = "regiao_administrativa"
            case inicioEm = "inicio_em"
            case fimEm = "fim_em"
            case valorCentavos = "valor_centavos"
        }

        func dominio() throws -> VagaResumo {
            try VagaResumo(
                id: id, funcao: funcao, local: local, regiaoAdministrativa: regiaoAdministrativa,
                periodo: Periodo(inicio: inicioEm, fim: fimEm),
                valor: ContratoAPI.dinheiro(valorCentavos, campo: "valor_centavos"), origem: origem, vagaOrigemId: vagaOrigemId
            )
        }
    }

    /// O corpo de `chamar_profissional`: ou o `vaga_id` de uma vaga direta que já existe, ou os campos
    /// da RN02 (com o `regiao_id` da busca, quando houver). Nunca os dois (`oneOf` do contrato).
    struct ChamarProfissional: Encodable {
        let pedido: PedidoChamada
        enum CodingKeys: String, CodingKey {
            case chave, profissional_id, estabelecimento_id, vaga_id, funcao_id, inicio_em, fim_em
            case local, regiao_administrativa, ponto, valor_centavos, inclui_refeicao
            case inclui_transporte, exige_material_proprio, responsavel_local, recado, confirmo_recorrencia
            case regiao_id
        }
        func encode(to encoder: any Encoder) throws {
            var c = encoder.container(keyedBy: CodingKeys.self)
            try c.encode(pedido.chave, forKey: .chave)
            try c.encode(pedido.profissionalID, forKey: .profissional_id)
            try c.encode(pedido.estabelecimentoID, forKey: .estabelecimento_id)
            switch pedido.alvo {
            case let .vagaExistente(vagaID, _, _):
                try c.encode(vagaID, forKey: .vaga_id)
            case let .novoTrabalho(t, regiaoID):
                try c.encode(t.funcaoID, forKey: .funcao_id)
                try c.encode(ContratoAPI.texto(t.periodo.inicio), forKey: .inicio_em)
                try c.encode(ContratoAPI.texto(t.periodo.fim), forKey: .fim_em)
                try c.encode(t.local, forKey: .local)
                try c.encode(t.regiaoAdministrativa, forKey: .regiao_administrativa)
                try c.encode(CoordenadaDTO(t.ponto), forKey: .ponto)
                try c.encode(t.valor.centavos, forKey: .valor_centavos)
                try c.encode(t.inclusos.refeicao, forKey: .inclui_refeicao)
                try c.encode(t.inclusos.transporte, forKey: .inclui_transporte)
                try c.encode(t.inclusos.exigeMaterialProprio, forKey: .exige_material_proprio)
                try c.encode(t.responsavelLocal, forKey: .responsavel_local)
                try c.encodeIfPresent(regiaoID, forKey: .regiao_id)
            }
            try c.encodeIfPresent(pedido.recado, forKey: .recado)
            try c.encode(pedido.confirmoRecorrencia, forKey: .confirmo_recorrencia)
        }
    }

    struct ResponderChamada: Encodable {
        let chamadaID: UUID
        let resposta: RespostaChamada
        let motivoRecusa: MotivoRecusaChamada?

        enum CodingKeys: String, CodingKey {
            case resposta
            case chamadaID = "chamada_id"
            case motivoRecusa = "motivo_recusa"
        }
    }

    struct CancelarChamada: Encodable {
        let chamadaID: UUID

        enum CodingKeys: String, CodingKey {
            case chamadaID = "chamada_id"
        }
    }

    struct PublicarAPartirDaChamada: Encodable {
        let vagaID: UUID
        let chave: UUID
        let modo: ModoPreenchimento?

        enum CodingKeys: String, CodingKey {
            case chave, modo
            case vagaID = "vaga_id"
        }
    }

    struct DefinirPreferenciaChamadas: Encodable {
        let aceitaDeQuemJaTrabalhou: Bool?
        let pausadoAte: String?
        let removerPausa: Bool
        let antecedenciaMinimaH: Int?
        let aceitaDe: String?
        /// 0.2.88. "Aceito chamadas diretas".
        var aceitaChamadas: Bool? = nil
        /// 0.2.88. Só vai junto de `aceita_chamadas: true`; nos outros casos o servidor a ignora.
        var versaoTextoBusca: String? = nil

        func encode(to encoder: any Encoder) throws {
            var c = encoder.container(keyedBy: CodingKeys.self)
            try c.encodeIfPresent(aceitaDeQuemJaTrabalhou, forKey: .aceitaDeQuemJaTrabalhou)
            if removerPausa {
                try c.encodeNil(forKey: .pausadoAte)
            } else if let pausadoAte {
                try c.encode(pausadoAte, forKey: .pausadoAte)
            }
            try c.encodeIfPresent(antecedenciaMinimaH, forKey: .antecedenciaMinimaH)
            try c.encodeIfPresent(aceitaDe, forKey: .aceitaDe)
            try c.encodeIfPresent(aceitaChamadas, forKey: .aceitaChamadas)
            if aceitaChamadas == true {
                try c.encodeIfPresent(versaoTextoBusca, forKey: .versaoTextoBusca)
            }
        }

        enum CodingKeys: String, CodingKey {
            case aceitaDeQuemJaTrabalhou = "aceita_de_quem_ja_trabalhou"
            case pausadoAte = "pausado_ate"
            case antecedenciaMinimaH = "antecedencia_minima_h"
            case aceitaDe = "aceita_de"
            case aceitaChamadas = "aceita_chamadas"
            case versaoTextoBusca = "versao_texto_busca"
        }
    }

    struct PreferenciaChamadasDTO: Decodable {
        let aceitaDeQuemJaTrabalhou: Bool
        let pausadoAte: String?
        let antecedenciaMinimaH: Int
        let aceitaDe: String
        /// 0.2.88. Ausente vale `false`.
        let aceitaChamadas: Bool?
        /// 0.2.88. Valor que este app não conhece sai da lista em vez de derrubar a resposta.
        let pendenciasParaBusca: [String]?

        enum CodingKeys: String, CodingKey {
            case aceitaDeQuemJaTrabalhou = "aceita_de_quem_ja_trabalhou"
            case pausadoAte = "pausado_ate"
            case antecedenciaMinimaH = "antecedencia_minima_h"
            case aceitaDe = "aceita_de"
            case aceitaChamadas = "aceita_chamadas"
            case pendenciasParaBusca = "pendencias_para_busca"
        }

        func dominio() -> PreferenciaChamadas {
            let dataPausa: Date?
            if let pausadoAte {
                let fmt = DateFormatter()
                fmt.dateFormat = "yyyy-MM-dd"
                fmt.timeZone = TimeZone(identifier: "America/Sao_Paulo")
                dataPausa = fmt.date(from: pausadoAte)
            } else {
                dataPausa = nil
            }
            let quem = QuemPodeChamar(rawValue: aceitaDe) ?? .todos
            return PreferenciaChamadas(
                aceitaDeQuemJaTrabalhou: aceitaDeQuemJaTrabalhou,
                pausadoAte: dataPausa,
                antecedenciaMinimaH: antecedenciaMinimaH,
                aceitaDe: quem,
                aceitaChamadas: aceitaChamadas ?? false,
                pendenciasParaBusca: (pendenciasParaBusca ?? []).compactMap(PendenciaParaBusca.init(rawValue:))
            )
        }
    }

    struct ChamadaResumoDTO: Decodable {
        let id: UUID
        let vagaID: UUID
        let profissionalID: UUID
        let estabelecimentoID: UUID
        let estado: EstadoChamada
        let recado: String?
        let motivoRecusa: MotivoRecusaChamada?
        let expiraEm: Date
        let respondidaEm: Date?
        let criadaEm: Date
        let funcao: FuncaoDTO
        let inicioEm: Date
        let fimEm: Date
        let valorCentavos: Int
        let outraParte: PerfilPublicoDTO

        enum CodingKeys: String, CodingKey {
            case id, estado, recado, funcao
            case vagaID = "vaga_id"
            case profissionalID = "profissional_id"
            case estabelecimentoID = "estabelecimento_id"
            case motivoRecusa = "motivo_recusa"
            case expiraEm = "expira_em"
            case respondidaEm = "respondida_em"
            case criadaEm = "criada_em"
            case inicioEm = "inicio_em"
            case fimEm = "fim_em"
            case valorCentavos = "valor_centavos"
            case outraParte = "outra_parte"
        }

        func dominio() throws -> ChamadaResumo {
            ChamadaResumo(
                id: id,
                vagaID: vagaID,
                profissionalID: profissionalID,
                estabelecimentoID: estabelecimentoID,
                estado: estado,
                recado: recado,
                motivoRecusa: motivoRecusa,
                expiraEm: expiraEm,
                respondidaEm: respondidaEm,
                criadaEm: criadaEm,
                funcao: funcao.dominio(),
                inicioEm: inicioEm,
                fimEm: fimEm,
                valorCentavos: valorCentavos,
                outraParte: try outraParte.dominio()
            )
        }
    }

    struct ChamadaDetalheDTO: Decodable {
        let id: UUID
        let vagaID: UUID
        let profissionalID: UUID
        let estabelecimentoID: UUID
        let estado: EstadoChamada
        let recado: String?
        let motivoRecusa: MotivoRecusaChamada?
        let expiraEm: Date
        let respondidaEm: Date?
        let criadaEm: Date
        let funcao: FuncaoDTO
        let inicioEm: Date
        let fimEm: Date
        let valorCentavos: Int
        let outraParte: PerfilPublicoDTO
        let tipoEstabelecimento: TipoEstabelecimento?
        let contaNova: Bool?
        let regiaoAdministrativa: String
        let distanciaFaixa: FaixaDistancia?
        let incluiRefeicao: Bool
        let incluiTransporte: Bool
        let exigeMaterialProprio: Bool
        let local: String?
        let ponto: CoordenadaDTO?
        let responsavelLocal: String?
        let turnoID: UUID?

        enum CodingKeys: String, CodingKey {
            case id, estado, recado, funcao, local, ponto
            case vagaID = "vaga_id"
            case profissionalID = "profissional_id"
            case estabelecimentoID = "estabelecimento_id"
            case motivoRecusa = "motivo_recusa"
            case expiraEm = "expira_em"
            case respondidaEm = "respondida_em"
            case criadaEm = "criada_em"
            case inicioEm = "inicio_em"
            case fimEm = "fim_em"
            case valorCentavos = "valor_centavos"
            case outraParte = "outra_parte"
            case tipoEstabelecimento = "tipo_estabelecimento"
            case contaNova = "conta_nova"
            case regiaoAdministrativa = "regiao_administrativa"
            case distanciaFaixa = "distancia_faixa"
            case incluiRefeicao = "inclui_refeicao"
            case incluiTransporte = "inclui_transporte"
            case exigeMaterialProprio = "exige_material_proprio"
            case responsavelLocal = "responsavel_local"
            case turnoID = "turno_id"
        }

        func dominio() throws -> ChamadaDetalhe {
            ChamadaDetalhe(
                id: id,
                vagaID: vagaID,
                profissionalID: profissionalID,
                estabelecimentoID: estabelecimentoID,
                estado: estado,
                recado: recado,
                motivoRecusa: motivoRecusa,
                expiraEm: expiraEm,
                respondidaEm: respondidaEm,
                criadaEm: criadaEm,
                funcao: funcao.dominio(),
                inicioEm: inicioEm,
                fimEm: fimEm,
                valorCentavos: valorCentavos,
                outraParte: try outraParte.dominio(),
                tipoEstabelecimento: tipoEstabelecimento,
                contaNova: contaNova ?? false,
                regiaoAdministrativa: regiaoAdministrativa,
                distanciaFaixa: distanciaFaixa,
                incluiRefeicao: incluiRefeicao,
                incluiTransporte: incluiTransporte,
                exigeMaterialProprio: exigeMaterialProprio,
                local: local,
                ponto: try ponto?.dominio(),
                responsavelLocal: responsavelLocal,
                turnoID: turnoID
            )
        }
    }

    struct ResultadoChamadaDTO: Decodable {
        let chamada: Chamada
        let turnoID: UUID?
        let local: String?
        let ponto: CoordenadaDTO?
        let responsavelLocal: String?

        enum CodingKeys: String, CodingKey {
            case chamada, local, ponto
            case turnoID = "turno_id"
            case responsavelLocal = "responsavel_local"
        }

        func dominio() throws -> ResultadoChamada {
            ResultadoChamada(
                chamada: chamada,
                turnoID: turnoID,
                local: local,
                ponto: try ponto?.dominio(),
                responsavelLocal: responsavelLocal
            )
        }
    }

    struct PaginaChamadasDTO: Decodable {
        let itens: [ChamadaResumoDTO]
        let proximoCursor: String?

        enum CodingKeys: String, CodingKey {
            case itens
            case proximoCursor = "proximo_cursor"
        }
    }

    struct NovaVaga: Encodable {
        let estabelecimentoID: UUID
        let funcaoID: UUID
        let inicioEm: String
        let fimEm: String
        let local: String
        let regiaoAdministrativa: String
        let ponto: CoordenadaDTO
        let valorCentavos: Int
        let posicoes: Int
        let incluiRefeicao: Bool
        let incluiTransporte: Bool
        let exigeMaterialProprio: Bool
        let responsavelLocal: String
        let traje: String?
        let participaRateio: Bool?
        let observacoes: String?
        let modo: ModoPreenchimento
        let alertaAntecedenciaMin: Int?
        let chave: UUID

        init(_ publicacao: PublicacaoVaga) {
            estabelecimentoID = publicacao.estabelecimentoID
            funcaoID = publicacao.funcaoID
            inicioEm = ContratoAPI.texto(publicacao.periodo.inicio)
            fimEm = ContratoAPI.texto(publicacao.periodo.fim)
            local = publicacao.local
            regiaoAdministrativa = publicacao.regiaoAdministrativa
            ponto = CoordenadaDTO(publicacao.ponto)
            valorCentavos = publicacao.valor.centavos
            posicoes = publicacao.posicoes
            incluiRefeicao = publicacao.inclusos.refeicao
            incluiTransporte = publicacao.inclusos.transporte
            exigeMaterialProprio = publicacao.inclusos.exigeMaterialProprio
            responsavelLocal = publicacao.responsavelLocal
            traje = publicacao.traje
            participaRateio = publicacao.participaRateio
            observacoes = publicacao.observacoes
            modo = publicacao.modo
            alertaAntecedenciaMin = publicacao.alertaAntecedenciaMinutos
            chave = publicacao.chave
        }

        enum CodingKeys: String, CodingKey {
            case local, ponto, posicoes, traje, observacoes, modo, chave
            case estabelecimentoID = "estabelecimento_id"
            case funcaoID = "funcao_id"
            case inicioEm = "inicio_em"
            case fimEm = "fim_em"
            case regiaoAdministrativa = "regiao_administrativa"
            case valorCentavos = "valor_centavos"
            case incluiRefeicao = "inclui_refeicao"
            case incluiTransporte = "inclui_transporte"
            case exigeMaterialProprio = "exige_material_proprio"
            case responsavelLocal = "responsavel_local"
            case participaRateio = "participa_rateio"
            case alertaAntecedenciaMin = "alerta_antecedencia_min"
        }
    }

    struct VagaPublicadaDTO: Decodable {
        let vagaID: UUID
        let posicoes: [UUID]
        enum CodingKeys: String, CodingKey { case vagaID = "vaga_id"; case posicoes }
        func dominio() -> VagaPublicada { VagaPublicada(vagaID: vagaID, posicoes: posicoes) }
    }

    /// Corpo de `publicar_escala` (0.2.96): o evento, de 1 a 10 vagas e a chave da escala.
    struct NovaEscala: Encodable {
        let estabelecimentoID: UUID
        let evento: EventoDaNovaEscala
        let vagas: [ItemEscala]
        let chave: UUID

        init(_ escala: PublicacaoEscala) {
            estabelecimentoID = escala.estabelecimentoID
            evento = EventoDaNovaEscala(escala.evento)
            vagas = escala.vagas.map(ItemEscala.init)
            chave = escala.chave
        }

        enum CodingKeys: String, CodingKey {
            case evento, vagas, chave
            case estabelecimentoID = "estabelecimento_id"
        }
    }

    /// O objeto `evento` de `NovaEscala`: nome, dia (`yyyy-MM-dd`, horário de Brasília) e o lugar das vagas.
    struct EventoDaNovaEscala: Encodable {
        let nome: String
        let data: String
        let local: String
        let regiaoAdministrativa: String
        let ponto: CoordenadaDTO

        init(_ evento: EventoDaEscala) {
            nome = evento.nome
            data = evento.data.contrato
            local = evento.local
            regiaoAdministrativa = evento.regiaoAdministrativa
            ponto = CoordenadaDTO(evento.ponto)
        }

        enum CodingKeys: String, CodingKey {
            case nome, data, local, ponto
            case regiaoAdministrativa = "regiao_administrativa"
        }
    }

    /// Uma vaga da escala: os campos de `NovaVaga`, menos o estabelecimento, a chave e o endereço.
    struct ItemEscala: Encodable {
        let funcaoID: UUID
        let inicioEm: String
        let fimEm: String
        let valorCentavos: Int
        let posicoes: Int
        let incluiRefeicao: Bool
        let incluiTransporte: Bool
        let exigeMaterialProprio: Bool
        let responsavelLocal: String
        let traje: String?
        let participaRateio: Bool?
        let observacoes: String?
        let modo: ModoPreenchimento
        let alertaAntecedenciaMin: Int?

        init(_ vaga: VagaDaEscala) {
            funcaoID = vaga.funcaoID
            inicioEm = ContratoAPI.texto(vaga.periodo.inicio)
            fimEm = ContratoAPI.texto(vaga.periodo.fim)
            valorCentavos = vaga.valor.centavos
            posicoes = vaga.posicoes
            incluiRefeicao = vaga.inclusos.refeicao
            incluiTransporte = vaga.inclusos.transporte
            exigeMaterialProprio = vaga.inclusos.exigeMaterialProprio
            responsavelLocal = vaga.responsavelLocal
            traje = vaga.traje
            participaRateio = vaga.participaRateio
            observacoes = vaga.observacoes
            modo = vaga.modo
            alertaAntecedenciaMin = vaga.alertaAntecedenciaMinutos
        }

        enum CodingKeys: String, CodingKey {
            case posicoes, traje, observacoes, modo
            case funcaoID = "funcao_id"
            case inicioEm = "inicio_em"
            case fimEm = "fim_em"
            case valorCentavos = "valor_centavos"
            case incluiRefeicao = "inclui_refeicao"
            case incluiTransporte = "inclui_transporte"
            case exigeMaterialProprio = "exige_material_proprio"
            case responsavelLocal = "responsavel_local"
            case participaRateio = "participa_rateio"
            case alertaAntecedenciaMin = "alerta_antecedencia_min"
        }
    }

    /// Resposta de `publicar_escala`: o evento e uma vaga publicada por item do pedido, na mesma ordem.
    struct EscalaPublicadaDTO: Decodable {
        let eventoID: UUID
        let vagas: [VagaPublicadaDTO]
        enum CodingKeys: String, CodingKey { case eventoID = "evento_id"; case vagas }
        func dominio() -> EscalaPublicada { EscalaPublicada(eventoID: eventoID, vagas: vagas.map { $0.dominio() }) }
    }

    struct RepublicarVaga: Encodable {
        let vagaID: UUID
        let inicioEm: String
        let fimEm: String
        let chave: UUID
        enum CodingKeys: String, CodingKey {
            case vagaID = "vaga_id"; case inicioEm = "inicio_em"; case fimEm = "fim_em"; case chave
        }
    }

    struct RepublicarPosicoesRestantes: Encodable {
        let vagaID: UUID
        let chave: UUID
        enum CodingKeys: String, CodingKey {
            case vagaID = "vaga_id"
            case chave
        }
    }

    struct FiltroVagasDTO: Encodable {
        let latitude: Double?
        let longitude: Double?
        let funcaoID: UUID?
        let data: String?
        let distanciaMaxKm: Double?
        let limite: Int?
        let deslocamento: Int?

        init(_ filtro: FiltroVagas) {
            latitude = filtro.referencia?.latitude
            longitude = filtro.referencia?.longitude
            funcaoID = filtro.funcaoID
            data = filtro.data?.contrato
            distanciaMaxKm = filtro.distanciaMaximaKm
            limite = filtro.limite
            deslocamento = filtro.deslocamento
        }

        enum CodingKeys: String, CodingKey {
            case latitude, longitude, data, limite, deslocamento
            case funcaoID = "funcao_id"
            case distanciaMaxKm = "distancia_max_km"
        }
    }

    struct ID: Encodable {
        let id: UUID
        init(_ nome: String, _ id: UUID) { self.id = id; self.nome = nome }
        private let nome: String
        func encode(to encoder: Encoder) throws {
            var container = encoder.container(keyedBy: ChaveDinamica.self)
            try container.encode(id, forKey: ChaveDinamica(stringValue: nome)!)
        }
    }

    // MARK: Candidatura e turno

    struct CandidaturaDTO: Decodable {
        let estado: ResultadoCandidatura.Estado
        let candidaturaID: UUID
        let posicaoID: UUID?
        let turnoID: UUID?
        // O `contato` que o servidor ainda devolve de `candidatar` não é decodificado: ausente, nulo ou
        // de qualquer forma, a candidatura segue (o contato fica fora do app).
        enum CodingKeys: String, CodingKey {
            case estado
            case candidaturaID = "candidatura_id"
            case posicaoID = "posicao_id"
            case turnoID = "turno_id"
        }
        func dominio() -> ResultadoCandidatura {
            ResultadoCandidatura(
                estado: estado,
                candidaturaID: candidaturaID,
                posicaoID: posicaoID,
                turnoID: turnoID
            )
        }
    }

    // MARK: Modo seleção (0.2.24)

    /// `Candidatura` do contrato: o que `minhas_candidaturas` lista e `retirar_candidatura` devolve.
    /// O `CandidaturaDTO` acima é outro schema, o `ResultadoCandidatura` de `candidatar`.
    struct MinhaCandidaturaDTO: Decodable {
        let id: UUID
        let vaga: VagaResumoDTO
        let estado: EstadoCandidatura
        let criadaEm: Date
        let turnoID: UUID?
        enum CodingKeys: String, CodingKey {
            case id, vaga, estado
            case criadaEm = "criada_em"
            case turnoID = "turno_id"
        }
        func dominio() throws -> Candidatura {
            Candidatura(id: id, vaga: try vaga.dominio(), estado: estado, criadaEm: criadaEm, turnoID: turnoID)
        }
    }

    /// `Candidato` do contrato, de `candidatos_da_vaga`.
    struct CandidatoDTO: Decodable {
        let candidaturaID: UUID
        let profissional: PerfilPublicoDTO
        let criadaEm: Date
        /// Opcional na 0.2.38: o servidor anterior não o manda, e ausente vale `false`.
        let daEquipe: Bool?
        enum CodingKeys: String, CodingKey {
            case profissional
            case candidaturaID = "candidatura_id"
            case criadaEm = "criada_em"
            case daEquipe = "da_equipe"
        }
        func dominio() -> Candidato {
            Candidato(candidaturaID: candidaturaID, profissional: profissional.dominio(), criadaEm: criadaEm, daEquipe: daEquipe ?? false)
        }
    }

    /// `ResultadoConfirmacao` do contrato, de `escolher_candidato`. O `estado` é a constante
    /// `confirmada`: outro valor não é esta resposta, e a decodificação falha.
    struct ResultadoConfirmacaoDTO: Decodable {
        enum Estado: String, Decodable { case confirmada }
        let estado: Estado
        let posicaoID: UUID
        let turnoID: UUID
        // O `contato` de `escolher_candidato` não é decodificado, como em `CandidaturaDTO`.
        enum CodingKeys: String, CodingKey {
            case estado
            case posicaoID = "posicao_id"
            case turnoID = "turno_id"
        }
        func dominio() -> ResultadoConfirmacao {
            ResultadoConfirmacao(posicaoID: posicaoID, turnoID: turnoID)
        }
    }

    /// O filtro de `minhas_candidaturas`. Sem estado, o campo não vai, e a função lista todas.
    struct MinhasCandidaturasParametros: Encodable {
        let estado: EstadoCandidatura?
    }

    struct CancelamentoDoTurnoDTO: Decodable {
        let causa: CausaDoCancelamento
        let falta: Bool
        let canceladaEm: Date

        enum CodingKeys: String, CodingKey {
            case causa, falta
            case canceladaEm = "cancelada_em"
        }

        func dominio() -> CancelamentoDoTurno {
            CancelamentoDoTurno(causa: causa, falta: falta, canceladaEm: canceladaEm)
        }
    }

    struct TurnoDTO: Decodable {
        let id: UUID
        let posicaoID: UUID
        let vaga: VagaResumoDTO
        let contraparte: PerfilPublicoDTO
        let contatoVisivelAte: Date?
        let aCaminhoEm: Date?
        let checkinEm: Date?
        let checkinTipo: TipoRegistro?
        let checkinDistanciaM: Int?
        let checkinConfirmadoEm: Date?
        let checkinConfirmadoPor: QuemConfirmouPresenca?
        let confirmadoEm: Date?
        let checkoutEm: Date?
        let checkoutDistanciaM: Int?
        let verificacao: Verificacao
        let valorAcordadoCentavos: Int
        let podeAvaliar: Bool
        let estado: EstadoPosicao?
        let avaliacao: AvaliacaoDTO?
        let avaliacaoInformada: Bool
        let cancelamento: CancelamentoDoTurnoDTO?

        enum CodingKeys: String, CodingKey {
            case id, vaga, contraparte, verificacao, estado, avaliacao, cancelamento
            case posicaoID = "posicao_id"
            case contatoVisivelAte = "contato_visivel_ate"
            case aCaminhoEm = "a_caminho_em"
            case checkinEm = "checkin_em"
            case checkinTipo = "checkin_tipo"
            case checkinDistanciaM = "checkin_distancia_m"
            case checkinConfirmadoEm = "checkin_confirmado_em"
            case checkinConfirmadoPor = "checkin_confirmado_por"
            case confirmadoEm = "confirmado_em"
            case checkoutEm = "checkout_em"
            case checkoutDistanciaM = "checkout_distancia_m"
            case valorAcordadoCentavos = "valor_acordado_centavos"
            case podeAvaliar = "pode_avaliar"
        }

        init(from decoder: Decoder) throws {
            let container = try decoder.container(keyedBy: CodingKeys.self)
            id = try container.decode(UUID.self, forKey: .id)
            posicaoID = try container.decode(UUID.self, forKey: .posicaoID)
            vaga = try container.decode(VagaResumoDTO.self, forKey: .vaga)
            contraparte = try container.decode(PerfilPublicoDTO.self, forKey: .contraparte)
            // Desde a 0.2.122 vem `null`. O servidor anterior à Fase 2 ainda manda uma data, que o app não
            // usa: ilegível, ausente ou nula, o turno segue sem prazo.
            contatoVisivelAte = try? container.decodeIfPresent(Date.self, forKey: .contatoVisivelAte)
            aCaminhoEm = try container.decodeIfPresent(Date.self, forKey: .aCaminhoEm)
            checkinEm = try container.decodeIfPresent(Date.self, forKey: .checkinEm)
            // Como no painel: um tipo de check-in novo fica sem valor, e o turno segue.
            checkinTipo = try container.decodeIfPresent(String.self, forKey: .checkinTipo).flatMap(TipoRegistro.init(rawValue:))
            checkinDistanciaM = try container.decodeIfPresent(Int.self, forKey: .checkinDistanciaM)
            checkinConfirmadoEm = try container.decodeIfPresent(Date.self, forKey: .checkinConfirmadoEm)
            checkinConfirmadoPor = try container.decodeIfPresent(String.self, forKey: .checkinConfirmadoPor)
                .flatMap(QuemConfirmouPresenca.init(rawValue:))
            confirmadoEm = try container.decodeIfPresent(Date.self, forKey: .confirmadoEm)
            checkoutEm = try container.decodeIfPresent(Date.self, forKey: .checkoutEm)
            checkoutDistanciaM = try container.decodeIfPresent(Int.self, forKey: .checkoutDistanciaM)
            verificacao = try container.decode(Verificacao.self, forKey: .verificacao)
            valorAcordadoCentavos = try container.decode(Int.self, forKey: .valorAcordadoCentavos)
            podeAvaliar = try container.decode(Bool.self, forKey: .podeAvaliar)
            // Um estado novo não invalida a lista inteira. Ausente ou desconhecido fica sem estado.
            estado = try container.decodeIfPresent(String.self, forKey: .estado).flatMap(EstadoPosicao.init(rawValue:))
            avaliacaoInformada = container.contains(.avaliacao)
            avaliacao = try container.decodeIfPresent(AvaliacaoDTO.self, forKey: .avaliacao)
            cancelamento = try container.decodeIfPresent(CancelamentoDoTurnoDTO.self, forKey: .cancelamento)
        }

        func dominio() throws -> Turno {
            try Turno(
                id: id,
                posicaoID: posicaoID,
                vaga: vaga.dominio(),
                contraparte: contraparte.dominio(),
                contatoVisivelAte: contatoVisivelAte,
                aCaminhoEm: aCaminhoEm,
                checkin: checkinEm.map {
                    Presenca(instante: $0, tipo: checkinTipo, distanciaMetros: checkinDistanciaM, confirmadaEm: checkinConfirmadoEm,
                             confirmadaPor: checkinConfirmadoPor)
                },
                checkout: checkoutEm.map { Presenca(instante: $0, distanciaMetros: checkoutDistanciaM) },
                verificacao: verificacao,
                valorAcordado: ContratoAPI.dinheiro(valorAcordadoCentavos, campo: "valor_acordado_centavos"),
                podeAvaliar: podeAvaliar,
                estado: estado,
                avaliacao: avaliacao?.dominio(),
                avaliacaoInformada: avaliacaoInformada,
                cancelamento: cancelamento?.dominio(), avaliacaoLidaEm: Date()
            )
        }
    }

    struct ResultadoACaminhoDTO: Decodable {
        let turnoID: UUID
        let aCaminhoEm: Date

        enum CodingKeys: String, CodingKey {
            case turnoID = "turno_id"
            case aCaminhoEm = "a_caminho_em"
        }

        func dominio() -> ResultadoACaminho { ResultadoACaminho(turnoID: turnoID, aCaminhoEm: aCaminhoEm) }
    }

    struct RegistroDePresenca: Encodable {
        let turnoID: UUID
        let distanciaMetros: Int?
        let registradoEm: String

        enum CodingKeys: String, CodingKey {
            case turnoID = "turno_id"
            case distanciaMetros = "distancia_m"
            case registradoEm = "registrado_em"
        }

        // `distancia_m` é obrigatório e aceita nulo: sem localização, ele vai como `null`, não some.
        func encode(to encoder: Encoder) throws {
            var container = encoder.container(keyedBy: CodingKeys.self)
            try container.encode(turnoID, forKey: .turnoID)
            try container.encode(distanciaMetros, forKey: .distanciaMetros)
            try container.encode(registradoEm, forKey: .registradoEm)
        }
    }

    /// O corpo de `fazer_checkin` (0.2.68): `RegistroDePresenca` mais os `sinais` opcionais. Sem `sinais`, a
    /// chave nem vai, e o corpo é o de antes. O check-out continua com `RegistroDePresenca`.
    struct RegistroDeCheckin: Encodable {
        let presenca: RegistroDePresenca
        let sinais: SinaisDoCheckinDTO?

        func encode(to encoder: Encoder) throws {
            try presenca.encode(to: encoder)
            guard let sinais else { return }
            var container = encoder.container(keyedBy: ChaveDinamica.self)
            try container.encode(sinais, forKey: ChaveDinamica(stringValue: "sinais")!)
        }
    }

    /// `SinaisDoCheckin`: os três campos são obrigatórios, e `precisao_m` aceita nulo (vai como `null`).
    struct SinaisDoCheckinDTO: Encodable {
        let localizacaoSimulada: Bool
        let precisaoMetros: Int?
        let saltoDePosicao: Bool

        init(_ sinais: SinaisDoCheckin) {
            localizacaoSimulada = sinais.localizacaoSimulada
            precisaoMetros = sinais.precisaoMetros
            saltoDePosicao = sinais.saltoDePosicao
        }

        enum CodingKeys: String, CodingKey {
            case localizacaoSimulada = "localizacao_simulada"
            case precisaoMetros = "precisao_m"
            case saltoDePosicao = "salto_de_posicao"
        }

        func encode(to encoder: Encoder) throws {
            var container = encoder.container(keyedBy: CodingKeys.self)
            try container.encode(localizacaoSimulada, forKey: .localizacaoSimulada)
            try container.encode(precisaoMetros, forKey: .precisaoMetros)
            try container.encode(saltoDePosicao, forKey: .saltoDePosicao)
        }
    }

    /// `validar_codigo_checkin`: `distancia_m` é obrigatório e aceita nulo, como no check-in.
    struct ValidarCodigoDeCheckin: Encodable {
        let turnoID: UUID
        let codigo: String
        let distanciaMetros: Int?

        enum CodingKeys: String, CodingKey {
            case codigo
            case turnoID = "turno_id"
            case distanciaMetros = "distancia_m"
        }

        func encode(to encoder: Encoder) throws {
            var container = encoder.container(keyedBy: CodingKeys.self)
            try container.encode(turnoID, forKey: .turnoID)
            try container.encode(codigo, forKey: .codigo)
            try container.encode(distanciaMetros, forKey: .distanciaMetros)
        }
    }

    /// `CodigoDeCheckin`: o código em vigor, só para a casa. Nunca vai a log.
    struct CodigoDeCheckinDTO: Decodable {
        let turnoID: UUID?
        let codigo: String
        let expiraEm: Date?
        let segundosRestantes: Int

        enum CodingKeys: String, CodingKey {
            case codigo
            case turnoID = "turno_id"
            case expiraEm = "expira_em"
            case segundosRestantes = "segundos_restantes"
        }

        func dominio(turnoIDFallback: UUID? = nil) -> CodigoDeCheckin {
            let id = turnoID ?? turnoIDFallback ?? UUID()
            let expira = expiraEm ?? Date().addingTimeInterval(TimeInterval(segundosRestantes))
            return CodigoDeCheckin(turnoID: id, codigo: codigo, expiraEm: expira, segundosRestantes: segundosRestantes)
        }
    }

    struct ResultadoRegistroDTO: Decodable {
        let turnoID: UUID
        let tipo: TipoRegistro
        let verificacao: Verificacao
        let registradoEm: Date
        let distanciaMetros: Int?
        let codigoExigido: Bool?
        let codigoDisponivel: Bool?

        enum CodingKeys: String, CodingKey {
            case tipo, verificacao
            case turnoID = "turno_id"
            case registradoEm = "registrado_em"
            case distanciaMetros = "distancia_m"
            case codigoExigido = "codigo_exigido"
            case codigoDisponivel = "codigo_disponivel"
        }

        func dominio() -> ResultadoRegistro {
            ResultadoRegistro(
                turnoID: turnoID, tipo: tipo, verificacao: verificacao, registradoEm: registradoEm,
                distanciaMetros: distanciaMetros, codigoExigido: codigoExigido ?? false, codigoDisponivel: codigoDisponivel ?? false
            )
        }
    }

    struct Avaliar: Encodable {
        let turnoID: UUID
        let resposta: Bool
        enum CodingKeys: String, CodingKey { case turnoID = "turno_id"; case resposta }
    }

    struct AvaliacaoDTO: Decodable {
        let turnoID: UUID
        let resposta: Bool
        let criadaEm: Date
        enum CodingKeys: String, CodingKey { case turnoID = "turno_id"; case resposta; case criadaEm = "criada_em" }
        func dominio() -> Avaliacao { Avaliacao(turnoID: turnoID, resposta: resposta, criadaEm: criadaEm) }
    }

    // MARK: Cancelamento e reabertura

    struct CancelarPosicao: Encodable {
        let posicaoID: UUID
        let motivo: String
        enum CodingKeys: String, CodingKey { case posicaoID = "posicao_id"; case motivo }
    }

    struct CancelarVaga: Encodable {
        let vagaID: UUID
        let motivo: String
        enum CodingKeys: String, CodingKey { case vagaID = "vaga_id"; case motivo }
    }

    struct ResultadoCancelamentoDTO: Decodable {
        let posicaoID: UUID
        let falta: Bool
        let reaberta: Bool
        let novaPosicaoID: UUID?

        enum CodingKeys: String, CodingKey {
            case falta, reaberta
            case posicaoID = "posicao_id"
            case novaPosicaoID = "nova_posicao_id"
        }

        func dominio() -> ResultadoCancelamento {
            ResultadoCancelamento(posicaoID: posicaoID, falta: falta, reaberta: reaberta, novaPosicaoID: novaPosicaoID)
        }
    }

    struct VagaCanceladaDTO: Decodable {
        let vagaID: UUID
        let estado: EstadoVaga
        let posicoesCanceladas: Int

        enum CodingKeys: String, CodingKey {
            case estado
            case vagaID = "vaga_id"
            case posicoesCanceladas = "posicoes_canceladas"
        }

        func dominio() -> VagaCancelada {
            VagaCancelada(vagaID: vagaID, estado: estado, posicoesCanceladas: posicoesCanceladas)
        }
    }

    // MARK: Painel do estabelecimento

    struct EstabelecimentoParametros: Encodable {
        let estabelecimentoID: UUID
        enum CodingKeys: String, CodingKey { case estabelecimentoID = "estabelecimento_id" }
    }

    // MARK: Equipe da casa (RF21, US24; contratos 0.2.73 e 0.2.103)

    /// Item de `membros_do_estabelecimento` (schema `MembroDoEstabelecimento`): sem e-mail, telefone, documento nem `usuario_id`.
    struct MembroDoEstabelecimentoDTO: Decodable {
        let membroID: UUID
        let nome: String
        /// Texto cru: um papel que o app não conhece não derruba a lista nem vira administrador (`dominio()`).
        let papel: String
        let desde: String
        let eVoce: Bool

        enum CodingKeys: String, CodingKey {
            case nome, papel, desde
            case membroID = "membro_id"
            case eVoce = "e_voce"
        }

        func dominio() -> MembroDaCasa {
            let conhecido = PapelMembro(rawValue: papel)
            return MembroDaCasa(
                id: membroID, nome: nome, papel: conhecido ?? .operador, papelConhecido: conhecido != nil,
                desde: ContratoAPI.instante(desde), eVoce: eVoce
            )
        }
    }

    /// Corpo de `convidar_membro`: os nomes do contrato, sem `p_` (desde o B-052, 0.2.104).
    struct ConvidarMembroParametros: Encodable {
        let estabelecimentoID: UUID
        let email: String
        let papel: PapelMembro
        enum CodingKeys: String, CodingKey {
            case email, papel
            case estabelecimentoID = "estabelecimento_id"
        }
    }

    /// Resposta de `convidar_membro`: o token de 64 hexadecimais e quando vence.
    struct ConviteMembroDTO: Decodable {
        let conviteID: UUID?
        let token: String
        let expiraEm: String
        enum CodingKeys: String, CodingKey {
            case conviteID = "convite_id"
            case token
            case expiraEm = "expira_em"
        }
        func dominio() -> ConviteDeMembro { ConviteDeMembro(id: conviteID, token: token, expiraEm: ContratoAPI.instante(expiraEm)) }
    }

    /// Um item de `convites_do_estabelecimento` (0.2.158). Sem token.
    struct ConvitePendenteDTO: Decodable {
        let conviteID: UUID
        let email: String
        let papel: String
        let criadoEm: String
        let expiraEm: String
        enum CodingKeys: String, CodingKey {
            case conviteID = "convite_id"
            case email, papel
            case criadoEm = "criado_em"
            case expiraEm = "expira_em"
        }
        func dominio() -> ConvitePendente {
            let conhecido = PapelMembro(rawValue: papel)
            return ConvitePendente(id: conviteID, email: email, papel: conhecido ?? .operador, papelConhecido: conhecido != nil,
                                   criadoEm: ContratoAPI.instante(criadoEm), expiraEm: ContratoAPI.instante(expiraEm))
        }
    }

    struct CancelarConviteParametros: Encodable {
        let conviteID: UUID
        enum CodingKeys: String, CodingKey { case conviteID = "convite_id" }
    }

    struct ConviteCanceladoDTO: Decodable {
        let cancelado: Bool
    }

    /// Corpo de `aceitar_convite_membro`.
    struct AceitarConviteParametros: Encodable {
        let token: String
    }

    /// Resposta de `aceitar_convite_membro`: a casa e o papel; os dois podem faltar.
    struct MembroAdicionadoDTO: Decodable {
        let estabelecimentoID: UUID?
        let papel: PapelMembro?
        enum CodingKeys: String, CodingKey {
            case papel
            case estabelecimentoID = "estabelecimento_id"
        }
        func dominio() -> MembroAdicionado { MembroAdicionado(estabelecimentoID: estabelecimentoID, papel: papel) }
    }

    /// Corpo de `remover_membro`: `membro_id` é o do vínculo, o que `membros_do_estabelecimento` devolve.
    struct RemoverMembroParametros: Encodable {
        let estabelecimentoID: UUID
        let membroID: UUID
        enum CodingKeys: String, CodingKey {
            case estabelecimentoID = "estabelecimento_id"
            case membroID = "membro_id"
        }
    }

    /// Corpo de `transferir_administracao`: `novo_admin_id` é o `membro_id` de quem vira administrador.
    struct TransferirAdministracaoParametros: Encodable {
        let estabelecimentoID: UUID
        let novoAdminID: UUID
        enum CodingKeys: String, CodingKey {
            case estabelecimentoID = "estabelecimento_id"
            case novoAdminID = "novo_admin_id"
        }
    }

    /// Respostas de `remover_membro` e `transferir_administracao`: só o `status` importa, e a ausência dele não derruba
    /// a chamada que o servidor já concluiu com 200.
    struct ConfirmacaoDeMembroDTO: Decodable {
        let status: String?
    }

    /// `MembroDaEquipe` do contrato: corpo e resposta de `incluir_na_equipe` e `remover_da_equipe`.
    struct MembroDaEquipeDTO: Codable {
        let estabelecimentoID: UUID
        let profissionalID: UUID

        init(_ membro: MembroDaEquipe) {
            estabelecimentoID = membro.estabelecimentoID
            profissionalID = membro.profissionalID
        }

        enum CodingKeys: String, CodingKey {
            case estabelecimentoID = "estabelecimento_id"
            case profissionalID = "profissional_id"
        }

        func dominio() -> MembroDaEquipe {
            MembroDaEquipe(estabelecimentoID: estabelecimentoID, profissionalID: profissionalID)
        }
    }

    struct PainelParametros: Encodable {
        let estabelecimentoID: UUID
        let de: String
        let ate: String
        enum CodingKeys: String, CodingKey { case estabelecimentoID = "estabelecimento_id"; case de, ate }
    }

    struct CancelamentoDaPosicaoDTO: Decodable {
        let causa: CausaDoCancelamento
        let falta: Bool
        let motivo: String?
        let canceladaEm: Date

        enum CodingKeys: String, CodingKey {
            case causa, falta, motivo
            case canceladaEm = "cancelada_em"
        }

        func dominio() -> CancelamentoDaPosicao {
            CancelamentoDaPosicao(causa: causa, falta: falta, motivo: motivo, canceladaEm: canceladaEm)
        }
    }

    struct PosicaoNoPainelDTO: Decodable {
        let id: UUID
        let estado: EstadoPosicao
        let profissional: PerfilPublicoDTO?
        let turnoID: UUID?
        let verificacao: Verificacao?
        let emAtraso: Bool
        let aCaminhoEm: Date?
        let checkinEm: Date?
        let checkinTipo: TipoRegistro?
        let checkinConfirmadoEm: Date?
        let checkinConfirmadoPor: QuemConfirmouPresenca?
        let cancelamento: CancelamentoDaPosicaoDTO?

        enum CodingKeys: String, CodingKey {
            case id, estado, profissional, verificacao, cancelamento
            case turnoID = "turno_id"
            case emAtraso = "em_atraso"
            case aCaminhoEm = "a_caminho_em"
            case checkinEm = "checkin_em"
            case checkinTipo = "checkin_tipo"
            case checkinConfirmadoEm = "checkin_confirmado_em"
            case checkinConfirmadoPor = "checkin_confirmado_por"
        }

        init(from decoder: Decoder) throws {
            let container = try decoder.container(keyedBy: CodingKeys.self)
            id = try container.decode(UUID.self, forKey: .id)
            estado = try container.decode(EstadoPosicao.self, forKey: .estado)
            profissional = try container.decodeIfPresent(PerfilPublicoDTO.self, forKey: .profissional)
            turnoID = try container.decodeIfPresent(UUID.self, forKey: .turnoID)
            verificacao = try container.decodeIfPresent(Verificacao.self, forKey: .verificacao)
            emAtraso = try container.decode(Bool.self, forKey: .emAtraso)
            aCaminhoEm = try container.decodeIfPresent(Date.self, forKey: .aCaminhoEm)
            checkinEm = try container.decodeIfPresent(Date.self, forKey: .checkinEm)
            if let tipoRaw = try container.decodeIfPresent(String.self, forKey: .checkinTipo) {
                checkinTipo = TipoRegistro(rawValue: tipoRaw)
            } else {
                checkinTipo = nil
            }
            checkinConfirmadoEm = try container.decodeIfPresent(Date.self, forKey: .checkinConfirmadoEm)
            checkinConfirmadoPor = try container.decodeIfPresent(String.self, forKey: .checkinConfirmadoPor)
                .flatMap(QuemConfirmouPresenca.init(rawValue:))
            cancelamento = try container.decodeIfPresent(CancelamentoDaPosicaoDTO.self, forKey: .cancelamento)
        }

        func dominio() -> PosicaoNoPainel {
            PosicaoNoPainel(
                id: id, estado: estado, profissional: profissional?.dominio(), turnoID: turnoID, verificacao: verificacao,
                emAtraso: emAtraso, aCaminhoEm: aCaminhoEm,
                checkinEm: checkinEm, checkinTipo: checkinTipo, checkinConfirmadoEm: checkinConfirmadoEm,
                checkinConfirmadoPor: checkinConfirmadoPor, cancelamento: cancelamento?.dominio()
            )
        }
    }

    struct VagaNoPainelDTO: Decodable {
        let vaga: VagaResumoDTO
        let modo: ModoPreenchimento
        let estado: EstadoVaga
        let oculta: Bool
        let alertaVagaVazia: Bool
        let candidatosPendentes: Int
        let posicoes: [PosicaoNoPainelDTO]
        /// Posições que vieram com valor que este app não conhece (estado novo, por exemplo) e saíram.
        let posicoesDescartadas: Int
        let republicavelEmUrgencia: Int?

        enum CodingKeys: String, CodingKey {
            case vaga, modo, estado, oculta, posicoes
            case alertaVagaVazia = "alerta_vaga_vazia"
            case candidatosPendentes = "candidatos_pendentes"
            case republicavelEmUrgencia = "republicavel_em_urgencia"
        }

        init(from decoder: Decoder) throws {
            let container = try decoder.container(keyedBy: CodingKeys.self)
            vaga = try container.decode(VagaResumoDTO.self, forKey: .vaga)
            modo = try container.decode(ModoPreenchimento.self, forKey: .modo)
            estado = try container.decode(EstadoVaga.self, forKey: .estado)
            oculta = try container.decode(Bool.self, forKey: .oculta)
            alertaVagaVazia = try container.decode(Bool.self, forKey: .alertaVagaVazia)
            candidatosPendentes = try container.decode(Int.self, forKey: .candidatosPendentes)
            republicavelEmUrgencia = try container.decodeIfPresent(Int.self, forKey: .republicavelEmUrgencia)
            let lidas = try container.decode([ItemTolerante<PosicaoNoPainelDTO>].self, forKey: .posicoes)
            posicoes = lidas.compactMap(\.valor)
            posicoesDescartadas = lidas.count - posicoes.count
        }

        func dominio() throws -> VagaNoPainel {
            try VagaNoPainel(
                vaga: vaga.dominio(),
                modo: modo,
                estado: estado,
                oculta: oculta,
                alertaVagaVazia: alertaVagaVazia,
                candidatosPendentes: candidatosPendentes,
                posicoes: posicoes.map { $0.dominio() },
                republicavelEmUrgencia: republicavelEmUrgencia
            )
        }
    }

    /// O painel é uma resposta só com duas listas dentro: uma vaga ou posição com valor novo do
    /// contrato sai da lista, e o resto do painel segue. `descartados` soma vagas e posições que
    /// saíram, para o cliente registrar a quantidade.
    struct PainelDTO: Decodable {
        let estabelecimentoID: UUID
        let vagas: [VagaNoPainelDTO]
        let checkinsPendentes: [UUID]
        let descartados: Int

        enum CodingKeys: String, CodingKey {
            case vagas
            case estabelecimentoID = "estabelecimento_id"
            case checkinsPendentes = "checkins_pendentes"
        }

        init(from decoder: Decoder) throws {
            let container = try decoder.container(keyedBy: CodingKeys.self)
            estabelecimentoID = try container.decode(UUID.self, forKey: .estabelecimentoID)
            checkinsPendentes = try container.decode([UUID].self, forKey: .checkinsPendentes)
            let lidas = try container.decode([ItemTolerante<VagaNoPainelDTO>].self, forKey: .vagas)
            vagas = lidas.compactMap(\.valor)
            descartados = (lidas.count - vagas.count) + vagas.reduce(0) { $0 + $1.posicoesDescartadas }
        }

        /// A vaga cujo conteúdo não cabe no domínio (valor fora do contrato) também sai, em vez de
        /// derrubar o painel.
        func dominio() throws -> Painel {
            Painel(estabelecimentoID: estabelecimentoID, vagas: vagas.compactMap { try? $0.dominio() }, checkinsPendentes: checkinsPendentes)
        }
    }

    // MARK: Confiança e direitos

    struct Denunciar: Encodable {
        let alvoTipo: TipoPerfilPublico
        let alvoID: UUID
        let turnoID: UUID?
        let motivo: MotivoDenuncia
        let relato: String
        let chave: UUID
        let midiaID: UUID?
        let chamadaID: UUID?
        let vagaID: UUID?
        let conteudo: ConteudoDenunciado?
        let papel: PapelDeQuemAvisa?
        let representacao: RepresentacaoDeQuemAvisa?
        let pareceMenor: PareceMenor?

        init(_ denuncia: Denuncia) {
            conteudo = denuncia.conteudo
            papel = denuncia.papel
            representacao = denuncia.representacao
            pareceMenor = denuncia.pareceMenor
            alvoTipo = denuncia.alvo.tipo
            alvoID = denuncia.alvo.id
            turnoID = denuncia.turnoID
            motivo = denuncia.motivo
            relato = denuncia.relato
            chave = denuncia.chave
            midiaID = denuncia.midiaID
            chamadaID = denuncia.chamadaID
            vagaID = denuncia.vagaID
        }

        // `turno_id`, `midia_id` (0.2.54), `chamada_id` (0.2.71) e `vaga_id` (0.2.139) são opcionais: sem valor, o campo não vai.
        enum CodingKeys: String, CodingKey {
            case motivo, relato, chave
            case alvoTipo = "alvo_tipo"
            case alvoID = "alvo_id"
            case turnoID = "turno_id"
            case midiaID = "midia_id"
            case chamadaID = "chamada_id"
            case vagaID = "vaga_id"
            case conteudo, papel, representacao
            case pareceMenor = "parece_menor"
        }
    }

    struct Bloquear: Encodable {
        let alvoTipo: TipoPerfilPublico
        let alvoID: UUID

        /// Sem a frase na tela, o campo não vai (nem `null`).
        let regraDoBloqueio: String?

        init(_ alvo: Alvo, regraDoBloqueio: String? = nil) {
            self.regraDoBloqueio = regraDoBloqueio
            alvoTipo = alvo.tipo
            alvoID = alvo.id
        }

        enum CodingKeys: String, CodingKey {
            case alvoTipo = "alvo_tipo"
            case alvoID = "alvo_id"
            case regraDoBloqueio = "regra_do_bloqueio"
        }
    }

    struct Desbloquear: Encodable {
        let alvoTipo: TipoPerfilPublico
        let alvoID: UUID

        init(_ alvo: Alvo) {
            alvoTipo = alvo.tipo
            alvoID = alvo.id
        }

        enum CodingKeys: String, CodingKey {
            case alvoTipo = "alvo_tipo"
            case alvoID = "alvo_id"
        }
    }

    struct ContestarSuspensao: Encodable {
        let relato: String
    }

    // MARK: Por que recebo vagas (RF27)

    struct PedirRevisaoDespacho: Encodable {
        let relato: String
    }

    struct CriteriosDeNotificacaoDTO: Decodable {
        struct EquipeDTO: Decodable {
            let estabelecimentoID: UUID
            let nome: String

            enum CodingKeys: String, CodingKey {
                case nome
                case estabelecimentoID = "estabelecimento_id"
            }
        }

        let funcoes: [FuncaoDTO]
        let disponibilidades: [JanelaDTO]
        let distanciaMaximaKm: Double
        let equipesDeConfianca: [EquipeDTO]
        let notificacoesNoMaximoACadaMin: Int
        /// 0.2.62: opcional; ausente (servidor anterior) e `null` dão `nil`.
        let contestacao: ProtocoloDTO?

        enum CodingKeys: String, CodingKey {
            case funcoes, disponibilidades, contestacao
            case distanciaMaximaKm = "distancia_maxima_km"
            case equipesDeConfianca = "equipes_de_confianca"
            case notificacoesNoMaximoACadaMin = "notificacoes_no_maximo_a_cada_min"
        }

        func dominio() throws -> CriteriosDeNotificacao {
            try CriteriosDeNotificacao(
                funcoes: funcoes.map { $0.dominio() },
                disponibilidades: disponibilidades.map { try $0.dominio() },
                distanciaMaximaKm: distanciaMaximaKm,
                equipesDeConfianca: equipesDeConfianca.map { EquipeDeConfiancaDoProfissional(estabelecimentoID: $0.estabelecimentoID, nome: $0.nome) },
                notificacoesNoMaximoACadaMin: notificacoesNoMaximoACadaMin,
                contestacao: contestacao?.dominio()
            )
        }
    }

    struct ProtocoloDTO: Decodable {
        let ocorrenciaID: UUID
        let tipo: TipoDeProtocolo
        let criadaEm: Date
        let prazoRespostaAte: String
        /// 0.2.139: só nos dois motivos com prazo em lei.
        let conteudoOculto: Bool?
        let decidirAte: Date?

        enum CodingKeys: String, CodingKey {
            case tipo
            case ocorrenciaID = "ocorrencia_id"
            case criadaEm = "criada_em"
            case prazoRespostaAte = "prazo_resposta_ate"
            case conteudoOculto = "conteudo_oculto"
            case decidirAte = "decidir_ate"
        }

        func dominio() throws -> Protocolo {
            guard let prazo = try? DataCivil(prazoRespostaAte) else { throw ErroDeConversao(campo: "prazo_resposta_ate") }
            return Protocolo(ocorrenciaID: ocorrenciaID, tipo: tipo, criadaEm: criadaEm, prazoRespostaAte: prazo,
                             conteudoOculto: conteudoOculto, decidirAte: decidirAte)
        }
    }

    struct AbrirSuporte: Encodable {
        let turnoID: UUID
        let categoria: String
        let chave: UUID

        init(turnoID: UUID, categoria: CategoriaSuporte, chave: UUID) {
            self.turnoID = turnoID
            self.categoria = categoria.rawValue
            self.chave = chave
        }

        enum CodingKeys: String, CodingKey {
            case turnoID = "turno_id"
            case categoria
            case chave
        }
    }

    struct BloqueioDTO: Decodable {
        let alvoTipo: TipoPerfilPublico
        let alvoID: UUID
        let criadoEm: Date

        enum CodingKeys: String, CodingKey {
            case alvoTipo = "alvo_tipo"
            case alvoID = "alvo_id"
            case criadoEm = "criado_em"
        }

        func dominio() -> Bloqueio {
            Bloqueio(alvo: Alvo(tipo: alvoTipo, id: alvoID), criadoEm: criadoEm)
        }
    }

    struct ItemBloqueioDTO: Decodable {
        let alvoTipo: TipoPerfilPublico
        let alvoID: UUID
        let nome: String
        let criadoEm: Date

        enum CodingKeys: String, CodingKey {
            case alvoTipo = "alvo_tipo"
            case alvoID = "alvo_id"
            case nome
            case criadoEm = "criado_em"
        }

        func dominio() -> ItemBloqueio {
            ItemBloqueio(alvo: Alvo(tipo: alvoTipo, id: alvoID), nome: nome, criadoEm: criadoEm)
        }
    }

    struct SituacaoDaContaDTO: Decodable {
        struct SuspensaoDTO: Decodable {
            let motivo: String
            let desde: Date
            let contestacao: ProtocoloDTO?
        }

        let estado: EstadoConta
        let suspensao: SuspensaoDTO?

        func dominio() throws -> SituacaoDaConta {
            try SituacaoDaConta(
                estado: estado,
                suspensao: suspensao.map { Suspensao(motivo: $0.motivo, desde: $0.desde, contestacao: try $0.contestacao?.dominio()) }
            )
        }
    }

    // MARK: Exportação de turnos (contrato 0.2.32; a 0.2.33 não muda o endpoint)

    /// Corpo de `POST /exportar-turnos`. Os instantes levam milissegundos: o último é 23:59:59.999
    /// de São Paulo, e sem a fração o último segundo do período ficaria de fora. Sem estabelecimento,
    /// a chave não vai, e o servidor usa os turnos de quem chama como profissional. Datas omitidas
    /// também não vão no corpo: a janela padrão é resolvida pelo servidor.
    struct ExportarTurnos: Encodable {
        let de: String?
        let ate: String?
        let formato: FormatoExportacao
        let estabelecimentoID: UUID?

        enum CodingKeys: String, CodingKey {
            case de, ate, formato
            case estabelecimentoID = "estabelecimento_id"
        }

        init(_ pedido: PedidoExportacaoTurnos) {
            de = pedido.de.map(ContratoAPI.textoComMilissegundos)
            ate = pedido.ate.map(ContratoAPI.textoComMilissegundos)
            formato = pedido.formato
            estabelecimentoID = pedido.estabelecimentoID
        }
    }

    // MARK: Aplicativo

    struct RecursosDoAppDTO: Decodable {
        let fotoDePerfil: Bool?
        let chamadaDireta: Bool?
        let perfilRico: Bool?
        let checkinPorCodigo: Bool?
        /// 0.2.88. Só vale `true` com `chamada_direta` também `true` (o domínio confere).
        let buscaProfissionais: Bool?
        let documentoProfissionalObrigatorio: Bool?
        /// 0.2.142. Só vem quando está ligado.
        let valorSugerido: Bool?
        /// 0.2.139. Só vem `true` com o esconder na hora ligado no servidor.
        let denunciaUrgente: Bool?
        /// Só vem quando está ligado.
        let aceiteDoBloqueio: Bool?
        /// Só vem quando está ligado.
        let cancelarConvite: Bool?

        enum CodingKeys: String, CodingKey {
            case fotoDePerfil = "foto_de_perfil"
            case chamadaDireta = "chamada_direta"
            case perfilRico = "perfil_rico"
            case checkinPorCodigo = "checkin_por_codigo"
            case buscaProfissionais = "busca_profissionais"
            case documentoProfissionalObrigatorio = "documento_profissional_obrigatorio"
            case valorSugerido = "valor_sugerido"
            case denunciaUrgente = "denuncia_urgente"
            case aceiteDoBloqueio = "aceite_do_bloqueio"
            case cancelarConvite = "cancelar_convite"
        }

        func dominio() -> RecursosDoApp {
            RecursosDoApp(
                fotoDePerfil: fotoDePerfil ?? false,
                chamadaDireta: chamadaDireta ?? false,
                perfilRico: perfilRico ?? false,
                checkinPorCodigo: checkinPorCodigo ?? false,
                buscaProfissionais: buscaProfissionais ?? false,
                documentoProfissionalObrigatorio: documentoProfissionalObrigatorio ?? false,
                valorSugerido: valorSugerido ?? false,
                denunciaUrgente: denunciaUrgente ?? false,
                aceiteDoBloqueio: aceiteDoBloqueio ?? false,
                cancelarConvite: cancelarConvite ?? false
            )
        }
    }

    /// 0.2.142. Uma linha da tabela da convenção; a que vier incompleta sai da lista.
    struct ValorParaCompararDTO: Decodable {
        let funcaoID: UUID
        let titulo: String
        let valorNoEstabelecimentoCentavos: Int
        let valorForaCentavos: Int
        let horasLimite: Int
        let fonteURL: URL
        let validoAte: String

        enum CodingKeys: String, CodingKey {
            case funcaoID = "funcao_id"
            case titulo
            case valorNoEstabelecimentoCentavos = "valor_no_estabelecimento_centavos"
            case valorForaCentavos = "valor_fora_centavos"
            case horasLimite = "horas_limite"
            case fonteURL = "fonte_url"
            case validoAte = "valido_ate"
        }

        func dominio() throws -> ValorParaComparar {
            guard let valor = ValorParaComparar(
                funcaoID: funcaoID, titulo: titulo, noEstabelecimentoCentavos: valorNoEstabelecimentoCentavos,
                foraCentavos: valorForaCentavos, horasLimite: horasLimite, fonte: fonteURL, validoAte: validoAte
            ) else { throw ErroDaApi(codigo: .respostaInvalida) }
            return valor
        }
    }

    struct ConfiguracaoDoAppDTO: Decodable {
        let plataforma: Plataforma?
        let versaoMinima: String
        let versaoRecomendada: String
        let urlDaLoja: URL
        let mensagem: String?
        /// 0.2.54: ausente vale tudo desligado.
        let recursos: RecursosDoAppDTO?
        /// 0.2.120: ausente ou inválido vale 60s.
        let reenviarOTPEmSegundos: Int?

        enum CodingKeys: String, CodingKey {
            case plataforma
            case mensagem
            case recursos
            case versaoMinima = "versao_minima"
            case versaoRecomendada = "versao_recomendada"
            case urlDaLoja = "url_da_loja"
            case reenviarOTPEmSegundos = "reenviar_otp_em_segundos"
        }

        /// Hosts oficiais permitidos para o redirecionamento da App Store (Apple).
        static let hostsDaAppStore: Set<String> = ["apps.apple.com", "itunes.apple.com"]
        static let urlPadraoDaLoja = URL(string: "https://apps.apple.com/")!
        private static let log = Logger(subsystem: "com.frila.org.app", category: "contrato")

        func dominio() -> ConfiguracaoApp {
            ConfiguracaoApp(
                versaoMinima: versaoMinima,
                versaoRecomendada: versaoRecomendada,
                mensagem: mensagem,
                urlDaLoja: Self.urlSeguraDaLoja(urlDaLoja),
                recursos: recursos?.dominio() ?? .desligados,
                reenviarOTPEmSegundos: ConfiguracaoApp.normalizarCooldownOTP(reenviarOTPEmSegundos)
            )
        }

        /// A URL como veio, se for https e pertencer aos domínios oficiais da App Store da Apple;
        /// caso contrário (esquema inseguro, host arbitrário ou malicioso), recorre à URL oficial segura da App Store.
        static func urlSeguraDaLoja(_ url: URL) -> URL {
            if url.scheme?.lowercased() == "https", let host = url.host()?.lowercased(), hostsDaAppStore.contains(host) {
                return url
            }
            log.notice("url_da_loja_saneada")
            return urlPadraoDaLoja
        }
    }

    // MARK: Foto de perfil (0.2.54)

    /// O schema `Midia`: a mídia como o dono a vê.
    struct MidiaDTO: Decodable {
        let id: UUID
        let tipo: TipoMidia
        let estado: EstadoMidia
        let motivoRecusa: MotivoRecusaMidia?
        let podePedirNovaAnalise: Bool
        let url: URL?
        let estabelecimentoID: UUID?
        let enviadaEm: Date?
        let decididaEm: Date?

        enum CodingKeys: String, CodingKey {
            case id, tipo, estado, url
            case motivoRecusa = "motivo_recusa"
            case podePedirNovaAnalise = "pode_pedir_nova_analise"
            case estabelecimentoID = "estabelecimento_id"
            case enviadaEm = "enviada_em"
            case decididaEm = "decidida_em"
        }

        func dominio() -> Midia {
            Midia(
                id: id, tipo: tipo, estado: estado, motivoRecusa: motivoRecusa,
                podePedirNovaAnalise: podePedirNovaAnalise, url: url,
                estabelecimentoID: estabelecimentoID, enviadaEm: enviadaEm, decididaEm: decididaEm
            )
        }
    }

    /// Resposta de `solicitar_upload_midia`.
    struct UploadMidiaDTO: Decodable {
        let midiaID: UUID
        let uploadURL: URL
        let uploadURLMiniatura: URL?
        let expiraEm: Date

        enum CodingKeys: String, CodingKey {
            case midiaID = "midia_id"
            case uploadURL = "upload_url"
            case uploadURLMiniatura = "upload_url_miniatura"
            case expiraEm = "expira_em"
        }

        func dominio() -> UploadDeMidia {
            UploadDeMidia(midiaID: midiaID, uploadURL: uploadURL, uploadURLMiniatura: uploadURLMiniatura, expiraEm: expiraEm)
        }
    }

    /// Parâmetros de `solicitar_upload_midia`.
    struct SolicitarUploadMidia: Encodable {
        let tipo: TipoMidia
        let mime: String
        let bytes: Int
        let estabelecimentoID: UUID?

        init(_ pedido: PedidoDeUploadDeMidia) {
            tipo = pedido.tipo
            mime = pedido.mime
            bytes = pedido.bytes
            estabelecimentoID = pedido.estabelecimentoID
        }

        enum CodingKeys: String, CodingKey {
            case tipo, mime, bytes
            case estabelecimentoID = "estabelecimento_id"
        }
    }

    struct RegistrarDispositivo: Encodable {
        let tokenFCM: String
        let plataforma = Plataforma.ios
        let versaoApp: String?

        init(tokenFCM: String, versaoApp: String? = nil) {
            self.tokenFCM = tokenFCM
            self.versaoApp = versaoApp
        }

        enum CodingKeys: String, CodingKey {
            case plataforma
            case tokenFCM = "token_fcm"
            case versaoApp = "versao_app"
        }

        func encode(to encoder: Encoder) throws {
            var container = encoder.container(keyedBy: CodingKeys.self)
            try container.encode(plataforma, forKey: .plataforma)
            try container.encode(tokenFCM, forKey: .tokenFCM)
            try container.encodeIfPresent(versaoApp, forKey: .versaoApp)
        }
    }

    struct RemoverDispositivo: Encodable {
        let tokenFCM: String

        enum CodingKeys: String, CodingKey {
            case tokenFCM = "token_fcm"
        }
    }

    struct DispositivoDTO: Decodable {
        let plataforma: Plataforma
        let atualizadoEm: Date
        let vinculoID: UUID?

        enum CodingKeys: String, CodingKey {
            case plataforma
            case atualizadoEm = "atualizado_em"
            case vinculoID = "vinculo_id"
        }

        func dominio() -> Dispositivo {
            Dispositivo(plataforma: plataforma, atualizadoEm: atualizadoEm, vinculoID: vinculoID)
        }
    }

    struct RemocaoDTO: Decodable {
        let removido: Bool
    }

    // MARK: Telemetria (RN15, RNF08, contrato 0.2.41)

    struct RegistrarEvento: Encodable {
        let evento: String
        let vagaID: UUID?
        let turnoID: UUID?
        let ocorridoEm: String?

        init(_ registro: RegistroDeEvento) {
            self.evento = registro.evento.rawValue
            self.vagaID = registro.vagaID
            self.turnoID = registro.turnoID
            self.ocorridoEm = registro.ocorridoEm.map { ContratoAPI.texto($0) }
        }

        enum CodingKeys: String, CodingKey {
            case evento
            case vagaID = "vaga_id"
            case turnoID = "turno_id"
            case ocorridoEm = "ocorrido_em"
        }
    }

    struct RegistrarEventoRespostaDTO: Decodable {
        let registrado: Bool
    }
}

private enum FormatosDeInstante {
    // ISO8601DateFormatter é seguro entre threads; o compilador só não sabe disso.
    nonisolated(unsafe) static let comFracao: ISO8601DateFormatter = {
        let formatador = ISO8601DateFormatter()
        formatador.formatOptions = [.withInternetDateTime, .withFractionalSeconds]
        return formatador
    }()

    nonisolated(unsafe) static let semFracao: ISO8601DateFormatter = {
        let formatador = ISO8601DateFormatter()
        formatador.formatOptions = [.withInternetDateTime]
        return formatador
    }()
}

private struct ChaveDinamica: CodingKey {
    let stringValue: String
    let intValue: Int? = nil
    init?(stringValue: String) { self.stringValue = stringValue }
    init?(intValue: Int) { nil }
}

// MARK: - Busca de profissionais (contrato 0.2.88)

extension ContratoAPI {
    /// Corpo de `POST /rpc/buscar_profissionais`. Campo ausente fica fora do corpo: sem `regiao_id`
    /// vale a região da casa, e o horário vai inteiro (início e fim) ou não vai.
    struct BuscarProfissionais: Encodable {
        let filtro: FiltroBuscaProfissionais
        let cursor: String?
        let limite: Int?

        enum CodingKeys: String, CodingKey {
            case estabelecimentoID = "estabelecimento_id"
            case funcaoID = "funcao_id"
            case regiaoID = "regiao_id"
            case inicioEm = "inicio_em"
            case fimEm = "fim_em"
            case cursor, limite
        }

        func encode(to encoder: any Encoder) throws {
            var c = encoder.container(keyedBy: CodingKeys.self)
            try c.encode(filtro.estabelecimentoID, forKey: .estabelecimentoID)
            try c.encode(filtro.funcaoID, forKey: .funcaoID)
            try c.encodeIfPresent(filtro.regiaoID, forKey: .regiaoID)
            if let horario = filtro.horario {
                try c.encode(ContratoAPI.texto(horario.inicio), forKey: .inicioEm)
                try c.encode(ContratoAPI.texto(horario.fim), forKey: .fimEm)
            }
            try c.encodeIfPresent(cursor, forKey: .cursor)
            try c.encodeIfPresent(limite.map { min(max($0, 1), FiltroBuscaProfissionais.limiteDaPagina) }, forKey: .limite)
        }
    }

    /// `CartaoProfissional`: um resultado da busca, sem foto e sem contato.
    struct CartaoProfissionalDTO: Decodable {
        let id: UUID
        let nome: String
        let servico: ServicoNoPerfilDTO
        let regioes: [RegiaoAdministrativaDTO]
        let atendeTodoDF: Bool
        let distanciaFaixa: FaixaDistancia
        let reputacao: ReputacaoDTO
        let disponivelNoHorario: Bool?
        /// 0.2.90 (CD-B07): como em `PerfilPublicoDTO`, só vêm com a foto aprovada e o recurso ligado.
        let fotoURL: URL?
        let fotoID: UUID?

        enum CodingKeys: String, CodingKey {
            case id, nome, servico, regioes, reputacao
            case atendeTodoDF = "atende_todo_df"
            case distanciaFaixa = "distancia_faixa"
            case disponivelNoHorario = "disponivel_no_horario"
            case fotoURL = "foto_url"
            case fotoID = "foto_id"
        }

        func dominio() -> CartaoProfissional {
            CartaoProfissional(
                id: id, nome: nome, servico: servico.dominio(), regioes: regioes.map { $0.dominio() },
                atendeTodoDF: atendeTodoDF, distanciaFaixa: distanciaFaixa, reputacao: reputacao.dominio(),
                disponivelNoHorario: disponivelNoHorario, fotoURL: fotoURL, fotoID: fotoID
            )
        }
    }

    /// Resposta 200 de `buscar_profissionais`. O cartão com valor que este app não conhece (faixa de
    /// distância nova, unidade nova) sai da página, e os outros seguem.
    struct RespostaBuscarProfissionais: Decodable {
        let itens: [ItemTolerante<CartaoProfissionalDTO>]
        let proximoCursor: String?

        enum CodingKeys: String, CodingKey {
            case itens
            case proximoCursor = "proximo_cursor"
        }

        func dominio() -> (pagina: PaginaBuscaProfissionais, descartados: Int) {
            let (cartoes, descartados) = itens.validos { $0.dominio() }
            return (PaginaBuscaProfissionais(itens: cartoes, proximoCursor: proximoCursor), descartados)
        }
    }
}
