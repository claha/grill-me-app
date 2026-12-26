package com.claha.grillme.inference

import com.claha.grillme.EventLog
import com.claha.grillme.inference.InferenceException.Kind
import java.io.IOException
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.SocketPolicy
import org.json.JSONArray
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

private const val KEY = "sk-test-1234567890"

@RunWith(RobolectricTestRunner::class)
class OpenAiCompatibleEngineTest {
    private val server = MockWebServer()
    private val request = InferenceRequest(
        "Be curious", listOf(Turn(Speaker.User, "Hi"), Turn(Speaker.Assistant, "Q1"), Turn(Speaker.User, "Åäö \"x\"")),
    )

    @Before fun startServer() = server.start()

    @After fun stopServer() = server.shutdown()

    private fun engine(
        endpoint: String = server.url("/v1").toString(),
        key: String = KEY,
        model: String = "model-a",
        client: OkHttpClient = OkHttpClient(),
    ) = OpenAiCompatibleEngine(endpoint, key, model, "ses_1", client)

    /** Answers without a network, so any host can be tested. */
    private fun offline(seen: MutableList<Request>, code: Int = 200, location: String? = null, body: String = chat("Hello")) =
        OkHttpClient.Builder().addInterceptor(Interceptor { chain ->
            seen += chain.request()
            Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1).code(code).message("")
                .apply { if (location != null) header("Location", location) }
                .body(body.toResponseBody("application/json".toMediaType())).build()
        }).build()

    private fun chat(content: Any?, finish: String? = "stop") = JSONObject().put(
        "choices",
        JSONArray().put(
            JSONObject()
                .put("message", JSONObject().put("role", "assistant").put("content", content ?: JSONObject.NULL))
                .put("finish_reason", finish ?: JSONObject.NULL),
        ),
    ).toString()

    private fun enqueue(body: String, code: Int = 200) = server.enqueue(MockResponse().setResponseCode(code).setBody(body))

    private fun replyTo(body: String): String {
        enqueue(body)
        return runBlocking { engine().reply(request) }
    }

    private fun failure(engine: OpenAiCompatibleEngine = engine()): InferenceException =
        assertThrows(InferenceException::class.java) { runBlocking { engine.reply(request) } }

    @Test
    fun sendsTheConversation() {
        assertEquals("Hello", replyTo(chat("  Hello\n")))
        val sent = server.takeRequest()
        assertEquals("POST /v1/chat/completions HTTP/1.1", sent.requestLine)
        assertEquals("Bearer $KEY", sent.getHeader("Authorization"))
        assertNull(sent.getHeader("x-opencode-session"))
        val body = JSONObject(sent.body.readUtf8())
        assertEquals("model-a", body.getString("model"))
        val messages = body.getJSONArray("messages")
        val turns = (0 until messages.length()).map { messages.getJSONObject(it) }.map { it.getString("role") to it.getString("content") }
        assertEquals(
            listOf("system" to "Be curious", "user" to "Hi", "assistant" to "Q1", "user" to "Åäö \"x\""), turns,
        )
    }

    @Test
    fun sendsNoAuthorizationWithoutAKey() {
        enqueue(chat("Hello"))
        runBlocking { engine(key = " ").reply(request) }
        assertNull(server.takeRequest().getHeader("Authorization"))
    }

    @Test
    fun sendsTheSessionHeaderOnlyToOpenCode() {
        fun header(endpoint: String): String? {
            val seen = mutableListOf<Request>()
            runBlocking { engine(endpoint, client = offline(seen)).reply(request) }
            return seen.single().header("x-opencode-session")
        }
        assertEquals("ses_1", header("https://opencode.ai/inference/go/openai/v1"))
        assertEquals("ses_1", header("https://api.opencode.ai/v1"))
        assertNull(header("https://opencode.ai.example.com/v1"))
        assertNull(header("https://example.com/opencode.ai/v1"))
    }

    @Test
    fun readsContentParts() {
        val parts = JSONArray()
            .put(JSONObject().put("type", "thinking").put("text", "hmm"))
            .put(JSONObject().put("type", "text").put("text", "Hel"))
            .put(JSONObject().put("type", "image").put("url", "x"))
            .put("lo")
        assertEquals("Hello", replyTo(chat(parts)))
        assertEquals("Hello", replyTo(chat("Hello", finish = null)))
    }

    @Test
    fun removesReasoning() {
        assertEquals("Q1 — A: B?", replyTo(chat("<think>\nQ1 — draft\n</think>\n\nQ1 — A: B?")))
        assertEquals("a  b", withoutReasoning("a <think>x</think> b"))
        assertEquals("Hello", withoutReasoning("hidden template start</think>Hello"))
        assertEquals("Hello", withoutReasoning("<THINKING>x</THINKING><think>y</think>Hello"))
        assertEquals("", withoutReasoning("<think>never finished"))
        assertEquals("Use <b> here", withoutReasoning("Use <b> here"))
    }

    @Test
    fun emptyAndCutOffRepliesAreFailures() {
        for (body in listOf(chat(""), chat(null), chat("<think>only</think>"), chat(JSONArray()))) {
            enqueue(body)
            assertEquals(body, Kind.BadReply, failure().kind)
        }
        enqueue(chat("Q1 — Half a ques", finish = "length"))
        assertTrue("cut off" in failure().message)
        enqueue(chat("Q1", finish = "content_filter"))
        assertEquals(Kind.Rejected, failure().kind)
        enqueue("""{"choices":[{"message":{"content":null,"refusal":"I cannot."}}]}""")
        assertTrue("I cannot." in failure().message)
    }

    @Test
    fun repliesThatAreNotFromSuchAServer() {
        for (body in listOf("", "<html>Login</html>", "hello", "{}", "[]", """{"choices":[]}""", """{"choices":[{}]}""")) {
            enqueue(body)
            assertEquals(body, Kind.BadReply, failure().kind)
        }
    }

    @Test
    fun mapsHttpErrors() {
        val kinds = mapOf(
            400 to Kind.Rejected, 401 to Kind.Unauthorized, 402 to Kind.Rejected, 403 to Kind.Unauthorized,
            404 to Kind.Rejected, 422 to Kind.Rejected, 429 to Kind.RateLimited, 500 to Kind.Unavailable,
            502 to Kind.Unavailable, 503 to Kind.Unavailable, 504 to Kind.Timeout,
        )
        for ((code, kind) in kinds) {
            enqueue("""{"error":{"message":"Details $code"}}""", code)
            val error = failure()
            assertEquals("$code", kind, error.kind)
            assertTrue(error.message, error.message.endsWith("Server message: Details $code"))
        }
    }

    @Test
    fun findsTheServersErrorText() {
        val bodies = listOf(
            """{"error":"Oh no"}""", """{"message":"Oh no"}""", """{"detail":"Oh no"}""",
            """[{"error":{"message":"Oh no"}}]""", "Oh\n   no", """{"error":{"message":"Oh no","code":null}}""",
        )
        for (body in bodies) {
            enqueue(body, 400)
            assertTrue(body, failure().message.endsWith("Server message: Oh no"))
        }
        for (body in listOf("", "<html>Bad gateway</html>", "{}", """{"error":null}""")) {
            enqueue(body, 502)
            assertFalse(body, "Server message" in failure().message)
        }
        enqueue("x".repeat(5000), 400)
        assertTrue(failure().message.length < 300)
    }

    @Test
    fun errorsWithStatus200AreFailures() {
        enqueue("""{"error":{"message":"Slow down","code":429}}""")
        assertEquals(Kind.RateLimited, failure().kind)
        enqueue("""{"error":{"message":"Bad model","code":"no_model"}}""")
        assertEquals(Kind.Rejected, failure().kind)
    }

    @Test
    fun neverShowsTheKey() {
        val padding = "x".repeat(190)
        for (text in listOf("Incorrect API key: $KEY.", "Incorrect API key: sk-te****7890.", "$padding $KEY")) {
            enqueue(JSONObject().put("error", JSONObject().put("message", text)).toString(), 401)
            val error = failure()
            assertFalse(error.message, "sk-te" in error.message || "7890" in error.message)
        }
        val error = failure(engine(key = "bad\nkey-å"))
        assertEquals(Kind.NotConfigured, error.kind)
        assertFalse("bad" in error.message)
        assertEquals(3, server.requestCount)
    }

    @Test
    fun explainsWhatIsMissing() {
        val seen = mutableListOf<Request>()
        val client = offline(seen)
        for (engine in listOf(
            engine(endpoint = " ", client = client), engine(endpoint = "nonsense here", client = client),
            engine(model = " ", client = client), engine(endpoint = "http://example.com/v1", client = client),
            engine(endpoint = "http://8.8.8.8/v1", client = client),
        )) {
            assertEquals(Kind.NotConfigured, failure(engine).kind)
        }
        assertTrue("https" in failure(engine(endpoint = "http://example.com/v1", client = client)).message)
        assertTrue(seen.isEmpty())
        runBlocking { engine(endpoint = "http://nas.local:11434/v1", client = client).reply(request) }
        assertEquals("http://nas.local:11434/v1/chat/completions", seen.single().url.toString())
    }

    @Test
    fun followsARedirectOnTheSameServer() {
        server.enqueue(MockResponse().setResponseCode(308).setHeader("Location", "/v2/chat/completions"))
        assertEquals("Hello", replyTo(chat("Hello")))
        val first = server.takeRequest()
        val second = server.takeRequest()
        assertEquals("POST /v2/chat/completions HTTP/1.1", second.requestLine)
        assertEquals("Bearer $KEY", second.getHeader("Authorization"))
        assertEquals(first.body.readUtf8(), second.body.readUtf8())
    }

    @Test
    fun refusesUnsafeAndEndlessRedirects() {
        MockWebServer().use { other ->
            server.enqueue(MockResponse().setResponseCode(307).setHeader("Location", other.url("/v1")))
            assertEquals(Kind.Rejected, failure().kind)
            assertEquals(0, other.requestCount)
        }
        val seen = mutableListOf<Request>()
        val downgrade = offline(seen, code = 301, location = "http://example.com/v1/chat/completions")
        assertEquals(Kind.Rejected, failure(engine("https://example.com/v1", client = downgrade)).kind)
        assertEquals(1, seen.size)
        val loop = offline(seen, code = 302, location = "/v1/chat/completions")
        assertEquals(Kind.Rejected, failure(engine("https://example.com/v1", client = loop)).kind)
        assertEquals(7, seen.size)
    }

    @Test
    fun mapsTimeoutsAndNetworkErrors() {
        server.enqueue(MockResponse().setSocketPolicy(SocketPolicy.NO_RESPONSE))
        val impatient = OkHttpClient.Builder().readTimeout(200, TimeUnit.MILLISECONDS).build()
        assertEquals(Kind.Timeout, failure(engine(client = impatient)).kind)

        val broken = OkHttpClient.Builder().addInterceptor(Interceptor { throw IOException("boom") }).build()
        assertEquals(Kind.Network, failure(engine(client = broken)).kind)

        val url = server.url("/v1").toString()
        server.shutdown()
        assertEquals(Kind.Network, failure(engine(endpoint = url)).kind)
    }

    @Test(timeout = 20_000)
    fun cancellingStopsTheCall() = runBlocking {
        val client = OkHttpClient()
        // Once while waiting for the answer and once while reading it.
        server.enqueue(MockResponse().setSocketPolicy(SocketPolicy.NO_RESPONSE))
        server.enqueue(MockResponse().setBody(chat("x".repeat(100_000))).throttleBody(1000, 1, TimeUnit.SECONDS))
        repeat(2) {
            val job = launch(Dispatchers.Default) { engine(client = client).reply(request) }
            server.takeRequest()
            Thread.sleep(300)
            assertEquals(1, client.dispatcher.runningCallsCount())
            job.cancelAndJoin()
            while (client.dispatcher.runningCallsCount() > 0) Thread.sleep(10)
        }
    }

    @Test
    fun listsModels() {
        fun models(body: String): List<String> {
            enqueue(body)
            return runBlocking { engine(model = "").listModels() }
        }
        assertEquals(
            listOf("a", "b", "c"),
            models("""{"data":[{"id":"c"},{"id":"a"},{"name":"b"},{"id":"a"},{"id":null},{},"x"]}"""),
        )
        assertEquals("GET /v1/models HTTP/1.1", server.takeRequest().requestLine)
        assertEquals(listOf("a"), models("""[{"id":"a"}]"""))
        assertEquals(emptyList<String>(), models("""{"data":[]}"""))
        val error = assertThrows(InferenceException::class.java) { models("""{"object":"list"}""") }
        assertEquals(Kind.BadReply, error.kind)
    }

    @Test
    fun describesItself() {
        assertTrue(engine().info.local && engine().info.supportsTools)
        assertFalse(engine().info.requiresApiKey)
        val remote = engine("https://example.com/v1").info
        assertTrue(!remote.local && remote.requiresApiKey && remote.listsModels)
        assertFalse(engine("").info.local)
    }

    private val used = mutableListOf<Map<String, String>>()
    private val running = mutableListOf<Boolean>()
    private val log = EventLog()

    private fun withTools(run: suspend (Map<String, String>) -> String = { "Sunny" }) = request.copy(
        tools = listOf(Tool("look_up", "Looks things up", mapOf("what" to "The thing")) { used += it; run(it) }),
        onToolRunning = { running += it },
    )

    private fun call(id: String?, arguments: Any = """{"what":"weather"}""", name: String = "look_up") = JSONObject()
        .put("type", "function").put("function", JSONObject().put("name", name).put("arguments", arguments))
        .apply { if (id != null) put("id", id) }

    private fun enqueueCalls(vararg calls: JSONObject) {
        val message = JSONObject().put("role", "assistant").put("content", JSONObject.NULL)
            .put("reasoning_content", "Let me check").put("tool_calls", JSONArray(calls.toList()))
        val choice = JSONObject().put("message", message).put("finish_reason", "tool_calls")
        enqueue(JSONObject().put("choices", JSONArray().put(choice)).toString())
    }

    private fun reply(request: InferenceRequest) = runBlocking {
        OpenAiCompatibleEngine(server.url("/v1").toString(), KEY, "model-a", "", log = log).reply(request)
    }

    private fun sent() = JSONObject(server.takeRequest(5, TimeUnit.SECONDS)!!.body.readUtf8())

    private fun JSONObject.messages() = getJSONArray("messages").let { all -> List(all.length(), all::getJSONObject) }

    private fun JSONObject.results() = messages().filter { it.getString("role") == "tool" }

    @Test
    fun offersNoToolsUnlessAsked() {
        assertEquals("Hello", replyTo(chat("Hello")))
        assertFalse(sent().has("tools"))
    }

    @Test
    fun runsToolsAndReturnsOnlyTheFinalReply() {
        enqueueCalls(call("c1"), call("c2", JSONObject().put("what", 7)))
        enqueue(chat("It is sunny"))
        assertEquals("It is sunny", reply(withTools()))

        assertEquals(listOf(mapOf("what" to "weather"), mapOf("what" to "7")), used)
        assertEquals(listOf(true, false), running)
        val offered = sent().getJSONArray("tools").getJSONObject(0)
        assertEquals("function", offered.getString("type"))
        val function = offered.getJSONObject("function")
        assertEquals("look_up", function.getString("name"))
        assertEquals("""["what"]""", function.getJSONObject("parameters").getJSONArray("required").toString())

        val second = sent()
        assertTrue(second.has("tools"))
        val asked = second.messages()[4]
        assertEquals("assistant", asked.getString("role"))
        assertTrue(asked.isNull("content"))
        assertEquals("Let me check", asked.getString("reasoning_content"))
        assertEquals(2, asked.getJSONArray("tool_calls").length())
        assertEquals(listOf("c1", "c2"), second.results().map { it.getString("tool_call_id") })
        assertEquals(listOf("Sunny", "Sunny"), second.results().map { it.getString("content") })
    }

    @Test
    fun givesACallWithoutAnIdOne() {
        enqueueCalls(call(null), call(null))
        enqueue(chat("Done"))
        reply(withTools())
        sent()
        val second = sent()
        val calls = second.messages()[4].getJSONArray("tool_calls")
        val ids = List(2) { calls.getJSONObject(it).getString("id") }
        assertEquals(2, ids.toSet().size)
        assertEquals(ids, second.results().map { it.getString("tool_call_id") })
    }

    @Test
    fun stopsAfterSixCallsHoweverTheyArrive() {
        enqueueCalls(call("a1"), call("a2"), call("a3"), call("a4"))
        enqueueCalls(call("b1"), call("b2"), call("b3"))
        enqueue(chat("Enough"))
        assertEquals("Enough", reply(withTools()))
        assertEquals(6, used.size)
        assertTrue(sent().has("tools") && sent().has("tools"))
        val last = sent()
        assertFalse(last.has("tools"))
        // The seventh was not run, but its id still needs a result.
        assertEquals(listOf("a1", "a2", "a3", "a4", "b1", "b2", "b3"), last.results().map { it.getString("tool_call_id") })
        assertTrue("No tool calls are left" in last.results().last().getString("content"))
    }

    @Test
    fun stopsAfterSixRepliesWithOneCall() {
        repeat(6) { enqueueCalls(call("c$it")) }
        enqueue(chat("Enough"))
        assertEquals("Enough", reply(withTools()))
        assertEquals(6, used.size)
        assertEquals(7, server.requestCount)
    }

    @Test
    fun aToolThatFailsDoesNotFailTheReply() {
        val failures = listOf<suspend (Map<String, String>) -> String>(
            { throw IOException("secret details") },
            { withTimeout(1) { awaitCancellation() } },
        )
        for (failure in failures) {
            enqueueCalls(call("c1"))
            enqueue(chat("Fine"))
            assertEquals("Fine", reply(withTools(failure)))
            sent()
            assertEquals("This did not work. Continue without it.", sent().results().single().getString("content"))
        }
        assertEquals(listOf(true, false, true, false), running)
    }

    @Test
    fun strangeCallsGetAResultToo() {
        enqueueCalls(call("c1", name = "rm"), call("c2", "not json"), call("c3", "{\"what\":null}"), JSONObject().put("id", "c4"))
        enqueue(chat("Fine"))
        assertEquals("Fine", reply(withTools()))
        assertEquals(listOf(emptyMap<String, String>(), emptyMap()), used)
        sent()
        val results = sent().results().map { it.getString("content") }
        assertEquals(listOf("There is no such tool.", "Sunny", "Sunny", "There is no such tool."), results)
    }

    @Test
    fun repeatsOnceWithoutToolsWhenTheyAreRejected() {
        for (code in listOf(400, 404, 422)) {
            enqueue("""{"error":{"message":"tools are not supported"}}""", code)
            enqueue(chat("Hello"))
            assertEquals("Hello", reply(withTools()))
            assertTrue(sent().has("tools"))
            assertFalse(sent().has("tools"))
        }
        assertEquals(3, log.events.value.count { "without them" in it })

        enqueue("{}", 400)
        enqueue("{}", 400)
        assertThrows(InferenceException::class.java) { reply(withTools()) }
        assertEquals(8, server.requestCount)
    }

    @Test
    fun startsOverWhenTheResultsAreRejected() {
        enqueueCalls(call("c1"))
        enqueue("{}", 400)
        enqueue(chat("Hello"))
        assertEquals("Hello", reply(withTools()))
        repeat(2) { sent() }
        assertEquals(listOf("system", "user", "assistant", "user"), sent().messages().map { it.getString("role") })
    }

    @Test
    fun otherFailuresAreNotRepeated() {
        for (code in listOf(401, 429, 500)) {
            enqueue("{}", code)
            assertThrows(InferenceException::class.java) { reply(withTools()) }
        }
        assertEquals(3, server.requestCount)
    }

    @Test(timeout = 20_000)
    fun cancellingStopsARunningTool() = runBlocking {
        enqueueCalls(call("c1"))
        val started = CompletableDeferred<Unit>()
        var stopped = false
        val request = withTools {
            started.complete(Unit)
            try { awaitCancellation() } finally { stopped = true }
        }
        val job = launch(Dispatchers.Default) { engine().reply(request) }
        started.await()
        job.cancelAndJoin()
        assertTrue(stopped && job.isCancelled)
        assertEquals(1, server.requestCount)
    }
}
