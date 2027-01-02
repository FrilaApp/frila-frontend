import FrilaDominio
import Observation
import SwiftUI

public enum RotaEntrada: Hashable, Sendable {
    case entrada
    case codigo(email: String)
    case senha(email: String)
    case desafioDispositivo(email: String, desafioID: String)
    case recuperacao(email: String)
    case codigoDeRecuperacao(email: String)
    case definirSenhaAposRecuperacao(manterDispositivoAtual: Bool = false)
    case cadastro(email: String)
}

@MainActor @Observable
public final class EstadoDoFluxoDeEntrada {
    private let api: any ApiCliente
    private let relogio: any Relogio
    private let verificadorDeIdade: any VerificadorDeIdade

    public var rotaAtual: RotaEntrada
    public var entradaVM: EntradaViewModel
    public var codigoVM: CodigoViewModel?
    public var entradaComSenhaVM: EntradaComSenhaViewModel?
    public var recuperacaoVM: RecuperacaoSenhaViewModel?
    public var destinoAposDefinirSenha: DestinoCodigo?
    public var cadastroVM: CadastroViewModel?
    public var esperaPadraoOTPSegundos: Int = ConfiguracaoApp.cooldownPadraoOTPSegundos
    public var documentoProfissionalObrigatorio = false

    public init(
        api: any ApiCliente,
        relogio: any Relogio = RelogioDoSistema(),
        verificadorDeIdade: any VerificadorDeIdade = VerificadorDeIdadeIndisponivel(),
        rotaInicial: RotaEntrada = .senha(email: "")
    ) {
        self.api = api
        self.relogio = relogio
        self.verificadorDeIdade = verificadorDeIdade
        self.rotaAtual = rotaInicial
        self.entradaVM = EntradaViewModel(api: api)
    }

    /// Limpa qualquer passo transitório (código, desafio de dispositivo, recuperação ou cadastro)
    /// ao concluir a entrada, garantindo que uma saída ou revogação posterior nunca reabra a tela
    /// de código já consumido.
    public func reiniciarParaEntrada() {
        rotaAtual = .senha(email: "")
        codigoVM = nil
        entradaComSenhaVM = nil
        recuperacaoVM = nil
        destinoAposDefinirSenha = nil
        cadastroVM = nil
        entradaVM = EntradaViewModel(api: api)
    }

    public func voltarParaSenha(email: String) {
        codigoVM = nil
        recuperacaoVM = nil
        destinoAposDefinirSenha = nil
        entradaComSenhaVM = EntradaComSenhaViewModel(
            api: api,
            emailInicial: email,
            documentoAtivo: documentoProfissionalObrigatorio
        )
        rotaAtual = .senha(email: email)
    }

    public func encaminharDestino(
        _ destino: DestinoCodigo,
        aoConcluir: (DestinoAposEntrada) -> Void
    ) {
        switch destino {
        case let .cadastro(email):
            codigoVM = nil
            cadastroVM = CadastroViewModel(
                api: api,
                email: email,
                relogio: relogio,
                verificadorDeIdade: verificadorDeIdade,
                documentoProfissionalObrigatorio: documentoProfissionalObrigatorio,
                nomeSugerido: entradaComSenhaVM?.nomeSugerido(para: email)
            )
            rotaAtual = .cadastro(email: email)
        case let .destino(destinoFinal):
            reiniciarParaEntrada()
            aoConcluir(destinoFinal)
        case let .desafioOTP(email, desafioID, reenviarEmSegundos):
            codigoVM = CodigoViewModel(
                api: api,
                email: email,
                modo: .loginDispositivo(desafioID: desafioID),
                esperaInicialSegundos: reenviarEmSegundos
            )
            rotaAtual = .desafioDispositivo(email: email, desafioID: desafioID)
        case let .definirSenha(proximo):
            codigoVM = nil
            destinoAposDefinirSenha = proximo
            rotaAtual = .definirSenhaAposRecuperacao(manterDispositivoAtual: true)
        }
    }

    public func concluirCadastro(
        _ destino: DestinoAposEntrada,
        aoConcluir: (DestinoAposEntrada) -> Void
    ) {
        reiniciarParaEntrada()
        aoConcluir(destino)
    }
}

public struct FluxoDeEntrada: View {
    private let api: any ApiCliente
    private let relogio: any Relogio
    private let verificadorDeIdade: any VerificadorDeIdade
    private let aoConcluir: (DestinoAposEntrada) -> Void

    @State private var estado: EstadoDoFluxoDeEntrada

