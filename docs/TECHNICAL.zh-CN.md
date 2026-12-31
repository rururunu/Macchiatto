# Macchiatto Desktop 技术文档

[中文使用说明](readme/README.zh-CN.md) · [English developer guide](TECHNICAL.md)

本文适用于 Windows x64。使用安装包的用户可以直接阅读[安装与收发第一条消息](readme/README.zh-CN.md)。以下命令均在项目根目录的 PowerShell 中执行。

## 从源码启动

Gradle 编译需要包含 `javac` 的 **JDK 25**，桌面进程使用支持 Jewel 窗口扩展的 **JetBrains Runtime 25**。将示例路径替换为本机安装目录，路径指向 `bin` 的上级目录。

```powershell
$env:JAVA_HOME = 'C:\Java\jdk-25'
$env:JBR_HOME = 'C:\Java\jbr-25'
.\gradlew.bat -q javaToolchains
.\gradlew.bat run
```

项目使用 [Gradle Wrapper](../gradle/wrapper/gradle-wrapper.properties)。首次构建需要联网下载 Gradle 和依赖。打开应用无需启动 Docker 或 MQTT 服务器。也可以将以下配置写入根目录的 `gradle.properties`，Git 已忽略该文件。

```properties
org.gradle.java.home=C:/Java/jdk-25
macchiatto.jbrHome=C:/Java/jbr-25
```

使用 IntelliJ IDEA 时，打开 [build.gradle](../build.gradle)，选择项目的 Wrapper，将 Gradle JVM 设为 JDK 25。刷新 Gradle 项目后运行共享配置 **Macchiatto**。Gradle 的 `run` 任务优先读取 `JBR_HOME`，其次读取 `macchiatto.jbrHome`。直接运行 [Main.kt](../src/main/kotlin/app/macchiatto/Main.kt) 时，需在运行配置中选择 JBR 25，并添加 VM 参数 `--enable-native-access=ALL-UNNAMED`。

## 本地 EMQX 与测试

先启动 Docker Desktop。[启动脚本](../tools/start-emqx.ps1) 首次运行会生成管理密码和节点 Cookie，保存在 `%USERPROFILE%\.macchiatto\emqx.env`。请勿分享此文件。[Compose 配置](../compose.yaml) 使用 EMQX 5.8.8，端口仅绑定到本机。

```powershell
.\tools\start-emqx.ps1
docker compose ps
.\gradlew.bat test "-Dmqtt.port=1883"
```

