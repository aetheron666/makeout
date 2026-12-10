pluginManagement {
    repositories {
        google {
            content {
                includeGroupByRegex("com\\.android.*")
                includeGroupByRegex("com\\.google.*")
                includeGroupByRegex("androidx.*")
            }
        }
        mavenCentral()
        gradlePluginPortal()
    }
}

dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {
        google()
        mavenCentral()
        // Nexconn Chat SDK (official release repository).
        maven("https://maven.nexconn.ai/repository/maven-releases/") {
            content { includeGroup("ai.nexconn.chat") }
        }
    }
}

rootProject.name = "MakeOut"
include(":app")
