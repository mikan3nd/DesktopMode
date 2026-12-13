plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}
android {
    namespace = "com.mikan3nd.winbrowser"
    compileSdk = 35
    defaultConfig {
        applicationId = "com.mikan3nd.winbrowser"
        minSdk = 23
        targetSdk = 35
        versionCode = 8
        versionName = "3.5"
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