本地 MQTT 地址为 `tcp://127.0.0.1:1883`，默认允许匿名连接。[管理面板](http://127.0.0.1:18083/) 的用户名是 `admin`，初始密码取自上述环境文件中的 `EMQX_DASHBOARD__DEFAULT_PASSWORD`。MQTT 连接表单无需填写管理面板密码。

- 单独运行 `.\gradlew.bat test` 会跳过依赖 Broker 的用例。界面测试需要图形桌面环境。
- 指定端口后，测试会在 `macchiatto/#` 下真实收发消息。请使用独立测试实例，报告位于 `build/reports/tests/test/index.html`。
- 运行 `docker compose stop emqx` 停止服务，运行 `docker compose start emqx` 恢复。两者都会保留命名卷。

## 一条消息如何进入界面

```mermaid
flowchart LR
    B[MQTT 服务器] -->|订阅回调| A[Broker.java]
    A --> H[History 环形缓冲]
    H -->|合并通知| S[Store]
    S -->|消息页| V[Stream / LazyColumn]
    H -->|增量写入| D[MessageLog / SQLite]
    D -->|恢复记录| H
    C[Composer] -->|Intent.Send| S
    S -->|适配器发布| A
    A -->|发送| B
```

**状态归属。** [ConnectionTabs](../src/main/kotlin/app/macchiatto/ConnectionTabs.kt) 管理共享偏好、连接配置、模板、更新和工作区。每个标签有独立的 [Store](../src/main/kotlin/app/macchiatto/Store.kt)，其中包含草稿、筛选条件、视口、历史记录和[引擎适配器](../src/main/kotlin/app/macchiatto/Engine.kt)。切换标签时后台连接继续接收消息。关闭标签会断开连接并丢弃草稿，删除连接还会删除相应的本地历史。

**接收。** [Broker](../src/main/java/app/macchiatto/Broker.java) 通过虚拟线程串行处理连接和订阅变更。订阅回调将原始载荷、具体主题和命中的订阅过滤器写入 [History](../src/main/java/app/macchiatto/History.java)。订阅范围重叠时，同一条发布可能触发多次回调。环形缓冲发出通知后，在界面重新启用通知前不会重复唤醒。协程通道只合并唤醒信号，消息体保留在缓冲区。

**渲染。** 活动视图在突发流量下约每 33 毫秒合并一次刷新，暂停时约为 100 毫秒。低流量时新消息可立即唤醒界面。隐藏的标签跳过消息页刷新。这些间隔控制状态更新，实际显示帧率取决于渲染耗时。无筛选时直接取最新页。搜索在 `Dispatchers.Default` 上运行，查询代次变化后丢弃旧结果。[Stream](../src/main/kotlin/app/macchiatto/Stream.kt) 使用反向 `LazyColumn`，每页最多 200 条。回看时按消息 ID 保持位置，无筛选且大批量刷新时可复用可见行。

**发送。** 在 [Composer](../src/main/kotlin/app/macchiatto/Composer.kt) 的载荷编辑区按 Enter 触发 `Intent.Send`，Ctrl+Enter 换行。[Payload](../src/main/java/app/macchiatto/Payload.java) 校验 JSON 或解码 Hex、Base64，然后检查 1 MiB 的载荷上限。连接报文上限为 2 MiB。订阅可使用通配符，发布必须填写具体主题。发送空的保留消息前需要确认。发送记录先标记为 `sending`，异步操作完成后更新状态。15 秒超时表示未确认送达。

**性能指标。** 活动标签每 500 毫秒采样。总体速率统计新写入的收发记录，单个订阅的速率统计其回调次数。平均 ACK 计算 QoS 1 和 2 成功发布从提交到完成的耗时，不能据此推断订阅端收到消息或完成绘制的时间。旧记录恢复时不会计入实时吞吐。

## 数据、备份与导出

[Workspace](../src/main/java/app/macchiatto/Workspace.java) 在 Java 用户主目录下创建 `.macchiatto`，Windows 通常位于 `%USERPROFILE%\.macchiatto`。备份时先退出应用，再复制整个目录。

| 位置 | 内容 |
| --- | --- |
| `brokers.json` | 地址、用户名、客户端 ID、协议、订阅和历史记录标识。MQTT 密码不落盘。 |
| `templates.json` | 明文模板，包括主题和载荷。 |
| `messages.sqlite` | 按连接标识和序号保存的未加密消息体与元数据。运行时可能还有 WAL 和共享内存文件。 |
| Java Preferences 的 `app/macchiatto/desktop` 节点 | 首次引导状态、语言、外观、近期发布主题和订阅配色。 |

[MessageLog](../src/main/java/app/macchiatto/MessageLog.java) 使用单独的 JDBC 工作线程、WAL 和批量事务。一次同步结束约 200 毫秒后启动下一次。正常关闭会等待写入，异常退出可能丢失最近的消息。每个连接最多保存 10 万条或估算的 64 MiB，以先达到的限制为准。超出后淘汰最早的消息。这个限额不等于 JVM 总内存或数据库文件的实际大小。

重命名连接或更换地址会保留原来的历史标识。需要隔离不同服务器的消息时，请新建连接。恢复历史不会自动重连或重发。**Ctrl+E** 导出当前连接全部缓存，包含筛选隐藏的消息。文件使用 UTF-8 JSON Lines，每行包含 `time`（Unix 毫秒）、`topic`、`direction`、`qos`、`retained`、`duplicate` 和 `payloadBase64`。导出文件可能包含敏感数据。清空消息也会删除该连接的本地历史。

## 操作速查

| 快捷键 | 操作 |
| --- | --- |
| Ctrl+K / Ctrl+P | 新建连接 / 打开连接选择器 |
| Ctrl+Tab / Ctrl+Shift+Tab / Ctrl+W | 下一标签 / 上一标签 / 关闭当前标签 |
| Ctrl+N | 在已打开的工作区添加订阅 |
| Shift+F10 | 打开当前订阅的编辑、配色和删除菜单 |
| Ctrl+F / Esc | 搜索主题或载荷 / 在搜索框中清空并收起搜索 |
| Enter / Ctrl+Enter | 在载荷编辑器发送 / 换行 |
| Ctrl+E / Ctrl+, | 导出缓存 / 打开设置 |

上滚后界面暂停跟随，后台仍会接收，超出容量的旧记录仍可能过期。打开消息详情可以对比同主题、同方向的上一条 JSON。转发只会填入草稿，默认关闭 Retain。

## 翻译和截图

语言列表与本地化格式见 [I18n.kt](../src/main/kotlin/app/macchiatto/I18n.kt)，缺少翻译时回退到英文。所有 [UTF-8 资源文件](../src/main/resources/i18n) 的键和格式化占位符应保持一致。新增语言时，同步更新语言列表、翻译一致性测试、对应 README 和各页语言导航。

[DesktopLayoutTest](../src/test/kotlin/app/macchiatto/DesktopLayoutTest.kt) 使用隔离的样例连接和消息渲染真实 Compose 组件。截图不含操作系统绘制的标题栏按钮，图中的速率仅作示例。以下命令可重新生成各语言的图片。

```powershell
$env:MACCHIATTO_DOCS = '1'
.\gradlew.bat test --tests app.macchiatto.DesktopLayoutTest --rerun
$env:MACCHIATTO_DOCS = $null
Get-ChildItem build/screenshots -Recurse -Filter *.png
```

检查图片内容后，再复制到文档目录。

```powershell
Copy-Item -Path 'build/screenshots/*' -Destination 'docs/screenshots' -Recurse -Force
```

## Windows 打包与更新

1. 设置 `JAVA_HOME` 和 `JBR_HOME`。构建 MSI 还需要 WiX 3，确保 `PATH` 中可以找到 `candle.exe` 和 `light.exe`。
2. 同步 [build.gradle](../build.gradle)、[Releases.kt](../src/main/kotlin/app/macchiatto/Releases.kt) 和各语言 README 中的版本。代码使用三段数字，不带 `v`。
3. 执行 `.\package.ps1 -Msi`。[打包脚本](../package.ps1) 运行测试，生成便携目录、ZIP、MSI 和 `latest.json`。v1.0.0 默认输出到 `dist/compose-1.0.0/`。重复构建请选择新目录，例如 `-Output dist/rebuild`。省略 `-Msi` 时只生成便携版及清单。
4. 新建稳定版 [GitHub Release](https://github.com/rururunu/Macchiatto/releases)，标签与版本匹配，例如 `v1.0.0`。上传同一次构建的 `Macchiatto-1.0.0.msi`、`Macchiatto-1.0.0-windows-x64.zip` 和 `latest.json`，保留文件名。随包品牌资源的许可见[上游声明](../src/main/resources/brand/LICENSE)。

[更新控制器](../src/main/kotlin/app/macchiatto/Updates.kt) 在启动时和此后每 6 小时检查一次，也可在设置中手动检查。优先查询最新稳定版 API，失败时回退到最新 Release 的 `latest.json`。客户端使用发布元数据校验大小和 SHA-256。校验可以发现文件损坏，无法替代独立的发行者签名。

发现更新且存在对应安装包时，侧栏才会出现更新入口。确认安装前保存草稿并关闭其他实例。[Windows 更新助手](../src/main/resources/install-update.ps1) 等待退出后安装 MSI 或替换便携文件，再启动应用。便携版请保留 `app/portable` 标记并确保目录可写。旧版保存在 `.backup-*` 目录。源码启动时更新入口打开发布页，避免改动工程。

## 常见问题

| 现象 | 优先检查 |
| --- | --- |
| Gradle 找不到 Java 25 | 执行 `.\gradlew.bat -q javaToolchains`，确认存在包含 `bin/javac.exe` 的 JDK 25。 |
| 窗口无法打开 | 检查 `JBR_HOME` 和运行配置的 JRE。修改环境变量后重新启动 IDEA。 |
| 已连接但收不到回环消息 | 检查订阅是否成功、主题拼写、暂停状态、方向筛选和服务器权限。 |
| 检查更新失败 | 检查公开 Release 的标签、对应安装包和 `latest.json`。网络恢复或 API 限流解除后再试。 |
