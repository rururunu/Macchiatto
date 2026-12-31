package app.macchiatto

import androidx.compose.runtime.*
import androidx.compose.ui.text.input.TextFieldValue
import kotlinx.coroutines.*
import kotlinx.coroutines.channels.Channel
import java.io.File
import java.util.*
import java.awt.Toolkit
import java.awt.datatransfer.StringSelection

@Immutable internal data class Filter(val topic:String="", val direction:Int=0, val text:String="", val scope:Int=0)
@Immutable internal data class Line(val m:History.Message)
internal data class Stats(val rate:Double=0.0, val latency:Double=-1.0, val memory:Long=0, val total:Long=0,
    val wave:List<Float> = emptyList(), val perTopic:Map<String,Long> = emptyMap())
internal data class Template(val name:String, val topic:String, val body:String, val format:String, val qos:Int)
internal sealed interface Intent {
    data class Find(val filter:Filter):Intent
    data class Switch(val profile:Broker.Profile):Intent
    data class SetColor(val filter:String, val rgb:Int?):Intent
    data class Forward(val m:History.Message):Intent
    data class Subscribe(val topic:String, val qos:Int?, val previous:String? = null):Intent
    data object Send:Intent
    data object Pause:Intent
    data object Latest:Intent
    data object Clear:Intent
}
internal class Draft {
    var value by mutableStateOf(TextFieldValue("{}"))
    var topic by mutableStateOf("")
    var qos by mutableIntStateOf(1)
    var retain by mutableStateOf(false)
    var format by mutableStateOf("JSON")
    fun apply(t:Template) {
        value=TextFieldValue(t.body); topic=t.topic; qos=t.qos; retain=false; format=t.format
    }
}

/** A single tab. All asynchronous callbacks retain their originating session. */
internal class Store(val tabs: ConnectionTabs, parent: CoroutineScope, initial: Broker.Profile?) {
    private val scope = CoroutineScope(parent.coroutineContext + SupervisorJob(parent.coroutineContext[Job]))
    private val prefs get() = tabs.prefs
    val profiles get() = tabs.profiles
    val templates get() = tabs.templates
    val targets get() = tabs.targets
    val language get() = tabs.language
    val dark get() = tabs.dark
    val compact get() = tabs.compact
    var profile by mutableStateOf(initial, referentialEqualityPolicy())
        private set
    private val updates = Channel<Unit>(Channel.CONFLATED)
    private fun newHistory(p: Broker.Profile?) = tabs.saved.messages.open(p) { updates.trySend(Unit) }
    var history = newHistory(initial); private set
    private var adapter: MqttEngineAdapter = MacchiattoAdapter(history)
    var link by mutableStateOf("offline")
    var filters by mutableStateOf(profile?.filters.orEmpty().toMap())
    private val colorPrefs = prefs.node("topicColors")
    private var palette = TopicColors(colorPrefs,profile?.endpoint.orEmpty())
    var topicColors by mutableStateOf(palette.resolve(filters.keys))
        private set
    var editingTopic by mutableStateOf("")
    var query by mutableStateOf(Filter())
    var stats by mutableStateOf(Stats())
    var lines by mutableStateOf(emptyList<Line>())
    var reuseSlots by mutableStateOf(false)
        private set
    var paused by mutableStateOf(false)
    var waiting by mutableLongStateOf(0L)
    var older by mutableStateOf(false)
    var newer by mutableStateOf(false)
    var dialog by mutableStateOf("")
    var selected by mutableStateOf<History.Message?>(null)
    var notice by mutableStateOf("")
    var reason by mutableStateOf("")
    var active by mutableStateOf(true)
        private set
    fun setWindowActive(value: Boolean) {
        if (active == value) return
        active = value
        if (value) updates.trySend(Unit)
    }
    // Keep a session visible after a disconnect so drafts and buffered messages stay accessible.
    var sessionOpened by mutableStateOf(false)
        private set
    val workspaceOpen get() = profile != null && (sessionOpened || link == "online")
    val hasHistory get() = lines.isNotEmpty() || history.end() > history.start()
    val viewport = androidx.compose.foundation.lazy.LazyListState()
    var topicSearch by mutableStateOf("")
    var searchFocus by mutableIntStateOf(0)
    val draft = Draft()
    private var generation = 0L
    private var shown = -1L
    private var revision = -1L
    private var anchor = Long.MAX_VALUE
    private var freeze = 0L
    private var first = 0L
    private val pages = ArrayDeque<Long>()
    private var notification: Job? = null
    private var previousError = ""
    init {
        scope.launch {
            var lastPaint = 0L
            while (isActive) {
                if (!active) {
                    // Leave the ring notification armed while hidden. No per-message UI work.
                    withTimeoutOrNull(500L) { updates.receive() }
                    link = adapter.state
                    if (link == "online") sessionOpened = true
                    continue
                }
                // A quiet stream wakes immediately. Coalesce bursts before measuring the list.
                val changed = withTimeoutOrNull(200L) { updates.receive(); true } == true
                if (changed) {
                    val interval = if (paused) 100L else 33L
                    val left = interval - (System.nanoTime() - lastPaint) / 1_000_000L
                    if (left > 0) delay(left)
                }
                if (!active) continue
                history.arm()
                if (changed) lastPaint = System.nanoTime()
                refresh()
            }
        }
        scope.launch {
            var last:History? = null
            var count=0L
            var at=System.nanoTime()
            var byTopic=emptyMap<String,Long>()
            while(isActive) {
                if (last!==history) { last=history; count=history.count.sum(); byTopic=emptyMap(); at=System.nanoTime() }
                delay(500)
                if (last!==history || !active) continue
                val now=System.nanoTime()
                val seconds=(now-at)/1e9
                val next=history.count.sum()
                val speed=(next-count)/seconds
                val topic=filters.keys.associateWith(adapter::count)
                val rates=topic.mapValues { (key,n) -> ((n-(byTopic[key]?:0)).coerceAtLeast(0)/seconds).toLong() }
                stats=Stats(speed,adapter.meanAck,history.bytesUsed(),next,
                    (stats.wave+speed.toFloat()).takeLast(52),rates)
                at=now; count=next; byTopic=topic
            }
        }
    }

