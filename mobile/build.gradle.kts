import java.util.Properties

// Release-Schlüssel aus keystore.properties (liegt nur auf dem eigenen PC, steht in .gitignore).
// Damit sind auch die Builds aus Android Studio (▶ Run) mit dem Release-Schlüssel signiert –
// Wechsel zwischen installierter Release-APK und Android Studio ohne Neuinstallation.
// Fehlt die Datei (z. B. bei anderen Entwicklern), gilt der normale Debug-Schlüssel.
val schluessel = Properties().apply {
    val datei = rootProject.file("keystore.properties")
    if (datei.exists()) datei.inputStream().use { load(it) }
}

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
}

android {
    namespace = "com.example.epiwatch.mobile"
    compileSdk {
        version = release(37)
    }

    defaultConfig {
        // Muss GENAU gleich sein wie bei der Uhr-App, sonst können Uhr und Handy nicht miteinander sprechen
        applicationId = "io.github.turgayturk.epieye"
        minSdk = 30
        targetSdk = 37
        versionCode = 13
        versionName = "0.9.12"   // bei JEDER Änderung erhöhen (Uhr und Handy gleich), versionCode +1

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }

    signingConfigs {
        if (schluessel.getProperty("storeFile") != null) {
            create("epiwatch") {
                storeFile = file(schluessel.getProperty("storeFile"))
                storePassword = schluessel.getProperty("storePassword")
                keyAlias = schluessel.getProperty("keyAlias")
                keyPassword = schluessel.getProperty("keyPassword")
            }
        }
    }

    buildTypes {
        debug {
            signingConfigs.findByName("epiwatch")?.let { signingConfig = it }
        }
        release {
            signingConfigs.findByName("epiwatch")?.let { signingConfig = it }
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
    implementation(platform(libs.compose.bom))
    implementation(libs.activity.compose)
    implementation(libs.core.ktx)
    implementation(libs.play.services.wearable)
    implementation(libs.fragment)
    implementation(libs.lifecycle.runtime.ktx)
    implementation(libs.material3)
    implementation(libs.health.connect)   // Puls/Schritte/Schlaf aus Samsung Health (Health Connect)
    implementation(libs.ui)
    implementation(libs.ui.graphics)
    implementation(libs.ui.tooling.preview)
    testImplementation(libs.junit)
    androidTestImplementation(platform(libs.compose.bom))
    androidTestImplementation(libs.espresso.core)
    androidTestImplementation(libs.ext.junit)
    androidTestImplementation(libs.ui.test.junit4)
    debugImplementation(libs.ui.test.manifest)
    debugImplementation(libs.ui.tooling)
}