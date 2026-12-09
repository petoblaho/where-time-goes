// Google sign-in and app lock (Stage 1b). Stub for now.
plugins {
    alias(libs.plugins.android.library)
}

android {
    namespace = "sk.usagesync.core.auth"
    compileSdk = 37

    defaultConfig {
        minSdk = 29
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}
