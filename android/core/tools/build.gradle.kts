// The MCP tool queries over the local database (docs/tools.md). Stub for now.
plugins {
    alias(libs.plugins.android.library)
}

android {
    namespace = "sk.usagesync.core.tools"
    compileSdk = 37

    defaultConfig {
        minSdk = 29
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}
