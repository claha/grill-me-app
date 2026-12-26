package com.claha.grillme.interview

/** A model reply split into the title on its first line and the [text] that follows. Without a title line, [text] is the whole reply. */
internal data class TitledReply(val title: String?, val text: String) {
    companion object {
        /** Only the first line that is not blank can be a title line. One with nothing in it is dropped without giving a title. */
        fun read(reply: String): TitledReply {
            val lines = reply.lines().dropWhile { it.isBlank() }
            val match = lines.firstOrNull()?.let(titleLine::matchEntire) ?: return TitledReply(null, reply)
            return TitledReply(
                title = clean(match.groupValues[1]).takeIf { title -> title.any { it.isLetterOrDigit() } },
                text = lines.drop(1).dropWhile { it.isBlank() }.joinToString("\n"),
            )
        }

        private fun clean(title: String) =
            quoted.replace(withoutEmphasis(title), "$1").let(::withoutEmphasis)

        private fun withoutEmphasis(text: String) =
            text.replace("**", "").trim { it.isWhitespace() || it in "*_" }

        private val titleLine = Regex("""^\s*(?:#{1,6}\s+)?[*_]*Title\s*[*_]*\s*:(.*)$""", RegexOption.IGNORE_CASE)
        private val quoted = Regex("""^["'`“”„‘«]([^"“”„«»]*)["'`“”’»]$""")
    }
}
