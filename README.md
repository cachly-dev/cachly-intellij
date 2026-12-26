# 🧠 cachly Brain: JetBrains Plugin

> **Your AI made the same mistake again. You already fixed it last week.**
>
> Every new chat starts from zero: the bug you fixed, why you chose Postgres, the deploy step that always breaks. cachly keeps your project's rules, decisions and fixes, so JetBrains AI Assistant, Junie, Claude Code, Cursor and every other MCP client can read them, and they stay when someone leaves the team.
>
> **Explain it once. Every AI knows it.**

<p align="center">
  <a href="https://plugins.jetbrains.com/plugin/32059-cachly-brain">
    <img src="https://img.shields.io/jetbrains/plugin/v/32059-cachly-brain?logo=jetbrains&label=JetBrains%20Marketplace" alt="JetBrains Marketplace" />
  </a>
  &nbsp;
  <a href="https://plugins.jetbrains.com/plugin/32059-cachly-brain">
    <img src="https://img.shields.io/jetbrains/plugin/d/32059-cachly-brain?label=installs" alt="Installs" />
  </a>
  &nbsp;
  <a href="https://plugins.jetbrains.com/plugin/32059-cachly-brain/reviews">
    <img src="https://img.shields.io/jetbrains/plugin/r/rating/32059-cachly-brain?label=rating" alt="Rating" />
  </a>
  &nbsp;
  <a href="https://cachly.dev?utm_source=jetbrains-marketplace&utm_medium=readme&utm_campaign=plugin">
    <img src="https://img.shields.io/badge/Free%20Brain-%E2%82%AC0%2Fmo%20forever-brightgreen" alt="Free Brain" />
  </a>
  &nbsp;
  <a href="LICENSE">
    <img src="https://img.shields.io/badge/License-Elastic--2.0-blue" alt="License" />
  </a>
</p>

<p align="center">
  <a href="https://cachly.dev?utm_source=jetbrains-marketplace&utm_medium=readme&utm_campaign=plugin-cta">
    <img src="https://img.shields.io/badge/%E2%96%B6_Get_Your_Free_Brain-cachly.dev-7c3aed?style=for-the-badge" alt="Get Free Brain" />
  </a>
</p>

<p align="center">
  <img src="https://cachly.dev/screenshots/intellij/shot1-hero.png" alt="Cachly Brain in a JetBrains IDE: status bar with lesson count, briefing on project open" width="720" />
</p>
<p align="center">
  <img src="https://cachly.dev/screenshots/intellij/shot3-lessons.png" alt="Lesson viewer: every learned lesson with recall count and severity" width="720" />
  <br />
  <img src="https://cachly.dev/screenshots/intellij/shot2-doctor.png" alt="Brain Doctor: checks API key, instance and network, and names the fix" width="720" />
</p>

## 10-second quickstart

