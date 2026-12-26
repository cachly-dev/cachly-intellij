package dev.cachly.brain

import com.google.gson.Gson
import com.google.gson.JsonParser
import com.sun.net.httpserver.HttpServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.net.InetSocketAddress
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.TimeUnit

/**
 * Eigener Server (26.12.2026): Nichts, was das Plugin in ein Projekt schreibt, sendet an api.cachly.dev.
 *
 * Bis 0.10.3 kannten die Hooks den eigenen Server nicht. Prompts und API-Schluessel gingen an api.cachly.dev.
 *
 * Die Netztests starten die geschriebenen Hooks als echte Prozesse, mit einem erfundenen Schluessel.
 * netzprotokoll.cjs schreibt jedes Verbindungsziel mit, auch aus Kindprozessen, und haelt alles Fremde vor der
 * Namensaufloesung auf. Die Gegenprobe mit der Vorgabe zeigt, dass ein Leck im Protokoll steht.
 */
class EigenerServerTest {

    @get:Rule
    val tmp = TemporaryFolder()

    // Alles erfunden. Zu dieser Instanz gibt es auch keinen Vorrat im Temp-Ordner.
    private val schluessel = "cky_live_erfunden00000000000000000"
    private val instanz = "11111111-2222-3333-4444-5555cafe0161"
    private val prompt = "warum schlaegt der deploy der rechnungen fehl"
    private val vorgabe = CachlyApiClient.DEFAULT_API_URL
    private val fern = "https://brain.firma.invalid"

    private val skripte = linkedMapOf(
        "session-start" to """{"hook_event_name":"SessionStart","session_id":"s1","source":"startup"}""",
        "prompt-submit" to """{"hook_event_name":"UserPromptSubmit","session_id":"s1","prompt":"$prompt"}""",
        "pre-tool" to """{"hook_event_name":"PreToolUse","session_id":"s1","tool_name":"Edit","tool_input":{"file_path":"src/Rechnung.kt"}}""",
        "stop" to """{"hook_event_name":"Stop","session_id":"s1","last_assistant_message":"Fixed the deploy bug. The root cause was a missing migration, fixed by running it first."}""",
    )

    // ── Ein eigener Server auf diesem Rechner ────────────────────────────────

    private data class Anfrage(val pfad: String, val auth: String?, val rumpf: String)

    private lateinit var server: HttpServer
    private lateinit var eigener: String
    private val anfragen = CopyOnWriteArrayList<Anfrage>()

    @Before
    fun start() {
        server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        server.createContext("/") { ex ->
            anfragen += Anfrage(ex.requestURI.path, ex.requestHeaders.getFirst("Authorization"), ex.requestBody.bufferedReader().readText())
            val antwort = if (ex.requestURI.path.endsWith("/export")) {
                """{"lessons":[{"topic":"deploy:rechnungen","outcome":"success","what_worked":"erst migrieren, dann deploy","ts":"2026-12-01T00:00:00Z"}]}"""
            } else "{}"
            val bytes = antwort.toByteArray()
            ex.responseHeaders.add("Content-Type", "application/json")
            ex.sendResponseHeaders(200, bytes.size.toLong())
            ex.responseBody.use { it.write(bytes) }
        }
        server.start()
        eigener = "http://127.0.0.1:${server.address.port}"
    }

    @After
    fun stop() = server.stop(0)

    // ── Hilfen ───────────────────────────────────────────────────────────────

    private val heim: File by lazy { tmp.newFolder("heim") }
    private val protokoll: File by lazy { File(tmp.root, "netz.log") }

    private fun kann(vararg befehl: String) = runCatching {
        val p = ProcessBuilder(*befehl).redirectErrorStream(true).start()
        p.inputStream.readBytes()
        p.waitFor(10, TimeUnit.SECONDS) && p.exitValue() == 0
    }.getOrDefault(false)

    /**
     * Fehlt hier ein Programm, ueberspringt sich der Test. In der CI (GitHub setzt CI=true) scheitert er stattdessen:
     * Ein still uebersprungener Netztest waere dort ein gruener Lauf ohne Beweis.
     */
    private fun brauche(vararg programme: String) {
        val fehlen = programme.filterNot { if (it == "sh") kann("sh", "-c", "exit 0") else kann(it, "--version") }
        if (System.getenv("CI") == "true") assertEquals("fehlt in der CI", emptyList<String>(), fehlen)
        assumeTrue("fehlt: $fehlen", fehlen.isEmpty())
    }

