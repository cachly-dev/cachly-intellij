package dev.cachly.brain

import java.io.File

/**
 * Writes the Cachly onboarding files for a project, mirroring the VS Code
 * extension (sdk/vscode) and the MCP autopilot (sdk/mcp). Idempotent and
 * non-destructive: instruction files use HTML markers so only our section is
 * replaced; .mcp.json merges the cachly server while preserving others.
 *
 * Files written into the project root (or its git root):
 *  - .mcp.json, .junie/mcp/mcp.json, .junie/guidelines.md
 *  - CLAUDE.md, AGENTS.md, .github/copilot-instructions.md,
 *    .windsurfrules, .clinerules  (same marked brain block)
 *  - .cursor/rules/cachly.mdc  (frontmatter + brain block, alwaysApply)
 *  - .git/hooks/post-commit  (CLS — Continuous Learning Stream)
 *
 * Cross-Harness Tier A — see docs/make_cachly_great_again.md §6.7.
 */
object CachlyInstructionWriter {

    internal const val BRAIN_START = "<!-- cachly-brain-start -->"
    internal const val BRAIN_END = "<!-- cachly-brain-end -->"
    private const val CI_BRAIN_MARKER = "cachly-brain"

    /**
     * Was mit dem Schluessel im Heimordner geschah. In KEINEM Fall steht er danach in einer
     * Projektdatei.
     */
    enum class HeimAblage {
        /** Neu in ~/.cachly/credentials.json geschrieben. */
        GESCHRIEBEN,
        /** Lag schon so dort. */
        UNVERAENDERT,
        /** Dort liegt ein ANDERER Schluessel; nichts wurde veraendert. Der Mensch entscheidet. */
        KONFLIKT,
        /** Nicht schreibbar (z. B. Heimordner gesperrt). */
        FEHLER,
    }

    /**
     * [bereinigt]: Projektdateien, aus denen ein Schluessel entfernt wurde, den eine
     * aeltere Fassung (bis 0.8.6) dort abgelegt hatte.
     * [nochImProjekt]: Projektdateien, die einen solchen Schluessel noch tragen und deshalb
     * nicht angefasst wurden, weil er (noch) nicht im Heimordner liegt. Wird er dort
     * abgelegt (siehe [HeimAblage.KONFLIKT]), raeumt ein zweiter Lauf von [writeAll] auf.
     */
    data class Result(
        val written: List<String>,
        val skipped: List<String>,
        val heim: HeimAblage = HeimAblage.UNVERAENDERT,
        val bereinigt: List<String> = emptyList(),
        val nochImProjekt: List<String> = emptyList(),
    )

    /** Walk up from [start] to find the directory containing a `.git` entry. */
    fun findGitRoot(start: File): File? {
        var dir: File? = start.absoluteFile
        while (dir != null) {
            if (File(dir, ".git").exists()) return dir
            dir = dir.parentFile
        }
        return null
    }

    /** Ein echter Schluessel: nicht leer, kein Platzhalter wie `${user_config.api_key}` oder YOUR_API_KEY. */
    internal fun echterSchluessel(v: Any?): String? {
        val k = (v as? String)?.trim() ?: return null
        if (k.isEmpty() || k == "YOUR_API_KEY" || k.contains('←') || Regex("""^\$\{[^}]*}$""").matches(k)) return null
        return k
    }

    private fun credentialsDatei(heim: File) = File(heim, ".cachly/credentials.json")

    private fun leseCredentials(heim: File): MutableMap<String, Any?>? = runCatching {
        val datei = credentialsDatei(heim)
        if (datei.exists()) parseJsoncObject(datei.readText().trimStart(Char(0xFEFF))) else null
    }.getOrNull()

    /** Der Schluessel, der im Heimordner liegt, oder null. Wirft nie. */
    internal fun leseHeimSchluessel(heim: File): String? = echterSchluessel(leseCredentials(heim)?.get("apiKey"))

    /**
     * Legt den Schluessel in `<heim>/.cachly/credentials.json` ab — dieselbe
     * Datei und dasselbe Format ({"apiKey", "instanceId"}), aus der der
     * MCP-Server ihn liest (sdk/mcp/src/credentials.ts, resolveApiKey: nach
     * CACHLY_JWT und vor Projektdateien).
     *
     * Warum (11.10.2026): Bis 0.8.3 stand CACHLY_JWT im Klartext in .mcp.json
     * und .junie/mcp/mcp.json IM PROJEKT — Dateien, die oft mit committet
     * werden. Der MCP-Server haelt den Schluessel seit GROW-033 aus
     * Projektdateien heraus; das Plugin zog nicht nach.
     *
     * Liegt dort schon ein ANDERER Schluessel, bleibt er stehen und es kommt
     * [HeimAblage.KONFLIKT] zurueck: Der Server wuerde sonst mit dem falschen
     * Konto sprechen. Bis 0.8.6 schrieb writeAll den Schluessel dann "wie
     * bisher" ins Projekt — genau die Datei, die `git add .` einsammelt
     * (12.10.2026). Jetzt kommt er auch dann NICHT ins Projekt; der Mensch
     * entscheidet (SetupBrainAction), und mit [ersetzen] = true wird der
     * gespeicherte Schluessel ersetzt.
     */
    internal fun legeSchluesselImHeimAb(
        apiKey: String,
        instanceId: String,
        heim: File,
        ersetzen: Boolean = false,
    ): HeimAblage = runCatching {
        val key = echterSchluessel(apiKey) ?: return@runCatching HeimAblage.FEHLER
        val datei = credentialsDatei(heim)
        val alt = leseCredentials(heim)
        val altKey = echterSchluessel(alt?.get("apiKey"))
        val instanz = instanceId.trim().takeIf { it.isNotEmpty() }

        val inhalt: Map<String, Any?> = if (altKey == key) {
            // Derselbe Schluessel: nur die Instanz nachtragen, wenn sie fehlt. Eine vorhandene
            // bleibt — sie gehoert zu diesem Konto.
            if (instanz == null || echterSchluessel(alt?.get("instanceId")) != null) return@runCatching HeimAblage.UNVERAENDERT
            LinkedHashMap(alt).apply { put("apiKey", key); put("instanceId", instanz) }
        } else {
            if (altKey != null && !ersetzen) return@runCatching HeimAblage.KONFLIKT
            // Neuer Schluessel: eine alte Instanz daneben waere eine falsche Paarung (sie kann zu
            // einem anderen Konto gehoeren) — wie saveApiKey im MCP-Server.
            linkedMapOf<String, Any?>("apiKey" to key).apply { if (instanz != null) put("instanceId", instanz) }
        }
        schreibeCredentials(datei, inhalt)
        HeimAblage.GESCHRIEBEN
    }.getOrDefault(HeimAblage.FEHLER)

