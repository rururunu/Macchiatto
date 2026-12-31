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
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.nestedscroll.*
import java.nio.charset.StandardCharsets.UTF_8

@Composable internal fun Toolbar(s:Store) {
    val q=s.query
    var searching by remember { mutableStateOf(q.text.isNotEmpty()) }
    val isOn=s.link in listOf("online","connecting","retry")
    val request=remember { FocusRequester() }
    LaunchedEffect(s.searchFocus) { if(s.searchFocus>0) searching=true }
    LaunchedEffect(searching,s.searchFocus) { if(searching) request.requestFocus() }
    BoxWithConstraints(Modifier.fillMaxWidth().height(42.dp)) {
        val narrow=maxWidth<700.dp
        Row(Modifier.fillMaxSize(),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(7.dp)) {
            Row(Modifier.weight(1f),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(10.dp)) {
                if(q.topic.isNotEmpty()) s.topicColors[q.topic]?.let { ColorDot(colorRGB(it),8) }
                Txt(q.topic.ifEmpty { tr("alltopics") },if(q.topic.isEmpty()) 16 else 14,
                    weight=FontWeight.SemiBold, code=q.topic.isNotEmpty(), mod=Modifier.weight(1f,fill=false))
            }
            Row(Modifier,verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(3.dp)) {
                if (!narrow || !searching) Txt(tr(s.link),12,ink.muted)
                val statusColor = if (s.link=="online") ink.ok else ink.warn
                Toggle(isOn,tr(if(isOn)"disconnect" else "connect"),statusColor) { s.toggle() }
                Spacer(Modifier.width(9.dp))
                val dirs=listOf(tr("all"),tr("in"),tr("out"))
                if(q.direction!=0) Pick(dirs[q.direction],dirs,q.direction,flat=true){s.dispatch(Intent.Find(q.copy(direction=it)))}
                if(searching || q.text.isNotEmpty()) {
                    Input(q.text,tr(when(q.scope){1->"topic";2->"payload";else->if(narrow)"search" else "messageSearch"}),
                        Modifier.width(if(narrow)146.dp else 184.dp).focusRequester(request)
                            .onPreviewKeyEvent {
                                if(it.key==Key.Escape && it.type==KeyEventType.KeyDown) {
                                    s.dispatch(Intent.Find(q.copy(text="")))
                                    searching=false
                                    true
                                } else false
                            },
                        "search"){s.dispatch(Intent.Find(q.copy(text=it)))}
                    if(q.text.isEmpty()) Tool("close",tr("close"),sz=24){searching=false}
                } else Tool("search",tr("messageSearch")+"   "+shortcut+"F"){searching=true}
                Box {
                    var open by remember { mutableStateOf(false) }
                    Tool("filter",tr("scope"),q.scope!=0 || q.direction!=0){open=true}
                    val scopes=listOf(tr("both"),tr("topic"),tr("payload"))
                    val choices=(dirs.mapIndexed { i,v -> (if(q.direction==i)"✓  " else "    ")+v } +
                        scopes.mapIndexed { i,v -> (if(q.scope==i)"✓  " else "    ")+v })
                    Options(open,{open=false},choices){
                        s.dispatch(Intent.Find(if(it<3) q.copy(direction=it) else q.copy(scope=it-3)))
                    }
                }
                Tool(if(s.paused)"play" else "pause",tr(if(s.paused)"resume" else "pause"),s.paused){
                    s.dispatch(if(s.paused)Intent.Latest else Intent.Pause)
                }
                if(s.hasHistory) Tool("trash",tr("clear")){s.dialog="clear"}
            }
        }
    }
}

