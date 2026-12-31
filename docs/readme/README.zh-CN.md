# Macchiatto Desktop

[English](../../README.md) · **简体中文** · [日本語](README.ja.md) · [Deutsch](README.de.md) · [Русский](README.ru.md) · [Français](README.fr.md) · [Español](README.es.md)

Macchiatto 是基于 [MQTT-Macchiatto](https://github.com/rururunu/MQTT-Macchiatto) 的桌面 MQTT 客户端。你可以用不同标签页连接多个服务器，实时查看收发消息，也可以对比同一主题前后两条 JSON 的变化。

**Windows x64** · **v1.0.0** · [下载发行版](https://github.com/rururunu/Macchiatto/releases) · [技术文档](../TECHNICAL.zh-CN.md)

![两个连接标签、按颜色区分的订阅、收发消息和 JSON 编辑器](../screenshots/zh-CN/workspace.png)

## 安装

运行 **MSI 安装包**，或完整解压 **Windows ZIP** 后打开 `Macchiatto.exe`。两种方式都自带 Java。首次启动可选择语言，也可以跳过，稍后在「设置 → 语言」中切换。

## 收发第一条消息

准备一个测试服务器。如果已安装 Docker Desktop，可在项目根目录用 PowerShell 运行 [.\tools\start-emqx.ps1](../../tools/start-emqx.ps1) 启动本地 EMQX。

1. 在首次引导中填写连接名称，或按 **Ctrl+K** 新建连接。本地 EMQX 地址填 `tcp://127.0.0.1:1883`，点击「保存并连接」。
2. 按 **Ctrl+N** 订阅 `macchiatto/test`，选择 QoS 1。
3. 在「目标主题」填入 `macchiatto/test`，格式选 **JSON**，输入 `{"temperature":23.6}`。按 **Enter** 发送，按 **Ctrl+Enter** 换行。

使用本地 EMQX 时，右侧会显示发出的消息，左侧会收到同一条消息。按 **Ctrl+F** 可以筛选消息，向上滚动可以暂停跟随，后台继续接收。

| 深色模式下回看历史 | 切换语言和界面主色 |
| --- | --- |
| ![深色模式下回看历史](../screenshots/zh-CN/history.png) | ![切换语言和界面主色](../screenshots/zh-CN/settings.png) |

**本地历史** · 每个连接最多保存 10 万条消息或约 64 MiB，SQLite 数据库未加密。按 **Ctrl+E** 导出全部缓存，包含被筛选隐藏的消息。清空消息也会删除该连接的本地历史。

**从源码运行** · 配置好 JDK 25 和 JetBrains Runtime 25 后执行 `.\gradlew.bat run`。环境配置、架构、测试和打包步骤见[技术文档](../TECHNICAL.zh-CN.md)。
