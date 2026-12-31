package app.macchiatto

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.*

@Composable
internal fun ColorDot(color: Color, size: Int) {
    Box(Modifier.size(size.dp).background(color, CircleShape).border(Dp.Hairline, ink.line, CircleShape))
}

@Composable
private fun Setting(label: String, content: @Composable () -> Unit) {
    Row(Modifier.fillMaxWidth().height(34.dp), verticalAlignment = Alignment.CenterVertically) {
        Txt(label, mod = Modifier.weight(1f))
        content()
    }
}

@Composable
internal fun Settings(s: Store) {
    Setting(tr("language")) {
        val labels = tr.languageLabels
        val current = languages.keys.indexOf(s.language).coerceAtLeast(0)
        Pick(labels[current], labels, current, "globe") { s.preference(languages.keys.elementAt(it)) }
    }
    Setting(tr("appearance")) {
        val current = if (s.dark) 1 else 0
        Seg(listOf(tr("light"), tr("dark")), current) { if (it != current) s.preference("theme") }
    }
    PrimaryColorSetting(s.tabs)
    Setting(tr("compact")) {
        Toggle(s.compact, tr("compact")) { s.preference("layout") }
    }
    Txt(tr("historyInfo"), 12, ink.muted, max = 4)
    Box(Modifier.fillMaxWidth().height(Dp.Hairline).background(ink.line))
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        BrandLogo(Modifier.height(30.dp))
        Spacer(Modifier.weight(1f))
        UpdateCheck(s)
        Spacer(Modifier.width(6.dp))
        Txt("v$appVersion", 12, ink.muted, code = true)
    }
}

@Composable
internal fun TopicColorEditor(s: Store, close: () -> Unit) {
    val topic = s.editingTopic
    val current = s.topicColors[topic] ?: return
    var value by remember(topic) { mutableStateOf(hexRGB(current)) }
    val rgb = parseRGB(value)
    val color = colorRGB(rgb ?: current)
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        ColorDot(color, 9)
        Txt(topic, 13, code = true, max = 2)
    }
    Box(Modifier.surface(color.bubble(ink, false), color.copy(.30f)).padding(12.dp)) {
        Txt("{ \"value\": 24.8 }", 12, code = true)
    }
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        swatches.forEach { option ->
            val selected = option == rgb
            Press({ value = hexRGB(option) }, Modifier.size(34.dp)
                .semantics { contentDescription = hexRGB(option) }
                .border(1.5.dp, if (selected) ink.accent else Color.Transparent, CircleShape), radius = 17) {
                ColorDot(colorRGB(option), 24)
            }
        }
    }
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Txt("HEX", 12, ink.muted, code = true)
        Input(value, "#RRGGBB", Modifier.width(124.dp), code = true) { value = it }
        if (rgb == null) Txt(tr("badColor"), 11, ink.fail, max = 2)
    }
    fun applyColor(next: Int?) {
        s.dispatch(Intent.SetColor(topic, next))
        close()
    }
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Btn(tr("resetColor")) { applyColor(null) }
        Spacer(Modifier.weight(1f))
        Btn(tr("cancel")) { close() }
        Btn(tr("save"), true) { if (rgb != null) applyColor(rgb) }
    }
}
