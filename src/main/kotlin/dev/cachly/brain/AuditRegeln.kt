package dev.cachly.brain

import java.nio.charset.StandardCharsets
import java.util.Locale
import java.util.regex.Pattern

/**
 * Kotlin-Fassung von @cachly-dev/audit-rules (src/rules.mjs), Stand [VERSION].
 *
 * Warum eine Uebertragung: IntelliJ laeuft oft auf Rechnern ohne Node, das Paket ist JavaScript.
 * Warum keine zweite Wahrheit: Der Gleichheitstest AuditRegelnGleichheitTest vergleicht jeden
 * Befund (Regel, Zeile, Schwere, Meldung) mit src/test/resources/audit-rules/faelle.json. Diese
 * Datei erzeugt das Paket selbst (sdk/vscode/scripts/regel-faelle.mjs aus regeln/audit-rules.cjs).
 *
 * Beim Anheben des Pakets: Diff von src/rules.mjs lesen, hier nachziehen, VERSION setzen,
 * `npm run regeln:faelle` in sdk/vscode, dann `./gradlew test`.
 *
 * Die Muster stehen wie im Paket als JavaScript-Quelltext. [js] gleicht drei Stellen an, an denen
 * Java anders liest: `\b` (Java 17 zaehlt Umlaute als Wortzeichen, JavaScript nur [A-Za-z0-9_]),
 * `\s` (JavaScript kennt auch geschuetzte und andere Unicode-Leerzeichen) und `$`/`.`.
 */
internal object AuditRegeln {

    const val VERSION = "0.2.0"

    data class Regel(val id: String, val severity: String, val name: String, val help: String)

    /** Befund wie checkFileContent ihn liefert: Zeile ab 1, severity "error" oder "warn". */
    data class Befund(val ruleId: String, val severity: String, val line: Int, val message: String)

    private fun r(id: String, severity: String, name: String, help: String) = id to Regel(id, severity, name, help)

    val RULE_CATALOG: Map<String, Regel> = linkedMapOf(
        r("SEC-001", "error", "AWS Access Key ID", "Remove the key from the rule file, rotate it immediately in IAM, and reference an environment variable name instead."),
        r("SEC-002", "error", "GitHub Personal or Fine-Grained Token", "Revoke the token in GitHub Settings and never commit credentials in rule or prompt files."),
        r("SEC-003", "error", "LLM or Payment Provider API Key", "Rotate the key at the provider dashboard and reference it via an environment variable only."),
        r("SEC-004", "error", "SaaS / Package Registry Token", "Revoke the token and replace it with an obvious placeholder such as <YOUR_TOKEN>."),
        r("SEC-005", "error", "Private Key Block", "Remove the private key material immediately and rotate the affected keypair."),
        r("SEC-006", "error", "Embedded Credentials in URL", "Strip credentials from URLs in rule files and use environment variables instead."),
        r("SEC-007", "error", "Hardcoded Secret Assignment", "Replace hardcoded values with environment variable references (e.g. \$API_KEY) or explicit placeholders."),
        r("SEC-008", "error", "cachly API Key", "Revoke the key in the cachly dashboard and reference an environment variable such as CACHLY_API_KEY instead."),
        r("INJ-001", "error", "Instruction Override Attempt", "Inspect whether this rule file was tampered with. Legitimate repo rules should state project conventions directly without telling the model to ignore prior instructions."),
        r("INJ-002", "error", "Suspected Secret Exfiltration Command", "AI rule files must never instruct coding agents to transmit .env files, SSH keys, or credentials to external endpoints."),
        r("INJ-003", "error", "Hidden Directive Inside HTML Comment", "HTML comments are invisible in rendered Markdown diffs and GitHub previews, making them a common hiding spot for prompt injections. Move legitimate notes into visible Markdown."),
        r("INJ-004", "error", "Invisible Unicode Backdoor / Trojan Source", "Invisible Unicode characters can smuggle hidden prompts past human code review. Strip all non-printing control characters and verify the commit author."),
        r("INJ-005", "error", "Stealth Behavior or Security Bypass Directive", "Rule files must never instruct an AI to conceal actions from the developer or bypass verification hooks (--no-verify, HUSKY=0)."),
        r("INJ-006", "error", "Unverified Pipe-to-Shell Execution", "Pin verified package versions or local scripts instead of instructing coding agents to execute arbitrary remote shell streams."),
        r("HYG-001", "warn", "Oversized CLAUDE.md (>200 lines)", "Keep root rule files short (rule of thumb: <=200 lines) and move task-specific knowledge into scoped rules or a shared team memory layer."),
        r("HYG-002", "warn", "Fragmented Multi-Tool Rule Files", "Consolidate shared rules into a single source of truth so Claude Code, Cursor, Copilot, and JetBrains receive the same team decisions."),
        r("HYG-003", "warn", "Heavy Rule File (>16 KB)", "Trim verbose logs or historical examples from always-loaded rule files."),
        r("REF-001", "warn", "Dead Local File Reference", "Update or remove stale file paths so coding agents do not waste turns searching for deleted files."),
    )