@OptIn(ExperimentalComposeUiApi::class)
@Composable internal fun Stream(s:Store) {
    val list=s.viewport
    val entries=s.lines
    val scope=rememberCoroutineScope()
    val paused=s.paused
    val reuse = s.reuseSlots && !paused
    if (s.profile==null) {
        Box(Modifier.fillMaxSize(),contentAlignment=Alignment.Center) {
            Btn(tr("create"),true,"add"){s.dialog="create"}
        }
        return
    }
    val pin=remember { object:NestedScrollConnection {
        override fun onPreScroll(available:Offset,source:NestedScrollSource):Offset {
            if(source==NestedScrollSource.UserInput && available.y>0f && !s.paused) s.dispatch(Intent.Pause)
            return Offset.Zero
        }
    }}
    // Override the lazy list's first-key retention before measure only in live mode.
    if (!paused && !reuse && entries.isNotEmpty()) SideEffect { list.requestScrollToItem(0) }
    fun latest() {
        s.dispatch(Intent.Latest)
        scope.launch { list.scrollToItem(0) }
    }
    Box(Modifier.fillMaxSize()) {
        if(entries.isEmpty()) {
            Column(Modifier.align(Alignment.Center),horizontalAlignment=Alignment.CenterHorizontally) {
                Glyph("pulse",ink.muted,28)
                Spacer(Modifier.height(9.dp))
                Txt(tr(when {
                    s.query.text.isNotEmpty() || s.query.direction!=0 -> "nomatch"
                    s.link!="online" -> "start"
                    s.filters.isEmpty() -> "nosubs"
                    else -> "waiting"
                }),14,ink.muted)
                if(s.filters.isEmpty() && s.link=="online" && s.query.text.isBlank() && s.query.direction==0) {
                    Spacer(Modifier.height(14.dp));Btn(tr("subscribe"),true,"add"){s.dialog="subscribe"}
                }
            }
        }
        LazyColumn(modifier=Modifier.fillMaxSize().nestedScroll(pin)
            .onPointerEvent(PointerEventType.Scroll) { event ->
                val y=event.changes.firstOrNull()?.scrollDelta?.y?:0f
                if(y<0 && !s.paused) s.dispatch(Intent.Pause)
                if(y>0 && s.paused && !s.newer && !list.canScrollBackward) latest()
            }, state=list,reverseLayout=true,
            verticalArrangement=Arrangement.spacedBy(if(s.compact) 4.dp else 16.dp,Alignment.Top),
            contentPadding=PaddingValues(0.dp,12.dp,0.dp,18.dp)) {
            if(s.newer) item("next") { Btn(tr("newer")){s.page(false);scope.launch{list.scrollToItem(0)}} }
            itemsIndexed(entries, key = { index, line -> if (reuse) -1L - index else line.m.id }, contentType = { _, line -> line.m.sent }) { _, line ->
                Bubble(line,s.compact,s)
            }
            if(s.older) item("older") { Btn(tr("older")){s.page(true);scope.launch{list.scrollToItem(0)}} }
        }
        Box(Modifier.fillMaxWidth().height(12.dp).background(Brush.verticalGradient(listOf(ink.canvas,Color.Transparent))))
        AnimatedVisibility(paused,Modifier.align(Alignment.BottomEnd).padding(14.dp),
            enter=fadeIn(motion())+slideInVertically(motion()){it/2},exit=fadeOut(motion())+slideOutVertically(motion()){it/2}) {
            Press({latest()},Modifier.shadow(5.dp,shape(18)).height(36.dp).border(Dp.Hairline,ink.primaryEdge,shape(18)),ink.primary,ink.primaryHover,radius=18) {
                Spacer(Modifier.width(13.dp));Glyph("arrow",ink.onPrimary,14)
                Txt(if(s.waiting>0) tr("pending",s.waiting) else tr("bottom"),12,ink.onPrimary,FontWeight.Medium,
                    mod=Modifier.padding(start=5.dp,end=14.dp))
            }
        }
    }
}

