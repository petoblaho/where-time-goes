plugins {
    alias(libs.plugins.android.application)
}

android {
    namespace = "sk.usagesync"
    compileSdk = 37

    defaultConfig {
        applicationId = "sk.usagesync"
        minSdk = 29
        targetSdk = 35
        versionCode = 2
        versionName = "0.2-local"
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}

dependencies {
    implementation(project(":core:data"))
    implementation(libs.androidx.work.runtime.ktx)
}