    public init(
        api: any ApiCliente,
        relogio: any Relogio = RelogioDoSistema(),
        verificadorDeIdade: any VerificadorDeIdade = VerificadorDeIdadeIndisponivel(),
        rotaInicial: RotaEntrada = .senha(email: ""),
        aoConcluir: @escaping (DestinoAposEntrada) -> Void
    ) {
        self.api = api
        self.relogio = relogio
        self.verificadorDeIdade = verificadorDeIdade
        self.aoConcluir = aoConcluir
        let estadoInicial: EstadoDoFluxoDeEntrada
        #if DEBUG
        if ProcessInfo.processInfo.arguments.contains("-FRILA_ABRIR_CODIGO") {
            let emailTeste = "teste@frila.app"
            estadoInicial = EstadoDoFluxoDeEntrada(
                api: api, relogio: relogio, verificadorDeIdade: verificadorDeIdade,
                rotaInicial: .codigo(email: emailTeste)
            )
            estadoInicial.codigoVM = CodigoViewModel(api: api, email: emailTeste)
        } else if ProcessInfo.processInfo.arguments.contains("-FRILA_ABRIR_CADASTRO") {
            let emailTeste = "novo@frila.app"
            estadoInicial = EstadoDoFluxoDeEntrada(
                api: api, relogio: relogio, verificadorDeIdade: verificadorDeIdade,
                rotaInicial: .cadastro(email: emailTeste)
            )
            estadoInicial.cadastroVM = CadastroViewModel(
                api: api, email: emailTeste, relogio: relogio, verificadorDeIdade: verificadorDeIdade
            )
        } else {
            estadoInicial = EstadoDoFluxoDeEntrada(
                api: api, relogio: relogio, verificadorDeIdade: verificadorDeIdade,
                rotaInicial: rotaInicial
            )
        }
        #else
        estadoInicial = EstadoDoFluxoDeEntrada(
            api: api, relogio: relogio, verificadorDeIdade: verificadorDeIdade,
            rotaInicial: rotaInicial
        )
        #endif
        _estado = State(initialValue: estadoInicial)
    }

