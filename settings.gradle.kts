pluginManagement {
    repositories {
        google {
            content { includeGroupByRegex("com[.]android(\\..*)?|androidx[.].*|com[.]google[.].*") }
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
        maven("https://api.xposed.info/")
    }
}

rootProject.name = "DoubaoType_UI_Enhanced"
include(":app")
