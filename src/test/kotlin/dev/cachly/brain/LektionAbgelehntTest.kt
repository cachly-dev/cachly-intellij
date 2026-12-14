package dev.cachly.brain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 409 auf /learn ist endgueltig (outcome_change_foreign, topic_exists_team). Die Entscheidung
 * "nicht wiederholen" ist eine reine Funktion; nur Netzfehler und Serverfehler kommen in die Warteschlange.
 */
class LektionAbgelehntTest {

    @Test
    fun `409 ist eine endgueltige Absage mit dem Text der API`() {
        val antwort = """{"error":"Another writer already stored this lesson.","code":"outcome_change_foreign","topic":"t","stored_outcome":"success","by":"x"}"""
        val e = LektionAbgelehnt.bewerte(409, antwort)
        assertEquals(LektionErgebnis.Abgelehnt("Another writer already stored this lesson."), e)
    }

    @Test
    fun `409 ohne lesbaren Text nimmt den allgemeinen Satz`() {
        assertEquals(LektionErgebnis.Abgelehnt(LektionAbgelehnt.STANDARDTEXT), LektionAbgelehnt.bewerte(409, null))
        assertEquals(LektionErgebnis.Abgelehnt(LektionAbgelehnt.STANDARDTEXT), LektionAbgelehnt.bewerte(409, "<html>"))
        assertEquals(LektionErgebnis.Abgelehnt(LektionAbgelehnt.STANDARDTEXT), LektionAbgelehnt.bewerte(409, """{"error":"  "}"""))
    }

    @Test
    fun `401 und 403 sind eine Absage des Zugangs, kein Netzfehler`() {
        for (code in listOf(401, 403)) {
            val e = LektionAbgelehnt.bewerte(code, """{"error":"x","reason":"revoked"}""")
            assertTrue("code $code: $e", e is LektionErgebnis.Zurueckgewiesen)
        }
    }

    @Test
    fun `200 ist gespeichert`() {
        assertEquals(LektionErgebnis.Gespeichert, LektionAbgelehnt.bewerte(200, "{}"))
    }

    @Test
    fun `Netzfehler und Serverfehler kommen in die Warteschlange`() {
        for (code in listOf(-1, 404, 429, 500, 502, 503)) {
            assertEquals("code $code", LektionErgebnis.NichtErreicht, LektionAbgelehnt.bewerte(code, """{"error":"x"}"""))
        }
        assertTrue(LektionAbgelehnt.bewerte(-1, null) is LektionErgebnis.NichtErreicht)
    }
}
