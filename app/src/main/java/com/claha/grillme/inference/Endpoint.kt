package com.claha.grillme.inference

import java.net.InetAddress
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

/**
 * The API base URL, or null when [raw] is not a web address. Accepts a pasted `/chat/completions` or
 * `/models` URL, and an address without a scheme.
 */
internal fun parseEndpoint(raw: String): HttpUrl? {
    val text = raw.trim()
    if (text.isEmpty()) return null
    val url = if ("://" in text) {
        text.toHttpUrlOrNull()
    } else {
        "https://$text".toHttpUrlOrNull()?.let {
            if (isLocalHost(it.host)) "http://$text".toHttpUrlOrNull() else it
        }
    } ?: return null

    var path = url.encodedPathSegments.filter { it.isNotEmpty() }
    for (suffix in listOf(listOf("chat", "completions"), listOf("models"))) {
        if (path.takeLast(suffix.size) == suffix) path = path.dropLast(suffix.size)
    }
    return url.newBuilder()
        .encodedPath("/" + path.joinToString("/"))
        .fragment(null)
        .build()
}

internal fun HttpUrl.resource(path: String): HttpUrl =
    newBuilder().encodedPath(encodedPath.trimEnd('/') + "/" + path).build()

internal fun isOpenCode(host: String): Boolean = host == "opencode.ai" || host.endsWith(".opencode.ai")

/** Whether [host], as written by [HttpUrl], can only be on this device or its private network. */
internal fun isLocalHost(host: String): Boolean {
    if (':' in host) return isLocalAddress(InetAddress.getByName(host).address)
    val octets = host.split('.')
    if (octets.all { decimalOctet.matches(it) && it.toInt() <= 255 } && octets.size == 4) {
        return isLocalAddress(ByteArray(4) { octets[it].toInt().toByte() })
    }
    val name = host.removeSuffix(".")
    // Names like "134744072" and "0x8080808" are really IPv4 addresses.
    if ('.' !in name) return name.any { it in 'a'..'z' } && !name.startsWith("0x")
    return localSuffixes.any { name.endsWith(it) }
}

private val decimalOctet = Regex("0|[1-9][0-9]{0,2}")
private val localSuffixes = listOf(".localhost", ".local", ".lan", ".home.arpa", ".internal")

private fun isLocalAddress(bytes: ByteArray): Boolean {
    val first = bytes[0].toInt() and 0xff
    val second = bytes[1].toInt() and 0xff
    if (bytes.size == 4) {
        return when (first) {
            10, 127 -> true
            100 -> second in 64..127
            169 -> second == 254
            172 -> second in 16..31
            192 -> second == 168
            else -> false
        }
    }
    val loopback = bytes.dropLast(1).all { it.toInt() == 0 } && bytes.last().toInt() == 1
    return loopback || first and 0xfe == 0xfc || first == 0xfe && second and 0xc0 == 0x80
}

/** Where a redirect may be followed to with the API key, or null when it may not. */
internal fun safeRedirect(from: HttpUrl, location: String?): HttpUrl? {
    val target = location?.let(from::resolve) ?: return null
    val sameServer = target.scheme == from.scheme && target.port == from.port
    val upgrade = !from.isHttps && target.isHttps
    return target.takeIf { it.host == from.host && (sameServer || upgrade) }
}
