package com.angelfirela.brawlermaker.core

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import javax.imageio.ImageIO
import kotlin.math.abs

/** Decodes pictures the way the desktop app does. */
internal fun decodePicture(bytes: ByteArray): Picture? = runCatching { ImageIO.read(ByteArrayInputStream(bytes)) }.getOrNull()
    ?.let { Picture(it.width, it.height, it.getRGB(0, 0, it.width, it.height, null, 0, it.width)) }

/** Builds small `.glb` files by hand. */
private class GlbMaker {
    private val binary = ByteArrayOutputStream()
    private val views = ArrayList<String>()
    private val accessors = ArrayList<String>()
    var extra = ""

    fun raw(bytes: ByteArray): Int {
        while (binary.size() % 4 != 0) binary.write(0)
        views += """{"buffer":0,"byteOffset":${binary.size()},"byteLength":${bytes.size}}"""
        binary.write(bytes)
        return views.size - 1
    }

    fun floats(type: String, vararg values: Double): Int {
        val data = ByteBuffer.allocate(values.size * 4).order(ByteOrder.LITTLE_ENDIAN)
        values.forEach { data.putFloat(it.toFloat()) }
        return accessor(raw(data.array()), 5126, type, values.size)
    }

    fun shorts(type: String, vararg values: Int): Int {
        val data = ByteBuffer.allocate(values.size * 2).order(ByteOrder.LITTLE_ENDIAN)
        values.forEach { data.putShort(it.toShort()) }
        return accessor(raw(data.array()), 5123, type, values.size)
    }

    private fun accessor(view: Int, kind: Int, type: String, values: Int): Int {
        val parts = mapOf("SCALAR" to 1, "VEC2" to 2, "VEC3" to 3, "VEC4" to 4, "MAT4" to 16).getValue(type)
        accessors += """{"bufferView":$view,"componentType":$kind,"type":"$type","count":${values / parts}}"""
        return accessors.size - 1
    }

    fun build(body: String): ByteArray {
        val json = """{"asset":{"version":"2.0"},$body$extra,"accessors":[${accessors.joinToString()}],"bufferViews":[${views.joinToString()}],"buffers":[{"byteLength":${binary.size()}}]}"""
        val text = json.toByteArray().let { it + ByteArray((4 - it.size % 4) % 4) { ' '.code.toByte() } }
        val data = binary.toByteArray().let { it + ByteArray((4 - it.size % 4) % 4) }
        return ByteBuffer.allocate(28 + text.size + data.size).order(ByteOrder.LITTLE_ENDIAN)
            .putInt(0x46546C67).putInt(2).putInt(28 + text.size + data.size)
            .putInt(text.size).putInt(0x4E4F534A).put(text).putInt(data.size).putInt(0x004E4942).put(data).array()
    }
}

class CustomModelTest {
    @get:Rule val folder = TemporaryFolder()

