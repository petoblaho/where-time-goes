// Local usage database and the usage-event collector.
plugins {
    alias(libs.plugins.android.library)
}

android {
    namespace = "sk.usagesync.core.data"
    compileSdk = 37

    defaultConfig {
        minSdk = 29
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}
