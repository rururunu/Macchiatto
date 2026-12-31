package app.macchiatto

import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.graphics.toArgb
import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.condition.EnabledIfSystemProperty
import java.util.*
import java.util.concurrent.*
import kotlinx.coroutines.*

class ComposeTest {
    @Test fun liveUpdatesAndFrozenViewport(@org.junit.jupiter.api.io.TempDir dir: java.nio.file.Path) = runBlocking {
        val prefs=java.util.prefs.Preferences.userRoot().node("app/macchiatto/test/"+UUID.randomUUID())
        val child=CoroutineScope(coroutineContext + Job())
        val store= ConnectionTabs(child,emptyArray(),Workspace(dir),prefs).current
        fun emit(n:Int) = repeat(n) {
            store.history.add(0,"t","t",byteArrayOf(1),0,false,false,false,"Broker")
        }
        try {
            withTimeout(4000) {
                emit(1)
                while(store.lines.isEmpty()) delay(5)
                val old=store.lines.first()
                emit(10)
                while(store.lines.size<11) delay(5)
                assertSame(old,store.lines.last())
                assertTrue(store.reuseSlots)
                store.dispatch(Intent.Pause)
                emit(300)
                while(store.waiting!=300L) delay(5)
                assertEquals(10L,store.lines.first().m.id)
                store.dispatch(Intent.Latest)
                while(store.lines.first().m.id!=310L) delay(5)
                assertEquals(History.PAGE,store.lines.size)
                store.dispatch(Intent.Clear)
                emit(1)
                while(store.lines.size!=1) delay(5)
                assertEquals(311L,store.lines.first().m.id)
            }
        } finally { child.cancel();store.tabs.close();prefs.removeNode() }
        Unit
    }

    @Test fun coalescesWakeupsAndTracksRingWrap() {
        var wakes = 0
        val h = History { wakes++ }
        val body = byteArrayOf(1)
        repeat(History.CAPACITY + 37) {
            h.add(it.toLong(), "a", "a", body, 0, false, false, false, "Broker")
        }
        assertEquals(1, wakes)
        val page = h.latest(h.end())
        assertTrue(page.older)
        assertEquals(History.PAGE, page.rows.size)
        assertEquals(h.page(History.Query("", 0, ""), h.end()).rows, page.rows)
        h.arm()
        h.delivery(page.rows.last(), "You")
        assertEquals(2, wakes)
        assertEquals("You", h.latest(h.end()).rows.last().sender)
        h.arm()
        h.clear()
        assertEquals(3, wakes)
        assertTrue(h.latest(h.end()).rows.isEmpty())
    }

    @Test fun editorFollowsActualCaretInBothDirections() {
        assertEquals(175, caretScroll(0, 100, 243f, 274.5f))
        assertEquals(15, caretScroll(200, 100, 15.9f, 47.4f))
        assertEquals(7, caretScroll(7, 100, 9f, 105f))
        assertEquals(0, caretScroll(0, 0, 9f, 105f))
        assertArrayEquals(intArrayOf(0, 3, 4, 305), lineStarts("你好\n\n" + "x".repeat(300) + "\n"))
        assertEquals(5001, lineStarts("\n".repeat(5000)).size)
    }

    @Test fun typedJsonHasDistinctColorsWithoutChangingPayload() {
        val body = """  {"name": "设备", "temp": 25.7, "ready": true, "error": null}"""
        for (dark in listOf(false, true)) {
            val palette = Ink(dark)
            val styled = syntax(body, palette)
            assertEquals(body, styled.text)
            val tokens = styled.spanStyles.associate { body.substring(it.start, it.end) to it.item.color }
            assertEquals(palette.key, tokens["\"name\""])
            assertEquals(palette.string, tokens["\"设备\""])
            assertEquals(palette.number, tokens["25.7"])
            assertEquals(palette.literal, tokens["true"])
            assertEquals(palette.literal, tokens["null"])
            assertEquals(4, tokens.values.toSet().size)
        }
        assertTrue(jsonColoring("Text", body))
        assertTrue(jsonColoring("Text", "\n[1,"))
        assertFalse(jsonColoring("Text", "sensor 42"))
        assertTrue(jsonColoring("JSON", "false"))
        assertFalse(jsonColoring("Hex", body))
        assertFalse(jsonColoring("Base64", body))
        assertArrayEquals(body.toByteArray(), Payload.encode(body, "Text"))
    }

