package dev.cachly.brain

import com.google.gson.JsonParser
import com.sun.net.httpserver.HttpServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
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

/**
 * JetBrains von "Connect" bis zum eingetragenen MCP-Server, gegen einen lokalen
 * Server. Nur Fenster und Browser fehlen; alles andere ist der Code des Plugins.
 */
class EinrichtungE2eTest {

    @get:Rule
    val ordner = TemporaryFolder()

    private val instanz = "8e03addd-a2d9-406e-bcbb-d6d8c938a3d0"
    private val schluessel = "cky_live_jetbrainse2e00000000000000"

    private data class Meldung(val event: String, val editor: String, val auth: String?, val felder: Set<String>)

    private lateinit var server: HttpServer
    private lateinit var basis: String
    private val meldungen = CopyOnWriteArrayList<Meldung>()
    private val pfade = CopyOnWriteArrayList<String>()
    private var tokenAntworten = ArrayDeque<Pair<Int, String>>()
    private var telemetrieStatus = 200
    private var geraetStatus = 200

    @Before
    fun start() {
        server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        server.createContext("/") { ex ->
            val rumpf = ex.requestBody.bufferedReader().readText()
            val pfad = ex.requestURI.path
            val auth = ex.requestHeaders.getFirst("Authorization")
            pfade += pfad
            val (status, antwort) = when {
                pfad == "/api/v1/telemetry/mcp" -> {
                    val o = JsonParser.parseString(rumpf).asJsonObject
                    if (telemetrieStatus == 200) {
                        meldungen += Meldung(o["event"].asString, o["editor"].asString, auth, o.keySet().toSet())
                    }
                    telemetrieStatus to "{}"
                }
                pfad == "/auth/device" -> geraetStatus to
                    """{"device_code":"dc-jb","user_code":"ABCD-EFGH","verification_uri":"https://cachly.dev/device","expires_in":1800,"interval":5}"""
                pfad == "/auth/device/token" -> tokenAntworten.removeFirst()
                auth != "Bearer $schluessel" -> 401 to "{}"
                pfad == "/api/v1/instances/auto" -> 200 to """{"instance":{"id":"$instanz","status":"running","name":"cachly"}}"""
                pfad == "/api/v1/instances/$instanz" -> 200 to """{"tier":"free","status":"running"}"""
                pfad == "/api/v1/instances/$instanz/memory" -> 200 to """{"lesson_count":2,"top_lessons":[]}"""
                else -> 404 to "{}"
            }
            val bytes = antwort.toByteArray()
            ex.sendResponseHeaders(status, bytes.size.toLong())
            ex.responseBody.use { it.write(bytes) }
        }
        server.start()
        basis = "http://127.0.0.1:${server.address.port}"
        OfflineLessonQueue.testInstanz = OfflineLessonQueue()
        einstellen(statistik = true)
    }

    @After
    fun stop() {
        CachlySettings.testInstanz = null
        OfflineLessonQueue.testInstanz = null
        server.stop(0)
    }

    private fun einstellen(statistik: Boolean) {
        val einstellungen = CachlySettings().also {
            it.ablage = SpeicherAblage()
            it.loadState(CachlySettings.State(apiUrl = basis))
            it.initializeComponent()
        }
        einwilligungBeantworten(einstellungen.state, bestaetigt = true, funktion = true, statistik = statistik)
        CachlySettings.testInstanz = einstellungen
    }

    private fun state() = CachlySettings.getInstance().state
    private fun namen() = meldungen.map { it.event }
    private val wartet = 200 to """{"error":"authorization_pending"}"""
    private val freigegeben get() = 200 to """{"access_token":"$schluessel","token_type":"api_key"}"""

    private fun verbinde(abgebrochen: () -> Boolean = { false }): GeraeteAnmeldung.Ausgang =
        GeraeteAnmeldung.warte(GeraeteAnmeldung.beginne()!!, abgebrochen, schlafe = { true })