    private fun schreibeCredentials(datei: File, inhalt: Map<String, Any?>) {
        datei.parentFile.mkdirs()
        val tmp = File(datei.parentFile, "credentials.json.tmp")
        tmp.writeText(toJson(inhalt, 0))
        // Nur fuer den Besitzer lesbar (wie chmod 0600 im MCP-Server; unter Windows best effort).
        tmp.setReadable(false, false); tmp.setReadable(true, true)
        tmp.setWritable(false, false); tmp.setWritable(true, true)
        java.nio.file.Files.move(
            tmp.toPath(), datei.toPath(),
            java.nio.file.StandardCopyOption.REPLACE_EXISTING,
        )
    }

    /**
     * Tauscht NUR die Instanz-ID in `<heim>/.cachly/credentials.json`, und nur,
     * wenn dort genau [alteId] steht. Eine andere ID gehoert zu einem anderen
     * Setup (anderes Konto, anderes Brain) und bleibt. Schluessel und alle
     * anderen Felder bleiben unveraendert. Wirft nie; true = geaendert.
     */
    internal fun ersetzeHeimInstanz(alteId: String, neueId: String, heim: File): Boolean = runCatching {
        val alt = leseCredentials(heim) ?: return@runCatching false
        val neu = neueId.trim()
        if (neu.isEmpty() || (alt["instanceId"] as? String)?.trim() != alteId.trim()) return@runCatching false
        schreibeCredentials(credentialsDatei(heim), LinkedHashMap(alt).apply { put("instanceId", neu) })
        true
    }.getOrDefault(false)

    /** Wie [legeSchluesselImHeimAb], nur ja/nein: Liegt der Schluessel jetzt im Heimordner? (AiAssistantAnbindung) */
    internal fun speichereSchluesselImHeim(apiKey: String, instanceId: String, heim: File): Boolean =
        legeSchluesselImHeimAb(apiKey, instanceId, heim).let { it == HeimAblage.GESCHRIEBEN || it == HeimAblage.UNVERAENDERT }

    /** Der Schluessel, den eine aeltere Fassung in den cachly-Eintrag einer MCP-Datei geschrieben hat. */
    private fun schluesselImMcpEintrag(config: Map<String, Any?>): String? {
        val eintrag = (config["mcpServers"] as? Map<*, *>)?.get("cachly") as? Map<*, *>
        return echterSchluessel((eintrag?.get("env") as? Map<*, *>)?.get("CACHLY_JWT"))
    }

    private val HOOK_SCHLUESSEL = Regex("""process\.env\.CACHLY_JWT = '((?:[^'\\]|\\.)*)'""")
    private val HOOK_ESCAPE = Regex("""\\(.)""")

    /** Der Schluessel, den eine aeltere Fassung in ein Hook-Skript geschrieben hat (`process.env.CACHLY_JWT = '...'`). */
    internal fun schluesselImHookSkript(text: String): String? =
        echterSchluessel(HOOK_SCHLUESSEL.find(text)?.groupValues?.get(1)?.let { raw -> HOOK_ESCAPE.replace(raw) { it.groupValues[1] } })