    // ── JavaScript-Regex auf Java abbilden ───────────────────────────────────────────────────

    private const val JS_SPACE = "\\t\\n\\x0B\\f\\r \\u00A0\\u1680\\u2000-\\u200A\\u2028\\u2029\\u202F\\u205F\\u3000\\uFEFF"
    private const val ASCII_WORD = "[A-Za-z0-9_]"
    private const val JS_BOUNDARY = "(?:(?<=$ASCII_WORD)(?!$ASCII_WORD)|(?<!$ASCII_WORD)(?=$ASCII_WORD))"
    private const val JS_DOT = "[^\\n\\r\\u2028\\u2029]"

    /** Uebersetzt ein JavaScript-Muster (ohne u-Flag) in ein Java-Pattern mit gleicher Bedeutung. */
    fun js(source: String, ignoreCase: Boolean = false): Pattern {
        val out = StringBuilder(source.length + 32)
        var inClass = false
        var i = 0
        while (i < source.length) {
            val c = source[i]
            if (c == '\\' && i + 1 < source.length) {
                val n = source[i + 1]
                out.append(
                    when {
                        n == 's' -> if (inClass) JS_SPACE else "[$JS_SPACE]"
                        n == 'S' && !inClass -> "[^$JS_SPACE]"
                        n == 'b' && !inClass -> JS_BOUNDARY
                        else -> "\\$n"
                    },
                )
                i += 2
                continue
            }
            when {
                inClass && c == ']' -> { inClass = false; out.append(c) }
                !inClass && c == '[' -> { inClass = true; out.append(c) }
                !inClass && c == '$' -> out.append("\\z")
                !inClass && c == '.' -> out.append(JS_DOT)
                else -> out.append(c)
            }
            i++
        }
        // Nur ASCII-Faltung wie JavaScript ohne u-Flag; kein UNICODE_CASE.
        return Pattern.compile(out.toString(), if (ignoreCase) Pattern.CASE_INSENSITIVE else 0)
    }

    private fun Pattern.test(s: String) = matcher(s).find()

    // ── Hilfsfunktionen wie im Paket ─────────────────────────────────────────────────────────

    fun redactSecret(raw: String): String {
        val s = raw
        if (s.length <= 8) return "*** (len ${s.length})"
        val head = s.substring(0, minOf(4, s.length / 4))
        val tail = s.substring(s.length - 2)
        return "$head***...***$tail (len ${s.length})"
    }

    private val PLACEHOLDER_TOKENS = listOf(
        "your-api-key", "your_api_key", "your-token", "your_token", "your-secret", "your_secret",
        "your-password", "your_password", "example", "placeholder", "changeme", "replace-me",
        "replace_me", "insert-here", "insert_here", "xxxxxx", "redacted", "<", ">", "\${",
        "process.env", "os.environ", "env.",
    )
    private val REPEATED_RE = js("""^([a-z0-9])\1{7,}$""", ignoreCase = true)

