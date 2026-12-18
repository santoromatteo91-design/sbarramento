plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
}

android {
    namespace = "com.example.sbarramento"
    compileSdk {
        version = release(37)
    }

    defaultConfig {
        applicationId = "io.github.santoromatteo91.sbarramento"
        minSdk = 24
        targetSdk = 37
        // La build automatica passa -PversionCode=<numero>: ogni APK nuovo ha un numero più alto.
        versionCode = (project.findProperty("versionCode") as String?)?.toIntOrNull() ?: 1
        versionName = "1.0"

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }

    // Chiave di firma propria dell'app (non quella "di prova" comune a tutti): ogni APK nuovo
    // si installa sopra il precedente senza perdere le impostazioni.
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
        release {
            signingConfig = signingConfigs.getByName("sbarramento")
            optimization {
                enable = true
                packageScope = setOf("androidx.**", "kotlin.**", "kotlinx.**")
            }
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_11
        targetCompatibility = JavaVersion.VERSION_11
    }
    buildFeatures {
        compose = true
    }
}

dependencies {
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.compose.material3)
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.ui.graphics)
    implementation(libs.androidx.compose.ui.tooling.preview)
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    testImplementation(libs.junit)
    androidTestImplementation(platform(libs.androidx.compose.bom))
    androidTestImplementation(libs.androidx.compose.ui.test.junit4)
    androidTestImplementation(libs.androidx.espresso.core)
    androidTestImplementation(libs.androidx.junit)
    debugImplementation(libs.androidx.compose.ui.test.manifest)
    debugImplementation(libs.androidx.compose.ui.tooling)
}