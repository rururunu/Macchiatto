package app.macchiatto

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.*
import androidx.compose.ui.input.pointer.*
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.*
import androidx.compose.ui.window.*
import kotlinx.coroutines.launch

private val tabTop = 8.dp
private val scrollButton = 28.dp
private val tabGap = 4.dp

// Draw a single continuous perimeter. The active tab has no lower edge, even on hover.
private fun Modifier.workspaceSurface(
    colors: Ink, index: Int, width: Dp, overflow: Boolean, scroll: ScrollState
) = drawWithCache {
    val inset = .5f
    val right = size.width - inset
    val bottom = size.height - inset
    // JBR paints the native buttons over the full caption, including the space below the tab text.
    val top = captionHeight.roundToPx() + inset
    val cap = tabTop.roundToPx() + inset
    val radius = panelRadius.dp.toPx()
    val start = if (overflow) scrollButton.roundToPx() else 0
    val stride = width.roundToPx()
    val x = start + stride * index - scroll.value
    val leftTab = maxOf(x, start) + inset
    val rightTab = minOf(x + stride - tabGap.roundToPx(), start + scroll.viewportSize) - inset
    val visible = index >= 0 && rightTab > leftTab
    val flush = visible && !overflow && index == 0
    val shoulder = 9.dp.toPx()
    val corner = minOf(11.dp.toPx(), (rightTab - leftTab) / 2)
    val outline = Path().apply {
        moveTo(inset, bottom - radius)
        if (!flush) {
            lineTo(inset, top + radius)
            quadraticTo(inset, top, inset + radius, top)
        }
        if (visible) {
            if (!flush) {
                lineTo(leftTab - shoulder, top)
                quadraticTo(leftTab, top, leftTab, top - shoulder)
            }
            lineTo(leftTab, cap + corner)
            quadraticTo(leftTab, cap, leftTab + corner, cap)
            lineTo(rightTab - corner, cap)
            quadraticTo(rightTab, cap, rightTab, cap + corner)
            lineTo(rightTab, top - shoulder)
            quadraticTo(rightTab, top, rightTab + shoulder, top)
        }
        lineTo(right - radius, top)
        quadraticTo(right, top, right, top + radius)
        lineTo(right, bottom - radius)
        quadraticTo(right, bottom, right - radius, bottom)
        lineTo(inset + radius, bottom)
        quadraticTo(inset, bottom, inset, bottom - radius)
        close()
    }
    val hairline = Stroke(1f)
    onDrawBehind {
        drawPath(outline, colors.canvas)
        drawPath(outline, colors.panelEdge, style = hairline)
    }
}

@Composable internal fun ConnectionWorkspace(
    tabs: ConnectionTabs, modifier: Modifier, content: @Composable ColumnScope.() -> Unit
) {
    val density = androidx.compose.ui.platform.LocalDensity.current
    val scroll = rememberScrollState()
    val scope = rememberCoroutineScope()
    val current = tabs.current
    val index = tabs.open.indexOf(current)
    val size = tabs.open.size
    BoxWithConstraints(modifier) {
        // Keep the native caption controls and the empty drag region outside the tab hit area.
        val available = maxWidth - if (mac) 8.dp else 144.dp
        val overflow = size * 158.dp + 36.dp > available
        val space = available - 36.dp - if (overflow) scrollButton * 2 else 0.dp
        // Use whole physical pixels so the last scroll position shows complete tabs at fractional DPI.
        val slots = (if (overflow) (space / 158.dp).toInt() else size).coerceAtLeast(1)
        val stride = with(density) { (space.roundToPx() / slots).coerceAtLeast(1) }
        val tabWidth = with(density) { stride.toDp() }.let { if (overflow) it else it.coerceAtMost(168.dp) }
        val viewportWidth = tabWidth * slots
        LaunchedEffect(index, size, tabWidth, scroll.maxValue, scroll.viewportSize) {
            if (!overflow || index < 0 || scroll.viewportSize <= 0) return@LaunchedEffect
            val start = stride * index
            val target = scroll.value.coerceIn((start + stride - scroll.viewportSize).coerceAtMost(start), start)
            if (target != scroll.value) scroll.animateScrollTo(target, motion())
        }
        Column(Modifier.fillMaxSize().workspaceSurface(ink, index, tabWidth, overflow, scroll)) {
            Box(Modifier.fillMaxWidth().height(captionHeight), contentAlignment=Alignment.CenterStart) {
                Row(Modifier.captionControl("connectionTabs"), verticalAlignment=Alignment.CenterVertically) {
                    fun step(delta: Int) {
                        val nearest = (scroll.value + stride / 2) / stride
                        val target = ((nearest + delta) * stride).coerceIn(0, scroll.maxValue)
                        scope.launch { scroll.animateScrollTo(target, motion()) }
                    }
                    if (overflow) Box(Modifier.rotate(90f)) { Tool("down",tr("previousTab"),sz=28){step(-1)} }
                    Row(Modifier.widthIn(max=viewportWidth).horizontalScroll(scroll)) {
                        tabs.open.forEach { tab ->
                            key(tab) { ConnectionTab(tab, tab===current, tabWidth) }
                        }
                    }
                    if (overflow) Box(Modifier.rotate(-90f)) { Tool("down",tr("nextTab"),sz=28){step(1)} }
                    Spacer(Modifier.width(4.dp))
                    Box {
                        Tool("add",tr("connectionPicker"),sz=32){tabs.showPicker=true}
                        if(tabs.showPicker) ConnectionPicker(tabs)
                    }
                }
            }
            Column(Modifier.fillMaxWidth().weight(1f).padding(start=16.dp,top=8.dp,end=16.dp,bottom=12.dp),
                content=content)
        }
    }
}

