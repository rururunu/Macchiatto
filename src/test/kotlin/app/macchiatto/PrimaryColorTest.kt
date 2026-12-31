@file:OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)
@file:Suppress("DEPRECATION_ERROR", "DEPRECATION")

package app.macchiatto

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.graphics.*
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.*
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.unit.Density
import kotlinx.coroutines.*
import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.File
import java.nio.file.Path
import java.util.UUID
import java.util.prefs.Preferences

class PrimaryColorTest {
    @Test fun contrast() {
        fun ratio(a: Color, b: Color): Float {
            val x = a.luminance() + .05f
            val y = b.luminance() + .05f
            return maxOf(x,y) / minOf(x,y)
        }
        for (dark in listOf(false,true)) {
            for (rgb in listOf(0,0xFFFFFF,0xFFFF00,0x777777,0x808080,0x10B981,0x5856D6,defaultPrimary)) {
                val ink = Ink(dark,rgb)
                assertEquals(colorRGB(rgb),ink.primary)
                assertTrue(ratio(ink.primary,ink.onPrimary) >= 4.5f)
                assertTrue(ratio(ink.card,ink.accent) >= 4.5f)
                assertTrue(ratio(ink.canvas,ink.accent) >= 4.5f)
                assertEquals(Ink(dark).ok,ink.ok)
            }
        }
    }

    @Test fun settings(@TempDir dir: Path) {
        val prefs = Preferences.userRoot().node("app/macchiatto/test/" + UUID.randomUUID())
        val scope = CoroutineScope(SupervisorJob().apply { cancel() })
        val owner = java.awt.Frame()
        fun start() = ConnectionTabs(scope, emptyArray(), Workspace(dir), prefs)
        try {
            for (language in listOf("zh-CN","en")) {
                prefs.putInt("primaryRgb",0x1000000)
                val t = Strings(language)
                val dark = language == "en"
                start().use { tabs ->
                    assertEquals(defaultPrimary,tabs.primaryRgb)
                    tabs.dark = dark
                    tabs.language = language
                    tabs.current.dialog = "settings"
                    val scene = ImageComposeScene(1040,640,Density(1f)) {
                        val colors = remember(tabs.primaryRgb) { Ink(dark,tabs.primaryRgb) }
                        CompositionLocalProvider(LocalInspectionMode provides true, LocalInk provides colors, LocalStrings provides t) {
                            DesktopContent(tabs)
                            Dialogs(tabs.current,owner)
                        }
                    }
                    var time = System.nanoTime()
                    fun render(name: String = "") {
                        repeat(12) {
                            time += 60_000_000L
                            scene.render(time).use { image ->
                                if (it==11 && name.isNotEmpty() && System.getenv("MACCHIATTO_UI_PREVIEW")=="1")
                                    File("build/ui-$name.png").writeBytes(image.encodeToData()!!.bytes)
                            }
                        }
                    }
                    fun nodes(n: SemanticsNode): List<SemanticsNode> = listOf(n) + n.children.flatMap(::nodes)
                    fun all() = scene.semanticsOwners.flatMap { nodes(it.unmergedRootSemanticsNode) }
                    fun SemanticsNode.has(label: String) =
                        config.getOrNull(SemanticsProperties.Text)?.any { it.text==label } == true ||
                        config.getOrNull(SemanticsProperties.ContentDescription)?.contains(label) == true
                    fun click(key: String) {
                        val button = all().first { n ->
                            n.config.getOrNull(SemanticsActions.OnClick)!=null && nodes(n).any { it.has(t(key)) }
                        }
                        assertTrue(button.config[SemanticsActions.OnClick].action!!.invoke())
                        render()
                    }
                    fun enter(text: String) {
                        val field = all().firstNotNullOf { it.config.getOrNull(SemanticsActions.SetText) }
                        assertTrue(field.action!!.invoke(AnnotatedString(text)))
                        render()
                    }
                    fun drag(key: String, x: Float, y: Float) {
                        val bounds = all().first { it.has(t(key)) }.boundsInWindow
                        val end = Offset(bounds.left + bounds.width*x,bounds.top + bounds.height*y)
                        scene.sendPointerEvent(PointerEventType.Press, bounds.center, button = PointerButton.Primary)
                        scene.sendPointerEvent(PointerEventType.Move, end)
                        scene.sendPointerEvent(PointerEventType.Release, end, button = PointerButton.Primary)
                        render()
                    }
                    try {
                        render()
                        assertEquals(9,all().count { it.config.getOrNull(SemanticsProperties.Role) == Role.RadioButton })
                        click("indigo")
                        assertEquals(0x5856D6,tabs.primaryRgb)
                        assertEquals(tabs.primaryRgb,prefs.getInt("primaryRgb",-1))
                        render(if(dark) "settings-dark" else "settings")
                        click("customColor")
                        drag("hue", 1f/3f, .5f)
                        drag("saturationBrightness", 1.1f, -.1f)
                        val result = all().firstNotNullOf { it.config.getOrNull(SemanticsProperties.EditableText) }
                        assertEquals("#00FF00",result.text)
                        enter("#ZZZ")
                        assertTrue(all().any { it.has(t("badColor")) })
                        click("applyColor")
                        assertEquals(0x5856D6,tabs.primaryRgb)
                        enter("#0a87e6")
                        assertEquals(0x5856D6,tabs.primaryRgb)
                        render(if(dark) "custom-dark" else "custom")
                        click("applyColor")
                        assertEquals(0x0A87E6,tabs.primaryRgb)
                        click("customColor")
                        click("resetColor")
                        assertEquals(defaultPrimary,tabs.primaryRgb)
                        assertNull(prefs.get("primaryRgb",null))
                        click("customColor")
                        enter("0a87e6")
                        click("applyColor")
                    } finally { scene.close() }
                }
                start().use { assertEquals(0x0A87E6,it.primaryRgb) }
            }
        } finally {
            owner.dispose()
            prefs.removeNode()
        }
    }
}
