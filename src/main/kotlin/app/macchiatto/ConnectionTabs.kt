package app.macchiatto

import androidx.compose.runtime.*
import kotlinx.coroutines.CoroutineScope
import java.util.prefs.Preferences

/** Own the shared files and preferences once. Only open tabs allocate an MQTT session. */
internal class ConnectionTabs(
    private val scope: CoroutineScope, args: Array<String>,
    val saved: Workspace = Workspace(),
    val prefs: Preferences = Preferences.userRoot().node("app/macchiatto/desktop"),
    val updates: Updates = Updates(scope)
) : AutoCloseable {
    val profiles = saved.profiles.toMutableStateList()
    var language by mutableStateOf(prefs.get("language","system").takeIf { it in languages } ?: "system")
    var dark by mutableStateOf("--dark" in args || "--light" !in args && prefs.getBoolean("dark",false))
    var compact by mutableStateOf(prefs.getBoolean("compact",false))
    var primaryRgb by mutableIntStateOf(
        prefs.getInt("primaryRgb", defaultPrimary).takeIf { it in 0..0xFFFFFF } ?: defaultPrimary
    )
        private set

    fun choosePrimary(rgb: Int) {
        require(rgb in 0..0xFFFFFF)
        if (rgb == defaultPrimary) prefs.remove("primaryRgb") else prefs.putInt("primaryRgb", rgb)
        primaryRgb = rgb
    }

    private inline fun <reified T> read(key:String) = runCatching {
        Payload.JSON.fromJson(prefs.get(key,"[]"),T::class.java)
    }.getOrNull()
    val targets = mutableStateListOf<String>().apply { read<Array<String>>("targets")?.let { addAll(it) } }
    val templates = mutableStateListOf<Template>().apply {
        runCatching { Payload.JSON.fromJson(saved.readTemplates(),Array<Template>::class.java) }
            .onSuccess { if(it!=null) addAll(it) }
            .onFailure { saved.warning="templates.json · "+it.message }
    }

    val open = mutableStateListOf<Store>()
    private var visible = true
    private val lastProfileId = prefs.get("lastProfileId", "")
    var current by mutableStateOf(Store(this, scope,
        profiles.firstOrNull { it.historyId == lastProfileId } ?: profiles.firstOrNull()))
        private set
    var showPicker by mutableStateOf(false)

    init { if (current.profile != null) open.add(current) }

    fun beginOnboarding() {
        if (prefs.getBoolean("onboarded", false)) return
        if (profiles.isNotEmpty()) finishOnboarding()
        else current.dialog = "chooseLanguage"
    }

    fun nextOnboarding(locale: String?) {
        if (locale != null) preference(locale)
        current.dialog = "firstConnection"
    }

    fun finishOnboarding() {
        prefs.putBoolean("onboarded", true)
        current.dialog = ""
    }

    fun setWindowActive(value: Boolean) {
        visible = value
        current.setWindowActive(value)
    }

    private fun select(tab: Store) {
        if (current === tab) return
        current.setWindowActive(false)
        current = tab
        current.setWindowActive(visible)
    }

    fun openProfile(p: Broker.Profile) {
        showPicker = false
        val existing = open.firstOrNull { it.profile === p }
        if (existing != null) {
            select(existing)
            return
        }
        if (current.profile == null) {
            current.replaceProfile(p)
            open.add(current)
        } else {
            val tab = Store(this, scope, p)
            open.add(tab)
            select(tab)
        }
    }

    fun closeTab(tab: Store) {
        val index = open.indexOf(tab)
        if (index < 0) return
        open.removeAt(index)
        if (open.isEmpty()) {
            tab.replaceProfile(null)
        } else {
            if (current === tab) select(open[index.coerceAtMost(open.lastIndex)])
            tab.dispose()
        }
    }

    fun saveConnection(p: Broker.Profile, password: String, edit: Boolean, connect: Boolean) {
        current.dialog = ""
        if (edit) {
            val index = profiles.indexOfFirst { it === current.profile }
            if (index < 0) return
            // Compose lists use structural equality, so retain identity for unchanged records.
            val original = profiles[index]
            val edited = if (original.historyId == p.historyId) p else p.withHistoryId(original.historyId)
            if (original != edited) {
                profiles[index] = edited
                current.replaceProfile(edited)
            }
        } else {
            profiles.add(0,p)
            openProfile(p)
        }
        saveProfiles()
        if (connect) current.start(password)
    }

    fun forget() {
        val id = current.profile?.historyId ?: return
        profiles.removeAll { it === current.profile }
        saveProfiles()
        current.dialog = ""
        closeTab(current)
        saved.messages.delete(id)
    }

    fun saveProfiles() {
        saved.profiles.clear()
        saved.profiles.addAll(profiles)
        saved.save()
    }

    fun template(t: Template, delete:Boolean) {
        val next=templates.filter { it.name!=t.name } + if(delete) emptyList() else listOf(t)
        saved.saveTemplates(Payload.JSON.toJson(next))
        templates.clear();templates.addAll(next)
    }
    fun preference(key:String) {
        when(key) {
            "theme" -> { dark=!dark; prefs.putBoolean("dark",dark) }
            "layout" -> { compact=!compact; prefs.putBoolean("compact",compact) }
            else -> { require(key in languages); language=key; prefs.put("language",key) }
        }
    }

    override fun close() {
        updates.close()
        if (profiles.size > 1) current.profile?.let { runCatching { prefs.put("lastProfileId",it.historyId) } }
        if (open.isEmpty()) current.dispose() else open.forEach { it.dispose() }
        saved.close()
    }
}
