package app.macchiatto

import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.interaction.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.*
import androidx.compose.material.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.*
import androidx.compose.ui.graphics.*
import androidx.compose.ui.input.key.*
import androidx.compose.ui.input.pointer.*
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.*
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.font.*
import androidx.compose.ui.text.input.*
import androidx.compose.ui.text.style.*
import androidx.compose.ui.unit.*
import kotlinx.coroutines.*
import java.awt.Cursor
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.roundToInt

internal fun syntax(text: String, colors: Ink, cursor: Int = -1): AnnotatedString = buildAnnotatedString {
    append(text)
    if (text.length > 65536) return@buildAnnotatedString
    val matcher = Payload.TOKENS.matcher(text)
    val mask = if (cursor >= 0) BooleanArray(text.length) else null
    while (matcher.find()) {
        val token = matcher.group()
        val end = matcher.end()
        var i = end
        while (i < text.length && text[i].isWhitespace()) i++
        val color = when {
            token.startsWith('"') && text.getOrNull(i) == ':' -> colors.key
            token.startsWith('"') -> colors.string
            token == "true" || token == "false" || token == "null" -> colors.literal
            else -> colors.number
        }
        addStyle(SpanStyle(color = color), matcher.start(), end)
        if (token.startsWith('"')) mask?.fill(true, matcher.start(), end)
    }
    if (mask == null) return@buildAnnotatedString
    val stack = ArrayDeque<Int>()
    val pairs = "{}[]()"
    for (i in text.indices) {
        if (mask[i]) continue
        val at = pairs.indexOf(text[i])
        if (at < 0) continue
        if (at % 2 == 0) stack.addLast(i)
        else if (stack.isNotEmpty() && text[stack.last()] == pairs[at - 1]) {
            val a = stack.removeLast()
            if (cursor == i + 1 || cursor == a + 1 || cursor == i || cursor == a)
                for (x in listOf(a, i)) addStyle(
                    SpanStyle(
                        background = colors.key.copy(.13f),
                        fontWeight = FontWeight.Bold
                    ), x, x + 1
                )
        }
    }
}

internal fun indent(value: TextFieldValue): TextFieldValue {
    val before = value.text.take(value.selection.min)
    val after = value.text.drop(value.selection.max)
    val prefix = before.substringAfterLast('\n').takeWhile { it == ' ' || it == '\t' }
    val start = before.trimEnd().lastOrNull()
    val close = when (start) {
        '{' -> '}'; '[' -> ']'; else -> null
    }
    val lead = before + "\n" + prefix + if (close != null) "  " else ""
    val tail = if (close != null && after.startsWith(close)) "\n$prefix$after" else after
    return TextFieldValue(lead + tail, TextRange(lead.length))
}

internal fun jsonColoring(format: String, text: String): Boolean {
    if (format == "JSON") return true
    if (format != "Text") return false
    return when (text.firstOrNull { !it.isWhitespace() }) {
        '{', '[' -> true
        else -> false
    }
}

// Clamp only after the new layout has measured the editor's scroll range.
internal fun caretScroll(current: Int, viewport: Int, top: Float, bottom: Float): Int {
    if (viewport <= 0) return current
    return when {
        top < current -> floor(top).toInt().coerceAtLeast(0)
        bottom > current + viewport -> ceil(bottom).toInt() - viewport
        else -> current
    }
}

internal fun lineStarts(text: String): IntArray {
    val starts = IntArray(1 + text.count { it == '\n' })
    var line = 0
    text.forEachIndexed { i, c -> if (c == '\n') starts[++line] = i + 1 }
    return starts
}

