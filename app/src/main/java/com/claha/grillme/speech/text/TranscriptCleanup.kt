// Mirrors the default English pipeline and the style names (SpeechOptions.kt) of anomalyco/hex (MIT).
package com.claha.grillme.speech.text

internal enum class Style { Polished, Casual, Notes, Verbatim }

/** Hex's default "Polished" cleanup for English: fillers, self-corrections, lists, spoken punctuation, casing. */
object TranscriptCleanup {
    private const val LANGUAGE = "en"

    /** Returns [raw] unchanged if a rule throws or nothing would be left. */
    fun clean(raw: String): String = cleanOrRaw(raw, ::polish)

    internal fun cleanOrRaw(raw: String, rules: (String) -> String): String =
        runCatching { rules(raw) }.getOrNull()?.takeIf(String::isNotBlank) ?: raw

    private fun polish(raw: String): String {
        val written = SpokenCleanup.counts(SpokenCleanup.symbols(raw.trim(), LANGUAGE), LANGUAGE)
        return SpokenText.style(
            raw = SpokenCleanup.clean(written, LANGUAGE),
            style = Style.Polished,
            language = LANGUAGE,
            endsWithPeriod = true,
            lists = true,
            punctuation = true,
        )
    }
}