    fun writeAll(
        projectPath: String,
        baseUrl: String,
        apiKey: String,
        instanceId: String,
        heim: File = File(System.getProperty("user.home")),
    ): Result {
        val start = File(projectPath)
        val root = findGitRoot(start) ?: start
        val written = mutableListOf<String>()
        val skipped = mutableListOf<String>()
        val bereinigt = mutableListOf<String>()
        val nochImProjekt = mutableListOf<String>()
        // Der Schluessel kommt in den Heimordner und NIE ins Projekt — auch nicht, wenn dort ein
        // anderer Schluessel liegt oder der Heimordner nicht beschreibbar ist (Ergebnis KONFLIKT / FEHLER;
        // dann fragt SetupBrainAction). Altbestand (Schluessel aus 0.8.6 und frueher) wird nur
        // entfernt, wenn er jetzt im Heimordner liegt: so geht nichts verloren.
        val ablage = legeSchluesselImHeimAb(apiKey, instanceId, heim)
        val heimSchluessel = leseHeimSchluessel(heim)
        fun darfRaus(alt: String) = alt == heimSchluessel

        // 1. MCP server configs — merge the cachly server, preserve everything else.
        //    .mcp.json                is read by Claude Code.
        //    .junie/mcp/mcp.json      is read by Junie in JetBrains IDEs (project
        //                             scope, same "mcpServers" format; JetBrains
        //                             docs: junie.jetbrains.com/docs/junie-cli-mcp-configuration.html).
        //    Until 0.8.3 only the first was written, so Junie — the agent that
        //    ships with the IDE this plugin runs in — never saw the Brain.
        //    JetBrains AI Assistant reads MCP servers from its settings only, not
        //    from a project file; /docs/jetbrains says how to paste the block there.
        for (rel in listOf(".mcp.json", ".junie/mcp/mcp.json")) {
            runCatching {
                val mcpFile = File(root, rel)
                mcpFile.parentFile?.mkdirs()
                val existing = if (mcpFile.exists()) parseJsoncObject(mcpFile.readText()) else mutableMapOf()
                val altSchluessel = schluesselImMcpEintrag(existing)
                if (altSchluessel != null && !darfRaus(altSchluessel)) {
                    // Der Schluessel liegt (noch) nicht im Heimordner: Datei in Ruhe lassen, sonst ginge er verloren.
                    nochImProjekt.add(rel)
                    return@runCatching
                }
                @Suppress("UNCHECKED_CAST")
                val servers = (existing["mcpServers"] as? MutableMap<String, Any?>) ?: mutableMapOf()
                servers["cachly"] = linkedMapOf(
                    "command" to "npx",
                    "args" to listOf("-y", "@cachly-dev/mcp-server@latest"),
                    // Adresse und Instanz, nie der Schluessel: der Server findet ihn selbst
                    // (resolveApiKey: Umgebung, dann ~/.cachly/credentials.json).
                    "env" to linkedMapOf<String, String>().apply {
                        put("CACHLY_API_URL", baseUrl)
                        put("CACHLY_BRAIN_INSTANCE_ID", instanceId)
                    },
                )
                existing["mcpServers"] = servers
                mcpFile.writeText(toJson(existing, 0))
                written.add(rel)
                if (altSchluessel != null) bereinigt.add(rel)
            }.onFailure { skipped.add(rel) }
        }

        // 2. Instruction/rules files — same marked brain block in each. CLAUDE.md
        //    (Claude Code), AGENTS.md (Codex/agents), copilot-instructions.md
        //    (Copilot), .windsurfrules (Windsurf), .clinerules (Cline) are shared
        //    root files → append/replace, never clobber the user's content.
        val block = "$BRAIN_START\n${buildBrainBlock(instanceId)}$BRAIN_END"
        File(root, ".github").mkdirs()
        // JetBrains AI Assistant (11.10.2026): keine Hooks, aber Projektregeln in
        // .aiassistant/rules/*.md. Laut Hilfe 2026.2 werden sie "by default ...
        // automatically added to each chat session" — die Datei wirkt ohne Klick.
        File(root, ".aiassistant/rules").mkdirs()
        val targets = listOf(
            File(root, "CLAUDE.md"),
            File(root, "AGENTS.md"),
            File(root, ".github/copilot-instructions.md"),
            File(root, ".windsurfrules"),
            File(root, ".clinerules"),
            File(root, ".aiassistant/rules/cachly.md"),
        ) + listOfNotNull(
            // Junie liest .junie/guidelines.md (wie die MCP-Einrichtung): nur wo .junie/ da ist.
            // Fremder Text bleibt, unser Block wird angehaengt oder ersetzt.
            File(root, ".junie/guidelines.md").takeIf { File(root, ".junie").isDirectory },
        )
        for (file in targets) {
            runCatching {
                val existing = if (file.exists()) file.readText() else ""
                val updated = when {
                    existing.contains(BRAIN_START) && existing.contains(BRAIN_END) -> {
                        val before = existing.substring(0, existing.indexOf(BRAIN_START))
                        val after = existing.substring(existing.indexOf(BRAIN_END) + BRAIN_END.length)
                        before + block + after
                    }
                    existing.isNotBlank() -> existing.trimEnd() + "\n\n" + block + "\n"
                    else -> block + "\n"
                }
                file.writeText(updated)
                written.add(file.relativeTo(root).path.replace('\\', '/'))
            }.onFailure { skipped.add(file.name) }
        }

        // 2b. Cursor: .cursor/rules/cachly.mdc — needs YAML frontmatter (alwaysApply)
        //     so the block is active every request. Frontmatter sits outside the
        //     brain markers, so idempotent marker-replacement leaves it intact.
        runCatching {
            val cursorDir = File(root, ".cursor/rules").apply { mkdirs() }
            val mdc = File(cursorDir, "cachly.mdc")
            val frontmatter = "---\n" +
                "description: Cachly AI Brain — persistent memory protocol (recall before tasks, learn after fixes)\n" +
                "alwaysApply: true\n" +
                "---\n\n"
            val existing = if (mdc.exists()) mdc.readText() else ""
            val updated = when {
                existing.contains(BRAIN_START) && existing.contains(BRAIN_END) -> {
                    val before = existing.substring(0, existing.indexOf(BRAIN_START))
                    val after = existing.substring(existing.indexOf(BRAIN_END) + BRAIN_END.length)
                    before + block + after
                }
                existing.isNotBlank() -> existing.trimEnd() + "\n\n" + block + "\n"
                else -> frontmatter + block + "\n"
            }
            mdc.writeText(updated)
            written.add(".cursor/rules/cachly.mdc")
        }.onFailure { skipped.add(".cursor/rules/cachly.mdc") }

        // 3. CLS git post-commit hook
        runCatching {
            val gitDir = File(root, ".git")
            if (gitDir.isDirectory) {
                val hooks = File(gitDir, "hooks").apply { mkdirs() }
                val hook = File(hooks, "post-commit")
                val existing = if (hook.exists()) hook.readText() else ""
                if (existing.contains("cachly CLS")) {
                    // 03.11.2026 (jetbrains-cls-hook-drops-lessons): den alten, kaputten Block erneuern.
                    val erneuert = erneuereAltenClsHook(existing, instanceId, baseUrl)
                    if (erneuert != null) {
                        hook.writeText(erneuert)
                        written.add(".git/hooks/post-commit")
                    } else {
                        skipped.add(".git/hooks/post-commit")
                    }
                } else {
                    val script = buildClsHook(instanceId, baseUrl)
                    if (existing.isNotBlank()) {
                        hook.writeText(existing.trimEnd() + "\n\n" + script + "\n")
                    } else {
                        hook.writeText(script + "\n")
                        runCatching { hook.setExecutable(true, false) }
                    }
                    written.add(".git/hooks/post-commit")
                }
            }
        }.onFailure { skipped.add(".git/hooks/post-commit") }

        // 3b. Ambient Recall hooks — .claude/hooks/*.mjs + settings.json merge.
        // Dieselben Dateien wie sdk/mcp/src/ambient-hooks.ts (installAmbientHooks):
        // Skripte aus der Vorlage, das Buendel daneben. Users who run Claude Code
        // in the IDE terminal get push-based memory (session briefing, per-prompt
        // recall, file briefing, auto-learn) automatically.
        runCatching {
            val hookDir = File(root, ".claude/hooks").apply { mkdirs() }
            val events = linkedMapOf(
                "SessionStart" to "cachly-ambient-session-start.mjs",
                "UserPromptSubmit" to "cachly-ambient-prompt-submit.mjs",
                "PreToolUse" to "cachly-ambient-pre-tool.mjs",
                "Stop" to "cachly-ambient-stop.mjs",
            )
            val timeouts = mapOf("SessionStart" to 30, "UserPromptSubmit" to 10, "PreToolUse" to 10, "Stop" to 60)
            var changedAny = false
            // Buendel zuerst: ein Skript, das schon laeuft, darf es nie vermissen.
            val buendel = hookRessource(HOOK_BUENDEL)
            val buendelDatei = File(hookDir, HOOK_BUENDEL)
            if (!buendelDatei.exists() || buendelDatei.readText() != buendel) {
                buendelDatei.writeText(buendel)
                changedAny = true
            }
            for ((event, name) in events) {
                val f = File(hookDir, name)
                val altSchluessel = if (f.exists()) schluesselImHookSkript(f.readText()) else null
                if (altSchluessel != null && !darfRaus(altSchluessel)) {
                    // Wie bei .mcp.json: ein Skript mit einem Schluessel, der nicht im Heimordner liegt, bleibt stehen.
                    nochImProjekt.add(".claude/hooks/$name")
                    continue
                }
                // Nie ein Schluessel im Skript: ambient-recall liest ihn aus der Umgebung oder
                // aus ~/.cachly/credentials.json.
                val script = buildAmbientHook(event, instanceId, baseUrl) + "\n"
                if (!f.exists() || f.readText() != script) {
                    f.writeText(script)
                    runCatching { f.setExecutable(true, false) }
                    changedAny = true
                    if (altSchluessel != null) bereinigt.add(".claude/hooks/$name")
                }
            }

            val settingsFile = File(root, ".claude/settings.json")
            val before = if (settingsFile.exists()) settingsFile.readText() else ""
            val settings = if (before.isNotBlank()) parseJsoncObject(before) else mutableMapOf()
            @Suppress("UNCHECKED_CAST")
            val hooksMap = (settings["hooks"] as? MutableMap<String, Any?>) ?: mutableMapOf()
            for ((event, name) in events) {
                // Upgrade-safe: drop any prior cachly-ambient group, keep foreign hooks.
                val groups = ((hooksMap[event] as? List<Any?>) ?: emptyList()).filterNot { g ->
                    val hooks = ((g as? Map<*, *>)?.get("hooks") as? List<*>) ?: emptyList<Any?>()
                    hooks.isNotEmpty() && hooks.all { h ->
                        (((h as? Map<*, *>)?.get("command")) as? String ?: "").contains(".claude/hooks/cachly-ambient-")
                    }
                }.toMutableList()
                val entry = linkedMapOf<String, Any?>()
                if (event == "PreToolUse") entry["matcher"] = "Edit|Write|MultiEdit|NotebookEdit"
                // `node "<script>"` — one command string that /bin/sh (macOS/Linux,
                // Windows+Git-Bash) and PowerShell (native Windows) run alike. Der Pfad
                // geht ueber ${CLAUDE_PROJECT_DIR} wie in MCP 0.10.228 und VS Code
                // 0.12.16 (#938): ein absoluter Pfad bricht, sobald der Ordner umzieht
                // oder die Datei mit dem Repo auf einen anderen Rechner geht.
                entry["hooks"] = listOf(
                    linkedMapOf(
                        "type" to "command",
                        "command" to "node \"\${CLAUDE_PROJECT_DIR}/.claude/hooks/$name\"",
                        "timeout" to timeouts[event],
                    ),
                )
                groups.add(entry)
                hooksMap[event] = groups
            }
            settings["hooks"] = hooksMap
            val after = toJson(settings, 0)
            if (after != before) {
                settingsFile.parentFile.mkdirs()
                settingsFile.writeText(after)
                changedAny = true
            }
            if (changedAny) written.add(".claude/hooks (Ambient Recall)") else skipped.add(".claude/hooks (Ambient Recall)")
        }.onFailure { skipped.add(".claude/hooks (Ambient Recall)") }

        // 3c. Hooks, die oben stehen blieben, brauchen den eigenen Server trotzdem: der Git-Hook von `setup` oder
        //     VS Code und ein Skript mit einem Schluessel, der noch nicht im Heimordner liegt.
        for (rel in HookAdresse.zieheNach(root, baseUrl, instanceId, apiKey, heim)) {
            skipped.remove(rel)
            written.add(rel)
        }

        // 4. CI scaffold — auto-detect GitHub vs GitLab and write the matching config.
        //    Eine vorhandene Datei bleibt; fehlt darin nur der eigene Server, kommt er dazu.
        runCatching {
            val adresse = HookAdresse.eigene(baseUrl)
            fun ergaenze(rel: String, datei: File, existing: String) {
                val neu = HookAdresse.setzeInCi(existing, adresse)
                if (neu == existing) { skipped.add(rel); return }
                datei.writeText(neu)
                written.add(rel)
            }
            when (detectGitRemoteHost(root)) {
                "github" -> {
                    val wf = File(root, ".github/workflows/cachly.yml")
                    if (wf.exists()) {
                        ergaenze(".github/workflows/cachly.yml", wf, wf.readText())
                    } else {
                        wf.parentFile.mkdirs()
                        wf.writeText(HookAdresse.setzeInCi(buildGithubWorkflow(instanceId), adresse))
                        written.add(".github/workflows/cachly.yml")
                    }
                }
                "gitlab" -> {
                    val ci = File(root, ".gitlab-ci.yml")
                    val existing = if (ci.exists()) ci.readText() else ""
                    if (existing.contains(CI_BRAIN_MARKER)) {
                        ergaenze(".gitlab-ci.yml", ci, existing)
                    } else {
                        val block = HookAdresse.setzeInCi(buildGitlabInclude(instanceId), adresse)
                        ci.writeText(if (existing.isNotBlank()) existing.trimEnd() + "\n\n" + block else block)
                        written.add(".gitlab-ci.yml")
                    }
                }
                else -> { /* no recognizable remote — write nothing */ }
            }
        }.onFailure { skipped.add("ci-config") }

        return Result(written, skipped, ablage, bereinigt, nochImProjekt)
    }

