plugins { id("com.android.application"); id("org.jetbrains.kotlin.android") }
android {
 namespace = "com.poolguide.app"; compileSdk = 35
 defaultConfig { applicationId = "com.poolguide.app"; minSdk = 24; targetSdk = 35; versionCode = 1; versionName = "1.0.0-test" }
 compileOptions { sourceCompatibility = JavaVersion.VERSION_17; targetCompatibility = JavaVersion.VERSION_17 }
 kotlinOptions { jvmTarget = "17" }
}
dependencies { implementation("org.opencv:opencv:4.10.0"); implementation("com.microsoft.onnxruntime:onnxruntime-android:1.20.0"); testImplementation("junit:junit:4.13.2") }
