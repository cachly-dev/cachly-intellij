package dev.cachly.brain

import com.intellij.openapi.application.ApplicationManager
import com.intellij.openapi.fileEditor.FileEditorManager
import com.intellij.openapi.fileEditor.FileEditorManagerEvent
import com.intellij.openapi.fileEditor.FileEditorManagerListener
import com.intellij.openapi.project.DumbAware
import com.intellij.openapi.project.Project
import com.intellij.openapi.wm.ToolWindow
import com.intellij.openapi.wm.ToolWindowFactory
import com.intellij.ui.components.JBLabel
import com.intellij.ui.components.JBScrollPane
import com.intellij.ui.content.ContentFactory
import java.awt.BorderLayout
import java.awt.FlowLayout
import java.io.File
import javax.swing.BorderFactory
import javax.swing.BoxLayout
import javax.swing.JButton
import javax.swing.JPanel
import javax.swing.SwingUtilities

/**
 * Native JetBrains Tool Window ("Cachly Brain", right rail — Wave 2).
 * Surfaces lessons for the open file, team lessons, offline AI rule-file findings,
 * and 1-click actions (Import Git History, Scan Rules, Save Lesson, Invite Team).
 */
class CachlyToolWindowFactory : ToolWindowFactory, DumbAware {

    override fun createToolWindowContent(project: Project, toolWindow: ToolWindow) {
        val panel = CachlyToolWindowPanel(project)
        val content = ContentFactory.getInstance().createContent(panel, "", false)
        toolWindow.contentManager.addContent(content)
    }
}

private class CachlyToolWindowPanel(private val project: Project) : JPanel(BorderLayout(0, 8)) {

    private val listPanel = JPanel().apply {
        layout = BoxLayout(this, BoxLayout.Y_AXIS)
        border = BorderFactory.createEmptyBorder(8, 10, 8, 10)
    }
    private val statusLabel = JBLabel("Loading Cachly Brain…").apply {
        border = BorderFactory.createEmptyBorder(4, 10, 4, 10)
    }
    /** Streifen mit den 1-Klick-Schritten (NaechsterSchritt); leer, wenn nichts offen ist. */
    private val bannerPanel = JPanel().apply { layout = BoxLayout(this, BoxLayout.Y_AXIS) }
    private data class RuleAuditSnapshot(val filePath: String, val fileName: String, val findingCount: Int)

    @Volatile private var lastHealth: BrainHealth? = null
    @Volatile private var lastAudit: RuleAuditSnapshot? = null
    @Volatile private var lastAngebot: NaechsterSchritt.Angebot? = null

    init {
        val toolbar = JPanel(FlowLayout(FlowLayout.LEFT, 4, 4)).apply {
            add(JButton("Refresh").apply { addActionListener { refresh() } })
            add(JButton("Import Git").apply { addActionListener { ImportGitLessonsAction.runImport(project) } })
            add(JButton("Scan Rules").apply { addActionListener { AuditRuleFilesAction.scanProject(project) } })
            add(JButton("Invite Team").apply { addActionListener { InviteTeammateAction.copyTeamJoin(project) } })
        }

        val top = JPanel(BorderLayout()).apply {
            add(toolbar, BorderLayout.NORTH)
            add(bannerPanel, BorderLayout.CENTER)
            add(statusLabel, BorderLayout.SOUTH)
        }
        add(top, BorderLayout.NORTH)
        add(JBScrollPane(listPanel), BorderLayout.CENTER)

        project.messageBus.connect(CachlyProjectDisposable.getInstance(project)).subscribe(
            FileEditorManagerListener.FILE_EDITOR_MANAGER,
            object : FileEditorManagerListener {
                override fun selectionChanged(event: FileEditorManagerEvent) {
                    SwingUtilities.invokeLater {
                        updatePanel()
                        angebotNeu()
                    }
                }
            },
        )

        refresh()
    }

    private fun refresh() {
        statusLabel.text = "Refreshing…"
        ApplicationManager.getApplication().executeOnPooledThread {
            var health: BrainHealth? = null
            try {
                health = if (funktionJetzt()) CachlyApiClient.fetchHealth() else null
            } catch (_: Exception) {
                health = null
            } finally {
                lastHealth = health
                lastAngebot = liesAngebot()
                SwingUtilities.invokeLater {
                    if (!project.isDisposed) {
                        updatePanel()
                        renderBanner()
                    }
                }
            }
        }
    }

