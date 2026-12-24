plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.plugin.compose")
}

android {
    namespace = "com.claha.grillme"
    // Keep the SDK, build-tools and NDK versions in step with flake.nix.
    compileSdk = 37
    buildToolsVersion = "37.0.0"
    ndkVersion = "27.2.12479018"

    defaultConfig {
        applicationId = "com.claha.grillme"
        minSdk = 24
        targetSdk = 37
        versionCode = 1
        versionName = "0.1.0"
    }

    // CI signs with a fixed development key so new builds install over old ones.
    // Without these variables, Gradle uses the local debug key.
    System.getenv("DEV_KEYSTORE_FILE")?.let { keystore ->
        signingConfigs.getByName("debug") {
            storeFile = file(keystore)
            storePassword = System.getenv("DEV_KEYSTORE_PASSWORD")
            keyAlias = "grillme-dev"
            keyPassword = System.getenv("DEV_KEYSTORE_PASSWORD")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_21
        targetCompatibility = JavaVersion.VERSION_21
    }
    kotlin {
        jvmToolchain(21)
    }
    buildFeatures {
        compose = true
    }
}

dependencies {
    implementation(platform("androidx.compose:compose-bom:2025.09.00"))
    implementation("androidx.activity:activity-compose:1.11.0")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.ui:ui")
}
