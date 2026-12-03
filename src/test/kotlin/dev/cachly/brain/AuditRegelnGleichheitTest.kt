package dev.cachly.brain

import com.google.gson.JsonObject
import com.google.gson.JsonParser
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Gleichheitstest: Die Kotlin-Fassung der Regeln meldet fuer jeden Prueffall genau das, was
 * @cachly-dev/audit-rules selbst meldet (Regel, Schwere, Zeile, Meldung, Reihenfolge).
 *
 * faelle.json erzeugt das Paket: `npm run regeln:faelle` in sdk/vscode. Wird dieser Test rot,
 * hat sich das Paket bewegt oder AuditRegeln.kt weicht ab; nicht die Datei von Hand anpassen.
 */
class AuditRegelnGleichheitTest {

    private val daten: JsonObject by lazy {
        val stream = javaClass.getResourceAsStream("/audit-rules/faelle.json")
            ?: error("audit-rules/faelle.json fehlt in src/test/resources")
        JsonParser.parseString(stream.readBytes().toString(Charsets.UTF_8)).asJsonObject
    }

    private fun inhalt(fall: JsonObject): String {
        val v = fall.getAsJsonObject("vervielfachen") ?: return fall.get("content").asString
        return List(v.get("anzahl").asInt) { v.get("zeile").asString }.joinToString("\n")
    }

    private fun zeile(ruleId: String, severity: String, line: Int, message: String) = "$ruleId|$severity|$line|$message"

    @Test
    fun kotlinFassungHatDieVersionDerPrueffaelle() {
        assertEquals(daten.get("version").asString, AuditRegeln.VERSION)
    }

    @Test
    fun jederPrueffallMeldetDasselbeWieDasPaket() {
        val faelle = daten.getAsJsonArray("faelle")
        assertTrue("zu wenige Prueffaelle", faelle.size() >= 15)
        val abweichungen = mutableListOf<String>()
        for (element in faelle) {
            val fall = element.asJsonObject
            val existing = fall.get("existing")?.takeIf { it.isJsonArray }?.asJsonArray?.map { it.asString }?.toSet()
            val ist = AuditRegeln.checkFileContent(
                fall.get("relativePath").asString,
                inhalt(fall),
                existing?.let { set -> { p: String -> p in set } },
            ).map { zeile(it.ruleId, it.severity, it.line, it.message) }
            val soll = fall.getAsJsonArray("befunde").map {
                val b = it.asJsonObject
                zeile(b.get("ruleId").asString, b.get("severity").asString, b.get("line").asInt, b.get("message").asString)
            }
            if (ist != soll) {
                abweichungen += "Fall \"${fall.get("name").asString}\":\n  soll ${soll.joinToString("\n       ")}\n  ist  ${ist.joinToString("\n       ")}"
            }
        }
        assertTrue(abweichungen.joinToString("\n\n"), abweichungen.isEmpty())
    }

    @Test
    fun katalogKenntDieselbenRegeln() {
        val gemeldet = daten.getAsJsonArray("faelle")
            .flatMap { f -> f.asJsonObject.getAsJsonArray("befunde").map { it.asJsonObject.get("ruleId").asString } }
            .toSet()
        for (id in gemeldet) {
            assertTrue("$id fehlt im Kotlin-Katalog", id in AuditRegeln.RULE_CATALOG)
        }
    }
}
