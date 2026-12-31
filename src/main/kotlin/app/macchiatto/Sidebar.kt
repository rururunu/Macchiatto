package app.macchiatto

import androidx.compose.foundation.*
import androidx.compose.foundation.interaction.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.*
import androidx.compose.material.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.*
import androidx.compose.ui.focus.*
import androidx.compose.ui.graphics.*
import androidx.compose.ui.input.key.*
import androidx.compose.ui.input.pointer.*
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.*
import androidx.compose.ui.text.font.*
import androidx.compose.ui.text.style.*
import androidx.compose.ui.unit.*
import kotlinx.coroutines.*

@Composable internal fun Sidebar(s:Store) {
    val match = s.topicSearch
    Column(Modifier.width(254.dp).fillMaxHeight().surface(ink.canvas,ink.panelEdge,panelRadius).padding(horizontal=12.dp,vertical=4.dp)) {
        if(mac) Spacer(Modifier.height(26.dp))
        if (s.workspaceOpen || s.filters.isNotEmpty()) {
            Row(Modifier.fillMaxWidth().height(captionHeight - 12.dp).padding(start=6.dp,bottom=12.dp),
                verticalAlignment=Alignment.CenterVertically) {
                Txt(tr("topics").uppercase(tr.locale),12,ink.muted,FontWeight.Medium)
                Spacer(Modifier.weight(1f))
                if (s.workspaceOpen) Box(Modifier.captionControl("subscribe")) {
                    Tool("add",tr("subscribe")+"   "+shortcut+"N"){s.dialog="subscribe"}
                }
            }
        }
        if (s.filters.size > 5 || match.isNotEmpty()) {
            Input(match,tr("topics"),Modifier.fillMaxWidth(),"search"){s.topicSearch=it}
            Spacer(Modifier.height(6.dp))
        }
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState())) {
            if (s.workspaceOpen) {
                val q=s.query
                Press({s.dispatch(Intent.Find(q.copy(topic="")))},Modifier.fillMaxWidth().height(35.dp),if(q.topic=="") ink.selection else Color.Transparent) {
                    Spacer(Modifier.width(9.dp));Glyph("hash",if(q.topic=="")ink.text else ink.muted,15);Spacer(Modifier.width(7.dp))
                    Txt(tr("alltopics"),13,ink.text,FontWeight.Medium,mod=Modifier.weight(1f))
                }
                s.filters.keys.forEach { topic ->
                    if(match.isNotEmpty() && !topic.contains(match,true)) return@forEach
                    key(s.profile, topic) {
                        SubscriptionRow(s, topic)
                    }
                }
            } else if(s.filters.isNotEmpty()) {
                s.filters.keys.filter { it.contains(match,true) }.forEach { topic ->
                    Row(Modifier.fillMaxWidth().height(35.dp).padding(horizontal=13.dp),verticalAlignment=Alignment.CenterVertically) {
                        ColorDot(colorRGB(s.topicColors.getValue(topic)),8)
                        Txt(topic,12,ink.muted,code=true,mod=Modifier.padding(start=10.dp))
                    }
                }
            }
        }
        if (s.link=="online") Telemetry(s)
        Row(Modifier.fillMaxWidth().padding(top=4.dp,bottom=8.dp),verticalAlignment=Alignment.CenterVertically) {
            val available = s.tabs.updates.release != null
            val exportable = s.workspaceOpen && s.hasHistory
            if (available && exportable && tr("settings").length > 5)
                Tool("settings",tr("settings")) { s.dialog="settings" }
            else Press({s.dialog="settings"},Modifier.height(30.dp).widthIn(min=76.dp)) {
                Spacer(Modifier.width(7.dp));Glyph("settings");Spacer(Modifier.width(7.dp))
                Txt(tr("settings"),13,ink.muted,mod=Modifier.padding(end=8.dp))
            }
            Spacer(Modifier.weight(1f))
            if(exportable) Tool("export",tr("export")){s.dialog="export"}
            if (available) {
                Spacer(Modifier.width(4.dp))
                Press({s.dialog="update"},Modifier.height(28.dp).widthIn(max=118.dp),ink.wash,radius=14) {
                    Spacer(Modifier.width(9.dp))
                    Glyph("update",ink.accent,14)
                    Txt(tr("updateShort"),12,ink.accent,FontWeight.Medium,
                        mod=Modifier.padding(start=4.dp,end=9.dp))
                }
            }
        }
    }
}

@Composable internal fun TopicRate(s:Store,topic:String) {
    val n=s.stats.perTopic[topic]?:0
    if(n>0) Txt((if(n>=1000)tr.number(n/1000.0,1)+"k" else n.toString())+"/s",10,ink.muted,code=true)
}