    private suspend fun refresh() {
        link=adapter.state
        if(link=="online" || history.end()>history.start()) sessionOpened=true
        val error=adapter.error
        if(error.isNotBlank() && error!=previousError) { previousError=error; notify("error",error) }
        tabs.saved.warning?.let { notify("error",it); tabs.saved.warning=null }
        if(paused) waiting=(history.end()-freeze).coerceAtLeast(0)
        val h=history
        val end=minOf(h.end(),anchor)
        val rev=h.revision()
        if(shown==end && (paused || revision==rev)) return
        val g=generation
        val q=History.Query(query.topic,query.direction,query.text.trim().lowercase(Locale.ROOT),query.scope)
        val result = if (q.filter.isEmpty() && q.direction == 0 && q.search.isEmpty())
            h.latest(end)
        else withContext(Dispatchers.Default) { h.page(q,end) }
        if(g!=generation) return
        older=result.older
        newer=pages.isNotEmpty()
        first=result.first
        // When a batch replaces the viewport, keep the layout slots. Frozen history uses message IDs.
        reuseSlots = shown >= 0 && end - shown >= 6 && q.search.isEmpty() &&
            q.direction == 0 && q.filter.isEmpty() && !paused
        shown=end; revision=rev
        val old = lines
        val head = old.firstOrNull()?.m?.id ?: -1L
        lines = List(result.rows.size) { index ->
            val message = result.rows[result.rows.lastIndex - index]
            val offset = head - message.id
            val cached = if (offset >= 0 && offset < old.size) old[offset.toInt()] else null
            if (cached != null && cached.m === message) cached else Line(message)
        }
    }
    private fun reload() { generation++; shown=-1; updates.trySend(Unit) }
    private fun reset() {
        pages.clear(); newer=false; older=false; anchor=if(paused) freeze else Long.MAX_VALUE
        reload()
    }
    fun page(back:Boolean) {
        if(!paused) dispatch(Intent.Pause)
        if(back && older) {
            if(first <= history.start()) { notify("expired"); return }
            pages.addLast(anchor); anchor=first
        } else if (!back && pages.isNotEmpty()) anchor=pages.removeLast() else return
        reload()
    }

