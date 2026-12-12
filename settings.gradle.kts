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

rootProject.name = "Sendo"

include(
    ":app",
    ":core:session",
    ":core:network",
    ":core:server",
    ":core:qr",
    ":core:data",
    ":core:chat",
)
