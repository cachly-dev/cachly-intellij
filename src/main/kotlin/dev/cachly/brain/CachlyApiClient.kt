package dev.cachly.brain

import com.google.gson.Gson
import com.google.gson.annotations.SerializedName
import java.net.HttpURLConnection
import java.net.URI

data class TopLesson(
    val topic: String = "",
    val outcome: String = "",
    @SerializedName("recall_count") val recallCount: Int = 0,
    val severity: String? = null,
    @SerializedName("what_worked") val whatWorked: String = "",
    val ts: String? = null,
    val author: String? = null,
)

data class MemoryCrystal(
    val summary: String = "",
    @SerializedName("patterns_hit") val patternsHit: Int = 0,
    @SerializedName("created_at") val createdAt: String = "",
)

data class MemoryResponse(
    @SerializedName("lesson_count") val lessonCount: Int = 0,
    @SerializedName("context_count") val contextCount: Int = 0,
    val topics: List<String> = emptyList(),
    @SerializedName("top_lessons") val topLessons: List<TopLesson> = emptyList(),
    @SerializedName("last_session") val lastSession: Map<String, Any>? = null,
    @SerializedName("memory_used_bytes") val memoryUsedBytes: Long = 0,
    @SerializedName("memory_limit_bytes") val memoryLimitBytes: Long = 0,
    @SerializedName("memory_used_pct") val memoryUsedPct: Double = 0.0,
    @SerializedName("total_recall_count") val totalRecallCount: Long = 0,
    @SerializedName("recall_limit") val recallLimit: Int = -1,
    /**
     * Ein Satz vom Server an den Menschen hinter dieser Instanz.
     *
     * Den Kanal gibt es seit dem 13.08.2026, angezeigt hat ihn bis zum
     * 17.08. NUR der MCP-Server. Wer cachly ueber dieses Plugin benutzt und
     * nicht ueber einen Agenten, hat ihn nie gesehen — auch nicht die Warnung,
     * dass sein Schluessel nur in dieser IDE liegt.
     */
    val notice: String? = null,
    @SerializedName("iq_boost_pct") val iqBoostPct: Double = 0.0,
    @SerializedName("team_authors") val teamAuthors: List<String> = emptyList(),
    val crystal: MemoryCrystal? = null,
)

/**
 * Answer of POST /auth/instant-trial — the zero-click onboarding path.
 *
 * Field names verified against the live API on 2026-08-17: api_key,
 * instance_id, message, trial, trial_ends_at. The VS Code extension read
 * `expires_at` here for weeks, which silently disabled its whole
 * trial-expiry warning — so this type carries the name the server
 * actually sends.
 */
data class InstantTrialResponse(
    @SerializedName("api_key") val apiKey: String = "",
    @SerializedName("instance_id") val instanceId: String = "",
    val trial: Boolean = false,
    @SerializedName("trial_ends_at") val trialEndsAt: String? = null,
    val message: String? = null,
)

/**
 * Answer of POST /auth/device (RFC 8628 device authorization).
 *
 * Verified against the live API on 2026-08-17: device_code, user_code,
 * verification_uri, expires_in=600, interval=5.
 */
data class DeviceCodeResponse(
    @SerializedName("device_code") val deviceCode: String = "",
    @SerializedName("user_code") val userCode: String = "",
    @SerializedName("verification_uri") val verificationUri: String = "https://cachly.dev/device",
    @SerializedName("expires_in") val expiresIn: Int = 600,
    val interval: Int = 5,
)

/**
 * Answer of POST /auth/device/token.
 *
 * CAREFUL: while the user has not approved yet, this endpoint answers
 * HTTP 200 with {"error":"authorization_pending"} — not an HTTP error status.
 * Treating a non-200 as "still waiting" would therefore poll forever, and
 * treating any 200 as success would store an empty key.
 */
data class DeviceTokenResponse(
    @SerializedName("access_token") val accessToken: String? = null,
    @SerializedName("instance_id") val instanceId: String? = null,
    val error: String? = null,
)

data class InstanceResponse(
    val tier: String? = null,
    val status: String? = null,
)

data class InsightsResponse(
    @SerializedName("recalls_total") val recallsTotal: Long = 0,
    @SerializedName("reuse_pct") val reusePct: Double = 0.0,
    @SerializedName("ttfr_p50_sec") val ttfrP50Sec: Double = -1.0,
    @SerializedName("ttfr_p90_sec") val ttfrP90Sec: Double = -1.0,
)

data class BriefingWarning(
    val topic: String = "",
    val confidence: Double = 0.0,
    val severity: String = "info",
    val message: String = "",
    val fix: String = "",
    val outcome: String? = null,
    val author: String? = null,
    @SerializedName("learned_at") val learnedAt: String? = null,
    @SerializedName("matched_on") val matchedOn: List<String> = emptyList(),
)