    /** Detect whether origin points at GitHub or GitLab by reading .git/config. */
    fun detectGitRemoteHost(root: File): String? {
        val cfg = File(root, ".git/config")
        if (!cfg.isFile) return null
        val text = runCatching { cfg.readText().lowercase() }.getOrNull() ?: return null
        val urls = Regex("""url\s*=\s*(.+)""").findAll(text).map { it.groupValues[1] }.toList()
        return when {
            urls.any { it.contains("gitlab") } -> "gitlab"
            urls.any { it.contains("github") } -> "github"
            else -> null
        }
    }

    private fun buildGithubWorkflow(instanceId: String): String = """
        # $CI_BRAIN_MARKER: auto-generated by the Cachly Brain IntelliJ plugin.
        # Learns from merged commits and predicts PR failures. Set CACHLY_API_KEY in
        # your repo secrets (Settings -> Secrets and variables -> Actions).
        name: Cachly Brain

        on:
          push:
            branches: [main]
          pull_request:

        jobs:
          learn:
            if: github.event_name == 'push'
            runs-on: ubuntu-latest
            steps:
              - uses: actions/checkout@v4
                with:
                  fetch-depth: 20
              - uses: cachly-dev/cachly-action@main
                with:
                  mode: learn
                  api-key: ${'$'}{{ secrets.CACHLY_API_KEY }}
                  instance-id: $instanceId

          scan:
            if: github.event_name == 'pull_request'
            runs-on: ubuntu-latest
            steps:
              - uses: actions/checkout@v4
              - uses: cachly-dev/cachly-action@main
                with:
                  mode: scan
                  api-key: ${'$'}{{ secrets.CACHLY_API_KEY }}
                  instance-id: $instanceId
                  pr-number: ${'$'}{{ github.event.number }}
                  pr-title: ${'$'}{{ github.event.pull_request.title }}
                  pr-body: ${'$'}{{ github.event.pull_request.body }}
    """.trimIndent() + "\n"

