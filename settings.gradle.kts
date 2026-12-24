pluginManagement {
    repositories {
        maven("https://maven.fabricmc.net/") {
            content { includeGroupByRegex("net\\.fabricmc.*") }
        }
        gradlePluginPortal()
    }
}
rootProject.name = "mlc"

include(":mlc-core")
include(":mlc-domain")
include(":mlc-waystone")
include(":mlc-styte")
include(":mlc-bot")
include(":mlc-network")
include(":mlc-common", ":mlc-client")
