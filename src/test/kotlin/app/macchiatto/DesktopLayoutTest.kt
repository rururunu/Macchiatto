@file:OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)
@file:Suppress("DEPRECATION_ERROR", "DEPRECATION")
package app.macchiatto

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.toComposeImageBitmap
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.Density
import kotlinx.coroutines.*
import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.nio.file.Path
import java.io.File
import kotlin.math.roundToInt
import java.util.UUID
import java.util.prefs.Preferences

class DesktopLayoutTest {
    @Test fun workspaceStates(@TempDir home: Path) {
        val prefs = Preferences.userRoot().node("app/macchiatto/test/" + UUID.randomUUID())
        val scope = CoroutineScope(SupervisorJob().apply { cancel() })
        val data = Workspace(home)
        val s = ConnectionTabs(scope,emptyArray(),data,prefs).current
        try {
            fun render(name: String, dark: Boolean = false, width: Int = 1220, lang:String = "zh-CN",
                       scale: Float = 1f, dialogOwner: java.awt.Frame? = null): List<String> {
                val colors=Ink(dark,s.tabs.primaryRgb)
                val strings=Strings(lang)
                val height = if(width==1220) 780 else 640
                val scene = ImageComposeScene((width*scale).toInt(), (height*scale).toInt(), Density(scale)) {
                    CompositionLocalProvider(LocalInspectionMode provides true, LocalInk provides colors, LocalStrings provides strings) {
                        Box(Modifier.fillMaxSize().background(colors.canvas)) {
                            DesktopContent(s.tabs)
                            if (dialogOwner != null) Dialogs(s,dialogOwner)
                        }
                    }
                }
                val labels=mutableListOf<String>()
                fun collect(node: SemanticsNode) {
                    node.config.getOrNull(SemanticsProperties.Text)?.forEach { labels.add(it.text) }
                    node.config.getOrNull(SemanticsProperties.ContentDescription)?.let { labels.addAll(it) }
                    node.children.forEach(::collect)
                }
                try {
                    val start=System.nanoTime()
                    repeat(9) { frame ->
                        scene.render(start+frame*125_000_000L).use { image ->
                            if (frame == 8 && dialogOwner == null && name != "picker" && s.tabs.open.isNotEmpty()) {
                                val pixels=image.toComposeImageBitmap().toPixelMap()
                                // Sample empty space inside each panel, away from messages and controls.
                                val mid = pixels.height / 2
                                val sidebar = pixels[(120 * scale).toInt(), mid]
                                val workspace = pixels[(276 * scale).toInt(), mid]
                                assertEquals(colors.canvas.toArgb(), workspace.toArgb(), "Workspace background in $name")
                                assertEquals(workspace.toArgb(), sidebar.toArgb(), "Sidebar background in $name")
                                // Check the selected tab at its actual position, including after scrolling.
                                fun findTab(node: SemanticsNode): SemanticsNode? {
                                    if(node.config.getOrNull(SemanticsProperties.Role)==Role.Tab &&
                                        node.config.getOrNull(SemanticsProperties.Selected)==true) return node
                                    return node.children.firstNotNullOfOrNull(::findTab)
                                }
                                val tab=scene.semanticsOwners.firstNotNullOf { findTab(it.unmergedRootSemanticsNode) }
                                val x=tab.boundsInRoot.center.x.toInt()
                                assertTrue(x in 1 until pixels.width, "Active tab scrolled out of view")
                                val boundary = (captionHeight.value * scale).roundToInt()
                                for (y in (40*scale).toInt()..boundary+2)
                                    assertEquals(colors.canvas.toArgb(),pixels[x,y].toArgb(), "Visible seam in $name at $y")
                                // No workspace pixels underneath the native minimize, maximize or close hover regions.
                                for (offset in listOf(24,70,116)) {
                                    val center = pixels.width - (offset*scale).roundToInt()
                                    for (y in 0 until boundary)
                                        assertEquals(colors.shell.toArgb(),pixels[center,y].toArgb(), "Caption overlap in $name at $center,$y")
                                    assertEquals(colors.canvas.toArgb(),pixels[center,boundary+2].toArgb())
                                }
                            }
                            if(frame==8 && name.startsWith("screenshots/")) {
                                val file = File("build/$name.png")
                                file.parentFile.mkdirs()
                                file.writeBytes(image.encodeToData()!!.bytes)
                            } else if(frame==8 && System.getenv("MACCHIATTO_UI_PREVIEW")=="1")
                                File("build/ui-$name.png").writeBytes(image.encodeToData()!!.bytes)
                        }
                    }
                    scene.semanticsOwners.forEach { collect(it.unmergedRootSemanticsNode) }
                    return labels
                } finally { scene.close() }
            }
            assertTrue("新建连接" in render("start"))
            val room="studio/room/climate"
            val lamp="studio/lamp/set"
            val state="studio/lamp/state"
            val p=Broker.Profile("Studio", "tcp://127.0.0.1:1883","","","5.0",true,
                linkedMapOf(room to 1,lamp to 1,state to 0))
            s.profiles.add(p)
            s.dispatch(Intent.Switch(p))
            assertTrue("连接" in render("offline"))
            s.link="online"
            s.query=Filter(room)
            s.draft.topic=room
            render("single")
            s.query=Filter()
            val lab=Broker.Profile("Lab", "tcp://lab.local:1883","","","5.0",true,linkedMapOf())
            s.tabs.saveConnection(lab,"",false,false)
            render("second")
            render("scaled",scale=1.5f)
            s.tabs.openProfile(p)
            s.link="online"
            s.draft.topic=lamp
            s.draft.value=TextFieldValue("{\n  \"power\": true,\n  \"brightness\": 80\n}")
            s.stats=Stats(12.0, 1.2, 16800, 128, perTopic=mapOf(room to 10L,state to 2L))
            fun event(id:Long, topic:String, payload:String, sent:Boolean=false) =
                Line(History.Message(id, 1782612300040L + id*1531, topic,topic,payload.toByteArray(),
                    if (topic==state) 0 else 1,sent,false,false,"You"))
            s.lines=listOf(
                event(3,state,"""{"power":true,"brightness":80}"""),
                event(2,lamp,"""{"power":true,"brightness":80}""",true),
                event(1,room,"{\n  \"temperature\": 23.6,\n  \"humidity\": 48.2\n}"))
            // Opt-in documentation renders use only this test's temporary profiles and messages.
            if (System.getenv("MACCHIATTO_DOCS") == "1") {
                val owner = java.awt.Frame()
                val originalLanguage = s.language
                try {
                    for (id in languages.keys.filterNot { it == "system" }) {
                        s.tabs.language = id
                        val dir = "screenshots/$id"
                        render("$dir/workspace", lang=id, scale=1.5f)
                        s.tabs.choosePrimary(0x5856D6)
                        s.tabs.dark = true
                        s.paused = true
                        s.waiting = 12
                        render("$dir/history", dark=true, lang=id)
                        s.paused = false
                        s.waiting = 0
                        s.tabs.dark = false
                        s.dialog = "settings"
                        render("$dir/settings", lang=id, dialogOwner=owner)
                        s.dialog = ""
                        s.tabs.choosePrimary(defaultPrimary)
                    }
                } finally {
                    s.tabs.language = originalLanguage
                    owner.dispose()
                }
            }
            val topics=s.topicColors.toMap()
            s.tabs.choosePrimary(0x5856D6)
            assertEquals(topics, s.topicColors)
            for (dark in listOf(false,true)) {
                val labels=render(if(dark)"dark" else "light",dark)
                assertFalse("MQTT Macchiatto" in labels)
                assertTrue("模板" in labels)
                assertTrue("发送" in labels)
                assertTrue("可以发送" !in labels)
                assertEquals(1,labels.count { it=="Studio" })
                assertTrue("新建或打开连接" in labels)
            }
            render("fractional",scale=1.25f)
            render("windows",scale=1.5f)
            render("hidpi",dark=true,scale=2f)
            s.tabs.showPicker=true
            val picker=render("picker")
            assertTrue("打开已有连接" in picker)
            assertTrue("新建连接" in picker)
            assertTrue("127.0.0.1:1883" in picker)
            s.tabs.showPicker=false
            s.searchFocus++
            s.query=Filter(room,1,"temperature")
            s.lines = s.lines.takeLast(1)
            s.tabs.compact=true
            val narrow=render("narrow",width=1040,lang="en")
            assertFalse("Expand" in narrow)
            assertTrue("Send" in narrow)
            repeat(7) { index ->
                val extra=Broker.Profile("Broker $index","tcp://localhost:1883","","","5.0",true,linkedMapOf())
                s.tabs.saveConnection(extra,"",false,false)
            }
            render("overflow",dark=true,width=1040,scale=1.5f)
        } finally { s.tabs.close(); prefs.removeNode() }
    }
}