data class BriefingResponse(
    @SerializedName("risk_level") val riskLevel: String = "low",
    val warnings: List<BriefingWarning> = emptyList(),
    @SerializedName("matched_lessons") val matchedLessons: Int = 0,
)

/** Antwort von POST /instances/:id/regelwissen. Leeres [markdown] = nichts zu sagen. */
data class RegelwissenAntwort(
    val markdown: String = "",
    val lektionen: Int = 0,
)

data class BrainHealth(
    val lessons: Int = 0,
    val contexts: Int = 0,
    val totalRecalls: Int = 0,
    val estimatedTokensSaved: Int = 0,
    val tier: String = "unknown",
    val status: String = "unreachable",
    val topLessons: List<TopLesson> = emptyList(),
    val topics: List<String> = emptyList(),
    val lastSession: String? = null,
    val memoryUsedBytes: Long = 0,
    val memoryLimitBytes: Long = 0,
    val memoryUsedPct: Double = 0.0,
    val iqBoostPct: Double = 0.0,
    val teamAuthors: List<String> = emptyList(),
    val crystal: MemoryCrystal? = null,
    /** Lessons locally queued offline (not yet synced to Brain). */
    val pendingLessons: Int = 0,
    /** -1 = unlimited (paid tier). */
    val recallLimit: Int = -1,
    /** ROI aggregates from /api/v1/insights — null if endpoint unavailable. */
    val insights: InsightsResponse? = null,
    /** True when the counts are the persisted last-good snapshot, not a fresh fetch. */
    val showingSnapshot: Boolean = false,
    /** Ein Satz vom Server — siehe MemoryResponse.notice. Leer = nichts anliegend. */
    val notice: String? = null,
    /** Gesetzt bei status "setup_needed": warum die API den Zugang ablehnt. */
    val abweisung: Abweisung? = null,
) {
    companion object {
        /** Average tokens saved per recall — reuses known solution instead of re-researching. */
        const val TOKENS_PER_RECALL = 1200
    }
}

object CachlyApiClient {

    /**
     * Sent on every request so the server can tell IntelliJ traffic apart from
     * VS Code and the CLI.
     *
     * Until 2026-08-17 this plugin sent no User-Agent at all. That is not
     * cosmetic: with 18 marketplace downloads and zero registrations, there was
     * no way to see from the server side whether the plugin ever called the API
     * — the one measurement that would have shown the missing onboarding
     * months earlier.
     *
     * Die Version kommt aus einer Datei, die der Bau schreibt
     * (`version.properties`, erzeugt von `versionsDateiSchreiben` in
     * build.gradle.kts aus `project.version`). Sie kann deshalb nicht von der
     * ausgelieferten Version abweichen — und sie fragt die Plattform nicht.
     *
     * ── Warum keine Plattform-Schnittstelle (JetBrains-Vorgang 9078085) ────
     *
     * Zwei Anlaeufe sind an genau dieser einen Zeile gescheitert, beide erst
     * beim Marktplatz, nicht im eigenen Bau:
     *
     *     0.8.0  PluginManagerCore.getPlugin(PluginId)      → internal
     *     0.8.1  PluginManager.getPluginByClass(Class)      → internal
     *
     * Der Verifier des Marktplatzes (Lauf 1.410, 03.09.2026, IntelliJ IDEA
     * 2026.3 EAP 263.3889.65) meldete beide Male dasselbe:
     *
     *     Compatible. 1 usage of internal API
     *
     * `./gradlew verifyPlugin` findet das NICHT: unser Bau prueft gegen 2024.1
     * und 2025.2, dort trug `getPluginByClass` nur `@Nullable`. Der Marktplatz
     * prueft gegen die naechste EAP. Ursache ist unser eigenes
     * `untilBuild = null` — wir behaupten Vertraeglichkeit ohne Obergrenze und
     * pruefen nur die untere Kante. Siehe .agent/JETBRAINS-ANTWORT-9078085.md.
     *
     * Die dritte oeffentliche Methode zu suchen waere der dritte Anlauf
     * derselben Wette: was heute oeffentlich ist, kann in der naechsten EAP
     * intern sein. Eine Datei aus dem eigenen Bau kann das nicht.
     */
    val USER_AGENT: String by lazy { "cachly-intellij/${gebauteVersion() ?: "dev"}" }

    /**
     * Liest `version=` aus der vom Bau erzeugten Datei. Gibt `null` zurueck,
     * wenn sie fehlt — dann steht "dev" im User-Agent, und kein Aufruf faellt
     * deshalb aus.
     */
    private fun gebauteVersion(): String? = try {
        CachlyApiClient::class.java
            .getResourceAsStream("/dev/cachly/brain/version.properties")
            ?.use { strom ->
                java.util.Properties().apply { load(strom) }.getProperty("version")
            }
            ?.trim()
            ?.takeIf { it.isNotEmpty() }
    } catch (_: Throwable) {
        null
    }

