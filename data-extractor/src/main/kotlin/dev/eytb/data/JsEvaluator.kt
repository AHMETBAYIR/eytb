package dev.eytb.data

/**
 * JavaScript çalıştırıcı soyutlaması — `:data-extractor` Android'siz (JVM'de test edilir) kalır.
 *
 * Neden var: YouTube'un `n` (nsig) parametresi, video akış adreslerinin imzalanmasında
 * kullanılan ve **player JS'inin içindeki bir fonksiyonla** dönüştürülen bir değerdir; ham
 * değerle googlevideo 403 döner (ölçüldü 2026-12-15). [YoutubeNsigSolver] yt-dlp-ejs
 * çözücü scriptlerini bu arayüz üzerinden çalıştırır. Android'de uygulama (`:app`) bunu
 * QuickJS ile, JVM testlerinde sahte bir değerlendiriciyle uygular — `:data-extractor`
 * hiçbir JS motoruna bağlı değildir.
 */
interface JsEvaluator {
    /**
     * [script]'i çalıştırır ve script'in son ifadesinin string sonucunu döndürür.
     * Motor yoksa/beklenmeyen bir hata olursa **`null`** (istisna fırlatmak çağıranın işini
     * zorlaştırır; yedek yol başarısız olunca asıl hata korunur).
     */
    fun evaluate(script: String, filename: String): String?
}