    private fun buildGitlabInclude(instanceId: String): String = """
        # $CI_BRAIN_MARKER: auto-generated by the Cachly Brain IntelliJ plugin.
        # Set CACHLY_API_KEY (masked) in Settings -> CI/CD -> Variables.
        include:
          - remote: 'https://raw.githubusercontent.com/cachly-dev/cachly-action/main/templates/cachly.gitlab-ci.yml'

        variables:
          CACHLY_INSTANCE_ID: "$instanceId"

        cachly-learn:
          extends: .cachly_learn
          rules:
            - if: '${'$'}CI_COMMIT_BRANCH == ${'$'}CI_DEFAULT_BRANCH'

        cachly-scan:
          extends: .cachly_scan
          rules:
            - if: '${'$'}CI_PIPELINE_SOURCE == "merge_request_event"'
    """.trimIndent() + "\n"

    /**
     * Node-Programm fuer den Git-Hook (03.11.2026, jetbrains-cls-hook-drops-lessons).
     * Es liest Instanz, Nachricht, Hash und Dateien aus Umgebungsvariablen und baut das
     * JSON selbst. So steht die Commit-Nachricht nie im Shell- oder JS-Text.
     * Das JSON geht als EIN Argument an cls-ingest, ohne dass je eine Shell es zerlegt:
     * node startet npx-cli.js (liegt neben node) direkt mit process.execPath. Frueher lief
     * es unter Windows ueber npx.cmd und damit ueber cmd.exe, das die Anfuehrungszeichen
     * im JSON nicht versteht. Die zwei anderen Installer (MCP, VS Code) rufen
     * execFileSync("npx") und scheitern unter Windows still (npx ist dort npx.cmd). Ohne
     * npx-cli.js gibt es unter Windows keinen sicheren Weg (cls-ingest liest nur argv[3],
     * keine Datei): dann passiert nichts, statt abgeschnittenes JSON zu senden.
     *
     * Seit 24.12.2026: Pfade roh (core.quotePath=false, sonst kommt `M\303\274ller.ts` an) und je
     * Zeile einer; die Nachricht kuerzt node, weil `cut` auf Linux mitten im Umlaut schneidet.
     * Es darf kein Apostroph enthalten, denn im Hook steht es in einfachen Anfuehrungszeichen.
     *
     * Zeitgrenze 30 s wie CLS_NODE_PROGRAM in sdk/mcp/src/cls-hook.ts (04.11.2026, bis 0.9.8: 8 s).
     * Der erste npx-Start nach jeder neuen MCP-Version laedt das Paket, gemessen bis 22,5 s; mit
     * 8 s brach er ab, und die Lektion dieses Commits ging verloren. Der Hook laeuft im
     * Hintergrund, die laengere Grenze haelt niemanden auf. ClsHookTest vergleicht sie mit MCP.
     */
    internal val CLS_NODE_PROGRAMM = """try{var e=process.env,f=require("fs"),p=require("path"),c=require("child_process"),j=JSON.stringify({instance_id:e.CLS_ID,source:"git_commit",payload:{message:Array.from(e.CLS_MSG||"").slice(0,200).join(""),sha:e.CLS_SHA||"",files:(e.CLS_FILES||"").split(String.fromCharCode(10)).filter(Boolean)}}),a=["-y","@cachly-dev/mcp-server@latest","cls-ingest",j],o={stdio:"ignore",timeout:30000},d=p.dirname(process.execPath),k=[p.join(d,"node_modules","npm","bin","npx-cli.js"),p.join(d,"..","lib","node_modules","npm","bin","npx-cli.js")].filter(function(x){return f.existsSync(x)})[0];if(k)c.execFileSync(process.execPath,[k].concat(a),o);else if(process.platform!=="win32")c.execFileSync("npx",a,o)}catch(x){}"""