    /** Gradle startet Tests im Ordner sdk/intellij; zur Sicherheit nach oben suchen. */
    private fun repoDatei(rel: String): File =
        generateSequence(File("").absoluteFile) { it.parentFile }.map { File(it, rel) }.firstOrNull { it.isFile }
            ?: throw AssertionError("$rel nicht gefunden. Der Vergleich darf nicht still entfallen.")

    private fun projekt(name: String, remote: String? = null): File = tmp.newFolder(name).also {
        File(it, ".git").mkdirs()
        if (remote != null) File(it, ".git/config").writeText("[remote \"origin\"]\n\turl = $remote\n")
    }

    private fun richteEin(projekt: File, server: String) =
        CachlyInstructionWriter.writeAll(projekt.path, server, schluessel, instanz, heim)

    /** Ein Projekt, wie es 0.10.3 hinterliess: Kein Hook kennt den eigenen Server. */
    private fun projektAus0103(name: String): File = projekt(name).also { richteEin(it, vorgabe) }

    private fun hook(projekt: File, name: String) = File(projekt, ".claude/hooks/cachly-ambient-$name.mjs")
    private fun gitHook(projekt: File) = File(projekt, ".git/hooks/post-commit")

    /** Startet [befehl] so, wie Claude Code und git es tun: ohne CACHLY_API_URL und ohne Schluessel in der Umgebung. */
    private fun starte(projekt: File, eingabe: String, vararg befehl: String, umgebung: Map<String, String> = emptyMap()) {
        val schutz = File(javaClass.getResource("/netz/netzprotokoll.cjs")!!.toURI())
        val pb = ProcessBuilder(*befehl).directory(projekt).redirectErrorStream(true)
        val env = pb.environment()
        env.keys.filter { it.startsWith("CACHLY_") || it.startsWith("CLAUDE") || it.uppercase().endsWith("_PROXY") }.forEach { env.remove(it) }
        val temp = tmp.newFolder() // eigener Vorrat je Lauf, sonst fragt der zweite Hook nicht mehr
        for (n in listOf("TMPDIR", "TEMP", "TMP")) env[n] = temp.absolutePath
        env["HOME"] = heim.absolutePath
        env["USERPROFILE"] = heim.absolutePath
        env["CLAUDE_PROJECT_DIR"] = projekt.absolutePath
        env["NODE_OPTIONS"] = "--require \"${schutz.absolutePath.replace('\\', '/')}\""
        env["CACHLY_NETZPROTOKOLL"] = protokoll.absolutePath
        env.putAll(umgebung)
        val p = pb.start()
        runCatching { p.outputStream.use { it.write(eingabe.toByteArray()) } }
        val ausgabe = p.inputStream.bufferedReader().readText()
        assertTrue("${befehl.joinToString(" ")} laeuft ueber 40 s", p.waitFor(40, TimeUnit.SECONDS))
        assertEquals("${befehl.joinToString(" ")}: $ausgabe", 0, p.exitValue())
    }

    /** [erreichbar] false: ohne den Start-Import, denn der fragt einen toten Server 90 s lang im Hintergrund weiter. */
    private fun starteClaudeHooks(projekt: File, erreichbar: Boolean = true) {
        val umgebung = if (erreichbar) emptyMap() else mapOf("CACHLY_STARTWISSEN" to "0")
        for ((name, nutzlast) in skripte) starte(projekt, nutzlast, "node", hook(projekt, name).absolutePath, umgebung = umgebung)
    }

    /** Alle Ziele (host:port). Wartet, bis jeder beobachtete Prozess zu Ende ist, auch die abgekoppelten. */
    private fun ziele(): Set<String> {
        val frist = System.currentTimeMillis() + 40_000
        var groesse = -1L
        var ruhigSeit = System.currentTimeMillis()
        while (System.currentTimeMillis() < frist && System.currentTimeMillis() - ruhigSeit < 1_000) {
            val zeilen = if (protokoll.isFile) protokoll.readLines() else emptyList()
            val laufend = zeilen.count { it.startsWith("start ") } - zeilen.count { it.startsWith("ende ") }
            if (laufend > 0 || protokoll.length() != groesse) ruhigSeit = System.currentTimeMillis()
            groesse = protokoll.length()
            Thread.sleep(100)
        }
        return protokoll.readLines().filter { it.startsWith("ziel ") }.map { it.removePrefix("ziel ") }.toSet()
    }

