plugins {
    id("com.android.library")
}

android {
    namespace = "org.boardgames.prototype.host"
    compileSdk = 36

    defaultConfig { minSdk = 24 }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}

// The libraries the shell provides to the game core. Changing this list or a version needs a new APK.
dependencies {
    api(platform("androidx.compose:compose-bom:2024.06.00"))
    api("androidx.compose.material3:material3")
    api("androidx.activity:activity-compose:1.8.2")
    api("androidx.lifecycle:lifecycle-viewmodel-ktx:2.7.0")
    api("com.journeyapps:zxing-android-embedded:4.3.0")
    api("com.google.zxing:core:3.5.2")
}