    /** Kern des Hooks ohne Kopfzeile und ohne `exit`; auch zum Erneuern alter Hooks gebraucht. */
    private fun clsHookKern(instanceId: String, baseUrl: String): String {
        // Die ID steht in doppelten Anfuehrungszeichen im Shell-Skript: nur harmlose Zeichen.
        val id = instanceId.filter { it.isLetterOrDigit() || it == '-' || it == '_' }
        val kern = listOf(
            "# cachly CLS — Continuous Learning Stream (installed by Cachly IntelliJ plugin)",
            "# Runs silently on every commit to keep your brain up to date.",
            "CLS_ID=\"$id\"",
            "CLS_SHA=\$(git rev-parse HEAD 2>/dev/null || echo \"\")",
            "CLS_MSG=\$(git log -1 --pretty=%B 2>/dev/null | head -1 | cut -c1-1000)",
            "CLS_FILES=\$(git -c core.quotePath=false diff-tree --no-commit-id -r --name-only HEAD 2>/dev/null | head -n 300)",
            "export CLS_ID CLS_SHA CLS_MSG CLS_FILES",
            "node -e '$CLS_NODE_PROGRAMM' >/dev/null 2>&1 &",
        ).joinToString("\n")
        return checkNotNull(HookAdresse.setze(kern, HookAdresse.eigene(baseUrl)))
    }

    /** [baseUrl] ohne Vorgabe: Fehlt die Adresse im Hook, geht der Schluessel eines eigenen Servers an api.cachly.dev. */
    internal fun buildClsHook(instanceId: String, baseUrl: String): String =
        "#!/bin/sh\n" + clsHookKern(instanceId, baseUrl) + "\nexit 0"

    /** Alter Hook (bis 0.10.x): Nachricht im Quelltext, kaputt unter Windows und bei Apostroph. */
    private val ALTER_CLS_BLOCK = Regex(
        """# cachly CLS[^\n]*\n(?:# Runs silently[^\n]*\n)?CACHLY_INSTANCE=[^\n]*\nSHA=[^\n]*\nMSG=[^\n]*\nFILES=[^\n]*\nnode -e [^\n]*""",
    )

    /**
     * Block ab 0.9.7 (Programm aus Umgebungsvariablen). Weicht er vom aktuellen ab, etwa mit der
     * Zeitgrenze 8 s bis 0.9.8 oder einer anderen Instanz, wird er ersetzt (04.11.2026).
     */
    private val CLS_BLOCK_AB_097 = Regex(
        """# cachly CLS — Continuous Learning Stream \(installed by Cachly IntelliJ plugin\)\n# Runs silently[^\n]*\nCLS_ID=[^\n]*\nCLS_SHA=[^\n]*\nCLS_MSG=[^\n]*\nCLS_FILES=[^\n]*\nexport CLS_ID[^\n]*\nnode -e '[^\n]*' >/dev/null 2>&1 &""",
    )

    /** Ersetzt einen alten oder abweichenden Hook-Block durch den neuen. Gibt null zurueck, wenn nichts zu erneuern ist. */
    internal fun erneuereAltenClsHook(vorhanden: String, instanceId: String, baseUrl: String): String? {
        val text = vorhanden.replace("\r\n", "\n")
        // Die Muster kennen die Zeile mit der Adresse nicht: erst herausnehmen, der neue Kern bringt sie mit.
        val ohneAdresse = HookAdresse.setze(text, null) ?: text
        val m = ALTER_CLS_BLOCK.find(ohneAdresse) ?: CLS_BLOCK_AB_097.find(ohneAdresse) ?: return null
        return ohneAdresse.replaceRange(m.range, clsHookKern(instanceId, baseUrl)).takeIf { it != text }
    }

    /** Das Hook-Buendel: eine Datei ohne node_modules, liegt neben den Skripten in .claude/hooks/. */
    internal const val HOOK_BUENDEL = "cachly-ambient-einblendung.mjs"
    private const val HOOK_VORLAGE = "cachly-ambient-vorlage.mjs"
    private const val VORLAGE_EREIGNIS = "__CACHLY_EREIGNIS__"
    private const val VORLAGE_INSTANZ = "__CACHLY_INSTANZ__"

    /**
     * Eine Datei aus den Plugin-Ressourcen unter hooks/. Beide Dateien schreibt
     * sdk/mcp/scripts/plugin-hooks-schreiben.mjs (npm run plugin-hooks:write);
     * Waechter: sdk/mcp/src/__tests__/plugin-hooks.test.ts und HookVorlageTest.kt.
     */
    internal fun hookRessource(name: String): String =
        CachlyInstructionWriter::class.java.getResourceAsStream("/hooks/$name")
            ?.use { it.readBytes().toString(Charsets.UTF_8) }
            ?: throw IllegalStateException("cachly hook resource hooks/$name missing from the plugin")

    /**
     * One Ambient Recall hook script (v5), byte-identical with what MCP `setup`
     * and VS Code write, so every installer upgrades the same scripts in place.
     *
     * 04.11.2026: bis 0.9.7 stand hier eine eigene Abschrift, die bei v3 stehen
     * blieb — jeder Prompt startete `npx @cachly-dev/mcp-server@latest
     * ambient-recall`, gemessen 7,7 s warm und 17,1 s kalt bei 10 s Grenze. Kalt
     * kam also nie eine Einblendung an. Jetzt fuellt das Plugin die Vorlage aus
     * sdk/mcp aus (Escaping wie jsString in ambient-hooks.ts); das Skript laedt
     * das Buendel daneben im selben Prozess. Kein Schluessel im Skript.
     *
     * Ein eigener Server ([baseUrl]) steht mit im Skript (HookAdresse), ohne Vorgabe fuer den Parameter: Bis 0.10.3
     * fehlte er, und Prompts und Schluessel gingen an api.cachly.dev.
     */
    fun buildAmbientHook(event: String, instanceId: String, baseUrl: String): String {
        fun js(v: String) = v.replace("\\", "\\\\").replace("'", "\\'")
        val skript = hookRessource(HOOK_VORLAGE).removeSuffix("\n")
            .replace(VORLAGE_EREIGNIS, js(event))
            .replace(VORLAGE_INSTANZ, js(instanceId))
        return checkNotNull(HookAdresse.setze(skript, HookAdresse.eigene(baseUrl)))
    }

    enum class RegelErgebnis { NEU, AKTUALISIERT, GLEICH, FREMD, FEHLER }

