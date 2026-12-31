package app.macchiatto;

import org.junit.jupiter.api.*;
import org.junit.jupiter.api.io.TempDir;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.*;
import static org.junit.jupiter.api.Assertions.*;

class DesktopTest {
    @Test void filters() {
        assertTrue(Payload.matches("a/#","a"));
        assertTrue(Payload.matches("+/b","/b"));
        assertFalse(Payload.matches("a/+","a"));
        assertFalse(Payload.matches("#","$SYS/status"));
        assertFalse(Payload.matches("a/+","a/b/c"));
        assertThrows(IllegalArgumentException.class, () -> Payload.validateTopic("a/#/b",true));
        assertThrows(IllegalArgumentException.class, () -> Payload.validateTopic("a/+",false));
    }

    @Test void codecs() {
        byte[] binary={0,42,-1};
        for (String type:List.of("Base64","Hex")) assertArrayEquals(binary,Payload.encode(Payload.decode(binary,type),type));
        assertTrue(Payload.pretty("{\"a\":null}").contains("\"a\": null"));
        assertThrows(IllegalArgumentException.class, () -> Payload.encode("{bad}", "JSON"));
        assertThrows(IllegalArgumentException.class, () -> Payload.encode("01f","Hex"));
    }

    @Test void windowAndPaging(@TempDir Path temp) throws Exception {
        History h = new History();
        for (int i=0;i<History.CAPACITY+7;i++)
            h.add(1,"a/b","a/#",new byte[]{65},1,i%2==0,false,false,"Test");
        var query = new History.Query("a/#",1,"a");
        var page = h.page(query,h.end());
        assertEquals(7,h.start());
        assertEquals(History.PAGE,page.rows().size());
        assertTrue(page.older());
        assertTrue(page.rows().stream().noneMatch(History.Message::sent));
        var prev = h.page(query,page.first());
        assertTrue(prev.rows().getLast().id()<page.first());
        Path file = temp.resolve("messages.jsonl");
        Workspace.export(file,page.rows());
        assertEquals(History.PAGE,Files.readAllLines(file).size());
        h.clear();
        assertTrue(h.snapshot().isEmpty());
        byte[] block = new byte[1<<20];
        for (int i=0;i<70;i++) h.add(1,"t","t",block,0,false,false,false,"Test");
        assertTrue(h.snapshot().size()<64);
    }

    @Test void liveSearchAndRevisions() {
        var h = new History();
        var q = new History.Query("",0,"payload");
        var m = h.add(1,"a","a","payload".getBytes(),1,true,false,false,"Sending");
        assertEquals(1,h.page(q,h.end()).rows().size());
        h.delivery(m,"PUBACK");
        assertEquals("PUBACK",h.page(q,h.end()).rows().getFirst().sender());
        h.add(2,"a","a","unrelated".getBytes(),1,false,false,false,"Broker");
        assertEquals(1,h.page(q,h.end()).rows().size());
        var last=h.add(3,"a","a","PAYLOAD".getBytes(),1,true,false,false,"You");
        assertEquals(m.id(),h.previous(last).id());
        assertEquals(2,h.page(q,h.end()).rows().size());
        h.clear();
        assertTrue(h.page(q,h.end()).rows().isEmpty());
    }

    @Test void jsonDiff() {
        String s=Payload.diff("{\"a\":[1,2],\"b\":null}".getBytes(),"{\"a\":[1,3],\"c\":0}".getBytes());
        assertTrue(s.contains("$.a[1]"));
        assertTrue(s.contains("$.b"));
        assertTrue(s.contains("$.c"));
        assertFalse(s.contains("$.a[0]"));
    }

    @Test void profilesRoundTrip() {
        var p = Broker.Profile.local();
        p.filters().put("a/+",2);
        assertEquals(p,Payload.JSON.fromJson(Payload.JSON.toJson(p),Broker.Profile.class));
    }

    @Test @org.junit.jupiter.api.condition.EnabledIfSystemProperty(named="mqtt.port",matches="[0-9]+")
    @Timeout(25)
    void realBroker() throws Exception {
        var h = new History();
        var p = new Broker.Profile("Integration","tcp://127.0.0.1:"+System.getProperty("mqtt.port"),
                "macchiatto-"+UUID.randomUUID().toString().substring(0,8),"","3.1.1",true,new LinkedHashMap<>());
        try (Broker b = new Broker(h)) {
            b.open(p,"");
            for (int i=0;!b.online()&&i<200;i++) Thread.sleep(25);
            assertTrue(b.online(),b.problem);
            var add = new CompletableFuture<String>();
            b.change("macchiatto/+",2,add::complete);
            assertNull(add.get(3,TimeUnit.SECONDS));
            for (int level = 0;level<=2;level++) {
                byte[] data = {0,127,-1,(byte)level};
                b.publish("macchiatto/test", data,level,false).get(3,TimeUnit.SECONDS);
                for (int i=0;h.end()<=level && i<100;i++) Thread.sleep(20);
                assertEquals(level+1,h.end());
                assertArrayEquals(data,h.snapshot().getLast().body());
                assertEquals(level,h.snapshot().getLast().qos());
            }
            var drop = new CompletableFuture<String>();
            b.change("macchiatto/+",null,drop::complete);
            assertNull(drop.get(3,TimeUnit.SECONDS));
            b.publish("macchiatto/test",new byte[0],1,false).get(3,TimeUnit.SECONDS);
            Thread.sleep(200);
            assertEquals(3,h.end());
        }
    }
}
