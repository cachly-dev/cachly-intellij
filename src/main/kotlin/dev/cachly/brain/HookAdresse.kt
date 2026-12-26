package dev.cachly.brain

import com.intellij.notification.NotificationGroupManager
import com.intellij.notification.NotificationType
import com.intellij.openapi.application.ApplicationManager
import com.intellij.openapi.project.Project
import com.intellij.openapi.vfs.LocalFileSystem
import java.io.File
import java.net.URI

/**
 * Die Adresse eines eigenen Servers in allem, was das Plugin ins Projekt schreibt und was ohne die IDE laeuft:
 * die Skripte fuer Claude Code, der Git-Hook, die CI-Dateien und die MCP-Eintraege.
 *
 * WARUM (26.12.2026): Diese Programme sehen weder die Einstellungen der IDE noch das env aus .mcp.json. Fehlt die
 * Adresse, nehmen sie die Vorgabe des MCP-Pakets, api.cachly.dev. Bis 0.10.3 gingen so Prompts und API-Schluessel
 * eines eigenen Servers dorthin. MCP und VS Code tragen die Adresse seit PR #2010 in die Claude-Skripte ein; die
 * Zeile hier ist dieselbe (EigenerServerTest vergleicht sie).
 *
 * REGEL: Im Hook steht, was der Nutzer eingetragen hat. Ist das keine brauchbare Adresse, sendet der Hook nichts.
 * Auf api.cachly.dev faellt er nur zurueck, wenn kein eigener Server eingetragen ist.
 */
internal object HookAdresse {

    /**
     * Die Adresse fuer den Hook; null heisst api.cachly.dev, dann braucht er keine. Schreibweise wie `new URL()` in
     * apiZeile (sdk/mcp/src/ambient-hooks.ts): Schema und Rechner klein, ohne Standard-Port und ohne `/` am Ende.
     * Anmeldedaten in der Adresse (`https://name:wort@…`) kommen nicht mit, denn die Skripte werden oft eingecheckt.
     */
    fun eigene(apiUrl: String?): String? {
        val roh = apiUrl.orEmpty().filter { it >= ' ' }.trim().trimEnd('/').replace(ANMELDEDATEN, "")
        if (roh.isEmpty()) return null
        val u = runCatching { URI(roh) }.getOrNull()
        val schema = u?.scheme?.lowercase()
        val rechner = u?.host?.lowercase()
        if (rechner == null || (schema != "https" && schema != "http")) return roh
        if (rechner == "api.cachly.dev") return null
        val port = if (u.port == -1 || u.port == (if (schema == "https") 443 else 80)) "" else ":${u.port}"
        return "$schema://$rechner$port${u.rawPath.orEmpty().trimEnd('/')}"
    }

    /** Alles bis zum letzten @ vor dem ersten `/`, `?` oder `#`, wie bei `new URL()`. */
    private val ANMELDEDATEN = Regex("""(?<=//)[^/?#]*@""")

    // Die Zeile mit der Instanz. Dahinter gehoert die Adresse.
    private val JS_INSTANZ = Regex("""^process\.env\.CACHLY_BRAIN_INSTANCE_ID = '(.*)';\r?\n""", RegexOption.MULTILINE)

    /** `CLS_ID` (bis 0.9.6 `CACHLY_INSTANCE`) schreibt dieses Plugin, `export …` schreiben `setup` und VS Code. */
    private val SH_INSTANZ =
        Regex("""^(?:CLS_ID|CACHLY_INSTANCE|export CACHLY_BRAIN_INSTANCE_ID)="(.*)"\r?\n""", RegexOption.MULTILINE)

    private const val JS_ANFANG = "process.env.CACHLY_API_URL ||= '"
    private const val SH_ANFANG = "[ -n \"\${CACHLY_API_URL:-}\" ] || export CACHLY_API_URL='"
    private val ADRESSE = Regex("^(?:${Regex.escape(JS_ANFANG)}|${Regex.escape(SH_ANFANG)}).*\\r?\\n", RegexOption.MULTILINE)

    private fun instanzZeile(text: String): MatchResult? = JS_INSTANZ.find(text) ?: SH_INSTANZ.find(text)

