package dev.cachly.brain

/**
 * Die API hat den Zugang abgelehnt. [grund] ist das Feld `reason` der Antwort
 * (api/internal/middleware/apikey_auth.go und kulanz.go), [kurz] steht in der
 * Statusleiste, [satz] sagt, was los ist und was als Naechstes hilft.
 *
 * Dieselbe Zuordnung wie in der VS-Code-Erweiterung (lib/schluesselHilfe.ts).
 */
data class Abweisung(val grund: String, val kurz: String, val satz: String)

object Abweisungen {
    private const val NEU_VERBINDEN = "Tools → Cachly Brain → Connect Brain gets you a new key."

    private val TEXTE: Map<String, Pair<String, String>> = mapOf(
        "unknown_key" to ("key not recognised" to "cachly does not know this API key. $NEU_VERBINDEN"),
        "revoked" to ("key removed" to "This API key was removed. $NEU_VERBINDEN"),
        "expired" to ("key expired" to "This API key has expired. $NEU_VERBINDEN"),
        "trial_claimed" to (
            "test Brain moved" to
                "This test Brain was moved into a cachly account. Sign in with that account: $NEU_VERBINDEN"
            ),
        "account_deleted" to ("account deleted" to "The account behind this API key was deleted. $NEU_VERBINDEN"),
        "instance_mismatch" to (
            "wrong Brain ID" to
                "Your API key works, but it belongs to a different Brain. Check the Instance ID in Settings → Tools → Cachly Brain."
            ),
        "too_many_failures" to (
            "sign-in paused" to "cachly paused sign-ins from this address after too many failed tries. $NEU_VERBINDEN"
            ),
        "trial_expired_read_only" to (
            "read only" to "The access of this key has ended. Reading still works, saving needs a new sign-in. $NEU_VERBINDEN"
            ),
        "scope_read_only" to (
            "read only" to "This key can only read. Saving needs a key with write access. $NEU_VERBINDEN"
            ),
    )

    /**
     * null = keine Absage des Zugangs (Netz, 404, 409, 5xx, Tempolimit).
     * 401 und 403 sind immer eine Absage; 402 nur mit bekanntem Grund (ohne ihn
     * ist es eine Tarifgrenze auf einem anderen Weg), 429 nur bei der Anmeldebremse.
     */
    fun lese(code: Int, text: String?): Abweisung? {
        if (code != 401 && code != 402 && code != 403 && code != 429) return null
        val grund = try {
            com.google.gson.JsonParser.parseString(text ?: "").asJsonObject
                .get("reason")?.takeIf { it.isJsonPrimitive }?.asString
        } catch (_: Exception) { null }
        if (code == 429 && grund != "too_many_failures") return null
        val treffer = TEXTE[grund]
        if (treffer != null) return Abweisung(grund!!, treffer.first, treffer.second)
        if (code == 402) return null
        return Abweisung("rejected", "sign in again", "cachly did not accept this API key (HTTP $code). $NEU_VERBINDEN")
    }
}
