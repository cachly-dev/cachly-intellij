package dev.cachly.brain

import com.intellij.notification.NotificationGroupManager
import com.intellij.notification.NotificationType
import com.intellij.openapi.application.ApplicationManager
import com.intellij.openapi.project.Project
import java.io.File
import java.net.URI

/**
 * Die Adresse eines eigenen Servers in allem, was das Plugin ins Projekt schreibt und was ohne die IDE laeuft:
 * die Skripte fuer Claude Code, der Git-Hook und die CI-Dateien.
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

    private val HOOKS = listOf("session-start", "prompt-submit", "pre-tool", "stop").map { ".claude/hooks/cachly-ambient-$it.mjs" } +
        ".git/hooks/post-commit"

    /**
     * Traegt den eigenen Server in Hooks nach, die schon im Projekt liegen. Ohne das saehe niemand den Fix, der sein
     * Projekt mit 0.10.3 eingerichtet oder den Server erst danach eingetragen hat.
     *
     * Angefasst wird ein Hook fuer das Brain dieser IDE und jeder, der mit ihrem Schluessel sendet (aus dem
     * Heimordner, bis 0.8.6 aus dem Skript). Alle anderen gehoeren zu einem anderen Konto. Steht in der IDE
     * api.cachly.dev, passiert nichts: Einen eigenen Server, den ein Kollege eingecheckt hat, nimmt das Plugin nie heraus.
     *
     * Rein lokal, wirft nie. Gibt die geaenderten Dateien zurueck.
     */
    fun zieheNach(wurzel: File, apiUrl: String, instanceId: String, apiKey: String, heim: File): List<String> {
        val adresse = eigene(apiUrl) ?: return emptyList()
        val heimSchluessel = CachlyInstructionWriter.leseHeimSchluessel(heim)
        return HOOKS.filter { rel ->
            runCatching {
                val datei = File(wurzel, rel)
                val alt = if (datei.isFile) datei.readText() else ""
                val schluessel = CachlyInstructionWriter.schluesselImHookSkript(alt) ?: heimSchluessel
                val unserer = instanzZeile(alt)?.groupValues?.get(1) == instanceId.trim() || schluessel == apiKey.trim()
                val neu = if (unserer) setze(alt, adresse) else null
                if (neu == null || neu == alt) return@runCatching false
                datei.writeText(neu)
                true
            }.getOrDefault(false)
        }
    }

    /** Beim Oeffnen eines Projekts und nach dem Speichern der Einstellungen. Ohne Netz, darum ohne Einwilligung. */
    fun pruefe(project: Project) {
        val basis = project.basePath ?: return
        val s = CachlySettings.getInstance().state
        val adresse = eigene(s.apiUrl) ?: return
        ApplicationManager.getApplication().executeOnPooledThread {
            if (project.isDisposed) return@executeOnPooledThread
            val wurzel = CachlyInstructionWriter.findGitRoot(File(basis)) ?: File(basis)
            val geaendert = zieheNach(wurzel, s.apiUrl, s.instanceId, s.apiKey, File(System.getProperty("user.home")))
            if (geaendert.isEmpty() || project.isDisposed) return@executeOnPooledThread
            // Auch im leisen Modus: Der Schluessel kann schon an einen fremden Server gegangen sein.
            NotificationGroupManager.getInstance().getNotificationGroup(CachlyOnboarding.GROUP)
                ?.createNotification("Cachly Brain: hooks now use your server", hinweis(adresse, geaendert), NotificationType.WARNING)
                ?.notify(project)
        }
    }

    internal fun hinweis(adresse: String, dateien: List<String>): String =
        "The hooks in this project did not use your server ${escHtml(adresse)}. Your prompts and your API key could go to " +
            "another server, by default api.cachly.dev. Fixed in ${dateien.joinToString(", ")}. " +
            "To be safe, create a new API key on your server."
}
