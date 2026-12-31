@file:OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)
@file:Suppress("DEPRECATION_ERROR", "DEPRECATION")

package app.macchiatto

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.semantics.*
import androidx.compose.ui.unit.Density
import kotlinx.coroutines.*
import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.nio.file.Path
import java.util.UUID
import java.util.prefs.Preferences

class TemplateDialogTest {
    private fun nodes(node: SemanticsNode): List<SemanticsNode> =
        listOf(node) + node.children.flatMap(::nodes)

    @Test fun openEmptySaveAndReload(@TempDir dir: Path) {
        val prefs = Preferences.userRoot().node("app/macchiatto/test/" + UUID.randomUUID())
        val scope = CoroutineScope(SupervisorJob().apply { cancel() })
        val item = Template("Sample", "test/topic", """{"ok":true}""", "JSON", 2)
        val owner = java.awt.Frame()
        try {
            for (language in listOf("zh-CN", "en")) {
                val strings = Strings(language)
                val colors = Ink(language == "en")
                val home = dir.resolve(language)
                val initial = ConnectionTabs(scope, emptyArray(), Workspace(home), prefs).current
                try {
                    val scene = ImageComposeScene(870, 600, Density(1f)) {
                        CompositionLocalProvider(LocalInk provides colors, LocalStrings provides strings) {
                            Dialogs(initial, owner)
                        }
                    }
                    try {
                        initial.dialog = "templates"
                        render(scene)
                        assertTrue(strings("emptytemplates") in labels(scene))
                        assertTrue(strings("template") in labels(scene))
                        click(scene, strings("saveas"))
                        assertEquals("save", initial.dialog)
                        render(scene)
                        initial.draft.apply(item)
                        val editor = all(scene).firstNotNullOf { it.config.getOrNull(SemanticsActions.SetText) }
                        assertTrue(editor.action!!.invoke(androidx.compose.ui.text.AnnotatedString(item.name)))
                        render(scene)
                        click(scene, strings("save"))
                        assertEquals(listOf(item), initial.templates.toList())
                        assertEquals("", initial.dialog)
                    } finally { scene.close() }
                } finally { initial.tabs.close() }

                val restored = ConnectionTabs(scope, emptyArray(), Workspace(home), prefs).current
                try {
                    restored.dialog = "templates"
                    val scene = ImageComposeScene(870, 600, Density(1f)) {
                        CompositionLocalProvider(LocalInk provides colors, LocalStrings provides strings) {
                            Dialogs(restored, owner)
                        }
                    }
                    try {
                        render(scene)
                        assertTrue(item.name in labels(scene))
                        click(scene, strings("load"))
                        assertEquals("", restored.dialog)
                        assertEquals(item.topic, restored.draft.topic)
                        assertEquals(item.body, restored.draft.value.text)
                        assertEquals(item.format, restored.draft.format)
                        assertEquals(item.qos, restored.draft.qos)
                        assertFalse(restored.draft.retain)
                    } finally { scene.close() }
                } finally { restored.tabs.close() }
            }
        } finally {
            owner.dispose()
            prefs.removeNode()
        }
    }

    private var time = System.nanoTime()
    private fun render(scene: ImageComposeScene) {
        repeat(12) {
            time += 30_000_000
            scene.render(time).close()
        }
    }
    private fun all(scene: ImageComposeScene) =
        scene.semanticsOwners.flatMap { nodes(it.unmergedRootSemanticsNode) }
    private fun labels(scene: ImageComposeScene) =
        all(scene).flatMap { node -> node.config.getOrNull(SemanticsProperties.Text).orEmpty().map { it.text } }

    private fun click(scene: ImageComposeScene, label: String) {
        val button = all(scene).first { node ->
            node.config.getOrNull(SemanticsActions.OnClick) != null && nodes(node).any { child ->
                child.config.getOrNull(SemanticsProperties.Text)?.any { it.text == label } == true
            }
        }
        assertTrue(button.config[SemanticsActions.OnClick].action!!.invoke())
    }
}
