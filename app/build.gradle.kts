plugins {
    id("com.android.application")
}

android {
    namespace = "com.vipcheats.browser"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.vipcheats.browser"
        minSdk = 24
        targetSdk = 35
        versionCode = 2
        versionName = "1.1"
    }

    buildTypes {
        release {
            isMinifyEnabled = false
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}

dependencies {
    implementation("androidx.appcompat:appcompat:1.7.0")
}
