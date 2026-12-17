pluginManagement {
    repositories {
        // Google's Maven Central mirror first: repo.maven.apache.org rate-limits
        // shared GitHub runner IPs (HTTP 429). Same artifacts, no rate limit.
        // mavenCentral() stays as fallback. (Pattern proven in app-locker/face-swap.)
        maven { url = uri("https://maven-central.storage-download.googleapis.com/maven2") }
        google()
        mavenCentral()
        gradlePluginPortal()
    }
}
dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {
        maven { url = uri("https://maven-central.storage-download.googleapis.com/maven2") }
        google()
        mavenCentral()
    }
}
rootProject.name = "PrivateChat"
include(":app")
