package com.skyrimayn

import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayOutputStream
import java.io.File
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.util.Random
import java.util.zip.GZIPOutputStream

/** Downloads, against a small web server here. */
class MjDownloadTest {
    @get:Rule val tmp = TemporaryFolder()
    private lateinit var server: ServerSocket
    private val data = ByteArray(700_000).also { Random(3).nextBytes(it) }
    private val asked = ArrayList<String>()
    private var failures = 0
    private var ranges = true
    private val base get() = "http://127.0.0.1:${server.localPort}"

    private fun reply(x: Socket, code: Int, b: ByteArray, type: String = "application/octet-stream") = x.getOutputStream().run {
        write("HTTP/1.1 $code X\r\nContent-Type: $type\r\nContent-Length: ${b.size}\r\nConnection: close\r\n\r\n".toByteArray()); write(b); flush() }
    @Before fun start() {
        server = ServerSocket(0, 50, InetAddress.getByName("127.0.0.1"))
        Thread { while (true) { val x = try { server.accept() } catch (e: Exception) { break }; x.use { runCatching { answer(it) } } } }.apply { isDaemon = true }.start()
    }
    private fun answer(x: Socket) {
        val lines = x.getInputStream().bufferedReader().let { r -> generateSequence { r.readLine()?.takeIf { it.isNotEmpty() } }.toList() }
        val p = lines[0].split(' ')[1]
        val range = lines.firstOrNull { it.startsWith("Range:", true) }?.substringAfter(':')?.trim()
        synchronized(asked) { asked += p + (range?.let { " $it" } ?: "") }
        when {
            p == "/gone" -> reply(x, 404, ByteArray(0))
            failures > 0 -> { failures--; reply(x, if (p == "/busy") 429 else 503, ByteArray(0)) }
            p.endsWith("definition.json.gz") -> reply(x, 200, ByteArrayOutputStream().also { o -> GZIPOutputStream(o).use { it.write(definition().toByteArray()) } }.toByteArray())
            "/parts/" in p -> p.substringAfterLast('/').toInt().let { reply(x, 200, data.copyOfRange(it * 300_000, minOf(data.size, (it + 1) * 300_000))) }
            range != null && ranges -> reply(x, 206, data.copyOfRange(range.removePrefix("bytes=").removeSuffix("-").toInt(), data.size))
            else -> reply(x, 200, data)
        }
    }
    @After fun stop() = server.close()
    private fun definition() = "{\"Size\":${data.size},\"Hash\":\"x\",\"Parts\":[" + (0..2).joinToString(",") { i ->
        val b = data.copyOfRange(i * 300_000, minOf(data.size, (i + 1) * 300_000)); "{\"Index\":$i,\"Offset\":${i * 300_000},\"Size\":${b.size},\"Hash\":\"${XxHash64.text(XxHash64.of(b))}\"}" } + "]}"
    private fun archive(type: String, vararg f: Pair<String, Any?>, hash: Long = XxHash64.of(data)) = MjArchive(hash, "a.7z", data.size.toLong(), MjSource(type, mapOf(*f)))
    private fun get(a: MjArchive, link: String? = null): File { val to = File(tmp.root, "a.7z"); MjDownload({ _, _, _ -> link }, pause = {}).fetch(a, to); return to }

    @Test fun plainFile() { assertArrayEquals(data, get(archive("Http", "Url" to "$base/f", "Headers" to emptyList<String>())).readBytes()); assertFalse(File(tmp.root, "a.7z.part").exists()) }
    @Test fun carriesOn() { File(tmp.root, "a.7z.part").writeBytes(data.copyOf(250_000)); assertArrayEquals(data, get(archive("Http", "Url" to "$base/f")).readBytes()); assertEquals(listOf("/f bytes=250000-"), asked) }
    @Test fun startsOverWhenTheSiteCantCarryOn() { ranges = false; File(tmp.root, "a.7z.part").writeBytes(ByteArray(1000)); assertArrayEquals(data, get(archive("Http", "Url" to "$base/f")).readBytes()) }
    @Test fun aDamagedStartIsFetchedAgain() { File(tmp.root, "a.7z.part").writeBytes(ByteArray(1000)); assertArrayEquals(data, get(archive("Http", "Url" to "$base/f")).readBytes()); assertEquals(2, asked.size) }
    @Test fun retriesAndWaits() { failures = 3; get(archive("Http", "Url" to "$base/f")); failures = 8; get(archive("Http", "Url" to "$base/busy")) }
    @Test fun wabbajackServer() { File(tmp.root, "a.7z.part").writeBytes(data.copyOf(400_000)); assertArrayEquals(data, get(archive("WabbajackCDN", "Url" to "$base/my file")).readBytes()); assertFalse(asked.any { it.endsWith("parts/0") }) }
    @Test fun nexus() {
        assertArrayEquals(data, get(archive("Nexus", "ModID" to "5", "FileID" to "6", "GameName" to "SkyrimSpecialEdition"), "$base/f").readBytes())
        try { get(archive("Nexus", "ModID" to "5", "FileID" to "6", "GameName" to "ModdingTools")); fail() } catch (e: MjDownload.ByHand) { assertEquals("https://www.nexusmods.com/site/mods/5?tab=files&file_id=6", e.page) }
    }
    @Test fun goneOrWrongGoesToThePlayer() {
        try { get(archive("Http", "Url" to "$base/gone")); fail() } catch (e: MjDownload.ByHand) { assertEquals("$base/gone", e.page) }
        try { get(archive("Manual", "Url" to "http://site/page")); fail() } catch (e: MjDownload.ByHand) { assertEquals("http://site/page", e.page) }
        try { get(archive("Http", "Url" to "$base/f", hash = 1)); fail() } catch (e: Exception) { assertTrue(e.message!!.contains("isn't the file")) }
        assertFalse(File(tmp.root, "a.7z").exists())
    }
    @Test fun names() {
        val a = MjArchive(1, "x: y?.7z", 1, MjSource("Http", emptyMap())); val b = MjArchive(2, "X: Y?.7z", 1, MjSource("Http", emptyMap()))
        assertEquals("x_ y_.7z", MjDownload.fileName(a, listOf(a))); assertEquals("1-x_ y_.7z", MjDownload.fileName(a, listOf(a, b)))
    }
}