    public var body: some View {
        Group {
            switch estado.rotaAtual {
            case .entrada:
                TelaEntrada(
                    viewModel: estado.entradaVM,
                    aoAvancarParaCodigo: { email in
                        estado.codigoVM = CodigoViewModel(api: api, email: email, esperaInicialSegundos: estado.esperaPadraoOTPSegundos)
                        estado.rotaAtual = .codigo(email: email)
                    },
                    aoEntrarComSenha: { email in
                        estado.voltarParaSenha(email: email)
                    }
                )
            case let .codigo(email):
                if let codigoVM = estado.codigoVM {
                    TelaCodigo(
                        viewModel: codigoVM,
                        aoVoltar: {
                            estado.codigoVM = nil
                            estado.rotaAtual = .entrada
                        },
                        aoConcluir: { destino in
                            if DemonstracaoContas.ehEmailDeDemonstracao(email) {
                                encaminharDestino(destino)
                            } else {
                                estado.destinoAposDefinirSenha = destino
                                estado.rotaAtual = .definirSenhaAposRecuperacao(
                                    manterDispositivoAtual: codigoVM.dispositivoLembradoNaConfirmacao
                                )
                            }
                        }
                    )
                } else {
                    EstadoCarregando()
                        .onAppear {
                            estado.codigoVM = CodigoViewModel(api: api, email: email, esperaInicialSegundos: estado.esperaPadraoOTPSegundos)
                        }
                }
            case let .senha(email):
                if let entradaComSenhaVM = estado.entradaComSenhaVM {
                    TelaEntradaComSenha(
                        viewModel: entradaComSenhaVM,
                        aoCriarConta: { emailAtual in
                            estado.entradaVM.email = emailAtual
                            estado.rotaAtual = .entrada
                        },
                        aoEsqueciSenha: { emailAtual in
                            estado.recuperacaoVM = RecuperacaoSenhaViewModel(api: api, emailInicial: emailAtual)
                            estado.rotaAtual = .recuperacao(email: emailAtual)
                        },
                        aoConcluir: encaminharDestino
                    )
                } else {
                    EstadoCarregando()
                        .onAppear {
                            estado.entradaComSenhaVM = EntradaComSenhaViewModel(api: api, emailInicial: email, documentoAtivo: estado.documentoProfissionalObrigatorio)
                        }
                }
            case let .desafioDispositivo(email, desafioID):
                if let codigoVM = estado.codigoVM {
                    TelaCodigo(
                        viewModel: codigoVM,
                        aoVoltar: {
                            estado.voltarParaSenha(email: email)
                        },
                        aoConcluir: { destino in
                            if codigoVM.precisaDefinirSenhaAposConfirmacao {
                                estado.destinoAposDefinirSenha = destino
                                estado.rotaAtual = .definirSenhaAposRecuperacao(
                                    manterDispositivoAtual: codigoVM.dispositivoLembradoNaConfirmacao
                                )
                            } else {
                                encaminharDestino(destino)
                            }
                        }
                    )
                } else {
                    EstadoCarregando()
                        .onAppear {
                            estado.codigoVM = CodigoViewModel(api: api, email: email, modo: .loginDispositivo(desafioID: desafioID))
                        }
                }
            case let .recuperacao(email):
                if let recuperacaoVM = estado.recuperacaoVM {
                    TelaRecuperacaoSenha(
                        viewModel: recuperacaoVM,
                        aoVoltar: { emailAtual in
                            estado.voltarParaSenha(email: emailAtual)
                        },
                        aoAvancarParaCodigo: { emailAtual in
                            estado.codigoVM = CodigoViewModel(
                                api: api,
                                email: emailAtual,
                                modo: .recuperacao,
                                esperaInicialSegundos: estado.esperaPadraoOTPSegundos
                            )
                            estado.rotaAtual = .codigoDeRecuperacao(email: emailAtual)
                        }
                    )
                } else {
                    EstadoCarregando()
                        .onAppear {
                            estado.recuperacaoVM = RecuperacaoSenhaViewModel(api: api, emailInicial: email)
                        }
                }
            case let .codigoDeRecuperacao(email):
                if let codigoVM = estado.codigoVM {
                    TelaCodigo(
                        viewModel: codigoVM,
                        aoVoltar: {
                            estado.codigoVM = nil
                            estado.recuperacaoVM = RecuperacaoSenhaViewModel(api: api, emailInicial: email)
                            estado.rotaAtual = .recuperacao(email: email)
                        },
                        aoConcluir: { destino in
                            // Recuperação de senha nunca encaminha para criação de cadastro novo.
                            if case .cadastro = destino {
                                estado.voltarParaSenha(email: email)
                                return
                            }
                            estado.destinoAposDefinirSenha = destino
                            estado.rotaAtual = .definirSenhaAposRecuperacao(
                                manterDispositivoAtual: codigoVM.dispositivoLembradoNaConfirmacao
                            )
                        }
                    )
                } else {
                    EstadoCarregando()
                        .onAppear {
                            estado.codigoVM = CodigoViewModel(
                                api: api,
                                email: email,
                                modo: .recuperacao,
                                esperaInicialSegundos: estado.esperaPadraoOTPSegundos
                            )
                        }
                }
            case let .definirSenhaAposRecuperacao(manterDispositivoAtual):
                NavigationStack {
                    TelaDefinirSenha(api: api, permitirPular: false, manterDispositivoAtual: manterDispositivoAtual) {
                        if let destino = estado.destinoAposDefinirSenha {
                            estado.destinoAposDefinirSenha = nil
                            encaminharDestino(destino)
                        } else {
                            estado.voltarParaSenha(email: "")
                        }
                    }
                }
            case let .cadastro(email):
                if let cadastroVM = estado.cadastroVM {
                    TelaCadastro(
                        viewModel: cadastroVM,
                        apiDaExclusao: api,
                        aoExcluirConta: {
                            estado.reiniciarParaEntrada()
                        },
                        aoConcluir: { destino in
                            estado.concluirCadastro(destino, aoConcluir: aoConcluir)
                        }
                    )
                } else {
                    EstadoCarregando()
                        .onAppear {
                            estado.cadastroVM = CadastroViewModel(
                                api: api,
                                email: email,
                                relogio: relogio,
                                verificadorDeIdade: verificadorDeIdade,
                                documentoProfissionalObrigatorio: estado.documentoProfissionalObrigatorio
                            )
                        }
                }
            }
        }
        .task {
            if let configuracao = try? await api.configuracaoDoApp() {
                estado.esperaPadraoOTPSegundos = configuracao.reenviarOTPEmSegundos
                estado.documentoProfissionalObrigatorio = configuracao.recursos.documentoProfissionalObrigatorio
                estado.cadastroVM?.documentoProfissionalObrigatorio = estado.documentoProfissionalObrigatorio
                estado.entradaComSenhaVM?.documentoAtivo = estado.documentoProfissionalObrigatorio
            }
        }
    }

    private func encaminharDestino(_ destino: DestinoCodigo) {
        estado.encaminharDestino(destino, aoConcluir: aoConcluir)
    }
}
