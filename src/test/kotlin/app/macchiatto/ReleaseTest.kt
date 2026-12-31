package app.macchiatto

import kotlinx.coroutines.*
import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.nio.file.Files
import java.nio.file.Path
import java.security.MessageDigest
import java.util.HexFormat

class ReleaseTest {
    private val payload = "portable-package".toByteArray()
    private val hash = HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(payload))
    private fun metadata(tag:String="v0.10.0") = """
        {"tag_name":"$tag","body":"Fixes","prerelease":false,"assets":[
            {"name":"Macchiatto-0.10.0.msi","size":${payload.size},"digest":"sha256:$hash"},
            {"name":"Macchiatto-0.10.0-windows-x64.zip","size":${payload.size},"digest":"sha256:$hash",
            "browser_download_url":"https://example.com/other"}]}
    """

    @Test fun selectStablePackage() {
        val zip = requireNotNull(parseRelease(metadata(),true,"0.9.9"))
        assertEquals("$releasesPage/download/v0.10.0/Macchiatto-0.10.0-windows-x64.zip", zip.url)
        assertEquals("Macchiatto-0.10.0.msi",parseRelease(metadata("0.10.0"),false,"0.9.9")?.name)
        assertNull(parseRelease(metadata(),false,"0.10.0"))
        assertNull(parseRelease(metadata(),false,"1.0.0"))
        assertNull(parseRelease(metadata().replace("false","true"),true,"0.1.0"))
        assertThrows(IllegalArgumentException::class.java) { parseRelease(metadata("../invalid"),false) }
        assertThrows(IllegalArgumentException::class.java) { parseRelease(metadata().replace(hash,"abc"),false,"0.1.0") }
    }

    @Test fun verifyAndRejectDamagedPackages(@TempDir dir:Path) {
        val zip = requireNotNull(parseRelease(metadata(),true,"0.1.0"))
        val dest = dir.resolve(zip.name)
        for (invalid in listOf(payload + 1, payload.drop(1).toByteArray(),ByteArray(payload.size))) {
            assertThrows(IllegalArgumentException::class.java) {
                saveVerified(invalid.inputStream(),zip,dest) {}
            }
            assertFalse(Files.exists(dest))
        }
        var progress = 0
        saveVerified(payload.inputStream(),zip,dest) { progress=it }
        assertEquals(100,progress)
        assertArrayEquals(payload,Files.readAllBytes(dest))
    }

    @Test fun checkAndRetry(@TempDir dir: Path) = runBlocking {
        var attempts=0
        val release = requireNotNull(parseRelease(metadata(),true,"0.1.0"))
        val archive = dir.resolve(release.name)
        val updates = Updates(this,dir.resolve("Macchiatto.exe"),{
            if (++attempts==1) error("Offline")
            release
        }) { _, progress ->
            if (++attempts==3) error("Failed")
            progress(100)
            Files.write(archive,payload)
        }
        suspend fun await(phase:UpdatePhase) {
            withTimeout(3000) { while (updates.phase != phase) delay(10) }
        }
        updates.check()
        await(UpdatePhase.Failed)
        updates.check()
        await(UpdatePhase.Available)
        updates.fetch()
        await(UpdatePhase.Available)
        assertEquals("updateFailed",updates.error)
        updates.fetch()
        await(UpdatePhase.Ready)
        assertEquals(100,updates.progress)
        updates.close()
        assertFalse(Files.exists(archive))
    }
}
