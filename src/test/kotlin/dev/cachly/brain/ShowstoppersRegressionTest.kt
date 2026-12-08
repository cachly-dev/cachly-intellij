package dev.cachly.brain

import com.sun.net.httpserver.HttpServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.net.InetSocketAddress
import java.util.concurrent.CopyOnWriteArrayList

class ShowstoppersRegressionTest {

    @get:Rule
    val tmp = TemporaryFolder()

    private val instanceId = "8e03addd-a2d9-406e-bcbb-d6d8c938a3d0"

    private lateinit var server: HttpServer
    private lateinit var baseUrl: String
    private val paths = CopyOnWriteArrayList<String>()
    private val responses = mutableMapOf<String, Pair<Int, String>>()

    private lateinit var settings: CachlySettings
    private lateinit var queue: OfflineLessonQueue

    @Before
    fun setUp() {
        server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        server.createContext("/") { ex ->
            paths += ex.requestURI.path
            ex.requestBody.bufferedReader().readText()
            val (status, body) = responses[ex.requestURI.path] ?: (200 to "{}")
            val bytes = body.toByteArray(Charsets.UTF_8)
            ex.sendResponseHeaders(status, bytes.size.toLong())
            ex.responseBody.use { it.write(bytes) }
        }
        server.start()
        baseUrl = "http://127.0.0.1:${server.address.port}"

        settings = CachlySettings().also {
            it.ablage = SpeicherAblage()
            it.loadState(
                CachlySettings.State(
                    apiUrl = baseUrl,
                    apiKey = "cky_live_abcdefgh12345678",
                    instanceId = instanceId,
                ),
            )
            it.initializeComponent()
        }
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

    private fun grantConsent() {
        einwilligungBeantworten(settings.state, bestaetigt = true, funktion = true, statistik = false)
    }

    // ── 1. apiBase() HTTPS validation & blank fallback ───────────────────────

    @Test
    fun `apiBase defaults blank or slash-only URLs to production HTTPS`() {
        assertEquals(CachlyApiClient.DEFAULT_API_URL, CachlyApiClient.normalizeAndValidateApiUrl(""))
        assertEquals(CachlyApiClient.DEFAULT_API_URL, CachlyApiClient.normalizeAndValidateApiUrl("   "))
        assertEquals(CachlyApiClient.DEFAULT_API_URL, CachlyApiClient.normalizeAndValidateApiUrl("///"))
        assertEquals(CachlyApiClient.DEFAULT_API_URL, CachlyApiClient.normalizeAndValidateApiUrl(null))

        settings.state.apiUrl = "   "
        assertEquals(CachlyApiClient.DEFAULT_API_URL, CachlyApiClient.apiBase())
    }

    @Test
    fun `apiBase normalizes trailing slashes on HTTPS and loopback HTTP`() {
        assertEquals("https://api.cachly.dev", CachlyApiClient.normalizeAndValidateApiUrl("  https://api.cachly.dev///  "))
        assertEquals("https://brain.example.com:8443", CachlyApiClient.normalizeAndValidateApiUrl("https://brain.example.com:8443/"))
        assertEquals("http://localhost:8080", CachlyApiClient.normalizeAndValidateApiUrl("http://localhost:8080/"))
        assertEquals("http://127.0.0.1:9000", CachlyApiClient.normalizeAndValidateApiUrl("http://127.0.0.1:9000/"))
    }

    @Test
    fun `apiBase rejects remote plaintext HTTP and malformed URLs`() {
        assertNull(CachlyApiClient.normalizeAndValidateApiUrl("http://api.cachly.dev"))
        assertNull(CachlyApiClient.normalizeAndValidateApiUrl("http://example.com"))
        assertNull(CachlyApiClient.normalizeAndValidateApiUrl("http://localhost.evil.com"))
        assertNull(CachlyApiClient.normalizeAndValidateApiUrl("http://127.0.0.1.evil.com"))
        assertNull(CachlyApiClient.normalizeAndValidateApiUrl("http://localhost@evil.com"))
        assertNull(CachlyApiClient.normalizeAndValidateApiUrl("ftp://api.cachly.dev"))
        assertNull(CachlyApiClient.normalizeAndValidateApiUrl("https://"))
        assertNull(CachlyApiClient.normalizeAndValidateApiUrl("not a url"))

        settings.state.apiUrl = "http://api.cachly.dev"
        assertNull(CachlyApiClient.apiBase())
    }

    @Test
    fun `claim rejects remote plaintext HTTP before sending credentials`() {
        val result = TestBrainUebernahme.uebernimm(
            "http://api.cachly.dev",
            "kc-token",
            "cky_trial_abcdefgh12345678",
        ) as TestBrainUebernahme.Ausgang.Fehlschlag
        assertEquals("insecure_url", result.reason)
        assertTrue(paths.isEmpty())
    }

    // ── 2. JsoncParser empty / comment-only / malformed / unicode escapes ───

    @Test
    fun `parseJsoncObject handles empty, whitespace, BOM, and comment-only input`() {
        assertEquals(emptyMap<String, Any?>(), CachlyInstructionWriter.parseJsoncObject(""))
        assertEquals(emptyMap<String, Any?>(), CachlyInstructionWriter.parseJsoncObject("   \n\t  "))
        assertEquals(emptyMap<String, Any?>(), CachlyInstructionWriter.parseJsoncObject("\uFEFF  "))
        assertEquals(emptyMap<String, Any?>(), CachlyInstructionWriter.parseJsoncObject("// comment only\n/* block comment */"))
    }

    @Test
    fun `parseJsoncObject decodes unicode escapes including surrogate pairs`() {
        val parsed = CachlyInstructionWriter.parseJsoncObject(
            """{"ascii":"\u0041\u0042","umlaut":"\u00e4\u00f6\u00fc","emoji":"\uD83D\uDE00"}""",
        )
        assertEquals("AB", parsed["ascii"])
        assertEquals("äöü", parsed["umlaut"])
        assertEquals("\uD83D\uDE00", parsed["emoji"])
    }

    @Test
    fun `parseJsoncObject throws IllegalArgumentException on malformed JSON without hanging`() {
        val malformed = listOf(
            "{",
            "[",
            """{"a": 1 "b": 2}""",
            """[1 2]""",
            """{"a": "unterminated""",
            """{"a": "\u004"}""",
            """{"a": "\uZZZZ"}""",
            """{"a": tru}""",
            """{"a": nul}""",
            """{"a": }""",
            """{} trailing""",
        )
        for (input in malformed) {
            val thrown = try {
                CachlyInstructionWriter.parseJsoncObject(input)
                null
            } catch (e: IllegalArgumentException) {
                e
            }
            assertNotNull("Expected IllegalArgumentException for: $input", thrown)
        }
    }

    @Test
    fun `writeAll merges cleanly into empty or comment-only mcp and settings files`() {
        val projectDir = tmp.newFolder("empty-jsonc-project")
        val homeDir = tmp.newFolder("empty-jsonc-home")
        File(projectDir, ".mcp.json").writeText("   // empty config\n")
        File(projectDir, ".claude").mkdirs()
        File(projectDir, ".claude/settings.json").writeText("/* comment only */")

        val res = CachlyInstructionWriter.writeAll(
            projectDir.path,
            "https://api.cachly.dev",
            "cky_live_testschluessel_0001",
            instanceId,
            homeDir,
        )
        assertTrue(res.written.contains(".mcp.json"))
        assertTrue(res.written.contains(".claude/hooks (Ambient Recall)"))
        assertTrue(File(projectDir, ".mcp.json").readText().contains(instanceId))
        assertTrue(File(projectDir, ".claude/settings.json").readText().contains("cachly-ambient-"))
    }

    // ── 3. DeviceTokenResponse 400 / 403 error parsing ───────────────────────

    @Test
    fun `pollDeviceToken parses 400 expired_token and 403 access_denied from errorStream`() {
        grantConsent()

        responses["/auth/device/token"] = 400 to """{"error":"expired_token"}"""
        val expired = CachlyApiClient.pollDeviceToken("dc-1")
        assertNotNull(expired)
        assertEquals("expired_token", expired!!.error)
        assertNull(expired.accessToken)

        responses["/auth/device/token"] = 403 to """{"error":"access_denied"}"""
        val denied = CachlyApiClient.pollDeviceToken("dc-2")
        assertNotNull(denied)
        assertEquals("access_denied", denied!!.error)

        responses["/auth/device/token"] = 400 to """{"error":"authorization_pending"}"""
        val pending = CachlyApiClient.pollDeviceToken("dc-3")
        assertNotNull(pending)
        assertEquals("authorization_pending", pending!!.error)

        responses["/auth/device/token"] = 200 to """{"access_token":"cky_live_approved123"}"""
        val ok = CachlyApiClient.pollDeviceToken("dc-4")
        assertNotNull(ok)
        assertEquals("cky_live_approved123", ok!!.accessToken)

        responses["/auth/device/token"] = 503 to """{"error":"temporary"}"""
        assertNull(CachlyApiClient.pollDeviceToken("dc-5"))
    }

    // ── 4. Consent refusal never enqueues into OfflineLessonQueue ────────────

    @Test
    fun `saveLesson never sends and never enqueues when consent is unanswered or declined`() {
        // Unanswered consent, with credentials
        assertEquals(LektionErgebnis.NichtErreicht, CachlyApiClient.saveLesson("topic:a", "fix a"))
        assertEquals(0, queue.pendingCount())
        assertTrue(paths.isEmpty())

        // Explicitly declined consent, without credentials
        einwilligungBeantworten(settings.state, bestaetigt = false, funktion = true, statistik = true)
        settings.state.apiKey = ""
        settings.state.instanceId = ""
        assertEquals(LektionErgebnis.NichtErreicht, CachlyApiClient.saveLesson("topic:b", "fix b"))
        assertEquals(0, queue.pendingCount())
        assertTrue(paths.isEmpty())

        // Once consent IS granted, missing credentials may enqueue locally
        grantConsent()
        assertEquals(LektionErgebnis.NichtErreicht, CachlyApiClient.saveLesson("topic:c", "fix c"))
        assertEquals(1, queue.pendingCount())
    }

    // ── 5. fetchHealth malformed JSON / null safety ──────────────────────────

    @Test
    fun `fetchHealth handles malformed JSON and JSON null without throwing`() {
        grantConsent()

        // Malformed HTML proxy error on instance endpoint
        responses["/api/v1/instances/$instanceId"] = 200 to "<html>502 Bad Gateway</html>"
        val badInst = CachlyApiClient.fetchHealth()
        assertEquals("unreachable", badInst.status)

        // JSON literal null on instance endpoint (previously caused NPE on inst.tier)
        responses["/api/v1/instances/$instanceId"] = 200 to "null"
        val nullInst = CachlyApiClient.fetchHealth()
        assertEquals("unreachable", nullInst.status)

        // Valid instance, malformed memory response -> falls back cleanly to empty MemoryResponse
        responses["/api/v1/instances/$instanceId"] = 200 to """{"tier":"free","status":"running"}"""
        responses["/api/v1/instances/$instanceId/memory"] = 200 to "not valid json {"
        val badMem = CachlyApiClient.fetchHealth()
        assertEquals("healthy", badMem.status)
        assertEquals("free", badMem.tier)
        assertEquals(0, badMem.lessons)

        // Valid instance, JSON null memory response -> falls back cleanly to empty MemoryResponse
        responses["/api/v1/instances/$instanceId/memory"] = 200 to "null"
        val nullMem = CachlyApiClient.fetchHealth()
        assertEquals("healthy", nullMem.status)
        assertEquals(0, nullMem.lessons)
    }
}
