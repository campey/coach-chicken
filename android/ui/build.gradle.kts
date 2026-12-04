import org.jetbrains.kotlin.gradle.dsl.JvmTarget

// The shared UI: Compose Multiplatform screens, used by the Android app (android/app) and the iOS app (ios/).
// Anything platform-specific (camera, sensors, sharing, orientation) is passed in or is an expect/actual here.
plugins {
    id("org.jetbrains.kotlin.multiplatform")
    id("com.android.library")
    id("org.jetbrains.kotlin.plugin.compose")
    id("org.jetbrains.compose")
}

kotlin {
    androidTarget {
        compilerOptions { jvmTarget.set(JvmTarget.JVM_17) }
    }
    // The iOS app links this as one static framework.
    listOf(iosArm64(), iosSimulatorArm64()).forEach { target ->
        target.binaries.framework {
            baseName = "AuraFarmUI"
            isStatic = true
        }
    }

    sourceSets {
        // iOS code talks to UIKit, Foundation and AVFoundation through Kotlin/Native interop, which is marked experimental
        matching { it.name.startsWith("ios") }.configureEach {
            languageSettings.optIn("kotlinx.cinterop.ExperimentalForeignApi")
            languageSettings.optIn("kotlinx.cinterop.BetaInteropApi")
        }
        commonMain.dependencies {
            api(project(":core"))
            implementation(compose.runtime)
            implementation(compose.foundation)
            implementation(compose.material3)
            implementation(compose.ui)
            implementation("org.jetbrains.kotlinx:kotlinx-coroutines-core:1.9.0")
        }
        commonTest.dependencies {
            implementation(kotlin("test"))
        }
        androidMain.dependencies {
            // the rigged 3D character (issue #14, docs/CHARACTERS.md): Filament and its glTF loader. 1.75.1 is the newest that
            // fits this build: from 1.76.1 they need compileSdk 37 and Kotlin 2.4's stdlib
            implementation("com.google.android.filament:filament-android:1.75.1")
            implementation("com.google.android.filament:gltfio-android:1.75.1")
            implementation("androidx.activity:activity-compose:1.9.3")
            implementation("androidx.core:core-ktx:1.15.0")
        }
    }
}

android {
    namespace = "com.coachchicken.ui"
    compileSdk = 35
    defaultConfig { minSdk = 26 }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}

// The shared UI uses no Compose resources (the chicken is generated code, ChickenArt.kt), and the task that copies them into
// the iOS app fails when Xcode runs the Gradle build ("no value available"); there is nothing to copy, so it is off.
tasks.matching { it.name.startsWith("syncComposeResourcesFor") }.configureEach { enabled = false }