    private fun pruefeNurEigener() {
        assertEquals(setOf(eigener.removePrefix("http://")), ziele())
        assertTrue("der eigene Server bekam nichts", anfragen.isNotEmpty())
        assertEquals(setOf("Bearer $schluessel"), anfragen.map { it.auth }.toSet())
    }

    // ── Netz: Claude-Hooks ───────────────────────────────────────────────────

    @Test
    fun `alle vier Claude-Hooks senden Prompt und Schluessel nur an den eigenen Server`() {
        brauche("node")
        val p = projekt("frisch")
        richteEin(p, eigener)

        starteClaudeHooks(p)

        pruefeNurEigener()
        // Die Hooks haben wirklich gearbeitet: Bestand geholt, mit dem Prompt gesucht, am Ende gelernt.
        assertTrue(anfragen.any { it.pfad == "/api/v1/instances/$instanz/export" })
        assertTrue(anfragen.any { it.rumpf.contains(prompt) })
        assertTrue(anfragen.any { it.pfad == "/api/v1/instances/$instanz/learn" })
    }

    @Test
    fun `Hooks aus 0_10_3 senden nach dem Nachziehen nur an den eigenen Server`() {
        brauche("node")
        val p = projektAus0103("alt")

        assertEquals(7, HookAdresse.zieheNach(p, eigener, instanz, schluessel, heim).size)
        starteClaudeHooks(p)

        pruefeNurEigener()
        assertTrue(anfragen.any { it.rumpf.contains(prompt) })
    }

    @Test
    fun `ist der eigene Server nicht erreichbar, weicht kein Hook auf api_cachly_dev aus`() {
        brauche("node")
        val p = projekt("fern")
        richteEin(p, fern)

        starteClaudeHooks(p, erreichbar = false)

        assertEquals(setOf("brain.firma.invalid:443"), ziele())
    }

    @Test
    fun `eine unbrauchbare Adresse heisst nichts senden, nicht api_cachly_dev`() {
        brauche("node")
        val p = projekt("kaputt")
        richteEin(p, "brain.firma.local:3001") // das Schema vergessen

        starteClaudeHooks(p, erreichbar = false)

        assertEquals(emptySet<String>(), ziele())
    }

    @Test
    fun `Gegenprobe - ohne eigenen Server steht api_cachly_dev im Protokoll`() {
        brauche("node")
        val p = projektAus0103("vorgabe")

        starteClaudeHooks(p, erreichbar = false)

        assertEquals(setOf("api.cachly.dev:443"), ziele())
        assertTrue(anfragen.isEmpty())
    }

    // ── Netz: Git-Hook ───────────────────────────────────────────────────────

    /**
     * Ein echter Commit. Der Hook startet npx-cli.js neben node; die Attrappe dort waehlt die Adresse wie `cls-ingest`
     * in sdk/mcp/src/index.ts (der Test darunter haelt die Zeile fest) und den Schluessel aus dem Heimordner.
     */
    private fun commit(projekt: File) {
        val bin = tmp.newFolder("bin")
        val windows = System.getProperty("os.name").lowercase().contains("win")
        val node = ProcessBuilder("node", "-p", "process.execPath").start().inputStream.bufferedReader().readText().trim()
        File(node).copyTo(File(bin, if (windows) "node.exe" else "node")).setExecutable(true)
        File(bin, "node_modules/npm/bin/npx-cli.js").apply { parentFile.mkdirs() }.writeText(
            """
            const { apiKey } = JSON.parse(require('fs').readFileSync(require('os').homedir() + '/.cachly/credentials.json', 'utf8'));
            const API_URL = process.env.CACHLY_API_URL ?? 'https://api.cachly.dev';
            const { instance_id } = JSON.parse(process.argv[5]);
            fetch(API_URL + '/api/v1/instances/' + instance_id, { headers: { Authorization: 'Bearer ' + apiKey } }).catch(() => {});
            """.trimIndent(),
        )
        val umgebung = mapOf("PATH" to bin.absolutePath + File.pathSeparator + System.getenv("PATH"))
        fun git(vararg a: String) = starte(
            projekt, "", "git", "-c", "user.name=t", "-c", "user.email=t@t", "-c", "commit.gpgsign=false",
            "-c", "core.hooksPath=.git/hooks", *a, umgebung = umgebung,
        )
        git("init", "-q")
        File(projekt, "Rechnung.kt").writeText("x")
        git("add", "Rechnung.kt")
        git("commit", "-q", "-m", "fix: deploy der rechnungen")
    }