    @Test fun brandColorsAndIcons(@org.junit.jupiter.api.io.TempDir dir: java.nio.file.Path) {
        for (dark in listOf(false, true)) assertEquals(0xffdc2626.toInt(), Ink(dark).primary.toArgb())
        assertTrue(Brand.wordmark.width > Brand.wordmark.height * 2)
        val file = dir.resolve("icon.ico")
        Brand.main(arrayOf(file.toString()))
        val bytes = java.nio.file.Files.readAllBytes(file)
        val ico = java.nio.ByteBuffer.wrap(bytes).order(java.nio.ByteOrder.LITTLE_ENDIAN)
        assertEquals(1, ico.getShort(2).toInt())
        val sizes = listOf(16, 20, 24, 32, 40, 48, 64, 128, 256)
        assertEquals(sizes.size, ico.getShort(4).toInt())
        sizes.forEachIndexed { index, side ->
            val entry = 6 + index * 16
            val image = javax.imageio.ImageIO.read(java.io.ByteArrayInputStream(
                bytes, ico.getInt(entry + 12), ico.getInt(entry + 8)))
            assertEquals(side, image.width)
            assertEquals(side, image.height)
            assertEquals(0, image.getRGB(0, 0) ushr 24)
            val pixels = image.getRGB(0,0,side,side,null,0,side)
            assertTrue(pixels.count { it == Brand.red } > side*side/3)
            assertTrue(pixels.any { (it ushr 24) == 255 && (it and 255) > 160 })
        }
    }

    @Test fun rgbValidation() {
        assertEquals(0x00aa11,parseRGB(" #00Aa11 "))
        assertEquals("#00AA11",hexRGB(0x00aa11))
        assertEquals(0xffffff,parseRGB("ffffff"))
        listOf("#123","##001122","-12345","xy0000","00112233").forEach { assertNull(parseRGB(it)) }
    }

    @Test fun topicColorMatchesSourceAndPublishFilter() {
        val colors=linkedMapOf("device/#" to 10,"device/1" to 20,"+/temp" to 30)
        fun message(topic:String,source:String,sent:Boolean)=History.Message(
            0,0,topic,source,byteArrayOf(),1,sent,false,false,"Broker")
        assertEquals(10,colors.messageRGB(message("device/1","device/#",false)))
        assertEquals(20,colors.messageRGB(message("device/1","device/1",true)))
        assertEquals(30,colors.messageRGB(message("east/temp","east/temp",true)))
        assertNull(colors.messageRGB(message("west/data","west/data",true)))
    }

    @Test fun topicColorOverridesPersistAndResetPerBroker() {
        val prefs=java.util.prefs.Preferences.userRoot().node("app/macchiatto/test/"+UUID.randomUUID())
        try {
            val filter="传感器/".repeat(45)+"+"
            val topics=listOf("alpha",filter)
            fun load(host:String)=TopicColors(prefs,host)
            val palette=load("a")
            val before=palette.resolve(topics)
            palette.set(filter,0x214365)
            prefs.flush()
            val reopened=load("a")
            assertEquals(0x214365,reopened.resolve(topics)[filter])
            assertEquals(before,load("b").resolve(topics))
            reopened.set(filter,null)
            assertEquals(before,load("a").resolve(topics))
        } finally { prefs.removeNode() }
    }