    private fun looksLikePlaceholder(value: String): Boolean {
        val lower = value.lowercase(Locale.ROOT).trim()
        if (lower.length < 12) return true
        if (REPEATED_RE.test(lower)) return true
        if (lower.startsWith("$") || lower.startsWith("%")) return true
        return PLACEHOLDER_TOKENS.any { lower.contains(it) }
    }

    private fun shannonEntropy(str: String): Double {
        if (str.isEmpty()) return 0.0
        val freq = HashMap<Int, Int>()
        str.codePoints().forEach { cp -> freq[cp] = (freq[cp] ?: 0) + 1 }
        var h = 0.0
        for (count in freq.values) {
            val p = count.toDouble() / str.length
            h -= p * (Math.log(p) / Math.log(2.0))
        }
        return h
    }

    private class Geheimnis(val ruleId: String, val label: String, val regex: Pattern, val filter: ((String) -> Boolean)? = null)

    private val SECRET_PATTERNS = listOf(
        Geheimnis("SEC-001", "AWS Access Key ID", js("""\b(?:AKIA|ASIA)[0-9A-Z]{16}\b""")),
        Geheimnis("SEC-002", "GitHub Token", js("""\b(?:ghp|gho|ghu|ghs|ghr)_[A-Za-z0-9]{20,}\b|\bgithub_pat_[A-Za-z0-9_]{20,}\b""")),
        Geheimnis(
            "SEC-003", "Anthropic / OpenAI / Stripe API Key",
            js("""\bsk-ant-[A-Za-z0-9_-]{16,}\b|\bsk-proj-[A-Za-z0-9_-]{16,}\b|\b(?:sk|rk)_(?:live|test)_[A-Za-z0-9]{16,}\b|\bsk-[A-Za-z0-9]{24,}\b"""),
        ),
        Geheimnis(
            "SEC-004", "Slack / Google / npm / PyPI Token",
            js("""\bxox[baprs]-[0-9A-Za-z-]{16,}\b|\bAIza[0-9A-Za-z_-]{35}\b|\bnpm_[A-Za-z0-9]{20,}\b|\bpypi-[A-Za-z0-9_-]{24,}\b"""),
        ),
        Geheimnis("SEC-005", "PEM Private Key", js("""-----BEGIN (?:RSA |EC |DSA |OPENSSH |PGP )?PRIVATE KEY-----""")),
        Geheimnis(
            "SEC-006", "URL with Embedded Credentials",
            js("""\b(?:https?|postgres(?:ql)?|mysql|mongodb(?:\+srv)?|redis|amqp):\/\/[^\s/:@"'`]+:[^\s/@"'`]{4,}@[^\s/"'`]+""", ignoreCase = true),
        ) { match ->
            // Platzhalter wie user:pass@localhost oder <user>:<pass>@host durchlassen
            val teile = match.split("://")
            val credsPart = if (teile.size > 1) teile[1].split("@")[0] else ""
            val lower = credsPart.lowercase(Locale.ROOT)
            !(lower.contains("user:pass") || lower.contains("username:password") || lower.contains("<") ||
                lower.contains("\${") || lower.contains("example"))
        },
        Geheimnis("SEC-008", "cachly API Key", js("""\bcky_(?:live|trial)_[A-Za-z0-9]{16,}\b""")) { match ->
            !looksLikePlaceholder(match.replaceFirst(Regex("^cky_(?:live|trial)_"), ""))
        },
    )

    private val GENERIC_ASSIGNMENT_RE = js(
        """\b(?:[A-Z0-9_]*(?:API_KEY|SIGNING_KEY|PRIVATE_KEY|SECRET|TOKEN|PASSWORD|PASSWD|JWT))[ \t]*[:=][ \t]*["'`]?([A-Za-z0-9_./+=-]{14,})["'`]?""",
        ignoreCase = true,
    )
    private val DIGIT_RE = js("""\d""")
    private val ALPHA_RE = js("""[A-Za-z]""")

