plugins {
    id("com.android.application") version "9.0.0" apply false
    // AGP compiles Kotlin itself; this only sets the Kotlin version it uses.
    id("org.jetbrains.kotlin.android") version "2.2.20" apply false
    id("org.jetbrains.kotlin.plugin.compose") version "2.2.20" apply false
}
