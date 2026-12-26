package com.claha.grillme.inference

import com.claha.grillme.EventLog
import com.claha.grillme.inference.InferenceException.Kind
import java.io.IOException
import java.io.InterruptedIOException
import java.net.UnknownHostException
import java.net.UnknownServiceException
import java.util.concurrent.TimeUnit
import javax.net.ssl.SSLException
import kotlin.coroutines.resumeWithException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import okhttp3.Call
import okhttp3.Callback
import okhttp3.HttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject
import org.json.JSONTokener

/** Any server that speaks OpenAI's chat completions protocol. */
class OpenAiCompatibleEngine(
    private val endpoint: String,
    apiKey: String,
    model: String,
    openCodeSessionId: String,
    client: OkHttpClient = defaultClient,
    private val log: EventLog = EventLog(),
) : InferenceEngine {
    private val apiKey = apiKey.trim()
    private val model = model.trim()
    private val openCodeSessionId = openCodeSessionId.trim()

    // Redirects are followed by hand, because OkHttp would accept other hosts and plain http.
    private val client = client.newBuilder().followRedirects(false).followSslRedirects(false).build()

    override val info: EngineInfo = run {
        val local = parseEndpoint(endpoint)?.let { isLocalHost(it.host) } ?: false
        EngineInfo(
            name = "OpenAI-compatible",
            local = local,
            requiresApiKey = !local,
            listsModels = true,
            supportsTools = true,
        )
    }

    override suspend fun reply(request: InferenceRequest): String {
        if (model.isEmpty()) throw InferenceException(Kind.NotConfigured, "Choose a model in Settings.")
        if (request.tools.isEmpty()) return readText(ask(messages(request.system, request.turns)))
        return try {
            replyWithTools(request)
        } catch (e: HttpFailure) {
            // Some models and servers reject tools, and some reject the results of tools.
            if (e.code !in toolsRejected) throw e
            log.add("Request with tools refused (HTTP ${e.code}), repeating it without them")
            readText(ask(messages("${request.system}\n\n$TOOLS_UNAVAILABLE", request.turns)))
        }
    }

    private suspend fun replyWithTools(request: InferenceRequest): String {
        val messages = messages(request.system, request.turns)
        var callsLeft = MAX_TOOL_CALLS
        while (callsLeft > 0) {
            val message = ask(messages, request.tools)
            val calls = message.optJSONArray("tool_calls")?.objects().orEmpty()
            if (calls.isEmpty()) return readText(message)
            // Sent back as it came: some models insist on getting their own extra fields back.
            messages.put(message.put("role", "assistant"))
            request.onToolRunning(true)
            try {
                calls.forEachIndexed { index, call ->
                    // Some servers leave the id out, but the result has to refer to one.
                    val id = call.string("id") ?: "call_${messages.length()}_$index".also { call.put("id", it) }
                    var result = if (callsLeft > 0) run(call, request.tools) else "This was not done."
                    if (--callsLeft <= 0) result += "\n\n$NO_CALLS_LEFT"
                    messages.put(message("tool", result).put("tool_call_id", id))
                }
            } finally {
                request.onToolRunning(false)
            }
        }
        return readText(ask(messages))
    }

    private suspend fun run(call: JSONObject, tools: List<Tool>): String {
        val function = call.optJSONObject("function")
        val tool = tools.find { it.name == function?.string("name") } ?: return "There is no such tool."
        val json = function?.opt("arguments").let { it as? JSONObject ?: parseJson(it.toString()) as? JSONObject }
        val arguments = tool.parameters.keys.mapNotNull { name ->
            json?.opt(name)?.takeIf { it != JSONObject.NULL }?.let { name to it.toString() }
        }.toMap()
        return try {
            tool.run(arguments)
        } catch (_: Exception) {
            // A tool that gives up, even with a timeout, must not fail the reply. Leaving the interview must.
            currentCoroutineContext().ensureActive()
            "This did not work. Continue without it."
        }
    }

    /** Sends the conversation and returns the model's message. */
    private suspend fun ask(messages: JSONArray, tools: List<Tool> = emptyList()): JSONObject =
        withContext(Dispatchers.IO) {
            val body = JSONObject().put("model", model).put("messages", messages).put("stream", false)
            if (tools.isNotEmpty()) body.put("tools", JSONArray(tools.map(::describe)))
            readMessage(send("chat/completions", body.toString()))
        }

    private fun describe(tool: Tool): JSONObject {
        val properties = JSONObject()
        for ((name, description) in tool.parameters) {
            properties.put(name, JSONObject().put("type", "string").put("description", description))
        }
        val parameters = JSONObject().put("type", "object").put("properties", properties)
            .put("required", JSONArray(tool.parameters.keys.toList()))
        val function = JSONObject().put("name", tool.name).put("description", tool.description)
            .put("parameters", parameters)
        return JSONObject().put("type", "function").put("function", function)
    }

    private fun messages(system: String, turns: List<Turn>): JSONArray {
        val messages = JSONArray().put(message("system", system))
        for (turn in turns) {
            messages.put(message(if (turn.speaker == Speaker.User) "user" else "assistant", turn.text))
        }
        return messages
    }

    override suspend fun listModels(): List<String> = withContext(Dispatchers.IO) {
        val json = send("models", null)
        val data = json as? JSONArray ?: (json as? JSONObject)?.optJSONArray("data") ?: throw notCompatible()
        data.objects().mapNotNull { it.string("id") ?: it.string("name") }.distinct().sorted()
    }

    private fun message(role: String, content: String) = JSONObject().put("role", role).put("content", content)

    /** Returns the parsed JSON of a successful response. */
    private suspend fun send(path: String, body: String?): Any {
        var url = checkedEndpoint().resource(path)
        var redirects = 0
        while (true) {
            val reply = try {
                client.newCall(httpRequest(url, body)).await()
            } catch (e: IOException) {
                throw networkFailure(e, url.host)
            }
            when (reply.code) {
                in 200..299 -> {
                    val json = parseJson(reply.body) ?: throw notCompatible()
                    // Some gateways report a provider's error with status 200.
                    val error = (json as? JSONObject)?.takeIf { !it.has("choices") && !it.isNull("error") }
                    if (error != null) {
                        val code = error.optJSONObject("error")?.optInt("code") ?: 0
                        throw httpFailure(code.takeIf { it in 400..599 }, reply.body)
                    }
                    return json
                }
                301, 302, 307, 308 -> url = safeRedirect(url, reply.location)?.takeIf { ++redirects <= MAX_REDIRECTS }
                    ?: throw InferenceException(
                        Kind.Rejected,
                        "The server sends requests on to another address. Check the endpoint in Settings.",
                    )
                else -> throw httpFailure(reply.code, reply.body)
            }
        }
    }

    private fun checkedEndpoint(): HttpUrl {
        fun fail(message: String): Nothing = throw InferenceException(Kind.NotConfigured, message)
        if (endpoint.isBlank()) fail("Add an endpoint in Settings.")
        val url = parseEndpoint(endpoint) ?: fail("The endpoint is not a valid web address. Check it in Settings.")
        if (!url.isHttps && !isLocalHost(url.host)) {
            fail("Plain http is only allowed for servers on your own network. Use https for ${url.host}.")
        }
        // OkHttp would refuse such a header with an exception that quotes it.
        if (apiKey.any { it !in '!'..'~' }) {
            fail("The API key contains characters that cannot be used. Enter it again in Settings.")
        }
        return url
    }

    private fun httpRequest(url: HttpUrl, body: String?): Request {
        val request = Request.Builder().url(url)
        if (apiKey.isNotEmpty()) request.header("Authorization", "Bearer $apiKey")
        if (isOpenCode(url.host) && openCodeSessionId.isNotEmpty()) {
            request.header("x-opencode-session", openCodeSessionId)
        }
        if (body != null) request.post(body.toRequestBody(jsonType))
        return request.build()
    }

    private fun readMessage(json: Any): JSONObject {
        val choice = (json as? JSONObject)?.optJSONArray("choices")?.optJSONObject(0) ?: throw notCompatible()
        val message = choice.optJSONObject("message") ?: throw notCompatible()
        when (choice.string("finish_reason")) {
            // Half a round or half a summary is worse than asking again: it would be saved as if complete.
            "length" -> throw InferenceException(
                Kind.BadReply,
                "The reply was cut off because it got too long. Try again, or choose another model in Settings.",
            )
            "content_filter" -> throw InferenceException(
                Kind.Rejected,
                "The provider's content filter stopped the reply. Try again, or choose another model in Settings.",
            )
        }
        return message
    }

    private fun readText(message: JSONObject): String {
        val text = when (val content = message.opt("content")) {
            is String -> content
            is JSONArray -> (0 until content.length()).joinToString("") { index ->
                when (val part = content.opt(index)) {
                    is String -> part
                    is JSONObject -> part.takeIf { it.string("type") !in reasoningParts }?.string("text").orEmpty()
                    else -> ""
                }
            }
            else -> ""
        }
        return withoutReasoning(text).ifEmpty {
            val refusal = message.string("refusal")
                ?: throw InferenceException(Kind.BadReply, "The model sent an empty reply. Try again.")
            throw InferenceException(Kind.Rejected, withDetail("The model refused to answer.", refusal))
        }
    }

    private fun notCompatible() = InferenceException(
        Kind.BadReply,
        "The server's reply was not understood. Check that the endpoint is OpenAI-compatible.",
    )

    private fun httpFailure(code: Int?, body: String): InferenceException {
        val (kind, text) = when (code) {
            401 -> Kind.Unauthorized to
                if (apiKey.isEmpty()) "The server needs an API key. Add one in Settings."
                else "The server did not accept the API key. Check it in Settings."
            403 -> Kind.Unauthorized to "The server refused access. Check the API key and model in Settings."
            402 -> Kind.Rejected to "The provider wants payment before it answers (HTTP 402)."
            404 -> Kind.Rejected to "The server did not find this. Check the endpoint and model in Settings."
            408, 504 -> Kind.Timeout to "The server took too long to answer. Try again."
            413 -> Kind.Rejected to "The conversation is too long for this server (HTTP 413)."
            429 -> Kind.RateLimited to "The server is limiting requests. Wait a little, then try again."
            in 500..599 -> Kind.Unavailable to "The server has a problem (HTTP $code). Try again later."
            null -> Kind.Rejected to "The server reported an error."
            else -> Kind.Rejected to "The server refused the request (HTTP $code)."
        }
        return HttpFailure(code, kind, withDetail(text, errorText(body)))
    }

    /** Adds the server's own words, without the key: some servers repeat it, whole or masked. */
    private fun withDetail(text: String, detail: String?): String {
        var clean = detail?.replace(whitespace, " ")?.trim().orEmpty()
        if (apiKey.isNotEmpty()) clean = clean.replace(apiKey, "…")
        clean = clean.replace(maskedSecret, "…")
        if (clean.isEmpty()) return text
        return "$text Server message: " + if (clean.length <= MAX_DETAIL) clean else clean.take(MAX_DETAIL - 1).trimEnd() + "…"
    }

    companion object {
        private const val MAX_REDIRECTS = 5
        private const val MAX_DETAIL = 200
        private const val MAX_TOOL_CALLS = 6
        private const val NO_CALLS_LEFT = "No tool calls are left. Reply now with what you have."
        private const val TOOLS_UNAVAILABLE = "Your tools are not available right now. Reply without them."
        private val toolsRejected = setOf(400, 404, 422)

        private val defaultClient by lazy {
            OkHttpClient.Builder()
                .connectTimeout(20, TimeUnit.SECONDS)
                .readTimeout(120, TimeUnit.SECONDS)
                .writeTimeout(30, TimeUnit.SECONDS)
                .build()
        }
        private val jsonType = "application/json; charset=utf-8".toMediaType()
        private val reasoningParts = setOf("thinking", "reasoning")
        private val whitespace = Regex("""\s+""")
        private val maskedSecret = Regex("""\S*\*{3,}\S*""")
    }
}

