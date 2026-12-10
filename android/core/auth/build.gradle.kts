// Google sign-in and app lock (Stage 1b). Stub for now.
plugins {
    alias(libs.plugins.android.library)
}

android {
    namespace = "sk.usagesync.core.auth"
    compileSdk = libs.versions.compileSdk.get().toInt()

    defaultConfig {
        minSdk = libs.versions.minSdk.get().toInt()
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}
