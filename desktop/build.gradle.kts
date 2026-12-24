import org.jetbrains.compose.desktop.application.dsl.TargetFormat
import org.jetbrains.kotlin.gradle.dsl.JvmTarget
import org.jetbrains.kotlin.gradle.plugin.KotlinPlatformType

plugins {
    alias(libs.plugins.kotlin.jvm)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.compose)
}

java {
    sourceCompatibility = JavaVersion.VERSION_17
    targetCompatibility = JavaVersion.VERSION_17
}
kotlin { compilerOptions { jvmTarget = JvmTarget.JVM_17 } }

dependencies {
    implementation(project(":ui"))
    implementation(compose.desktop.currentOs)
    implementation(libs.coroutines.swing)
    testImplementation(libs.junit)
}

// Everything the app needs on Linux. Unlike the installers, this can be packed on any computer.
val linuxClasspath by configurations.creating {
    isCanBeConsumed = false
    val usual = configurations.runtimeClasspath.get().attributes
    attributes {
        attribute(Usage.USAGE_ATTRIBUTE, objects.named(Usage.JAVA_RUNTIME))
        attribute(KotlinPlatformType.attribute, usual.getAttribute(KotlinPlatformType.attribute) ?: KotlinPlatformType.jvm)
    }
}
dependencies {
    linuxClasspath(project(":ui"))
    linuxClasspath(compose.desktop.linux_x64)
    linuxClasspath(libs.coroutines.swing)
}
val linuxScript by tasks.registering {
    val source = file("linux/brawler-maker.sh")
    val result = layout.buildDirectory.file("linux-script/brawler-maker.sh")
    val version = libs.versions.app.get()
    inputs.file(source)
    inputs.property("version", version)
    outputs.file(result)
    // Linux doesn't start scripts with Windows line endings, which Git and Gradle's own filters can add.
    doLast { result.get().asFile.writeText(source.readText().replace("\r\n", "\n").replace("@version@", version)) }
}
tasks.register<Tar>("packageLinux") {
    group = "distribution"
    description = "Packs the app for Linux. It needs Java 17 or newer there."
    archiveFileName = "BrawlerMaker-${libs.versions.app.get()}-linux.tar.gz"
    destinationDirectory = layout.buildDirectory.dir("linux")
    compression = Compression.GZIP
    into("BrawlerMaker")
    from(linuxScript) { filePermissions { unix("755") } }
    from("src/main/resources/icon.png")
    from(tasks.jar) { into("lib") }
    from(linuxClasspath) { into("lib") }
}

tasks.test {
    environment("BRAWLERMAKER_TEST_APK", providers.gradleProperty("testApk").orNull ?: "")
    environment("BRAWLERMAKER_TEST_V14", providers.gradleProperty("testV14").orNull ?: "")
    environment("BRAWLERMAKER_TEST_MODELS", providers.gradleProperty("testModels").orNull ?: "")
    environment("BRAWLERMAKER_TEST_PACK", providers.gradleProperty("testPack").orNull ?: "")
    maxHeapSize = "1500m"
    maxParallelForks = 3
    testLogging { events("passed", "skipped", "failed") }
}

compose.desktop {
    application {
        mainClass = "com.angelfirela.brawlermaker.desktop.MainKt"
        jvmArgs += listOf("-Xmx1g", "-Dbrawlermaker.version=${libs.versions.app.get()}")
        buildTypes.release.proguard.isEnabled = false
        nativeDistributions {
            targetFormats(TargetFormat.Msi)
            packageName = "Brawler Maker"
            packageVersion = libs.versions.app.get()
            description = "Create your own Brawl Stars brawlers"
            vendor = "AngelFire"
            modules("jdk.crypto.ec") // HTTPS to MediaFire
            windows {
                iconFile = project.file("icons/icon.ico")
                menu = true
                shortcut = true
                perUserInstall = true
                // Lets a newer installer replace an older one. Must never change.
                upgradeUuid = "7c1b0c3e-5f1d-4a86-9a53-2d1f6b8e9a40"
            }
        }
    }
}