    /**
     * Setzt die Adresse in ein Claude-Skript oder den Git-Hook, ersetzt eine alte oder nimmt sie heraus ([adresse]
     * null). Eine schon gesetzte Umgebungsvariable gewinnt, wie bei MCP und VS Code. null: kein Hook von cachly.
     */
    fun setze(text: String, adresse: String?): String? {
        val ohne = ADRESSE.replace(text, "")
        val instanz = instanzZeile(ohne) ?: return null
        if (adresse == null) return ohne
        val zeile = if (instanz.value.startsWith("process.env")) {
            JS_ANFANG + adresse.replace("\\", "\\\\").replace("'", "\\'") + "';"
        } else {
            SH_ANFANG + adresse.replace("'", "'\\''") + "'"
        }
        return ohne.replaceRange(instanz.range, instanz.value + zeile + (if (instanz.value.endsWith("\r\n")) "\r\n" else "\n"))
    }

    private val CI_ACTION = Regex("""^([ \t]*(?:-[ \t]+)?)uses:[ \t]*["']?cachly-dev/""")
    private val CI_STELLE = Regex("""^([ \t]+)(api-key|CACHLY_INSTANCE_ID):""")

    /**
     * Dasselbe fuer die CI-Dateien: `api-url` fuer die GitHub-Action, `CACHLY_API_URL` fuer die GitLab-Vorlage. Beide
     * senden sonst den Schluessel und den Text des Pull Requests an api.cachly.dev. Eine Adresse, die schon dasteht, bleibt.
     *
     * `api-key` zaehlt nur im Schritt der cachly-Action. Eine fremde Action oder GitLab-Komponente kann ebenso heissen;
     * die Adresse geht sie nichts an, und GitLab lehnt bei einer unbekannten Eingabe die ganze Pipeline ab.
     */
    fun setzeInCi(text: String, adresse: String?): String {
        if (adresse == null) return text
        val wert = "'" + adresse.replace("'", "''") + "'"
        val ende = if (text.contains("\r\n")) "\r\n" else "\n"
        val zeilen = text.split("\n")
        // Zum Schritt der Action gehoert alles unter `uses:`, was nicht weiter links steht.
        val schritte = zeilen.indices.mapNotNull { i ->
            val spalte = CI_ACTION.find(zeilen[i])?.groupValues?.get(1)?.length ?: return@mapNotNull null
            val schritt = zeilen.drop(i + 1).takeWhile { it.isBlank() || it.length - it.trimStart().length >= spalte }
            if (schritt.any { "api-url" in it }) null else i + 1..i + schritt.size
        }
        return zeilen.withIndex().joinToString("\n") { (i, zeile) ->
            val (einzug, schluessel) = CI_STELLE.find(zeile)?.destructured ?: return@joinToString zeile
            val name = if (schluessel == "api-key") "api-url" else "CACHLY_API_URL"
            val fehlt = if (schluessel == "api-key") schritte.any { i in it } else name !in text
            if (!fehlt) return@joinToString zeile
            zeile.removeSuffix("\r") + ende + "$einzug$name: $wert" + (if (zeile.endsWith("\r")) "\r" else "")
        }
    }