@OptIn(ExperimentalComposeUiApi::class)
@Composable internal fun Bubble(line:Line,compact:Boolean,s:Store) {
    val m=line.m
    var hot by remember { mutableStateOf(false) }
    var collapsed by remember(m.id) { mutableStateOf(false) }
    var expanded by remember(m.id) { mutableStateOf(false) }
    var mode by remember(m.id) { mutableStateOf("") }
    val preview=remember(m) { Payload.preview(m.body) }
    val json=preview.startsWith("{") || preview.startsWith("[")
    val long=m.body.size>1024 || preview.contains("…") || preview.count { it=='\n' }>5
    val side=if(m.sent) Alignment.End else Alignment.Start
    val colors=ink
    val palette=s.topicColors
    val accent=remember(m,palette) { palette.messageRGB(m)?.let(::colorRGB) }
    Column(Modifier.fillMaxWidth()
        .onPointerEvent(PointerEventType.Enter) { hot=true }
        .onPointerEvent(PointerEventType.Exit) { hot=false },horizontalAlignment=side) {
        Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(7.dp)) {
            if(m.sent && m.sender!="You") Txt(tr(m.sender),11,
                if(m.sender=="failedSend") colors.fail else colors.muted)
            if(accent!=null) ColorDot(accent,7)
            Txt(m.topic,12,accent?.copy(alpha=.31f)?.compositeOver(colors.text) ?: colors.text,
                FontWeight.Medium,true,Modifier.widthIn(max=310.dp))
            Txt("QoS "+m.qos,11,colors.muted,code=true)
            if(m.retain) Txt("RETAIN",10,colors.warn,code=true)
            if(m.duplicate) Txt("DUP",10,colors.warn,code=true)
            Txt(tr.time(m.time),11,colors.muted,code=true)
        }
        Spacer(Modifier.height(if(compact) 2.dp else 6.dp))
        Row(Modifier.fillMaxWidth(),horizontalArrangement=if(m.sent) Arrangement.End else Arrangement.Start,
            verticalAlignment=Alignment.CenterVertically) {
            @Composable fun actions() {
                if(hot) {
                    Row(Modifier.padding(horizontal=7.dp).surface(colors.card,colors.line,8,2)) {
                        Tool("copy",tr("copy"),sz=27){s.copy(Payload.decode(m.body,if(mode=="Hex")"Hex" else "Text"))}
                        Tool("format",tr("format"),sz=27){
                            if(m.body.size>16384) {s.selected=m;s.dialog="details"}
                            else if(runCatching { Payload.pretty(m.body.toString(UTF_8)) }.isSuccess) { mode="JSON";expanded=true;collapsed=false }
                            else s.notify("badJson")
                        }
                        Tool("forward",tr("forward"),sz=27){s.dispatch(Intent.Forward(m))}
                        Tool("expand",tr("details"),sz=27){s.selected=m;s.dialog="details"}
                    }
                }
            }
            if(m.sent) actions()
            val formats=remember { listOf("JSON","Text","Hex") }
            val body=remember(m,expanded,mode,compact,collapsed) {
                val text=if(mode.isEmpty() && !expanded) preview else {
                    val bytes=if(m.body.size>16384) m.body.copyOf(16384) else m.body
                    runCatching { Payload.decode(bytes,mode.ifEmpty { if(json)"JSON" else "Text" }) }
                        .getOrElse { bytes.toString(UTF_8) }
                }
                when {
                    collapsed -> if(preview.startsWith("[")) "[ … ]" else "{ … }"
                    compact && !expanded -> text.replace("\n"," ").take(79)
                    !expanded && !long -> text
                    !expanded -> text.lineSequence().take(6).joinToString("\n").take(560)
                    else -> text
                }
            }
            Column(Modifier.widthIn(max=445.dp).background(
                accent?.bubble(colors,m.sent) ?: if(m.sent)colors.out else colors.subtle,shape(10))
                .then(if(long || compact || hot || collapsed || expanded) Modifier.animateContentSize(motion()) else Modifier)
                .padding(horizontal=13.dp,vertical=if(compact)5.dp else 9.dp)) {
                val styled=remember(body,colors,mode) {
                    if(mode!="Text" && mode!="Hex") syntax(body,colors) else AnnotatedString(body)
                }
                val empty=tr("empty")
                BasicText(if(m.body.isEmpty())AnnotatedString(empty) else styled,
                    Modifier.pointerHoverIcon(PointerIcon.Hand).clickable(interactionSource=null,indication=null) {
                        if(long || compact || expanded) expanded=!expanded
                        else if(json) collapsed=!collapsed
                        else {s.selected=m;s.dialog="details"}
                    }, style=TextStyle(platformStyle=desktopText,fontFamily=mono,fontWeight=FontWeight.Medium,color=colors.text,fontSize=14.sp,lineHeight=21.sp),
                    maxLines=if(expanded)300 else if(compact)1 else 6,overflow=TextOverflow.Ellipsis)
                if((long && !compact) || expanded) {
                    Row(Modifier.padding(top=3.dp),verticalAlignment=Alignment.CenterVertically) {
                        Press({expanded=!expanded}){Txt(tr(if(expanded)"less" else "more"),11,colors.muted)}
                        if(expanded) {
                            Spacer(Modifier.width(10.dp))
                            formats.forEach { f ->
                                Press({mode=f}) { Txt(tr.format(f),11,if(mode==f)colors.accent else colors.muted,mod=Modifier.padding(5.dp)) }
                            }
                            if(m.body.size>16384 || body.count{it=='\n'}>=300)
                                Tool("expand",tr("details")){s.selected=m;s.dialog="details"}
                        }
                    }
                }
            }
            if(!m.sent) actions()
        }
    }
}
