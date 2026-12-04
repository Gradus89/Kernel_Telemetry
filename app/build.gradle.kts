plugins {
alias(libs.plugins.android.application)
}


android {
namespace = "com.syskern.ultra"
project.setProperty("archivesBaseName", "KernelTelemetry")
compileSdk = 34
defaultConfig {
applicationId = "com.syskern.ultra"
minSdk = 24
targetSdk = 34
versionCode = 1
versionName = "1.0"
}
}


dependencies {
implementation("androidx.core:core-ktx:1.12.0")
}
