pluginManagement {
    repositories {
        google()
        mavenCentral()
        gradlePluginPortal()
    }
}

dependencyResolutionManagement {
    repositoriesMode = RepositoriesMode.FAIL_ON_PROJECT_REPOS
    repositories {
        google()
        mavenCentral()
    }
}

rootProject.name = "OFFKA"

include(":core", ":app")
if (providers.gradleProperty("wakeProbe").isPresent) {
    include(":wakeword")
    project(":wakeword").projectDir = file("experiments/wakeword")
}
