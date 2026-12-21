package dev.cachly.brain

import java.io.File

/**
 * Lokaler Pruefer fuer KI-Regeldateien (CLAUDE.md, .cursorrules, AGENTS.md, SKILL.md, ...):
 * ohne Netz, ohne Anmeldung.
 *
 * Die Regeln stehen in [AuditRegeln], der Kotlin-Fassung von @cachly-dev/audit-rules. Sie meldet
 * dieselben Regelnummern wie `npx -y @cachly-dev/audit-rules` und die VS-Code-Erweiterung; der
 * Gleichheitstest prueft das. Hier steht nur die Uebersetzung Befund -> Stelle im Editor.
 */
object RuleAuditScanner {

    enum class Severity { ERROR, WARNING }

    data class Finding(
        val ruleId: String,
        val severity: Severity,
        val line: Int, // 0-based
        val startOffset: Int, // 0-based in full document text
        val endOffset: Int,
        val message: String,
        val fixableStripInvisible: Boolean = false,
    )

    private val EXACT_NAMES = setOf(
        "claude.md",
        "claude.local.md",
        "agents.md",
        "agent.md",
        "gemini.md",
        "codex.md",
        ".cursorrules",
        ".windsurfrules",
        ".clinerules",
        "copilot-instructions.md",
        "skill.md",
    )

    fun isAiRuleFile(pathOrName: String): Boolean {
        val norm = pathOrName.replace('\\', '/').lowercase()
        val base = norm.substringAfterLast('/')
        if (base in EXACT_NAMES) return true
        if (norm.contains("/.cursor/rules/") && (base.endsWith(".mdc") || base.endsWith(".md"))) return true
        if (norm.contains("/.github/instructions/") && base.endsWith(".instructions.md")) return true
        if (norm.contains("/.windsurf/rules/") && base.endsWith(".md")) return true
        if (norm.contains("/.agents/skills/") && base.endsWith(".md")) return true
        if (norm.contains("/.claude/rules/") && base.endsWith(".md")) return true
        return false
    }

    /** Entfernt, was INJ-004 meldet: Tag-Block, BiDi-Steuerzeichen, Nullbreite, Wortverbinder. */
    fun stripInvisibleUnicode(s: String): String {
        val sb = StringBuilder(s.length)
        var i = 0
        while (i < s.length) {
            val cp = s.codePointAt(i)
            val invisible = (cp in 0xE0000..0xE007F) ||
                (cp in 0x202A..0x202E) ||
                (cp in 0x2066..0x2069) ||
                (cp in 0x200B..0x200D) ||
                cp == 0x2060 ||
                cp == 0xFEFF
            if (!invisible) sb.appendCodePoint(cp)
            i += Character.charCount(cp)
        }
        return sb.toString()
    }

    /** Kurzer Hilfetext zur Regel aus dem Paketkatalog, z. B. fuer einen Tooltip. */
    fun ruleHelp(ruleId: String): String? = AuditRegeln.RULE_CATALOG[ruleId]?.help

    fun scan(text: String, projectBaseDir: File?, relativePath: String = "CLAUDE.md"): List<Finding> =
        scan(text, fileExists = projectBaseDir?.let { base -> { rel -> File(base, rel).exists() } }, relativePath = relativePath)

    /**
     * @param relativePath Pfad der Datei relativ zum Projekt; HYG-001 haengt am Dateinamen CLAUDE.md.
     */
    fun scan(text: String, fileExists: ((String) -> Boolean)? = null, relativePath: String = "CLAUDE.md"): List<Finding> {
        val content = text.replace("\r\n", "\n")
        val lines = content.split("\n")
        val lineStarts = IntArray(lines.size)
        var offset = 0
        for (i in lines.indices) {
            lineStarts[i] = offset
            offset += lines[i].length + 1
        }
        val befunde = AuditRegeln.checkFileContent(relativePath.replace('\\', '/'), content, fileExists)
        return befunde.map { b ->
            val line = (b.line - 1).coerceIn(0, maxOf(0, lines.size - 1))
            val zeile = lines[line]
            val start = lineStarts[line] + maxOf(0, zeile.indexOfFirst { !it.isWhitespace() })
            val end = maxOf(start + 1, lineStarts[line] + zeile.length)
            Finding(
                ruleId = b.ruleId,
                severity = if (b.severity == "error") Severity.ERROR else Severity.WARNING,
                line = line,
                startOffset = start,
                endOffset = end,
                message = b.message,
                fixableStripInvisible = b.ruleId == "INJ-004",
            )
        }
    }
}