    /** A 2 x 4 x 1 sheet pair, one red picture and one plain blue part, on two bones, with an idle and a walk. */
    private fun robot(change: GlbMaker.() -> Unit = {}, animations: Boolean = true): ByteArray = GlbMaker().run {
        change()
        val front = floats("VEC3", -100.0, 0.0, 0.0, 100.0, 0.0, 0.0, 100.0, 400.0, 0.0, -100.0, 400.0, 0.0)
        val back = floats("VEC3", -100.0, 0.0, -100.0, 100.0, 0.0, -100.0, 100.0, 400.0, -100.0, -100.0, 400.0, -100.0)
        val uv = floats("VEC2", 0.0, 1.0, 1.0, 1.0, 1.0, 0.0, 0.0, 0.0)
        val joints = shorts("VEC4", 0, 0, 0, 0, 0, 0, 0, 0, 1, 0, 0, 0, 1, 0, 0, 0)
        val weights = floats("VEC4", 1.0, 0.0, 0.0, 0.0, 1.0, 0.0, 0.0, 0.0, 1.0, 0.0, 0.0, 0.0, 1.0, 0.0, 0.0, 0.0)
        val corners = shorts("SCALAR", 0, 1, 2, 0, 2, 3)
        val identity = doubleArrayOf(1.0, 0.0, 0.0, 0.0, 0.0, 1.0, 0.0, 0.0, 0.0, 0.0, 1.0, 0.0, 0.0, 0.0, 0.0, 1.0)
        val lowered = identity.copyOf().also { it[13] = -200.0 }
        val inverse = floats("MAT4", *identity, *lowered)
        val red = raw(Picture.plain(0xFFFF0000.toInt(), 32).toPng())
        val times = floats("SCALAR", 0.0, 1.0)
        val nod = floats("VEC4", 0.0, 0.0, 0.0, 1.0, 0.7071068, 0.0, 0.0, 0.7071068)
        val clip = { name: String -> """{"name":"$name","channels":[{"sampler":0,"target":{"node":1,"path":"rotation"}}],"samplers":[{"input":$times,"output":$nod}]}""" }
        build(
            """"scene":0,"scenes":[{"nodes":[0,2]}],
            "nodes":[{"name":"hips","children":[1]},{"name":"chest","translation":[0,200,0]},{"name":"mesh","mesh":0,"skin":0}],
            "skins":[{"joints":[0,1],"inverseBindMatrices":$inverse}],
            "images":[{"bufferView":$red,"mimeType":"image/png"}],"textures":[{"source":0}],
            "materials":[{"pbrMetallicRoughness":{"baseColorTexture":{"index":0}}},{"pbrMetallicRoughness":{"baseColorFactor":[0,0,1,1]}}],
            "meshes":[{"primitives":[
              {"attributes":{"POSITION":$front,"TEXCOORD_0":$uv,"JOINTS_0":$joints,"WEIGHTS_0":$weights},"indices":$corners,"material":0},
              {"attributes":{"POSITION":$back,"TEXCOORD_0":$uv,"JOINTS_0":$joints,"WEIGHTS_0":$weights},"indices":$corners,"material":1}]}]""" +
                if (animations) ""","animations":[${clip("Armature|Walking")},${clip("idle_01")},${clip("Backflip")}]""" else ""
        )
    }

    private fun assertRefused(bytes: ByteArray, words: String) {
        val error = assertThrows(BrawlerMakerException::class.java) { CustomModel.import(bytes, ::decodePicture) }
        assertTrue(error.message, error.message!!.contains(words))
    }

    @Test fun `an imported model stands on the ground at the size of a brawler`() {
        val (packed, report) = CustomModel.import(robot(), ::decodePicture)
        assertEquals(4, report.triangles)
        assertEquals(2, report.bones)
        assertEquals("Armature|Walking", report.moves[Move.WALK])
        assertEquals("idle_01", report.moves[Move.IDLE])
        assertNull(report.moves[Move.ATTACK])
        assertTrue("${report.warnings}", report.warnings.any { "Backflip" in it } && report.warnings.size == 1)

        val built = CustomModel.open(packed).build()
        val model = Scw.read(built.model)
        val mesh = model.geometries.single()
        val points = Scw.values(mesh.sources.first { it.kind == "POSITION" })
        assertEquals(8, points.size / 3)
        for (v in 0 until 8) assertEquals("weights add up", 65535, (4..7).sumOf { mesh.weights[v * 8 + it] })
        // At rest every bone cancels its own inverse up to the placement, so the feet are at 0 and the top at 11.
        val nodes = model.nodes.associateBy { it.name }
        val placed = (0 until 8).map { v ->
            val joint = mesh.joints[mesh.weights[v * 8]]
            nodes.getValue(joint.name).frames.first().matrix() * joint.inverse * Vector(points[v * 3], points[v * 3 + 1], points[v * 3 + 2])
        }
        assertEquals(0.0, placed.minOf { it.y }, 0.01)
        assertEquals(11.0, placed.maxOf { it.y }, 0.01)
        assertEquals(0.0, placed.minOf { it.x } + placed.maxOf { it.x }, 0.01)
        assertEquals(Move.entries, built.clips.map { it.move })
        built.clips.forEach { clip -> assertEquals(clip.move.name, nodes.keys - "body", Scw.read(clip.bytes).nodes.map { it.name }.toSet()) }
    }

