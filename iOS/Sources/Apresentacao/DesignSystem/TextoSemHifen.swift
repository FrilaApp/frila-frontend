import SwiftUI

extension View {
    /// Para texto com endereço de e-mail: quando ele não cabe na linha, quebra sem hífen. O hífen do sistema viraria parte
    /// do endereço ("suporte@frila-br.com"). O texto copiado e o lido em voz alta não mudam.
    func semHifenNoEndereco() -> some View {
        typesettingLanguage(Locale.Language(languageCode: .unavailable))
    }
}
