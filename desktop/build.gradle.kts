import org.jetbrains.compose.desktop.application.dsl.TargetFormat
import org.jetbrains.kotlin.gradle.dsl.JvmTarget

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

tasks.test {
    environment("BRAWLERMAKER_TEST_APK", providers.gradleProperty("testApk").orNull ?: "")
    environment("BRAWLERMAKER_TEST_V14", providers.gradleProperty("testV14").orNull ?: "")
    environment("BRAWLERMAKER_TEST_MODELS", providers.gradleProperty("testModels").orNull ?: "")
    environment("BRAWLERMAKER_TEST_PACK", providers.gradleProperty("testPack").orNull ?: "")
    maxHeapSize = "1500m"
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