    private val MCP_ADRESSE = Regex(""""CACHLY_API_URL"\s*:\s*"(?:[^"\\]|\\.)*"""")
    private val MCP_INSTANZ = Regex(""""CACHLY_BRAIN_INSTANCE_ID"(?=\s*:)""")

    /**
     * Dasselbe fuer den cachly-Eintrag einer MCP-Datei. `Set Up AI Files` schreibt dort die Adresse von damals: Nach einem
     * Wechsel des Servers spraeche der Agent weiter mit dem alten, also meist mit api.cachly.dev.
     *
     * Getauscht wird nur Text, Kommentare und andere Server bleiben. null: nicht unser Eintrag, schon richtig oder die
     * Stelle ist nicht eindeutig.
     */
    fun setzeInMcp(text: String, adresse: String, unserer: (instanz: String?, schluessel: String?) -> Boolean): String? {
        val server = CachlyInstructionWriter.parseJsoncObject(text)["mcpServers"] as? Map<*, *>
        val env = (server?.get("cachly") as? Map<*, *>)?.get("env") as? Map<*, *> ?: return null
        val alt = env["CACHLY_API_URL"] as? String
        if (alt != null && eigene(alt) == adresse) return null
        val schluessel = CachlyInstructionWriter.echterSchluessel(env["CACHLY_JWT"])
        if (!unserer(env["CACHLY_BRAIN_INSTANCE_ID"] as? String, schluessel)) return null
        val neu = "\"CACHLY_API_URL\": " + CachlyInstructionWriter.toJson(adresse, 0)
        val stelle = (if (alt != null) MCP_ADRESSE else MCP_INSTANZ).findAll(text).singleOrNull() ?: return null
        return text.replaceRange(stelle.range, if (alt != null) neu else "$neu, ${stelle.value}")
    }

    private val HOOKS = listOf("session-start", "prompt-submit", "pre-tool", "stop").map { ".claude/hooks/cachly-ambient-$it.mjs" } +
        ".git/hooks/post-commit"

    /**
     * Traegt den eigenen Server in Hooks und MCP-Dateien nach, die schon da sind. Ohne das saehe niemand den Fix, der
     * sein Projekt mit 0.10.3 eingerichtet oder den Server erst danach eingetragen hat.
     *
     * Angefasst wird, was zum Brain dieser IDE gehoert, und alles, was mit ihrem Schluessel sendet (aus dem Heimordner,
     * sonst aus der Datei selbst). Alles andere gehoert zu einem anderen Konto. Steht in der IDE api.cachly.dev, passiert
     * nichts: Einen eigenen Server, den ein Kollege eingecheckt hat, nimmt das Plugin nie heraus.
     *
     * Rein lokal, wirft nie. Gibt die geaenderten Dateien zurueck.
     */
    fun zieheNach(wurzel: File, apiUrl: String, instanceId: String, apiKey: String, heim: File): List<String> {
        val adresse = eigene(apiUrl) ?: return emptyList()
        val heimSchluessel = CachlyInstructionWriter.leseHeimSchluessel(heim)
        fun unserer(instanz: String?, schluessel: String?) =
            instanz == instanceId.trim() || (schluessel ?: heimSchluessel) == apiKey.trim()
        fun aendere(datei: File, setze: (String) -> String?): Boolean = runCatching {
            val alt = if (datei.isFile) datei.readText() else return@runCatching false
            val neu = setze(alt)
            if (neu == null || neu == alt) return@runCatching false
            datei.writeText(neu)
            true
        }.getOrDefault(false)

        val hooks = HOOKS.filter { rel ->
            aendere(File(wurzel, rel)) { alt ->
                val instanz = instanzZeile(alt)?.groupValues?.get(1)
                if (unserer(instanz, CachlyInstructionWriter.schluesselImHookSkript(alt))) setze(alt, adresse) else null
            }
        }
        // Claude Code und Junie lesen aus dem Projekt, AI Assistant ab IDE 2025.3 aus dem Heimordner.
        val mcp = listOf(".mcp.json", ".junie/mcp/mcp.json").associateWith { File(wurzel, it) } +
            AiAssistantAnbindung.globaleDatei(heim).let { it.path to it }
        return hooks + mcp.filterValues { datei -> aendere(datei) { setzeInMcp(it, adresse, ::unserer) } }.keys
    }

    /** Beim Oeffnen eines Projekts und nach dem Speichern der Einstellungen. Ohne Netz, darum ohne Einwilligung. */
    fun pruefe(project: Project) {
        val basis = project.basePath ?: return
        val s = CachlySettings.getInstance().state
        val adresse = eigene(s.apiUrl) ?: return
        ApplicationManager.getApplication().executeOnPooledThread {
            if (project.isDisposed) return@executeOnPooledThread
            val wurzel = CachlyInstructionWriter.findGitRoot(File(basis)) ?: File(basis)
            val heim = File(System.getProperty("user.home"))
            val geaendert = zieheNach(wurzel, s.apiUrl, s.instanceId, s.apiKey, heim)
            if (geaendert.isEmpty() || project.isDisposed) return@executeOnPooledThread
            // Sofort ins VFS: Bis AI Assistant die geaenderte Datei bemerkt, spricht er mit dem alten Server.
            val aiAssistant = AiAssistantAnbindung.globaleDatei(heim)
            if (aiAssistant.path in geaendert) LocalFileSystem.getInstance().refreshAndFindFileByIoFile(aiAssistant)
            // Auch im leisen Modus: Der Schluessel kann schon an einen fremden Server gegangen sein.
            NotificationGroupManager.getInstance().getNotificationGroup(CachlyOnboarding.GROUP)
                ?.createNotification("Cachly Brain: now using your server", hinweis(adresse, geaendert, aiAssistant.path), NotificationType.WARNING)
                ?.notify(project)
        }
    }

    internal fun hinweis(adresse: String, dateien: List<String>, aiAssistant: String = ""): String =
        "Some cachly files did not use your server ${escHtml(adresse)}. Your prompts and your API key could go to " +
            "another server, by default api.cachly.dev. Fixed in ${dateien.joinToString(", ") { escHtml(it) }}. " +
            (if (aiAssistant in dateien) "AI Assistant turns a changed server off: tick cachly again in ${AiAssistantAnbindung.MCP_KLICKWEG}. " else "") +
            "To be safe, create a new API key on your server."
}
