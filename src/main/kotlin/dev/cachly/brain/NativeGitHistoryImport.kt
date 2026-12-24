package dev.cachly.brain

import com.intellij.notification.NotificationGroupManager
import com.intellij.notification.NotificationType
import com.intellij.openapi.actionSystem.AnAction
import com.intellij.openapi.actionSystem.AnActionEvent
import com.intellij.openapi.progress.ProgressIndicator
import com.intellij.openapi.progress.Task
import com.intellij.openapi.project.Project
import java.io.File
import java.util.concurrent.TimeUnit

/**
 * Pure-Kotlin Git history lesson extractor (Wave 2).
 * Works on pure Java/Kotlin/Go/Rust JetBrains machines WITHOUT requiring Node.js or npx.
 */
object NativeGitHistoryImport {

    data class CandidateLesson(
        val topic: String,
        val whatWorked: String,
        val filePaths: List<String>,
        val author: String,
    )

    private val SIGNAL_RE = Regex(
        """^(fix|hotfix|bugfix|revert|perf|security|workaround)\b|\b(fixed|workaround|prevent|avoid|never|race condition|deadlock|memory leak|timeout)\b""",
        RegexOption.IGNORE_CASE,
    )
    private val NOISE_RE = Regex(
        """^(merge |bump |chore\(deps\)|style:|format|wip\b|initial commit)""",
        RegexOption.IGNORE_CASE,
    )

    fun parseGitLog(raw: String, maxLessons: Int = 20): List<CandidateLesson> {
        val out = mutableListOf<CandidateLesson>()
        val seenTopics = mutableSetOf<String>()

        val blocks = raw.split("===COMMIT===").map { it.trim() }.filter { it.isNotEmpty() }
        for (block in blocks) {
            if (out.size >= maxLessons) break
            val lines = block.lines()
            if (lines.isEmpty()) continue
            val header = lines[0].split("||")
            if (header.size < 3) continue
            val sha = header[0].trim().take(7)
            val author = header[1].trim()
            val subject = header[2].trim()

            if (subject.length < 12) continue
            if (NOISE_RE.containsMatchIn(subject)) continue
            if (!SIGNAL_RE.containsMatchIn(subject)) continue

            val files = lines.drop(1)
                .map { it.trim() }
                .filter { it.isNotEmpty() && !it.startsWith(".") }
                .distinct()
                .take(5)

            val slug = slugify(subject)
            val prefix = when {
                subject.lowercase().startsWith("revert") -> "revert"
                subject.lowercase().contains("deploy") || subject.lowercase().contains("ci") -> "deploy"
                subject.lowercase().contains("auth") || subject.lowercase().contains("security") -> "security"
                else -> "fix"
            }
            val topic = "$prefix:$slug"
            if (!seenTopics.add(topic)) continue

            val fileHint = if (files.isNotEmpty()) " (files: ${files.joinToString(", ")})" else ""
            out += CandidateLesson(
                topic = topic,
                whatWorked = "$subject [commit $sha]$fileHint",
                filePaths = files,
                author = author,
            )
        }
        return out
    }

    internal fun slugify(subject: String): String {
        val cleaned = subject.lowercase()
            .replace(Regex("^(fix|feat|chore|perf|refactor|revert|hotfix)(\\([^)]*\\))?:\\s*"), "")
            .replace(Regex("[^a-z0-9]+"), "-")
            .trim('-')
        return cleaned.take(42).trimEnd('-').ifEmpty { "git-lesson" }
    }

    fun readGitLog(repoDir: File, limit: Int = 80): String? {
        if (!File(repoDir, ".git").exists()) return null
        return try {
            val pb = ProcessBuilder(
                // Ohne die Einstellung liefert Git `"M\303\274ller.ts"` statt `Müller.ts`.
                "git", "-c", "core.quotePath=false", "log", "-n", limit.toString(), "--no-merges",
                "--name-only", "--pretty=format:===COMMIT===%n%H||%an||%s",
            )
                .directory(repoDir)
                .redirectErrorStream(true)
            val p = pb.start()
            val output = p.inputStream.bufferedReader(Charsets.UTF_8).readText()
            if (!p.waitFor(20, TimeUnit.SECONDS)) {
                p.destroyForcibly()
                return null
            }
            if (p.exitValue() == 0) output else null
        } catch (_: Exception) {
            null
        }
    }
}

class ImportGitLessonsAction : AnAction("Import Lessons from Git History") {

    override fun actionPerformed(e: AnActionEvent) {
        val project = e.project ?: return
        runImport(project)
    }

    companion object {
        fun runImport(project: Project) {
            if (!EinwilligungFrage.fuerAktion(project)) return
            val basePath = project.basePath ?: return
            val repoDir = File(basePath)

            object : Task.Backgroundable(project, "Cachly: Importing lessons from Git history…", false) {
                private var imported = 0
                private var candidatesCount = 0
                private var noGit = false
                private var abgelehnt = 0
                private var abgelehntText: String? = null
                private var absage: Abweisung? = null

                override fun run(indicator: ProgressIndicator) {
                    val raw = NativeGitHistoryImport.readGitLog(repoDir)
                    if (raw == null) {
                        noGit = true
                        return
                    }
                    val candidates = NativeGitHistoryImport.parseGitLog(raw, maxLessons = 15)
                    candidatesCount = candidates.size
                    for (c in candidates) {
                        when (val e = CachlyApiClient.saveLesson(c.topic, c.whatWorked)) {
                            LektionErgebnis.Gespeichert -> imported++
                            is LektionErgebnis.Abgelehnt -> { abgelehnt++; if (abgelehntText == null) abgelehntText = e.text }
                            LektionErgebnis.NichtErreicht -> Unit
                            is LektionErgebnis.Zurueckgewiesen -> absage = e.abweisung
                        }
                        // Zugang abgelehnt: die uebrigen Commits wuerden dieselbe Antwort bekommen.
                        if (absage != null) break
                    }
                }

                override fun onSuccess() {
                    if (project.isDisposed) return
                    val msg = when {
                        noGit -> "No .git repository found in this project (or git CLI is not on PATH)."
                        candidatesCount == 0 -> "No bugfix/revert commits found in the last 80 commits."
                        absage != null -> "Imported $imported of $candidatesCount lessons. ${absage?.satz}"
                        else -> "Imported $imported of $candidatesCount lessons from Git history into your EU Brain (no Node/npx needed)." +
                            (abgelehntText?.let { " $abgelehnt were refused by the server and not queued: $it" } ?: "")
                    }
                    val type = if (noGit) NotificationType.WARNING else NotificationType.INFORMATION
                    NotificationGroupManager.getInstance()
                        .getNotificationGroup("Cachly Brain Ambient")
                        ?.createNotification("Cachly Brain", msg, type)
                        ?.notify(project)
                }
            }.queue()
        }
    }
}