    /**
     * Schreibt `.aiassistant/rules/cachly.md` mit demselben Brain-Block wie alle
     * anderen Anweisungsdateien (buildBrainBlock). Eine Datei ohne unsere Marken
     * gehoert jemand anderem und bleibt unberuehrt (FREMD). Eigene Dateien werden
     * nur bei Abweichung neu geschrieben. Wirft nie.
     */
    internal fun schreibeAiAssistantRegel(root: File, instanceId: String): RegelErgebnis = runCatching {
        val datei = File(root, ".aiassistant/rules/cachly.md")
        val block = "$BRAIN_START\n${buildBrainBlock(instanceId)}$BRAIN_END"
        if (datei.exists()) {
            val alt = datei.readText()
            if (!(alt.contains(BRAIN_START) && alt.contains(BRAIN_END))) return@runCatching RegelErgebnis.FREMD
            val neu = alt.substring(0, alt.indexOf(BRAIN_START)) + block +
                alt.substring(alt.indexOf(BRAIN_END) + BRAIN_END.length)
            if (neu == alt) return@runCatching RegelErgebnis.GLEICH
            datei.writeText(neu)
            return@runCatching RegelErgebnis.AKTUALISIERT
        }
        datei.parentFile?.mkdirs()
        datei.writeText(block + "\n")
        RegelErgebnis.NEU
    }.getOrDefault(RegelErgebnis.FEHLER)

    fun buildBrainBlock(instanceId: String): String = """
## Cachly AI Brain — Always Active

The Brain MCP server runs automatically. Instance: `$instanceId`

---

### AT THE START of every new conversation (mandatory — first thing, before anything else):
If your context already holds a cachly briefing (a `<cachly-memory>` block injected at session start, as the cachly hooks in Claude Code do), read it and start on the task. It already lists the matching lessons, and more are injected with every prompt. Do not call session_start or smart_recall for the same thing again. Only if none of the injected lessons fits the task, call smart_recall once.
Otherwise call both in ONE message, side by side (parallel tool calls, not one after the other):
```
session_start(instance_id="$instanceId", workspace_path="<absolute path to this project>", focus="<first topic the user mentioned>")
smart_recall(instance_id="$instanceId", query="<what you are about to do>")
```
Tool results are usually collapsed for the user, so show them in one line what cachly found: copy the 🧠 line at the top of the result.
If a lesson fits the task, name it in one sentence ("Your brain knows this pattern — [lesson].") and use it. Do not repeat the whole briefing.
If the brain is empty or has 0 lessons, seed it once:
```
brain_from_git(instance_id="$instanceId", repo_path="<workspace_path>", limit=100)
```

### BEFORE every task (mandatory):
Where lessons are injected with each prompt, read them. Otherwise, for each later task in the same conversation, call smart_recall again with that task as the query.

### AFTER every fix, deploy, or discovery, and AT THE END of every conversation (mandatory):
Store the lesson and close the session in ONE message, side by side (parallel tool calls):
```
learn_from_attempts(instance_id="$instanceId", topic="<category:keyword>", outcome="success"|"failure",
  what_worked="<decisive fact first: number, address, command>", what_failed="...", severity="critical"|"major"|"minor",
  file_paths=["..."], commands=["..."], tags=["..."])
session_end(instance_id="$instanceId", summary="<one sentence: what was done>", files_changed=["..."])
```
More fixes later in the same conversation: learn_from_attempts again; session_end only once, at the very end.

### WHEN the user corrects you or states a standing rule (mandatory, right away):
"always do X", "never Y again", "why did you do X again?": store it before you go on. session_start shows it at the top of every later session.
```
learn_from_attempts(instance_id="$instanceId", topic="rule:<keyword>", outcome="success",
  what_worked="<the rule in the user's words>", severity="critical", tags=["rule"])
```

### WHEN debugging any error (mandatory before grepping/reading files):
```
causal_trace(instance_id="$instanceId", problem="<exact error or symptom>")
```
If a known fix exists in the Brain, use it directly. Skip research if Brain has the answer.

### BEFORE any risky operation (deploy, migration, dependency upgrade):
```
brain_predict(instance_id="$instanceId", context="<what you are about to do>")
```
Report predicted failure risks to the user before proceeding.

### Half-finished code rule:
Never commit code that does not compile. Run `tsc --noEmit` / `go build ./...` before every commit.
""".trimStart()

    // ── Minimal JSONC-tolerant parser + JSON writer (object/array/string/number/bool/null) ──

    fun parseJsoncObject(text: String): MutableMap<String, Any?> {
        val stripped = stripComments(text.trimStart('\uFEFF'))
        if (stripped.isBlank()) return mutableMapOf()
        val parser = JsoncParser(stripped)
        val parsed = parser.parseValue()
        parser.expectEnd()
        @Suppress("UNCHECKED_CAST")
        return (parsed as? MutableMap<String, Any?>) ?: mutableMapOf()
    }

    /** Strip // line and /* */ block comments that are outside string literals. */
    private fun stripComments(text: String): String {
        val sb = StringBuilder(text.length)
        var i = 0
        var inStr = false
        while (i < text.length) {
            val c = text[i]
            if (inStr) {
                sb.append(c)
                if (c == '\\' && i + 1 < text.length) { sb.append(text[i + 1]); i += 2; continue }
                if (c == '"') inStr = false
                i++
                continue
            }
            when {
                c == '"' -> { inStr = true; sb.append(c); i++ }
                c == '/' && i + 1 < text.length && text[i + 1] == '/' -> {
                    while (i < text.length && text[i] != '\n') i++
                }
                c == '/' && i + 1 < text.length && text[i + 1] == '*' -> {
                    i += 2
                    while (i + 1 < text.length && !(text[i] == '*' && text[i + 1] == '/')) i++
                    i += 2
                }
                else -> { sb.append(c); i++ }
            }
        }
        return sb.toString()
    }