private const val MAX_BODY_BYTES = 8L * 1024 * 1024

/** [code] is null when the server reported an error without one. */
private class HttpFailure(val code: Int?, kind: Kind, message: String) : InferenceException(kind, message)

private class HttpReply(val code: Int, val location: String?, val body: String)

/** Reads the body too, so that cancelling also stops a slow download. */
private suspend fun Call.await(): HttpReply = suspendCancellableCoroutine { continuation ->
    continuation.invokeOnCancellation { cancel() }
    enqueue(object : Callback {
        override fun onFailure(call: Call, e: IOException) = continuation.resumeWithException(e)

        override fun onResponse(call: Call, response: Response) = continuation.resumeWith(
            runCatching {
                response.use {
                    val source = it.body!!.source()
                    if (source.request(MAX_BODY_BYTES + 1)) {
                        throw InferenceException(Kind.BadReply, "The server's reply was too large.")
                    }
                    HttpReply(it.code, it.header("Location"), it.body!!.string())
                }
            },
        )
    })
}

private fun networkFailure(e: IOException, host: String): InferenceException = when (e) {
    is InterruptedIOException ->
        InferenceException(Kind.Timeout, "The server took too long to answer. Try again.", e)
    is UnknownHostException ->
        InferenceException(Kind.Network, "Could not find $host. Check your connection and the endpoint.", e)
    is SSLException ->
        InferenceException(Kind.Network, "Could not make a secure connection to $host.", e)
    // Android's own cleartext policy.
    is UnknownServiceException ->
        InferenceException(Kind.NotConfigured, "This device does not allow plain http to $host. Use https.", e)
    else -> InferenceException(Kind.Network, "Could not reach $host. Check your connection and try again.", e)
}

