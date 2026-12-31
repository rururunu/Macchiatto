# Macchiatto Desktop · Developer guide

[English README](../README.md) · [简体中文技术文档](TECHNICAL.zh-CN.md)

This guide covers the Windows x64 build. To use the packaged app, follow the [installation and first message walkthrough](../README.md). The commands below run in PowerShell at the repository root.

## Run from source

Use a **JDK 25** with `javac` for Gradle and a **JetBrains Runtime 25** with Jewel window support for the desktop process. Point both variables at their installation directories. The paths below are examples.

```powershell
$env:JAVA_HOME = 'C:\Java\jdk-25'
$env:JBR_HOME = 'C:\Java\jbr-25'
.\gradlew.bat -q javaToolchains
.\gradlew.bat run
```

The [wrapper](../gradle/wrapper/gradle-wrapper.properties) downloads Gradle and the first build resolves dependencies. The app opens without Docker or a broker. For persistent local settings, use a root `gradle.properties` file, which Git ignores.

```properties
org.gradle.java.home=C:/Java/jdk-25
macchiatto.jbrHome=C:/Java/jbr-25
```

In IntelliJ IDEA, import [build.gradle](../build.gradle), select the wrapper and JDK 25 as the Gradle JVM, reload the project and run **Macchiatto**. The Gradle `run` task prefers `JBR_HOME` over `macchiatto.jbrHome`. For a direct [Main.kt](../src/main/kotlin/app/macchiatto/Main.kt) launch, select JBR 25 and add `--enable-native-access=ALL-UNNAMED` to the VM options.

## Local broker and tests

With Docker Desktop running, the [bootstrap script](../tools/start-emqx.ps1) creates the dashboard password and node cookie once in `%USERPROFILE%\.macchiatto\emqx.env`. It starts [EMQX 5.8.8](../compose.yaml) with ports bound to loopback. Keep that file private.

```powershell
.\tools\start-emqx.ps1
docker compose ps
.\gradlew.bat test "-Dmqtt.port=1883"
```