@OptIn(ExperimentalFoundationApi::class, androidx.compose.ui.ExperimentalComposeUiApi::class)
@Composable private fun ConnectionTab(tab: Store, active: Boolean, width: Dp) {
    val p=tab.profile ?: return
    val strings=tr
    val status=strings(tab.link)
    val tint=when(tab.link) {
        "online" -> ink.ok
        "connecting","retry" -> ink.warn
        "failed" -> ink.fail
        else -> ink.muted.copy(.60f)
    }
    fun select() = tab.tabs.openProfile(p)
    fun edit() { select(); tab.dialog="edit" }
    TooltipArea(tooltip={
        Column(Modifier.widthIn(max=380.dp).surface(ink.card,ink.line,8,3).padding(10.dp,7.dp)) {
            Txt(p.name+" · "+status,12,max=3)
            Txt(p.endpoint,11,ink.muted,code=true,max=5)
        }
    },delayMillis=650) {
        Press(::select,Modifier.width(width).padding(end=tabGap).height(34.dp)
            .semantics { role=Role.Tab;selected=active;stateDescription=status }
            .onPointerEvent(PointerEventType.Press, PointerEventPass.Initial) { e ->
                if(e.button==PointerButton.Secondary) { e.changes.forEach { it.consume() };edit() }
            },hover=if(active) Color.Transparent else ink.text.copy(.055f),radius=8) {
            Spacer(Modifier.width(16.dp))
            ColorDot(tint,8)
            Spacer(Modifier.width(9.dp))
            Txt(p.name,13,if(active) ink.text else ink.muted,if(active) FontWeight.SemiBold else FontWeight.Normal,
                mod=Modifier.weight(1f))
            if(active) Tool("edit",strings("edit"),sz=25,action=::edit)
            Tool("close",strings("closeTab"),sz=25) { select();tab.requestClose() }
            Spacer(Modifier.width(5.dp))
        }
    }
}

@Composable private fun ConnectionPicker(tabs: ConnectionTabs) {
    val placement=remember { object : PopupPositionProvider {
        override fun calculatePosition(anchorBounds:IntRect,windowSize:IntSize,layoutDirection:LayoutDirection,
            popupContentSize:IntSize) = IntOffset(
            anchorBounds.left.coerceIn(0,(windowSize.width-popupContentSize.width).coerceAtLeast(0)),
            anchorBounds.bottom.coerceAtMost((windowSize.height-popupContentSize.height).coerceAtLeast(0)))
    } }
    fun dismiss() { tabs.showPicker=false }
    Popup(popupPositionProvider=placement,onDismissRequest=::dismiss,properties=PopupProperties(focusable=true),
        onPreviewKeyEvent={ if(it.type==KeyEventType.KeyDown && it.key==Key.Escape) { dismiss();true } else false }) {
        PickerContent(tabs)
    }
}

@Composable internal fun PickerContent(tabs: ConnectionTabs) {
    var query by remember { mutableStateOf("") }
    val current=tabs.current
    Column(Modifier.padding(6.dp).width(302.dp).heightIn(max=420.dp)
        .surface(ink.card,ink.line,12,6).padding(8.dp)) {
        Press({tabs.showPicker=false; current.dialog="create"},Modifier.fillMaxWidth().height(36.dp)) {
            Spacer(Modifier.width(9.dp));Glyph("add",ink.text)
            Txt(tr("create"),13,weight=FontWeight.Medium,mod=Modifier.weight(1f).padding(start=9.dp))
            Txt(shortcut+"K",11,ink.muted,code=true,mod=Modifier.padding(end=10.dp))
        }
        if(tabs.profiles.isEmpty()) return@Column
        Box(Modifier.padding(vertical=6.dp).fillMaxWidth().height(1.dp).background(ink.line))
        Txt(tr("openSaved"),12,ink.muted,mod=Modifier.padding(start=9.dp,top=3.dp,bottom=6.dp))
        if(tabs.profiles.size>5) Input(query,tr("search"),Modifier.fillMaxWidth(),"search"){query=it}
        Column(Modifier.weight(1f,fill=false).verticalScroll(rememberScrollState())) {
            val matches=tabs.profiles.filter { it.name.contains(query,true) || it.endpoint.contains(query,true) }
            if(matches.isEmpty()) Txt(tr("nomatch"),12,ink.muted,mod=Modifier.padding(10.dp))
            matches.forEach { p ->
                val tab=tabs.open.firstOrNull { it.profile===p }
                ConnectionCard(p.name,p.endpoint,p===current.profile,tab?.link?:"offline",
                    {tabs.openProfile(p)}, {tabs.openProfile(p);tabs.current.dialog="edit"})
            }
        }
    }
}
