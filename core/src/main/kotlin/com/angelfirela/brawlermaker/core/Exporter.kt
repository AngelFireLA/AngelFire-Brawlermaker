package com.angelfirela.brawlermaker.core

import com.android.apksig.ApkSigner
import com.android.apksig.ApkVerifier
import java.io.File
import java.security.KeyFactory
import java.security.cert.CertificateFactory
import java.security.cert.X509Certificate
import java.security.spec.PKCS8EncodedKeySpec
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import java.util.zip.ZipOutputStream

enum class ExportStage(val label: String) {
    BUILDING("Creating brawlers"),
    PACKING("Packing the game"),
    SIGNING("Signing the APK"),
    CHECKING("Checking the result"),
}

object Exporter {
    // The base game doesn't declare a minimum, and the signature formats used depend on it.
    private const val MIN_ANDROID = 19
    private const val MANIFEST = "AndroidManifest.xml"
    private const val CRASH_LOG = "com.angelfirela.brawlermaker.game.CrashLog"
    private val SIGNATURE_FILE = Regex("META-INF/(MANIFEST\\.MF|[^/]+\\.(SF|RSA|DSA|EC))", RegexOption.IGNORE_CASE)

    /** Creates a signed, installable [output] from [base]. A failed export never leaves an [output] behind. */
    fun exportApk(
        base: File,
        brawlers: List<Brawler>,
        readTexture: (String) -> ByteArray?,
        output: File,
        onProgress: (ExportStage, Float?) -> Unit = { _, _ -> },
    ) {
        onProgress(ExportStage.BUILDING, null)
        val changes = ModBuilder(GameData.load(ApkGameFiles(base)), readTexture).build(brawlers)
            .mapKeys { "assets/${it.key}" } + crashLog(base)

        output.absoluteFile.parentFile.mkdirs()
        val folder = output.absoluteFile.parentFile
        if (folder.usableSpace in 1 until base.length() * 2 + 50_000_000) {
            throw BrawlerMakerException("Not enough free space. Exporting needs about ${base.length() * 2 / 1_000_000 + 50} MB.")
        }
        val unsigned = File(folder, output.name + ".unsigned")
        val signed = File(folder, output.name + ".part")
        try {
            ZipPatcher.patch(base, unsigned, changes, SIGNATURE_FILE::matches) { onProgress(ExportStage.PACKING, it) }
            onProgress(ExportStage.SIGNING, null)
            sign(unsigned, signed)
            unsigned.delete()
            onProgress(ExportStage.CHECKING, null)
            verify(signed)
            output.delete()
            if (!signed.renameTo(output)) {
                throw BrawlerMakerException("Couldn't write ${output.name}. Is it open in another program?")
            }
        } finally {
            unsigned.delete()
            signed.delete()
        }
    }

    /** Writes only the changed files, laid out like the game's `assets` folder, for people who mod by hand. */
    fun exportFiles(files: GameFiles, brawlers: List<Brawler>, readTexture: (String) -> ByteArray?, output: File) {
        val changes = ModBuilder(GameData.load(files), readTexture).build(brawlers)
        ZipOutputStream(output.outputStream().buffered()).use { zip ->
            for ((path, bytes) in changes) {
                zip.putNextEntry(ZipEntry("assets/$path"))
                zip.write(bytes)
                zip.closeEntry()
            }
        }
    }

    /** What makes the game save a log after a crash (see `gamelog`), or nothing for a game that can't have it. */
    internal fun crashLog(base: File): Map<String, ByteArray> = try {
        ZipFile(base).use { zip ->
            val manifest = BinaryManifest(zip.getInputStream(zip.getEntry(MANIFEST)).use { it.readBytes() })
            if (CRASH_LOG in manifest) return emptyMap() // The base is a game that Brawler Maker built.
            manifest.addProvider(CRASH_LOG, manifest.packageName + ".brawlermaker.crashlog")
            val code = generateSequence(2) { it + 1 }.map { "classes$it.dex" }.first { zip.getEntry(it) == null }
            mapOf(MANIFEST to manifest.toBytes(), code to resource("/game/crashlog.bin"))
        }
    } catch (_: RuntimeException) {
        emptyMap()
    }

    /**
     * Signs with the well-known public debug key that v2 used through uber-apk-signer. Keeping it means a
     * new export installs straight over an older one, whether it came from the PC or the phone.
     */
    private fun sign(input: File, output: File) {
        val key = KeyFactory.getInstance("RSA").generatePrivate(PKCS8EncodedKeySpec(resource("/signing/debug.pk8")))
        val certificate = CertificateFactory.getInstance("X.509")
            .generateCertificate(resource("/signing/debug.x509.der").inputStream()) as X509Certificate
        val signer = ApkSigner.SignerConfig.Builder("ANDROIDD", key, listOf(certificate)).build()
        ApkSigner.Builder(listOf(signer))
            .setInputApk(input)
            .setOutputApk(output)
            .setMinSdkVersion(MIN_ANDROID)
            .setV1SigningEnabled(true)
            .setV2SigningEnabled(true)
            .setV3SigningEnabled(true)
            .setV4SigningEnabled(false)
            .setCreatedBy("AngelFire's Brawler Maker")
            .build()
            .sign()
    }

    /** Checks what modern Android checks. v1 is only used before Android 7 and is slow to verify. */
    private fun verify(apk: File) {
        val result = ApkVerifier.Builder(apk).setMinCheckedPlatformVersion(28).build().verify()
        if (!result.isVerified) {
            throw BrawlerMakerException("The signed APK didn't pass verification: ${result.errors.firstOrNull() ?: "unknown error"}")
        }
    }

    private fun resource(name: String): ByteArray =
        checkNotNull(Exporter::class.java.getResourceAsStream(name)) { "Missing resource $name" }
            .use { it.readBytes() }
}
