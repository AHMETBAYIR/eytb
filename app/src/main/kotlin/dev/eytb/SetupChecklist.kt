/*
 * eytb — GPL-3.0.
 */
package dev.eytb

/** Kurulum sihirbazının tek adımı (#27) — durum **gerçek ayardan** gelir, uydurma yok. */
internal data class SetupStep(
    val title: String,
    val hint: String,
    val done: Boolean,
)

/**
 * İlk kurulum adımları (`docs/kurulum.md` §2–§4):
 * 1. Ebeveyn PIN'i (bu ekran PIN arkasında açıldığı için her zaman ✓),
 * 2. en az bir izinli kanal,
 * 3. günlük süre yazılı,
 * 4. program penceresi ayarlı (tek pencere ya da hafta içi/hafta sonu çoklu pencere).
 *
 * Saf fonksiyon: Compose'suz, JVM'de testli.
 */
internal fun setupSteps(
    channelCount: Int,
    budgetMinutes: Long?,
    windowConfigured: Boolean,
): List<SetupStep> =
    listOf(
        SetupStep(
            title = "Ebeveyn PIN'i",
            hint = "belirlendi; bu ekran PIN arkasında açılıyor.",
            done = true,
        ),
        SetupStep(
            title = "Kanal ekle",
            hint =
                if (channelCount > 0) {
                    "$channelCount kanal izinli."
                } else {
                    "aşağıdaki \"Kanal ekle\" kartından en az bir kanal ekle."
                },
            done = channelCount > 0,
        ),
        SetupStep(
            title = "Günlük süre",
            hint =
                if (budgetMinutes != null) {
                    "$budgetMinutes dk/gün."
                } else {
                    "\"Günlük süre\" kartından dakika yazıp kaydet."
                },
            done = budgetMinutes != null,
        ),
        SetupStep(
            title = "İzleme saati",
            hint =
                if (windowConfigured) {
                    "program penceresi ayarlı."
                } else {
                    "\"İzleme saati\" kartından başlangıç/bitiş yazıp kaydet."
                },
            done = windowConfigured,
        ),
    )

internal fun setupDoneCount(steps: List<SetupStep>): Int = steps.count { it.done }

internal fun setupComplete(steps: List<SetupStep>): Boolean = steps.all { it.done }

internal fun setupProgressLabel(steps: List<SetupStep>): String =
    "Kurulum ${setupDoneCount(steps)}/${steps.size}"
