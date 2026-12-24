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

A plugin for **1C:Enterprise Development Tools (EDT)** that shows **SonarQube** issues where you write 1C code: in
a view of its own, in the editor and in the Problems view. The issues of the whole project come from the server, and
the modules you change are checked on your computer at once.

![The SonarQube Issues view below the editor, a new issue is marked as live](docs/images/01-live.png)

*A mistake is seen at once: the live issue came up a few seconds after the edit, before any analysis on the server.*

## What you see

The SonarQube Issues view has three tabs:

- **My changes**: issues in the modules that differ from the base branch, new ones first;
- **Open module**: issues in the module open in the editor;
- **Whole project**: everything the last analysis found.

Every issue tells where it comes from: the server or the live check. You can search the issues, hide severities and
group by module, rule or severity. A double click opens the code, and the description of the rule is shown beside the
list. The view shows the project of the module you work in and loads the list by itself.

![The whole project in the dark theme](docs/images/05-dark.png)

*The whole project and the description of a rule in the dark theme.*

![The narrow view](docs/images/02-main-narrow.png)

*A narrow view keeps what matters most.*

**In the editor** SonarQube issues have a teal underline and a hover titled "SonarQube", so they are not mistaken for
checks of EDT. **In the Problems view** they are warnings and infos, never errors, and do not count as errors of the
project. The Configuration Problems view of EDT does not show them.

![The SonarQube hover in the editor](docs/images/03-hover.png)

*The hover in the editor: the description of the rule, suppression and the way to the list.*

Where EDT has a message of its own on the same text, its hover is shown, because it offers quick fixes. The SonarQube
issue stays in the list, and the icon in the ruler shows its message as well.

To suppress a false positive, choose Suppress in the context menu or in the hover. The plugin puts the comments
`// BSLLS:<Rule>-off` and `// BSLLS:<Rule>-on` around the code. Both BSL Language Server and the BSL plugin for
SonarQube understand them.

## Connecting for the first time

1. Open the view: **Window** > **Show View** > **Other...** > **SonarQube** > **SonarQube Issues**, or press Alt+Shift+Q
   and then U.
2. Press "Connect server" and enter the address of SonarQube and a token. Create the token in SonarQube under **My Account** >
   **Security**. EDT keeps it in its secure storage.
3. Open any module. The plugin looks for the project on the server by the git repository. When it is not sure, it asks
   whether this is the right project or lets you choose.

<img src="docs/images/06-settings.png" width="640" alt="The SonarQube settings">

*The address of the server and a token are all it takes to connect.*

