plugins {
    id("com.android.application") version "8.7.3"
    id("org.jetbrains.kotlin.android") version "2.0.21"
}
android {
    namespace = "com.musk.clone"
    compileSdk = 35
    defaultConfig { applicationId = "com.musk.clone"; minSdk = 28; targetSdk = 34; versionCode = 8; versionName = "1.6.1" }
    signingConfigs { getByName("debug") { storeFile = file("debug.keystore") } }
    compileOptions { sourceCompatibility = JavaVersion.VERSION_17; targetCompatibility = JavaVersion.VERSION_17 }
    kotlinOptions { jvmTarget = "17" }
}
dependencies { implementation("androidx.core:core:1.15.0") }
