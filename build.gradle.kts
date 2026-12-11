plugins {
    id("com.android.application") version "9.5.3" apply false
    // AGP 9 compiles Kotlin itself; this only pins a Kotlin compiler new enough to read Kadb's
    // metadata (Kadb 2.1.5 is built with Kotlin 2.4).
    id("org.jetbrains.kotlin.android") version "2.4.21" apply false
    id("com.diffplug.spotless") version "8.12.0"
}

// Formatting: `./gradlew spotlessApply` fixes, `./gradlew spotlessCheck` verifies. Style settings are in
// .editorconfig. The vendored third_party/spake2-java keeps its upstream formatting.
spotless {
    kotlin {
        target("app/src/**/*.kt")
        ktlint("1.8.0")
    }
    kotlinGradle {
        target("*.gradle.kts", "app/*.gradle.kts")
        ktlint("1.8.0")
    }
}
