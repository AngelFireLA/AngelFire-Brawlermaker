package com.angelfirela.brawlermaker.core

import com.sun.net.httpserver.HttpServer
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayOutputStream
import java.io.File
import java.net.InetSocketAddress
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class ModelPackTest {
    @get:Rule val folder = TemporaryFolder()

    private fun pack(index: String) = ByteArrayOutputStream().also { out ->
        ZipOutputStream(out).use { zip ->
            for ((name, bytes) in listOf("index.json" to index.toByteArray(), "models/lumi.glb" to byteArrayOf(1, 2), "pictures/lumi.png" to byteArrayOf(3))) {
                zip.putNextEntry(ZipEntry(name)); zip.write(bytes); zip.closeEntry()
            }
        }
    }.toByteArray()

    private val good = """{"format":1,"made":"later","models":[{"id":"lumi","name":"Lumi","size":141},{"id":"../evil","name":"No","size":1}]}"""

    private fun <T> serving(type: String, bytes: ByteArray, test: (String) -> T): T {
        val server = HttpServer.create(InetSocketAddress("localhost", 0), 0)
        server.createContext("/") { it.responseHeaders.add("Content-Type", type); it.sendResponseHeaders(200, bytes.size.toLong()); it.responseBody.use { out -> out.write(bytes) } }
        server.start()
        return try { test("http://localhost:${server.address.port}/pack") } finally { server.stop(0) }
    }

    @Test fun `the pack is downloaded and read`() {
        val target = File(folder.root, "new/pack.zip")
        val steps = ArrayList<Float>()
        val pack = serving("application/octet-stream", pack(good)) { ModelPack.download(target, it, steps::add) }
        assertEquals("odd names are left out", listOf(PackModel("lumi", "Lumi", 141)), pack.models)
        assertArrayEquals(byteArrayOf(1, 2), pack.model("lumi"))
        assertArrayEquals(byteArrayOf(3), pack.picture("lumi"))
        assertNull(pack.picture("kit"))
        assertThrows(BrawlerMakerException::class.java) { pack.model("kit") }
        assertEquals(1f, steps.last(), 0f)
    }

    @Test fun `a bad download never replaces a good one`() {
        val target = File(folder.root, "pack.zip").apply { writeBytes(pack(good)) }
        val before = target.readBytes()
        fun refused(type: String, bytes: ByteArray) = assertThrows(BrawlerMakerException::class.java) { serving(type, bytes) { ModelPack.download(target, it) {} } }.message!!
        assertTrue(refused("text/html; charset=utf-8", "<html>Too many users".toByteArray()).contains("Google Drive"))
        assertTrue(refused("application/zip", ByteArray(500)).contains("damaged"))
        assertTrue(refused("application/zip", pack("{}")).contains("damaged"))
        assertTrue(refused("application/zip", pack("""{"format":2,"models":[]}""")).contains("newer version"))
        assertArrayEquals(before, target.readBytes())
        assertFalse(File(target.path + ".part").exists())
    }
}
