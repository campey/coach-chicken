pluginManagement {
    repositories {
        // Google's mirror of Maven Central first: Maven Central itself rate-limits busy CI runners (HTTP 429).
        maven("https://maven-central.storage-download.googleapis.com/maven2/")
        google()
        mavenCentral()
        gradlePluginPortal()
    }
}
dependencyResolutionManagement {
    repositories {
        // Google's mirror of Maven Central first: Maven Central itself rate-limits busy CI runners (HTTP 429).
        maven("https://maven-central.storage-download.googleapis.com/maven2/")
        google()
        mavenCentral()
    }
}
rootProject.name = "coach-chicken"
include(":core", ":ui", ":app")
