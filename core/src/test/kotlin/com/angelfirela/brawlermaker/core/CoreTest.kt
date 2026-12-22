package com.angelfirela.brawlermaker.core

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.net.ServerSocket
import java.util.Base64
import java.util.zip.CRC32
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import java.util.zip.ZipOutputStream
import kotlin.concurrent.thread

class CoreTest {
    @get:Rule val temp = TemporaryFolder()

    @Test fun `appending keeps the original bytes and fixes a missing final newline`() {
        val original = "Name,A,B\r\nstring,int,int\r\nx,1,\"a,b\"".toByteArray()
        val table = CsvTable(original)
        assertEquals("a,b", table.rows.single()["B"])
        table.append(table.rows.single(), mapOf("Name" to "y", "A" to "2", "Nope" to "ignored"))
        assertEquals("Name,A,B\r\nstring,int,int\r\nx,1,\"a,b\"\r\ny,2,\"a,b\"\r\n", table.toBytes().toString(Charsets.UTF_8))
    }

    @Test fun `an untouched table is returned byte for byte`() {
        val original = "\"TID\",\"EN\"\n\"string\",\"string\"\n\"T\",\"Quêtes 日本\"".toByteArray()
        assertArrayEquals(original, CsvTable(original).toBytes())
    }

    @Test fun `csv escapes survive a round trip`() {
        val cells = listOf(listOf("a\"b", "c,d", " e ", "", "ünï"), listOf("1", "2", "3", "4", "5"))
        val table = CsvTable("A,B,C,D,E\ns,s,s,s,s\n".toByteArray())
        cells.forEach(table::appendCells)
        assertEquals(cells, CsvTable(table.toBytes()).rows.map { it.cells })
    }

    @Test fun `patching keeps entries, methods and contents`() {
        val source = temp.newFile("in.zip")
        val stored = ByteArray(5000) { it.toByte() }
        ZipOutputStream(source.outputStream()).use { zip ->
            zip.putNextEntry(ZipEntry("a/keep.txt")); zip.write("keep".toByteArray()); zip.closeEntry()
            zip.putNextEntry(ZipEntry("a/change.txt")); zip.write("old".toByteArray()); zip.closeEntry()
            zip.putNextEntry(ZipEntry("s/raw.bin").apply {
                method = ZipEntry.STORED; size = 5000; crc = CRC32().apply { update(stored) }.value
            }); zip.write(stored); zip.closeEntry()
            zip.putNextEntry(ZipEntry("META-INF/CERT.SF")); zip.closeEntry()
        }
        val target = File(temp.root, "out.zip")
        val changes = mapOf("a/change.txt" to "new".toByteArray(), "s/new.bin" to stored)
        ZipPatcher.patch(source, target, changes, { it.startsWith("META-INF/") }) {}
        ZipFile(target).use { zip ->
            fun read(name: String) = zip.getInputStream(zip.getEntry(name)).use { it.readBytes() }
            assertEquals(listOf("a/keep.txt", "a/change.txt", "s/raw.bin", "s/new.bin"), zip.entries().toList().map { it.name })
            assertEquals("keep", read("a/keep.txt").decodeToString())
            assertEquals("new", read("a/change.txt").decodeToString())
            assertArrayEquals(stored, read("s/raw.bin"))
            assertArrayEquals(stored, read("s/new.bin"))
            assertEquals(ZipEntry.STORED, zip.getEntry("s/new.bin").method)
        }
    }

    @Test fun `a truncated apk is reported clearly`() {
        val file = temp.newFile("bad.apk").apply { writeBytes(ByteArray(100)) }
        assertThrows(BrawlerMakerException::class.java) { ZipPatcher.patch(file, temp.newFile(), emptyMap(), { false }) {} }
    }

    @Test fun `mediafire links are found in both page layouts`() {
        val url = "https://download123.mediafire.com/abc/def/Game.apk"
        assertEquals(url, BaseGame.directLink("""<a aria-label="Download file" href="$url" id="downloadButton">"""))
        val scrambled = Base64.getEncoder().encodeToString(url.toByteArray())
        assertEquals(url, BaseGame.directLink("""<a href="#" data-scrambled-url="$scrambled" id="downloadButton">"""))
        assertNull(BaseGame.directLink("<html>File not found</html>"))
    }

    @Test fun `a dropped download resumes instead of starting over`() {
        val content = ByteArray(300_000) { (it * 7).toByte() }
        val offsets = ArrayList<Int>()
        ServerSocket(0).use { server ->
            thread(isDaemon = true) {
                while (!server.isClosed) runCatching {
                    server.accept().use { socket ->
                        val request = generateSequence(socket.getInputStream().bufferedReader()::readLine).takeWhile(String::isNotEmpty).toList()
                        val from = request.firstNotNullOfOrNull { Regex("Range: bytes=(\\d+)-").find(it) }?.groupValues?.get(1)?.toInt() ?: 0
                        offsets += from
                        val out = socket.getOutputStream()
                        out.write("HTTP/1.1 ${if (from > 0) "206 Partial Content" else "200 OK"}\r\nContent-Type: application/zip\r\nContent-Length: ${content.size - from}\r\nConnection: close\r\n\r\n".toByteArray())
                        // Hang up after 100 kB each time.
                        out.write(content, from, minOf(100_000, content.size - from))
                        out.flush()
                    }
                }
            }
            val part = File(temp.root, "game.part")
            BaseGame.fetch("http://localhost:${server.localPort}/game", part) {}
            assertArrayEquals(content, part.readBytes())
            assertEquals(listOf(0, 100_000, 200_000), offsets)
        }
    }

    @Test fun `library saves, shares and imports with textures`() {
        val library = Library(temp.newFolder())
        val texture = library.importTexture("My Skin.PNG", byteArrayOf(1, 2, 3))
        val skill = Skill("Zap", "", "S", damage = 1, range = 2, spread = 3, projectiles = 4)
        val brawler = Brawler(
            name = "Zoé", description = "é 日本", title = "", rarity = Rarity.MYTHIC, portrait = "P", health = 1, speed = 1,
            size = 100, model = "M", texture = "M", customTexture = texture, attack = skill, superSkill = skill,
        )
        library.save(brawler)
        assertEquals(listOf(brawler), library.load())

        val copy = library.importShared(library.toShareFile(brawler))
        assertNotEquals(brawler.id, copy.id)
        assertNotEquals(brawler.customTexture, copy.customTexture)
        assertArrayEquals(byteArrayOf(1, 2, 3), library.readTexture(copy.customTexture!!))
        assertEquals(2, library.load().size)

        assertThrows(BrawlerMakerException::class.java) { library.importShared("nonsense".toByteArray()) }
        assertThrows(BrawlerMakerException::class.java) { library.importTexture("virus.exe", byteArrayOf(1)) }
        assertNull(library.readTexture("../brawlers/${brawler.id}.json"))
    }

    @Test fun `ids are readable`() {
        assertEquals("Shelly 002 Ulti Projectile", GameData.humanize("Shelly002UltiProjectile"))
        assertTrue(rangeInTiles(23) > 7.6f)
    }
}
