package app.macchiatto

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import java.util.UUID
import java.util.prefs.Preferences

internal val swatches = listOf(0x5084EF, 0x16AF96, 0x986EE4, 0xF29040, 0xE36780, 0x249ECB, 0x75AD43, 0xBA70BA)

internal fun parseRGB(value: String): Int? {
    val digits = value.trim().removePrefix("#")
    if (digits.length != 6 || !digits.all { it in "0123456789abcdefABCDEF" }) return null
    return digits.toInt(16)
}

internal fun hexRGB(rgb: Int) = "#%06X".format(rgb)
internal fun colorRGB(rgb: Int) = Color(rgb or 0xff000000.toInt())
internal fun Color.bubble(ink: Ink, sent: Boolean) =
    copy(alpha = if (ink.dark) { if (sent) .19f else .115f } else { if (sent) .115f else .065f })
        .compositeOver(ink.card)

// Build a small lookup table when subscriptions or overrides change, never read preferences per message.
internal class TopicColors(private val prefs: Preferences?, private val endpoint: String) {
    private val defaults = linkedMapOf<String, Int>()
    private val overrides = mutableMapOf<String, Int>()

    // Arbitrary MQTT filters can be longer than a Preferences key and may include '/'.
    private fun key(filter: String) =
        UUID.nameUUIDFromBytes((endpoint + '\u0000' + filter).toByteArray()).toString()

    fun resolve(filters: Collection<String>): Map<String, Int> = filters.associateWith { filter ->
        if (filter !in defaults) {
            defaults[filter] = swatches[defaults.size % swatches.size]
            val saved = prefs?.getInt(key(filter), -1) ?: -1
            if (saved in 0..0xffffff) overrides[filter] = saved
        }
        overrides[filter] ?: defaults.getValue(filter)
    }

    fun rename(from: String, to: String) {
        val custom = overrides[from]
        defaults.remove(from)?.let { defaults[to] = it }
        set(from, null)
        set(to, custom)
    }

    fun set(filter: String, rgb: Int?) {
        if (rgb == null) {
            prefs?.remove(key(filter))
            overrides.remove(filter)
        } else {
            require(rgb in 0..0xffffff)
            prefs?.putInt(key(filter), rgb)
            overrides[filter] = rgb
        }
    }
}

internal fun Map<String, Int>.messageRGB(m: History.Message): Int? {
    if (!m.sent) get(m.source)?.let { return it }
    get(m.topic)?.let { return it }
    val match = keys.firstOrNull { ('+' in it || '#' in it) && Payload.matches(it, m.topic) }
    return match?.let { get(it) }
}