The project must have been analysed on the server, for example in CI with
[sonar-bsl-plugin-community](https://github.com/1c-syntax/sonar-bsl-plugin-community).

## Live analysis

After an edit the plugin checks the changed modules with BSL Language Server and the rules of the quality profile on
the server. It compares the old and the new text of a module, adds new issues to the list of the server and removes the
fixed ones. There is no need to wait for an analysis on the server.

- The engine (about 170 MB) is downloaded once. It needs no Java.
- On a large configuration it takes about 1.7 GB of memory and about a minute to read the metadata.
- The first 200 changed modules of one project are checked: the project you work in.
- Rules that need the code of other modules may miss something. Such issues appear after an analysis on the server.

You can switch the live check off in the settings. The view then shows the last analysis only and says so.

## Branches and merge requests

If the server supports branches, the plugin chooses what to show by the current git branch:

- the branch has an open merge request: its issues and the list of the target branch;
- the branch was analysed: its list;
- neither: the list of the base or main branch, with a note.

Another branch or merge request can be chosen at the top of the view. If your branch has several merge requests, the
plugin asks you to choose one.

![Choosing a branch or a merge request](docs/images/04-branches.png)

*The merge request is found by the git branch, another one can be chosen from the list.*

**Community Build** has no branches: the plugin shows the only analysis of the project and checks your edits live.
With the [sonarqube-community-branch-plugin](https://github.com/mc1arke/sonarqube-community-branch-plugin) it works like
a server with branches.

## Working without a server

Choose "Check without a server" in the view or tick "Work without a server" in the settings. Changed and open
modules are checked live, and the command "Check the whole project" in the view menu builds the list for the whole
project. If there are more than 50,000 issues, the most severe ones are kept, and the view shows how many there are in
all. You can go on working meanwhile: modules that change during the check are left out of the list and checked live.
The last result is still there after a restart of EDT.

We measured an open configuration enlarged to 15,636 modules and 13 million lines: with the default 4 GB of memory the
check took 14 minutes (Windows, 8 cores). Time and memory depend on the configuration and the computer: for another
configuration of the same size, on macOS, 4 GB were not enough. You can cancel the check and raise the memory in the
settings. If that does not help, connect a server.

If the project is not in git, the My changes tab shows the modules you have changed since EDT was started.

The rules for the work without a server are chosen under **Preferences** > **SonarQube** > **BSL Checks**. If the
project has a `.bsl-language-server.json` file, that file is used instead. The properties of the project can limit the
full check to subsystems and to the lines that differ from the base branch.

## Settings

**Preferences** > **SonarQube**:

| Group | What it has |
|---|---|
| **Connection** | The address of the server, the token, a connection test, the work without a server; under more options the timeout and the certificate file |
| **Live analysis** | The switch; under more options the engine version, your own engine file and the memory for the full check |
| **Show issues** | In the editor, in the Problems view, how often to refresh the list (every 15 minutes by default) |
| **Running an analysis** | How to analyse a branch: a local sonar-scanner or the address of a CI pipeline |

**Project properties** > **SonarQube** tells which project of the server is used. Usually nothing has to be entered
there.

## Proxy and certificates

**Proxy.** The plugin uses the proxy settings of EDT: **Preferences** > **General** > **Network Connections**. Direct,
manual and native settings, the bypass list, the user name and the password all apply. A change needs no restart; changes
made in the operating system are noticed within 30 seconds.

- EDT reads native settings on Windows and Linux. On macOS enter the proxy manually.
- SOCKS proxies are not supported: the plugin says so and does not connect past the proxy.
- The password goes to the proxy only. SonarQube can be reached only through proxies that accept the Basic scheme; with a
  proxy that accepts nothing but NTLM, Kerberos or Digest the connection fails.
- By default Java does not send a Basic password to a proxy when the server address starts with https. The plugin does not
  change Java settings of the whole EDT but tells you about it. To allow it, add the line
  `-Djdk.http.auth.tunneling.disabledSchemes=` to the end of `1cedt.ini` and restart EDT. This applies to all of EDT.

**Certificates.** The plugin trusts the certificates of Java and of the operating system: the trusted roots of Windows,
the macOS keychain as far as it trusts them for servers, the common certificate file of Linux. If the certificate of the
server comes from a private issuer unknown to the system, ask the administrator for the certificate file of this issuer
(PEM or CRT, also a chain) and choose it in the **Connection** group under more options. Only the plugin trusts it. The
host name and the dates are always checked, and this cannot be switched off. However, Java does not check the dates of a
certificate it is told to trust: an expired issuer still vouches for a valid server certificate, and the certificate of
the server itself, if it is in the file, is accepted even after it has expired.

**sonar-scanner** is a separate program. The plugin passes the proxy, the password and the certificate file to it in
`SONAR_SCANNER_...` environment variables, not on the command line. Your own variables, scanner arguments and
`~/.sonar/ssl/truststore.p12` take precedence. Old scanner versions that you have set yourself may not know these
variables. The bypass list is applied to the address of SonarQube only.

## Running a branch analysis

The command "Run the branch analysis" in the view menu sends the code to the server with sonar-scanner or starts a CI pipeline.
The token needs the **Execute Analysis** permission. The plugin first asks the server where the result will go and asks
you to confirm if it would overwrite anything. If that cannot be found out, the analysis does not start.

The CI address may contain `{branch}`, which is replaced by the branch. For GitLab:

```
https://gitlab.example.com/api/v4/projects/<id>/trigger/pipeline?token=<trigger_token>&ref={branch}
```

This address is kept in the ordinary settings, not in the secure storage, so use a token that can only start the
pipeline.

## Requirements

- 1C:EDT **2026.2 or newer**. The plugin is built for Java 25, the runtime of EDT 2026.2. For EDT 2026.1 use version
  0.8.1.
- SonarQube with an analysed 1C project, if you work with a server.
- Access to GitHub, directly or through a proxy, to download the engine once. You can set your own engine file instead.

CI builds the plugin and runs the tests for EDT 2026.2 and 2027.1. The release archive is built for 2026.2.

**EDT 2027.1 on macOS.** In EDT 2027.1.0+609 for macOS (x86_64) the plugin could not be installed from the command line
(p2 director): the installer reported that the file `ripgrep/rg` of the EDT bundle
`com.e1c.edt.ai.ripgrep.native.macosx` does not exist. The file is indeed missing in the installed EDT. Installation
through the menu was not tried. In a copy of EDT with this file added the plugin was installed and works.

## Installation

**From the update site** (recommended):

1. In EDT: `Help` → `Install New Software…` → `Add…`, paste the address
   `https://jimmo910.github.io/edt-sonarq-plugin/`.
2. Select the **SonarQ in EDT** feature and finish the wizard.
3. Restart EDT when prompted.

To update the plugin, open `Help` → `Install New Software…` and follow the `already installed` link. Select
**SonarQ in EDT** and press `Update…`.

**From a p2 update-site archive**:

1. Download the `ru.jimmo.edt.sonarq.repository` update-site zip from the project's
   **Releases** page (or build it yourself — see [Building from source](#building-from-source)).
2. In EDT: `Help` → `Install New Software…` → `Add…` → `Archive…`, point it at the
   downloaded zip, select the **SonarQ in EDT** feature, and finish the wizard.
3. Restart EDT when prompted.

During the installation EDT may show two prompts in English. "Trust Authorities" may ask about `https://code.1c.ai`,
which is 1C's own update site and not part of this plugin. With the update site the same prompt may also list
`https://jimmo910.github.io`, the site of this plugin. "Trust Artifacts" warns that the plugin is not signed; in
both prompts the "Trust Selected" button becomes active only after you tick every row.

**From the command line** (p2 director) — for scripted / unattended installs:

```
<edt-install>/1cedtc.exe -nosplash -application org.eclipse.equinox.p2.director ^
  -repository file:/<path-to-extracted-repository> ^
  -installIU ru.jimmo.edt.sonarq.feature.feature.group ^
  -vm <path-to-jdk25>/bin/javaw.exe
```

## Limits

- The server returns at most 10,000 issues. If there are more, the view says so.
- My changes and the comparison with the server need a git repository.
- Without a server the `src` folder of the project is checked, or the whole project folder if there is none.
- Subsystems are matched by name, so subsystems with the same name are checked together.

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
