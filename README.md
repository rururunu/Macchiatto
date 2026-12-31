# Macchiatto Desktop

**English** · [简体中文](docs/readme/README.zh-CN.md) · [日本語](docs/readme/README.ja.md) · [Deutsch](docs/readme/README.de.md) · [Русский](docs/readme/README.ru.md) · [Français](docs/readme/README.fr.md) · [Español](docs/readme/README.es.md)

Macchiatto is a desktop MQTT client built on [MQTT-Macchiatto](https://github.com/rururunu/MQTT-Macchiatto). Keep brokers in separate tabs, follow live messages, and compare JSON payloads with the previous message on the same topic.

**Windows x64** · **v1.0.0** · [Releases](https://github.com/rururunu/Macchiatto/releases) · [Technical guide](docs/TECHNICAL.md)

![Two broker tabs, color-coded subscriptions, incoming and outgoing messages, and a JSON editor](docs/screenshots/en/workspace.png)

## Install

Run the **MSI** or extract the entire **Windows ZIP** and open `Macchiatto.exe`. Both packages include Java. Choose a language on first launch or skip setup and change it later under **Settings → Language**.

## Send your first message

Use a test broker. To run EMQX locally with Docker Desktop, run [.\tools\start-emqx.ps1](tools/start-emqx.ps1) in PowerShell from the repository root.

1. Press **Ctrl+K** or use the first-run form. Name the connection, enter `tcp://127.0.0.1:1883` for local EMQX, and choose **Save and connect**.
2. Press **Ctrl+N** and subscribe to `macchiatto/test` with QoS 1.
3. Set **Target topic** to `macchiatto/test`, select **JSON**, and enter `{"temperature":23.6}`. Press **Enter** to publish or **Ctrl+Enter** for a new line.

On local EMQX, the sent message appears on the right and its echo on the left. Use **Ctrl+F** to filter messages. Scroll up to pause the view while new messages continue to arrive.

| Review history in dark mode | Choose a language and accent color |
| --- | --- |
| ![Review history in dark mode](docs/screenshots/en/history.png) | ![Choose a language and accent color](docs/screenshots/en/settings.png) |

**Local history** · Each connection keeps up to 100,000 messages or about 64 MiB in unencrypted SQLite storage. **Ctrl+E** exports all cached messages, including hidden results. Clearing a connection’s messages also deletes its local history.

**Build from source** · With JDK 25 and JetBrains Runtime 25 configured, run `.\gradlew.bat run`. See the [Technical guide](docs/TECHNICAL.md) for setup, architecture, tests, and packaging.