    private val gson = Gson()

    const val DEFAULT_API_URL = "https://api.cachly.dev"

    /**
     * Normalizes an API base URL (trims whitespace, strips trailing slashes, defaults blank to
     * [DEFAULT_API_URL]) and enforces HTTPS transport security.
     *
     * Plaintext `http://` is permitted ONLY for local loopback hosts (`localhost`, `127.0.0.1`,
     * `::1`) used in local development and tests. Returns `null` for malformed URLs or remote
     * `http://` URLs so credentials (`Authorization`, `X-Trial-Key`) are never sent in plaintext.
     */
    fun normalizeAndValidateApiUrl(raw: String?): String? {
        val candidate = (raw ?: "").trim().trimEnd('/').ifBlank { DEFAULT_API_URL }
        val uri = runCatching { URI(candidate) }.getOrNull() ?: return null
        val scheme = uri.scheme?.lowercase() ?: return null
        val host = uri.host?.lowercase()?.takeIf { it.isNotBlank() } ?: return null
        return when (scheme) {
            "https" -> candidate
            "http" -> if (isLoopbackHost(host)) candidate else null
            else -> null
        }
    }

    private fun isLoopbackHost(host: String): Boolean =
        host == "localhost" || host == "127.0.0.1" || host == "[::1]" || host == "::1"

    /** Returns true when [url] uses HTTPS (or loopback HTTP for local development/tests). */
    internal fun isAllowedUrl(url: String): Boolean = normalizeAndValidateApiUrl(url) != null

    /**
     * Configured API root without a trailing slash, falling back to [DEFAULT_API_URL] when blank.
     * Returns `null` if the configured URL is malformed or uses plaintext `http://` to a remote host.
     */
    fun apiBase(): String? = normalizeAndValidateApiUrl(CachlySettings.getInstance().state.apiUrl)

    fun fetchHealth(): BrainHealth {
        val settings = CachlySettings.getInstance().state
        if (settings.apiKey.isBlank() || settings.instanceId.isBlank()) {
            return BrainHealth(status = "not_configured")
        }
        // Ohne Einwilligung kein Aufruf — auch dieser erste nicht (GROW-035).
        if (!darfFunktion(settings)) return BrainHealth(status = "not_configured")

        val baseUrl = apiBase() ?: return applyColdStartGuard(BrainHealth(status = "unreachable"))
        val id = settings.instanceId

        // 1. Fetch instance info
        val (instCode, instText) = httpMitStatus("GET", "$baseUrl/api/v1/instances/$id", settings.apiKey, null)
        // Abgelehnt ist nicht offline: der Grund steht in der Antwort.
        Abweisungen.lese(instCode, instText)?.let {
            return BrainHealth(
                status = "setup_needed",
                abweisung = it,
                pendingLessons = OfflineLessonQueue.getInstance().pendingCount(),
            )
        }
        val instJson = instText.takeIf { instCode == 200 }
        // 404 mit angenommenem Schluessel: die Instanz gibt es nicht mehr (der Sofort-Test-
        // Abraeumer loescht leere, unbenutzte Test-Brains nach 14 Tagen). Kein Netzfehler,
        // und kein Schnappschuss: er zeigte sonst Zahlen eines Brains, das es nicht gibt.
        if (instCode == 404) return BrainHealth(status = "not_found")
        if (instJson == null) return applyColdStartGuard(BrainHealth(status = "unreachable"))
        val inst = runCatching { gson.fromJson(instJson, InstanceResponse::class.java) }.getOrNull()
            ?: return applyColdStartGuard(BrainHealth(status = "unreachable"))

        // 2. Fetch memory stats
        val memJson = httpGet("$baseUrl/api/v1/instances/$id/memory", settings.apiKey)
        val mem = if (memJson != null) {
            runCatching { gson.fromJson(memJson, MemoryResponse::class.java) }.getOrNull() ?: MemoryResponse()
        } else {
            MemoryResponse()
        }

        val totalRecalls = if (mem.totalRecallCount > 0) mem.totalRecallCount.toInt()
            else mem.topLessons.sumOf { it.recallCount }
        val lastSessionStr = mem.lastSession?.get("summary")?.toString()
            ?: mem.lastSession?.get("focus")?.toString()

        val pendingCount = OfflineLessonQueue.getInstance().pendingCount()

        // 3. Fetch tenant-level ROI insights (best-effort — null if unavailable)
        val insights = fetchInsights(baseUrl, settings.apiKey)

        return applyColdStartGuard(BrainHealth(
            lessons = mem.lessonCount,
            contexts = mem.contextCount,
            totalRecalls = totalRecalls,
            estimatedTokensSaved = totalRecalls * BrainHealth.TOKENS_PER_RECALL,
            tier = inst.tier ?: "unknown",
            status = if (inst.tier != null) "healthy" else "degraded",
            topLessons = mem.topLessons,
            topics = mem.topics,
            lastSession = lastSessionStr,
            memoryUsedBytes = mem.memoryUsedBytes,
            memoryLimitBytes = mem.memoryLimitBytes,
            memoryUsedPct = mem.memoryUsedPct,
            iqBoostPct = mem.iqBoostPct,
            teamAuthors = mem.teamAuthors,
            crystal = mem.crystal,
            pendingLessons = pendingCount,
            recallLimit = mem.recallLimit,
            insights = insights,
            notice = mem.notice?.takeIf { it.isNotBlank() },
        ))
    }

