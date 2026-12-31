package app.macchiatto

import androidx.compose.foundation.layout.*
import androidx.compose.material.LinearProgressIndicator
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.*
import java.awt.Desktop
import java.net.URI
import java.nio.file.Files
import java.nio.file.Path

internal enum class UpdatePhase { Idle, Checking, Current, Failed, Available, Downloading, Ready, Preparing }

internal class Updates(private val scope: CoroutineScope,
    val launcher: Path? = packagedLauncher(),
    private val latest: (Boolean) -> Release? = ::latestRelease,
    private val download: (Release, (Int) -> Unit) -> Path = ::downloadRelease
) : AutoCloseable {
    var phase by mutableStateOf(UpdatePhase.Idle)
        private set
    var release by mutableStateOf<Release?>(null)
        private set
    var progress by mutableIntStateOf(0)
        private set
    var error by mutableStateOf("")
        private set
    private var file: Path? = null
    private var job: Job? = null
    private var handedOff = false

    fun check() {
        if (job?.isActive == true || release != null) return
        phase = UpdatePhase.Checking
        job = scope.launch {
            try {
                release = withContext(Dispatchers.IO) {
                    latest(launcher != null && Files.exists(launcher.resolveSibling("app/portable")))
                }
                phase = if (release == null) UpdatePhase.Current else UpdatePhase.Available
            } catch (e: Exception) {
                if (e is CancellationException) throw e
                phase = UpdatePhase.Failed
            }
        }
    }

    fun fetch() {
        val target = release ?: return
        if (phase != UpdatePhase.Available) return
        error = ""
        if (launcher == null) {
            runCatching { Desktop.getDesktop().browse(URI.create(releasesPage)) }
                .onFailure { error = "updateFailed" }
            return
        }
        progress = 0
        phase = UpdatePhase.Downloading
        job = scope.launch {
            try {
                file = withContext(Dispatchers.IO) {
                    val context = currentCoroutineContext()
                    download(target) { percent ->
                        context.ensureActive()
                        progress = percent
                    }
                }
                phase = UpdatePhase.Ready
            } catch (e: Exception) {
                if (e is CancellationException) throw e
                error = "updateFailed"
                phase = UpdatePhase.Available
            }
        }
    }

    fun install(message: String, exit: () -> Unit) {
        val target = release ?: return
        val archive = file ?: return
        val exe = launcher ?: return
        if (phase != UpdatePhase.Ready) return
        phase = UpdatePhase.Preparing
        error = ""
        job = scope.launch {
            var process: Process? = null
            try {
                withContext(Dispatchers.IO) {
                    val ready = archive.resolveSibling("ready")
                    Files.deleteIfExists(ready)
                    val helper = startInstaller(exe, archive, target, message)
                    process = helper
                    withTimeout(120000) {
                        while (!Files.exists(ready) || Files.size(ready) == 0L) {
                            check(helper.isAlive)
                            delay(100)
                        }
                        check(helper.isAlive)
                    }
                }
                handedOff = true
                exit()
            } catch (e: Exception) {
                process?.destroy()
                if (e is CancellationException && e !is TimeoutCancellationException) throw e
                phase = UpdatePhase.Ready
                error = "installFailed"
            }
        }
    }

    override fun close() {
        job?.cancel()
        if (!handedOff) file?.let { runCatching { Files.deleteIfExists(it) } }
    }
}

@Composable
internal fun UpdateCheck(s: Store) {
    val updates = s.tabs.updates
    val phase = updates.phase
    val checking = phase == UpdatePhase.Checking
    val label = when (phase) {
        UpdatePhase.Checking -> "checking"
        UpdatePhase.Current -> "upToDate"
        UpdatePhase.Failed -> "retryUpdate"
        UpdatePhase.Idle -> "checkUpdate"
        else -> "update"
    }
    Press({
        if (updates.release != null) s.dialog = "update" else if (!checking) updates.check()
    }, Modifier.height(30.dp)) {
        Txt(tr(label),12,if (phase == UpdatePhase.Failed) ink.muted else ink.accent, mod=Modifier.padding(horizontal=6.dp))
    }
}

@Composable
internal fun UpdateDialog(updates: Updates, dismiss: () -> Unit, exit: () -> Unit) {
    val target = updates.release ?: return
    val strings = tr
    val phase = updates.phase
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Txt("Macchiatto",15,weight=FontWeight.SemiBold,mod=Modifier.weight(1f))
        Txt("v$appVersion  →  " + target.tag,13,ink.accent,code=true)
    }
    if (target.notes.isNotBlank()) Txt(target.notes,13,ink.text,max=100)
    Txt(target.name + "  ·  " + tr.number(target.size / 1048576.0,1) + " MiB",11,ink.muted,code=true,max=2)
    if (updates.launcher != null) Txt(tr("restartHint"),12,ink.muted,max=4)
    if (phase == UpdatePhase.Downloading) {
        LinearProgressIndicator(updates.progress / 100f,Modifier.fillMaxWidth(),color=ink.accent,backgroundColor=ink.wash)
    }
    if (updates.error.isNotEmpty()) Txt(tr(updates.error),12,ink.fail,max=3)
    Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically) {
        if (phase != UpdatePhase.Preparing) Btn(tr("later"),action=dismiss)
        Spacer(Modifier.weight(1f))
        when (phase) {
            UpdatePhase.Downloading -> Txt(tr("downloading") + "  " + updates.progress + "%",12,ink.accent)
            UpdatePhase.Preparing -> Txt(tr("preparing"),13,ink.accent)
            UpdatePhase.Ready -> Btn(tr("restartUpdate"),true) { updates.install(strings("installFailed"),exit) }
            else -> Btn(tr(if (updates.launcher == null) "openRelease" else "downloadUpdate"),true) { updates.fetch() }
        }
    }
}
