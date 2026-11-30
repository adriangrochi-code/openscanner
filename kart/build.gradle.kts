plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}

android {
    namespace = "com.tisma.kart"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.tisma.kart"
        minSdk = 30
        targetSdk = 35
        versionCode = 1
        versionName = "0.1.0"
        // Sólo ARM de 64 bits (todos los móviles actuales), como en :app.
        ndk { abiFilters += listOf("arm64-v8a") }
    }

    // Clave de firma DEBUG fija, en el repo a propósito: sólo de depuración, NO es un secreto
    // (contraseña "android", como la de cualquier SDK). Sin ella cada máquina de CI firma con su
    // propia clave y actualizar el APK obliga a desinstalar, lo que borra las sesiones grabadas.
    signingConfigs {
        getByName("debug") {
            storeFile = file("debug.keystore")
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
    }
}

// Las pruebas reutilizan el simulador de :ins (KartSim.kt) sin duplicarlo: se copia al compilar.
val copyKartSim by tasks.registering(Copy::class) {
    from(rootProject.file("ins/src/test/kotlin/com/tisma/scanner/ins/KartSim.kt"))
    into(layout.buildDirectory.dir("generated/kartSim/com/tisma/scanner/ins"))
}

android.sourceSets.getByName("test").java.srcDir(layout.buildDirectory.dir("generated/kartSim"))
tasks.configureEach {
    if (name.startsWith("compile") && name.endsWith("UnitTestKotlin")) dependsOn(copyKartSim)
}

dependencies {
    val composeBom = platform("androidx.compose:compose-bom:2024.12.01")
    implementation(composeBom)
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.ui:ui-tooling-preview")
    implementation("androidx.activity:activity-compose:1.9.3")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.8.7")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.8.7")
    implementation("androidx.core:core-ktx:1.15.0")
    implementation(project(":ins"))
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.9.0")
    // Grabación de video y vista previa (Apache-2.0).
    val camerax = "1.4.1"
    implementation("androidx.camera:camera-core:$camerax")
    implementation("androidx.camera:camera-camera2:$camerax")
    implementation("androidx.camera:camera-lifecycle:$camerax")
    implementation("androidx.camera:camera-video:$camerax")
    implementation("androidx.camera:camera-view:$camerax")

    testImplementation("junit:junit:4.13.2")
    // Robolectric y Roborazzi (isIncludeAndroidResources, robolectric.graphicsMode) vuelven con las pruebas de pantalla de la Tarea 5.
    testImplementation("androidx.compose.ui:ui-test-junit4")
    debugImplementation("androidx.compose.ui:ui-test-manifest")
}