private fun parseJson(text: String): Any? = try {
    JSONTokener(text).nextValue().takeIf { it is JSONObject || it is JSONArray }
} catch (_: JSONException) {
    null
}

private fun errorText(body: String): String? {
    val json = when (val parsed = parseJson(body)) {
        is JSONObject -> parsed
        is JSONArray -> parsed.optJSONObject(0)
        else -> return body.takeUnless { it.trimStart().startsWith("<") }
    } ?: return null
    return json.optJSONObject("error")?.string("message")
        ?: json.string("error") ?: json.string("message") ?: json.string("detail")
}

/** Unlike optString, which turns null into the text "null". */
private fun JSONObject.string(name: String): String? = (opt(name) as? String)?.takeIf { it.isNotBlank() }

private fun JSONArray.objects(): List<JSONObject> = (0 until length()).mapNotNull(::optJSONObject)

private val reasoning = Regex("""<think(?:ing)?>.*?</think(?:ing)?>""", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))
private val reasoningStart = Regex("""^\s*<think(?:ing)?>""", RegexOption.IGNORE_CASE)
private val reasoningEnd = Regex("""</think(?:ing)?>""", RegexOption.IGNORE_CASE)

/** Some chat templates leave out the opening tag, and some replies end before the closing one. */
internal fun withoutReasoning(text: String): String {
    val rest = text.replace(reasoning, "").split(reasoningEnd).last()
    return if (reasoningStart.containsMatchIn(rest)) "" else rest.trim()
}
