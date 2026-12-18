plugins {
    alias(libs.plugins.android.application)
}

// Piccola app che installa Sbarramento e mostra il motivo esatto se Android rifiuta il file.
android {
    namespace = "com.example.sbarramento.installatore"
    compileSdk {
        version = release(37)
    }

    defaultConfig {
        applicationId = "com.example.sbarramento.installatore"
        minSdk = 24
        targetSdk = 37
        versionCode = (project.findProperty("versionCode") as String?)?.toIntOrNull() ?: 1
        versionName = "1.0"
    }

    signingConfigs {
        getByName("debug") {
            storeFile = rootProject.file("debug.keystore")
            storePassword = "android"
            keyAlias = "androiddebugkey"
            keyPassword = "android"
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_11
        targetCompatibility = JavaVersion.VERSION_11
    }
}
