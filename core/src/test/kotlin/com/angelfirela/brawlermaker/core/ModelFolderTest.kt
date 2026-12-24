package com.angelfirela.brawlermaker.core

import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.File
import java.util.concurrent.Executors

/** Imports every `.glb` in the folder given with `-PtestModels` and draws them, to look at by eye. */
class ModelFolderTest {
    private val folder = File(System.getenv("BRAWLERMAKER_TEST_MODELS").orEmpty())
    private val apk = File(System.getenv("BRAWLERMAKER_TEST_APK").orEmpty())

    @Test fun `import and draw`() {
        assumeTrue("no models given", folder.isDirectory && apk.isFile)
        val pictures = ModelPictures(GameData.load(ApkGameFiles(apk)), ::decodePicture)
        val out = File("build/models").apply { mkdirs() }
        val pool = Executors.newFixedThreadPool(if (Runtime.getRuntime().maxMemory() < 500_000_000) 1 else 4)
        val work = folder.listFiles { it -> it.extension == "glb" }.orEmpty().map { file -> pool.submit {
            val start = System.nanoTime()
            val (packed, report) = CustomModel.import(file.readBytes(), ::decodePicture)
            val seconds = (System.nanoTime() - start) / 1e9
            println("${file.name} in ${"%.2f".format(seconds)} s: ${report.triangles} triangles, ${report.bones} bones, ${report.moves.mapValues { it.value ?: "-" }}\n   ${report.warnings}")
            val model = CustomModel.open(packed)
            // What a model pack needs next to the .glb: a small picture and how much the app shrank it.
            File(out, "small").apply { mkdirs() }.let { small ->
                File(small, file.nameWithoutExtension + ".png").writeBytes(pictures.sceneOf(model)!!.draw(112, 25.0).toPng())
                File(small, file.nameWithoutExtension + ".txt").writeText("${model.shrunk}")
            }
            File(out, "${file.nameWithoutExtension}.png").writeBytes(pictures.sceneOf(model)!!.draw(420, 25.0).toPng())
            // The same thing after the trip through the game's own format.
            val opened = System.nanoTime()
            val built = model.build()
            println("   built in ${"%.2f".format((System.nanoTime() - opened) / 1e9)} s")
            val scw = Model3D.of(Scw.read(built.model))
            val texture = decodePicture(built.texture)
            for (clip in built.clips) {
                val pose = Model3D.poseOf(Scw.read(clip.bytes), clip.last * 2 / 5 + 1)
                val worlds = scw.worlds(pose)
                val scene = Scene(scw.meshes.map { mesh ->
                    val (positions, normals) = scw.posed(mesh, worlds)
                    Scene.Part(positions, normals, mesh.uvs, mesh.triangles, texture, -1)
                })
                File(out, "${file.nameWithoutExtension}-${clip.move.id}.png").writeBytes(scene.draw(210, 25.0).toPng())
            }
            println("   files: ${built.model.size / 1024} KB model, ${built.texture.size / 1024} KB texture, ${built.clips.sumOf { it.bytes.size } / 1024} KB animations")
        } }
        work.forEach { it.get() }
        pool.shutdown()
    }
}
