package app.macchiatto

import java.nio.file.Files
import java.nio.file.Path
import java.sql.DriverManager
import java.util.UUID
import java.util.prefs.Preferences
import kotlinx.coroutines.*
import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.condition.EnabledIfSystemProperty
import org.junit.jupiter.api.io.TempDir

class MessageLogTest {
    private fun db(dir:Path, sql:String):String =
        DriverManager.getConnection("jdbc:sqlite:"+dir.resolve("messages.sqlite")).use { connection ->
            connection.createStatement().use { it.executeQuery(sql).use { r -> check(r.next()); r.getString(1) } }
        }

    private fun History.receive(n:Int) =
        add(n.toLong(),"a/$n","a/+",byteArrayOf(0,-1,42),2,false,true,true,"Broker")

    @Test fun legacyProfilesAndOfflineRestart(@TempDir dir:Path) = runBlocking {
        val prefs=Preferences.userRoot().node("app/macchiatto/test/"+UUID.randomUUID())
        Files.writeString(dir.resolve("brokers.json"),"""[
            {"name":"lab","endpoint":"tcp://localhost:1883","clientId":"","username":"","protocol":"5.0","clean":true,"filters":{"a/+":2}},
            {"name":"lab","endpoint":"tcp://localhost:1883","clientId":"","username":"","protocol":"5.0","clean":true,"filters":{}}
        ]""")
        try {
            val first=ConnectionTabs(this, emptyArray(),Workspace(dir),prefs)
            val a=first.profiles.first()
            val b=first.profiles.last()
            assertNotEquals(a.historyId,b.historyId)
            first.use { tabs ->
                tabs.current.history.receive(1)
                tabs.openProfile(b)
                tabs.current.history.receive(2)
                val sent=tabs.current.history.add(3,"light","light",byteArrayOf(),1,true,false,false,"sending")
                withTimeout(5000) {
                    while(!Files.exists(dir.resolve("messages.sqlite")) ||
                        runCatching { db(dir,"SELECT count(*) FROM messages") }.getOrNull()!="3") delay(30)
                }
                tabs.current.history.delivery(sent,"You")
            }
            assertEquals("ok",db(dir,"PRAGMA integrity_check"))
            assertEquals("You",db(dir,"SELECT sender FROM messages WHERE sent=1"))
            ConnectionTabs(this,emptyArray(),Workspace(dir),prefs).use { tabs ->
                val s=tabs.current
                withTimeout(5000) { while(s.lines.size!=2) delay(10) }
                assertEquals(b.historyId,s.profile!!.historyId)
                assertTrue(s.workspaceOpen)
                assertEquals("offline",s.link)
                assertEquals(0,s.history.count.sum())
                assertEquals(0,s.history.traffic.sum())
                val message=s.lines.last().m
                assertEquals(2L,message.time)
                assertEquals("a/2",message.topic)
                assertEquals("a/+",message.source)
                assertArrayEquals(byteArrayOf(0,-1,42),message.body)
                assertEquals(2,message.qos)
                assertTrue(message.duplicate && message.retain && !message.sent)
                assertEquals("You",s.lines.first().m.sender)
                assertEquals(0,s.lines.first().m.body.size)
                s.dispatch(Intent.Clear)
                tabs.openProfile(tabs.profiles.first())
                withTimeout(5000) { while(tabs.current.lines.isEmpty()) delay(10) }
                assertEquals(listOf(1L),tabs.current.lines.map { it.m.time })
            }
            assertEquals("1",db(dir,"SELECT count(*) FROM messages"))
            ConnectionTabs(this,emptyArray(),Workspace(dir),prefs).use { tabs ->
                tabs.forget()
                tabs.openProfile(tabs.profiles.single())
                assertEquals(b.historyId,tabs.current.profile!!.historyId)
            }
            assertEquals("0",db(dir,"SELECT count(*) FROM messages"))
        } finally { prefs.removeNode() }
        Unit
    }

    @Test fun ringWrapMergeAndClearDuringRestore(@TempDir dir:Path) {
        val profile=Broker.Profile.local()
        val errors=java.util.concurrent.ConcurrentLinkedQueue<String>()
        fun log()=MessageLog(dir.resolve("messages.sqlite")) { errors.add(it) }
        log().use { log ->
            val h=log.open(profile,null)
            repeat(History.CAPACITY+20) { h.receive(it) }
        }
        assertTrue(errors.isEmpty(),errors.toString())
        assertEquals(History.CAPACITY.toString(),db(dir,"SELECT count(*) FROM messages"))
        assertEquals("20",db(dir,"SELECT min(time) FROM messages"))
        val h=log().use { log ->
            val h=log.open(profile,null)
            h.receive(200000)
            h
        }
        val saved=h.snapshot()
        assertEquals(History.CAPACITY,saved.size)
        assertEquals(21L,saved.first().time)
        assertEquals(200000L,saved.last().time)
        assertEquals(1L,h.count.sum())
        assertEquals(History.PAGE,h.latest(h.end()).rows.size)
        assertEquals(History.PAGE,h.page(History.Query("a/+",1,""),h.end()).rows.size)
        assertEquals("21",db(dir,"SELECT min(time) FROM messages"))
        log().use { log ->
            val next=log.open(profile,null)
            next.clear()
            next.receive(123456)
        }
        assertEquals("1",db(dir,"SELECT count(*) FROM messages"))
        assertEquals("123456",db(dir,"SELECT time FROM messages"))
        assertTrue(errors.isEmpty(),errors.toString())
    }

    @Test fun failedStorageStillAllowsLiveView(@TempDir dir:Path) {
        val path=dir.resolve("invalid.sqlite")
        Files.writeString(path,"invalid SQLite database")
        val errors=java.util.concurrent.ConcurrentLinkedQueue<String>()
        val h=MessageLog(path) { errors.add(it) }.use { log ->
            val h=log.open(Broker.Profile.local(),null)
            h.receive(1)
            h
        }
        assertEquals(1,h.snapshot().size)
        assertTrue(errors.any { it.contains("SQLite") })
        assertEquals("invalid SQLite database",Files.readString(path))
    }

    @Test @EnabledIfSystemProperty(named="mqtt.port", matches="[0-9]+")
    fun emqxRestart(@TempDir dir:Path) = runBlocking {
        val prefs=Preferences.userRoot().node("app/macchiatto/test/"+UUID.randomUUID())
        val topic="macchiatto/history/"+UUID.randomUUID()
        val p=Broker.Profile("Save","tcp://127.0.0.1:"+System.getProperty("mqtt.port"),"","","5.0",true,linkedMapOf())
        try {
            withTimeout(10000) {
                ConnectionTabs(this,emptyArray(),Workspace(dir),prefs).use { tabs ->
                    tabs.saveConnection(p,"",false,true)
                    val s=tabs.current
                    while(s.link!="online") delay(20)
                    s.dispatch(Intent.Subscribe(topic,1))
                    while(topic !in s.filters) delay(20)
                    s.publish()
                    while(s.lines.size!=2 || s.lines.none { it.m.sender=="You" }) delay(20)
                }
                ConnectionTabs(this,emptyArray(),Workspace(dir),prefs).use { tabs ->
                    val s=tabs.current
                    while(s.lines.size!=2) delay(20)
                    assertTrue(s.workspaceOpen)
                    assertEquals("offline",s.link)
                    assertEquals(setOf(false,true),s.lines.map { it.m.sent }.toSet())
                    assertTrue(s.lines.all { it.m.topic==topic && it.m.body.decodeToString()=="{}" })
                }
            }
        } finally { prefs.removeNode() }
        Unit
    }
}
