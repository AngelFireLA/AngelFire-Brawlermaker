package com.angelfirela.brawlermaker.core

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Test
import java.io.File
import java.util.zip.ZipFile
import kotlin.math.abs
import kotlin.math.sqrt

/** Checks scenery rebuilt as brawler models against the game's own files. */
class PropModelTest {
    private val apk = File(System.getenv("BRAWLERMAKER_TEST_APK").orEmpty())

    @Before fun needsTheGame() = assumeTrue("no test APK given", apk.isFile)

    private val files by lazy { ApkGameFiles(apk) }
    private val game by lazy { GameData.load(files) }
    private val props by lazy { game.skins.filter { it.isProp } }

    private fun build(skins: List<SkinOption>) = ModBuilder(game) { null }
        .build(skins.map { game.newBrawler().copy(name = it.id, model = it.id, texture = it.id) })

    @Test fun `every model in the game survives reading and writing`() {
        var checked = 0
        ZipFile(apk).use { zip ->
            for (entry in zip.entries()) if (entry.name.startsWith("assets/sc3d/") && entry.name.endsWith(".scw")) {
                val bytes = zip.getInputStream(entry).use { it.readBytes() }
                val file = Scw.read(bytes)
                assertArrayEquals(entry.name, bytes, file.toBytes())
                val meshes = file.chunks.filter { it.tag == "GEOM" }
                file.geometries.zip(meshes) { mesh, chunk -> assertArrayEquals(entry.name, chunk.data, Scw.geometryBytes(mesh)) }
                file.nodes // Fails when the layout is misread.
                checked++
            }
        }
        assertTrue("$checked", checked > 1000)
    }

    @Test fun `scenery gets everything the game needs from a brawler`() {
        println("props: " + props.joinToString { "${it.id} (${it.conf["Model"]})" })
        assertTrue(props.map { it.id }.containsAll(listOf("BallDefault", "MineCart", "Safe", "TntBox")))
        val changes = build(props)
        val skins = CsvTable(changes.getValue("csv_logic/skins.csv")).rows.associateBy { it.name }
        val confs = CsvTable(changes.getValue("csv_logic/skin_confs.csv")).rows.associateBy { it.name }
        val characters = CsvTable(changes.getValue("csv_logic/characters.csv")).rows.takeLast(props.size)
        for (row in characters) {
            val conf = confs.getValue(skins.getValue(row["DefaultSkin"])["Conf"])
            val model = Scw.read(changes.getValue("sc3d/" + conf["Model"]))
            checkBones(row.name, model)
            assertTrue(row.name, "WalkAnim" in conf.columns && conf["WalkAnim"] != conf["IdleAnim"])
        }
        assertEquals("ball_tex.pvr", skins.getValue("BallDefault2Default")["BlueTexture"])
        assertEquals("several textures must be left alone", "", skins.getValue("MineCart2Default")["BlueTexture"])
    }

    @Test fun `no model can be missing an animation`() {
        val changes = build(game.skins)
        val animations = CsvTable(changes.getValue("csv_client/animations.csv")).rows.associateBy { it.name }
        val needed = game.skin(game.defaultHero.defaultSkin)!!.conf.let { shelly -> shelly.columns.filter { it.endsWith("Anim") && shelly[it].isNotEmpty() } }
        val shipped = ZipFile(apk).use { zip -> zip.entries().asSequence().map { it.name.removePrefix("assets/") }.toHashSet() }
        for (conf in CsvTable(changes.getValue("csv_logic/skin_confs.csv")).rows.takeLast(game.skins.size)) {
            for (column in needed) {
                val animation = animations[conf[column]]
                assertNotNull("${conf.name} $column '${conf[column]}'", animation)
                val file = "sc3d/" + animation!!["FileName"]
                assertTrue("${conf.name} $column $file", file in shipped || file in changes)
            }
            val model = "sc3d/" + conf["Model"].substringBefore(':')
            assertTrue("${conf.name} $model", model in shipped || model in changes)
            if (model.endsWith(".glb")) continue
            val meshes = Scw.read(changes[model] ?: files.read(model)!!)
            assertTrue("${conf.name} has no bones", meshes.geometries.any { it.joints.isNotEmpty() })
        }
    }

    private fun checkBones(name: String, model: Scw) {
        val nodes = model.nodes.associateBy { it.name }
        val shown = model.nodes.flatMap { it.instances }
        assertTrue(name, shown.isNotEmpty() && shown.all { it.kind == "CONT" })
        assertEquals(name, shown.map { it.target }.toSet(), model.geometries.map { it.name }.toSet())
        val points = model.geometries.flatMap { mesh ->
            assertEquals(name, Scw.values(mesh.sources.first { it.kind == "POSITION" }).size / 3, mesh.weights.size / 8)
            for (joint in mesh.joints) {
                val rest = nodes.getValue(joint.name).frames.single().matrix() * joint.inverse
                rest.cells.zip(Matrix.IDENTITY.cells.toList()) { a, b -> assertEquals(name, b, a, 1e-3) }
            }
            val normals = Scw.values(mesh.sources.first { it.kind == "NORMAL" })
            for (i in normals.indices step 3) assertEquals(name, 1.0, sqrt((0..2).sumOf { normals[i + it] * normals[i + it] }), 0.02)
            Scw.values(mesh.sources.first { it.kind == "POSITION" }).toList().chunked(3)
        }
        val (x, y, z) = (0..2).map { axis -> points.minOf { it[axis] } to points.maxOf { it[axis] } }
        println("$name: x $x, y $y, z $z")
        assertEquals("$name stands on the ground", 0.0, y.first, 0.01)
        assertTrue("$name is as big as a brawler", y.second in 4.0..10.01 && x.second - x.first < 9.01 && z.second - z.first < 9.01)
        assertEquals("$name is centered", 0.0, abs(x.first + x.second) + abs(z.first + z.second), 0.05)
    }

    @Test fun `the ball rolls forwards and stays on the ground`() {
        val changes = build(listOf(game.skin("BallDefault")!!))
        val bone = Scw.read(changes.getValue("sc3d/bm_prop_brawl_ball_walk.scw")).nodes.first()
        val center = bone.frames.first().matrix() * Vector.ZERO
        for (frame in bone.frames) {
            val now = frame.matrix() * Vector.ZERO
            assertEquals(0.0, abs(now.x - center.x) + abs(now.y - center.y) + abs(now.z - center.z), 1e-3)
        }
        val top = Vector(0.0, 1.0, 0.0)
        assertTrue("the top must move forwards", bone.frames[3].matrix().turn(top).z > 0.3)
        val end = bone.frames.last().matrix().turn(top)
        assertEquals("one full turn", 1.0, end.y, 1e-3)
    }

    @Test fun `the mine cart uses its own turning wheels`() {
        val changes = build(listOf(game.skin("MineCart")!!))
        val bones = Scw.read(changes.getValue("sc3d/bm_prop_mine_cart_walk.scw")).nodes
        fun turned(i: Int) = bones[i].frames.minOf { it.matrix().turn(Vector(0.0, 1.0, 0.0)).y }
        val model = Scw.read(changes.getValue("sc3d/bm_prop_mine_cart.scw"))
        println("cart parts turn: " + model.geometries.indices.map { "%.2f".format(turned(it)) })
        assertEquals("two axles turn all the way", 2, model.geometries.indices.count { turned(it) < -0.9 })
        assertEquals("nothing else does", model.geometries.size - 2, model.geometries.indices.count { turned(it) > 0.95 })
    }
}
