import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    alias(libs.plugins.kotlin.multiplatform)
    alias(libs.plugins.android.kmp.library)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.compose)
}

kotlin {
    androidLibrary {
        namespace = "com.angelfirela.brawlermaker.ui"
        compileSdk { version = release(36) { minorApiLevel = 1 } }
        minSdk = 26
        compilerOptions { jvmTarget = JvmTarget.JVM_17 }
        androidResources { enable = true }
    }
    jvm("desktop") { compilerOptions { jvmTarget = JvmTarget.JVM_17 } }

    sourceSets {
        commonMain.dependencies {
            api(project(":core"))
            api(libs.compose.runtime)
            api(libs.compose.foundation)
            api(libs.compose.ui)
            implementation(libs.compose.resources)
            implementation(libs.coroutines.core)
        }
    }
}

compose.resources { packageOfResClass = "com.angelfirela.brawlermaker.ui.res" }
