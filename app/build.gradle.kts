plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}
android {
    namespace = "com.poolguide.app"
    compileSdk = 35
    defaultConfig {
        applicationId = "com.poolguide.app"
        minSdk = 24
        targetSdk = 35
        versionCode = 2
        versionName = "0.2.0-step1"
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }
}
dependencies {
    implementation("org.opencv:opencv:4.10.0")
    testImplementation("junit:junit:4.13.2")
}
