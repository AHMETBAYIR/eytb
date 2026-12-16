/*
 * eytb — GPL-3.0.
 *
 * Güncelleme APK'ları için FileProvider. `androidx.core.content.FileProvider` sınıfı
 * doğrudan **iki ayrı authority** ile manifest'e iki kez yazılamıyor: Android, aynı
 * sınıf adını taşıyan iki provider'ı aynı ContentProviderRecord altında birleştiriyor
 * ve ikinci authority'ye açılan URI'de "The authority dev.eytb.files.updates does not
 * match the one of the contentProvider: dev.eytb.files.crash" SecurityException'ı
 * atıyor (2026-12-16 cihaz kanıtı: sistem kurulum ekranı "Failed to create a staging
 * session" ile düşüyordu). Ayrı alt sınıf, ayrı provider kaydı demek.
 */
package dev.eytb

import androidx.core.content.FileProvider

/** Güncelleme APK'ları provider'ı (authority: `${applicationId}.files.updates`). */
class UpdateFileProvider : FileProvider()
