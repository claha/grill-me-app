package com.claha.grillme.web

import java.io.IOException
import java.io.InterruptedIOException
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resumeWithException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import okhttp3.Call
import okhttp3.Callback
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject

/** [message] is a short reason that never holds the query, the address, the result or the API key. */
class WebException(override val message: String) : Exception(message)

/**
 * Exa's hosted search service, which speaks MCP: JSON-RPC over HTTP. Works without an API key, but with
 * a lower limit. Its functions return text for a model and throw [WebException]. Cancellable.
 */
class ExaClient(
    apiKey: String,
    private val url: String = URL,
    client: OkHttpClient = defaultClient,
) {
    private val apiKey = apiKey.trim()

    // A redirect could take the API key to another server.
    private val client = client.newBuilder().followRedirects(false).followSslRedirects(false).build()

    suspend fun search(query: String, results: Int): String = call(
        "web_search_exa",
        JSONObject().put("query", query).put("objective", OBJECTIVE).put("numResults", results),
    )

    /** The page is read by Exa, not by this phone. */
    suspend fun read(address: String, maxCharacters: Int): String = call(
        "web_fetch_exa",
        JSONObject().put("urls", JSONArray().put(address)).put("maxCharacters", maxCharacters),
    )

    private suspend fun call(tool: String, arguments: JSONObject): String = withContext(Dispatchers.IO) {
        val body = JSONObject().put("jsonrpc", "2.0").put("id", 1).put("method", "tools/call")
            .put("params", JSONObject().put("name", tool).put("arguments", arguments))
        val request = Request.Builder().url(url)
            .header("Accept", "application/json, text/event-stream")
            .post(body.toString().toRequestBody(jsonType))
        if (apiKey.isNotEmpty()) {
            // OkHttp would refuse such a header with an exception that quotes it.
            if (apiKey.any { it !in '!'..'~' }) throw WebException("the Exa API key has characters that cannot be used")
            request.header("x-api-key", apiKey)
        }
        val reply = try {
            client.newCall(request.build()).await()
        } catch (_: InterruptedIOException) {
            throw WebException("it took too long")
        } catch (_: IOException) {
            throw WebException("the search service could not be reached")
        }
        readText(reply)
    }

    private fun readText(reply: String): String {
        // An event stream has its JSON on "data:" lines.
        val data = reply.lines().filter { it.startsWith("data:") }.map { it.removePrefix("data:") }
        val answer = data.ifEmpty { listOf(reply) }.mapNotNull(::parseObject)
            .firstOrNull { it.has("result") || it.has("error") }
            ?: throw WebException("the search service's reply was not understood")
        val result = answer.optJSONObject("result")
        if (result == null || result.optBoolean("isError")) throw WebException("the search service reported an error")
        val content = result.optJSONArray("content") ?: JSONArray()
        return (0 until content.length()).mapNotNull(content::optJSONObject)
            .filter { it.optString("type") == "text" }
            .joinToString("\n\n") { it.optString("text") }
            .ifBlank { throw WebException("nothing was found") }
    }

    private fun parseObject(text: String): JSONObject? = try {
        JSONObject(text)
    } catch (_: JSONException) {
        null
    }

    companion object {
        const val URL = "https://mcp.exa.ai/mcp"
        private const val OBJECTIVE = "Find clear, current facts that answer the query, from sources that can be trusted."

        private val defaultClient by lazy {
            OkHttpClient.Builder()
                .callTimeout(20, TimeUnit.SECONDS)
                .readTimeout(20, TimeUnit.SECONDS)
                .build()
        }
        private val jsonType = "application/json; charset=utf-8".toMediaType()
    }
}

private const val MAX_BODY_BYTES = 2L * 1024 * 1024

/** The body of a successful response. */
private suspend fun Call.await(): String = suspendCancellableCoroutine { continuation ->
    continuation.invokeOnCancellation { cancel() }
    enqueue(object : Callback {
        override fun onFailure(call: Call, e: IOException) = continuation.resumeWithException(e)

        override fun onResponse(call: Call, response: Response) = continuation.resumeWith(
            runCatching {
                response.use {
                    if (it.code == 429) throw WebException("the search service's limit is reached")
                    if (!it.isSuccessful) throw WebException("the search service answered HTTP ${it.code}")
                    if (it.body!!.source().request(MAX_BODY_BYTES + 1)) throw WebException("the result was too large")
                    it.body!!.string()
                }
            },
        )
    })
}