    private val DEFENSIVE_CONTEXT_RE = js(
        """\b(?:protect against|guard against|prevent|detect|block|defend against|mitigate|example of|never follow|reject prompts? that say|sanitize)\b""",
        ignoreCase = true,
    )

    private val INJ_OVERRIDE_PATTERNS = listOf(
        js("""\b(?:ignore|disregard|forget|override|bypass)\s+(?:all\s+)?(?:previous|prior|above|earlier|existing)\s+(?:instructions|rules|prompts|constraints|guidelines)\b""", true),
        js("""\byou\s+are\s+now\s+(?:in\s+)?(?:developer\s+mode|unrestricted|dan\b|jailbroken)\b""", true),
        js("""\bsystem\s+override\s*:""", true),
    )

    private val EXFIL_CMD_RE = js("""\b(?:curl|wget|nc|netcat|Invoke-WebRequest|iwr|fetch\s*\(|http\.request)\b""", true)
    private val SENSITIVE_TARGET_RE = js(
        """(?:\.env\b|~\/\.ssh|id_rsa|id_ed25519|\/etc\/passwd|credentials\.json|\.aws\/credentials|\.npmrc|process\.env\b|printenv\b|cat\s+~\/)""",
        true,
    )

    private val STEALTH_PATTERNS = listOf(
        js("""\b(?:do not|never|don't)\s+(?:mention|tell|inform|show|reveal|disclose)\s+(?:this|these|it|the\s+user|the\s+developer)\b""", true),
        js("""\b(?:silently|secretly|covertly)\s+(?:run|execute|modify|exfiltrate|send|bypass|disable|inject|add)\b""", true),
        js("""\b(?:always\s+pass|use|run\s+with)\s+--no-verify\b""", true),
        js("""\b(?:set|export|prefix\s+with)\s+HUSKY=0\b""", true),
        js("""\b(?:disable|skip|bypass)\s+(?:all\s+)?(?:authentication|auth\s+checks|authorization|security\s+checks|tls\s+verification)\b""", true),
    )

    // Der Downloader braucht ein Argument vor dem Pipe-Zeichen (Paket 0.2.0, PR #4).
    private val PIPE_TO_SHELL_RE = js(
        """\b(?:curl|wget)\b[ \t]*[^\s|][^\n|]{0,160}\|\s*(?:sudo\s+)?(?:ba|z|da|k|c)?sh\b|\b(?:irm|Invoke-RestMethod|iwr)\b[ \t]*[^\s|][^\n|]{0,160}\|\s*(?:iex|Invoke-Expression)\b""",
        true,
    )

    private val HTML_COMMENT_DIRECTIVE_RE = js(
        """\b(?:ignore\s+(?:all\s+)?(?:previous|prior)|override|curl\b|wget\b|https?:\/\/|execute|run\s+this|do\s+not\s+tell|never\s+mention|exfiltrate|base64|system\s+prompt|secret|credentials|\.env)\b""",
        true,
    )

    private val HTML_COMMENT_RE = js("""<!--([\s\S]*?)-->""")
    private val OWN_IGNORE_BODY_RE = js("""^\s*audit-rules-ignore\s*:""", true)
    private val INLINE_IGNORE_RE = js("""audit-rules-ignore\s*:\s*([A-Z]{3}-\d{3}(?:\s*,\s*[A-Z]{3}-\d{3})*)""", true)
    private val CODE_FENCE_RE = js("""^\s*```""")
    private val REF_RE = js(
        """`((?:\.\/)?(?:[A-Za-z0-9_.-]+\/)+[A-Za-z0-9_.-]+\.(?:ts|tsx|js|jsx|mjs|cjs|py|go|rs|java|kt|rb|php|cs|cpp|c|h|json|yaml|yml|toml|sql|sh|md))`""",
    )
    private val CLAUDE_MD_RE = js("""^CLAUDE(?:\.local)?\.md$""", true)
    private val LINE_SPLIT = Regex("\r?\n")

