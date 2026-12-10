pluginManagement {
    repositories {
        google()
        // Use the Google-hosted Central mirror only in the CI environment to avoid shared-IP 429s.
        if (System.getenv("NETEVOLVE_CI_CENTRAL_MIRROR") == "true") {
            maven { url = uri("https://maven-central.storage-download.googleapis.com/maven2/") }
        }
        mavenCentral()
        gradlePluginPortal()
    }
}
dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {
        google()
        // Use the Google-hosted Central mirror only in the CI environment to avoid shared-IP 429s.
        if (System.getenv("NETEVOLVE_CI_CENTRAL_MIRROR") == "true") {
            maven { url = uri("https://maven-central.storage-download.googleapis.com/maven2/") }
        }
        mavenCentral()
    }
}

rootProject.name = "ByeDpi"
include(":app")