    @Test fun `animations from the file move the right bones`() {
        val built = CustomModel.open(CustomModel.import(robot(), ::decodePicture).first).build()
        val walk = Scw.read(built.clips.first { it.move == Move.WALK }.bytes)
        val (hips, chest) = walk.nodes
        assertEquals("one second", 30, built.clips.first { it.move == Move.WALK }.last)
        val up = Vector(0.0, 1.0, 0.0)
        assertEquals("the hips stay put", 1.0, hips.frames.last().matrix().turn(up).y, 1e-3)
        assertEquals("the chest leans forward", 1.0, chest.frames.last().matrix().turn(up).z, 1e-2)
        assertEquals("halfway", 0.707, chest.frames[15].matrix().turn(up).z, 1e-2)
    }

    @Test fun `an idle that is a single pose is used`() {
        val glb = GlbMaker().run {
            val points = floats("VEC3", 0.0, 0.0, 0.0, 4.0, 0.0, 0.0, 0.0, 1.0, 0.0)
            val time = floats("SCALAR", 0.0)
            val upright = floats("VEC4", 0.0, 0.0, 0.7071068, 0.7071068)
            build(
                """"nodes":[{"name":"plank","mesh":0}],"meshes":[{"primitives":[{"attributes":{"POSITION":$points}}]}],
                "animations":[{"name":"Idle","channels":[{"sampler":0,"target":{"node":0,"path":"rotation"}}],"samplers":[{"input":$time,"output":$upright}]}]"""
            )
        }
        val (_, report) = CustomModel.import(glb, ::decodePicture)
        assertEquals("Idle", report.moves[Move.IDLE])
        assertTrue("stands up instead of lying down: ${report.warnings}", report.warnings.none { "lying down" in it })
    }

    @Test fun `every material ends up on one texture`() {
        val (packed, _) = CustomModel.import(robot(), ::decodePicture)
        val built = CustomModel.open(packed).build()
        val texture = decodePicture(built.texture)!!
        val mesh = Scw.read(built.model).geometries.single()
        val uvs = Scw.values(mesh.sources.first { it.kind == "TEXCOORD" })
        fun color(v: Int) = texture[(uvs[v * 2] * texture.width).toInt().coerceIn(0, texture.width - 1), (uvs[v * 2 + 1] * texture.height).toInt().coerceIn(0, texture.height - 1)]
        for (v in 0..3) assertEquals("front is red", 0xFFFF0000.toInt(), color(v))
        for (v in 4..7) assertEquals("back is blue", 0xFF0000FF.toInt(), color(v))
    }

    @Test fun `files that can't work are refused with a reason`() {
        val good = robot()
        assertRefused(ByteArray(50), "isn't a .glb")
        assertRefused("""{"asset":{"version":"2.0"}, "buffers":[]}""".padEnd(60).toByteArray(), ".gltf")
        assertRefused(good.copyOf(good.size / 2), "cut off")
        assertRefused(robot({ extra = ""","extensionsRequired":["KHR_draco_mesh_compression"]""" }), "Compression turned off")
        assertRefused(GlbMaker().build(""""scenes":[{"nodes":[0]}],"nodes":[{"name":"empty"}]"""), "nothing to show")
        val many = 70_000
        assertRefused(GlbMaker().run {
            val points = floats("VEC3", *DoubleArray(many * 3) { (it * 7919 % 1000) / 10.0 })
            build(""""nodes":[{"mesh":0}],"meshes":[{"primitives":[{"attributes":{"POSITION":$points}}]}]""")
        }, "too detailed")
    }