    fun notify(key:String, detail:String="") {
        notice=key; reason=detail
        notification?.cancel()
        notification=scope.launch { delay(if(detail.isBlank()) 2500 else 7000); notice="";reason="" }
    }
    fun dispatch(action:Intent) {
        when(action) {
            is Intent.Pause -> if(!paused) {
                paused=true; freeze=if(shown<0) history.end() else shown
                anchor=freeze; generation++; waiting=history.end()-freeze
            }
            is Intent.Latest -> { paused=false; waiting=0; reset() }
            is Intent.Clear -> {
                history.clear()
                tabs.saved.messages.flush(history)
                lines=emptyList()
                dispatch(Intent.Latest)
                dialog=""
            }
            is Intent.Find -> {
                if(query.topic != action.filter.topic && action.filter.topic.isNotEmpty()) {
                    draft.topic=action.filter.topic.takeUnless { '#' in it || '+' in it }.orEmpty()
                }
                query=action.filter; reset()
            }
            is Intent.Switch -> tabs.openProfile(action.profile)
            is Intent.SetColor -> {
                palette.set(action.filter,action.rgb)
                topicColors=palette.resolve(filters.keys)
            }
            is Intent.Forward -> {
                val m=action.m
                var text=Payload.decode(m.body,"Text")
                val fmt=when {
                    Payload.binary(text) -> { text=Payload.decode(m.body,"Base64"); "Base64" }
                    runCatching { Payload.pretty(text) }.isSuccess -> "JSON"
                    else -> "Text"
                }
                draft.apply(Template("",m.topic,text,fmt,m.qos)); dialog=""; selected=null
            }
            is Intent.Subscribe -> change(action.topic, action.qos, action.previous)
            is Intent.Send -> publish()
        }
    }
    fun replaceProfile(next:Broker.Profile?) {
        notification?.cancel()
        dialog=""; reason=""; searchFocus=0; topicSearch=""; editingTopic=""; updating=null
        viewport.requestScrollToItem(0)
        adapter.close()
        tabs.saved.messages.detach(history)
        history=newHistory(next)
        sessionOpened=false
        profile=next
        filters=next?.filters.orEmpty().toMap()
        palette=TopicColors(colorPrefs,next?.endpoint.orEmpty())
        topicColors=palette.resolve(filters.keys)
        adapter=MacchiattoAdapter(history)
        query=Filter(); lines=emptyList(); stats=Stats(); link="offline"
        notice=""; selected=null; previousError=""
        dispatch(Intent.Latest)
        draft.apply(Template("","","{}","JSON",1))
    }
    fun start(password:String) {
        val current=profile ?: return
        adapter.close()
        adapter=MacchiattoAdapter(history)
        adapter.connect(current,password)
        link=adapter.state
        previousError=""
    }
    fun toggle() {
        val current=profile ?: run {dialog="create";return}
        if(link in listOf("online","connecting","retry")) {
            adapter.close(); link="offline"; previousError=""
            adapter=MacchiattoAdapter(history)
        } else if(current.username.isNotEmpty()) dialog="edit" else start("")
    }
    fun saveConnection(p: Broker.Profile,password: String,edit: Boolean,open: Boolean) =
        tabs.saveConnection(p,password,edit,open)
    fun forget() = tabs.forget()
    fun requestClose() {
        if (link in listOf("online","connecting","retry") ||
            draft.topic.isNotEmpty() || draft.value.text != "{}") dialog="closeTab"
        else tabs.closeTab(this)
    }
    private var updating: MqttEngineAdapter? = null

