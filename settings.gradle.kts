pluginManagement {
    repositories {
        google()
        mavenCentral()
        gradlePluginPortal()
    }
}
dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {
        google()
        mavenCentral()
    }
}
rootProject.name = "wavevideo-android"
include(
    ":app",
    ":core:model", ":core:data", ":core:playback", ":core:ui",
    ":feature:library", ":feature:player", ":feature:settings",
)
