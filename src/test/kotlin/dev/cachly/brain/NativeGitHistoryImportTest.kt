package dev.cachly.brain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class NativeGitHistoryImportTest {

    @Test
    fun parsesBugfixAndRevertCommitsWhileSkippingMergeAndBumpNoise() {
        val raw = """
            ===COMMIT===
            a1b2c3d4e5||Anna||Merge pull request #42 from feature/x
            src/app.kt
            ===COMMIT===
            b2c3d4e5f6||Bot||bump gson from 2.10 to 2.11
            build.gradle.kts
            ===COMMIT===
            c3d4e5f6a7||Tom||fix: format invoice PDF dates in Europe/Berlin timezone
            src/invoice/PdfRenderer.kt
            ===COMMIT===
            d4e5f6a7b8||Lena||revert: drop pool bump that caused checkout deadlock
            src/db/PoolConfig.kt
        """.trimIndent()

        val lessons = NativeGitHistoryImport.parseGitLog(raw)
        assertEquals(2, lessons.size)
        assertEquals("fix:format-invoice-pdf-dates-in-europe-berlin", lessons[0].topic)
        assertTrue(lessons[0].whatWorked.contains("src/invoice/PdfRenderer.kt"))
        assertEquals("Tom", lessons[0].author)
        assertTrue(lessons[1].topic.startsWith("revert:"))
        assertEquals(listOf("src/db/PoolConfig.kt"), lessons[1].filePaths)
    }

    @Test
    fun buildsOneCommandTeamJoinSnippet() {
        assertEquals(
            "npx -y @cachly-dev/mcp-server@latest join inst-999",
            InviteTeammateAction.buildJoinCommand("inst-999"),
        )
        assertEquals(
            "npx -y @cachly-dev/mcp-server@latest autopilot",
            InviteTeammateAction.buildJoinCommand(""),
        )
    }
}
