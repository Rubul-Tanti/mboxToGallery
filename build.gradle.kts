// Top-level build file where you can add configuration options common to all sub-projects/modules.
plugins {
    // AGP 8.6+ is required for full compileSdk 35 (Android 15) support.
    id("com.android.application") version "8.6.1" apply false
    // The standalone Compose Compiler Gradle plugin (org.jetbrains.kotlin.plugin.compose)
    // only exists from Kotlin 2.0.0 onward, so Kotlin must be 2.0+ here.
    id("org.jetbrains.kotlin.android") version "2.0.21" apply false
    id("org.jetbrains.kotlin.plugin.compose") version "2.0.21" apply false
}