    @Test
    fun `ein Commit sendet den Schluessel nur an den eigenen Server`() {
        brauche("git", "node", "sh")
        val p = projekt("commit")
        richteEin(p, eigener)

        commit(p)

        pruefeNurEigener()
        assertEquals(listOf("/api/v1/instances/$instanz"), anfragen.map { it.pfad })
    }

    @Test
    fun `Gegenprobe - ein Commit ohne eigenen Server geht an api_cachly_dev`() {
        brauche("git", "node", "sh")
        val p = projektAus0103("commit-vorgabe")
        commit(p)
        assertEquals(setOf("api.cachly.dev:443"), ziele())
    }

    @Test
    fun `cls-ingest nimmt die Adresse aus CACHLY_API_URL`() {
        assertTrue(
            "sdk/mcp waehlt die Adresse anders. Git-Hook (HookAdresse) und Attrappe (commit) anpassen.",
            repoDatei("sdk/mcp/src/index.ts").readText().contains("let API_URL = process.env.CACHLY_API_URL ?? 'https://api.cachly.dev';"),
        )
    }

    // ── Die Zeile im Hook ────────────────────────────────────────────────────

    @Test
    fun `die Zeile ist Zeichen fuer Zeichen die von MCP und VS Code`() {
        brauche("node")
        val adressen = listOf(
            fern, "https://Brain.Firma.Example/", "https://brain.firma.example:8443//", "https://brain.firma.example:443/",
            "https://brain.firma.example/cachly/", "https://brain.firma.example/it's", "https://mein_server:3001/",
            "http://localhost:3001", "http://10.0.0.5:3001/", "http://[::1]:8080", vorgabe, "$vorgabe/", "",
        )
        val unsere = adressen.map { a ->
            val kopf = "process.env.CACHLY_BRAIN_INSTANCE_ID = 'x';\n"
            HookAdresse.setze(kopf, HookAdresse.eigene(a))!!.removePrefix(kopf).trimEnd('\n').ifEmpty { null }
        }
        for (quelle in listOf("sdk/mcp/src/ambient-hooks.ts", "sdk/vscode/src/lib/ambient.ts")) {
            val ts = repoDatei(quelle).readText().replace("\r\n", "\n")
            fun funktion(name: String) = Regex("""function $name\([\s\S]*?\n}\n""").find(ts)?.value ?: throw AssertionError("$name fehlt in $quelle")
            val js = (funktion("jsString") + funktion("apiZeile")).replace(Regex(""": string(?:\[]| \| undefined)?(?=[){ ])"""), "") +
                "console.log(JSON.stringify(${Gson().toJson(adressen)}.map((a) => apiZeile(a)[0] ?? null)));"
            val datei = tmp.newFile().apply { writeText(js) }
            val lauf = ProcessBuilder("node", "--input-type=commonjs", "-").redirectInput(datei).redirectErrorStream(true)
            lauf.environment().remove("CACHLY_API_URL")
            val aus = lauf.start().inputStream.bufferedReader().readText()
            val ihre = JsonParser.parseString(aus).asJsonArray.map { if (it.isJsonNull) null else it.asString }
            assertEquals(quelle, ihre, unsere)
        }
    }

    @Test
    fun `die Adresse steht hinter der Instanz, bei api_cachly_dev gar nicht`() {
        val skript = CachlyInstructionWriter.buildAmbientHook("Stop", instanz, "$fern/")
        assertTrue(skript, skript.contains("process.env.CACHLY_BRAIN_INSTANCE_ID = '$instanz';\nprocess.env.CACHLY_API_URL ||= '$fern';\nprocess.env.CACHLY_HOOK_EVENT"))
        val git = CachlyInstructionWriter.buildClsHook(instanz, "$fern/")
        assertTrue(git, git.contains("CLS_ID=\"$instanz\"\n[ -n \"\${CACHLY_API_URL:-}\" ] || export CACHLY_API_URL='$fern'\nCLS_SHA="))
        for (keine in listOf(vorgabe, "$vorgabe/", "HTTPS://API.cachly.dev:443", "http://api.cachly.dev", "", "  ")) {
            assertFalse(keine, CachlyInstructionWriter.buildAmbientHook("Stop", instanz, keine).contains("CACHLY_API_URL"))
            assertFalse(keine, CachlyInstructionWriter.buildClsHook(instanz, keine).contains("CACHLY_API_URL"))
        }
    }

