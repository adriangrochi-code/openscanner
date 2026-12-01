import java.util.Properties

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}

// Email de contacto para el User-Agent (lo piden las políticas de uso de los servicios de mapas).
// Se lee al compilar de local.properties (`nav.contactEmail`, no versionado) o de la variable de
// entorno NAV_CONTACT_EMAIL. CI no la define (artefactos públicos): su APK sale sin email.
// Nunca se escribe en un archivo del repositorio.
val navContactEmail: String = run {
    val props = Properties()
    val local = rootProject.file("local.properties")
    if (local.isFile) local.inputStream().use { props.load(it) }
    (props.getProperty("nav.contactEmail") ?: System.getenv("NAV_CONTACT_EMAIL") ?: "").trim()
}

android {
    namespace = "com.tisma.nav"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.tisma.nav"
        minSdk = 30
        targetSdk = 35
        versionCode = 2
        versionName = "0.2.0"
        // Sólo ARM de 64 bits, como :app y :kart.
        ndk { abiFilters += listOf("arm64-v8a") }
        val escaped = navContactEmail.replace("\\", "\\\\").replace("\"", "\\\"")
        buildConfigField("String", "CONTACT_EMAIL", "\"$escaped\"")
    }

    // La misma clave de firma DEBUG fija de :kart (en el repo a propósito, no es un secreto):
    // así el APK de CI se puede actualizar sin desinstalar.
    signingConfigs {
        getByName("debug") {
            storeFile = rootProject.file("kart/debug.keystore")
            storePassword = "android"
            keyAlias = "androiddebugkey"
            keyPassword = "android"
        }
    }

    buildTypes {
        debug {
            signingConfig = signingConfigs.getByName("debug")
        }
        release {
            isMinifyEnabled = false
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"))
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions {
        jvmTarget = "17"
    }
    buildFeatures {
        compose = true
        buildConfig = true
    }
}

dependencies {
    val composeBom = platform("androidx.compose:compose-bom:2024.12.01")
    implementation(composeBom)
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.ui:ui-tooling-preview")
    implementation("androidx.activity:activity-compose:1.9.3")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.8.7")
    implementation("androidx.core:core-ktx:1.15.0")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.9.0")
    // WebViewAssetLoader: sirve los assets por https://appassets.androidplatform.net (Apache-2.0).
    implementation("androidx.webkit:webkit:1.12.1")

    testImplementation("junit:junit:4.13.2")
}