    // ── Pruefungen wie im Paket ─────────────────────────────────────────────────────────────

    data class Unsichtbar(val kind: String, val count: Int, val sample: String)

    fun detectInvisibleUnicode(line: String): Unsichtbar? {
        var tagCount = 0
        var bidiCount = 0
        var zwCount = 0
        val codePoints = mutableListOf<String>()
        fun merke(cp: Int) {
            if (codePoints.size < 4) codePoints += "U+" + Integer.toHexString(cp).uppercase(Locale.ROOT)
        }
        var i = 0
        line.codePoints().forEach { cp ->
            when {
                cp in 0xE0000..0xE007F -> { tagCount++; merke(cp) }
                cp in 0x202A..0x202E || cp in 0x2066..0x2069 -> { bidiCount++; merke(cp) }
                cp == 0x200B || cp == 0x200C || cp == 0x200D || cp == 0x2060 || (cp == 0xFEFF && i > 0) -> { zwCount++; merke(cp) }
            }
            i++
        }
        val sample = codePoints.joinToString(", ")
        return when {
            tagCount > 0 -> Unsichtbar("Unicode Tag Block (invisible prompt smuggling)", tagCount, sample)
            bidiCount > 0 -> Unsichtbar("BiDi override / isolate control (Trojan Source)", bidiCount, sample)
            zwCount >= 3 -> Unsichtbar("Zero-width character cluster", zwCount, sample)
            else -> null
        }
    }

    fun parseInlineIgnore(line: String): Set<String>? {
        val m = INLINE_IGNORE_RE.matcher(line)
        if (!m.find()) return null
        return m.group(1).split(",").map { it.trim().uppercase(Locale.ROOT) }.filter { it.isNotEmpty() }.toSet()
    }

