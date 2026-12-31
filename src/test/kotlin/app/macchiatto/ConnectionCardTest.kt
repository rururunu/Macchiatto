@file:OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)
@file:Suppress("DEPRECATION_ERROR", "DEPRECATION")

package app.macchiatto

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.*
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Test
import java.io.File

class ConnectionCardTest {
    @Test fun compactAddressRetainsTransportAndPort() {
        assertEquals("127.0.0.1:1883", connectionAddress("tcp://127.0.0.1:1883"))
        assertEquals("[::1]:1883", connectionAddress("tcp://[::1]:1883"))
        for (uri in listOf("ssl://broker:8883", "wss://broker:8084/mqtt")) {
            assertEquals(uri, connectionAddress(uri))
        }
    }

    @Test fun selectAndEditStaySeparate() {
        for (dark in listOf(false, true)) {
            val colors = Ink(dark)
            var edits = 0
            var selections = 0
            val scene = ImageComposeScene(432, 315, Density(1.5f)) {
                CompositionLocalProvider(LocalInk provides colors, LocalStrings provides Strings("zh-CN")) {
                    Column(Modifier.fillMaxSize().background(colors.canvas).padding(10.dp)
                        .surface(colors.canvas, colors.panelEdge, panelRadius, 3).padding(12.dp)) {
                        Txt(tr("connections"), 11, colors.muted, mod = Modifier.padding(start = 6.dp, bottom = 6.dp))
                        ConnectionCard("Local", "tcp://127.0.0.1:1883", true, "online",
                            { selections++ }, { edits++ })
                        ConnectionCard("开发环境", "ssl://dev.example.com:8883", false, "offline",
                            { selections++ }, { edits++ })
                    }
                }
            }
            try {
                var time = System.nanoTime()
                fun settle(label: String) {
                    repeat(20) {
                        time += 30_000_000L
                        scene.render(time).use { image ->
                            if (it == 19 && System.getenv("MACCHIATTO_CARD_PREVIEW") == "1") {
                                val theme = if (dark) "dark" else "light"
                                File("build/connection-$theme-$label.png").writeBytes(image.encodeToData()!!.bytes)
                            }
                        }
                    }
                }
                fun click(point: Offset) {
                    scene.sendPointerEvent(PointerEventType.Press, point, button = PointerButton.Primary)
                    scene.sendPointerEvent(PointerEventType.Release, point, button = PointerButton.Primary)
                }
                settle("idle")
                val edit = Offset(369f, 111f)
                scene.sendPointerEvent(PointerEventType.Move, edit)
                settle("hover")
                click(edit)
                assertEquals(1, edits)
                assertEquals(0, selections)
                click(Offset(135f, 198f))
                assertEquals(1, selections)
                assertEquals(1, edits)
            } finally { scene.close() }
        }
    }
}
