package app.macchiatto

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.key.*
import androidx.compose.ui.input.pointer.*
import androidx.compose.ui.semantics.*
import androidx.compose.ui.unit.*
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupPositionProvider
import androidx.compose.ui.window.PopupProperties

@OptIn(ExperimentalComposeUiApi::class)
@Composable
internal fun SubscriptionRow(s: Store, topic: String) {
    val q = s.query
    val active = q.topic == topic
    val accent = colorRGB(s.topicColors.getValue(topic))
    val strings = tr
    var anchor by remember { mutableStateOf<IntOffset?>(null) }
    fun action(id: String) {
        anchor = null
        s.editingTopic = topic
        s.dialog = id
    }
    val bg = if (active) accent.copy(.105f).compositeOver(ink.line.copy(.045f).compositeOver(ink.canvas))
        else if (anchor != null) ink.text.copy(.05f) else Color.Transparent
    Box(Modifier.fillMaxWidth()) {
        Press({
            s.dispatch(Intent.Find(q.copy(topic = if (active) "" else topic)))
        }, Modifier.fillMaxWidth().height(35.dp)
            .onPointerEvent(PointerEventType.Press, PointerEventPass.Initial) { event ->
                if (event.button == PointerButton.Secondary) {
                    anchor = event.changes.first().position.round()
                    event.changes.forEach { it.consume() }
                }
            }
            .onPreviewKeyEvent {
                if (it.type == KeyEventType.KeyDown && it.isShiftPressed && it.key == Key.F10) {
                    anchor = IntOffset.Zero
                    true
                } else false
            }
            .semantics {
                selected = active
                customActions = listOf("editSubscription", "topicColor", "deleteSubscription").map { id ->
                    CustomAccessibilityAction(strings(id)) { action(id); true }
                }
            }, bg) {
            Spacer(Modifier.width(13.dp))
            ColorDot(accent, 8)
            Spacer(Modifier.width(10.dp))
            Txt(topic, 12, if (active) accent.copy(.31f).compositeOver(ink.text) else ink.text,
                code = true, mod = Modifier.weight(1f))
            TopicRate(s, topic)
            Spacer(Modifier.width(9.dp))
        }
        anchor?.let { point ->
            SubscriptionMenu(point, accent, { anchor = null }, ::action)
        }
    }
}

private class SubscriptionPosition(val point: IntOffset) : PopupPositionProvider {
    override fun calculatePosition(anchorBounds: IntRect, windowSize: IntSize,
        layoutDirection: LayoutDirection, popupContentSize: IntSize): IntOffset {
        val x = anchorBounds.left + point.x
        val y = if (point == IntOffset.Zero) anchorBounds.bottom else anchorBounds.top + point.y
        val top = if (y + popupContentSize.height <= windowSize.height) y else y - popupContentSize.height
        return IntOffset(x.coerceIn(0, (windowSize.width - popupContentSize.width).coerceAtLeast(0)),
            top.coerceIn(0, (windowSize.height - popupContentSize.height).coerceAtLeast(0)))
    }
}

@Composable
internal fun SubscriptionMenu(point: IntOffset, accent: Color, dismiss: () -> Unit, action: (String) -> Unit) {
    Popup(popupPositionProvider = remember(point) { SubscriptionPosition(point) },
        properties = PopupProperties(focusable = true), onDismissRequest = dismiss,
        onPreviewKeyEvent = {
            if (it.key == Key.Escape && it.type == KeyEventType.KeyDown) { dismiss(); true } else false
        }) {
        var shown by remember { mutableStateOf(false) }
        LaunchedEffect(Unit) { shown = true }
        val scale by animateFloatAsState(if (shown) 1f else .96f, motion())
        Column(Modifier.padding(5.dp).graphicsLayer { scaleX = scale; scaleY = scale }
            .width(202.dp).surface(ink.card, ink.line, 10, 6).padding(5.dp)) {
            listOf("editSubscription", "topicColor", "deleteSubscription").forEach { id ->
                val remove = id == "deleteSubscription"
                if (remove) Box(Modifier.padding(7.dp, 4.dp).fillMaxWidth().height(1.dp).background(ink.line))
                Press({ action(id) }, Modifier.fillMaxWidth().height(33.dp),
                    hover = if (remove) ink.fail.copy(.09f) else ink.text.copy(.06f)) {
                    Spacer(Modifier.width(9.dp))
                    Box(Modifier.size(16.dp), contentAlignment = Alignment.Center) {
                        when (id) {
                            "topicColor" -> ColorDot(accent, 11)
                            "editSubscription" -> Glyph("edit", sz = 15)
                            else -> Glyph("trash", ink.fail, 15)
                        }
                    }
                    Spacer(Modifier.width(9.dp))
                    Txt(tr(id), 13, if (remove) ink.fail else ink.text, mod = Modifier.weight(1f))
                }
            }
        }
    }
}
