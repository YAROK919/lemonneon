# Lumen Launcher

A Windows-only Minecraft launcher built with Kotlin and Compose Multiplatform Desktop.
It manages its own Java runtime, its own instances ("сборки"), mods, worlds and servers —
nothing on the machine has to be installed beforehand except Windows itself.

> The launcher is original work: original name, original icon set drawn in Compose, original
> layout. It is not a fork of, and contains no assets or code from, any existing launcher.

## Contents

- [Prerequisites](#prerequisites)
- [Running from source](#running-from-source)
- [Tests](#tests)
- [Manual smoke checklist](#manual-smoke-checklist)
- [Building an MSI](#building-an-msi)
- [Architecture](#architecture)
- [Where Lumen writes](#where-lumen-writes)
- [Design notes and deviations](#design-notes-and-deviations)

## Prerequisites

| Requirement | Why | Notes |
|---|---|---|
| Windows 10 1809+ / Windows 11, x64 | The product is Windows-only by design | The binary refuses to start elsewhere with an explicit message (`Platform.requireWindowsOrNull`), and packaging targets MSI |
| JDK 21 (17+) | Compiles and runs the launcher | Either a full JDK on `JAVA_HOME`, or the Gradle toolchain resolution below |
| Gradle 8.10.2 | Wrapper is committed; an installed Gradle works too | `gradle/wrapper/gradle-wrapper.properties` pins 8.10.2 |
| NTFS user profile | DPAPI credential storage, SQLite, atomic file moves | Everything runs from `%APPDATA%\Lumen` |

The launcher does **not** require a system Java at runtime: on first launch it downloads
Eclipse Temurin 21 into `%APPDATA%\Lumen\runtime` and uses that private copy for the game.
The JDK above is only needed to build Lumen itself.

## Running from source

```powershell
.\gradlew.bat run
```

That compiles `:core` and `:app` and starts the launcher. The first run creates the data
directory, the SQLite schema and the log file.

If you keep a JDK outside `JAVA_HOME`, point Gradle at it explicitly:

```powershell
$env:JAVA_HOME = 'C:\path\to\jdk-21'
.\gradlew.bat run
```

`tools\build.ps1` is a convenience wrapper used while developing: it sets `JAVA_HOME`,
adds the AF_UNIX loopback workaround (`-Djdk.net.unixdomain.tmpdir`) and forwards its
arguments to Gradle, e.g.

```powershell
.\tools\build.ps1 :core:test
```

## Tests

```powershell
.\gradlew.bat :core:test
```

The suite covers the pure domain modules — the parts where a mistake is silent and expensive:

- `versions/RuleEvaluatorTest`, `MavenCoordinatesTest`, `VersionChannelTest` — rule solving,
  last-match-wins, OS/arch/version/feature predicates, Maven coordinate parsing, manifest
  decoding, version-id sanitisation (ids become directory names).
- `launch/LaunchTest` — command-line assembly, placeholder substitution, legacy arguments,
  crash classification and the support bundle.
- `launch/CrashAnalysisTest` — crash analysis, culprit extraction from stack frames, the fix
  planner (memory, integrity, mod bisect), SHA-1 integrity reports, and the binary-search mod
  wizard's narrowing and undo.
- `mods/CurseForgeFingerprintTest` — the CurseForge MurmurHash2 fingerprint against the reference
  vectors, whitespace stripping and the missing-file path.
- `mods/ModDependencyResolverTest` — transitive resolution, version pins, conflicts,
  cycles, compatibility checks, mod file-name sanitisation.
- `worlds/WorldServiceTest` — world discovery, zip backups, pruning, restore and zip-slip
  traversal refusal.
- `auth/OfflineAccountTest` — the offline UUID scheme, session expiry margins, credential JSON.
- `instances/InstanceModelsTest` — JVM argument encoding, row mapping, loader tokens.
- `content/ContentArchiveTest` — install folders and extensions, shader/pack structure checks,
  `pack_format` probing, and refusal of unreadable archives.
- `servers/ServerPingTest`, `updater/UpdateTest` — MOTD flattening, Discord frame codec,
  SHA-256 digest and Ed25519 signature verification.

## Manual smoke checklist

Run `.\gradlew.bat run` once and check the following in the real window. These are the paths an
automated test cannot see.

**Window and navigation**

1. The window is opaque (`#0B0D11`), not see-through, and drag works by the title bar.
2. The rail icons are concentric with their buttons and the active one shows the mint indicator.
3. `Home`, `Library`, `Servers`, `Settings` all open; `Esc` closes the topmost dialog.

**Catalogue and content installation**

4. Library → «Шейдеры» and «Ресурспаки» list projects, not an empty page; the source pill switches
   between Modrinth and CurseForge, and the compatibility pill reflects the selected instance.
5. Install a shader into a Fabric or Forge instance. The success banner names `shaderpacks`, and
   the downloaded file is a single `.zip` directly inside `shaderpacks/` — not in `mods/`, and not
   extracted into loose files.
6. Install a resource pack. The banner names `resourcepacks`, and the `.zip` at the root of that
   folder contains `pack.mcmeta`.
7. Toggle a shader or pack off and on in the installed list: the file gains/loses the `.disabled`
   suffix and the game's pack list sees the change.
8. Reinstall the same project: only one enabled file for that project remains.
9. Search in the catalogue reacts once after typing stops (200 ms debounce), and `Ctrl+F` focuses
   the search field.
10. A CurseForge search without a configured key shows a message naming Settings → Сеть and
    `LUMEN_CF_API_KEY` instead of an empty list; Modrinth search keeps working. After a key is
    pasted into Settings → Сеть and saved, CurseForge search returns projects.

**Diagnostics**

11. Diagnostics → «Последний отчёт о краше» classifies a real crash report and offers a fix
    button (disable the named mod, raise memory, verify files or start the mod search). The
    «Поиск виновника» card walks the binary search: each step enables a subset of mods and asks
    «проблема ещё есть?»; «Назад» undoes one answer. «История запусков» lists completed runs
    with the exit code and duration; «Центр задач» lists installations with per-file errors and
    a retry button.

**Other screens**

12. Servers → all four monitoring tabs load; sparklines draw and points survive a restart.
13. Settings → «О приложении» opens with the Konami sequence and shows version `1.0.8`, the
    commit and the build date.
14. Log in, launch an instance, and confirm the Discord presence line if presence is enabled and
    an Application ID is set in Settings → Внешний вид.

## Building an MSI

```powershell
.\gradlew.bat :app:packageMsi
```

The installer lands in `app\build\compose\binaries\main\msi\`. It is a per-user install
(`perUserInstall = true`) with a fixed upgrade UUID, a Start-menu entry and a desktop shortcut.
`packageExe` (portable) is also configured.

Packaging needs the JDK's `jpackage` (part of every JDK 17+ install) and WiX Toolset 3.x on
the build machine, which jpackage downloads/uses the first time it builds an MSI.

## Architecture

```mermaid
flowchart TD
    subgraph ui["app — Compose UI (interfaces only)"]
        Shell["Shell + 78 dp icon rail"]
        Screens["Splash · Login · Home · Library · Servers · Settings"]
        Dialogs["Version picker · Instance editor · Crash viewer · Update"]
        AppState["AppState (mutableStateOf, IO dispatcher)"]
    end

    subgraph core["core — pure domain"]
        Registry["ServiceRegistry (manual DI)"]
        Auth["auth: MSAL device code → Xbox Live → XSTS → Minecraft, DPAPI store, offline"]
        Versions["versions: manifest pipeline, rule evaluator, merger, installer"]
        Loaders["loaders: Fabric · Forge · NeoForge · Quilt"]
        Mods["mods: catalogue, dependency solver, optional deps, channels, groups, CurseForge fingerprint, SHA-1 verify"]
        Instances["instances: сборки, memory bounds, JVM args, export/import (.mrpack, ZIP), transfer"]
        Worlds["worlds: discovery, zip backup ×7, restore, world data, schematics, chunk map"]
        Servers["servers: TCP ping, MOTD flattening"]
        Launch["launch: command line, sandboxed processors, crash analysis, fix planning, mod bisect, integrity, run history, task centre"]
        Update["updater: HTTPS manifest, SHA-256 signature"]
        Rpc["rpc: optional Discord presence"]
        Db[("SQLite via JDBC")]
        Http["One shared Ktor HttpClient (OkHttp, HTTP/2)"]
    end

    subgraph runtime["Windows"]
        AppData["%APPDATA%\\Lumen"]
        Temurin["Temurin 21 in runtime/"]
        Game["Minecraft process"]
    end

    Shell --> Screens --> AppState
    AppState --> Registry
    Registry --> Auth & Versions & Loaders & Mods & Instances & Worlds & Servers & Launch & Update & Rpc
    Versions --> Http
    Mods --> Http
    Update --> Http
    Auth --> Http
    Instances --> Db
    Versions --> Db
    AppState --> AppData
    Launch --> Temurin
    Launch --> Game
```

Key invariants:

- **UI depends only on the domain.** `ServiceRegistry` is a hand-written container
  (registration by type, lazy singletons); the screens see `AppState`, which sees the
  services it was constructed with and knows nothing about Ktor, SQLite or HTTP.
- **One HTTP client.** `ServiceRegistry` builds a single `HttpClient` (OkHttp engine, HTTP/2)
  shared by manifests, mods, auth and updates, with retry, timeouts and a descriptive
  `User-Agent`.
- **JSON only through kotlinx.serialization.** No regex parses a manifest.
- **Every write is atomic.** Files are written to `*.part` and moved into place.
- **Errors are never silent.** Each failure carries a message and a recovery action the UI
  renders as a button.

## Where Lumen writes

Everything lives under `%APPDATA%\Lumen` (never `Program Files`):

```
%APPDATA%\Lumen\
  lumen.db            SQLite: settings, versions cache, instances, servers, meta
  logs\               rolling log files
  runtime\            Eclipse Temurin runtimes, one per major version
  versions\           Minecraft and loader profiles, plus client jars
  libraries\          Maven-style library tree
  assets\             asset index + objects
  instances\          one directory per сборка (mods, saves, screenshots, config)
  backups\            world zips, up to 7 per world per instance
```

### Integrations that need your own credentials

Three integrations are tied to an application registration and **nothing is bundled**:

| Integration | Where it comes from | How to get one |
|---|---|---|
| Microsoft sign-in | Settings → Аккаунт, or `LUMEN_MS_CLIENT_ID` | portal.azure.com → App registrations: personal Microsoft accounts, public client, «Allow public client flows» (device code). A borrowed client id — including the official launcher's `00000000402b5328` — is not used: it belongs to another product. |
| CurseForge catalogue | Settings → Сеть, or `LUMEN_CF_API_KEY` / `CURSEFORGE_API_KEY` | Apply for a key at support.curseforge.com. Without it the CurseForge source reports a setup message; Modrinth works regardless. |
| Discord Rich Presence | Settings → Внешний вид, or `LUMEN_DISCORD_CLIENT_ID` | discord.com/developers/applications: create an application, upload an icon, paste its Application ID. Without one presence shows nothing, and the switch says why. |

All three values are stored locally and never logged. Offline ("legacy") accounts need none of
them, and neither does playing the game.

The Discord Application ID is not a secret — it appears in the Discord client — but it still
belongs to one application, so Lumen does not borrow one. Unlike the other two it is shown in the
settings field, so a mistyped value can be corrected in place.

The CurseForge API key is never logged, included in a support bundle or version resource, or sent
anywhere except in the `x-api-key` header to CurseForge. A key saved in Settings is hidden from
the screen after saving — only the «Ключ задан» pill remains.

## Crash diagnostics, content and worlds

Diagnostics lives on its own rail screen, and its actions are the same ones the post-crash banner
offers. Nothing here is a background agent: every button runs one known operation.

- **Crash analysis.** The report is classified (`CrashKind`) and the stack trace is scanned for
  `.jar` frames inside `mods/`; those file names are the *suspects*, not a guess. The fix planner
  turns that into concrete buttons — disable the named mod, raise memory towards half the RAM,
  verify file integrity, or start the binary search.
- **Mod bisect.** Disable half the enabled mods, launch, ask «проблема ещё есть?», keep going.
  The set is halved each step; «Назад» undoes one answer; the empty configuration is tested first
  so "not a mod" is reported honestly.
- **Integrity.** Installed files are re-hashed against the SHA-1 recorded at install time.
  Missing or mismatched files are named and re-downloadable; files with no recorded reference are
  skipped instead of being marked broken.
- **Run history.** One row per completed run — version, loader, log path, exit code, duration —
  stored in SQLite. The log itself is never copied into the database.
- **Task centre.** Installations and updates with progress, per-file errors and a retry for the
  failed files only.
- **Optional dependencies.** Shown as a dialog *before* any download; a choice there is what the
  install receives, so nothing is silently upgraded from optional to required.
- **Channels.** Stable, prerelease and a pinned version for one project.
- **Mod groups.** Named sets of files per instance, toggled together.
- **CurseForge fingerprint.** A local jar is matched to its project with the MurmurHash2
  fingerprint CurseForge itself uses, so an unidentified file becomes an update candidate without
  a name search.
- **Instance exchange.** Export to `.mrpack` (catalogue files in the index, the rest in
  `overrides/`) or a Lumen ZIP; import reads `modrinth.index.json` or `manifest.json` plus the
  overrides folder. No accounts or tokens are read from or written to the archive.
- **Transfer.** Copy an instance to another game version or loader, with the compatible mod
  versions resolved before anything moves; the original instance stays intact.
- **Worlds.** Seed, game time, advancements and mode are read from `level.dat` with a bounded
  NBT reader; schematics are listed with dimensions and block counts; the chunk map shows loaded
  chunks per dimension and deletion requires a successful backup first, then rewrites only the
  affected region headers.

## Design notes and deviations

- **JVM 21 instead of the requested 17.** The environment ships Temurin 21 and the Compose
  toolchain targets it. Nothing in the code relies on 21-only APIs; the compile target is a
  single property in `gradle/libs.versions.toml`-driven build files if 17 is required.
- **Device-code auth is implemented over Ktor directly,** following the MSAL device-code
  flow, rather than depending on the native MSAL library: it keeps the whole chain
  (`/devicecode` → `/token` → Xbox Live `user.auth.xboxlive.com` → XSTS
  `xsts.auth.xboxlive.com` → `api.minecraftservices.com/authentication/login_with_xbox` →
  `/minecraft/profile`) visible and testable, and removes an external native dependency.
- **The launcher is the only process that writes outside the game directory,** and it writes
  only under `%APPDATA%\Lumen`. Downloaded content is treated as untrusted: jars are
  SHA-1-verified, forge/neoforge processors run in a child JVM with a restricted temp dir,
  and archive entries are validated against traversal.
- **Discord Rich Presence is off by default**, needs an Application ID from Settings → Внешний
  вид (or `LUMEN_DISCORD_CLIENT_ID`), and only talks to a local IPC socket; no data leaves the
  machine.
