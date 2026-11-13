plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

android {
    namespace = "com.tvrongo.tv"
    compileSdk = 34

    defaultConfig {
        applicationId = "com.tvrongo.tv"
        minSdk = 21
        targetSdk = 34
        versionCode = 1
        versionName = "1.0"
    }

    buildTypes {
        release {
            isMinifyEnabled = false
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_1_8
        targetCompatibility = JavaVersion.VERSION_1_8
    }

    kotlinOptions {
        jvmTarget = "1.8"
    }

    // Aplicația nu are nicio dependență externă: doar framework-ul Android.
}

dependencies {
    // În mod intenționat gol. Tot ce folosește aplicația (MediaPlayer,
    // MediaSession, HttpURLConnection, org.json, SharedPreferences,
    // AlarmManager, WebView) face parte din platforma Android.
}
