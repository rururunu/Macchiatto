package app.macchiatto

import androidx.compose.animation.*
import androidx.compose.animation.core.*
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
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupProperties
import java.awt.FileDialog
import java.io.File
import java.net.URI
import java.nio.charset.StandardCharsets.UTF_8

@Composable internal fun Dialogs(s:Store,window:java.awt.Window,exit:()->Unit = {}) {
    val type=s.dialog
    if(type.isEmpty())return
    val onboarding = type=="chooseLanguage" || type=="firstConnection"
    fun close(){
        if (type=="update" && s.tabs.updates.phase==UpdatePhase.Preparing) return
        if (onboarding) s.tabs.finishOnboarding()
        s.dialog=""
        s.selected=null
    }
    val t=tr
    if(type=="export") {
        LaunchedEffect(type) {
            val chooser=FileDialog(window as java.awt.Frame,t("file"),FileDialog.SAVE)
            chooser.file="macchiatto.jsonl"
            chooser.isVisible=true
            chooser.file?.let { s.export(File(chooser.directory,it)) }
            chooser.dispose();close()
        }
        return
    }
    val dim by animateFloatAsState(if(onboarding || type=="settings" || type=="topicColor" || type=="update") .16f else 0f,motion())
    Box(Modifier.fillMaxSize().background(Color(0xff0a1223).copy(alpha=dim)))
    key(type) {
        Popup(alignment=Alignment.Center,onDismissRequest=::close,properties=PopupProperties(focusable=true),
            onPreviewKeyEvent={if(it.key==Key.Escape && it.type==KeyEventType.KeyDown){close();true}else false}) {
            var inView by remember { mutableStateOf(false) }
            LaunchedEffect(Unit){inView=true}
            val amount by animateFloatAsState(if(inView)1f else .93f,motion())
            Column(Modifier.padding(18.dp).graphicsLayer { scaleX=amount;scaleY=amount }
                .width(when(type) {
                    "details" -> 620.dp
                    "firstConnection" -> 490.dp
                    "settings","update" -> 456.dp
                    else -> 426.dp
                }).heightIn(max=595.dp)
                .surface(ink.card,ink.line,14,14).verticalScroll(rememberScrollState()).padding(20.dp),
                verticalArrangement=Arrangement.spacedBy(12.dp)) {
                Row(verticalAlignment=Alignment.CenterVertically) {
                    if (onboarding) Txt(if(type=="chooseLanguage") "1 / 2" else "2 / 2",12,ink.accent,
                        code=true,mod=Modifier.padding(end=12.dp))
                    Txt(t(if (type == "templates") "template" else type),17,weight=FontWeight.SemiBold,mod=Modifier.weight(1f))
                    if (type!="update" || s.tabs.updates.phase!=UpdatePhase.Preparing)
                        Tool("close",t("close")){close()}
                }
                var error by remember { mutableStateOf("") }
                when(type) {
                    "update" -> UpdateDialog(s.tabs.updates,::close,exit)
                    "chooseLanguage" -> LanguageStep(s.tabs)
                    "settings" -> Settings(s)
                    "topicColor" -> TopicColorEditor(s,::close)
                    "create","edit","firstConnection" -> {
                        if(onboarding) Txt(t("welcomeHint"),13,ink.muted,max=3)
                        val edit=type=="edit"
                        val p=if(edit)requireNotNull(s.profile) else Broker.Profile.local()
                        var name by remember {mutableStateOf(if(edit)p.name else "")}
                        var endpoint by remember {mutableStateOf(p.endpoint)}
                        var id by remember {mutableStateOf(p.clientId)}
                        var username by remember {mutableStateOf(p.username)}
                        var password by remember {mutableStateOf("")}
                        var protocol by remember {mutableStateOf(p.protocol)}
                        var clean by remember {mutableStateOf(p.clean)}
                        var auth by remember {mutableStateOf(username.isNotEmpty())}
                        var advanced by remember {mutableStateOf(id.isNotEmpty() || !clean || protocol!="3.1.1")}
                        Txt(t("name"),12,ink.muted)
                        Input(name,t("name"),Modifier.fillMaxWidth()){name=it}
                        Txt(t("endpoint"),12,ink.muted)
                        Input(endpoint,t("connectionHint"),Modifier.fillMaxWidth(),"link",true){endpoint=it}
                        Disclosure(t("authOptions"),auth){auth=!auth}
                        Reveal(auth) {
                            Input(username,t("username"),Modifier.fillMaxWidth()){username=it}
                            Input(password,t("password"),Modifier.fillMaxWidth(),secret=true){password=it}
                        }
                        Disclosure(t("advancedOptions"),advanced){advanced=!advanced}
                        Reveal(advanced) {
                            Input(id,t("client")+" · "+t("auto"),Modifier.fillMaxWidth()){id=it}
                            Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(7.dp)) {
                                val versions=listOf("3.1","3.1.1","5.0")
                                Pick("MQTT "+protocol,versions,versions.indexOf(protocol)){protocol=versions[it]}
                                Spacer(Modifier.weight(1f));Txt(t("clean"));Toggle(clean,t("clean")){clean=!clean}
                            }
                        }
                        fun save(connect:Boolean) {
                            val uri=runCatching { URI(endpoint.trim()) }.getOrNull()
                            if(name.isBlank() || uri?.host==null || uri.port !in 1..65535 || uri.userInfo!=null ||
                                uri.scheme !in listOf("tcp","mqtt","ssl","tls","mqtts","ws","wss") || (password.isNotEmpty() && username.isBlank())) {
                                if(password.isNotEmpty() && username.isBlank()) auth=true
                                error="badEndpoint";return
                            }
                            if(!clean && id.isBlank()){advanced=true;error="badId";return}
                            val profile=Broker.Profile(name.trim(),endpoint.trim(),id.trim(),username,protocol,clean,LinkedHashMap(p.filters),p.historyId)
                            if(onboarding) s.tabs.finishOnboarding()
                            if(edit && p==profile && connect){s.start(password);close()}
                            else s.saveConnection(profile,password,edit,connect)
                        }
                        Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(7.dp)) {
                            if(edit)Tool("trash",t("delete")){s.dialog="forget"}
                            if(onboarding) Btn(t("skip")){close()}
                            Spacer(Modifier.weight(1f))
                            Btn(t("save")){save(false)}; Btn(t("saveconnect"),true){save(true)}
                        }
                    }
                    "subscribe", "editSubscription" -> {
                        val old = if (type == "editSubscription") s.editingTopic else null
                        var key by remember { mutableStateOf(old.orEmpty()) }
                        var level by remember { mutableIntStateOf(old?.let { s.filters[it] } ?: 1) }
                        Txt(t("filter"), 12, ink.muted)
                        Input(key, "sensors/+/temp", Modifier.fillMaxWidth(), "hash", true) {
                            key = it
                            error = ""
                        }
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Seg(listOf("QoS 0", "1", "2"), level) { level = it }
                            Spacer(Modifier.weight(1f))
                            Btn(t("cancel")) { close() }
                            Spacer(Modifier.width(8.dp))
                            Btn(t(if (old == null) "subscribe" else "save"), true) {
                                when {
                                    runCatching { Payload.validateTopic(key, true) }.isFailure -> error = "badTopic"
                                    key != old && key in s.filters -> error = "duplicate"
                                    else -> {
                                        s.dispatch(Intent.Subscribe(key, level, old))
                                        close()
                                    }
                                }
                            }
                        }
                    }
                    "deleteSubscription" -> {
                        Txt(s.editingTopic, 13, code = true, max = 4)
                        Txt(t("unsubscribeConfirm"), 12, ink.muted, max = 4)
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Spacer(Modifier.weight(1f))
                            Btn(t("cancel")) { close() }
                            Btn(t("delete"), true) {
                                s.dispatch(Intent.Subscribe(s.editingTopic, null))
                                close()
                            }
                        }
                    }
                    "save" -> {
                        var name by remember {mutableStateOf("")}
                        Input(name,t("templatename"),Modifier.fillMaxWidth()){name=it}
                        Txt(t("private"),12,ink.muted,max=3)
                        Btn(t("save"),true){
                            val d=s.draft
                            if(name.isBlank()) error="invalid"
                            else if(s.templates.any { it.name==name.trim() }) error="duplicateTemplate"
                            else {
                                s.template(Template(name.trim(),d.topic,d.value.text,d.format,d.qos),false)
                                s.notify("saved");close()
                            }
                        }
                    }
                    "templates" -> {
                        if(s.templates.isEmpty()) Txt(t("emptytemplates"),13,ink.muted)
                        for(item in s.templates)Row(verticalAlignment=Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Txt(item.name,14); Txt(item.topic,11,ink.muted,code=true)
                            }
                            Tool("trash",t("delete")){s.template(item,true)}
                            Btn(t("load")){s.draft.apply(item);close()}
                        }
                        Btn(t("saveas"),true){s.dialog="save"}
                    }
                    "details" -> s.selected?.let { m ->
                        var view by remember {mutableIntStateOf(0)}
                        Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(8.dp)){
                            s.topicColors.messageRGB(m)?.let { ColorDot(colorRGB(it),9) }
                            Txt(m.topic,13,ink.text,code=true,max=3)
                        }
                        Txt(t.timestamp(m.time)+"   ·   QoS "+m.qos+"   ·   "+t.number(m.body.size)+" B",12,ink.muted,code=true)
                        Seg(listOf(t("plain"),"JSON","Hex","Base64",t("diff")),view){view=it}
                        var value by remember {mutableStateOf("")}
                        val history=s.history
                        LaunchedEffect(view,t) {
                            val v=view
                            value=withContext(Dispatchers.Default) {
                                runCatching {
                                    if(v==4) history.previous(m)?.let {
                                        Payload.diff(it.body,m.body).let { d -> if(d=="No JSON changes") t("nodiff") else d }
                                    }?:t("noprev")
                                    else Payload.decode(m.body,listOf("Text","JSON","Hex","Base64")[v])
                                }.getOrElse { t("badJson") }
                            }
                        }
                        val chunks=remember(value){value.chunked(4096)}
                        SelectionContainer {
                            androidx.compose.foundation.lazy.LazyColumn(Modifier.fillMaxWidth().height(278.dp)
                                .surface(ink.canvas,ink.line).padding(10.dp)) {
                                items(chunks.size) { i -> Txt(chunks[i],12,code=true,max=Int.MAX_VALUE) }
                            }
                        }
                        Row(horizontalArrangement=Arrangement.spacedBy(8.dp)) {
                            Btn(t("copy")){s.copy(value)}
                            Btn(t("forward"),true){s.dispatch(Intent.Forward(m))}
                        }
                    }
                    "closeTab" -> {
                        Txt(t("closeTabHint",s.profile?.name.orEmpty()),max=4)
                        Row(horizontalArrangement=Arrangement.spacedBy(8.dp)) {
                            Spacer(Modifier.weight(1f))
                            Btn(t("cancel")){close()}
                            Btn(t("close"),true){close();s.tabs.closeTab(s)}
                        }
                    }
                    "retain","clear","forget" -> {
                        Txt(if(type=="retain")t("removeRetain",s.draft.topic) else if(type=="forget")t("forget") else t("confirmClear"),max=4)
                        Row(horizontalArrangement=Arrangement.spacedBy(8.dp)){
                            Btn(t("cancel")){close()}
                            Btn(t(if(type=="retain")"send" else if(type=="forget")"delete" else "clear"),true){
                                close()
                                when(type){
                                    "retain"->s.publish(true)
                                    "forget"->s.forget()
                                    else->s.dispatch(Intent.Clear)
                                }
                            }
                        }
                    }
                }
                if(error.isNotEmpty())Txt(t(error),12,ink.fail,max=3)
            }
        }
    }
}
