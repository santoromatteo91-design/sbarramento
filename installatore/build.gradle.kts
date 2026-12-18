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
        applicationId = "io.github.santoromatteo91.sbarramento.installatore"
        minSdk = 24
        targetSdk = 37
        versionCode = (project.findProperty("versionCode") as String?)?.toIntOrNull() ?: 1
        versionName = "1.0"
    }

    signingConfigs {
        create("sbarramento") {
            storeFile = rootProject.file("sbarramento.keystore")
            storePassword = "sbarramento-firma"
            keyAlias = "sbarramento"
            keyPassword = "sbarramento-firma"
        }
    }

    buildTypes {
        debug {
            signingConfig = signingConfigs.getByName("sbarramento")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_11
        targetCompatibility = JavaVersion.VERSION_11
    }
}