    @Test fun `a plain model without bones or animations works`() {
        val plain = GlbMaker().run {
            val points = floats("VEC3", 0.0, 0.0, 0.0, 9.0, 0.0, 0.0, 0.0, 1.0, 9.0)
            build(""""nodes":[{"mesh":0}],"meshes":[{"primitives":[{"attributes":{"POSITION":$points}}]}]""")
        }
        val (packed, report) = CustomModel.import(plain, ::decodePicture)
        assertTrue("${report.warnings}", report.warnings.any { "no textures" in it } && report.warnings.any { "lying down" in it })
        val walk = Scw.read(CustomModel.open(packed).build().clips.first { it.move == Move.WALK }.bytes)
        assertTrue("the app's own walk is used", walk.nodes.first().frames.map { it.position }.distinct().size > 5)
    }

    @Test fun `moves that are turned off stand still`() {
        val (packed, _) = CustomModel.import(robot(), ::decodePicture)
        fun poses(clip: MoveClip) = Scw.read(clip.bytes).nodes.maxOf { node -> node.frames.map { it.position to it.rotation }.distinct().size }
        val model = CustomModel.open(packed)
        val normal = model.build().clips.associateBy { it.move }
        val off = setOf(Move.WALK, Move.LOSE, Move.LOSE_LOOP)
        val changed = model.build(off).clips.associateBy { it.move }
        assertEquals("the game needs every move", Move.entries.toSet(), changed.keys)
        for (move in Move.entries) {
            if (move in off) assertEquals(move.label, 1, poses(changed.getValue(move)))
            else assertArrayEquals(move.label, normal.getValue(move).bytes, changed.getValue(move).bytes)
        }
        assertTrue(poses(normal.getValue(Move.WALK)) > 1)
    }

    @Test fun `things hidden far below the floor don't shrink the brawler`() {
        fun height(vararg hidden: Double): Double {
            val glb = GlbMaker().run {
                val body = doubleArrayOf(0.0, 0.0, 0.0, 1.0, 2.0, 0.0, 1.0, 0.0, 0.0, 0.0, 0.0, 0.0, 1.0, 2.0, 1.0, 1.0, 0.0, 1.0)
                val points = floats("VEC3", *body, *hidden)
                build(""""nodes":[{"mesh":0}],"meshes":[{"primitives":[{"attributes":{"POSITION":$points}}]}]""")
            }
            val (packed, report) = CustomModel.import(glb, ::decodePicture)
            assertEquals(hidden.isNotEmpty(), report.warnings.any { "far away" in it })
            val model = Scw.read(CustomModel.open(packed).build().model)
            val shape = Model3D.of(model)
            val points = shape.posed(shape.meshes.single(), shape.worlds()).first
            return (0 until 18 step 3).maxOf { points[it + 1] } - (0 until 18 step 3).minOf { points[it + 1] }
        }
        assertEquals(11.0, height(), 0.01)
        assertEquals(11.0, height(0.0, -90.0, 0.0, 1.0, -91.0, 0.0, 1.0, -90.0, 0.0), 0.02)
    }

    @Test fun `sharing a brawler keeps its model`() {
        val (packed, _) = CustomModel.import(robot(), ::decodePicture)
        val from = Library(folder.newFolder())
        val to = Library(folder.newFolder())
        val shared = from.toShareFile(brawler().copy(customModel = from.saveModel(packed), customModelName = "robot.glb"))
        val received = to.importShared(shared)
        assertArrayEquals(packed, to.readTexture(received.customModel!!))
        assertEquals("robot.glb", received.customModelName)
    }

    private fun brawler(): Brawler {
        val skill = Skill("a", "", "", damage = 100, range = 20, spread = 0, projectiles = 1)
        return Brawler(
            name = "Robo", description = "", title = "", rarity = Rarity.LEGENDARY, health = 3000, speed = 720, size = 116,
            model = "ShellyDefault", texture = "ShellyDefault", portrait = "ShotgunGirl", attack = skill, superSkill = skill,
        )
    }

