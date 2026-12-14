package dev.cachly.brain

/**
 * Was das Plugin nach dem Sofort-Test mit einem Klick anbietet: die KI koppeln
 * und das Brain in ein Konto holen. Gezeigt in der Meldung nach dem ersten Start
 * (CachlyOnboarding) und als Streifen in der Seitenleiste (CachlyToolWindowFactory).
 *
 * WARUM (14.12.2026): Die Anbindung an AI Assistant stand nur in einer eigenen,
 * zweiten Meldung und im Menue Tools. Wer die Meldung wegklickte, fand den Weg
 * nicht mehr.
 *
 * Reine Auswahl ohne IDE und ohne Datei- oder Netzzugriff, damit sie testbar ist.
 */
internal object NaechsterSchritt {

    enum class Art { VERBINDEN, KOPIEREN_UND_OEFFNEN, NUR_KOPIEREN }

    enum class Knopf { KI, KONTO, DATEIEN, ANLEITUNG }

    data class KiAktion(val beschriftung: String, val art: Art)

    data class Angebot(val ki: KiAktion?, val konto: Boolean)

    data class Lage(
        val apiKey: String,
        val instanceId: String,
        val aiAssistantAktiv: Boolean,
        val liestGlobaleDatei: Boolean,
        /** cachly steht in der Datei, die AI Assistant liest (ab 2025.3). */
        val eingetragen: Boolean = false,
        val aiAssistantKopiert: Boolean = false,
        val mcpKopiert: Boolean = false,
        val quietMode: Boolean = false,
        val kiHinweisAus: Boolean = false,
        val kontoBannerAus: Boolean = false,
    )

    fun angebot(l: Lage): Angebot {
        if (l.apiKey.isBlank() || l.instanceId.isBlank() || l.quietMode) return Angebot(null, false)
        val ki = if (l.kiHinweisAus) null else kiAktion(l)
        // Nur Sofort-Test-Schluessel haben noch kein Konto hinter sich.
        val konto = !l.kontoBannerAus && TestBrainUebernahme.istTestSchluessel(l.apiKey)
        return Angebot(ki, konto)
    }

    private fun kiAktion(l: Lage): KiAktion? = when {
        !l.aiAssistantAktiv ->
            if (l.mcpKopiert) null else KiAktion("Copy MCP config", Art.NUR_KOPIEREN)
        l.liestGlobaleDatei ->
            if (l.eingetragen) null else KiAktion("Connect AI Assistant", Art.VERBINDEN)
        // Vor 2025.3 sieht das Plugin nicht, ob eingefuegt wurde: einmal kopiert reicht.
        else ->
            if (l.aiAssistantKopiert) null else KiAktion("Copy MCP config", Art.KOPIEREN_UND_OEFFNEN)
    }

    /**
     * Reihenfolge der Knoepfe in der Meldung nach dem Test. Die IDE zeigt die
     * ersten beiden offen und den Rest hinter einem Menue.
     */
    fun meldungsKnoepfe(l: Lage): List<Knopf> {
        val a = angebot(l)
        return listOfNotNull(
            Knopf.KI.takeIf { a.ki != null },
            Knopf.KONTO.takeIf { a.konto },
            Knopf.DATEIEN,
            Knopf.ANLEITUNG,
        )
    }
}