    @Test
    fun `connect, approve, first answer, AI Assistant - every step arrives once and in order`() {
        tokenAntworten += listOf(wartet, freigegeben)

        assertEquals(GeraeteAnmeldung.Ausgang.Verbunden, verbinde())
        val health = GeraeteAnmeldung.ersterKontakt()
        assertEquals("healthy", health?.status)
        assertEquals(schluessel, state().apiKey)
        assertEquals(instanz, state().instanceId)

        val heim = ordner.newFolder("heim")
        val datei = File(heim, ".ai/mcp/mcp.json")
        assertEquals(AiAssistantAnbindung.Ergebnis.NEU, AiAssistantAnbindung.trageEinUndMelde(datei, basis, heim, windows = false))
        assertTrue(AiAssistantAnbindung.hatCachly(datei))
        assertFalse("key must stay out of mcp.json", datei.readText().contains(schluessel))
        assertTrue(File(heim, ".cachly/credentials.json").readText().contains(schluessel))

        assertEquals(
            listOf("setup_started", "device_flow_started", "device_flow_completed", "setup_completed",
                "first_call_success", "jetbrains_ai_eingetragen"),
            namen(),
        )
        assertTrue(meldungen.all { it.editor == "intellij" })
        // Ab der Freigabe gehoert jede Meldung zum Konto, davor zu keinem.
        assertEquals(listOf(null, null), meldungen.take(2).map { it.auth })
        assertTrue(meldungen.drop(2).all { it.auth == "Bearer $schluessel" })
    }

    @Test
    fun `IDE before 2025_3 - the copied config is complete and reported`() {
        state().apiKey = schluessel
        state().instanceId = instanz
        val heim = ordner.newFolder("heim")

        val text = AiAssistantAnbindung.kopierTextUndMelde(basis, heim, windows = true)

        val cachly = JsonParser.parseString(text).asJsonObject["mcpServers"].asJsonObject["cachly"].asJsonObject
        assertEquals("cmd", cachly["command"].asString)
        assertEquals(instanz, cachly["env"].asJsonObject["CACHLY_BRAIN_INSTANCE_ID"].asString)
        assertFalse(text.contains(schluessel))
        assertEquals(listOf("jetbrains_ai_kopiert"), namen())
    }

    @Test
    fun `opening ten projects reports the first call once`() {
        state().apiKey = schluessel
        state().instanceId = instanz
        repeat(10) { GeraeteAnmeldung.meldeErstenAufruf(CachlyApiClient.fetchHealth()) }
        assertEquals(listOf("first_call_success"), namen())
    }

    @Test
    fun `a first call that was not delivered is sent again later`() {
        state().apiKey = schluessel
        state().instanceId = instanz
        telemetrieStatus = 503
        GeraeteAnmeldung.meldeErstenAufruf(CachlyApiClient.fetchHealth())
        assertFalse(state().ersterAufrufGemeldet)
        telemetrieStatus = 200
        GeraeteAnmeldung.meldeErstenAufruf(CachlyApiClient.fetchHealth())
        assertEquals(listOf("first_call_success"), namen())
    }

    @Test
    fun `denied, expired, cancelled and unavailable are each reported and store no key`() {
        tokenAntworten += 403 to """{"error":"access_denied"}"""
        assertEquals(GeraeteAnmeldung.Ausgang.Gescheitert("access_denied"), verbinde())
        tokenAntworten += 400 to """{"error":"expired_token"}"""
        assertEquals(GeraeteAnmeldung.Ausgang.Gescheitert("expired_token"), verbinde())
        assertEquals(GeraeteAnmeldung.Ausgang.Abgebrochen, verbinde(abgebrochen = { true }))
        geraetStatus = 500
        assertNull(GeraeteAnmeldung.beginne())

        assertEquals(4, meldungen.count { it.event == "device_flow_failed" })
        assertEquals(3, meldungen.count { it.event == "device_flow_started" })
        // Nur, was der Einwilligungsdialog nennt: kein Grund, keine Pfade.
        assertTrue(meldungen.all { it.felder == setOf("event", "editor", "source", "version", "instance_id") })
        assertEquals("", state().apiKey)
    }

    @Test
    fun `without statistics consent the setup works and sends no event`() {
        einstellen(statistik = false)
        tokenAntworten += freigegeben

        assertEquals(GeraeteAnmeldung.Ausgang.Verbunden, verbinde())
        assertNotNull(GeraeteAnmeldung.ersterKontakt())

        assertEquals("healthy", CachlyApiClient.fetchHealth().status)
        assertFalse(pfade.contains("/api/v1/telemetry/mcp"))
        assertFalse(state().ersterAufrufGemeldet)
    }
}
