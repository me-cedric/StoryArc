pluginManagement {
    repositories {
        google {
            content {
                includeGroupAndSubgroups("androidx")
                includeGroupAndSubgroups("com.android")
                includeGroupAndSubgroups("com.google")
            }
        }
        mavenCentral()
        gradlePluginPortal()
    }
}

dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {
        google {
            content {
                includeGroupAndSubgroups("androidx")
                includeGroupAndSubgroups("com.android")
                includeGroupAndSubgroups("com.google")
            }
        }
        mavenCentral()
    }
}

rootProject.name = "StoryArc"

include(":app")
include(":core:designsystem")
include(":core:model")
include(":core:format")
include(":core:playback")
include(":core:persistence")
include(":core:catalogue")
include(":core:kavita")
include(":core:komga")
include(":core:kosync")
include(":core:audiobookshelf")
include(":core:smb")
include(":core:snapshots")
include(":feature:library")
include(":feature:reader")
include(":feature:epubreader")
include(":feature:settings")