    /**
     * Cold-start guard: persist the last snapshot that carried data, and when a
     * fetch comes back empty-handed (network still down after a restart, the
     * instance still waking, transient zeroed stats) show that snapshot instead
     * of repainting real counters as 0. Mirrors the VS Code extension (0.12.2).
     */
    private fun applyColdStartGuard(health: BrainHealth): BrainHealth {
        val settings = CachlySettings.getInstance().state
        if (health.lessons > 0 || health.totalRecalls > 0) {
            settings.lastGoodLessons = health.lessons
            settings.lastGoodTotalRecalls = health.totalRecalls
            settings.lastGoodRecallLimit = health.recallLimit
            settings.lastGoodTokensSaved = health.estimatedTokensSaved
            return health
        }
        val snapshotHasData = settings.lastGoodLessons > 0 || settings.lastGoodTotalRecalls > 0
        if (!snapshotHasData) return health
        return health.copy(
            lessons = settings.lastGoodLessons,
            totalRecalls = settings.lastGoodTotalRecalls,
            recallLimit = settings.lastGoodRecallLimit,
            estimatedTokensSaved = settings.lastGoodTokensSaved,
            status = if (health.status == "unreachable") "unreachable" else "degraded",
            showingSnapshot = true,
        )
    }

    /** Fetches tenant-level ROI aggregates. Returns null on any error (best-effort). */
    fun fetchInsights(baseUrl: String, apiKey: String): InsightsResponse? {
        val validBase = normalizeAndValidateApiUrl(baseUrl) ?: return null
        val json = httpGet("$validBase/api/v1/insights", apiKey) ?: return null
        return try {
            gson.fromJson(json, InsightsResponse::class.java)
        } catch (_: Exception) { null }
    }

    /**
     * Sendet eine Lektion. Bei 409 (endgueltige Absage der API) wird NICHT in die Warteschlange gelegt;
     * bei allem anderen schon. Die Meldung an den Nutzer machen die Aufrufer ([zeigeAbgelehnt]).
     */
    fun saveLesson(topic: String, whatWorked: String): LektionErgebnis {
        val settings = CachlySettings.getInstance().state
        // Ohne Einwilligung darf weder gesendet noch still fuer spaeter eingereiht werden (GROW-035).
        if (!darfFunktion(settings)) return LektionErgebnis.NichtErreicht
        if (settings.apiKey.isBlank() || settings.instanceId.isBlank()) {
            // No credentials — queue offline for later sync
            OfflineLessonQueue.getInstance().enqueue(topic, whatWorked)
            return LektionErgebnis.NichtErreicht
        }
        val baseUrl = apiBase() ?: return LektionErgebnis.NichtErreicht
        val body = gson.toJson(mapOf(
            "topic" to topic,
            "outcome" to "success",
            "what_worked" to whatWorked,
            "source" to "intellij",
        ))
        val (code, text) = httpMitStatus("POST", "$baseUrl/api/v1/instances/${settings.instanceId}/learn", settings.apiKey, body)
        val ergebnis = LektionAbgelehnt.bewerte(code, text)
        when (ergebnis) {
            LektionErgebnis.NichtErreicht, is LektionErgebnis.Zurueckgewiesen ->
                // API unreachable or access rejected — keep it locally, it syncs once saving works again
                if (darfFunktion(settings)) OfflineLessonQueue.getInstance().enqueue(topic, whatWorked)
            LektionErgebnis.Gespeichert ->
                // Gleicher Name wie beim MCP-Server: Kohorte und Trichter zaehlen
                // JetBrains-Nutzer sonst nie als aktiv (11.10.2026: 12 neue Konten
                // ueber 0.8.3, 0 Ereignisse).
                trackEvent("learn_from_attempts")
            is LektionErgebnis.Abgelehnt -> Unit
        }
        return ergebnis
    }

    /** Zeigt den Absage-Text der API einmal als IDE-Benachrichtigung. */
    fun zeigeAbgelehnt(text: String, project: com.intellij.openapi.project.Project? = null) {
        com.intellij.notification.NotificationGroupManager.getInstance()
            .getNotificationGroup("Cachly Brain Ambient")
            ?.createNotification("Cachly Brain — lesson not saved", text, com.intellij.notification.NotificationType.WARNING)
            ?.notify(project)
    }