    @Test fun translationsAndFallback() {
        fun keys(name:String)=javaClass.getResourceAsStream("/i18n/Messages$name.properties")!!.bufferedReader().use {
            Properties().apply { load(it) }.stringPropertyNames()
        }
        for (locale in listOf("zh","de","ru","fr","es","ja")) {
            assertEquals(keys(""),keys("_$locale"))
            val strings=Strings(locale)
            for (key in keys("")) assertTrue(strings(key,3).isNotBlank(), "$locale $key")
        }
        val en=Strings("en")
        assertTrue(en("pending",1).endsWith("1 message"))
        assertTrue(en("pending",3000).contains("3,000 messages"))
        assertEquals("发送",Strings("zh-CN")("send"))
        assertEquals("Envoyer",Strings("fr")("send"))
        assertEquals("Send",Strings("it")("send"))
    }
    @Test fun autoIndentAndHighlights() {
        val result=indent(TextFieldValue("{}",TextRange(1)))
        assertEquals("{\n  \n}",result.text)
        assertEquals(4,result.selection.start)
        assertEquals(2,syntax("{}",Ink(false),1).spanStyles.size)
    }
    @Test fun scopesAndEviction() {
        val h=History()
        repeat(1500){h.add(it.toLong(),"line","line","pressure".toByteArray(),0,false,false,false,"Broker")}
        assertEquals(0,h.page(History.Query("",0,"line",2),h.end()).rows.size)
        assertEquals(200,h.page(History.Query("",0,"line",1),h.end()).rows.size)
        assertEquals(200,h.page(History.Query("",0,"pressure",2),h.end()).rows.size)
        assertTrue(h.bytesUsed()>0)
        h.clear()
        assertEquals(0L,h.bytesUsed())
    }
    @Test fun emptyWorkspaceAndLastDeletion(@org.junit.jupiter.api.io.TempDir dir:java.nio.file.Path) = runBlocking {
        val prefs=java.util.prefs.Preferences.userRoot().node("app/macchiatto/test/"+UUID.randomUUID())
        val child=CoroutineScope(coroutineContext + Job())
        val store= ConnectionTabs(child,emptyArray(),Workspace(dir),prefs).current
        try {
            assertNull(store.profile)
            assertFalse(store.workspaceOpen)
            store.dispatch(Intent.Send)
            assertEquals("create",store.dialog)
            assertEquals(0L,store.history.end())
            val p=Broker.Profile.local()
            store.saveConnection(p,"",false,false)
            assertFalse(store.workspaceOpen)
            assertEquals("offline",store.link)
            store.dispatch(Intent.Subscribe("local/one",1))
            yield()
            assertEquals(1,store.filters["local/one"])
            store.forget()
            assertNull(store.profile)
            assertFalse(store.workspaceOpen)
            assertTrue(store.profiles.isEmpty() && store.filters.isEmpty())
            assertEquals("offline",store.link)
            assertEquals(0L,store.history.end())
        } finally { child.cancel();store.tabs.close();prefs.removeNode() }
    }
    @Test @EnabledIfSystemProperty(named="mqtt.port", matches="[0-9]+")
    fun mqtt5StoreLoopback(@org.junit.jupiter.api.io.TempDir dir:java.nio.file.Path) = runBlocking {
        val prefs=java.util.prefs.Preferences.userRoot().node("app/macchiatto/test/"+UUID.randomUUID())
        val child=CoroutineScope(coroutineContext + Job())
        val store= ConnectionTabs(child,emptyArray(),Workspace(dir),prefs).current
        try {
            val key="macchiatto/store/"+UUID.randomUUID()
            val p=Broker.Profile("EMQX","tcp://127.0.0.1:"+System.getProperty("mqtt.port"),"","","5.0",true,linkedMapOf())
            store.saveConnection(p,"",false,true)
            withTimeout(8000) {
                while(store.link!="online") delay(25)
                store.dispatch(Intent.Subscribe(key,2))
                while(store.filters[key]!=2) delay(25)
                store.draft.qos=2
                store.draft.value=TextFieldValue("{\"check\":true}")
                store.dispatch(Intent.Send)
                while(store.lines.size<2 || store.stats.latency<0) delay(25)
            }
            assertTrue(store.workspaceOpen)
            val received=store.lines.single { !it.m.sent }.m
            assertEquals(key,received.topic)
            assertEquals(2,received.qos)
            assertEquals(store.draft.value.text,received.body.decodeToString())
            store.toggle()
            assertEquals("offline",store.link)
        } finally { child.cancel();store.tabs.close();prefs.removeNode() }
    }
    @Test @EnabledIfSystemProperty(named="mqtt.port", matches="[0-9]+")
    fun adapterLoopback() {
        val h=History()
        MacchiattoAdapter(h).use { a ->
            val route="macchiatto/"+UUID.randomUUID()
            a.connect(Broker.Profile("test","tcp://127.0.0.1:"+System.getProperty("mqtt.port"),"","","3.1.1",true,linkedMapOf()),"")
            val added=CompletableFuture<String?>()
            a.change(route,1){added.complete(it)}
            assertNull(added.get(5,TimeUnit.SECONDS))
            a.send(route,"echo".toByteArray(),1,false).get(4,TimeUnit.SECONDS)
            for(i in 0..100){if(h.end()>0)break; Thread.sleep(10)}
            assertEquals("echo",h.snapshot().first().body.decodeToString())
            assertTrue(a.meanAck>=0.0)
        }
    }
}
