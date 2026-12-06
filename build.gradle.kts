plugins {
    id("java")
    id("org.jetbrains.kotlin.jvm") version "1.9.25"
    id("org.jetbrains.intellij.platform") version "2.2.1"
}

group = "dev.cachly"
version = "0.10.1"

// ── Die eigene Version als Datei ins Paket legen ──────────────────────────
//
// Der User-Agent braucht die Plugin-Version. Zwei Anlaeufe, sie zur Laufzeit
// bei der Plattform zu erfragen, hat der Marktplatz abgelehnt:
//
//     0.8.0  PluginManagerCore.getPlugin(PluginId)   → internal API
//     0.8.1  PluginManager.getPluginByClass(Class)   → internal API
//
// Beide Male gruen im eigenen `verifyPlugin` (2024.1 / 2025.2) und rot beim
// Marktplatz, der gegen die naechste EAP prueft. Eine Datei aus dem eigenen
// Bau kann nicht intern werden — und sie kann auch nicht von `project.version`
// abweichen, weil sie daraus entsteht.
val versionsDateiSchreiben = tasks.register("versionsDateiSchreiben") {
    val ziel = layout.buildDirectory.file(
        "generated/cachly-version/dev/cachly/brain/version.properties")
    val nummer = project.version.toString()
    inputs.property("version", nummer)
    outputs.file(ziel)
    doLast {
        val datei = ziel.get().asFile
        datei.parentFile.mkdirs()
        datei.writeText("version=$nummer\n")
    }
}

repositories {
    mavenCentral()
    intellijPlatform {
        defaultRepositories()
    }
}

dependencies {
    intellijPlatform {
        intellijIdeaCommunity("2024.1")
        instrumentationTools()
        // Plain JUnit tests for logic without IDE state (src/test). The
        // platform test framework puts JUnit 4 on the test runtime the way the
        // IntelliJ Platform Gradle Plugin expects it.
        testFramework(org.jetbrains.intellij.platform.gradle.TestFrameworkType.Platform)
    }
    implementation("com.google.code.gson:gson:2.11.0")
    testImplementation("junit:junit:4.13.2")
}

sourceSets["main"].resources.srcDir(
    layout.buildDirectory.dir("generated/cachly-version"))

tasks.named<ProcessResources>("processResources") {
    dependsOn(versionsDateiSchreiben)
}

/**
 * Reads the topmost `## [x.y.z]` section of CHANGELOG.md and turns it into the
 * simple HTML the JetBrains Marketplace expects for `changeNotes`, so the notes
 * can no longer drift out of sync with this file the way a hand-copied string did.
 */
fun changeNotesFromChangelog(): String {
    val changelog = file("CHANGELOG.md").readText()
    val header = Regex("""^## \[(.+?)\].*$""", RegexOption.MULTILINE)
    val matches = header.findAll(changelog).toList()
    check(matches.isNotEmpty()) { "CHANGELOG.md has no '## [version]' section to read change notes from." }

    val top = matches[0]
    val entryVersion = top.groupValues[1]
    val bodyStart = top.range.last + 1
    val bodyEnd = if (matches.size > 1) matches[1].range.first else changelog.length
    val body = changelog.substring(bodyStart, bodyEnd)

    val items = mutableListOf<String>()
    var current: StringBuilder? = null
    for (raw in body.lines()) {
        val line = raw.trim()
        when {
            line.startsWith("- ") -> {
                current?.let { items += it.toString() }
                current = StringBuilder(line.removePrefix("- ").trim())
            }
            line.isEmpty() || line.startsWith("#") || line.startsWith("---") -> {
                current?.let { items += it.toString() }
                current = null
            }
            else -> current?.append(' ')?.append(line)
        }
    }
    current?.let { items += it.toString() }

    fun toHtml(text: String): String {
        var html = text
            .replace("&", "&amp;")
            .replace("<", "&lt;")
            .replace(">", "&gt;")
            .replace("—", "&mdash;")
        html = Regex("""\*\*(.+?)\*\*""").replace(html) { "<b>${it.groupValues[1]}</b>" }
        html = Regex("`([^`]+)`").replace(html) { "<code>${it.groupValues[1]}</code>" }
        return html
    }

    return buildString {
        append("<h3>").append(entryVersion).append("</h3>\n")
        append("<ul>\n")
        items.forEach { append("  <li>").append(toHtml(it)).append("</li>\n") }
        append("</ul>")
    }
}

