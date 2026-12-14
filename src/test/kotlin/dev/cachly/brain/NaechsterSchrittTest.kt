package dev.cachly.brain

import dev.cachly.brain.NaechsterSchritt.Art
import dev.cachly.brain.NaechsterSchritt.Knopf
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Was das Plugin nach dem Sofort-Test mit einem Klick anbietet (Meldung und Seitenleiste). */
class NaechsterSchrittTest {

    private val frisch = NaechsterSchritt.Lage(
        apiKey = "cky_trial_abcdefgh1234",
        instanceId = "3b9e1c2a-4444-5555-6666-777788889999",
        aiAssistantAktiv = true,
        liestGlobaleDatei = true,
    )

    @Test
    fun `frischer Test bietet KI verbinden und Brain sichern an`() {
        val a = NaechsterSchritt.angebot(frisch)
        assertEquals("Connect AI Assistant", a.ki?.beschriftung)
        assertEquals(Art.VERBINDEN, a.ki?.art)
        assertTrue(a.konto)
    }

    @Test
    fun `vor 2025_3 wird kopiert und die MCP-Seite geoeffnet`() {
        val a = NaechsterSchritt.angebot(frisch.copy(liestGlobaleDatei = false))
        assertEquals("Copy MCP config", a.ki?.beschriftung)
        assertEquals(Art.KOPIEREN_UND_OEFFNEN, a.ki?.art)
    }

    @Test
    fun `ohne AI Assistant bleibt das Kopieren fuer andere KI-Werkzeuge`() {
        val a = NaechsterSchritt.angebot(frisch.copy(aiAssistantAktiv = false))
        assertEquals("Copy MCP config", a.ki?.beschriftung)
        assertEquals(Art.NUR_KOPIEREN, a.ki?.art)
        assertNull(NaechsterSchritt.angebot(frisch.copy(aiAssistantAktiv = false, mcpKopiert = true)).ki)
    }

    @Test
    fun `schon eingetragen oder kopiert - die KI-Zeile verschwindet`() {
        assertNull(NaechsterSchritt.angebot(frisch.copy(eingetragen = true)).ki)
        assertNull(NaechsterSchritt.angebot(frisch.copy(liestGlobaleDatei = false, aiAssistantKopiert = true)).ki)
    }

    @Test
    fun `verknuepftes Konto bekommt kein Konto-Angebot`() {
        assertFalse(NaechsterSchritt.angebot(frisch.copy(apiKey = "cky_live_abcdefgh1234")).konto)
    }

    @Test
    fun `weggeklickt bleibt weg und der leise Modus zeigt nichts`() {
        assertNull(NaechsterSchritt.angebot(frisch.copy(kiHinweisAus = true)).ki)
        assertFalse(NaechsterSchritt.angebot(frisch.copy(kontoBannerAus = true)).konto)
        val leise = NaechsterSchritt.angebot(frisch.copy(quietMode = true))
        assertNull(leise.ki)
        assertFalse(leise.konto)
    }

    @Test
    fun `ohne Schluessel oder Brain nichts`() {
        for (lage in listOf(frisch.copy(apiKey = ""), frisch.copy(instanceId = ""))) {
            val a = NaechsterSchritt.angebot(lage)
            assertNull(a.ki)
            assertFalse(a.konto)
        }
    }

    @Test
    fun `Meldung nach dem Test zeigt die beiden 1-Klick-Aktionen zuerst`() {
        assertEquals(
            listOf(Knopf.KI, Knopf.KONTO, Knopf.DATEIEN, Knopf.ANLEITUNG),
            NaechsterSchritt.meldungsKnoepfe(frisch),
        )
        assertEquals(
            listOf(Knopf.DATEIEN, Knopf.ANLEITUNG),
            NaechsterSchritt.meldungsKnoepfe(frisch.copy(apiKey = "cky_live_abcdefgh1234", eingetragen = true)),
        )
    }
}