    private class JsoncParser(val s: String) {
        var i = 0
        fun parseValue(): Any? {
            skipWs()
            if (i >= s.length) throw IllegalArgumentException("Unexpected end of JSON input at index $i")
            return when (s[i]) {
                '{' -> parseObject()
                '[' -> parseArray()
                '"' -> parseString()
                't', 'f' -> parseBool()
                'n' -> parseNull()
                '-', in '0'..'9' -> parseNumber()
                else -> throw IllegalArgumentException("Unexpected character '${s[i]}' at index $i")
            }
        }
        fun expectEnd() {
            skipWs()
            if (i < s.length) throw IllegalArgumentException("Unexpected trailing character '${s[i]}' at index $i")
        }
        private fun parseObject(): MutableMap<String, Any?> {
            val map = linkedMapOf<String, Any?>()
            i++ // {
            skipWs()
            if (i >= s.length) throw IllegalArgumentException("Unterminated JSON object")
            if (s[i] == '}') { i++; return map }
            while (true) {
                skipWs()
                if (i >= s.length) throw IllegalArgumentException("Unterminated JSON object")
                if (s[i] != '"') throw IllegalArgumentException("Expected string key at index $i")
                val key = parseString()
                skipWs()
                if (i >= s.length || s[i] != ':') throw IllegalArgumentException("Expected ':' at index $i")
                i++ // :
                map[key] = parseValue()
                skipWs()
                if (i >= s.length) throw IllegalArgumentException("Unterminated JSON object")
                when (s[i]) {
                    ',' -> {
                        i++
                        skipWs()
                        if (i >= s.length) throw IllegalArgumentException("Unterminated JSON object")
                        if (s[i] == '}') { i++; break }
                    }
                    '}' -> { i++; break }
                    else -> throw IllegalArgumentException("Expected ',' or '}' at index $i, found '${s[i]}'")
                }
            }
            return map
        }
        private fun parseArray(): MutableList<Any?> {
            val list = mutableListOf<Any?>()
            i++ // [
            skipWs()
            if (i >= s.length) throw IllegalArgumentException("Unterminated JSON array")
            if (s[i] == ']') { i++; return list }
            while (true) {
                list.add(parseValue())
                skipWs()
                if (i >= s.length) throw IllegalArgumentException("Unterminated JSON array")
                when (s[i]) {
                    ',' -> {
                        i++
                        skipWs()
                        if (i >= s.length) throw IllegalArgumentException("Unterminated JSON array")
                        if (s[i] == ']') { i++; break }
                    }
                    ']' -> { i++; break }
                    else -> throw IllegalArgumentException("Expected ',' or ']' at index $i, found '${s[i]}'")
                }
            }
            return list
        }
        private fun parseString(): String {
            val sb = StringBuilder()
            i++ // opening "
            while (i < s.length && s[i] != '"') {
                if (s[i] == '\\') {
                    i++
                    if (i >= s.length) throw IllegalArgumentException("Unterminated escape sequence in string")
                    when (s[i]) {
                        'n' -> sb.append('\n')
                        't' -> sb.append('\t')
                        'r' -> sb.append('\r')
                        'b' -> sb.append('\b')
                        'f' -> sb.append('\u000C')
                        '"' -> sb.append('"')
                        '\\' -> sb.append('\\')
                        '/' -> sb.append('/')
                        'u' -> {
                            if (i + 4 >= s.length) throw IllegalArgumentException("Incomplete \\u escape at index $i")
                            val hex = s.substring(i + 1, i + 5)
                            val code = hex.toIntOrNull(16)
                                ?: throw IllegalArgumentException("Invalid \\u escape '\\u$hex' at index $i")
                            sb.append(code.toChar())
                            i += 4
                        }
                        else -> sb.append(s[i])
                    }
                } else {
                    sb.append(s[i])
                }
                i++
            }
            if (i >= s.length || s[i] != '"') throw IllegalArgumentException("Unterminated JSON string")
            i++ // closing "
            return sb.toString()
        }
        private fun parseBool(): Boolean = when {
            s.startsWith("true", i) -> { i += 4; true }
            s.startsWith("false", i) -> { i += 5; false }
            else -> throw IllegalArgumentException("Invalid boolean literal at index $i")
        }
        private fun parseNull(): Any? {
            if (s.startsWith("null", i)) {
                i += 4
                return null
            }
            throw IllegalArgumentException("Invalid literal at index $i")
        }
        private fun parseNumber(): Any {
            val start = i
            while (i < s.length && (s[i].isDigit() || s[i] in "-+.eE")) i++
            val str = s.substring(start, i)
            if (str.isEmpty()) throw IllegalArgumentException("Expected number at index $start")
            return try {
                if (str.contains('.') || str.contains('e') || str.contains('E')) str.toDouble()
                else str.toLongOrNull() ?: str.toDouble()
            } catch (_: NumberFormatException) {
                throw IllegalArgumentException("Invalid number '$str' at index $start")
            }
        }
        private fun skipWs() { while (i < s.length && s[i].isWhitespace()) i++ }
    }

    internal fun toJson(value: Any?, indent: Int): String {
        val pad = "  ".repeat(indent)
        val padIn = "  ".repeat(indent + 1)
        return when (value) {
            null -> "null"
            is String -> quote(value)
            is Boolean -> value.toString()
            is Int, is Long -> value.toString()
            is Double -> if (value == value.toLong().toDouble()) value.toLong().toString() else value.toString()
            is Map<*, *> -> {
                if (value.isEmpty()) "{}"
                else value.entries.joinToString(",\n", "{\n", "\n$pad}") { (k, v) ->
                    "$padIn${quote(k.toString())}: ${toJson(v, indent + 1)}"
                }
            }
            is List<*> -> {
                if (value.isEmpty()) "[]"
                else value.joinToString(",\n", "[\n", "\n$pad]") { "$padIn${toJson(it, indent + 1)}" }
            }
            else -> quote(value.toString())
        }
    }

    private fun quote(s: String): String {
        val sb = StringBuilder("\"")
        for (c in s) when (c) {
            '"' -> sb.append("\\\"")
            '\\' -> sb.append("\\\\")
            '\n' -> sb.append("\\n")
            '\r' -> sb.append("\\r")
            '\t' -> sb.append("\\t")
            else -> sb.append(c)
        }
        sb.append("\"")
        return sb.toString()
    }
}