    /** Ein Fehler beim Lesen der Lage darf die Seitenleiste nicht anhalten. */
    private fun liesAngebot(): NaechsterSchritt.Angebot? =
        runCatching { NaechsterSchritt.angebot(AiAssistantAnbindung.lageJetzt()) }.getOrNull()

    /** Nach Dateiwechsel oder Klick: Lage im Hintergrund neu lesen, dann zeichnen. */
    private fun angebotNeu() {
        ApplicationManager.getApplication().executeOnPooledThread {
            lastAngebot = liesAngebot()
            SwingUtilities.invokeLater { if (!project.isDisposed) renderBanner() }
        }
    }

    /** Pure EDT rendering, wie [renderUi]. */
    private fun renderBanner() {
        bannerPanel.removeAll()
        val angebot = lastAngebot
        angebot?.ki?.let { ki ->
            bannerPanel.add(
                bannerZeile(
                    if (ki.art == NaechsterSchritt.Art.NUR_KOPIEREN) "Use this Brain in your AI tool."
                    else "AI Assistant does not see your Brain yet.",
                    ki.beschriftung,
                    { AiAssistantAnbindung.ausfuehren(project, ki.art) { angebotNeu() } },
                    { CachlySettings.getInstance().state.aiAssistantHinweisAus = true },
                ),
            )
        }
        if (angebot?.konto == true) {
            val lektionen = lastHealth?.lessons ?: 0
            bannerPanel.add(
                bannerZeile(
                    if (lektionen > 0) "Save your trial Brain ($lektionen lessons learned)." else "Save your trial Brain.",
                    "Save Brain to free account",
                    { CachlyOnboarding.linkAccount(project) },
                    { CachlySettings.getInstance().state.kontoBannerAus = true },
                ),
            )
        }
        bannerPanel.revalidate()
        bannerPanel.repaint()
    }

    /** Untereinander, nicht nebeneinander: die Seitenleiste ist schmal, sonst verschwinden die Knoepfe am Rand. */
    private fun bannerZeile(text: String, knopf: String, aktion: () -> Unit, wegklicken: () -> Unit) =
        JPanel().apply {
            layout = BoxLayout(this, BoxLayout.Y_AXIS)
            border = BorderFactory.createEmptyBorder(6, 10, 6, 10)
            add(JBLabel(htmlText("<body style='width:190px'>${escHtml(text)}</body>")))
            add(JButton(knopf).apply { addActionListener { aktion() } })
            add(
                JButton("Not now").apply {
                    addActionListener {
                        wegklicken()
                        angebotNeu()
                    }
                },
            )
        }

    /** Re-renders UI immediately on EDT and triggers background offline rule audit if an AI rule file is open. */
    private fun updatePanel() {
        if (project.isDisposed) return
        val activeFile = FileEditorManager.getInstance(project).selectedFiles.firstOrNull()
        val basePath = project.basePath
        val relPath = if (activeFile != null && basePath != null) {
            activeFile.path.removePrefix(basePath).trimStart('/', '\\')
        } else {
            activeFile?.name
        }

        renderUi(activeFile?.path, relPath)

        if (activeFile != null && RuleAuditScanner.isAiRuleFile(activeFile.path)) {
            val activePath = activeFile.path
            val activeName = activeFile.name
            val targetRelPath = relPath ?: activeName
            ApplicationManager.getApplication().executeOnPooledThread {
                val text = runCatching { File(activePath).readText(Charsets.UTF_8) }.getOrNull()
                val snapshot = if (text != null) {
                    val findings = RuleAuditScanner.scan(text, basePath?.let { File(it) }, targetRelPath)
                    RuleAuditSnapshot(activePath, activeName, findings.size)
                } else {
                    null
                }
                lastAudit = snapshot
                SwingUtilities.invokeLater {
                    if (project.isDisposed) return@invokeLater
                    val currentFile = FileEditorManager.getInstance(project).selectedFiles.firstOrNull()
                    val currentBase = project.basePath
                    val currentRel = if (currentFile != null && currentBase != null) {
                        currentFile.path.removePrefix(currentBase).trimStart('/', '\\')
                    } else {
                        currentFile?.name
                    }
                    renderUi(currentFile?.path, currentRel)
                }
            }
        }
    }

