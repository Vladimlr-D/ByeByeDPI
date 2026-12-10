pluginManagement {
    repositories {
        google()
        // Google's documented HTTPS mirror of Maven Central, CI-only.
        if (System.getenv("NETEVOLVE_CI_MAVEN_MIRROR") == "google") {
            maven { url = uri("https://maven-central.storage-download.googleapis.com/maven2/") }
        } else mavenCentral()
        gradlePluginPortal()
    }
}
dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {
        google()
        // Google's documented HTTPS mirror of Maven Central, CI-only.
        if (System.getenv("NETEVOLVE_CI_MAVEN_MIRROR") == "google") {
            maven { url = uri("https://maven-central.storage-download.googleapis.com/maven2/") }
        } else mavenCentral()
    }
}

rootProject.name = "ByeDpi"
include(":app")
