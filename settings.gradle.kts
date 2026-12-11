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
rootProject.name = "KtVolte"
include(":app")
// Kadb's SPAKE2 dependency, vendored because it is only published on JitPack.
include(":spake2")
project(":spake2").projectDir = file("third_party/spake2-java")
