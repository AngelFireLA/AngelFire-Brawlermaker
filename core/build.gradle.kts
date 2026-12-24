import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    alias(libs.plugins.kotlin.jvm)
    alias(libs.plugins.kotlin.serialization)
}

// Shared by the Android app, so it stays on Java 17 bytecode and APIs available from Android 8.
java {
    sourceCompatibility = JavaVersion.VERSION_17
    targetCompatibility = JavaVersion.VERSION_17
}
kotlin { compilerOptions { jvmTarget = JvmTarget.JVM_17 } }

dependencies {
    implementation(libs.xz)
    api(libs.serialization.json)
    implementation(libs.apksig)
    testImplementation(libs.junit)
}

tasks.test {
    // Tests against the real game are skipped unless this points at a v29 APK.
    environment("BRAWLERMAKER_TEST_APK", providers.gradleProperty("testApk").orNull ?: "")
    environment("BRAWLERMAKER_TEST_V14", providers.gradleProperty("testV14").orNull ?: "")
    environment("BRAWLERMAKER_TEST_MODELS", providers.gradleProperty("testModels").orNull ?: "")
    maxHeapSize = "1g"
    maxParallelForks = 3
    testLogging { events("passed", "skipped", "failed"); showStandardStreams = true }
}
