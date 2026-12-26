package com.claha.grillme.session

import java.io.File
import java.io.IOException
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [24, 35])
class JsonSessionStoreTest {
    @get:Rule val folder = TemporaryFolder()

    private lateinit var directory: File
    private lateinit var store: JsonSessionStore

    @Before
    fun setUp() {
        directory = File(folder.root, "sessions")
        store = JsonSessionStore(directory)
    }

    private fun session(id: String = "one", updatedAt: Long = 2, said: String = "Hello") =
        Session(id, createdAt = 1, updatedAt = updatedAt, messages = listOf(Message(Role.User, said, said, at = 1)))

    private val questions = listOf(Question("Where", "Which room?", "The garage"), Question("", "When?"), Question("Cost", ""))

    private val full = Session(
        id = "0b9c6f1e-7a55-4c0e-9d53-1f2f3a4b5c6d",
        createdAt = 1_766_000_000_123,
        updatedAt = 1_766_000_000_456,
        messages = listOf(
            Message(Role.User, "um \"garage\" åäö 🎙\n\\ null", "Garage", at = 1_766_000_000_001),
            Message(Role.Interviewer, "Q1 — Where: Which room?\nRecommended: …", at = 2),
            Message(Role.Summary, "# Plan", clean = "", at = 3),
        ),
        activeRound = Round(
            rawReply = "raw\nreply",
            questions = questions,
            currentIndex = 2,
            answers = listOf(Answer.Spoken("uh the garage", "The garage."), Answer.Skipped, Answer.Unanswered),
        ),
        awaiting = Awaiting.Summary,
        generatedTitle = "Garage makeover",
    )

    @Test
    fun keepsEveryField() {
        store.save(full)
        assertEquals(full, JsonSessionStore(directory).load(full.id))
        for (awaiting in Awaiting.entries) {
            val session = full.copy(awaiting = awaiting, activeRound = null, messages = emptyList())
            store.save(session)
            assertEquals(session, store.load(session.id))
        }
        for (title in listOf(null, "")) {
            store.save(full.copy(generatedTitle = title))
            assertEquals(title, store.load(full.id)!!.generatedTitle)
        }
    }

    /** Files already on phones look like this. If this test breaks, raise the schema version. */
    @Test
    fun readsTheVersion1Format() {
        write(
            "v1.json",
            """{"schemaVersion":1,"id":"v1","createdAt":10,"updatedAt":20,"awaiting":"Round",
            "messages":[{"role":"User","raw":"um hi","clean":"Hi","at":11},{"role":"Interviewer","raw":"Q","at":12}],
            "activeRound":{"rawReply":"R","currentIndex":1,
              "questions":[{"title":"T","body":"B","recommended":"X"},{"title":"","body":"C","recommended":""}],
              "answers":[{"state":"Spoken","raw":"a","clean":"b"},{"state":"Skipped"}]}}""",
        )
        val expected = Session(
            "v1", 10, 20,
            listOf(Message(Role.User, "um hi", "Hi", 11), Message(Role.Interviewer, "Q", at = 12)),
            Round("R", listOf(Question("T", "B", "X"), Question("", "C")), 1, listOf(Answer.Spoken("a", "b"), Answer.Skipped)),
            Awaiting.Round,
        )
        assertEquals(expected, store.load("v1"))
        assertEquals("Hi", store.list().single().title)
    }

    @Test
    fun aGeneratedTitleReplacesTheOpeningWords() {
        fun title(generated: String?) = session(said = "So I want to").copy(generatedTitle = generated).title
        assertEquals("So I want to", title(null))
        assertEquals("So I want to", title(" "))
        assertEquals("Garage makeover", title("Garage\n  makeover "))
        assertEquals("a".repeat(60), title("a".repeat(60)))
        assertEquals("a".repeat(59) + "…", title("a".repeat(61)))

        store.save(session().copy(generatedTitle = "Garage makeover"))
        assertEquals("Garage makeover", store.list().single().title)
    }

    @Test
    fun savingReplacesTheOldVersion() {
        store.save(session(said = "Old"))
        store.save(session(said = "New"))
        assertEquals("New", store.load("one")?.title)
        assertEquals(listOf("one.json"), directory.list()?.toList())
    }

    @Test
    fun aFailedWriteKeepsTheOldVersion() {
        store.save(session(said = "Old"))
        // A folder in the way makes opening the temp file fail.
        File(directory, "one.json.tmp/x").mkdirs()
        assertThrows(IOException::class.java) { store.save(session(said = "New")) }
        assertEquals("Old", store.load("one")?.title)
    }

    @Test
    fun aFailedReplaceIsReportedAndLeavesNoTempFile() {
        File(directory, "one.json/x").mkdirs()
        assertThrows(IOException::class.java) { store.save(session()) }
        assertFalse(File(directory, "one.json.tmp").exists())
    }