intellijPlatform {
    pluginConfiguration {
        id = "dev.cachly.brain"
        name = "Cachly Brain"
        version = project.version.toString()
        // MARKETPLACE-TEXT — DIESE ERKLAERUNGEN GEHOEREN HIERHIN, NICHT IN DEN TEXT.
        //
        // Sie standen zuerst als <!-- ... --> im description-String. Das laeuft
        // mit aus: HTML-Kommentare landen im Paket und damit im Quelltext der
        // oeffentlichen Marketplace-Seite. Eine Begruendung fuer uns hat auf einer
        // Verkaufsseite nichts zu suchen.
        //
        // (1) Die Kernaussage ist dieselbe wie auf der Startseite
        //     (web/lib/i18n/landing.ts, hero). Vorher stand hier eine eigene
        //     Fassung. Die Startseite arbeitet mit einem Gegensatz statt mit einer
        //     Klage und nennt drei konkrete Dinge; sie ist die staerkere Aussage,
        //     und wer von cachly.dev kommt, erkennt sie wieder. Eine Kernaussage
        //     an drei Orten in drei Fassungen ist derselbe Fehler wie eine
        //     Versionsnummer an zwei Orten.
        //
        // (2) Die drei Bilder lagen seit dem 11.08.2026 im Repo und waren unter
        //     cachly.dev oeffentlich erreichbar — verlinkt von nirgendwo. 18
        //     Downloads, null Registrierungen, auf einer Verkaufsseite ohne ein
        //     einziges Bild. JetBrains braucht ABSOLUTE Adressen; relative
        //     Repo-Pfade zeigen nichts an. Alle drei am 17.08.2026 mit HTTP 200
        //     und image/png geprueft.
        description = """
            <p><b>Explain it once. Every AI knows it. <a href="https://cachly.dev">cachly</a> keeps your project's rules, decisions and fixes.</b></p>
            <p>The bug you fixed. Why you chose Postgres. The deploy step that always breaks &mdash; and everything
            your teammates learned. It stays when someone leaves the team, and every AI tool reads it. Claude and
            ChatGPT remember your preferences; cachly keeps what your project has learned. This plugin brings it
            into your JetBrains IDE.</p>
            <ul>
              <li><b>Cachly Brain Tool Window</b> &mdash; right-rail panel showing lessons for your open file, team lessons, offline rule-audit status, and 1-click Git import &amp; team join.</li>
              <li><b>Offline AI rule security inspector (zero login, zero network)</b> &mdash; highlights leaked secrets (redacted), prompt injections, hidden HTML comments, invisible Unicode and dead paths in <code>CLAUDE.md</code>, <code>.cursorrules</code>, <code>AGENTS.md</code> and <code>SKILL.md</code> right in the editor.</li>
              <li><b>JetBrains AI Assistant &amp; Junie connect</b> &mdash; configures MCP for AI Assistant, Junie, Claude Code and Copilot, plus native Git history import without requiring Node/npx.</li>
              <li><b>Right-click Save Selection</b> &mdash; highlight any fix or decision in the editor and save it straight to your team Brain (<code>Ctrl+Alt+Shift+L</code>).</li>
              <li><b>Proactive briefing &amp; Brain Doctor</b> &mdash; surfaces relevant team lessons on project open and diagnoses API key, instance and network in one click.</li>
            </ul>
            <p><b>Free plan, one sign-in.</b> Once you agree, the plugin opens your browser once to sign in with
            GitHub, Google or e-mail. Free plan for one project (no credit card). Paid Team and Business plans start with a 7-day trial.
            By default, no generative AI model reads or rewrites your lessons. A small ranking model in the EU only scores them.</p>
            <p><b>Privacy.</b> The plugin asks before it sends anything. It can send the relative path of the files you open
            (never their contents) and your lessons to api.cachly.dev; usage statistics are a separate, optional choice.
            Your API key is kept in the IDE password safe. See the
            <a href="https://cachly.dev/legal/datenschutz">privacy policy</a>.</p>
            <p><img src="https://cachly.dev/screenshots/intellij/shot1-hero.png" alt="Cachly Brain in a JetBrains IDE: status bar with lesson count and the briefing on project open" width="720"></p>
            <p><img src="https://cachly.dev/screenshots/intellij/shot3-lessons.png" alt="Lesson viewer: every learned lesson with recall count and severity" width="720"></p>
            <p><img src="https://cachly.dev/screenshots/intellij/shot2-doctor.png" alt="Brain Doctor: checks API key, instance and network, and names the fix" width="720"></p>
            <p>Works with the Cachly MCP server. GDPR &middot; EU servers.</p>
        """.trimIndent()
        changeNotes = changeNotesFromChangelog()
        ideaVersion {
            sinceBuild = "241"
            untilBuild = provider { null }
        }
        vendor {
            name = "Cachly"
            email = "support@cachly.dev"
            url = "https://cachly.dev"
        }
    }

    // Signing is optional. Only configure it when the certificate is provided via
    // env vars (e.g. in CI), otherwise `publishPlugin` would require non-existent files.
    if (providers.environmentVariable("CERTIFICATE_CHAIN").isPresent) {
        signing {
            certificateChain = providers.environmentVariable("CERTIFICATE_CHAIN")
            privateKey = providers.environmentVariable("PRIVATE_KEY")
            password = providers.environmentVariable("PRIVATE_KEY_PASSWORD")
        }
    }

    publishing {
        token = providers.environmentVariable("PUBLISH_TOKEN")
    }

    pluginVerification {
        ides {
            // NICHT recommended(): das fragt bei jedem Lauf einen
            // JetBrains-Webdienst, welche IDEs zu pruefen sind — am
            // 13.08.2026 empfahl der 2025.3, deren ideaIC-Artefakt unter
            // keiner Repository-Adresse aufloesbar war, und der Spiegel-CI
            // (cachly-intellij) war rot, ohne dass sich am Plugin etwas
            // geaendert hatte. Fest gepinnt auf die Grenzen des erklaerten
            // Support-Bereichs (sinceBuild 241, s. Changelog "241-252").
            ide(org.jetbrains.intellij.platform.gradle.IntelliJPlatformType.IntellijIdeaCommunity, "2024.1")
            ide(org.jetbrains.intellij.platform.gradle.IntelliJPlatformType.IntellijIdeaCommunity, "2025.2")

            // ── OBERE KANTE: die neueste erschienene Fassung (seit 09.11.2026) ──
            //
            // 0.9.10 kam nicht durch den Marktplatz. Er prueft gegen die neueste
            // Fassung; am 05.11.2026 erschien IntelliJ IDEA 2026.3 (263.7307.200).
            // Unser Lauf gegen 2024.1/2025.2 war gruen, der Pruefer 1.411 gegen
            // 2026.3 meldete "1 usage of deprecated API" (CredentialAttributes,
            // siehe Ausweis.java).
            //
            // Seit 2025.3 gibt es keine eigene Community-Ausgabe mehr, nur noch
            // das eine IntelliJ IDEA. Darum IntellijIdeaUltimate: das loest auf
            // download.jetbrains.com/idea/ideaIU-<version> auf. Fuer den Pruefer
            // braucht es keine Lizenz, er liest nur die Klassen.
            //
            // PFLEGE: Bei jeder neuen Fassung (x.1, x.2, x.3) diese Zeile
            // anheben. Erschienene Fassungen:
            // https://data.services.jetbrains.com/products/releases?code=IIU&latest=true&type=release
            ide(org.jetbrains.intellij.platform.gradle.IntelliJPlatformType.IntellijIdeaUltimate, "2026.3")

            // ── EAP WIRD WEITER NICHT GEPRUEFT — und das ist bekannt ──
            //
            // `untilBuild` ist null: Wir behaupten Vertraeglichkeit ohne
            // Obergrenze. Geprueft wird bis zur neuesten ERSCHIENENEN Fassung
            // (oben), nicht gegen Vorabfassungen. In dieser Luecke ist Version
            // 0.8.0 haengengeblieben (geprueft wurde damals nur bis 2025.2).
            //
            // Der Marketplace-Verifier prueft gegen die NEUESTE Reihe. Sein
            // Lauf vom 21.08.2026 (Verifier 1.408) gegen
            // IntelliJ IDEA 2026.2.2 EAP (262.10315.19) meldete:
            //
            //     Compatible. 1 usage of internal API
            //       PluginManagerCore.getPlugin(PluginId) (1)
            //
            // Unser Lauf gegen 2024.1 und 2025.2 sagte "Compatible" ohne
            // Zusatz — dort ist dieselbe Methode NICHT intern (nachgesehen mit
            // javap: sie traegt in 2025.2 nur @JvmStatic und @Contract).
            //
            // GEMESSEN AM 22.08.2026: Diese Luecke laesst sich hier NICHT
            // schliessen. Drei Schreibweisen versucht, keine loest auf:
            //
            //   ide(..., "2026.2")          Could not find idea:ideaIC:2026.2
            //   ide(..., "262.10315.19")    Could not find idea:ideaIC:262.10315.19
            //   select { channels = EAP }   laeuft durch, fuegt aber NICHTS hinzu
            //                               (weiterhin nur 2 Verifikationen)
            //
            // EAP-Artefakte liegen nicht in den oeffentlichen Verzeichnissen,
            // die `defaultRepositories()` durchsucht.
            //
            // Damit bleibt nur EIN Weg, und der gehoert entschieden:
            // `untilBuild` setzen, damit wir nicht mehr behaupten, als wir
            // pruefen. Siehe .agent/JETBRAINS-ANTWORT-9078085.md.
        }

        // Rot nicht erst bei echten Unvertraeglichkeiten (Standard), sondern bei
        // allem, was der Marktplatz bemaengelt: interne, veraltete und zur
        // Entfernung vorgesehene Schnittstellen. Zweimal (0.8.0, 0.9.10) kam
        // eine Fassung durch unseren Lauf und erst beim Marktplatz zurueck —
        // nach Tagen in der Warteschlange. Jetzt bricht der Bau VOR dem Hochladen ab.
        failureLevel = listOf(
            org.jetbrains.intellij.platform.gradle.tasks.VerifyPluginTask.FailureLevel.COMPATIBILITY_PROBLEMS,
            org.jetbrains.intellij.platform.gradle.tasks.VerifyPluginTask.FailureLevel.INVALID_PLUGIN,
            org.jetbrains.intellij.platform.gradle.tasks.VerifyPluginTask.FailureLevel.INTERNAL_API_USAGES,
            org.jetbrains.intellij.platform.gradle.tasks.VerifyPluginTask.FailureLevel.SCHEDULED_FOR_REMOVAL_API_USAGES,
            org.jetbrains.intellij.platform.gradle.tasks.VerifyPluginTask.FailureLevel.DEPRECATED_API_USAGES,
            org.jetbrains.intellij.platform.gradle.tasks.VerifyPluginTask.FailureLevel.OVERRIDE_ONLY_API_USAGES,
            org.jetbrains.intellij.platform.gradle.tasks.VerifyPluginTask.FailureLevel.NON_EXTENDABLE_API_USAGES,
        )
    }
}

tasks {
    // IntelliJ 2024.1 (sinceBuild 241) bundles JBR 17, so the plugin must
    // target Java 17 — compiling to 21 made CachlySettingsConfigurable throw
    // UnsupportedClassVersionError (class file 65.0) at runtime on 2024.1,
    // crashing the Settings panel. 17 runs across the whole 241–252 range.
    withType<org.jetbrains.kotlin.gradle.tasks.KotlinCompile> {
        kotlinOptions.jvmTarget = "17"
    }
    withType<JavaCompile> {
        sourceCompatibility = "17"
        targetCompatibility = "17"
    }
}
