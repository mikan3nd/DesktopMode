plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}
android {
    namespace = "com.example.winbrowser"
    compileSdk = 35
    defaultConfig {
        applicationId = "com.example.winbrowser"
        minSdk = 23
        targetSdk = 35
        versionCode = 3
        versionName = "3.0"
    }
    buildTypes {
        debug { isDebuggable = true }
        release { isMinifyEnabled = false }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }
}
