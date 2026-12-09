// The MCP tool queries over the local database, shared by the screens and relay mode. Stub for now.
plugins {
    alias(libs.plugins.android.library)
}

android {
    namespace = "sk.usagesync.core.tools"
    compileSdk = libs.versions.compileSdk.get().toInt()

    defaultConfig {
        minSdk = libs.versions.minSdk.get().toInt()
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}