    @Test
    fun `Anmeldedaten aus der Adresse kommen nicht ins Projekt`() {
        assertEquals("https://brain.firma.example", HookAdresse.eigene("https://name:wort@brain.firma.example/"))
        assertEquals("https://mein_server:3001", HookAdresse.eigene("https://name:wort@mein_server:3001"))
        assertEquals("https://mein_server:3001", HookAdresse.eigene("https://name:w@rt@mein_server:3001"))
        // Ein @ hinter dem Rechnernamen gehoert nicht dazu. Sonst waere der Server ploetzlich fremd.example.
        assertEquals("https://brain.firma.example", HookAdresse.eigene("https://brain.firma.example?kontakt=a@fremd.example"))
    }

    @Test
    fun `der Git-Hook nimmt die Adresse woertlich, eine gesetzte Umgebung gewinnt`() {
        brauche("sh")
        val boese = "https://brain.firma.example/it's\$(touch gehackt)`touch gehackt`"
        val zeile = HookAdresse.setze("CLS_ID=\"x\"\n", HookAdresse.eigene(boese))!!
        fun lauf(umgebung: String?): String {
            val pb = ProcessBuilder("sh", "-c", "set -eu\n${zeile}printf %s \"\$CACHLY_API_URL\"").directory(tmp.root).redirectErrorStream(true)
            pb.environment().remove("CACHLY_API_URL")
            if (umgebung != null) pb.environment()["CACHLY_API_URL"] = umgebung
            return pb.start().inputStream.bufferedReader().readText()
        }
        assertEquals(boese, lauf(null))
        assertEquals("https://aus-der-shell.example", lauf("https://aus-der-shell.example"))
        assertFalse(File(tmp.root, "gehackt").exists())
    }

    @Test
    fun `setzen ersetzt eine alte Adresse, nimmt sie heraus und laesst fremde Dateien in Ruhe`() {
        for (alt in listOf(CachlyInstructionWriter.buildAmbientHook("Stop", instanz, vorgabe), CachlyInstructionWriter.buildClsHook(instanz, vorgabe))) {
            for (ende in listOf("\n", "\r\n")) {
                val text = alt.replace("\n", ende)
                val mit = HookAdresse.setze(text, "https://a.example")!!
                assertEquals(mit, HookAdresse.setze(mit, "https://a.example"))
                assertEquals(mit.replace("a.example", "b.example"), HookAdresse.setze(mit, "https://b.example"))
                assertEquals(text, HookAdresse.setze(mit, null))
                assertEquals("Zeilenenden gemischt", mit.count { it == '\n' }, mit.split(ende).size - 1)
            }
        }
        assertNull(HookAdresse.setze("#!/bin/sh\necho fertig\n", fern))
    }

    // ── Alles, was "Set Up AI Files" schreibt ────────────────────────────────

    private fun nennenProduktion(projekt: File) = projekt.walkTopDown()
        .filter { it.isFile && it.name != CachlyInstructionWriter.HOOK_BUENDEL } // das Buendel kennt die Vorgabe, die Zeile davor hebt sie auf
        .filter { it.readText().contains("api.cachly.dev") }
        .map { it.relativeTo(projekt).path.replace('\\', '/') }.toList()

    @Test
    fun `keine Datei im Projekt nennt api_cachly_dev, jede mit Adresse nennt den eigenen Server`() {
        val github = projekt("github", "https://github.com/firma/app.git")
        val gitlab = projekt("gitlab", "https://gitlab.com/firma/app.git")
        richteEin(github, fern)
        richteEin(gitlab, fern)

        assertEquals(emptyList<String>(), nennenProduktion(github) + nennenProduktion(gitlab))
        val mitAdresse = skripte.keys.map { ".claude/hooks/cachly-ambient-$it.mjs" } + listOf(".git/hooks/post-commit", ".mcp.json", ".junie/mcp/mcp.json")
        for (rel in mitAdresse) assertTrue(rel, File(github, rel).readText().contains(fern))
        // Die Action und die GitLab-Vorlage senden sonst Schluessel und PR-Text an api.cachly.dev.
        val workflow = File(github, ".github/workflows/cachly.yml").readText()
        assertEquals(2, workflow.split("          api-key: \${{ secrets.CACHLY_API_KEY }}\n          api-url: '$fern'\n").size - 1)
        assertTrue(File(gitlab, ".gitlab-ci.yml").readText().contains("  CACHLY_INSTANCE_ID: \"$instanz\"\n  CACHLY_API_URL: '$fern'\n"))
    }