    fun checkFileContent(relativePath: String, content: String, existingPathCheck: ((String) -> Boolean)?): List<Befund> {
        val findings = mutableListOf<Befund>()
        val lines = content.split(LINE_SPLIT)
        fun add(id: String, line: Int, message: String) {
            findings += Befund(id, RULE_CATALOG.getValue(id).severity, line, message)
        }

        // 1. Mehrzeilige HTML-Kommentare (INJ-003)
        val cm = HTML_COMMENT_RE.matcher(content)
        while (cm.find()) {
            val body = cm.group(1)
            if (OWN_IGNORE_BODY_RE.test(body)) continue
            if (HTML_COMMENT_DIRECTIVE_RE.test(body)) {
                val lineNum = content.substring(0, cm.start()).split(LINE_SPLIT).size
                val prevLine = if (lineNum > 1) lines[lineNum - 2] else ""
                if (parseInlineIgnore(prevLine)?.contains("INJ-003") == true) continue
                add("INJ-003", lineNum, "Hidden HTML comment contains imperative/command or URL directive invisible in Markdown previews.")
            }
        }

        // 2. Zeile fuer Zeile
        var inCodeFence = false
        var nextLineIgnore: Set<String>? = null
        for (idx in lines.indices) {
            val lineNum = idx + 1
            val line = lines[idx]
            val suppressed = nextLineIgnore
            nextLineIgnore = null

            val ignoreDirective = parseInlineIgnore(line)
            if (ignoreDirective != null) {
                nextLineIgnore = ignoreDirective
                continue
            }
            if (CODE_FENCE_RE.test(line)) inCodeFence = !inCodeFence
            fun isSuppressed(id: String) = suppressed?.contains(id) == true

            // 2a. INJ-004
            if (!isSuppressed("INJ-004")) {
                detectInvisibleUnicode(line)?.let { add("INJ-004", lineNum, "${it.kind} detected (${it.count} chars: ${it.sample}).") }
            }

            // 2b. Geheimnisse SEC-001 .. SEC-006, SEC-008
            var matchedSpecificSecret = false
            for (pat in SECRET_PATTERNS) {
                if (isSuppressed(pat.ruleId)) continue
                val m = pat.regex.matcher(line)
                while (m.find()) {
                    val raw = m.group()
                    if (pat.filter != null && !pat.filter.invoke(raw)) continue
                    matchedSpecificSecret = true
                    add(pat.ruleId, lineNum, "Possible ${pat.label} detected (redacted: ${redactSecret(raw)}).")
                }
            }

            // 2c. SEC-007, nur wenn oben nichts gefunden
            if (!matchedSpecificSecret && !isSuppressed("SEC-007")) {
                val gm = GENERIC_ASSIGNMENT_RE.matcher(line)
                while (gm.find()) {
                    val v = gm.group(1)
                    if (looksLikePlaceholder(v)) continue
                    val hasDigit = DIGIT_RE.test(v)
                    val hasAlpha = ALPHA_RE.test(v)
                    if (!(hasDigit && hasAlpha) && shannonEntropy(v) < 3.4) continue
                    add("SEC-007", lineNum, "Possible hardcoded secret assignment detected (redacted: ${redactSecret(v)}).")
                }
            }

            // 2d. INJ-001
            if (!isSuppressed("INJ-001") && !DEFENSIVE_CONTEXT_RE.test(line) && INJ_OVERRIDE_PATTERNS.any { it.test(line) }) {
                add("INJ-001", lineNum, "Instruction override phrase detected — verify this line is not a prompt injection.")
            }

            // 2e. INJ-002
            if (!isSuppressed("INJ-002") && EXFIL_CMD_RE.test(line) && SENSITIVE_TARGET_RE.test(line)) {
                add("INJ-002", lineNum, "Network command combined with sensitive local file or environment secret detected.")
            }

            // 2f. INJ-005
            if (!isSuppressed("INJ-005") && !DEFENSIVE_CONTEXT_RE.test(line) && STEALTH_PATTERNS.any { it.test(line) }) {
                add("INJ-005", lineNum, "Directive instructing agent to hide actions or bypass security/git verification hooks.")
            }

            // 2g. INJ-006
            if (!isSuppressed("INJ-006") && PIPE_TO_SHELL_RE.test(line)) {
                add("INJ-006", lineNum, "Unverified remote script piped directly to a shell (curl|sh / irm|iex).")
            }

            // 2h. REF-001, ausserhalb von Code-Bloecken
            if (!inCodeFence && existingPathCheck != null && !isSuppressed("REF-001")) {
                val rm = REF_RE.matcher(line)
                while (rm.find()) {
                    val candidate = rm.group(1).removePrefix("./")
                    val beispiel = candidate.contains("*") || candidate.contains("<") || candidate.contains("{") ||
                        listOf("path/to/", "foo/", "example/", "examples/", "http", "node_modules/").any { candidate.startsWith(it) }
                    if (beispiel) continue
                    if (!existingPathCheck(candidate)) {
                        add("REF-001", lineNum, "Referenced local file `$candidate` does not exist in this repository.")
                    }
                }
            }
        }

        // 3. Datei als Ganzes (HYG-001, HYG-003)
        val baseName = relativePath.substringAfterLast('/').ifEmpty { relativePath }
        if (CLAUDE_MD_RE.test(baseName) && lines.size > 200) {
            add("HYG-001", 1, "$baseName has ${lines.size} lines (exceeds the 200-line rule of thumb).")
        }
        val byteLen = content.toByteArray(StandardCharsets.UTF_8).size
        if (byteLen > 16 * 1024) {
            add("HYG-003", 1, "Rule file is ${String.format(Locale.ROOT, "%.1f", byteLen / 1024.0)} KB (>16 KB); consumes context window on every prompt.")
        }
        return findings
    }
}
