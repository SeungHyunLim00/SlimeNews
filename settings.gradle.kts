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
plugins {
    id("org.gradle.toolchains.foojay-resolver-convention") version "1.0.0"
}
dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {
        google()
        mavenCentral()
        // 한국어 형태소 분석기 KOMORAN 은 JitPack 에만 있다 (그 라이브러리만 받도록 제한)
        maven("https://jitpack.io") {
            content {
                includeGroup("com.github.shin285")
                includeGroup("com.github.shineware")
            }
        }
    }
}

rootProject.name = "My Application"
include(":app")
 