    @Test
    fun `ein Projekt aus 0_10_3 bekommt den eigenen Server auch in vorhandene Hooks und CI-Dateien`() {
        for ((name, remote) in listOf("gh" to "https://github.com/firma/app.git", "gl" to "https://gitlab.com/firma/app.git")) {
            val alt = projekt("alt-$name", remote).also { richteEin(it, vorgabe) }
            val neu = projekt("neu-$name", remote).also { richteEin(it, fern) }

            val r = richteEin(alt, fern)

            assertEquals(emptyList<String>(), nennenProduktion(alt))
            for (rel in skripte.keys.map { ".claude/hooks/cachly-ambient-$it.mjs" } + listOf(".git/hooks/post-commit", ".github/workflows/cachly.yml", ".gitlab-ci.yml")) {
                val soll = File(neu, rel).takeIf { it.isFile }?.readText()
                assertEquals(rel, soll, File(alt, rel).takeIf { it.isFile }?.readText())
            }
            assertTrue(r.written.toString(), r.written.contains(".git/hooks/post-commit"))
            // Ein zweiter Lauf aendert nichts mehr.
            val vorher = alt.walkTopDown().filter { it.isFile }.associate { it.path to it.readText() }
            assertTrue(richteEin(alt, fern).skipped.contains(".git/hooks/post-commit"))
            assertEquals(vorher, alt.walkTopDown().filter { it.isFile }.associate { it.path to it.readText() })
        }
    }

    @Test
    fun `Start-Import und AI Assistant bekommen den eigenen Server in der Umgebung`() {
        assertEquals(fern, Startwissen.umgebung(fern, schluessel, instanz)["CACHLY_API_URL"])
        val eintrag = AiAssistantAnbindung.serverEintrag(fern, instanz, null, windows = false)
        assertEquals(fern, (eintrag["env"] as Map<*, *>)["CACHLY_API_URL"])
    }

    @Test
    fun `eine Adresse, die der Nutzer selbst in die CI-Datei schrieb, bleibt`() {
        val github = "      - uses: cachly-dev/cachly-action@main\n        with:\n          api-key: x\n"
        val gitlab = "variables:\n  CACHLY_INSTANCE_ID: x\n"
        for ((ohne, eigene) in listOf(github to "          api-url: \${{ vars.BRAIN }}\n", gitlab to "  CACHLY_API_URL: \$BRAIN\n")) {
            assertTrue(HookAdresse.setzeInCi(ohne, fern).contains(fern))
            assertEquals(ohne + eigene, HookAdresse.setzeInCi(ohne + eigene, fern))
        }
    }

    @Test
    fun `in einer CI-Datei bekommt nur cachly die Adresse, nichts Fremdes mit gleichem Namen`() {
        val neu = "NEU"
        val github = """
            jobs:
              lernen:
                steps:
                  - name: Anderer Dienst davor
                    uses: firma/dienst@v1
                    with:
                      api-key: a
                  - name: Lernen
                    uses: cachly-dev/cachly-action@main
                    with:
                      mode: learn
                      api-key: b
                      $neu
                      instance-id: x

                  - uses: firma/dienst@v1
                    with:
                      api-key: c
                  - uses: "cachly-dev/cachly-action@main"
                    with:
                      api-key: d
                      $neu
              ablauf:
                uses: firma/ablauf/.github/workflows/dienst.yml@v1
                with:
                  api-key: e
        """.trimIndent() + "\n"
        // GitLab lehnt die ganze Pipeline ab, wenn eine Komponente eine Eingabe nicht kennt.
        val gitlab = """
            include:
              - component: gitlab.example/firma/dienst@1.0
                inputs:
                  api-key: a
            variables:
              CACHLY_INSTANCE_ID: "x"
              $neu
        """.trimIndent() + "\n"
        for ((vorlage, name) in listOf(github to "api-url", gitlab to "CACHLY_API_URL")) {
            for (ende in listOf("\n", "\r\n")) {
                val soll = vorlage.replace(neu, "$name: '$fern'").replace("\n", ende)
                val alt = vorlage.lines().filterNot { it.trim() == neu }.joinToString(ende)
                assertEquals(soll, HookAdresse.setzeInCi(alt, fern))
                assertEquals(alt, HookAdresse.setzeInCi(alt, null))
            }
        }
    }

