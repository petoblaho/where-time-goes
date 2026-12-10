// The MCP tool queries (docs/tools.md) over the local database, shared by the screens and,
// later, relay mode. Typed results with unrounded milliseconds; JSON and rounding come with
// the MCP layer.
plugins {
    alias(libs.plugins.android.library)
}

android {
    namespace = "sk.usagesync.core.tools"
    compileSdk {
        version = release(libs.versions.compileSdk.get().toInt()) {
            minorApiLevel = libs.versions.compileSdkMinor.get().toInt()
        }
    }

    defaultConfig {
        minSdk = libs.versions.minSdk.get().toInt()
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}

dependencies {
    api(project(":core:data"))

    testImplementation(libs.junit)
    testImplementation(libs.kotlinx.coroutines.test)
}