    /**
     * Attempts to upload all locally-queued lessons to the Brain.
     * Called by the status bar widget on each successful refresh cycle.
     * Lessons that fail to upload are re-queued for the next cycle.
     * Lessons the API refuses for good (409) are dropped, not re-queued; the user is told once per pass.
     */
    fun drainOfflineQueue() {
        val queue = OfflineLessonQueue.getInstance()
        if (queue.pendingCount() == 0) return
        val settings = CachlySettings.getInstance().state
        if (settings.apiKey.isBlank() || settings.instanceId.isBlank()) return
        if (!darfFunktion(settings)) return
        val baseUrl = apiBase() ?: return
        val pending = queue.drainSnapshot()
        val failed = mutableListOf<OfflineLessonQueue.PendingLesson>()
        val abgelehnt = mutableListOf<String>()
        for ((nr, lesson) in pending.withIndex()) {
            val body = gson.toJson(mapOf(
                "topic" to lesson.topic,
                "outcome" to "success",
                "what_worked" to lesson.whatWorked,
                "source" to lesson.source,
            ))
            val (code, text) = httpMitStatus("POST", "$baseUrl/api/v1/instances/${settings.instanceId}/learn", settings.apiKey, body)
            when (val e = LektionAbgelehnt.bewerte(code, text)) {
                LektionErgebnis.NichtErreicht -> failed.add(lesson)
                is LektionErgebnis.Abgelehnt -> abgelehnt.add(e.text)
                LektionErgebnis.Gespeichert -> Unit
                is LektionErgebnis.Zurueckgewiesen -> Unit
            }
            // Zugang abgelehnt: die uebrigen nicht ebenfalls abschicken, keine geht verloren.
            if (LektionAbgelehnt.bewerte(code, text) is LektionErgebnis.Zurueckgewiesen) {
                failed.addAll(pending.subList(nr, pending.size))
                break
            }
        }
        if (failed.isNotEmpty()) queue.requeue(failed)
        if (abgelehnt.isNotEmpty()) {
            val mehr = if (abgelehnt.size > 1) " (${abgelehnt.size} queued lessons were dropped.)" else ""
            zeigeAbgelehnt(abgelehnt.first() + mehr)
        }
    }

    /**
     * Per-file proactive briefing: asks the Brain whether it holds failure
     * patterns for a just-opened file. Null on any error or missing credentials
     * — the caller degrades silently (a briefing must never surface errors).
     */
    fun fetchBriefing(relPath: String): BriefingResponse? {
        val settings = CachlySettings.getInstance().state
        if (settings.apiKey.isBlank() || settings.instanceId.isBlank()) return null
        // Der Pfad der Datei verlaesst die IDE nur mit Einwilligung (GROW-035).
        if (!darfFunktion(settings)) return null
        val baseUrl = apiBase() ?: return null
        val body = gson.toJson(mapOf("event_type" to "file_open", "context" to relPath))
        val json = httpPost(
            "$baseUrl/api/v1/instances/${settings.instanceId}/briefing",
            settings.apiKey,
            body,
        ) ?: return null
        return try {
            gson.fromJson(json, BriefingResponse::class.java)
        } catch (_: Exception) { null }
    }

    /**
     * Der Regelblock fuer `.aiassistant/rules/cachly-wissen.md` (siehe [Regelwissen]).
     * [dateien]: offene Dateien relativ zum Projekt — ihre Lektionen ruecken nach vorn.
     * Null, wenn nicht verbunden, ohne Einwilligung oder bei Netzfehler.
     */
    fun fetchRegelwissen(dateien: List<String>): RegelwissenAntwort? {
        val settings = CachlySettings.getInstance().state
        if (settings.apiKey.isBlank() || settings.instanceId.isBlank()) return null
        // Die Pfade verlassen die IDE nur mit Einwilligung (GROW-035).
        if (!darfFunktion(settings)) return null
        val baseUrl = apiBase() ?: return null
        val body = gson.toJson(mapOf("dateien" to dateien))
        val json = httpPost(
            "$baseUrl/api/v1/instances/${settings.instanceId}/regelwissen",
            settings.apiKey,
            body,
        ) ?: return null
        return try {
            gson.fromJson(json, RegelwissenAntwort::class.java)
        } catch (_: Exception) { null }
    }

