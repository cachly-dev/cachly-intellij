package dev.cachly.brain

/**
 * Ausgang von POST /instances/:id/learn.
 *
 * HTTP 409 ist eine endgueltige Absage der API (ab MCP 0.14.16):
 *   - topic_exists_team:      das Thema ist schon eine Team-Lektion
 *   - outcome_change_foreign: ein anderer Schreiber aendert das Ergebnis einer Lektion nicht
 * Ein neuer Versuch gibt dieselbe Antwort. Die Lektion gehoert darum NICHT in die Offline-Warteschlange
 * (sonst wuerde sie dort bei jedem Abgleich neu gesendet, fuer immer). Der Nutzer liest den Text einmal.
 */
sealed class LektionErgebnis {
    object Gespeichert : LektionErgebnis()
    /** 409: endgueltig, nicht wiederholen. [text] ist der Satz `error` der API. */
    data class Abgelehnt(val text: String) : LektionErgebnis()
    /** Alles andere (Netz, 5xx, 401 ...): die Lektion kommt in die Warteschlange. */
    object NichtErreicht : LektionErgebnis()
}

object LektionAbgelehnt {
    const val STANDARDTEXT =
        "The server did not accept this lesson because another writer already stored one under this topic."

    /** Reine Entscheidung: Status und Antworttext -> Ergebnis. -1 = Netzfehler. */
    fun bewerte(code: Int, text: String?): LektionErgebnis = when (code) {
        200 -> LektionErgebnis.Gespeichert
        409 -> LektionErgebnis.Abgelehnt(abweisungText(text))
        else -> LektionErgebnis.NichtErreicht
    }

    /** Der Satz `error` aus der Antwort, sonst ein allgemeiner Satz. */
    fun abweisungText(text: String?): String = try {
        com.google.gson.JsonParser.parseString(text ?: "").asJsonObject
            .get("error")?.takeIf { it.isJsonPrimitive }?.asString?.trim()?.takeIf { it.isNotEmpty() }
            ?: STANDARDTEXT
    } catch (_: Exception) { STANDARDTEXT }
}
