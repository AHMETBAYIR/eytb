/*
 * eytb — GPL-3.0. `:crash` bir test yuvası: extractor'ın istisna sınıfını **taklit** eder.
 * Gerçek `:data-extractor`'a bağımlılık verilemez (ve verilmemeli — ModuleIsolationTest);
 * `CrashRedactor` zaten sınıf adının paket önekiyle karar veriyor.
 */

package org.schabi.newpipe.extractor.exceptions

class ExtractionException(
    message: String,
) : RuntimeException(message)