The test broker accepts anonymous MQTT connections at `tcp://127.0.0.1:1883`. The [dashboard](http://127.0.0.1:18083/) uses `admin` and the initial `EMQX_DASHBOARD__DEFAULT_PASSWORD` from the environment file. Do not enter the dashboard password in the MQTT connection form.

- `.\gradlew.bat test` skips broker-dependent tests. The UI tests need a graphical desktop session.
- Use a dedicated test broker for the port-enabled suite. It publishes and subscribes under `macchiatto/#`. Results are in `build/reports/tests/test/index.html`.
- `docker compose stop emqx` and `docker compose start emqx` preserve the named volumes.

## How messages reach the screen

```mermaid
flowchart LR
    B[MQTT broker] -->|subscription| A[Broker.java]
    A --> H[History ring]
    H -->|coalesced notification| S[Store]
    S -->|page| V[Stream / LazyColumn]
    H -->|delta| D[MessageLog / SQLite]
    D -->|restore| H
    C[Composer] -->|Intent.Send| S
    S -->|publish via adapter| A
    A -->|publish| B
```

**Ownership.** [ConnectionTabs](../src/main/kotlin/app/macchiatto/ConnectionTabs.kt) owns shared preferences, saved profiles, templates, the update controller and the workspace. Each open tab has a [Store](../src/main/kotlin/app/macchiatto/Store.kt) with its own draft, filters, viewport, history and [engine adapter](../src/main/kotlin/app/macchiatto/Engine.kt). Switching tabs preserves live sessions. Closing a tab disconnects it and discards its draft. Removing a saved connection also deletes its history.

**Receiving.** [Broker](../src/main/java/app/macchiatto/Broker.java) serializes connection and subscription changes on a virtual thread. Each subscription callback appends the original payload, concrete topic and matching filter to [History](../src/main/java/app/macchiatto/History.java). Overlapping subscriptions can generate multiple records. The ring signals once until the UI arms it again. A conflated channel carries wake-ups, leaving payloads in the ring.

**Rendering.** Active views coalesce bursts over approximately 33 ms, or 100 ms while paused. A quiet view can wake immediately. Hidden tabs skip page rendering. These intervals control state updates, not display frame rate. Unfiltered reads use the latest page. Filtered searches run on `Dispatchers.Default` and a generation check discards stale results. [Stream](../src/main/kotlin/app/macchiatto/Stream.kt) renders up to 200 records per page in a reversed `LazyColumn`. Stable IDs preserve history positions. Large unfiltered live batches can reuse visible slots.

**Publishing.** [Composer](../src/main/kotlin/app/macchiatto/Composer.kt) dispatches `Intent.Send` on Enter in the editor. Ctrl+Enter inserts a newline. [Payload](../src/main/java/app/macchiatto/Payload.java) validates JSON or decodes Hex and Base64 before enforcing the 1 MiB payload limit. The broker packet limit is 2 MiB. Wildcards are valid in subscription filters only. Sending an empty retained payload requires confirmation. The outgoing record starts as `sending` and updates on completion. A 15-second timeout leaves delivery uncertain.

**Telemetry.** The active tab samples counters every 500 ms. The overall rate counts new incoming and outgoing history records. Per-filter counts come from subscription callbacks. Mean ACK measures successful QoS 1 and 2 publishes from submission to completion. It does not measure subscriber delivery or render latency. Restored records do not increase live counters.

## Storage and export

[Workspace](../src/main/java/app/macchiatto/Workspace.java) uses `user.home/.macchiatto`. On Windows this is normally `%USERPROFILE%\.macchiatto`. Close the app before copying that directory for backup.

| Location | Contents |
| --- | --- |
| `brokers.json` | Endpoints, usernames, client IDs, protocol, subscriptions and stable history IDs. MQTT passwords are excluded. |
| `templates.json` | Plaintext templates including topics and payloads. |
| `messages.sqlite` | Unencrypted message bodies and metadata keyed by profile and sequence number. SQLite may also create WAL and shared-memory files. |
| Java Preferences, `app/macchiatto/desktop` | First-run status, language, appearance, recent target topics and per-filter color overrides. |

[MessageLog](../src/main/java/app/macchiatto/MessageLog.java) uses one JDBC worker with WAL and batched transactions. A sync runs about 200 ms after the previous run. Normal shutdown waits for queued writes. A crash can lose recent messages. Each connection evicts the oldest entries at 100,000 records or an estimated 64 MiB, whichever comes first. This budget does not cap total JVM memory or physical database size.

Renaming a connection or editing its endpoint keeps the same history ID. Create a separate profile to isolate a different broker. Restoring history neither reconnects nor republishes messages. **Ctrl+E** exports the entire current cache as UTF-8 JSON Lines, including filtered-out messages. Fields are `time` (Unix milliseconds), `topic`, `direction`, `qos`, `retained`, `duplicate` and `payloadBase64`. Treat exports as sensitive. Clearing the stream removes the local history for that connection.

## Controls

| Shortcut | Action |
| --- | --- |
| Ctrl+K / Ctrl+P | Create a connection / open the connection picker |
| Ctrl+Tab / Ctrl+Shift+Tab / Ctrl+W | Next tab / previous tab / close tab |
| Ctrl+N | Subscribe in an open workspace |
| Shift+F10 | Edit, recolor or remove the focused subscription |
| Ctrl+F / Esc | Search by topic or payload / clear search while focused |
| Enter / Ctrl+Enter | Send / insert a newline in the payload editor |
| Ctrl+E / Ctrl+, | Export the cache / open settings |

Scroll up to freeze the view. New records continue entering the bounded ring, so older pages can expire. Open message details to compare JSON with the previous message of the same topic and direction. Forwarding copies the payload into the editor with Retain off.

## Translations and screenshots

The language list and locale formatting live in [I18n.kt](../src/main/kotlin/app/macchiatto/I18n.kt). English is the fallback bundle. Keep keys and message placeholders aligned across all [UTF-8 bundles](../src/main/resources/i18n). When adding a language, update the language list, the resource parity test and the navigation links in all seven READMEs.

[DesktopLayoutTest](../src/test/kotlin/app/macchiatto/DesktopLayoutTest.kt) renders the actual Compose components with isolated sample data. The screenshots exclude OS window buttons. Their message rates are illustrative. Regenerate them in PowerShell, inspect the files, then copy them into the documentation.

```powershell
$env:MACCHIATTO_DOCS = '1'
.\gradlew.bat test --tests app.macchiatto.DesktopLayoutTest --rerun
$env:MACCHIATTO_DOCS = $null
Get-ChildItem build/screenshots -Recurse -Filter *.png
```

```powershell
Copy-Item -Path 'build/screenshots/*' -Destination 'docs/screenshots' -Recurse -Force
```

## Windows packaging and updates

1. Set `JAVA_HOME` and `JBR_HOME` as above. Install WiX 3 and put `candle.exe` and `light.exe` on `PATH` for MSI builds.
2. Keep the version in [build.gradle](../build.gradle), [Releases.kt](../src/main/kotlin/app/macchiatto/Releases.kt) and the READMEs in sync. Use three numeric components without a leading `v` in code.
3. Run `.\package.ps1 -Msi`. The [packaging script](../package.ps1) runs tests, creates a portable app, ZIP, MSI and `latest.json` under `dist/compose-1.0.0/` for v1.0.0. For a repeat build, supply a fresh directory with `-Output dist/rebuild`. Without `-Msi` the script builds only the portable distribution and its manifest.
4. For a stable [GitHub Release](https://github.com/rururunu/Macchiatto/releases), use the matching tag, for example `v1.0.0`. Attach `Macchiatto-1.0.0.msi`, `Macchiatto-1.0.0-windows-x64.zip` and `latest.json` from the same build. Keep the filenames intact. The [upstream logo license](../src/main/resources/brand/LICENSE) covers the bundled brand asset.

[Updates](../src/main/kotlin/app/macchiatto/Updates.kt) checks at startup, every six hours and on request from Settings. The client queries the latest stable release API and falls back to the latest release’s `latest.json` on error. It checks the package size and SHA-256 against release metadata. These checks detect corruption but provide no independent publisher signature.

The sidebar shows an update only when a newer matching package is available. Save drafts and close other instances before confirming installation. The [Windows helper](../src/main/resources/install-update.ps1) waits for exit, installs the MSI or swaps the portable files, then starts the app. Keep `app/portable` in the writable ZIP installation. The helper keeps the old portable files under `.backup-*`. A development launch opens the release page instead of replacing source files.

## Troubleshooting

| Symptom | First check |
| --- | --- |
| Gradle cannot find Java 25 | Run `.\gradlew.bat -q javaToolchains` and confirm a JDK 25 with `bin/javac.exe` is listed. |
| Custom window fails to open | Verify `JBR_HOME` and the runtime selected for the run configuration. Restart the IDE after changing environment variables. |
| Connected but no echo | Check the exact topic, active subscription, paused view, direction filter and broker permissions. |
| Update check fails | Verify the public release tag and matching assets, including `latest.json`. Retry after network or API limits clear. |
