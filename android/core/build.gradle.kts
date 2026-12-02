// The rules, the maths and the file formats, shared by the Android app and (from #7) the iOS app.
// Code that needs no platform API goes in commonMain; jvmMain holds what still uses java.* while it is moved over.
plugins {
    id("org.jetbrains.kotlin.multiplatform")
}

kotlin {
    jvm()
    // iOS: built and tested on a macOS machine (CI); Kotlin 2.0 skips these targets on Linux with a warning.
    iosArm64()
    iosSimulatorArm64()

    sourceSets {
        commonMain.dependencies {
            // dates and times on every platform; api, because SessionRecord, the calendar and the reminders expose its types
            api("org.jetbrains.kotlinx:kotlinx-datetime:0.6.1")
        }
        commonTest.dependencies {
            implementation(kotlin("test"))
        }
    }
}

tasks.named<Test>("jvmTest") {
    useJUnitPlatform()
}

// `gradle :core:test` (the command in the docs and the release workflow) keeps working: it runs the JVM tests.
tasks.register("test") {
    dependsOn("jvmTest")
}