1. **[Install Cachly Brain](https://plugins.jetbrains.com/plugin/32059-cachly-brain)** (Settings → Plugins → Marketplace). The offline inspector checks `CLAUDE.md`, `AGENTS.md`, `.cursorrules` and `SKILL.md` for leaked secrets and hidden instructions, without sign-in and without network.
2. **Agree once, then sign in** in the browser with GitHub, Google or e-mail. The Free plan needs no credit card.
3. **Click Connect AI Assistant** in the Cachly Brain tool window.

**Other AI tools too?** One command connects them to the same Brain: `npx -y @cachly-dev/mcp-server@latest autopilot`

Hosted in the EU (Germany). By default, no generative AI model reads or rewrites your lessons. A small ranking model in the EU only scores them.

---

## What This Plugin Does

You've set up the cachly MCP server. Your AI assistant is now learning and remembering. But how do you know it's working? How many lessons has it stored? Which lessons has it reused?

**This plugin makes your AI's brain visible.** Status bar widget, health dialog and lessons table inside any JetBrains IDE.

---

## Features

- **Cachly Brain Tool Window:** Right-rail panel showing lessons matching your open file, team lessons, offline rule-audit status, and 1-click actions (*Import Git*, *Scan Rules*, *Invite Team*)
- **Offline AI Rule Security Inspector *(0 network, no login)*:** Native editor inspection highlighting leaked secrets (redacted), prompt injections, invisible Unicode / BiDi characters, `--no-verify` bypasses and dead paths in `CLAUDE.md`, `.cursorrules`, `AGENTS.md`, `SKILL.md`, and `copilot-instructions.md`
- **JetBrains AI Assistant & Junie MCP Connect:** Connects your Brain to JetBrains AI Assistant and Junie
- **One click after the first start:** **Connect AI Assistant** (or **Copy MCP config**) and **Save Brain to free account** sit in the notification and in the Cachly Brain tool window
- **One memory for every AI tool:** the same Brain also serves Claude Code, Cursor, GitHub Copilot, Windsurf, Cline, Continue.dev, Zed, Codex CLI, Gemini CLI, Google Antigravity, Grok Build, OpenCode and Hermes Agent over MCP (`npx -y @cachly-dev/mcp-server@latest autopilot`). A lesson saved in one tool is recalled by the others
- **Native Git History Import (no Node/npx required):** Seeds an empty Brain directly from your repo's bugfix & revert commits using native `git log`
- **Right-click Save Selection:** Highlight any fix or rule in the editor → *Save Lesson to Brain* (no default shortcut, so none of IntelliJ's own is taken; assign one under Settings → Keymap)
- **Status bar widget & Brain Doctor:** Live lesson count, recall stats, and 1-click connection diagnostics across IntelliJ IDEA, WebStorm, PyCharm, GoLand, Rider and more

---

## Tools your AI gets

JetBrains AI Assistant and Junie run the local cachly server. It lists 28 entries:

| Area | Tools |
|------|-------|
| Session | `session_start` (briefing), `session_end`, `session_handoff` |
| Lessons | `learn_from_attempts`, `smart_recall`, `recall_best_solution`, `causal_trace`, `brain_predict`, `brain_search` |
| Notes and context | `remember_context`, `recall_context`, `forget_context`, `list_remembered` |
| Team | `team_learn`, `team_recall`, `agent_inbox` (messages between AI tools) |
| Cache | `cache_get`, `cache_set`, `semantic_search` |
| Roadmap | `roadmap_add`, `roadmap_list`, `roadmap_next`, `roadmap_update` |
| Health | `brain_doctor` |
| On your machine | `autopilot`, `brain_from_git`, `index_project` |
| Everything else | `cachly_tool` runs 97 further tools by name |

The full catalog is in the [MCP server README](https://github.com/cachly-dev/cachly-mcp#readme).

---

## Setup

The IntelliJ action-to-capability map is tracked in [`src/main/resources/cachly-capabilities.json`](src/main/resources/cachly-capabilities.json).

### From JetBrains Marketplace (recommended)
**[Install Cachly Brain →](https://plugins.jetbrains.com/plugin/32059-cachly-brain)** or search for **"Cachly Brain"** in **Settings → Plugins → Marketplace**.

### Manual Install
1. Download the `.zip` from [GitHub Releases](https://github.com/cachly-dev/cachly-intellij/releases)
2. **Settings → Plugins → ⚙️ → Install Plugin from Disk** → select the `.zip`
3. **Settings → Tools → Cachly Brain** and set:

| Setting | Description |
|---------|-------------|
| API Key | Your Cachly API key (`cky_live_...`) from [cachly.dev](https://cachly.dev) |
| Instance ID | Your Brain instance UUID |
| Refresh Interval | Status bar refresh in seconds (default: 300) |
| Use the Brain | Allows file briefings, lessons and health checks (talks to api.cachly.dev) |
| Share usage statistics | Event names only, off unless you tick it |

---

## Privacy

The plugin asks once, before it sends anything: one dialog, two questions.

| Question | Default | What is sent |
|----------|---------|--------------|
| **Use the Brain** (file briefings, lessons, health checks) | on | The path of each file you open, relative to the project (for example `src/app/main.ts`), to look up matching lessons. The lessons you save or recall. Health checks while the IDE is in use. The request for a key on first start. **File contents are never sent.** |
| **Share usage statistics** | off | The name of an event (for example `session_start`), the plugin version, your instance ID and your API key, so the event is counted for your account. Never file names, file contents or code. |

- **Until you answer, nothing is sent.** Closing the dialog counts as "no" to both questions.
- **Change it at any time:** Settings → Tools → Cachly Brain.
- **Your API key** is kept in the password safe of your IDE, not in a settings file. A key stored in plain text by an earlier version (0.8.8 and older) is moved into the password safe on the first start and removed from the settings file.
- The status bar asks the server only while the IDE is the active window.

Details: [Privacy policy](https://cachly.dev/legal/datenschutz).

---

## With vs. Without the Plugin

| | Without plugin | With plugin |
|--|---------------|------------|
| Brain health | Unknown | Live status bar |
| Lesson count | Check elsewhere | Visible in IDE |
| Tokens saved | No idea | Shown in dialog |
| Session recall | Invisible | See it happen |

---

## Pricing

The plugin is **free**. It connects to your cachly Brain:

| Plan | Price | People | What you get |
|------|-------|--------|--------------|
| **Free** | €0 | 1 person | 1 Brain, 50 active lessons, 500 recalls a month |
| **Solo** | €9.90/month | 1 person | Up to 3 Brains |
| **Team** | €15 per seat/month | from 2 seats | Up to 10 Brains |
| **Business** | €29 per seat/month | from 10 seats | Up to 25 Brains, SSO |

Prices include 19 % VAT. Free needs a sign-in, but no credit card. Solo and Team start with 14 days free, no card needed. Business starts with 7 days for €0 and needs a card. Current plans and limits: [cachly.dev/pricing](https://cachly.dev/pricing?utm_source=jetbrains-marketplace&utm_medium=readme&utm_campaign=plugin-pricing).

---

## Build

```bash
cd sdk/intellij
./gradlew buildPlugin
# Result: build/distributions/cachly-brain-<version>.zip
# The version comes from build.gradle.kts.
```

---

## More from the makers of cachly

- **[cachly.dev](https://cachly.dev)**: shared memory for AI coding tools. Explain it once, every AI knows it.
- **[openben.dev](https://openben.dev)**: Ben, search reranking on ordinary CPU cores, without a GPU.
- **[opencachedb.dev](https://opencachedb.dev)**: openCacheDB, one engine for your event and usage data.

---

## Links

- [cachly.dev](https://cachly.dev): Dashboard & free signup
- [Privacy policy](https://cachly.dev/legal/datenschutz): what is sent, where it goes
- [JetBrains guide](https://cachly.dev/docs/jetbrains): what the plugin does, and how Claude Code, Junie or AI Assistant get the Brain
- [AI Brain docs](https://cachly.dev/docs/ai-memory): MCP server setup
- [MCP Server npm](https://www.npmjs.com/package/@cachly-dev/mcp-server): The brain backend
- [VS Code Extension](https://marketplace.visualstudio.com/items?itemName=cachly-dev.cachly-brain): same brain, same trial, for VS Code
- [Blog](https://cachly.dev/blog): how we build this, including the mistakes

## License

[Elastic License 2.0](LICENSE): same terms as the rest of the cachly repository.