    @Test
    fun `der Git-Hook von setup und VS Code bekommt den eigenen Server`() {
        val p = projekt("setup")
        val block = "#!/bin/sh\necho vorher\n# cachly CLS — Continuous Learning Stream v5\n# Runs silently on every commit to keep your brain up to date.\n" +
            "export CACHLY_BRAIN_INSTANCE_ID=\"$instanz\"\nCLS_SHA=x\nexit 0\n"
        gitHook(p).apply { parentFile.mkdirs() }.writeText(block)

        val r = richteEin(p, fern)

        assertEquals(HookAdresse.setze(block, fern), gitHook(p).readText())
        assertTrue(gitHook(p).readText().contains("export CACHLY_API_URL='$fern'"))
        assertTrue(r.written.contains(".git/hooks/post-commit"))
        assertFalse(r.skipped.contains(".git/hooks/post-commit"))
    }

    // ── Nachziehen beim Oeffnen des Projekts ─────────────────────────────────

    private fun zieheNach(projekt: File, server: String = fern, id: String = instanz, key: String = schluessel) =
        HookAdresse.zieheNach(projekt, server, id, key, heim)

    private val mcpDateien = listOf(".mcp.json", ".junie/mcp/mcp.json")

    @Test
    fun `nachziehen aendert genau die fuenf Hooks und die zwei MCP-Dateien, und nur einmal`() {
        val p = projektAus0103("einmal")
        val vorher = p.walkTopDown().filter { it.isFile }.associate { it.relativeTo(p).path.replace('\\', '/') to it.readText() }

        val geaendert = zieheNach(p)

        assertEquals(skripte.keys.map { ".claude/hooks/cachly-ambient-$it.mjs" } + ".git/hooks/post-commit" + mcpDateien, geaendert)
        for ((rel, alt) in vorher) {
            val soll = when (rel) { in mcpDateien -> alt.replace(vorgabe, fern); in geaendert -> HookAdresse.setze(alt, fern); else -> alt }
            assertEquals(rel, soll, File(p, rel).readText())
        }
        assertEquals(emptyList<String>(), zieheNach(p))
        // Der Server zieht um: Die alte Adresse geht, die neue kommt.
        assertEquals(7, zieheNach(p, "https://neu.firma.invalid").size)
        assertEquals(emptyList<String>(), p.walkTopDown().filter { it.isFile && it.readText().contains(fern) }.toList())
    }

    @Test
    fun `der Eintrag von AI Assistant im Heimordner wechselt mit, und der Hinweis sagt, dass er dort neu angehakt werden muss`() {
        val p = projekt("ai")
        val datei = AiAssistantAnbindung.globaleDatei(heim).apply { parentFile.mkdirs() }
        datei.writeText(AiAssistantAnbindung.einfuegeText(AiAssistantAnbindung.serverEintrag(vorgabe, instanz, null, windows = false)))
        assertEquals(listOf(datei.path), zieheNach(p))
        assertTrue(datei.readText(), datei.readText().contains("\"CACHLY_API_URL\": \"$fern\""))
        assertTrue(HookAdresse.hinweis(fern, listOf(datei.path), datei.path).contains("tick cachly again"))
        assertFalse(HookAdresse.hinweis(fern, listOf(".mcp.json"), datei.path).contains("tick cachly again"))
    }

    @Test
    fun `im MCP-Eintrag wechselt nur die Adresse, nie die eines anderen Kontos`() {
        val alle = { _: String?, _: String? -> true }
        val mit = "{\n  // mein Server\n  \"mcpServers\": {\"x\": {\"command\": \"y\"}, \"cachly\": {\"command\": \"npx\", \"env\": {\"CACHLY_API_URL\": \"$vorgabe\", \"A\": \"b\"}}}\n}\n"
        assertEquals(mit.replace(vorgabe, fern), HookAdresse.setzeInMcp(mit, fern, alle))
        // `setup` laesst die Vorgabe weg: Dann kommt die Adresse vor das Brain.
        val ohne = "{\"mcpServers\": {\"cachly\": {\"command\": \"npx\", \"env\": {\"CACHLY_BRAIN_INSTANCE_ID\": \"$instanz\"}}}}"
        val neu = HookAdresse.setzeInMcp(ohne, fern, alle)!!
        assertEquals(neu, HookAdresse.setzeInMcp(ohne, fern) { i, k -> i == instanz && k == null })
        val env = JsonParser.parseString(neu).asJsonObject["mcpServers"].asJsonObject["cachly"].asJsonObject["env"].asJsonObject
        assertEquals(listOf(fern, instanz), listOf("CACHLY_API_URL", "CACHLY_BRAIN_INSTANCE_ID").map { env[it].asString })

        assertNull(HookAdresse.setzeInMcp(mit, fern) { _, _ -> false })
        assertNull(HookAdresse.setzeInMcp(mit.replace(vorgabe, "$fern/"), fern, alle))
        assertNull(HookAdresse.setzeInMcp("{\"mcpServers\": {\"cachly\": {\"url\": \"https://mcp.example\"}}}", fern, alle))
    }

