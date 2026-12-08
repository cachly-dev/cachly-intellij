package dev.cachly.brain

import com.intellij.notification.NotificationGroupManager
import com.intellij.notification.NotificationType
import com.intellij.openapi.project.Project
import com.intellij.openapi.startup.ProjectActivity
import com.intellij.openapi.vfs.LocalFileSystem

// ProjectActivity statt StartupActivity (0.8.6): Ab IDE 253 meldet die Altform
// "Migrate to ProjectActivity". Ablauf unveraendert.
class FrameworkDetectionStartup : ProjectActivity {

    override suspend fun execute(project: Project) {
        AmbientLearningService.getInstance(project).install()
        if (!funktionJetzt() || project.isDisposed) return

        val projectPath = project.basePath ?: return
        val fs = LocalFileSystem.getInstance()

        val frameworks = mutableListOf<String>()

        val packageJson = fs.findFileByPath("$projectPath/package.json")
        if (packageJson != null) {
            val content = runCatching { String(packageJson.contentsToByteArray(), Charsets.UTF_8) }.getOrNull()
            if (content != null) {
                if ("\"next\"" in content) frameworks.add("Next.js")
                else if ("\"react\"" in content) frameworks.add("React")
                else if ("\"vue\"" in content) frameworks.add("Vue")
                else frameworks.add("Node.js")
            }
        }

        val goMod = fs.findFileByPath("$projectPath/go.mod")
        if (goMod != null) {
            val content = runCatching { String(goMod.contentsToByteArray(), Charsets.UTF_8) }.getOrNull()
            if (content != null) {
                val module = content.lines().firstOrNull { it.startsWith("module ") }?.removePrefix("module ")?.trim()
                frameworks.add("Go${if (module != null) " ($module)" else ""}")
            }
        }

        val requirements = fs.findFileByPath("$projectPath/requirements.txt")
            ?: fs.findFileByPath("$projectPath/pyproject.toml")
        if (requirements != null) frameworks.add("Python")

        val buildGradle = fs.findFileByPath("$projectPath/build.gradle")
            ?: fs.findFileByPath("$projectPath/build.gradle.kts")
        if (buildGradle != null) frameworks.add("JVM/Gradle")

        if (frameworks.isEmpty() || project.isDisposed || !funktionJetzt()) return

        val group = NotificationGroupManager.getInstance()
            .getNotificationGroup("Cachly Brain Ambient")
            ?: return

        // Share the one proactive-interrupt budget (quiet mode / rate limit) so
        // this no longer fires unconditionally on every project open.
        if (!ProactiveBudget.claimInterrupt()) return

        group.createNotification(
            "Cachly Brain — Project Detected",
            "Detected: ${frameworks.joinToString(", ")}. Your Brain is ready with context for this stack.",
            NotificationType.INFORMATION
        ).notify(project)
    }
}
