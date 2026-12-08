package dev.cachly.brain

import com.intellij.notification.NotificationGroupManager
import com.intellij.notification.NotificationType
import com.intellij.openapi.actionSystem.AnAction
import com.intellij.openapi.actionSystem.AnActionEvent
import com.intellij.openapi.application.ApplicationManager
import com.intellij.openapi.project.Project
import java.io.File

/**
 * Workspace-wide offline AI rule scanner (0 network calls, works with no login).
 */
class AuditRuleFilesAction : AnAction("Scan AI Rule Files (Offline)") {

    override fun actionPerformed(e: AnActionEvent) {
        val project = e.project ?: return
        scanProject(project)
    }

    companion object {
        private val CANDIDATES = listOf(
            "CLAUDE.md",
            "AGENTS.md",
            "GEMINI.md",
            ".cursorrules",
            ".windsurfrules",
            ".clinerules",
            ".github/copilot-instructions.md",
        )

        fun scanProject(project: Project) {
            val basePath = project.basePath ?: return
            ApplicationManager.getApplication().executeOnPooledThread {
                if (project.isDisposed) return@executeOnPooledThread
                val baseDir = File(basePath)
                var scanned = 0
                var totalFindings = 0
                val summaryLines = mutableListOf<String>()

                for (rel in CANDIDATES) {
                    val f = File(baseDir, rel)
                    if (!f.isFile) continue
                    scanned++
                    val text = runCatching { f.readText(Charsets.UTF_8) }.getOrNull() ?: continue
                    val findings = RuleAuditScanner.scan(text, baseDir, rel)
                    totalFindings += findings.size
                    for (item in findings.take(3)) {
                        summaryLines += "$rel:${item.line + 1} [${item.ruleId}] ${item.message}"
                    }
                }

                val (msg, type) = when {
                    scanned == 0 -> Pair(
                        "No AI rule files (CLAUDE.md, .cursorrules, AGENTS.md, copilot-instructions.md) found in this project.",
                        NotificationType.INFORMATION,
                    )
                    totalFindings == 0 -> Pair(
                        "Scanned $scanned AI rule file(s) offline (0 network calls): no security issues found.",
                        NotificationType.INFORMATION,
                    )
                    else -> Pair(
                        "Found $totalFindings issue(s) across $scanned AI rule file(s) (0 network calls):\n" +
                            summaryLines.take(5).joinToString("\n"),
                        NotificationType.WARNING,
                    )
                }

                ApplicationManager.getApplication().invokeLater {
                    if (project.isDisposed) return@invokeLater
                    NotificationGroupManager.getInstance()
                        .getNotificationGroup("Cachly Brain Ambient")
                        ?.createNotification("Cachly Rule Audit (offline)", msg, type)
                        ?.notify(project)
                }
            }
        }
    }
}
