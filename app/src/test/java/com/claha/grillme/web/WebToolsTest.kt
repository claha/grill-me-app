package com.claha.grillme.web

import com.claha.grillme.EventLog
import com.claha.grillme.inference.Tool
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.SocketPolicy
import org.json.JSONArray
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

private const val KEY = "exa-secret-key"

private const val RESULTS = """Title: What a garage floor costs
URL: https://floors.example/cost
Published: 2026-03-22T16:54:18.000Z
Author: N/A
Highlights:
Between 500 and 900 euro. See also https://inside-the-text.example/page
URL: https://also-inside.example/

---

Title: An old page
URL: http://plain.example/old
Published: N/A
Author: N/A
Highlights:
Old prices."""

@RunWith(RobolectricTestRunner::class)
class WebToolsTest {
    private val server = MockWebServer()
    private val log = EventLog()

    @Before fun startServer() = server.start()

    @After fun stopServer() = server.shutdown()

    private fun tools(vararg said: String, key: String = "", client: OkHttpClient = OkHttpClient()) =
        webTools(ExaClient(key, server.url("/mcp").toString(), client), said.toList(), log).associateBy { it.name }

    private fun result(text: String, isError: Boolean = false) = JSONObject().put("jsonrpc", "2.0").put("id", 1).put(
        "result",
        JSONObject().put("content", JSONArray().put(JSONObject().put("type", "text").put("text", text)))
            .put("isError", isError),
    ).toString()

    private fun events(json: String) = MockResponse().setHeader("Content-Type", "text/event-stream")
        .setBody("event: message\ndata: $json\n\n")

    private fun enqueue(text: String) = server.enqueue(events(result(text)))

    private fun Map<String, Tool>.search(query: String = "garage floor cost") =
        runBlocking { getValue("web_search").run(mapOf("query" to query)) }

    private fun Map<String, Tool>.fetch(url: String) =
        runBlocking { getValue("web_fetch").run(mapOf("url" to url)) }

    @Test
    fun searchesWithExa() {
        enqueue(RESULTS)
        assertEquals(RESULTS, tools().search())
        val sent = server.takeRequest()
        assertEquals("POST /mcp HTTP/1.1", sent.requestLine)
        assertEquals("application/json, text/event-stream", sent.getHeader("Accept"))
        assertNull(sent.getHeader("x-api-key"))
        val body = JSONObject(sent.body.readUtf8())
        assertEquals("tools/call", body.getString("method"))
        val params = body.getJSONObject("params")
        assertEquals("web_search_exa", params.getString("name"))
        assertEquals("garage floor cost", params.getJSONObject("arguments").getString("query"))
        assertEquals(5, params.getJSONObject("arguments").getInt("numResults"))
        assertTrue(params.getJSONObject("arguments").getString("objective").isNotBlank())
    }

    @Test
    fun readsAFoundPage() {
        enqueue(RESULTS)
        enqueue("x".repeat(20_000))
        val tools = tools()
        tools.search()
        assertEquals(10_000, tools.fetch("https://floors.example/cost#prices").length)
        server.takeRequest()
        val params = JSONObject(server.takeRequest().body.readUtf8()).getJSONObject("params")
        assertEquals("web_fetch_exa", params.getString("name"))
        assertEquals("""["https://floors.example/cost"]""", params.getJSONObject("arguments").getJSONArray("urls").toString().replace("\\/", "/"))
        assertEquals(10_000, params.getJSONObject("arguments").getInt("maxCharacters"))
    }

    @Test
    fun refusesEveryOtherAddress() {
        enqueue(RESULTS)
        val tools = tools("My garage")
        tools.search()
        for (address in listOf(
            "https://floors.example/cost?said=garage", "https://floors.example/", "https://evil.example/",
            "https://inside-the-text.example/page", "https://also-inside.example/",
            "http://plain.example/old", "http://floors.example/cost", "file:///etc/hosts", "nonsense", "",
        )) {
            assertTrue(address, "cannot be opened" in tools.fetch(address))
        }
        assertEquals(1, server.requestCount)
    }

    @Test
    fun aNewRoundForgetsThePagesOfTheLast() {
        enqueue(RESULTS)
        tools().search()
        assertTrue("cannot be opened" in tools().fetch("https://floors.example/cost"))
    }