    /**
     * Fire-and-forget anonymous usage ping (same endpoint the VS Code extension
     * and MCP server use). Must be called off the EDT; never throws.
     *
     * Der Rumpf enthaelt genau das, was die Einwilligung nennt (EinwilligungDialog):
     * Ereignisname, Fassung, Instanz-ID. Ein Grund-Feld gehoert darum nicht hinein.
     * Gibt true zurueck, wenn die API das Ereignis angenommen hat.
     */
    fun trackEvent(event: String): Boolean {
        val settings = CachlySettings.getInstance().state
        // Die Statistik ist eine eigene Frage, standardmaessig AUS (GROW-035).
        if (!darfStatistik(settings)) return false
        val baseUrl = apiBase() ?: return false
        val body = gson.toJson(mapOf(
            "event" to event,
            "editor" to "intellij",
            "source" to "intellij",
            // Ohne Fassung liess sich nicht sagen, welche Plugin-Version ein
            // Ereignis schickt (mcp_events.version war bei intellij immer leer).
            "version" to (gebauteVersion() ?: "dev"),
            "instance_id" to settings.instanceId,
        ))
        return try {
            val conn = URI("$baseUrl/api/v1/telemetry/mcp").toURL().openConnection() as HttpURLConnection
            conn.requestMethod = "POST"
            conn.connectTimeout = 3000
            conn.readTimeout = 3000
            conn.doOutput = true
            conn.setRequestProperty("Content-Type", "application/json")
            conn.setRequestProperty("User-Agent", USER_AGENT)
            // Der Schluessel reist nur im Kopf, nie im Rumpf; ohne Schluessel kein Kopf.
            if (settings.apiKey.isNotBlank()) conn.setRequestProperty("Authorization", "Bearer ${settings.apiKey.trim()}")
            conn.outputStream.bufferedWriter().use { it.write(body) }
            conn.responseCode in 200..299 // drain — telemetry must never break UX
        } catch (_: Exception) { false }
    }

    private fun httpGet(url: String, apiKey: String): String? {
        if (!funktionJetzt() || !isAllowedUrl(url)) return null
        return try {
            val conn = URI(url).toURL().openConnection() as HttpURLConnection
            conn.connectTimeout = 5000
            conn.readTimeout = 5000
            conn.setRequestProperty("Authorization", "Bearer $apiKey")
            conn.setRequestProperty("Accept", "application/json")
            conn.setRequestProperty("User-Agent", USER_AGENT)
            if (conn.responseCode == 200) {
                conn.inputStream.bufferedReader().readText()
            } else null
        } catch (_: Exception) { null }
    }

    /**
     * Fetches a trial Brain without asking the user for anything.
     *
     * WHY THIS EXISTS (measured 2026-08-17): the plugin had 18 marketplace
     * downloads and produced zero registrations. It offered exactly one way
     * in — an empty API-key field in the settings dialog — and on first start
     * without a key it fetched health, saw "not healthy" and returned in
     * silence. Nothing asked the user to sign up, and nothing showed them
     * where. The VS Code extension has had this endpoint wired for weeks;
     * this plugin never did.
     *
     * Returns null on any failure. A failed onboarding attempt must never
     * throw into IDE startup.
     */
    fun requestInstantTrial(): InstantTrialResponse? {
        val base = apiBase() ?: return null
        val raw = httpPostAnon("$base/auth/instant-trial", "{}") ?: return null
        return try {
            val parsed = gson.fromJson(raw, InstantTrialResponse::class.java)
            if (parsed?.apiKey.isNullOrBlank()) null else parsed
        } catch (_: Exception) { null }
    }

    /**
     * Anonymous POST that returns HTTP status and response body for both 2xx and 4xx/5xx
     * (reading `errorStream` when status >= 400, matching `TestBrainUebernahme.sende`).
     */
    private fun httpPostAnonMitStatus(url: String, body: String): Pair<Int, String?> {
        if (!funktionJetzt() || !isAllowedUrl(url)) return -1 to null
        return try {
            val conn = URI(url).toURL().openConnection() as HttpURLConnection
            conn.requestMethod = "POST"
            conn.connectTimeout = 8000
            conn.readTimeout = 8000
            conn.doOutput = true
            conn.setRequestProperty("Content-Type", "application/json")
            conn.setRequestProperty("Accept", "application/json")
            conn.setRequestProperty("User-Agent", USER_AGENT)
            conn.outputStream.bufferedWriter().use { it.write(body) }
            val code = conn.responseCode
            val strom = if (code < 400) conn.inputStream else conn.errorStream
            code to strom?.bufferedReader()?.use { it.readText() }
        } catch (_: Exception) { -1 to null }
    }

    /**
     * POST without credentials. Onboarding happens BEFORE a key exists, so the
     * authenticated helper below cannot be reused: it would send
     * "Authorization: Bearer " and the API would reject it.
     *
     * Accepts 200 and 201 — the trial endpoint answers 201 Created, and
     * checking only for 200 would have made this silently useless.
     */
    private fun httpPostAnon(url: String, body: String): String? {
        val (code, text) = httpPostAnonMitStatus(url, body)
        return if (code in 200..201) text else null
    }

