package dev.eytb.gate

/**
 * Kaynak, YouTube'un bu video için **oturum doğrulaması** istediğini bildirdi
 * (bot kontrolü / "Please sign in" / yaş kapısı).
 *
 * Teknik bir arıza değil ama bizim **içerik kapımız** da değil: eytb'de hesap/giriş
 * kapsam dışıdır, bu yüzden bu video oynatılamaz. Ayrım kart metnini belirler — genel
 * "açılamıyor" yerine YouTube'un oturum istediğini söyleyen kart ([PlaybackOutcome.SignInRequired]).
 */
class SignInRequiredException(message: String, cause: Throwable? = null) :
    RuntimeException(message, cause)
