import java.net.URI
import java.security.MessageDigest

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
    id("app.cash.paparazzi") // headless screenshots of the screens: ./gradlew :app:testDebugUnitTest, images in app/build/reports/paparazzi
}

// The rigged 3D character (issue #14, docs/CHARACTERS.md): tools/make_character.py's output, kept in the private assets repository
// (never in this one; the asset's licence forbids redistributing it). By default it is read from a checkout of that repository next
// to this one; -PauraFarm.characterDir=<dir> (or that line in ~/.gradle/gradle.properties, or AURA_FARM_CHARACTER_DIR, as the
// iPhone build reads) points elsewhere. Building the app
// without one fails: the character is how the player is drawn. Tests and screenshot tests don't need it.
val characterDir: File = ((findProperty("auraFarm.characterDir") as String?) ?: System.getenv("AURA_FARM_CHARACTER_DIR"))?.let { file(it) }
    ?: rootProject.file("../../aura-farm-assets/built/stylized-skeleton")
val characterFiles = listOf("character.glb", "rig.txt", "character.json")
val syncCharacter = tasks.register<Sync>("syncCharacter") {
    from(characterDir) { include(characterFiles) }
    into(layout.buildDirectory.dir("generated/character/character"))
}
val checkCharacter = tasks.register("checkCharacter") {
    val dir = characterDir
    doLast {
        val missing = characterFiles.filterNot { File(dir, it).isFile }
        if (missing.isNotEmpty()) throw GradleException(
            "No 3D character in $dir (missing ${missing.joinToString()}). See docs/CHARACTERS.md: with access to the private assets " +
                "repository, check it out next to this one; without it, download the free Stylized Skeleton " +
                "(https://hotstrikestudio.itch.io/free-stylized-skeleton/), convert it with tools/make_character.py, and build with " +
                "-PauraFarm.characterDir=<its output folder>.",
        )
    }
}
tasks.named("preBuild") { dependsOn(syncCharacter) }

// MediaPipe's larger pose models (issue #26): heavy is the app's detector (on the GPU; lite, committed in assets/, is the fallback),
// and a debug build carries full too, to compare on the phone. They are Google's, downloaded once into the build folder (not
// committed: 40 MB), checked against the files tested.
val poseModelsDir = layout.buildDirectory.dir("generated/poseModels")
val poseModels = mapOf( // model to (its SHA-256, the source set that carries it)
    "heavy" to ("64437af838a65d18e5ba7a0d39b465540069bc8aae8308de3e318aad31fcbc7b" to "main"),
    "full" to ("4eaa5eb7a98365221087693fcc286334cf0858e2eb6e15b506aa4a7ecdcec4ad" to "debug"),
)
val downloadPoseModels = tasks.register("downloadPoseModels") {
    val dir = poseModelsDir
    outputs.dir(dir)
    doLast {
        fun sha256(f: File) = MessageDigest.getInstance("SHA-256").digest(f.readBytes()).joinToString("") { "%02x".format(it) }
        for ((model, entry) in poseModels) {
            val (sum, set) = entry
            val f = dir.get().file("$set/pose_landmarker_$model.task").asFile
            if (f.isFile && sha256(f) == sum) continue
            f.parentFile.mkdirs()
            val url = "https://storage.googleapis.com/mediapipe-models/pose_landmarker/pose_landmarker_$model/float16/latest/pose_landmarker_$model.task"
            URI(url).toURL().openStream().use { input -> f.outputStream().use { input.copyTo(it) } }
            if (sha256(f) != sum) { f.delete(); throw GradleException("$url is not the model tested (its checksum changed): check it, then update poseModels") }
        }
    }
}
tasks.named("preBuild") { dependsOn(downloadPoseModels) }
tasks.matching { it.name.matches(Regex("(assemble|bundle|install)(Debug|Release)?")) }.configureEach { dependsOn(checkCharacter) }

// Release signing comes from the environment (CI decodes a keystore secret). Without it the release build falls back
// to the debug key, which is fine for a local build but means updates across machines need an uninstall first.
val releaseKeystore: String? = System.getenv("RELEASE_KEYSTORE_PATH")?.takeIf { it.isNotBlank() }

android {
    namespace = "com.coachchicken"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.aurafarm"
        minSdk = 26
        targetSdk = 35
        // CI passes these from the release tag: -PversionName=0.7.0 -PversionCode=700 (major*10000 + minor*100 + patch).
        // The defaults are for local builds. Keep them at or above the latest release, or Android will refuse to install
        // a local build over the released app (it will not downgrade).
        versionCode = (project.findProperty("versionCode") as String?)?.toInt() ?: 700
        versionName = (project.findProperty("versionName") as String?) ?: "0.7.0"
        // MediaPipe ships big native libs; arm64 covers every modern phone (no x86 emulator support).
        ndk { abiFilters += "arm64-v8a" }
    }

    androidResources { noCompress += "task" } // the pose model is memory-mapped
    sourceSets["main"].assets.srcDir(layout.buildDirectory.dir("generated/character")) // syncCharacter's copy, as assets/character/
    // downloadPoseModels' output: heavy, the app's pose model, and full, debug builds only. The mapped provider alone does not make
    // the build wait for the download (v0.9.0 shipped without heavy), so preBuild depends on it too (below).
    sourceSets["main"].assets.srcDir(downloadPoseModels.map { poseModelsDir.get().dir("main") })
    sourceSets["debug"].assets.srcDir(downloadPoseModels.map { poseModelsDir.get().dir("debug") })

    signingConfigs {
        if (releaseKeystore != null) {
            create("release") {
                storeFile = file(releaseKeystore)
                storePassword = System.getenv("RELEASE_KEYSTORE_PASSWORD")
                keyAlias = System.getenv("RELEASE_KEY_ALIAS")
                keyPassword = System.getenv("RELEASE_KEY_PASSWORD")
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = false // MediaPipe and CameraX use reflection; a 33 MB sideloaded APK is fine
            signingConfig = signingConfigs.getByName(if (releaseKeystore != null) "release" else "debug")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }
    buildFeatures {
        compose = true
        buildConfig = true
    }
}

dependencies {
    testImplementation("junit:junit:4.13.2")
    implementation(project(":core"))
    implementation(project(":ui")) // the shared Compose Multiplatform screens

    val composeBom = platform("androidx.compose:compose-bom:2024.12.01")
    implementation(composeBom)
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.foundation:foundation")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.activity:activity-compose:1.9.3")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.8.7")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.8.7")

    val camerax = "1.4.1"
    implementation("androidx.camera:camera-core:$camerax")
    implementation("androidx.camera:camera-camera2:$camerax")
    implementation("androidx.camera:camera-lifecycle:$camerax")
    implementation("androidx.camera:camera-view:$camerax")
    implementation("com.google.mediapipe:tasks-vision:0.10.21")
}
