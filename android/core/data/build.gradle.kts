// Local usage database and the usage-event collector.
plugins {
    alias(libs.plugins.android.library)
}

android {
    namespace = "sk.usagesync.core.data"
    compileSdk = libs.versions.compileSdk.get().toInt()

    defaultConfig {
        minSdk = libs.versions.minSdk.get().toInt()
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}