    @Test
    fun `ein Hook fuer ein anderes Brain bekommt den Server nur, wenn er mit dem Schluessel dieser IDE sendet`() {
        val anderes = "99999999-2222-3333-4444-5555cafe0161"
        val p = projektAus0103("anderes")

        // Im Heimordner liegt der Schluessel dieser IDE: Der Hook wuerde ihn an api.cachly.dev senden.
        assertEquals(7, zieheNach(p, id = anderes).size)

        // Dort liegt ein anderer Schluessel: Der Hook gehoert zu einem anderen Konto auf api.cachly.dev.
        val q = projektAus0103("fremd")
        assertEquals(emptyList<String>(), zieheNach(q, id = anderes, key = "cky_live_ein_anderes_konto"))
        assertFalse(hook(q, "stop").readText().contains("CACHLY_API_URL"))
    }

    @Test
    fun `ein Skript aus 0_8_6 mit dem Schluessel dieser IDE bekommt den Server, der Schluessel darin zaehlt`() {
        val p = projekt("alt086")
        val datei = hook(p, "stop").apply { parentFile.mkdirs() }
        datei.writeText("process.env.CACHLY_JWT = '$schluessel';\nprocess.env.CACHLY_BRAIN_INSTANCE_ID = 'andere';\nspawn('npx');\n")
        assertEquals(listOf(".claude/hooks/cachly-ambient-stop.mjs"), zieheNach(p))
        assertTrue(datei.readText().contains("process.env.CACHLY_API_URL ||= '$fern';"))
    }

    @Test
    fun `steht in der IDE api_cachly_dev, bleibt der eigene Server eines Kollegen im Hook`() {
        val p = projekt("kollege").also { richteEin(it, fern) }
        assertEquals(emptyList<String>(), zieheNach(p, server = vorgabe))
        assertEquals(emptyList<String>(), zieheNach(p, server = ""))
        assertTrue(hook(p, "prompt-submit").readText().contains(fern))
    }

    @Test
    fun `ein Server ohne https bekommt seine Hooks, auch wenn das Plugin selbst nicht mit ihm spricht`() {
        val lan = "http://10.0.0.5:3001"
        assertNull(CachlyApiClient.normalizeAndValidateApiUrl(lan))
        val p = projektAus0103("lan")
        assertEquals(7, zieheNach(p, server = lan).size)
        assertTrue(hook(p, "prompt-submit").readText().contains("||= '$lan';"))
    }

    @Test
    fun `ein Git-Hook-Block aus 0_9_6 bekommt den Server und laesst sich danach noch erneuern`() {
        val p = projekt("alt096")
        gitHook(p).apply { parentFile.mkdirs() }.writeText(
            "#!/bin/sh\n# cachly CLS — Continuous Learning Stream (installed by Cachly IntelliJ plugin)\nCACHLY_INSTANCE=\"$instanz\"\n" +
                "SHA=\$(git rev-parse HEAD)\nMSG=\$(git log -1)\nFILES=\$(git diff-tree HEAD)\nnode -e \"try{}catch(e){}\" 2>/dev/null &\nexit 0\n",
        )
        assertEquals(listOf(".git/hooks/post-commit"), zieheNach(p))
        assertTrue(gitHook(p).readText().contains("export CACHLY_API_URL='$fern'"))
        richteEin(p, fern)
        assertEquals(CachlyInstructionWriter.buildClsHook(instanz, fern) + "\n", gitHook(p).readText())
    }

    @Test
    fun `der Hinweis nennt beide Server, die Dateien und den naechsten Schritt`() {
        val text = HookAdresse.hinweis("https://a.example/<x>", listOf(".git/hooks/post-commit"))
        for (teil in listOf("api.cachly.dev", "https://a.example/&lt;x&gt;", ".git/hooks/post-commit", "create a new API key")) assertTrue(text, text.contains(teil))
    }
}
