@file:OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)
@file:Suppress("DEPRECATION_ERROR", "DEPRECATION")
package app.macchiatto

import androidx.compose.runtime.*
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.semantics.*
import androidx.compose.ui.unit.Density
import kotlinx.coroutines.*
import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.awt.Frame
import java.io.File
import java.nio.file.Path
import java.util.UUID
import java.util.prefs.Preferences

class WelcomeTest {
    @Test fun introductionAndRelease(@TempDir dir: Path) = runBlocking {
        val prefs = Preferences.userRoot().node("app/macchiatto/test/" + UUID.randomUUID())
        val scope = CoroutineScope(SupervisorJob().apply { cancel() })
        val owner = Frame()
        try {
            val updates = Updates(this,dir.resolve("Macchiatto.exe"),{
                Release("v1.0.1","更新消息编辑器，优化了高频消息渲染。","Macchiatto-1.0.1.msi",156300000,"")
            })
            ConnectionTabs(scope,emptyArray(),Workspace(dir),prefs,updates).use { tabs ->
                tabs.language = "zh-CN"
                tabs.beginOnboarding()
                val scene = ImageComposeScene(1040,640,Density(1f)) {
                    val colors = remember { Ink(false) }
                    val t = remember(tabs.language) { Strings(tabs.language) }
                    CompositionLocalProvider(LocalInspectionMode provides true, LocalInk provides colors, LocalStrings provides t) {
                        DesktopContent(tabs)
                        Dialogs(tabs.current,owner)
                    }
                }
                var time = System.nanoTime()
                fun render(name:String="") {
                    repeat(10) {
                        time+=80_000_000L
                        scene.render(time).use { image ->
                            if (it==9 && name.isNotEmpty() && System.getenv("MACCHIATTO_UI_PREVIEW")=="1")
                                File("build/ui-$name.png").writeBytes(image.encodeToData()!!.bytes)
                        }
                    }
                }
                fun nodes(n: SemanticsNode):List<SemanticsNode> = listOf(n)+n.children.flatMap(::nodes)
                fun click(label:String) {
                    val button=scene.semanticsOwners.flatMap { nodes(it.unmergedRootSemanticsNode) }.first { n ->
                        n.config.getOrNull(SemanticsActions.OnClick)!=null && nodes(n).any {
                            it.config.getOrNull(SemanticsProperties.Text)?.any { text -> text.text==label }==true
                        }
                    }
                    assertTrue(button.config[SemanticsActions.OnClick].action!!.invoke())
                    render()
                }
                try {
                    render("language")
                    assertEquals("chooseLanguage",tabs.current.dialog)
                    click("Deutsch")
                    click("Weiter")
                    assertEquals("de",tabs.language)
                    assertEquals("firstConnection",tabs.current.dialog)
                    render("first-de")
                    click("Überspringen")
                    assertTrue(tabs.profiles.isEmpty())
                    assertEquals("",tabs.current.dialog)
                    tabs.beginOnboarding()
                    assertEquals("",tabs.current.dialog)
                    prefs.remove("onboarded")
                    tabs.language="zh-CN"
                    tabs.beginOnboarding()
                    render()
                    click("跳过")
                    render("first")
                    val name = scene.semanticsOwners.flatMap { nodes(it.unmergedRootSemanticsNode) }
                        .firstNotNullOf { it.config.getOrNull(SemanticsActions.SetText) }
                    assertTrue(name.action!!.invoke(androidx.compose.ui.text.AnnotatedString("Studio")))
                    render()
                    click("保存")
                    assertEquals(1,tabs.profiles.size)
                    assertEquals("",tabs.current.dialog)
                    tabs.current.link="online"
                    updates.check()
                    withTimeout(3000) { while(updates.release==null) delay(10) }
                    render("available")
                    click("更新")
                    assertEquals("update",tabs.current.dialog)
                    render("update")
                    click("稍后")
                    assertEquals("",tabs.current.dialog)
                    for (id in languages.keys) {
                        tabs.language=id
                        render("available-$id")
                    }
                } finally { scene.close() }
            }
            prefs.remove("onboarded")
            ConnectionTabs(scope,emptyArray(),Workspace(dir),prefs).use {
                it.beginOnboarding()
                assertEquals("de",it.language)
                assertEquals("",it.current.dialog)
            }
        } finally {
            owner.dispose()
            prefs.removeNode()
        }
    }
}
