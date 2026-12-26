package com.claha.grillme.web

import com.claha.grillme.EventLog
import com.claha.grillme.inference.Tool
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

private const val MAX_RESULTS = 5
private const val MAX_PAGE_CHARACTERS = 10_000

/**
 * Web search and page reading for one round. Make new ones for the next round, because the pages that
 * may be opened are remembered here.
 *
 * A page can try to make the model open an address that has the conversation in it. So only addresses
 * from a search result or from [said], the user's own words, can be opened, and exactly as they were.
 */
fun webTools(exa: ExaClient, said: List<String>, log: EventLog): List<Tool> {
    val known = said.flatMap(::spokenAddresses).toMutableSet()

    val search = Tool(
        name = "web_search",
        description = "Searches the web. Returns up to $MAX_RESULTS pages with their address and the relevant parts of their text.",
        parameters = mapOf("query" to "What to look for, in plain words."),
    ) { arguments ->
        val query = arguments["query"].orEmpty().trim()
        if (query.isEmpty()) return@Tool "The query is missing."
        attempt("Web search", log) {
            exa.search(query, MAX_RESULTS).also { known += resultAddresses(it) }
        }
    }

    val fetch = Tool(
        name = "web_fetch",
        description = "Reads one web page as text. Only for addresses from web_search or from the user.",
        parameters = mapOf("url" to "The https address, exactly as it was given."),
    ) { arguments ->
        val address = httpsAddress(arguments["url"].orEmpty())
        if (address == null || address !in known) {
            log.add("Page read refused")
            return@Tool "This address cannot be opened. Only https addresses from this round's search results " +
                "or from the user can be read."
        }
        attempt("Page read", log) {
            exa.read(address.toString(), MAX_PAGE_CHARACTERS).take(MAX_PAGE_CHARACTERS)
        }
    }
    return listOf(search, fetch)
}

private suspend fun attempt(what: String, log: EventLog, action: suspend () -> String): String = try {
    action().also { log.add("$what finished") }
} catch (e: WebException) {
    log.add("$what failed: ${e.message}")
    "$what failed: ${e.message}. Continue without it."
}

private fun httpsAddress(text: String): HttpUrl? =
    text.trim().toHttpUrlOrNull()?.takeIf { it.isHttps }?.newBuilder()?.fragment(null)?.build()

// Exa starts each result with these two lines.
private val resultHeader = Regex("""^Title: .*\nURL: (\S+)$""", RegexOption.MULTILINE)

private fun resultAddresses(results: String): List<HttpUrl> =
    resultHeader.findAll(results).mapNotNull { httpsAddress(it.groupValues[1]) }.toList()

private val whitespace = Regex("""\s+""")
private val bareAddress = Regex("""(?:[\p{L}\p{N}-]+\.)+\p{L}{2,}(?:/\S*)?""")

/** Nobody says "https", so "example.com" counts as an address too. */
private fun spokenAddresses(text: String): List<HttpUrl> = text.split(whitespace)
    .map { it.trim { char -> char in "()[]<>\"'“”‘’.,;:!?…" } }
    .mapNotNull { httpsAddress(if (bareAddress.matches(it)) "https://$it" else it) }
