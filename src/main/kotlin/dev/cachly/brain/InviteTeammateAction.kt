package dev.cachly.brain

import com.intellij.notification.NotificationGroupManager
import com.intellij.notification.NotificationType
import com.intellij.openapi.actionSystem.AnAction
import com.intellij.openapi.actionSystem.AnActionEvent
import com.intellij.openapi.ide.CopyPasteManager
import com.intellij.openapi.project.Project
import java.awt.datatransfer.StringSelection

class InviteTeammateAction : AnAction("Invite Teammate (Copy 1-Command Join)") {

    override fun actionPerformed(e: AnActionEvent) {
        val project = e.project ?: return
        copyTeamJoin(project)
    }

    companion object {
        fun buildJoinCommand(instanceId: String): String {
            val id = instanceId.trim()
            return if (id.isEmpty()) {
                "npx -y @cachly-dev/mcp-server@latest autopilot"
            } else {
                "npx -y @cachly-dev/mcp-server@latest join $id"
            }
        }

        fun copyTeamJoin(project: Project) {
            val id = CachlySettings.getInstance().state.instanceId
            val cmd = buildJoinCommand(id)
            CopyPasteManager.getInstance().setContents(StringSelection(cmd))
            NotificationGroupManager.getInstance()
                .getNotificationGroup("Cachly Brain Ambient")
                .createNotification(
                    "Cachly Brain",
                    "Copied 1-command team join to clipboard: $cmd",
                    NotificationType.INFORMATION,
                )
                .notify(project)
        }
    }
}
