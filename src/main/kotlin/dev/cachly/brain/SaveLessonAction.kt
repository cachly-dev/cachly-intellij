package dev.cachly.brain

import com.intellij.openapi.actionSystem.AnAction
import com.intellij.openapi.actionSystem.AnActionEvent
import com.intellij.openapi.actionSystem.CommonDataKeys
import com.intellij.openapi.application.ApplicationManager
import com.intellij.openapi.project.Project
import com.intellij.openapi.ui.DialogWrapper
import com.intellij.openapi.ui.Messages
import com.intellij.ui.components.JBLabel
import com.intellij.ui.components.JBTextField
import java.awt.GridBagConstraints
import java.awt.GridBagLayout
import java.awt.Insets
import javax.swing.JComponent
import javax.swing.JPanel
import javax.swing.JScrollPane
import javax.swing.JTextArea

class SaveLessonAction : AnAction() {

    override fun actionPerformed(e: AnActionEvent) {
        val project = e.project ?: return
        // Ohne Einwilligung bleibt die Lektion nicht im Netz: besser vorher sagen als hinterher "Failed".
        if (!EinwilligungFrage.fuerAktion(project)) return

        val editor = e.getData(CommonDataKeys.EDITOR)
        val selected = editor?.selectionModel?.selectedText?.trim().orEmpty()
        val vFile = e.getData(CommonDataKeys.VIRTUAL_FILE)
        val suggestedTopic = vFile?.nameWithoutExtension
            ?.lowercase()
            ?.replace(Regex("[^a-z0-9]+"), "-")
            ?.trim('-')
            ?.takeIf { it.isNotEmpty() }
            ?.let { "code:$it" }
            .orEmpty()

        val dialog = SaveLessonDialog(project, initialTopic = suggestedTopic, initialLesson = selected.take(800))
        if (dialog.showAndGet()) {
            val topic = dialog.topicField.text.trim()
            val lesson = dialog.lessonArea.text.trim()
            if (topic.isNotEmpty() && lesson.isNotEmpty()) {
                ApplicationManager.getApplication().executeOnPooledThread {
                    val ergebnis = CachlyApiClient.saveLesson(topic, lesson)
                    javax.swing.SwingUtilities.invokeLater {
                        if (project.isDisposed) return@invokeLater
                        when (ergebnis) {
                            LektionErgebnis.Gespeichert ->
                                Messages.showInfoMessage(project, "Lesson saved to your Brain!", "Cachly Brain")
                            // 409: endgueltig, nichts wird wiederholt; der Text der API sagt warum.
                            is LektionErgebnis.Abgelehnt ->
                                Messages.showWarningDialog(project, ergebnis.text, "Cachly Brain — lesson not saved")
                            is LektionErgebnis.Zurueckgewiesen -> Messages.showWarningDialog(
                                project,
                                "Lesson kept on this computer. ${ergebnis.abweisung.satz}",
                                "Cachly Brain: not saved yet",
                            )
                            LektionErgebnis.NichtErreicht ->
                                Messages.showErrorDialog(project, "Failed to save lesson. Check your API key and instance ID in Settings → Tools → Cachly Brain.", "Cachly Brain")
                        }
                    }
                }
            }
        }
    }
}

class SaveLessonDialog(
    project: Project,
    initialTopic: String = "",
    initialLesson: String = "",
) : DialogWrapper(project) {

    val topicField = JBTextField(initialTopic, 30)
    val lessonArea = JTextArea(initialLesson, 5, 40).apply {
        lineWrap = true
        wrapStyleWord = true
    }

    init {
        title = "Save Lesson to Cachly Brain"
        init()
    }

    override fun createCenterPanel(): JComponent {
        val panel = JPanel(GridBagLayout())
        val gbc = GridBagConstraints().apply {
            fill = GridBagConstraints.HORIZONTAL
            insets = Insets(4, 4, 4, 4)
        }

        gbc.gridx = 0; gbc.gridy = 0; gbc.weightx = 0.0
        panel.add(JBLabel("Topic (e.g. deploy:k8s):"), gbc)

        gbc.gridx = 1; gbc.weightx = 1.0
        panel.add(topicField, gbc)

        gbc.gridx = 0; gbc.gridy = 1; gbc.weightx = 0.0; gbc.anchor = GridBagConstraints.NORTHWEST
        panel.add(JBLabel("What worked:"), gbc)

        gbc.gridx = 1; gbc.weightx = 1.0; gbc.fill = GridBagConstraints.BOTH; gbc.weighty = 1.0
        panel.add(JScrollPane(lessonArea), gbc)

        return panel
    }
}
