package dev.cachly.brain

import com.intellij.openapi.actionSystem.AnAction
import com.intellij.openapi.actionSystem.AnActionEvent
import com.intellij.openapi.progress.ProgressIndicator
import com.intellij.openapi.progress.Task
import com.intellij.openapi.ui.Messages
import java.net.HttpURLConnection
import java.net.URI

/**
 * "Run Brain Doctor" — runs a set of ✓/✗ diagnostics against the configured
 * Brain and shows the results, mirroring the VS Code extension's Brain Doctor.
 * Helps users self-diagnose missing keys, wrong instance IDs, and connectivity.
 */
class BrainDoctorAction : AnAction() {

    private val apiKeyRegex = Regex("^cky_(live|trial|test)_[A-Za-z0-9]+$")
    private val uuidRegex = Regex("^[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}$")

    override fun actionPerformed(e: AnActionEvent) {
        val project = e.project ?: return
        // Ausdrueckliche Aktion: Sie sendet Anfragen an api.cachly.dev, also fragt sie
        // zuerst, falls noch nicht beantwortet, und sendet nur bei einem Ja (GROW-035).
        if (!EinwilligungFrage.fuerAktion(project)) return

        object : Task.Backgroundable(project, "Running Cachly Brain Doctor", false) {
            override fun run(indicator: ProgressIndicator) {
                val s = CachlySettings.getInstance().state
                val lines = mutableListOf<String>()
                var allOk = true
                var instanz404 = false
                fun check(ok: Boolean, label: String, detail: String = "") {
                    if (!ok) allOk = false
                    lines.add("${if (ok) "✓" else "✗"} $label${if (detail.isNotEmpty()) " — $detail" else ""}")
                }

                val baseUrl = CachlyApiClient.apiBase()
                val rawDisplay = s.apiUrl.trim().ifBlank { CachlyApiClient.DEFAULT_API_URL }
                check(
                    baseUrl != null,
                    "API URL",
                    baseUrl ?: "$rawDisplay (must use https://, or http://localhost for local dev)",
                )

                val keyPresent = s.apiKey.isNotBlank()
                check(keyPresent, "API key present")
                if (keyPresent) check(apiKeyRegex.matches(s.apiKey), "API key format", "expected cky_live_… / cky_trial_… / cky_test_…")

                val idPresent = s.instanceId.isNotBlank()
                check(idPresent, "Instance ID present")
                if (idPresent) check(uuidRegex.matches(s.instanceId), "Instance ID format", "expected a UUID")

                if (baseUrl != null && keyPresent && idPresent) {
                    val instStatus = httpStatus("$baseUrl/api/v1/instances/${s.instanceId}", s.apiKey)
                    when (instStatus) {
                        200 -> check(true, "Instance reachable")
                        401, 403 -> check(
                            false, "Instance reachable",
                            CachlyApiClient.fetchHealth().abweisung?.satz ?: "auth rejected ($instStatus): check API key / setup",
                        )
                        404 -> {
                            instanz404 = true
                            check(false, "Instance reachable", InstanzVerlust.doctorGrund(s.apiKey))
                        }
                        -1 -> check(false, "Instance reachable", "network error — Brain unreachable")
                        else -> check(false, "Instance reachable", "HTTP $instStatus")
                    }
                    val memStatus = httpStatus("$baseUrl/api/v1/instances/${s.instanceId}/memory", s.apiKey)
                    check(memStatus == 200, "Memory readable", if (memStatus == 200) "" else "HTTP $memStatus")
                }

                // 03.11.2026 (jetbrains-brain-doctor-passes-without-ai-side): die KI-Seite pruefen.
                // Fehlt dort etwas, ist das ein Hinweis, kein Fehler: der Schluessel selbst ist in Ordnung.
                val ki = KiSeitenPruefung.pruefe(project.basePath, s.apiKey)
                val hinweise = ki.map { "! ${it}" }
                lines.addAll(hinweise)

                val header = when {
                    !allOk -> "🧠 Brain Doctor — problems found"
                    hinweise.isEmpty() -> "🧠 Brain Doctor — plugin and AI side OK"
                    else -> "🧠 Brain Doctor — plugin to Brain OK, AI side incomplete"
                }
                val nurHinweise = allOk && hinweise.isNotEmpty()
                javax.swing.SwingUtilities.invokeLater {
                    if (project.isDisposed) return@invokeLater
                    if (allOk && !nurHinweise) Messages.showInfoMessage(project, lines.joinToString("\n"), header)
                    else if (nurHinweise) Messages.showWarningDialog(
                        project,
                        lines.joinToString("\n") + "\n\nRun Tools → Set Up AI Files to fix the AI side.",
                        header,
                    )
                    else {
                        val choice = Messages.showDialog(
                            project,
                            lines.joinToString("\n") + if (instanz404) "\n\nTools → Connect Brain connects to a Brain again."
                                else "\n\nFix your API key / instance ID in Settings → Tools → Cachly Brain.",
                            header,
                            arrayOf("Open Settings", "Close"),
                            0,
                            Messages.getWarningIcon(),
                        )
                        if (choice == 0) {
                            com.intellij.openapi.options.ShowSettingsUtil.getInstance()
                                .showSettingsDialog(project, "Cachly Brain")
                        }
                    }
                }
            }
        }.queue()
    }

    /** Returns the HTTP status code, or -1 on a network-level error. */
    private fun httpStatus(url: String, apiKey: String): Int {
        if (!funktionJetzt() || !CachlyApiClient.isAllowedUrl(url)) return -1
        return try {
            val conn = URI(url).toURL().openConnection() as HttpURLConnection
            conn.connectTimeout = 5000
            conn.readTimeout = 5000
            conn.setRequestProperty("Authorization", "Bearer $apiKey")
            conn.setRequestProperty("Accept", "application/json")
            val code = conn.responseCode
            conn.disconnect()
            code
        } catch (_: Exception) { -1 }
    }
}
