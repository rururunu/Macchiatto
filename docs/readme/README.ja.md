# Macchiatto Desktop

[English](../../README.md) · [简体中文](README.zh-CN.md) · **日本語** · [Deutsch](README.de.md) · [Русский](README.ru.md) · [Français](README.fr.md) · [Español](README.es.md)

Macchiatto は [MQTT-Macchiatto](https://github.com/rururunu/MQTT-Macchiatto) を使ったデスクトップ向け MQTT クライアントです。ブローカーごとにタブを開き、メッセージをリアルタイムで確認したり、同じトピックの前回の JSON と比較したりできます。

**Windows x64** · **v1.0.0** · [リリース](https://github.com/rururunu/Macchiatto/releases) · [技術ガイド（英語）](../TECHNICAL.md)

![接続タブ、色分けされた購読トピック、送受信メッセージ、JSON エディター](../screenshots/ja/workspace.png)

## インストール

**MSI** を実行するか、**Windows 用 ZIP** をすべて展開して `Macchiatto.exe` を開きます。どちらも Java を同梱しています。初回起動時に言語を選べます。スキップした場合は「設定 → 言語」で変更できます。

## 最初のメッセージを送受信する

テスト用のブローカーを用意します。Docker Desktop があれば、リポジトリのルートで PowerShell から [.\tools\start-emqx.ps1](../../tools/start-emqx.ps1) を実行してローカルの EMQX を起動できます。

1. 初回設定画面を使うか、**Ctrl+K** を押します。接続名を入力し、ローカルの EMQX の場合はアドレスに `tcp://127.0.0.1:1883` を指定して「保存して接続」を選びます。
2. **Ctrl+N** を押し、QoS 1 で `macchiatto/test` を購読します。
3. 「送信先トピック」に `macchiatto/test` を指定し、形式を **JSON** にして `{"temperature":23.6}` と入力します。**Enter** で送信、**Ctrl+Enter** で改行します。

ローカルの EMQX では、送信したメッセージが右側に、受信した同じメッセージが左側に表示されます。**Ctrl+F** で絞り込めます。上にスクロールすると自動追従が止まり、受信は続きます。

| ダークモードで履歴を確認 | 言語とアクセントカラーを選択 |
| --- | --- |
| ![ダークモードで履歴を確認](../screenshots/ja/history.png) | ![言語とアクセントカラーを選択](../screenshots/ja/settings.png) |

**ローカル履歴** · 接続ごとに最大 10 万件または約 64 MiB まで、暗号化せずに SQLite に保存します。**Ctrl+E** で非表示のメッセージを含むキャッシュ全体をエクスポートできます。メッセージをクリアするとその接続の履歴も削除されます。

**ソースから起動** · JDK 25 と JetBrains Runtime 25 を設定し、`.\gradlew.bat run` を実行します。環境設定、構成、テスト、パッケージ作成については[技術ガイド（英語）](../TECHNICAL.md)をご覧ください。
