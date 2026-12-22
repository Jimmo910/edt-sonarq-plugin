# SonarQ in EDT

[![CI](https://github.com/Jimmo910/edt-sonarq-plugin/actions/workflows/ci.yml/badge.svg)](https://github.com/Jimmo910/edt-sonarq-plugin/actions/workflows/ci.yml)
[![Release](https://img.shields.io/github/v/release/Jimmo910/edt-sonarq-plugin?sort=semver)](https://github.com/Jimmo910/edt-sonarq-plugin/releases)
[![License: EPL 2.0](https://img.shields.io/badge/License-EPL_2.0-blue.svg)](LICENSE)
[![Java 25](https://img.shields.io/badge/Java-25-orange.svg)](#requirements)
[![1C:EDT 2026.2](https://img.shields.io/badge/1C%3AEDT-2026.2-brightgreen.svg)](#requirements)

**English** | [Русский](README.md)

> ⚠️ **From version 0.9.0 the plugin runs only on 1C:EDT 2026.2 or newer.**
> It is built for Java 25, the runtime of EDT 2026.2; on EDT 2026.1 and older (Java 17) it neither installs
> nor starts. For EDT 2026.1 use plugin version
> [0.8.1](https://github.com/Jimmo910/edt-sonarq-plugin/releases/tag/v0.8.1).

A plugin for **1C:Enterprise Development Tools (EDT)** that shows **SonarQube** issues for
1C:Enterprise (BSL) code right inside the IDE. Its default mode reads analysis results from a
SonarQube server over the Web API and is branch-aware where the server edition supports it
(commercial editions); it also works against SonarQube Community Edition (single-branch).
A serverless local mode is available too — it runs the **BSL Language Server** directly
against the project's sources, with no server involved.

## Features

- **SonarQube Issues view** — a tree of issues for the active project, grouped by file, rule or
  severity (the by-severity mode nests issues by rule), with toolbar filters for severity and
  type and a free-text search.
- **Jump to code** — double-click an issue to open the module at the reported line.
- **Automatic git branch detection** — the view detects the project's current branch and
  queries issues for it (on commercial server editions).
- **Per-project binding** — each project is bound to a SonarQube project key, with an
  optional fixed branch and an optional repository path prefix.
- **Issues right in the code** — transient markers in the standard Problems view and
  underlines in the editor.
- **Run analysis from the view** — a toolbar action (local scanner or CI trigger).
- **Serverless local mode** — analysis by the BSL Language Server straight from the sources,
  with no SonarQube server and no Java install required.
- **BSL LS engine auto-update** — the downloaded BSL Language Server can auto-update to the
  latest release (configurable channel: fixed / stable / incl. pre-release).
- **Configurable checks** — a "BSL Checks" page that groups checks by type or by tag (the BSL
  Language Server's own taxonomy) with an "Apply Recommended Profile" button; selecting a check
  shows its description with a link to the online documentation.
- **Local analysis scope** — per project: a base branch (show issues only on lines changed
  relative to it) and a subsystem filter.
- **Quick-suppressing false positives** — a right-click in the Issues view, or a Problems-view
  Quick Fix, inserts the BSL Language Server suppression comments around the line for you.

## Requirements

- 1C:Enterprise Development Tools **2026.2 or newer** — a hard requirement. The plugin is built for **Java 25**
  (`Require-Capability: osgi.ee JavaSE 25`); EDT 2026.1 and older run on Java 17, so installing there fails with a
  "missing requirement" error. For EDT 2026.1 use plugin version **0.8.1**.
- CI builds the plugin and runs the tests against two target platforms: EDT 2026.2 (currently 2026.2.3) and
  2027.1 (release candidate). No other versions are built or tested, and CI does not check the plugin inside a
  running EDT. The release archive is built against 2026.2.
- Java 25 — the one EDT 2026.2 already runs on (bundled with it, no separate install needed).
- For server mode — a SonarQube server with an already-analyzed BSL project (for example,
  analyzed on CI with
  [sonar-bsl-plugin-community](https://github.com/1c-syntax/sonar-bsl-plugin-community)).
- For local mode — internet access once, on the first analysis, to auto-download the BSL
  Language Server native build (unless a local executable is configured).

## Installation

**From a p2 update-site archive** (recommended):

1. Download the `ru.jimmo.edt.sonarq.repository` update-site zip from the project's
   **Releases** page (or build it yourself — see [Building from source](#building-from-source)).
2. In EDT: `Help` → `Install New Software…` → `Add…` → `Archive…`, point it at the
   downloaded zip, select the **SonarQ in EDT** feature, and finish the wizard.
3. Restart EDT when prompted.

**From the command line** (p2 director) — for scripted / unattended installs:

```
<edt-install>/1cedtc.exe -nosplash -application org.eclipse.equinox.p2.director ^
  -repository file:/<path-to-extracted-repository> ^
  -installIU ru.jimmo.edt.sonarq.feature.feature.group ^
  -vm <path-to-jdk25>/bin/javaw.exe
```

## Opening the view

**Window** → **Show View** → **Other…** → **SonarQube** category → **SonarQube Issues**.


## The Issues view

The toolbar sits at the top of the view, the issue tree fills the rest, and a status line sits
at the very bottom. Toolbar buttons show icons rather than text labels — the name and purpose of
each button is shown in its hover tooltip. The rule description now lives on the **BSL Checks**
settings page (see [Choosing which checks run](#choosing-which-checks-run)) rather than in a pane
inside this view.

| Control | What it does |
|---|---|
| **Refresh** | Reload issues. In server mode — fetch them from the server; in local mode — re-run the local analysis. |
| **Run Branch Analysis** | In server mode — analyze the current state of the working copy the configured way (local scanner or CI trigger). The plugin first asks the server where the result will go, and asks you to confirm if it will overwrite anything. In local mode this is the same as **Refresh**. |
| **Project** | Pick a workspace project when there is more than one. |
| **Severity** | Multi-select of severities: BLOCKER, CRITICAL, MAJOR, MINOR, INFO. |
| **Type** | Filter by type: BUG, VULNERABILITY, CODE_SMELL. |
| **Filter by rule or message** field | Free-text filter over the rule key and the message text. |
| **Group by File** / **by Rule** / **by Severity** | Toggle the tree structure. **By Severity** builds a two-level tree: severity → rule → issues. The column(s) used for grouping are auto-hidden so they don't repeat the group headers (by Severity hides both the Severity and Rule columns). |

Also in the view:

- The **status line** at the bottom shows the issue count, the branch and the last-refresh
  time, plus how many of the loaded issues are **not shown in the Problems view**: either the
  issue's path doesn't map to any project file, or it maps to one that still isn't on disk even
  after refreshing the project's resources — part of the Issues view's unique value over the
  standard Problems view, which never shows those at all.
- On failure the status line shows a short error headline (for example an authentication or
  network error); the full error text is shown in the line's hover tooltip, and a **Details**
  button next to it opens the full text in a dialog. An out-of-memory error in local mode points
  directly at the **BSL LS max heap** setting (see [Configuring local
  mode](#configuring-local-mode-no-server) above).
- In local mode the status line shows its own progress — a distinct background job title and
  phases (including downloading the BSL Language Server engine on first run, ~170 MB) — instead
  of the server-mode "downloading" wording; the status and error text are cleared on every new
  run (**Refresh** or switching project), so nothing stale lingers from a previous run.
- **Double-click** an issue to open the corresponding module at the reported line. For a rule's
  description, open the **BSL Checks** settings page and select the check in the tree.
- Issues whose **file is not found locally** are shown greyed out; a tooltip explains that
  navigation is unavailable.
- When the current git branch has not been analyzed on the server yet, a banner appears above
  the tree — **"Branch … has not been analyzed on the server yet"** — with a **Send branch
  for analysis** link (server mode only, on commercial SonarQube editions).

## Configuring server mode

### 1. Server connection

**Preferences** → **SonarQube**:

- **Mode** — choose **SonarQube server**.
- **Server URL** — the SonarQube server address.
- **Token** — a user token. To create one, open **My Account → Security → Generate Tokens**
  in the SonarQube web UI and create a **User Token**. For the analysis-launch button the
  token additionally needs the **Execute Analysis** permission. The token is stored in the
  **Eclipse Secure Storage**, not in plain preferences.
- **Stored Secrets...** lists every token and CI secret this EDT installation has accumulated
  in the secure storage (including ones for URLs you no longer use) and removes only the
  entries you tick, after a confirmation. The storage is shared by every workspace of the
  installation, so nothing is ever pruned automatically.
- **Timeout (seconds)** — how long to wait while the server is silent. A download goes on as long as
  data keeps arriving, but one request never takes longer than ten timeouts.
- **Test Connection** verifies the URL and token and reports the server version.


### 2. Project binding

**Right-click the project** → **Properties** → **SonarQube**:

- **Project key** — the project key in SonarQube. The **Fill from Server** button finds it
  by the git repository name, then by the EDT project name, and fills in the path prefix as well.
  If several projects match, or only the name does, a list opens: choose your project there.
- **Fixed branch** — leave empty to detect the branch from git automatically.
- **Repository path prefix** — needed when the EDT project lives in a sub-directory of
  the git repository that CI analyzes; otherwise leave it empty. If you type the key by hand and leave
  the prefix empty, **Fill from Server** computes the prefix and compares it with the files on the server.

### 3. Loading issues

Open the **SonarQube Issues** view and press **Refresh**.

### 4. Analysis launch (optional)

The **Analysis launch** group on the preference page controls how the **Run Branch Analysis**
button works. **Launch mode**:

- **Local scanner (download automatically)** — the plugin downloads the sonar-scanner CLI
  itself.
- **Local scanner (specified path)** — use the scanner at the given **Scanner path**.
- **CI trigger (URL)** — a POST to a CI webhook. Configure the **CI trigger URL** with a
  `{branch}` placeholder (the current branch is substituted) and an optional **CI secret**
  (sent as an `Authorization` header, stored in the Secure Storage).

The **Extra scanner arguments** field appends arguments in both local-scanner modes.

Example GitLab pipeline trigger URL:

```
https://gitlab.example.com/api/v4/projects/<id>/trigger/pipeline?token=<trigger_token>&ref={branch}
```

> **Warning.** GitLab expects the trigger token as a URL query parameter, so it goes right
> into the URL template — and is therefore stored in **plain (non-encrypted)** preferences.
> Prefer a low-privilege trigger token.
>
> To keep the token from spreading beyond the preferences, CI trigger error messages (status
> line, tooltip, **Details** dialog, EDT log) have the URL query string stripped: only the
> scheme, host and path remain.

### 5. Branches

On commercial SonarQube editions the view shows the branch matching the project's current git
branch. On SonarQube Community Edition branches are not supported — the main branch is shown,
and an analysis replaces the only analysis of the project.

Before every launch (scanner or CI trigger) the plugin asks the server for its edition and the
project's branches. If the result will overwrite the main branch, another analyzed branch or the
only analysis, the plugin names it and asks you to confirm. If the server does not report its
edition or the main branch, the analysis is not started. If the **CI trigger URL** has no `{branch}`,
the pipeline chooses the branch itself, so the plugin always asks. The server, project key and branch
cannot be set in **Extra scanner arguments**; use the fixed branch in the project properties instead.

## Configuring local mode (no server)

**Preferences** → **SonarQube** → **Mode** → **Local analysis (BSL Language Server)**.

- **Source**:
  - **Download automatically (internet, ~170 MB once)** — the default; the plugin downloads
    the BSL Language Server native build into its own state area on the first analysis. No
    Java is required.
  - **Use a local executable** — set the **BSL Language Server executable** path yourself
    (**Browse…** and **Verify** buttons; **Verify** runs the file with `--version`).
- **BSL LS engine version** (default: **Latest stable release**) — which BSL Language Server
  release the managed (downloaded) engine uses: **Fixed (1.0.4)** always uses the pinned version
  with no update checks; **Latest stable release** auto-fetches the newest stable release from
  GitHub; **Latest release (incl. pre-release)** also picks up pre-releases. The update check runs
  at most once every few minutes; if GitHub is unreachable the already-downloaded engine is used,
  and if nothing is downloaded yet the pinned 1.0.4 is fetched as a fallback. It has no effect with
  **Use a local executable**.
- **BSL LS max heap (GB)** (4 by default) — the maximum JVM heap the plugin writes into the
  downloaded engine before every local analysis. Increase it if analysis fails with an
  out-of-memory error on a large configuration (the Issues view's error message points right at
  this setting). It only applies to the managed downloaded engine — it has no effect on a
  user-supplied executable (**Use a local executable**), and the field is disabled in that case.
- The **analysis engine** status line shows whether the downloaded BSL Language Server is
  installed, and a **Delete Downloaded Engine** button removes it — for example to force a
  fresh download; the next local analysis downloads it again automatically.
- Every **Refresh** runs a fresh local analysis.
- Which checks run is configured separately — see [Choosing which checks
  run](#choosing-which-checks-run) below; every check bundled with the BSL Language Server is
  enabled by default.
- Branches, the analysis-launch button and the CI settings do not apply in this mode — the
  project is analyzed as a whole.

### Choosing which checks run

Which diagnostics local analysis reports is configured on a separate page: **Preferences** →
**SonarQube** → **BSL Checks** (the `BslChecksPreferencePage` class).

- Diagnostics are shown as a tree (**Key** and **Name** columns) whose structure follows the
  **"Group by"** dropdown above the tree: **By type** (the default) — grouped by the BSL
  Language Server's own diagnostic type (Code smell, Error, Vulnerability, Security Hotspot);
  **By tag** — grouped by BSL Language Server tags (`standard`, `badpractice`, `performance`,
  `sql`, `brainoverload` and the like; a multi-tag diagnostic appears once under each of its
  tags); **No grouping** — a flat list. A row's tooltip also shows its type and tags. Each group
  has its own checkbox (toggles every diagnostic in that group at once, and shows a tri-state
  when the group is a mix of enabled and disabled) and its own **"Disabled N of M"** count. A
  checked diagnostic is enabled, an unchecked one is disabled. Every diagnostic is enabled by
  default.
- **Description of the selected check.** Selecting a check in the tree shows its description
  below — name, type and tags, then the BSL Language Server description text — plus an **Open the
  rule's online documentation** link. This helps you decide whether a check is worth keeping. The
  description texts come from a catalog populated after the first local analysis or via the
  **Fetch Checks List** button (see below); until the catalog is filled, a hint to run an
  analysis is shown instead. **In server mode** no local analysis runs, so the catalog is never
  filled automatically — press **Fetch Checks List**, which works in either mode (it downloads the
  BSL Language Server and reads the list from it).
- The **Apply Recommended Profile** button and the "Duplicates EDT check: …" tooltip are
  independent of the tree's grouping — they use a separate, plugin-bundled classification of
  reasons (EDT validator duplicates, needs-tuning, not-a-good-fit, other) and disable the
  recommended set in one click — EDT validator duplicates + needs-tuning + not-a-good-fit
  diagnostics (the **Other** category is left untouched). This is opt-in: nothing changes until
  the button is pressed, so the default stays every diagnostic enabled, exactly as before.
- This reason classification is a first cut bundled with the plugin, not an authoritative one;
  the community is welcome to refine it via a Pull Request (see [issue
  #3](https://github.com/Jimmo910/edt-sonarq-plugin/issues/3)).
- The filter field searches by key or name; **Enable All** / **Disable All** flip every
  diagnostic regardless of the current filter or category. The **"Disabled N of M"** label below
  the tree tracks the total number currently disabled.
- The full catalog of 186 known diagnostics ships with the plugin, so the tree is grouped and
  populated from the start, even before a local analysis or a checks-list fetch has ever run.
  This bundled catalog is merged with (not replaced by) a cache that is filled in automatically
  after every successful local analysis, or on demand with the **Fetch Checks List** button,
  which analyzes an empty temporary folder to obtain the full list without a single real issue.
  If the BSL Language Server has not been downloaded yet, the first use of either the button or
  a local analysis downloads it — about 170 MB, and requires internet access.
- The selection made on this page — whether checked by hand or by **Apply Recommended
  Profile** — is applied and stored the same way as before: through a generated BSL Language
  Server configuration file, passed to the analysis via the `--configuration` flag. If the
  project already has its own `.bsl-language-server.json` (at the project root or under `src/`),
  that file always takes priority: analysis uses it instead of the generated one, and the page's
  selection is ignored for that project.

### Analysis scope

The project's **Properties → SonarQube** page (see [Project binding](#2-project-binding) above)
has an **Analysis scope (local mode)** group with two independent filters. Both apply only to
local analysis mode, and both default to empty — meaning "analyze everything", today's behavior,
unchanged.

- **Base branch** — an editable combo pre-filled with the repository's local branch names. When
  set, only issues on lines that differ from that base are shown (the base branch or commit
  compared against your working copy, including uncommitted edits) — the same idea as EDT's own
  "hide errors of the base branch". If the value can't be resolved (the project isn't inside a
  git repository, or the ref doesn't exist), the filter is skipped and every issue is shown —
  never silently hidden.
- **Subsystems** — a checkbox tree read from the project's `src/Subsystems` folder (nested
  subsystems included). Leave everything unchecked to analyze the whole project; check one or
  more subsystems to restrict analysis to them — checking a subsystem also includes everything
  nested under it (handled by the BSL Language Server itself, via its `subsystemsFilter`
  diagnostic parameter). The **Refresh** button re-reads the tree from disk (for example after
  adding a new subsystem) without discarding the current selection.

If the project ships its own `.bsl-language-server.json`, it takes priority over the generated
checks configuration, and — like the disabled-diagnostics selection — the subsystem filter is not
applied for that project either. The base-branch line filter is independent of the checks
configuration, though, and still applies even then.

## Editor markers

The **Editor markers** group on the preference page:

- **Show issues in the standard Problems view** (on by default) — issues go into the standard
  **Eclipse Problems** view and show up as underlines in the editor. Severity mapping:
  BLOCKER/CRITICAL → warnings, everything else → info. Issues never become errors, so they do
  not count as errors of the project. The message starts with the severity: "SonarQube,
  critical: …". Turn the checkbox off to see issues only in the plugin's own view.
- **Refresh automatically in background** + **Interval (minutes)** — periodic background
  refresh of issues and markers even while the view is closed (server mode only).

> **Important.** These markers do **not** show up in EDT's own **Configuration Problems**
> view — that view only shows EDT's own metadata-model validator findings, and third-party
> plugins cannot feed issues into it. SonarQube issues appear in the standard **Problems** view
> and as editor underlines, as described above.

Markers are **transient**: they are rebuilt on every refresh, and after an EDT restart the
Problems view is empty until the first refresh.

## Quick-suppressing false positives

If a specific issue is a false positive, you can suppress it right from EDT, with no manual code
editing:

- **right-click** the issue in the **SonarQube Issues** view → **Suppress issue**;
- or use the **Quick Fix** on that issue's marker in the Problems view.

The action wraps the flagged line with a pair of BSL Language Server suppression comments:
`// BSLLS:<RuleKey>-off` on the line above, and `// BSLLS:<RuleKey>-on` on the line below. Both
the BSL Language Server itself (local mode) and the server-side `sonar-bsl-plugin-community`
(the same diagnostics engine) honor this pair, and stop reporting that rule on the flagged
line — no need to copy the comments by hand.

When the file is already open in an editor, the edit lands directly in the open document and can
be undone; otherwise it is written straight to disk.

## How it works

**Server mode.** The plugin acts as a SonarQube Web API reader: it loads issues by project
key and branch (`/api/issues/search`, paginated), the branch list
(`/api/project_branches/list`), and detects the server edition (`/api/navigation/global`) to
know whether branches are supported. Rule descriptions are not fetched from the server: their
text comes from the BSL Language Server diagnostics catalog and is shown on the
[Choosing which checks run](#choosing-which-checks-run) settings page - identically in both
modes. On top of that, the **Run Branch Analysis** button can launch an analysis itself — with
a local scanner (auto-downloaded or at a given path) or via a CI trigger — and wait for the
server to process the report, after which the view refreshes.

**Local mode.** The plugin runs the BSL Language Server native build in `--analyze` mode over
the project's sources, gets a **SARIF** report, and builds the same issue tree, filters and
markers from it. No SonarQube server and no Java are needed.

## Building from source

Requires **JDK 25** and **Maven 3.9.4 or newer** (enforced by the build; there is no Maven wrapper).

```powershell
$env:JAVA_HOME = '<path-to-jdk-25>'
mvn clean verify
```

The p2 repository is produced at
`repositories/ru.jimmo.edt.sonarq.repository/target/repository/` (plus a zip archive of the
same content).

The build targets EDT 2026.2 by default. To build against 2027.1, set the `edt.target` property (PowerShell
needs the quotes):

```powershell
mvn clean verify "-Dedt.target=2027.1"
```

EDT unit versions are pinned in `targets/default/*.target`. 1C updates the p2 repository in place, so after an
EDT point release the build can no longer find the old versions and they have to be replaced.

## Known limitations

- The server returns **at most 10,000 issues** (a SonarQube Web API ceiling); if you hit it,
  narrow the filters on the server side.
- Branches are supported only on commercial SonarQube editions; Community Edition shows the
  single main branch.
- In local mode the project's `src/` folder is analyzed (the conventional 1C configuration
  layout), or the project root when there is no `src/`.
- The recommended-profile reason classification (the "BSL Checks" page) is a deliberately
  incomplete first cut bundled with the plugin; it is refined by the community via pull requests
  (see [issue #3](https://github.com/Jimmo910/edt-sonarq-plugin/issues/3)).
- The subsystem filter matches by subsystem name (as the BSL Language Server itself does), so
  same-named subsystems under different parents are filtered together.
- Diagnostics from the vendored BSL Language Server downloader (`io.github.1c-syntax:utils`) go to
  the EDT error log: the bundle ships a minimal SLF4J binding of its own
  (`ru.jimmo.edt.sonarq.core.logging`) that forwards ERROR/WARN/INFO to `Platform.getLog`.
  DEBUG/TRACE are dropped, so the log stays readable.

## Feedback

Questions, bugs and suggestions — via the **Issues** tab of the project's GitHub repository.

## License

Licensed under the [Eclipse Public License 2.0](LICENSE).

The plugin bundles third-party libraries under their own licenses:
`io.github.1c-syntax:utils` (**LGPL-3.0-or-later**), `org.semver4j:semver4j` (MIT),
`org.slf4j:slf4j-api` (MIT) and `org.jspecify:jspecify` (Apache-2.0). They ship as separate,
unmodified JAR files under the bundle's `lib/` directory; the full list with versions, source
links and the LGPL-3.0 section 4 note is in
[about.html](bundles/ru.jimmo.edt.sonarq.ui/about.html), and the license texts are in
[licenses/](bundles/ru.jimmo.edt.sonarq.ui/licenses/). The project's own code stays under
EPL-2.0.
