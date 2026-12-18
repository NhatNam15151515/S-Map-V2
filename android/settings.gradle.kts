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
        maven(url = "https://jitpack.io")
    }
}

rootProject.name = "SMap"
include(":app")
include(":core:designsystem")
include(":core:domain")
include(":core:database")
include(":core:data")
include(":core:routing")
include(":core:navigation")
include(":core:location")
include(":core:location-dev")
include(":core:ai")
include(":core:sync")

val uiFeatureModules = listOf(
    ":feature:map",
    ":feature:search",
    ":feature:routing",
    ":feature:navigation",
    ":feature:contribution",
    ":feature:activity",
    ":feature:settings",
)
uiFeatureModules.forEach { module -> include(module) }

val delegatedCoreModules = listOf(":core:common", ":core:network", ":core:data")
delegatedCoreModules.forEach { module ->
    val modulePath = module.removePrefix(":").replace(":", "/")
    val moduleDirectory = file(modulePath)
    if (moduleDirectory.resolve("build.gradle.kts").exists() || moduleDirectory.resolve("build.gradle").exists()) {
        include(module)
    }
}
