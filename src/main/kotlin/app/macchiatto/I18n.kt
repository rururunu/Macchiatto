package app.macchiatto

import androidx.compose.runtime.*
import java.text.MessageFormat
import java.text.NumberFormat
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.*

internal val languages = linkedMapOf(
    "system" to "", "zh-CN" to "简体中文", "en" to "English", "ja" to "日本語",
    "de" to "Deutsch", "ru" to "Русский", "fr" to "Français", "es" to "Español"
)

internal class Strings(language: String) {
    val languageLabels get() = languages.map { (id, name) -> if (id == "system") this("system") else name }
    val locale = if (language == "system") Locale.getDefault(Locale.Category.DISPLAY) else Locale.forLanguageTag(language)
    private val bundle = ResourceBundle.getBundle("i18n.Messages", locale,
        ResourceBundle.Control.getNoFallbackControl(ResourceBundle.Control.FORMAT_PROPERTIES))
    private val clock = DateTimeFormatter.ofPattern("HH:mm:ss.SSS", locale).withZone(ZoneId.systemDefault())
    private val dateTime = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss.SSS", locale).withZone(ZoneId.systemDefault())
    fun timestamp(millis: Long) = dateTime.format(Instant.ofEpochMilli(millis))
    operator fun invoke(key: String, vararg args: Any): String {
        val pattern = bundle.getString(key)
        return if (args.isEmpty()) pattern else MessageFormat(pattern,locale).format(args)
    }
    fun time(millis: Long): String = clock.format(Instant.ofEpochMilli(millis))
    fun number(value: Number, digits: Int = 0): String =
        NumberFormat.getNumberInstance(locale).apply {
            maximumFractionDigits = digits
            minimumFractionDigits = digits
        }.format(value)
    fun format(name: String) = if (name == "Text") this("plain") else name
}
internal val LocalStrings = staticCompositionLocalOf<Strings> { error("Missing locale") }
internal val tr: Strings @Composable get() = LocalStrings.current
internal val mac = System.getProperty("os.name").startsWith("Mac")
internal val shortcut = if (mac) "⌘" else "Ctrl+"
