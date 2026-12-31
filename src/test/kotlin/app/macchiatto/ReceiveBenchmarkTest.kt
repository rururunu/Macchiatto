@file:OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)
@file:Suppress("DEPRECATION_ERROR", "DEPRECATION")

package app.macchiatto

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.unit.Density
import kotlinx.coroutines.*
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable
import org.junit.jupiter.api.io.TempDir
import java.nio.file.Path
import java.sql.DriverManager
import java.util.UUID
import java.util.concurrent.TimeUnit
import java.util.concurrent.locks.LockSupport
import java.util.prefs.Preferences

/** Explicit opt-in only. Uses a disposable workspace and a local test broker. */
@EnabledIfEnvironmentVariable(named = "MACCHIATTO_BENCHMARK", matches = "1")
class ReceiveBenchmarkTest {
    private val batch = 50
    private val batches = 1_000
    private val messages = Array(batch * batches) { seq ->
        """{"seq":$seq,"temperature":23.6,"unit":"C","sensor":"studio"}""".padEnd(128).encodeToByteArray()
    }

    @Test fun receiveAndPersist(@TempDir home: Path) = runBlocking {
        val port = requireNotNull(System.getProperty("mqtt.port")) { "Set -Dmqtt.port to a local test broker port" }.toInt()
        for (round in 1..3) trial(home.resolve("run-$round"), port, round)
    }

    private suspend fun trial(dir: Path, port: Int, round: Int) = coroutineScope {
        val topic = "macchiatto/bench/" + UUID.randomUUID()
        val profile = Broker.Profile("Receiver", "tcp://127.0.0.1:$port", "", "", "3.1.1", true, linkedMapOf())
        val prefs = Preferences.userRoot().node("app/macchiatto/test/" + UUID.randomUUID())
        val sent = LongArray(messages.size)
        val delays = try {
            ConnectionTabs(this, emptyArray(), Workspace(dir), prefs).use { tabs ->
                val store = tabs.current
                store.saveConnection(profile, "", false, true)
                MacchiattoAdapter(History()).use { publisher ->
                    publisher.connect(profile, "")
                    withTimeout(10_000) {
                        while (store.link != "online" || publisher.state != "online") delay(10)
                        store.dispatch(Intent.Subscribe(topic, 0))
                        while (store.filters[topic] != 0) delay(10)
                    }
                    store.dispatch(Intent.Find(Filter()))
                    val strings = Strings("en")
                    val colors = Ink(false)
                    val scene = ImageComposeScene(1220, 780, Density(1f)) {
                        CompositionLocalProvider(LocalInspectionMode provides true, LocalInk provides colors,
                            LocalStrings provides strings) { DesktopContent(tabs) }
                    }
                    try {
                        repeat(12) { scene.render(System.nanoTime()).close(); delay(16) }
                        val sender = async(Dispatchers.IO) {
                            val start = System.nanoTime()
                            repeat(batches) { index ->
                                val deadline = start + index * 10_000_000L
                                while (System.nanoTime() < deadline) LockSupport.parkNanos(deadline - System.nanoTime())
                                repeat(batch) { offset ->
                                    val seq = index * batch + offset
                                    sent[seq] = System.currentTimeMillis()
                                    publisher.send(topic, messages[seq], 0, false).get(5, TimeUnit.SECONDS)
                                }
                            }
                            (System.nanoTime() - start) / 1e6
                        }
                        withTimeout(30_000) {
                            while (!sender.isCompleted || store.lines.firstOrNull()?.m?.id != store.history.end() - 1 ||
                                store.history.count.sum() < messages.size) {
                                scene.render(System.nanoTime()).close()
                                delay(16)
                            }
                        }
                        scene.render(System.nanoTime()).close()
                        val durationMs = sender.await()
                        val rows = store.history.snapshot()
                        check(rows.size == messages.size)
                        check(store.lines.first().m.body.contentEquals(messages.last()))
                        val lag = LongArray(rows.size) { i ->
                            val m = rows[i]
                            check(!m.sent && m.topic == topic && m.body.contentEquals(messages[i])) { "Unexpected message $i" }
                            m.time - sent[i]
                        }
                        check(lag.min() >= 0) { "Wall clock moved backwards" }
                        println("Round $round: publishMs=$durationMs received=${rows.size} lastCallbackMs=${rows.last().time - sent.first()}")
                        lag.sortedArray()
                    } finally { scene.close() }
                }
            }
        } finally { prefs.removeNode() }
        // Check the database after normal shutdown, including the final flush.
        var stored = 0
        DriverManager.getConnection("jdbc:sqlite:" + dir.resolve("messages.sqlite")).use { db ->
            db.createStatement().use { sql ->
                sql.executeQuery("SELECT body FROM messages WHERE sent=0 ORDER BY seq").use { rows ->
                    while (rows.next()) {
                        check(rows.getBytes(1).contentEquals(messages[stored])) { "Unexpected SQLite row $stored" }
                        stored++
                    }
                }
            }
        }
        check(stored == messages.size)
        fun percentile(p: Int) = delays[(p * delays.size + 99) / 100 - 1]
        println("Round $round: SQLite=$stored callbackMs p50=${percentile(50)} p95=${percentile(95)} p99=${percentile(99)}")
    }
}