    @Test
    fun linksInAPageCannotBeOpened() {
        enqueue("Title: x\nURL: https://next.example/\n")
        val tools = tools("Look at https://start.example/a.")
        tools.fetch("https://start.example/a")
        assertTrue("cannot be opened" in tools.fetch("https://next.example/"))
    }

    @Test
    fun readsWhatTheUserMentioned() {
        val tools = tools("I saw it on Example.com, I think.", "Or (https://shop.example/floor?id=1)! Not http://plain.example/x")
        for (address in listOf("https://example.com", "https://shop.example/floor?id=1")) {
            enqueue("A page")
            assertEquals("A page", tools.fetch(address))
        }
        for (address in listOf("http://plain.example/x", "https://plain.example/x", "https://example.com/more")) {
            assertTrue(address, "cannot be opened" in tools.fetch(address))
        }
    }

    @Test
    fun sendsTheKeyAsAHeaderOnly() {
        enqueue(RESULTS)
        tools(key = " $KEY\n").search()
        val sent = server.takeRequest()
        assertEquals(KEY, sent.getHeader("x-api-key"))
        assertFalse(KEY in sent.requestLine || KEY in sent.body.readUtf8())
    }

    @Test
    fun failuresBecomeTextForTheModel() {
        val impatient = OkHttpClient.Builder().callTimeout(300, TimeUnit.MILLISECONDS).build()
        val cases = listOf(
            MockResponse().setResponseCode(429).setBody("$KEY garage") to "limit is reached",
            MockResponse().setResponseCode(500) to "HTTP 500",
            // Following it would take the key along.
            MockResponse().setResponseCode(307).setHeader("Location", "/other") to "HTTP 307",
            MockResponse().setSocketPolicy(SocketPolicy.NO_RESPONSE) to "too long",
            MockResponse().setSocketPolicy(SocketPolicy.DISCONNECT_AFTER_REQUEST) to "could not be reached",
            MockResponse().setBody("<html>") to "not understood",
            events(result("garage $KEY", isError = true)) to "reported an error",
            events("""{"jsonrpc":"2.0","id":1,"error":{"code":-32602,"message":"garage"}}""") to "reported an error",
            events(result("")) to "nothing was found",
        )
        for ((response, reason) in cases) {
            server.enqueue(response)
            val text = tools(key = KEY, client = impatient).search()
            assertTrue(text, text.startsWith("Web search failed: ") && reason in text)
            assertTrue(text, text.endsWith("Continue without it."))
            assertFalse(text, KEY in text || "garage" in text)
        }
        assertEquals(cases.size, server.requestCount)
        assertTrue("characters" in tools(key = "bad\u0007$KEY").search())
        assertEquals(cases.size, server.requestCount)
    }

    @Test
    fun acceptsPlainJson() {
        server.enqueue(MockResponse().setBody(result("Found")))
        assertEquals("Found", tools().search())
    }

    @Test
    fun logsWhatHappenedButNotWhatItWasAbout() {
        enqueue(RESULTS)
        enqueue("A page about floors")
        server.enqueue(MockResponse().setResponseCode(429))
        val tools = tools(key = KEY)
        tools.search()
        tools.fetch("https://floors.example/cost")
        tools.fetch("https://evil.example/garage")
        tools.search()
        val events = log.events.value.map { it.substringAfter("  ") }
        assertEquals(
            listOf(
                "Web search finished", "Page read finished", "Page read refused",
                "Web search failed: the search service's limit is reached",
            ),
            events,
        )
    }

    @Test(timeout = 20_000)
    fun cancellingStopsTheCall() = runBlocking {
        val client = OkHttpClient()
        server.enqueue(MockResponse().setSocketPolicy(SocketPolicy.NO_RESPONSE))
        val job = launch(Dispatchers.Default) { tools(client = client).getValue("web_search").run(mapOf("query" to "x")) }
        server.takeRequest()
        job.cancelAndJoin()
        assertTrue(job.isCancelled)
        while (client.dispatcher.runningCallsCount() > 0) Thread.sleep(10)
        assertTrue(log.events.value.isEmpty())
    }
}
