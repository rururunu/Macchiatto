package app.macchiatto

import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.*
import androidx.compose.ui.semantics.*
import androidx.compose.ui.unit.*

private val presets = linkedMapOf(
    "brandRed" to defaultPrimary, "orange" to 0xF97316, "amber" to 0xF5AE12,
    "emerald" to 0x10B981, "teal" to 0x089BA6, "blue" to 0x2563EB,
    "indigo" to 0x5856D6, "violet" to 0x8B5CF6, "rose" to 0xE83E7C
)

@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun PrimaryColorSetting(tabs: ConnectionTabs) {
    val current = tabs.primaryRgb
    var editing by remember { mutableStateOf(false) }
    fun choose(rgb: Int) {
        tabs.choosePrimary(rgb)
        editing = false
    }
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Txt(tr("primaryColor"), mod = Modifier.weight(1f))
            Press({ editing = !editing }, Modifier.height(30.dp), if (editing) ink.wash else Color.Transparent) {
                Spacer(Modifier.width(8.dp))
                ColorDot(ink.primary, 10)
                Txt(hexRGB(current), 12, ink.muted, code = true, mod = Modifier.padding(horizontal = 8.dp))
                Txt(tr("customColor"), 12, ink.accent)
                Box(Modifier.padding(horizontal = 5.dp).rotate(if (editing) 180f else 0f)) {
                    Glyph("down", ink.accent, 13)
                }
            }
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            presets.forEach { (name, rgb) ->
                val label = tr(name)
                val color = colorRGB(rgb)
                val chosen = current == rgb
                TooltipArea(tooltip = {
                    Txt("$label  " + hexRGB(rgb), 12, mod = Modifier.surface(ink.card, ink.line, 7, 3).padding(8.dp, 5.dp))
                }, delayMillis = 350) {
                    Press({ choose(rgb) }, Modifier.size(34.dp).semantics {
                        contentDescription = label
                        role = Role.RadioButton
                        selected = chosen
                    }.border(1.5.dp, if (chosen) ink.accent else Color.Transparent, CircleShape), radius = 17) {
                        Box(Modifier.size(24.dp).background(color, CircleShape), contentAlignment = Alignment.Center) {
                            if (chosen) Glyph("check", color.foreground(), 16)
                        }
                    }
                }
            }
        }
        Reveal(editing) {
            key(current) { ColorEditor(current, ::choose) }
        }
    }
}

private data class Hsv(val hue: Float, val saturation: Float, val brightness: Float) {
    fun rgb() = java.awt.Color.HSBtoRGB(hue, saturation, brightness) and 0xFFFFFF
}

private fun hsv(rgb: Int, fallbackHue: Float = 0f): Hsv {
    val (h, s, b) = java.awt.Color.RGBtoHSB(rgb shr 16, (rgb shr 8) and 255, rgb and 255, null)
    return Hsv(if (s == 0f) fallbackHue else h, s, b)
}

@Composable
private fun ColorEditor(current: Int, choose: (Int) -> Unit) {
    // Keep hue and saturation during drags through grey or black. Commit only on Apply.
    var draft by remember { mutableStateOf(hsv(current)) }
    var value by remember { mutableStateOf(hexRGB(current)) }
    fun update(next: Hsv) {
        draft = next
        value = hexRGB(next.rgb())
    }
    val rgb = parseRGB(value)
    val hueColor = Color.hsv(draft.hue * 360f, 1f, 1f)
    val edge = ink.line
    val fieldLabel = tr("saturationBrightness")
    val hueLabel = tr("hue")
    Canvas(Modifier.fillMaxWidth().height(84.dp).semantics { contentDescription = fieldLabel }.pick { x, y ->
        update(draft.copy(saturation = x, brightness = 1f - y))
    }.border(Dp.Hairline, edge, shape(7))) {
        val radius = CornerRadius(7.dp.toPx())
        drawRoundRect(Brush.horizontalGradient(listOf(Color.White, hueColor)), cornerRadius = radius)
        drawRoundRect(Brush.verticalGradient(listOf(Color.Transparent, Color.Black)), cornerRadius = radius)
        val center = Offset(size.width * draft.saturation, size.height * (1f - draft.brightness))
        drawCircle(Color.Black.copy(.35f), 6.dp.toPx(), center, style = Stroke(3.dp.toPx()))
        drawCircle(Color.White, 6.dp.toPx(), center, style = Stroke(2.dp.toPx()))
    }
    val spectrum = remember { Brush.horizontalGradient((0..6).map { Color.hsv(it * 60f, 1f, 1f) }) }
    Canvas(Modifier.fillMaxWidth().height(18.dp).semantics { contentDescription = hueLabel }
        .pick { x, _ -> update(draft.copy(hue = x)) }) {
        drawRoundRect(spectrum, Offset(0f, 4.dp.toPx()), size.copy(height = 10.dp.toPx()),
            cornerRadius = CornerRadius(5.dp.toPx()))
        val center = Offset(size.width * draft.hue, size.height / 2f)
        drawCircle(Color.Black.copy(.22f), 9.dp.toPx(), center)
        drawCircle(Color.White, 8.dp.toPx(), center)
        drawCircle(hueColor, 5.dp.toPx(), center)
    }
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        ColorDot(colorRGB(rgb ?: current), 22)
        Input(value, "#RRGGBB", Modifier.width(110.dp), code = true) {
            value = it
            parseRGB(it)?.let { color -> draft = hsv(color, draft.hue) }
        }
        Spacer(Modifier.weight(1f))
        Btn(tr("resetColor")) { choose(defaultPrimary) }
        Btn(tr("applyColor"), true) { rgb?.let(choose) }
    }
    if (rgb == null) Txt(tr("badColor"), 12, ink.fail)
}

@Composable
private fun Modifier.pick(change: (Float, Float) -> Unit): Modifier {
    val onChange by rememberUpdatedState(change)
    return pointerHoverIcon(PointerIcon.Crosshair).pointerInput(Unit) {
        awaitEachGesture {
            var pointer = awaitFirstDown()
            do {
                pointer.consume()
                onChange((pointer.position.x / size.width).coerceIn(0f, 1f),
                    (pointer.position.y / size.height).coerceIn(0f, 1f))
                pointer = awaitPointerEvent().changes.firstOrNull { it.id == pointer.id } ?: break
            } while (pointer.pressed)
        }
    }
}
