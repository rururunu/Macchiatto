@file:OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)
@file:Suppress("DEPRECATION_ERROR", "DEPRECATION")

package app.macchiatto

import androidx.compose.foundation.layout.*
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.*
import androidx.compose.ui.semantics.*
import androidx.compose.ui.unit.*
import java.nio.file.Path
import java.util.UUID
import java.util.prefs.Preferences
import kotlinx.coroutines.*
import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.condition.EnabledIfSystemProperty
import org.junit.jupiter.api.io.TempDir

class SubscriptionTest {
    private fun withStore(dir: Path, block: suspend (Store) -> Unit) = runBlocking {
        val prefs = Preferences.userRoot().node("app/macchiatto/test/" + UUID.randomUUID())
        val child = CoroutineScope(coroutineContext + Job())
        val s = ConnectionTabs(child, emptyArray(), Workspace(dir), prefs).current
        try { block(s) } finally { child.cancel(); s.tabs.close(); prefs.removeNode() }
    }

    @Test fun renamePreservesState(@TempDir dir: Path) = withStore(dir) { s ->
        val p = Broker.Profile.local()
        p.filters["alpha"] = 0
        p.filters["beta"] = 2
        s.saveConnection(p, "", false, false)
        s.dispatch(Intent.Find(Filter("alpha", 1, "needle", 2)))
        s.draft.topic = "independent"
        s.dispatch(Intent.SetColor("alpha", 0x58279a))
        s.dispatch(Intent.Subscribe("beta", 1, "alpha"))
        yield()
        assertEquals("duplicate", s.notice)
        s.dispatch(Intent.Subscribe("new/+", 1, "alpha"))
        yield()
        assertEquals(listOf("new/+", "beta"), s.filters.keys.toList())
        assertEquals(0x58279a, s.topicColors["new/+"])
        assertEquals(Filter("new/+", 1, "needle", 2), s.query)
        assertEquals("independent", s.draft.topic)
        s.dispatch(Intent.Subscribe("beta", null))
        yield()
        assertEquals("new/+", s.query.topic)
        s.dispatch(Intent.Subscribe("new/+", null))
        yield()
        assertEquals(Filter("", 1, "needle", 2), s.query)
    }

    @Test fun rightClickDoesNotSelect(@TempDir dir: Path) = withStore(dir) { s ->
        val p = Broker.Profile.local()
        p.filters["factory/+/temp"] = 1
        s.saveConnection(p, "", false, false)
        val colors = Ink(false)
        val strings = Strings("zh-CN")
        val scene = ImageComposeScene(510, 370, Density(1.5f)) {
            CompositionLocalProvider(LocalInk provides colors, LocalStrings provides strings) {
                Box(Modifier.fillMaxSize().surface(colors.canvas, colors.panelEdge, 8).padding(14.dp)) {
                    SubscriptionRow(s, "factory/+/temp")
                }
            }
        }
        var time = System.nanoTime()
        fun settle(save: Boolean = false) {
            repeat(16) {
                time += 30_000_000L
                scene.render(time).use { image ->
                    if (save && it == 15 && System.getenv("MACCHIATTO_MENU_PREVIEW") == "1")
                        java.io.File("build/subscription-menu.png").writeBytes(image.encodeToData()!!.bytes)
                }
            }
        }
        fun click(point: Offset, button: PointerButton) {
            scene.sendPointerEvent(PointerEventType.Press, point, button = button)
            scene.sendPointerEvent(PointerEventType.Release, point, button = button)
        }
        fun labels(node: SemanticsNode): List<String> =
            node.config.getOrNull(SemanticsProperties.Text).orEmpty().map { it.text } +
                node.children.flatMap { labels(it) }
        try {
            settle()
            click(Offset(100f, 53f), PointerButton.Secondary)
            settle(true)
            assertEquals("", s.query.topic)
            val menu = scene.semanticsOwners.flatMap { labels(it.unmergedRootSemanticsNode) }
            for (key in listOf("editSubscription", "topicColor", "deleteSubscription"))
                assertTrue(strings(key) in menu, menu.toString())
            click(Offset(176f, 92f), PointerButton.Primary)
            settle()
            assertEquals("editSubscription", s.dialog)
            assertEquals("factory/+/temp", s.editingTopic)
            assertEquals("", s.query.topic)
        } finally { scene.close() }
    }

    @Test @EnabledIfSystemProperty(named="mqtt.port", matches="[0-9]+")
    fun liveEdit(@TempDir dir: Path) = withStore(dir) { s ->
        val old = "macchiatto/edit/" + UUID.randomUUID()
        val next = "$old/renamed"
        val endpoint = "tcp://127.0.0.1:" + System.getProperty("mqtt.port")
        val profile = Broker.Profile("test", endpoint, "", "", "5.0", true, linkedMapOf())
        s.saveConnection(profile, "", false, true)
        withTimeout(10000) {
            while (s.link != "online") delay(20)
            s.dispatch(Intent.Subscribe(old, 0))
            while (s.filters[old] != 0) delay(20)
            s.draft.qos = 2
            s.dispatch(Intent.Send)
            while (s.history.snapshot().none { !it.sent }) delay(20)
            assertEquals(0, s.history.snapshot().first { !it.sent }.qos)
            s.dispatch(Intent.Subscribe(old, 2, old))
            while (s.filters[old] != 2) delay(20)
            s.dispatch(Intent.Send)
            while (s.history.snapshot().none { !it.sent && it.qos == 2 }) delay(20)
            s.dispatch(Intent.Subscribe(next, 1, old))
            while (s.filters[next] != 1) delay(20)
            assertEquals(next, s.draft.topic)
            s.dispatch(Intent.Send)
            while (s.history.snapshot().none { !it.sent && it.topic == next && it.qos == 1 }) delay(20)
            s.dispatch(Intent.Subscribe(next, null))
            while (s.filters.isNotEmpty()) delay(20)
            assertEquals("", s.query.topic)
            assertEquals(3, s.history.snapshot().count { !it.sent })
        }
    }
}
