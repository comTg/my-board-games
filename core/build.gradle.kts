plugins {
    id("com.android.library")
    id("org.jetbrains.kotlin.plugin.compose")
}

android {
    namespace = "org.boardgames.prototype.core"
    compileSdk = 36

    defaultConfig { minSdk = 24 }
    buildFeatures { compose = true }
    // The core must work without a resource table of its own; pictures live in src/main/resources/art.
    androidResources { enable = false }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}

dependencies {
    // Provided by the shell at run time, so the core never carries a second copy.
    compileOnly(project(":host"))
    testImplementation(project(":host"))
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.json:json:20240303")
}
