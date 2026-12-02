pluginManagement {
    includeBuild("build-logic")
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

rootProject.name = "ParkApp"

include(":app")
include(":core:model", ":core:security", ":core:network", ":core:data", ":core:designsystem")
include(
    ":feature:auth", ":feature:tickets", ":feature:rides",
    ":feature:wallet", ":feature:staff", ":feature:admin",
)
