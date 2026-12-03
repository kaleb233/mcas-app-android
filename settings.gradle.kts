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

rootProject.name = "mcas-app-android"
include(":app", ":designsystem", ":client", ":local")

// The shared module `core` (DTOs, endpoints, rules) comes from the server repository: the git submodule `backend`,
// or a checkout next to this one (`-Pmcas.backendDir=../mcas-backend`) while working on both.
includeBuild(providers.gradleProperty("mcas.backendDir").orElse("backend").get()) {
    // A fixed name, so :client can depend on the server's tasks whichever checkout it is.
    name = "backend"
}