    @Test fun `a brawler with an imported model gets everything the game needs`() {
        val apk = File(System.getenv("BRAWLERMAKER_TEST_APK").orEmpty())
        assumeTrue("no test APK given", apk.isFile)
        val files = ApkGameFiles(apk)
        val game = GameData.load(files)
        val (packed, _) = CustomModel.import(robot(), ::decodePicture)
        val changes = ModBuilder(game) { if (it == "robot") packed else null }.build(
            listOf(game.newBrawler().copy(name = "Robo", customModel = "robot"), game.newBrawler().copy(name = "Robo", customModel = "robot"))
        )
        val confs = CsvTable(changes.getValue("csv_logic/skin_confs.csv")).rows.takeLast(2)
        assertNotEquals("same names don't clash", confs[0]["Model"], confs[1]["Model"])
        val animations = CsvTable(changes.getValue("csv_client/animations.csv")).rows.associateBy { it.name }
        val shelly = game.skin(game.defaultHero.defaultSkin)!!.conf
        for (conf in confs) {
            assertTrue("sc3d/" + conf["Model"] in changes)
            for (column in shelly.columns.filter { it.endsWith("Anim") && shelly[it].isNotEmpty() }) {
                assertTrue("${conf.name} $column", "sc3d/" + animations.getValue(conf[column])["FileName"] in changes)
            }
            for (column in conf.columns.filter { it.endsWith("Anim") && conf[it].isNotEmpty() }) assertTrue(column, conf[column].startsWith("Bm_"))
        }
        for (skin in CsvTable(changes.getValue("csv_logic/skins.csv")).rows.takeLast(2)) assertTrue("sc3d/" + skin["BlueTexture"] in changes)
    }

    /** v29 has skins that are `.glb` themselves, made by the same people who wrote the game. */
    @Test fun `the game's own glb skins can be read`() {
        val apk = File(System.getenv("BRAWLERMAKER_TEST_APK").orEmpty())
        assumeTrue("no test APK given", apk.isFile)
        val files = ApkGameFiles(apk)
        val game = GameData.load(files)
        val pictures = ModelPictures(game, ::decodePicture)
        val out = File("build/skins").apply { mkdirs() }
        val drawn = game.skins.parallelStream().map { skin ->
            val picture = pictures.skin(skin, size = 96)
            if (picture != null) File(out, "${skin.id}.png").writeBytes(picture.toPng())
            skin to picture
        }.toList()
        val missing = drawn.filter { it.second == null }.map { it.first.id }
        println("skins without a picture: $missing of ${drawn.size}")
        assertEquals(emptyList<String>(), missing)
        for ((skin, picture) in drawn) {
            val covered = picture!!.pixels.count { it ushr 24 > 128 } / picture.pixels.size.toDouble()
            assertTrue("${skin.id} covers $covered", covered in 0.08..0.95)
        }
        // Shelly's eyes are a 2D clip on top of her texture.
        val shelly = game.skin(game.defaultHero.defaultSkin)!!
        val texture = Picture.fromKtx(files.read("sc3d/" + shelly.row["BlueTexture"].replace(".pvr", ".ktx"))!!, 512)!!
        val faced = Faces(files).paint(texture, shelly.conf["IdleFace"])
        val changed = texture.pixels.indices.filter { texture.pixels[it] != faced.pixels[it] }
        assertTrue("${changed.size}", changed.size > 500)
        assertTrue("only the lower left quarter", changed.all { it % texture.width < texture.width / 2 && it / texture.width >= texture.height / 2 })
        for (id in listOf(shelly.id, "MummyDefault", "PercenterDefault", "GunSlingerDefault", "MinigunDudeDefault", "CrowDefault")) {
            File(out, "../big-$id.png").writeBytes(pictures.skin(game.skin(id)!!, size = 320)!!.toPng())
        }
        val glb = drawn.map { it.first }.filter { it.modelPath.endsWith(".glb") }
        println("glb skins: ${glb.map { it.id }}")
        assertTrue(glb.isNotEmpty() && abs(glb.size) < drawn.size)
    }
}
