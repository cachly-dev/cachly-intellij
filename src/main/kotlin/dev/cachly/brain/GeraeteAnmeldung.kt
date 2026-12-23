package dev.cachly.brain

/**
 * Die Schritte vom Klick auf "Connect" bis zur ersten Antwort des Brains, ohne
 * Oberflaeche. Fenster, Browser und Meldungen stehen in CachlyOnboarding; hier
 * steht, was sich gegen einen lokalen Server pruefen laesst (EinrichtungE2eTest).
 *
 * WARUM die Ereignisse (23.12.2026): Im Morgenbericht stand "intellij: 0 -> 0 ->
 * 11". Das Plugin hatte die Anmeldung nie gemeldet, weder Beginn noch Ende noch
 * Abbruch, und den ersten Aufruf dafuer bei jedem Oeffnen eines Projekts. Gleiche
 * Namen wie MCP-Server und VS Code, damit der Trichter sie mitzaehlt. Alles geht
 * durch [CachlyApiClient.trackEvent], also nur mit der Statistik-Einwilligung.
 */
object GeraeteAnmeldung {

    sealed class Ausgang {
        /** Schluessel ist gespeichert. */
        object Verbunden : Ausgang()
        /** Der Mensch hat abgebrochen oder das Projekt geschlossen: nichts sagen. */
        object Abgebrochen : Ausgang()
        /** [grund]: "timeout", "expired_token" oder "access_denied". */
        data class Gescheitert(val grund: String) : Ausgang()
    }

    /** Holt den Geraete-Code. null: Anmeldedienst nicht erreichbar. */
    fun beginne(): DeviceCodeResponse? {
        CachlyApiClient.trackEvent("setup_started")
        val code = CachlyApiClient.requestDeviceCode()
        if (code == null) CachlyApiClient.trackEvent("device_flow_failed")
        else CachlyApiClient.trackEvent("device_flow_started")
        return code
    }

    /**
     * Fragt bis zur Freigabe, zur Absage oder zum Ablauf der Frist.
     *
     * Es zaehlt der Rumpf, nicht der HTTP-Status: solange die Freigabe aussteht,
     * antwortet die API mit 200 und {"error":"authorization_pending"}.
     * [schlafe] gibt false zurueck, wenn der Thread unterbrochen wurde.
     */
    fun warte(
        code: DeviceCodeResponse,
        abgebrochen: () -> Boolean,
        schlafe: (Long) -> Boolean = ::schlafen,
    ): Ausgang {
        var abstandMs = (if (code.interval > 0) code.interval else 5) * 1000L
        val frist = System.currentTimeMillis() + (if (code.expiresIn > 0) code.expiresIn else 600) * 1000L
        while (System.currentTimeMillis() < frist) {
            if (abgebrochen() || !schlafe(abstandMs) || abgebrochen()) return abbruch()
            val antwort = CachlyApiClient.pollDeviceToken(code.deviceCode)
            val token = antwort?.accessToken
            if (!token.isNullOrBlank()) {
                speichere(token, antwort.instanceId)
                CachlyApiClient.trackEvent("device_flow_completed")
                return Ausgang.Verbunden
            }
            when (antwort?.error) {
                "slow_down" -> abstandMs += 5_000L
                "expired_token", "access_denied" -> return gescheitert(antwort.error)
                // "authorization_pending" und eine unlesbare Antwort heissen beide: weiter warten.
                else -> Unit
            }
        }
        return gescheitert("timeout")
    }

    private fun abbruch(): Ausgang {
        CachlyApiClient.trackEvent("device_flow_failed")
        return Ausgang.Abgebrochen
    }

    private fun gescheitert(grund: String): Ausgang {
        CachlyApiClient.trackEvent("device_flow_failed")
        return Ausgang.Gescheitert(grund)
    }

    private fun speichere(token: String, instanceId: String?) {
        val state = CachlySettings.getInstance().state
        state.apiKey = token
        // /auth/device/token answers {access_token, token_type} and NO instance id
        // (api/internal/handler/device_auth_handler.go). Keeping the old id would
        // point the new account's key at the trial's instance; clearing it lets
        // ersterKontakt fetch the right one.
        state.instanceId = instanceId?.takeIf { it.isNotBlank() } ?: ""
        state.trialEndsAt = ""
        state.onboardingAttempts = 0
        CachlySettings.getInstance().schluesselSichern()
    }

    /**
     * Die erste echte Anfrage mit einem frisch gespeicherten Schluessel: Instanz
     * holen, dann die Gesundheitsabfrage. null, wenn dem Schluessel keine Instanz
     * zugeordnet werden konnte. Warum sofort: siehe CachlyOnboarding.firstContact.
     */
    fun ersterKontakt(): BrainHealth? {
        if (!CachlyApiClient.ensureInstanceId()) {
            CachlyApiClient.trackEvent("auto_provision_failed")
            return null
        }
        val health = CachlyApiClient.fetchHealth()
        if (erreicht(health)) CachlyApiClient.trackEvent("setup_completed")
        meldeErstenAufruf(health)
        return health
    }

    fun erreicht(health: BrainHealth?): Boolean =
        health != null && health.status !in setOf("unreachable", "not_configured", "not_found", "setup_needed")

    /**
     * first_call_success, hoechstens EINMAL je Installation und nur, wenn das Brain
     * wirklich geantwortet hat. Der Merker steht erst nach dem Versand: ohne
     * Statistik-Einwilligung oder ohne Netz bleibt er frei und kommt spaeter dran.
     */
    @Synchronized
    fun meldeErstenAufruf(health: BrainHealth) {
        val state = CachlySettings.getInstance().state
        if (state.ersterAufrufGemeldet || health.status != "healthy") return
        if (CachlyApiClient.trackEvent("first_call_success")) state.ersterAufrufGemeldet = true
    }

    private fun schlafen(ms: Long): Boolean = try {
        Thread.sleep(ms)
        true
    } catch (_: InterruptedException) {
        false
    }
}
