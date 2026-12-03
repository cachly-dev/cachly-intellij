package dev.cachly.brain

import com.intellij.codeInspection.InspectionManager
import com.intellij.codeInspection.LocalInspectionTool
import com.intellij.codeInspection.LocalQuickFix
import com.intellij.codeInspection.ProblemDescriptor
import com.intellij.codeInspection.ProblemHighlightType
import com.intellij.lang.injection.InjectedLanguageManager
import com.intellij.openapi.fileEditor.FileDocumentManager
import com.intellij.openapi.project.Project
import com.intellij.openapi.util.TextRange
import com.intellij.psi.PsiFile
import java.io.File

/**
 * Native JetBrains offline inspection for AI coding rule files (Wave 3 foundation).
 * Highlights leaked secrets, prompt injections, invisible Unicode and dead paths
 * right in the editor with ZERO network calls and ZERO login required.
 */
class RuleAuditInspection : LocalInspectionTool() {

    override fun getDisplayName(): String = "Cachly AI rule file security & hygiene (offline)"
    override fun getGroupDisplayName(): String = "Cachly Brain"
    override fun getShortName(): String = "CachlyRuleAudit"
    override fun isEnabledByDefault(): Boolean = true

    override fun checkFile(file: PsiFile, manager: InspectionManager, isOnTheFly: Boolean): Array<ProblemDescriptor>? {
        // Nur die Haupt-Ebene der Datei pruefen. Die Inspektion gilt fuer jede Sprache (kein language-Attribut),
        // und IntelliJ ruft checkFile je Sprach-Ebene auf. Eine Markdown-Datei hat mehr als eine: Im Praxistest
        // (IC 2024.1, 03.12.2026) kam deshalb jeder Befund in CLAUDE.md doppelt, 10 statt 5 Fehler.
        if (!istHauptebene(file)) return null
        val vFile = file.virtualFile ?: return null
        if (!RuleAuditScanner.isAiRuleFile(vFile.path)) return null

        val basePath = file.project.basePath
        val baseDir = basePath?.let { File(it) }
        val relPath = if (basePath != null && vFile.path.startsWith(basePath)) {
            vFile.path.removePrefix(basePath).trimStart('/', '\\')
        } else {
            vFile.name
        }
        val text = file.text
        val findings = RuleAuditScanner.scan(text, baseDir, relPath)
        if (findings.isEmpty()) return null

        val descriptors = mutableListOf<ProblemDescriptor>()
        for (f in findings) {
            val start = f.startOffset.coerceIn(0, maxOf(0, text.length - 1))
            val end = f.endOffset.coerceIn(start + 1, maxOf(start + 1, text.length))
            val range = TextRange(start, end)
            val highlight = if (f.severity == RuleAuditScanner.Severity.ERROR) {
                ProblemHighlightType.GENERIC_ERROR
            } else {
                ProblemHighlightType.WARNING
            }
            val fixes = mutableListOf<LocalQuickFix>()
            if (f.fixableStripInvisible) {
                fixes += StripInvisibleUnicodeQuickFix()
            }
            descriptors += manager.createProblemDescriptor(
                file,
                range,
                "[${f.ruleId}] ${f.message}",
                highlight,
                isOnTheFly,
                *fixes.toTypedArray(),
            )
        }
        return descriptors.toTypedArray()
    }

    companion object {
        /** Wahr fuer die Haupt-Ebene einer Datei; falsch fuer weitere Sprach-Ebenen und eingebettete Fragmente. */
        internal fun istHauptebene(file: PsiFile): Boolean {
            if (InjectedLanguageManager.getInstance(file.project).isInjectedFragment(file)) return false
            return file.language == file.viewProvider.baseLanguage
        }
    }
}

private class StripInvisibleUnicodeQuickFix : LocalQuickFix {
    override fun getFamilyName(): String = "Cachly: Strip invisible Unicode characters locally"

    override fun applyFix(project: Project, descriptor: ProblemDescriptor) {
        val file = descriptor.psiElement?.containingFile ?: return
        val vFile = file.virtualFile ?: return
        val doc = FileDocumentManager.getInstance().getDocument(vFile) ?: return
        val cleaned = RuleAuditScanner.stripInvisibleUnicode(doc.text)
        if (cleaned != doc.text) {
            doc.setText(cleaned)
        }
    }
}
