rootProject.name = "surf-imp"

pluginManagement {
    repositories {
        gradlePluginPortal()
        maven("https://reposilite.slne.dev/releases/") { name = "maven-public" }
    }
}

plugins {
    id("org.gradle.toolchains.foojay-resolver-convention") version "1.0.0"
    id("dev.slne.surf.api.gradle.settings") version "+"
}

include("surf-imp-api")
include("surf-imp-core")
include("surf-imp-core:surf-imp-core-client")
include("surf-imp-paper")
include("surf-imp-microservice")
