// Adapted from anomalyco/hex (MIT): android/app/src/main/java/ly/anoma/hex/speech/LetterCase.kt
// Korean HangulComposer branch dropped; this app is English-only.
package com.claha.grillme.speech.text

import java.util.Locale

/** Letter case for a language: Turkish's own for "tr", else the root locale's. */
internal object LetterCase {
    private val turkishLocale: Locale = Locale.forLanguageTag("tr")

    fun turkish(language: String?) =
        language?.substringBefore('-')?.substringBefore('_')?.lowercase(Locale.ROOT) == "tr"

    fun locale(language: String?): Locale = if (turkish(language)) turkishLocale else Locale.ROOT

    fun upper(c: Char, language: String?): Char =
        if (c == 'i' && turkish(language)) 'İ' else c.uppercaseChar()

    fun lower(c: Char, language: String?): Char =
        if (c == 'I' && turkish(language)) 'ı' else c.lowercaseChar()
}
