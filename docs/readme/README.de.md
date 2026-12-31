# Macchiatto Desktop

[English](../../README.md) · [简体中文](README.zh-CN.md) · [日本語](README.ja.md) · **Deutsch** · [Русский](README.ru.md) · [Français](README.fr.md) · [Español](README.es.md)

Macchiatto ist ein MQTT-Client für den Desktop auf Basis von [MQTT-Macchiatto](https://github.com/rururunu/MQTT-Macchiatto). Öffne jeden Broker in einem eigenen Tab, verfolge Nachrichten in Echtzeit und vergleiche JSON-Daten mit der vorigen Nachricht im selben Topic.

**Windows x64** · **v1.0.0** · [Downloads](https://github.com/rururunu/Macchiatto/releases) · [Technische Anleitung (Englisch)](../TECHNICAL.md)

![Zwei Verbindungen, farbige Abonnements, gesendete und empfangene Nachrichten und der JSON-Editor](../screenshots/de/workspace.png)

## Installation

Starte das **MSI-Paket** oder entpacke das **Windows-ZIP** vollständig und öffne `Macchiatto.exe`. Java ist in beiden Paketen enthalten. Wähle die Sprache beim ersten Start oder später unter **Einstellungen → Sprache**.

## Die erste Nachricht senden

Verwende einen Testbroker. Mit Docker Desktop kannst du EMQX lokal starten. Führe dazu [.\tools\start-emqx.ps1](../../tools/start-emqx.ps1) in PowerShell im Projektverzeichnis aus.

1. Öffne mit **Strg+K** eine neue Verbindung oder nutze den Einrichtungsdialog. Gib einen Namen und für den lokalen EMQX-Broker die Adresse `tcp://127.0.0.1:1883` ein. Klicke auf **Speichern und verbinden**.
2. Drücke **Strg+N** und abonniere `macchiatto/test` mit QoS 1.
3. Trage `macchiatto/test` als **Ziel-Topic** ein. Wähle **JSON** und gib `{"temperature":23.6}` ein. Mit **Enter** sendest du die Nachricht, mit **Strg+Enter** fügst du eine neue Zeile ein.

Bei lokalem EMQX erscheint die gesendete Nachricht rechts und die empfangene Kopie links. Mit **Strg+F** filterst du die Nachrichten. Wenn du nach oben scrollst, bleibt die Ansicht stehen und der Empfang läuft weiter.

| Verlauf im dunklen Modus | Sprache und Akzentfarbe wählen |
| --- | --- |
| ![Verlauf im dunklen Modus](../screenshots/de/history.png) | ![Sprache und Akzentfarbe wählen](../screenshots/de/settings.png) |

**Lokaler Verlauf** · Pro Verbindung speichert Macchiatto bis zu 100.000 Nachrichten oder etwa 64 MiB unverschlüsselt in SQLite. **Strg+E** exportiert auch ausgeblendete Nachrichten aus dem Cache. Beim Leeren der Nachrichten wird der lokale Verlauf der Verbindung gelöscht.

**Aus dem Quellcode starten** · Richte JDK 25 und JetBrains Runtime 25 ein und führe `.\gradlew.bat run` aus. Hinweise zu Einrichtung, Architektur, Tests und Paketerstellung enthält die [technische Anleitung](../TECHNICAL.md).