@Composable
private fun LineNumbers(starts: IntArray, result: TextLayoutResult?, scroll: ScrollState, style: TextStyle) {
    val measurer = rememberTextMeasurer(cacheSize = 24)
    val width = (starts.size.toString().length * 9 + 16).coerceAtLeast(39)
    Canvas(Modifier.width(width.dp).fillMaxHeight().clipToBounds()) {
        val layout = result ?: return@Canvas
        val y = scroll.value
        val first = layout.getLineForVerticalPosition(y.toFloat())
        val last = layout.getLineForVerticalPosition(y + size.height)
        // Continuation rows have no number. Only shape visible labels.
        val start = starts.binarySearch(layout.getLineStart(first))
        var index = if (start < 0) -start - 1 else start
        while (index < starts.size) {
            val row = layout.getLineForOffset(starts[index])
            if (row > last) break
            val label = measurer.measure((index + 1).toString(), style, softWrap = false)
            val x = size.width - 10.dp.toPx() - label.size.width
            val top = layout.getLineBaseline(row) - label.firstBaseline - y
            drawText(label, topLeft = Offset(x.roundToInt().toFloat(), top.roundToInt().toFloat()))
            index++
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun SendButton(label: String, action: () -> Unit) {
    val colors = ink
    val hint = tr("sendHint")
    TooltipArea(tooltip = {
        Txt(hint, 12,
            mod = Modifier.surface(ink.card, ink.line, 7, 3).padding(9.dp, 6.dp))
    }, delayMillis = 400) {
        Press(action, Modifier.size(34.dp).border(Dp.Hairline, colors.primaryEdge, shape(17))
            .semantics { role = Role.Button; contentDescription = label },
            colors.primary, colors.primaryHover, radius = 17) {
            Glyph("send", colors.onPrimary, 20)
        }
    }
}

@Composable
internal fun Composer(s: Store) {
    val d = s.draft
    val colors = ink
    val locale = tr
    var options by remember(s.profile) { mutableStateOf(false) }
    val editorInteractions = remember { MutableInteractionSource() }
    val focus by editorInteractions.collectIsFocusedAsState()
    var height by remember { mutableFloatStateOf(209f) }
    val glow by animateFloatAsState(if (focus) 1f else 0f, motion())
    val density = LocalDensity.current.density
    Column(
        Modifier.fillMaxWidth().heightIn(min = 182.dp, max = 400.dp).height((height + if(options) 36f else 0f).coerceAtMost(400f).dp)
            .surface(colors.card, lerp(colors.text.copy(.16f), colors.accent.copy(.46f), glow), panelRadius, 2)
            .border(2.dp, colors.accent.copy(.045f * glow), shape(panelRadius))
    ) {
        Box(
            Modifier.fillMaxWidth().height(10.dp)
                .pointerHoverIcon(PointerIcon(Cursor.getPredefinedCursor(Cursor.N_RESIZE_CURSOR)))
                .pointerInput(density) {
                    detectVerticalDragGestures { event, dy ->
                        event.consume(); height = (height - dy / density).coerceIn(182f, 400f)
                    }
                }, contentAlignment = Alignment.Center
        ) {
            Box(Modifier.size(34.dp, 3.dp).background(colors.line, shape()))
        }
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 13.dp), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            var suggest by remember { mutableStateOf(false) }
            var all by remember { mutableStateOf(false) }
            val topics = remember(s.filters) {
                derivedStateOf { (s.targets + s.filters.keys.filter { '#' !in it && '+' !in it }).distinct() }
            }.value
            val candidates = remember(topics, all, d.topic) {
                topics.filter { all || it.contains(d.topic, true) && it != d.topic }.take(8)
            }
            Box(Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Input(d.topic, locale("target"), Modifier.weight(1f), "hash", true, flat = true) {
                        d.topic = it; all = false; suggest = it.isNotBlank()
                    }
                    if (topics.isNotEmpty()) Tool("history", locale("history"), sz = 25) {
                        suggest = !all || !suggest
                        all = true
                    }
                }
                Options(
                    suggest && candidates.isNotEmpty(),
                    { suggest = false },
                    candidates,
                    focusable = all
                ) { d.topic = candidates[it] }
            }
            if (d.retain) Txt(locale("retain"), 12, colors.warn)
            val levels=listOf("QoS 0","QoS 1","QoS 2")
            Pick(levels[d.qos],levels,d.qos,flat=true) { d.qos=it }
            val formats = listOf("JSON", "Text", "Hex", "Base64")
            Pick(locale.format(d.format), formats.map { locale.format(it) }, formats.indexOf(d.format), flat = true) {
                d.format = formats[it]
            }
            Tool("templates", locale("template")) { s.dialog="templates" }
            Tool("filter", locale("publishOptions"), options || d.retain) { options=!options }
        }
        Reveal(options) {
            Row(Modifier.fillMaxWidth().padding(horizontal=16.dp).height(36.dp),
                verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(9.dp)) {
                Txt(locale("retain"),12,colors.muted)
                Toggle(d.retain, locale("retain")) { d.retain = !d.retain }
                Spacer(Modifier.weight(1f))
                Btn(locale("saveas"),icon="save"){ s.dialog="save" }
            }
        }
        Box(Modifier.fillMaxWidth().padding(start=16.dp,end=16.dp,top=7.dp).height(1.dp).background(colors.line))
        val scroll = rememberScrollState()
        val style = TextStyle(
            platformStyle = desktopText, color = colors.text, fontFamily = mono,
            fontSize = 14.sp, fontWeight = FontWeight.Medium, lineHeight = 21.sp,
            fontFeatureSettings = "tnum"
        )
        val text = d.value.text
        val starts = remember(text) { lineStarts(text) }
        var result by remember { mutableStateOf<TextLayoutResult?>(null) }
        val layout = result?.takeIf { it.layoutInput.text.text == text }
        Row(Modifier.weight(1f).fillMaxWidth().padding(vertical = 7.dp)) {
            LineNumbers(starts, layout, scroll, style.copy(color = colors.muted, fontSize = 13.sp))
            BoxWithConstraints(Modifier.weight(1f).fillMaxHeight().padding(start = 12.dp, end = 5.dp)) {
                val json = d.format == "JSON"
                val cursor = d.value.selection.end
                val highlight = remember(colors, d.format, cursor) {
                    val format = d.format
                    VisualTransformation {
                        val styled = if (jsonColoring(format, it.text)) syntax(it.text, colors, cursor) else it
                        TransformedText(styled, OffsetMapping.Identity)
                    }
                }
                BasicTextField(
                    d.value, { d.value = it }, Modifier.fillMaxSize()
                        .onPreviewKeyEvent { e ->
                            if (e.type != KeyEventType.KeyDown || d.value.composition != null) false
                            else if (e.key == Key.Enter || e.key == Key.NumPadEnter) {
                                if (e.isCtrlPressed || e.isMetaPressed) {
                                    val v = d.value
                                    d.value = if (json) indent(v) else TextFieldValue(
                                        v.text.replaceRange(v.selection.min, v.selection.max, "\n"),
                                        TextRange(v.selection.min + 1)
                                    )
                                } else if (!e.isShiftPressed && !e.isAltPressed) {
                                    s.dispatch(Intent.Send)
                                } else return@onPreviewKeyEvent false
                                true
                            } else if (e.key == Key.Tab && !e.isShiftPressed) {
                                val a = d.value.selection.min
                                d.value = TextFieldValue(
                                    d.value.text.replaceRange(a, d.value.selection.max, "  "),
                                    TextRange(a + 2)
                                ); true
                            } else false
                        }.padding(end = 12.dp).verticalScroll(scroll).heightIn(min = maxHeight),
                    interactionSource = editorInteractions,
                    onTextLayout = { result = it },
                    textStyle = style, visualTransformation = highlight, cursorBrush = SolidColor(colors.accent)
                )
                VerticalScrollbar(rememberScrollbarAdapter(scroll), Modifier.align(Alignment.CenterEnd).fillMaxHeight())
                val viewport = scroll.viewportSize
                LaunchedEffect(layout, cursor, viewport, scroll.maxValue) {
                    if (layout == null || viewport <= 0) return@LaunchedEffect
                    val rect = layout.getCursorRect(cursor)
                    val target = caretScroll(scroll.value, viewport, rect.top, rect.bottom)
                    if (target != scroll.value) scroll.scrollTo(target)
                }
            }
        }
        Row(
            Modifier.fillMaxWidth().height(50.dp).padding(horizontal = 15.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            val bad = s.notice in setOf("error", "invalid", "badBody", "badJson", "failedSend", "concrete", "nosend")
            Tool("format", locale("format")) { s.format() }
            Spacer(Modifier.width(8.dp))
            val msg = when {
                s.notice == "exported" -> locale("exported", s.reason.toIntOrNull() ?: 0)
                s.notice.isNotEmpty() -> locale(s.notice) + (if (s.reason.isBlank()) "" else " · " + s.reason)
                s.link != "online" -> locale(s.link)
                else -> ""
            }
            Txt(msg, 12, if (bad) colors.fail else colors.muted, mod = Modifier.weight(1f))
            if (text.isNotEmpty()) Txt(
                remember(text) { text.toByteArray().size.toString() + " B" },
                11,
                colors.muted,
                code = true,
                mod = Modifier.padding(horizontal = 10.dp)
            )
            SendButton(locale("send")) { s.dispatch(Intent.Send) }
        }
    }
}