    @Test
    fun anUnusableFolderIsReported() {
        val blocked = JsonSessionStore(File(folder.newFile("file"), "sessions"))
        assertThrows(IOException::class.java) { blocked.save(session()) }
        assertEquals(emptyList<SessionSummary>(), blocked.list())
    }

    @Test
    fun skipsUnreadableFilesWithoutDeletingThem() {
        store.save(session("good"))
        val bad = mapOf(
            "empty.json" to "",
            "cut.json" to """{"schemaVersion":1,"id":"cut","mess""",
            "array.json" to "[]",
            "newer.json" to """{"schemaVersion":2,"id":"newer","createdAt":1,"updatedAt":1,"messages":[]}""",
            "noversion.json" to """{"id":"noversion","createdAt":1,"updatedAt":1,"messages":[]}""",
            "role.json" to
                """{"schemaVersion":1,"id":"role","createdAt":1,"updatedAt":1,"messages":[{"role":"Robot","raw":"x","at":1}]}""",
            "renamed.json" to """{"schemaVersion":1,"id":"other","createdAt":1,"updatedAt":1,"messages":[]}""",
            "bad name.json" to """{"schemaVersion":1,"id":"bad name","createdAt":1,"updatedAt":1,"messages":[]}""",
            "notes.txt" to "hello",
        )
        bad.forEach(::write)

        assertEquals(listOf("good"), store.list().map { it.id })
        bad.keys.forEach { name ->
            assertNull(name, store.load(name.removeSuffix(".json")))
            assertTrue(name, File(directory, name).exists())
        }
    }

    @Test
    fun removesTempFilesLeftByACrash() {
        store.save(session())
        write("one.json.tmp", "{")
        write("two.json.tmp", "{")
        assertEquals(listOf("one"), store.list().map { it.id })
        assertEquals(listOf("one.json"), directory.list()?.toList())
    }

    @Test
    fun idsCannotLeaveTheFolder() {
        directory.mkdirs()
        val outside = File(folder.root, "outside.json").apply { writeText("{}") }
        for (id in listOf("", " ", ".", "..", "../outside", "a/b", "a\\b", "a.b", "a\u0000", "a\n", "å", "a".repeat(65))) {
            assertThrows(id, IOException::class.java) { store.save(session(id)) }
            assertNull(id, store.load(id))
            assertFalse(id, store.delete(id))
        }
        assertEquals("{}", outside.readText())
        assertEquals(0, directory.list()?.size)
    }

    @Test
    fun deletesOnce() {
        store.save(session())
        assertTrue(store.delete("one"))
        assertFalse(store.delete("one"))
        assertNull(store.load("one"))
        assertEquals(emptyList<SessionSummary>(), store.list())
    }

    @Test
    fun listsNewestFirst() {
        store.save(session("old", updatedAt = 10))
        store.save(session("new", updatedAt = 30))
        store.save(session("middle", updatedAt = 20))
        assertEquals(listOf("new", "middle", "old"), store.list().map { it.id })
    }

    @Test
    fun summariesDescribeTheSession() {
        store.save(full)
        store.save(Session("silent", 1, 1))
        assertEquals(
            listOf(
                SessionSummary(full.id, "Garage makeover", full.updatedAt, finished = true, messageCount = 3),
                SessionSummary("silent", "Untitled interview", 1, finished = false, messageCount = 0),
            ),
            store.list(),
        )
    }

    @Test
    fun repairsABrokenRound() {
        val spoken = Answer.Spoken("a", "a")
        fun repaired(index: Int, answers: List<Answer>): Round {
            store.save(session().copy(activeRound = Round("r", questions, index, answers)))
            return store.load("one")!!.activeRound!!
        }
        assertEquals(Round("r", questions, 1, listOf(spoken, Answer.Unanswered, Answer.Unanswered)), repaired(7, listOf(spoken)))
        assertEquals(0, repaired(-1, emptyList()).currentIndex)
        assertEquals(Round("r", questions, 2, List(3) { spoken }), repaired(3, List(5) { spoken }))

        store.save(session().copy(activeRound = Round("r", emptyList())))
        assertEquals(session(), store.load("one"))
    }

    @Test
    fun survivesUseFromManyThreads() {
        val pool = Executors.newFixedThreadPool(4)
        val work = (1..40).map { n ->
            pool.submit {
                store.save(session(updatedAt = n.toLong(), said = "$n ".repeat(2000)))
                assertEquals(1, store.list().size)
            }
        }
        work.forEach { it.get(60, TimeUnit.SECONDS) }
        pool.shutdown()
        assertEquals(listOf("one.json"), directory.list()?.toList())
    }

    private fun write(name: String, text: String) {
        directory.mkdirs()
        File(directory, name).writeText(text)
    }
}
