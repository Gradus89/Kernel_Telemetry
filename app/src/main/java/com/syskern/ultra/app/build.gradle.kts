plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

android {
    namespace = "com.syskern.ultra"
    compileSdk = 34

    defaultConfig {
        applicationId = "com.syskern.ultra"
        minSdk = 26
        targetSdk = 34
        versionCode = 1
        versionName = "4.0"
    }
}
