import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}
// Numéro de version : minutes depuis 1970 (augmente à chaque compilation, l'app s'en sert pour trouver les mises à jour).
val buildMinute = System.getenv("BUILD_CODE")?.toIntOrNull() ?: (System.currentTimeMillis() / 60000L).toInt()

android {
    namespace = "com.example.iptvtv"
    compileSdk = 34
    signingConfigs {
        // Fixed key (app/debug.keystore) so every build can be installed over the previous one.
        getByName("debug") {
            storeFile = file("debug.keystore")
            storePassword = "android"
            keyAlias = "androiddebugkey"
            keyPassword = "android"
        }
    }
    defaultConfig {
        applicationId = "com.example.iptvtv"
        minSdk = 23
        targetSdk = 34
        versionCode = buildMinute
        // Boîtiers Android TV seulement (ARM) : la bibliothèque de traduction existe aussi pour PC, inutile ici.
        ndk { abiFilters += listOf("arm64-v8a", "armeabi-v7a") }
        // Date de fabrication, affichée dans Settings > About.
        versionName = "1.0 (" + SimpleDateFormat("d MMM yyyy, HH:mm", Locale.ENGLISH).apply { timeZone = TimeZone.getTimeZone("UTC") }.format(Date(buildMinute * 60000L)) + " UTC)"
    }
    buildTypes {
        // Version "release" : beaucoup plus fluide (pas de mode débogage). Même clé que la version debug,
        // donc elle s'installe par-dessus et garde tous les réglages.
        getByName("release") {
            // R8 : code réduit et optimisé (app plus légère et plus fluide), ressources inutilisées retirées.
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            isDebuggable = false
            signingConfig = signingConfigs.getByName("debug")
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }
    buildFeatures { compose = true }
    // Tests automatiques (app/src/test) : lancés par GitHub avant chaque compilation, jamais mis dans l'app.
    testOptions {
        unitTests.isReturnDefaultValues = true
        unitTests.all {
            it.testLogging {
                events("failed")
                exceptionFormat = org.gradle.api.tasks.testing.logging.TestExceptionFormat.FULL
            }
        }
    }
    // Bibliothèques natives compressées : fichier à télécharger plus petit.
    packaging { jniLibs { useLegacyPackaging = true } }
    composeOptions { kotlinCompilerExtensionVersion = "1.5.14" }
}
dependencies {
    implementation(platform("androidx.compose:compose-bom:2024.06.00"))
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.foundation:foundation")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.activity:activity-compose:1.9.0")
    implementation("androidx.media3:media3-exoplayer:1.3.1")
    implementation("androidx.media3:media3-exoplayer-hls:1.3.1")
    implementation("androidx.media3:media3-exoplayer-dash:1.3.1")
    implementation("androidx.media3:media3-ui:1.3.1")
    implementation("io.coil-kt:coil-compose:2.6.0")
    implementation("io.coil-kt:coil-svg:2.6.0")
    // QR code de « With a phone » (3.3.3 : la dernière qui marche dès Android 6).
    implementation("com.google.zxing:core:3.3.3")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.8.1")
    // Descriptions en anglais, traduites sur l'appareil (Translate.kt).
    implementation("com.google.mlkit:translate:17.0.3")
    testImplementation("junit:junit:4.13.2")
    // Même famille de lecteur XML que celui d'Android.
    testImplementation("net.sf.kxml:kxml2:2.3.0")
}
