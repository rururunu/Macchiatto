@file:OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)
@file:Suppress("DEPRECATION_ERROR", "DEPRECATION")

package app.macchiatto

import androidx.compose.foundation.layout.*
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.*
import androidx.compose.ui.input.key.*
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.*
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.nio.file.Path
import java.util.UUID
import java.util.prefs.Preferences
import org.junit.jupiter.api.Assertions.*

class ComposerScrollTest {
    @Test fun caretTracksWrappedAndExplicitLines(@TempDir home: Path) {
        val prefs = Preferences.userRoot().node("app/macchiatto/test/" + UUID.randomUUID())
        // Disable the broker polling jobs for this isolated editor.
        val scope = CoroutineScope(SupervisorJob().apply { cancel() })
        val store = ConnectionTabs(scope, emptyArray(), Workspace(home), prefs).current
        try {
            for (scale in listOf(1f, 1.5f)) checkEditor(store, scale)
        } finally {
            store.tabs.close()
            prefs.removeNode()
        }
    }

    private fun checkEditor(store: Store, scale: Float) {
        val draft = store.draft
        draft.format = "Text"
        draft.value = TextFieldValue("")
        val colors = Ink(scale == 1f)
        val strings = Strings("zh-CN")
        val scene = ImageComposeScene((875 * scale).toInt(), (245 * scale).toInt(), Density(scale)) {
            CompositionLocalProvider(LocalInk provides colors, LocalStrings provides strings) {
                Box(Modifier.fillMaxSize().padding(10.dp)) { Composer(store) }
            }
        }
        var time = System.nanoTime()
        fun settle() {
            repeat(12) {
                time += 30_000_000L
                scene.render(time).close()
            }
        }
        fun axisOf(node: SemanticsNode): ScrollAxisRange? =
            node.config.getOrNull(SemanticsProperties.VerticalScrollAxisRange)
                ?: node.children.firstNotNullOfOrNull { axisOf(it) }
        fun checkPosition(text: String, offset: Int, end: Boolean) {
            draft.value = TextFieldValue(text, TextRange(offset))
            settle()
            val axis = scene.semanticsOwners.firstNotNullOf { axisOf(it.unmergedRootSemanticsNode) }
            assertTrue(axis.maxValue() > 0f)
            assertEquals(if (end) axis.maxValue() else 0f, axis.value(), 1f)
        }
        try {
            settle()
            val point = Offset(100f * scale, 90f * scale)
            scene.sendPointerEvent(PointerEventType.Press, point, button = PointerButton.Primary)
            scene.sendPointerEvent(PointerEventType.Release, point, button = PointerButton.Primary)
            settle()
            @OptIn(androidx.compose.ui.InternalComposeUiApi::class)
            fun enter(ctrl: Boolean, key: Key = Key.Enter) {
                scene.sendKeyEvent(KeyEvent(key, KeyEventType.KeyDown, isCtrlPressed = ctrl))
                scene.sendKeyEvent(KeyEvent(key, KeyEventType.KeyUp, isCtrlPressed = ctrl))
                settle()
            }
            draft.value = TextFieldValue("ABC", TextRange(1,2))
            settle()
            enter(true)
            assertEquals("A\nC", draft.value.text)
            assertEquals("", store.dialog)
            draft.format = "JSON"
            draft.value = TextFieldValue("{}", TextRange(1))
            settle()
            enter(true, Key.NumPadEnter)
            assertEquals("{\n  \n}", draft.value.text)
            assertEquals("", store.dialog)
            enter(false)
            assertEquals("create", store.dialog) // Send without a profile opens the connection form.
            store.dialog = ""
            assertEquals("{\n  \n}", draft.value.text)
            draft.format = "Text"
            val long = (1..22).joinToString("\n") { "sensor $it" }
            checkPosition(long, long.length, true)
            checkPosition(long, 0, false)
            val wrapped = "{\"message\":\"" + "abcdefghij ".repeat(71) + "END\"}\n"
            checkPosition(wrapped, wrapped.length, true)
            checkPosition(wrapped, 0, false)
            draft.format = "JSON"
            val json = "[\n" + (1..22).joinToString(",\n") + "\n]"
            checkPosition(json, json.length, true)
        } finally {
            scene.close()
        }
    }
}
