package app.macchiatto

import com.google.gson.JsonParser
import java.io.IOException
import java.io.InputStream
import java.net.URI
import java.net.HttpURLConnection
import java.nio.file.Files
import java.nio.file.Path
import java.security.MessageDigest
import java.util.HexFormat

internal const val appVersion = "1.0.0"
internal const val releasesPage = "https://github.com/rururunu/Macchiatto/releases"
private const val api = "https://api.github.com/repos/rururunu/Macchiatto/releases/latest"
private const val manifest = "$releasesPage/latest/download/latest.json"
private const val maxMetadata = 1024 * 1024

internal data class Release(val tag: String, val notes: String, val name: String, val size: Long, val sha: String) {
    val url get() = "$releasesPage/download/$tag/$name"
}

private fun version(tag: String): List<Int> {
    require(Regex("v?[0-9]{1,5}[.][0-9]{1,5}[.][0-9]{1,5}").matches(tag))
    return tag.removePrefix("v").split('.').map { it.toInt() }
}

internal fun parseRelease(json: String, portable: Boolean, current: String = appVersion): Release? {
    val data = JsonParser.parseString(json).asJsonObject
    if (data["draft"]?.asBoolean == true || data["prerelease"]?.asBoolean == true) return null
    val tag = data["tag_name"].asString
    val order = version(tag).zip(version(current)).firstOrNull { (a,b) -> a != b } ?: return null
    if (order.first < order.second) return null
    val suffix = if (portable) "-windows-x64.zip" else ".msi"
    val name = "Macchiatto-" + tag.removePrefix("v") + suffix
    val asset = data.getAsJsonArray("assets").map { it.asJsonObject }.single { it["name"].asString == name }
    val digest = asset["digest"].asString
    require(Regex("sha256:[0-9a-fA-F]{64}").matches(digest))
    val size = asset["size"].asLong
    require(size in 1..536870912L)
    val notes = data["body"]?.takeUnless { it.isJsonNull }?.asString.orEmpty().trim().take(4000)
    return Release(tag, notes, name, size, digest.substringAfter(':').lowercase())
}

// Never use a URL supplied by release text or by an arbitrary mirror.
private fun <T> github(url: String, consume: (InputStream) -> T): T {
    var uri = URI.create(url)
    repeat(5) {
        require(uri.scheme == "https" && uri.port in listOf(-1,443) && uri.userInfo == null &&
            uri.host in setOf("api.github.com","github.com","release-assets.githubusercontent.com","objects.githubusercontent.com"))
        val connection = uri.toURL().openConnection() as HttpURLConnection
        try {
            connection.instanceFollowRedirects = false
            connection.connectTimeout = 8000
            connection.readTimeout = 20000
            connection.setRequestProperty("User-Agent","Macchiatto-Desktop/$appVersion")
            when (val code = connection.responseCode) {
                200 -> return connection.inputStream.use(consume)
                301,302,303,307,308 -> uri = uri.resolve(connection.getHeaderField("Location"))
                else -> throw IOException("GitHub HTTP $code")
            }
        } finally { connection.disconnect() }
    }
    throw IOException("Too many redirects")
}

internal fun latestRelease(portable: Boolean): Release? {
    fun check(url: String) = github(url) { input ->
        val bytes = input.readNBytes(maxMetadata + 1)
        require(bytes.size <= maxMetadata)
        parseRelease(bytes.toString(Charsets.UTF_8), portable)
    }
    return try { check(api) } catch (_: Exception) { check(manifest) }
}

internal fun saveVerified(input: InputStream, release: Release, destination: Path, progress: (Int) -> Unit) {
    val digest = MessageDigest.getInstance("SHA-256")
    var received = 0L
    var last = -1
    val buffer = ByteArray(64 * 1024)
    try {
        Files.newOutputStream(destination).use { output ->
            while (true) {
                val n = input.read(buffer)
                if (n < 0) break
                received += n
                require(received <= release.size)
                digest.update(buffer, 0, n)
                output.write(buffer, 0, n)
                val percent = (received * 100 / release.size).toInt()
                if (percent != last) { last = percent; progress(percent) }
            }
        }
        require(received == release.size && HexFormat.of().formatHex(digest.digest()) == release.sha)
    } catch (e: Exception) {
        Files.deleteIfExists(destination)
        throw e
    }
}

internal fun downloadRelease(release: Release, progress: (Int) -> Unit): Path {
    val folder = Files.createTempDirectory("Macchiatto-")
    val file = folder.resolve(release.name)
    try {
        github(release.url) { saveVerified(it, release, file, progress) }
        return file
    } catch (e: Exception) {
        Files.deleteIfExists(file)
        Files.deleteIfExists(folder)
        throw e
    }
}

internal fun packagedLauncher(): Path? {
    if (!System.getProperty("os.name").startsWith("Windows") || System.getProperty("jpackage.app-version")==null)
        return null
    return ProcessHandle.current().info().command().orElse(null)?.let { Path.of(it) }
        ?.takeIf { it.fileName.toString().equals("Macchiatto.exe", true) }
}

// Launch only the bundled helper. All variable values are passed as data, outside its command text.
internal fun startInstaller(exe: Path, file: Path, release: Release, failure: String): Process {
    require(Files.size(file) == release.size && file.fileName.toString() == release.name)
    val helper = requireNotNull(Release::class.java.getResourceAsStream("/install-update.ps1"))
        .bufferedReader().use { it.readText() }
    val windows = Path.of(System.getenv("SystemRoot"), "System32")
    val builder = ProcessBuilder(windows.resolve("WindowsPowerShell/v1.0/powershell.exe").toString(),
        "-NoProfile", "-NonInteractive", "-WindowStyle", "Hidden", "-Command", helper)
    builder.directory(file.parent.toFile())
    builder.environment().apply {
        put("MACCHIATTO_FILE", file.toString())
        put("MACCHIATTO_SHA", release.sha)
        put("MACCHIATTO_EXE", exe.toString())
        put("MACCHIATTO_PID", ProcessHandle.current().pid().toString())
        put("MACCHIATTO_ERROR", failure)
        put("MACCHIATTO_VERSION", release.tag.removePrefix("v"))
    }
    builder.redirectErrorStream(true).redirectOutput(file.resolveSibling("install.log").toFile())
    return builder.start()
}
