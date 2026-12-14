package dev.cachly.brain

import com.sun.net.httpserver.HttpServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.net.InetSocketAddress
import java.util.concurrent.CopyOnWriteArrayList

/**
 * Die API nennt bei jeder Absage den Grund (`reason`). Bis 0.8.x warf das Plugin ihn weg:
 * ein widerrufener Schluessel hiess "Brain: offline", eine Lektion nach dem Ablauf (402)
 * "Check your API key and instance ID", und die Warteschlange sendete sie endlos neu.
 */
class AbweisungTest {

    private val instanceId = "8e03addd-a2d9-406e-bcbb-d6d8c938a3d0"
    private lateinit var server: HttpServer
    private val pfade = CopyOnWriteArrayList<String>()
    private var antwort: Pair<Int, String> = 200 to "{}"
    private lateinit var queue: OfflineLessonQueue

    @Before
    fun setUp() {
        server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        server.createContext("/") { ex ->
            pfade += "${ex.requestMethod} ${ex.requestURI.path}"
            ex.requestBody.bufferedReader().readText()
            val (status, body) = antwort
            val bytes = body.toByteArray(Charsets.UTF_8)
            ex.sendResponseHeaders(status, bytes.size.toLong())
            ex.responseBody.use { it.write(bytes) }
        }
        server.start()
        val settings = CachlySettings().also {
            it.ablage = SpeicherAblage()
            it.loadState(
                CachlySettings.State(
                    apiUrl = "http://127.0.0.1:${server.address.port}",
                    apiKey = "cky_live_abcdefgh12345678",
                    instanceId = instanceId,
                ),
            )
            it.initializeComponent()
        }
        einwilligungBeantworten(settings.state, bestaetigt = true, funktion = true, statistik = false)
        queue = OfflineLessonQueue()
        CachlySettings.testInstanz = settings
        OfflineLessonQueue.testInstanz = queue
    }

    @After
    fun tearDown() {
        CachlySettings.testInstanz = null
        OfflineLessonQueue.testInstanz = null
        server.stop(0)
    }

    private fun grund(reason: String) = """{"error":"nope","reason":"$reason"}"""

    @Test
    fun `jeder Grund der API wird zu einem eigenen Satz`() {
        assertEquals("key removed", Abweisungen.lese(401, grund("revoked"))!!.kurz)
        assertEquals("key not recognised", Abweisungen.lese(401, grund("unknown_key"))!!.kurz)
        assertEquals("key expired", Abweisungen.lese(401, grund("expired"))!!.kurz)
        assertEquals("test Brain moved", Abweisungen.lese(401, grund("trial_claimed"))!!.kurz)
        assertEquals("account deleted", Abweisungen.lese(401, grund("account_deleted"))!!.kurz)
        assertEquals("wrong Brain ID", Abweisungen.lese(403, grund("instance_mismatch"))!!.kurz)
        assertEquals("sign-in paused", Abweisungen.lese(429, grund("too_many_failures"))!!.kurz)
        for (reason in listOf("trial_expired_read_only", "scope_read_only")) {
            val a = Abweisungen.lese(if (reason.startsWith("scope")) 403 else 402, grund(reason))!!
            assertEquals("read only", a.kurz)
            assertTrue(a.satz, a.satz.contains("read", ignoreCase = true))
        }
    }

    @Test
    fun `401 und 403 ohne lesbaren Grund bleiben eine Absage`() {
        assertEquals("sign in again", Abweisungen.lese(401, "<html>")!!.kurz)
        assertEquals("sign in again", Abweisungen.lese(403, null)!!.kurz)
    }

    @Test
    fun `kein Zugangsproblem ist keine Absage`() {
        for (code in listOf(-1, 200, 404, 409, 500, 503)) assertNull("code $code", Abweisungen.lese(code, grund("revoked")))
        assertNull(Abweisungen.lese(429, grund("rate_limited")))
        assertNull(Abweisungen.lese(402, null))
    }

    @Test
    fun `fetchHealth meldet die Absage mit Grund statt offline`() {
        antwort = 401 to grund("revoked")
        val health = CachlyApiClient.fetchHealth()
        assertEquals("setup_needed", health.status)
        assertEquals("key removed", health.abweisung?.kurz)
    }

    @Test
    fun `saveLesson nach Ablauf behaelt die Lektion und sagt warum`() {
        antwort = 402 to grund("trial_expired_read_only")
        val e = CachlyApiClient.saveLesson("deploy:x", "did y")
        assertTrue("$e", e is LektionErgebnis.Zurueckgewiesen)
        assertTrue((e as LektionErgebnis.Zurueckgewiesen).abweisung.satz.contains("Reading still works"))
        assertEquals(1, queue.pendingCount())
    }

    @Test
    fun `die Warteschlange stoppt bei der ersten Absage und verliert nichts`() {
        antwort = 402 to grund("trial_expired_read_only")
        queue.enqueue("a", "1"); queue.enqueue("b", "2"); queue.enqueue("c", "3")
        CachlyApiClient.drainOfflineQueue()
        assertEquals(1, pfade.count { it.endsWith("/learn") })
        assertEquals(3, queue.pendingCount())
    }

    @Test
    fun `200 nach der Absage ist wieder gesund`() {
        antwort = 401 to grund("revoked")
        assertNotNull(CachlyApiClient.fetchHealth().abweisung)
        antwort = 200 to """{"tier":"free","lesson_count":2}"""
        assertNull(CachlyApiClient.fetchHealth().abweisung)
    }
}