    private fun change(key: String, level: Int?, previous: String?) {
        val current = profile ?: run { dialog = "create"; return }
        val a = adapter
        if (updating === a) { notify("subscriptionBusy"); return }
        if (previous != null && previous !in filters) return
        if (level != null && previous != key && key in filters) { notify("duplicate"); return }
        if (level == null && key !in filters) return
        if (level != null && (level !in 0..2 || runCatching { Payload.validateTopic(key, true) }.isFailure)) {
            notify("badTopic")
            return
        }
        updating = a
        a.change(key, level, previous, previous?.let { filters[it] }) { error ->
            scope.launch {
                if (updating === a) updating = null
                if (adapter !== a || profile !== current) return@launch
                if (error != null) { notify("error", error); return@launch }
                val rename = previous != null && previous != key
                if (level == null) {
                    current.filters.remove(key)
                } else if (rename) {
                    // Replace in place to retain the order used to match overlapping filters.
                    val next = linkedMapOf<String, Int>()
                    filters.forEach { (topic, qos) ->
                        if (topic == previous) next[key] = level else next[topic] = qos
                    }
                    current.filters.clear()
                    current.filters.putAll(next)
                    palette.rename(previous, key)
                    if (draft.topic == previous) draft.topic = key.takeUnless { '+' in it || '#' in it }.orEmpty()
                } else {
                    current.filters[key] = level
                }
                filters = current.filters.toMap()
                topicColors = palette.resolve(filters.keys)
                tabs.saveProfiles()
                when {
                    level == null && query.topic == key -> dispatch(Intent.Find(query.copy(topic = "")))
                    level != null && previous == null -> dispatch(Intent.Find(query.copy(topic = key)))
                    rename && query.topic == previous -> {
                        query = query.copy(topic = key)
                        reset()
                    }
                }
            }
        }
    }
    fun format() {
        runCatching { Payload.pretty(draft.value.text) }
            .onSuccess { draft.value=TextFieldValue(it); draft.format="JSON" }
            .onFailure { notify("badJson") }
    }
    fun publish(confirmed:Boolean=false) {
        if(profile==null) { dialog="create";return }
        if(link!="online") { notify("nosend"); return }
        val topic=draft.topic
        try { Payload.validateTopic(topic,false) } catch (_:Exception) { notify("concrete"); return }
        val body=try { Payload.encode(draft.value.text,draft.format) } catch (_:Exception) { notify("badBody"); return }
        if(!confirmed && draft.retain && body.isEmpty()) { dialog="retain"; return }
        val h=history
        val m=h.add(System.currentTimeMillis(),topic,topic,body,draft.qos,true,draft.retain,false,"sending")
        val a=adapter
        fun complete(e:Throwable?) {
            h.delivery(m,if(e!=null)"failedSend" else "You")
            scope.launch {
                if(a===adapter) notify(if(e!=null)"failedSend" else "sent",e?.message.orEmpty())
            }
        }
        try { a.send(topic,body,m.qos,m.retain).whenComplete { _,e -> complete(e) } }
        catch(e:Exception) { complete(e) }
        if(topic.length<192) {
            targets.remove(topic); targets.add(0,topic)
            while(targets.size>16) targets.removeLast()
            runCatching { prefs.put("targets",Payload.JSON.toJson(targets.toList())) }
        }
    }
    fun template(t: Template, delete:Boolean) = tabs.template(t,delete)
    fun copy(value:String) { Toolkit.getDefaultToolkit().systemClipboard.setContents(StringSelection(value),null); notify("copied") }
    fun export(file:File) {
        val h=history
        scope.launch {
            runCatching { withContext(Dispatchers.IO) { val rows=h.snapshot(); Workspace.export(file.toPath(),rows); rows.size } }
                .onSuccess { notify("exported",it.toString()) }
                .onFailure { notify("error",it.message.orEmpty()) }
        }
    }
    fun preference(key:String) = tabs.preference(key)
    fun dispose() { scope.cancel(); adapter.close(); tabs.saved.messages.detach(history) }
}
