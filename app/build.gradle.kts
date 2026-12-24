plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

android {
    namespace = "io.github.alexnegru.timetravel"
    compileSdk = 35
    buildToolsVersion = "35.0.1"

    defaultConfig {
        applicationId = "io.github.alexnegru.timetravel"
        // 26 gives the overlay window type and notification channels with no
        // compatibility code.
        minSdk = 26
        targetSdk = 35
        versionCode = 4
        versionName = "0.2.1"
        buildConfigField(
            "String", "BACKEND_URL",
            "\"${(project.findProperty("backendUrl") as String?) ?: ""}\""
        )
    }

    buildTypes {
        getByName("debug") { isMinifyEnabled = false }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }
    // No androidx, no Compose, no Play Services: platform APIs only.
    buildFeatures { buildConfig = true }
}

dependencies {
    testImplementation("junit:junit:4.13.2")
}