    /** Starts the device flow. Returns null if the endpoint is unreachable. */
    fun requestDeviceCode(): DeviceCodeResponse? {
        val base = apiBase() ?: return null
        val raw = httpPostAnon("$base/auth/device", "{}") ?: return null
        return try {
            val parsed = gson.fromJson(raw, DeviceCodeResponse::class.java)
            if (parsed?.deviceCode.isNullOrBlank() || parsed?.userCode.isNullOrBlank()) null else parsed
        } catch (_: Exception) { null }
    }

    /**
     * Asks once whether the user has approved the device code yet.
     *
     * Reads both 200..201 and 4xx error bodies (e.g. HTTP 400 `{"error":"expired_token"}`
     * or HTTP 403 `{"error":"access_denied"}`) so terminal errors break polling immediately
     * instead of polling until the deadline.
     *
     * Returns null when the answer could not be read at all (network glitch or 5xx) —
     * the caller keeps waiting. A parsed answer with error="authorization_pending"
     * is a normal "not yet", NOT a failure.
     */
    fun pollDeviceToken(deviceCode: String): DeviceTokenResponse? {
        val base = apiBase() ?: return null
        val body = gson.toJson(mapOf("device_code" to deviceCode))
        val (code, raw) = httpPostAnonMitStatus("$base/auth/device/token", body)
        if (code !in 200..201 && code !in 400..499) return null
        val text = raw?.takeIf { it.isNotBlank() } ?: return null
        return runCatching { gson.fromJson(text, DeviceTokenResponse::class.java) }.getOrNull()
    }

    /**
     * Holt die Instanz-ID nach, wenn ein Schluessel da ist, aber keine Instanz.
     *
     * WARUM: Ohne Instanz-ID macht dieses Plugin KEINEN einzigen Aufruf.
     * fetchHealth und fetchBriefing kehren dann vor dem Netz um, die
     * Statusleiste zeigt fuer immer "not configured", und needsKey() sagt
     * "verbunden", weil es nur auf den Schluessel schaut. /auth/instant-trial
     * liefert die ID leer, wenn das Anlegen der Instanz scheitert ("Extension
     * will retry AutoProvision later via /api/v1/instances/auto",
     * api/internal/handler/instant_trial_handler.go). Die VS-Code-Erweiterung
     * holt sie dort nach (sdk/vscode/src/extension.ts, silentAutoSetup,
     * Schritt 4); dieses Plugin tat es nie.
     *
     * Gibt true zurueck, wenn danach eine ID gespeichert ist. Muss abseits des
     * EDT laufen.
     */
    fun ensureInstanceId(): Boolean {
        val settings = CachlySettings.getInstance().state
        if (settings.instanceId.isNotBlank()) return true
        if (settings.apiKey.isBlank()) return false
        val base = apiBase() ?: return false
        val raw = httpPostAccepting(
            "$base/api/v1/instances/auto",
            settings.apiKey,
            "{}",
        ) ?: return false
        val id = parseAutoInstanceId(raw) ?: return false
        settings.instanceId = id
        return true
    }

    /**
     * Liest die Instanz-ID aus der Antwort von POST /api/v1/instances/auto.
     *
     * Der Server antwortet in ZWEI Formen (api/internal/handler/instance_handler.go,
     * AutoProvision):
     *
     *     200  {"instance": {"id": "<uuid>", ...}, "created": false}
     *     201  {"instance_id": "<uuid>", "status": "...", "created": true}
     *
     * Wer nur eine Form liest, bekommt beim jeweils anderen Fall still nichts.
     */
    internal fun parseAutoInstanceId(json: String): String? = try {
        val obj = com.google.gson.JsonParser.parseString(json).asJsonObject
        val nested = obj.get("instance")?.takeIf { it.isJsonObject }?.asJsonObject
            ?.get("id")?.takeIf { it.isJsonPrimitive }?.asString
        val flat = obj.get("instance_id")?.takeIf { it.isJsonPrimitive }?.asString
        (nested ?: flat)?.trim()?.takeIf { it.isNotEmpty() }
    } catch (_: Exception) {
        null
    }

    /** HTTP-Status von GET /instances/<id>; -1 = Netzfehler oder keine Einwilligung. */
    fun instanzStatus(instanceId: String): Int {
        val base = apiBase() ?: return -1
        return httpGetMitStatus("$base/api/v1/instances/$instanceId", CachlySettings.getInstance().state.apiKey).first
    }

    /** Antwort von GET /instances/<id> fuer [InstanzVerlust]: [status] (-1 = Netz) und, bei 404, das Feld `grund`. */
    data class InstanzAbfrage(val status: Int, val grund: String?)