    /** Pure EDT UI rendering — performs zero disk or network I/O. */
    private fun renderUi(activePath: String?, relPath: String?) {
        if (project.isDisposed) return
        listPanel.removeAll()

        // 1. Offline AI Rule Audit result for active file (computed off-EDT, 0 network calls)
        val audit = lastAudit
        if (audit != null && audit.filePath == activePath) {
            val msg = if (audit.findingCount == 0) {
                "<html><b>🛡️ Offline Rule Audit (${audit.fileName}):</b> 0 issues found (0 network calls)</html>"
            } else {
                "<html><b style='color:#ef4444'>🛡️ Offline Rule Audit (${audit.fileName}):</b> ${audit.findingCount} issue(s) found — inspect highlighted lines in editor.</html>"
            }
            listPanel.add(JBLabel(msg).apply { border = BorderFactory.createEmptyBorder(0, 0, 8, 0) })
        }

        val h = lastHealth
        if (h == null) {
            statusLabel.text = "Not connected (offline rule audit still active)"
            listPanel.add(
                JBLabel(
                    htmlText(
                        """
                        <p><b>Connect your EU Team Brain (free plan)</b> to see lessons for <code>${relPath ?: "your files"}</code>.</p>
                        <p>Use <b>Tools → Cachly Brain → Connect Brain</b>, or click <b>Scan Rules</b> above for a free offline security scan.</p>
                        """,
                    ),
                ),
            )
            revalidate()
            repaint()
            return
        }

        val absage = h.abweisung
        if (absage != null) {
            statusLabel.text = "🧠 Brain: ${absage.kurz}"
            listPanel.add(JBLabel(htmlText("<p>${escHtml(absage.satz)}</p>")))
            revalidate()
            repaint()
            return
        }

        statusLabel.text = "🧠 ${h.lessons} lessons · ${h.totalRecalls} recalls · ${if (relPath != null) "File: $relPath" else "No file open"}"

        if (h.topLessons.isEmpty()) {
            listPanel.add(
                JBLabel(
                    htmlText(
                        """
                        <p><b>Your Brain is empty.</b></p>
                        <p>Click <b>Import Git</b> above to seed lessons from this repository's bugfix commits (no Node/npx needed), or right-click selected code → <i>Save Selection as Lesson</i>.</p>
                        """,
                    ),
                ),
            )
        } else {
            // Matching lessons for open file first
            val baseName = relPath?.substringAfterLast('/')?.lowercase() ?: ""
            val stem = baseName.substringBeforeLast('.')
            val fileHits = if (stem.length >= 3) {
                h.topLessons.filter {
                    val hay = "${it.topic} ${it.whatWorked}".lowercase()
                    hay.contains(baseName) || hay.contains(stem)
                }
            } else {
                emptyList()
            }

            if (fileHits.isNotEmpty()) {
                listPanel.add(JBLabel("<html><b>For This File (${fileHits.size})</b></html>").apply {
                    border = BorderFactory.createEmptyBorder(4, 0, 4, 0)
                })
                for (l in fileHits.take(6)) addLessonRow(l)
            }

            listPanel.add(JBLabel("<html><b>Team Brain Lessons (${h.topLessons.size})</b></html>").apply {
                border = BorderFactory.createEmptyBorder(8, 0, 4, 0)
            })
            for (l in h.topLessons.take(15)) addLessonRow(l)
        }

        revalidate()
        repaint()
    }

    private fun addLessonRow(l: TopLesson) {
        val icon = when {
            l.outcome == "failure" || l.severity == "critical" -> "🔴"
            l.severity == "major" -> "🟡"
            else -> "✅"
        }
        val who = l.author?.takeIf { it.isNotBlank() }?.let { " · @$it" } ?: ""
        val snippet = l.whatWorked.take(140).replace("<", "&lt;").replace(">", "&gt;")
        val row = JBLabel(
            "<html>$icon <b>${l.topic}</b> <span style='color:gray'>(${l.recallCount}×$who)</span><br/>$snippet</html>",
        ).apply {
            border = BorderFactory.createEmptyBorder(3, 4, 6, 4)
        }
        listPanel.add(row)
    }
}
