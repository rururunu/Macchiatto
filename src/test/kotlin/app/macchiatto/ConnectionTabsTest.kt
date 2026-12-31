@file:OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)
@file:Suppress("DEPRECATION_ERROR","DEPRECATION")
package app.macchiatto

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.Density
import kotlinx.coroutines.*
import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.condition.EnabledIfSystemProperty
import org.junit.jupiter.api.io.TempDir
import java.nio.file.Path
import java.util.UUID
import java.util.prefs.Preferences

class ConnectionTabsTest {
    private fun profile(name:String) = Broker.Profile(name,"tcp://127.0.0.1:"+System.getProperty("mqtt.port","1883"),
        "","","5.0",true,linkedMapOf())

    @Test fun pickerAndTabLifecycle(@TempDir dir:Path) {
        val prefs=Preferences.userRoot().node("app/macchiatto/test/"+UUID.randomUUID())
        val parent=CoroutineScope(SupervisorJob().apply { cancel() })
        val saved=Workspace(dir)
        val profiles=(1..9).map { profile("Broker "+it) }
        saved.profiles.addAll(profiles)
        val tabs=ConnectionTabs(parent,emptyArray(),saved,prefs)
        val scene=ImageComposeScene(1040,640,Density(1f)) {
            CompositionLocalProvider(LocalInspectionMode provides true,LocalStrings provides Strings("zh-CN"),
                LocalInk provides Ink(false)) { DesktopContent(tabs) }
        }
        var time=System.nanoTime()
        fun settle() { repeat(8) { time+=75_000_000L; scene.render(time).close() } }
        fun nodes(n:SemanticsNode):List<SemanticsNode> = listOf(n)+n.children.flatMap(::nodes)
        fun click(label:String) {
            val root=scene.semanticsOwners.flatMap { nodes(it.unmergedRootSemanticsNode) }
            val button=root.first { n -> n.config.getOrNull(SemanticsActions.OnClick)!=null && nodes(n).any {
                it.config.getOrNull(SemanticsProperties.ContentDescription)?.contains(label)==true ||
                    it.config.getOrNull(SemanticsProperties.Text)?.any { text -> text.text==label }==true
            }}
            assertTrue(button.config[SemanticsActions.OnClick].action!!.invoke())
            settle()
        }
        try {
            settle()
            val first=tabs.current
            assertEquals(1,tabs.open.size)
            click("新建或打开连接")
            assertTrue(tabs.showPicker)
            click("Broker 2")
            assertSame(profiles[1],tabs.current.profile)
            assertEquals(2,tabs.open.size)
            click("Broker 1")
            assertSame(first,tabs.current)
            tabs.closeTab(first)
            settle()
            click("新建或打开连接")
            click("Broker 1")
            assertSame(profiles[0],tabs.current.profile)
            assertEquals(2,tabs.open.size)
            tabs.openProfile(profiles[1])
            assertEquals(2,tabs.open.size)
            profiles.forEach(tabs::openProfile)
            settle()
            click("新建或打开连接")
            click("新建连接")
            assertEquals("create",tabs.current.dialog)
            val previousId = tabs.current.profile!!.historyId
            val p=profile("Renamed")
            tabs.saveConnection(p,"",true,false)
            assertEquals(9,tabs.open.size)
            assertEquals(p.withHistoryId(previousId),tabs.current.profile)
            tabs.forget()
            assertEquals(8,tabs.profiles.size)
            tabs.open.toList().forEach(tabs::closeTab)
            settle()
            assertNull(tabs.current.profile)
            click("新建或打开连接")
            click("Broker 1")
            assertEquals(1,tabs.open.size)
            assertSame(profiles.first(),tabs.current.profile)
        } finally { scene.close();tabs.close();prefs.removeNode() }
    }

    @Test @EnabledIfSystemProperty(named="mqtt.port",matches="[0-9]+")
    fun backgroundReceiveAndIndependentDrafts(@TempDir dir: Path) = runBlocking {
        val prefs=Preferences.userRoot().node("app/macchiatto/test/"+UUID.randomUUID())
        val tabs=ConnectionTabs(this,emptyArray(),Workspace(dir),prefs)
        val a=profile("Receiver")
        val b=profile("Publisher")
        val route="macchiatto/tabs/"+UUID.randomUUID()
        try {
            withTimeout(12000) {
                tabs.saveConnection(a,"",false,true)
                val receiver=tabs.current
                while(receiver.link!="online") delay(20)
                receiver.dispatch(Intent.Subscribe(route,1))
                while(route !in receiver.filters) delay(20)
                receiver.draft.value=TextFieldValue("first draft")
                receiver.dispatch(Intent.Pause)
                tabs.saveConnection(b,"",false,true)
                val sender=tabs.current
                while(sender.link!="online") delay(20)
                assertFalse(receiver.active)
                sender.draft.topic=route
                sender.draft.value=TextFieldValue("""{"n":12}""")
                sender.publish()
                while(receiver.history.end()==receiver.history.start() || sender.stats.latency<0) delay(20)
                tabs.openProfile(a)
                while(receiver.waiting==0L) delay(20)
                assertEquals("online",receiver.link)
                assertEquals(route,receiver.query.topic)
                assertEquals("first draft",tabs.current.draft.value.text)
                assertTrue(receiver.paused)
                receiver.dispatch(Intent.Latest)
                while(receiver.lines.isEmpty()) delay(20)
                assertFalse(receiver.lines.first().m.sent)
                assertEquals(sender.draft.value.text,receiver.lines.first().m.body.decodeToString())
                assertTrue(sender.lines.all { it.m.sent })
                receiver.requestClose()
                assertEquals("closeTab",receiver.dialog)
                tabs.closeTab(receiver)
                assertSame(sender,tabs.current)
                assertEquals("online",sender.link)
                assertEquals(2,tabs.profiles.size)
            }
        } finally { tabs.close();prefs.removeNode() }
        Unit
    }
}