    /**
     * Wie [instanzStatus], liest aber bei 404 zusaetzlich `grund` aus der Antwort. Die API nennt ihn nur,
     * wenn der Abraeumer das Brain DIESES Kontos geloescht hat ("leer_abgeraeumt"); sonst fehlt das Feld.
     */
    fun instanzAbfrage(instanceId: String): InstanzAbfrage {
        val base = apiBase() ?: return InstanzAbfrage(-1, null)
        val (code, text) = httpMitStatus("GET", "$base/api/v1/instances/$instanceId",
            CachlySettings.getInstance().state.apiKey, null)
        return InstanzAbfrage(code, if (code == 404) grundAusAntwort(text) else null)
    }

    /** Das Feld `grund` einer Fehlerantwort, sonst null. */
    internal fun grundAusAntwort(text: String?): String? = try {
        com.google.gson.JsonParser.parseString(text ?: "").asJsonObject
            .get("grund")?.takeIf { it.isJsonPrimitive }?.asString?.takeIf { it.isNotBlank() }
    } catch (_: Exception) { null }

    /** Antwort von POST /instances/auto fuer [InstanzVerlust]. */
    sealed class AutoErgebnis {
        /** [neu] = der Server hat angelegt (201); false = er gab ein vorhandenes Brain zurueck (200). */
        data class Id(val id: String, val neu: Boolean) : AutoErgebnis()
        /** [code] -1 = Netzfehler; [grund] = "error"/"reason" aus der Antwort, falls lesbar. */
        data class Fehler(val code: Int, val grund: String?) : AutoErgebnis()
    }

    fun requestAutoInstance(): AutoErgebnis {
        val base = apiBase() ?: return AutoErgebnis.Fehler(-1, null)
        val (code, text) = httpMitStatus("POST", "$base/api/v1/instances/auto",
            CachlySettings.getInstance().state.apiKey, "{}")
        if (code in 200..201 && text != null) {
            val id = parseAutoInstanceId(text)
            if (id != null) return AutoErgebnis.Id(id, neu = code == 201)
        }
        val grund = try {
            val o = com.google.gson.JsonParser.parseString(text ?: "").asJsonObject
            (o.get("reason") ?: o.get("error"))?.takeIf { it.isJsonPrimitive }?.asString
        } catch (_: Exception) { null }
        return AutoErgebnis.Fehler(if (code in 200..201) 502 else code, grund)
    }

    private fun httpGetMitStatus(url: String, apiKey: String): Pair<Int, String?> =
        httpMitStatus("GET", url, apiKey, null).let { (code, text) -> code to (if (code == 200) text else null) }

    /** Status und Text (auch bei Fehlerstatus). -1 = Netzfehler oder keine Einwilligung. */
    private fun httpMitStatus(method: String, url: String, apiKey: String, body: String?): Pair<Int, String?> {
        if (!funktionJetzt() || !isAllowedUrl(url)) return -1 to null
        return try {
            val conn = URI(url).toURL().openConnection() as HttpURLConnection
            conn.requestMethod = method
            conn.connectTimeout = 5000
            conn.readTimeout = 5000
            conn.setRequestProperty("Authorization", "Bearer $apiKey")
            conn.setRequestProperty("Accept", "application/json")
            conn.setRequestProperty("User-Agent", USER_AGENT)
            if (body != null) {
                conn.doOutput = true
                conn.setRequestProperty("Content-Type", "application/json")
                conn.outputStream.bufferedWriter().use { it.write(body) }
            }
            val code = conn.responseCode
            val strom = if (code < 400) conn.inputStream else conn.errorStream
            code to strom?.bufferedReader()?.use { it.readText() }
        } catch (_: Exception) { -1 to null }
    }

    private fun httpPost(url: String, apiKey: String, body: String): String? =
        httpPostAccepting(url, apiKey, body, okCodes = 200..200)

    /**
     * POST mit Schluessel. [okCodes] ist ausdruecklich, weil /instances/auto
     * beim Neuanlegen 201 antwortet — eine Pruefung nur auf 200 haette genau
     * den Fall verworfen, fuer den der Aufruf da ist.
     */
    private fun httpPostAccepting(
        url: String,
        apiKey: String,
        body: String,
        okCodes: IntRange = 200..201,
    ): String? {
        if (!funktionJetzt() || !isAllowedUrl(url)) return null
        return try {
            val conn = URI(url).toURL().openConnection() as HttpURLConnection
            conn.requestMethod = "POST"
            conn.connectTimeout = 5000
            conn.readTimeout = 5000
            conn.doOutput = true
            conn.setRequestProperty("Authorization", "Bearer $apiKey")
            conn.setRequestProperty("Content-Type", "application/json")
            conn.setRequestProperty("Accept", "application/json")
            conn.setRequestProperty("User-Agent", USER_AGENT)
            conn.outputStream.bufferedWriter().use { it.write(body) }
            if (conn.responseCode in okCodes) conn.inputStream.bufferedReader().readText() else null
        } catch (_: Exception) { null }
    }
}
