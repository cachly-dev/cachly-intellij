package dev.cachly.brain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class NativeGitHistoryImportTest {

    @get:Rule
    val tmp = TemporaryFolder()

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

    /** 24.12.2026: ohne core.quotePath=false kam `"src/M\\303\\274ller.ts"` als Pfad ins Brain. */
    @Test
    fun umlautsInPathsStayReadable() {
        assumeTrue(runCatching { ProcessBuilder("git", "--version").start().waitFor() == 0 }.getOrDefault(false))
        val repo = File(tmp.root, "Projekt (1) Müller").apply { File(this, "src").mkdirs() }
        fun git(vararg a: String) {
            val p = ProcessBuilder(listOf("git", "-c", "user.name=t", "-c", "user.email=t@example.com", "-c", "commit.gpgsign=false") + a)
                .directory(repo).redirectErrorStream(true).start()
            p.inputStream.readBytes()
            assertEquals(a.joinToString(" "), 0, p.waitFor())
        }
        git("init", "-q")
        File(repo, "src/Müller.ts").writeText("x")
        git("add", "-A")
        git("commit", "-q", "-m", "fix: login timeout behind the proxy")

        val lessons = NativeGitHistoryImport.parseGitLog(NativeGitHistoryImport.readGitLog(repo)!!)
        assertEquals(listOf("src/Müller.ts"), lessons.single().filePaths)
    }
}
