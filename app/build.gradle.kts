plugins {
    id("com.android.application")
    // AGP 9 provides Kotlin support itself; do not apply org.jetbrains.kotlin.android.
    id("org.jetbrains.kotlin.plugin.compose")
    id("com.google.devtools.ksp")
    id("com.chaquo.python")
}

val typeflowWorkerUrl = providers.gradleProperty("typeflowWorkerUrl")
    .orElse(providers.environmentVariable("TYPEFLOW_WORKER_URL"))
    .getOrElse("")
    .trim()
    .trimEnd('/')
val escapedWorkerUrl = typeflowWorkerUrl
    .replace("\\", "\\\\")
    .replace("\"", "\\\"")

// Google OAuth Web client ID. Public OAuth client identifier, not a secret.
val googleWebClientId = providers.gradleProperty("typeflowGoogleWebClientId")
    .orElse(providers.environmentVariable("TYPEFLOW_GOOGLE_WEB_CLIENT_ID"))
    .getOrElse("")
    .trim()
val escapedGoogleWebClientId = googleWebClientId
    .replace("\\", "\\\\")
    .replace("\"", "\\\"")

// Los teléfonos usan arm64-v8a. El emulador de GitHub Actions necesita x86_64: -PtypeflowAbi=x86_64
val typeflowAbi = providers.gradleProperty("typeflowAbi").getOrElse("arm64-v8a")

android {
    namespace = "com.typeflow.app"
    compileSdk = 37

    defaultConfig {
        applicationId = "com.typeflow.app"
        minSdk = 29
        targetSdk = 36
        versionCode = 20
        versionName = "1.0.0-prueba"
        buildConfigField("String", "TYPEFLOW_WORKER_URL", "\"$escapedWorkerUrl\"")
        buildConfigField("String", "TYPEFLOW_GOOGLE_WEB_CLIENT_ID", "\"$escapedGoogleWebClientId\"")
        ndk { abiFilters += typeflowAbi.split(",").map { it.trim() } }
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    testOptions { unitTests.isReturnDefaultValues = true }
}

kotlin {
    compilerOptions { jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17) }
}

ksp { arg("room.schemaLocation", "$projectDir/schemas") }

chaquopy {
    defaultConfig {
        // Usar el Python 3.12 instalado explícitamente por el workflow de CI.
        buildPython("python")
        version = "3.12"
        pip {
            install("numpy==1.26.2")
            install("Pillow==11.0.0")
        }
    }
}

dependencies {
    implementation(platform("androidx.compose:compose-bom:2026.09.00"))
    implementation("androidx.activity:activity-compose:1.10.1")
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.foundation:foundation")
    implementation("androidx.compose.animation:animation")
    implementation("androidx.compose.ui:ui-tooling-preview")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.core:core-ktx:1.15.0")
    implementation("androidx.lifecycle:lifecycle-runtime-ktx:2.8.7")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.8.7")
    implementation("androidx.room:room-runtime:2.8.5")
    implementation("androidx.room:room-ktx:2.8.5")
    ksp("androidx.room:room-compiler:2.8.5")
    implementation("androidx.camera:camera-camera2:1.7.0")
    implementation("androidx.camera:camera-lifecycle:1.7.0")
    implementation("androidx.camera:camera-view:1.7.0")
    implementation("androidx.exifinterface:exifinterface:1.3.7")
    implementation("com.google.mlkit:digital-ink-recognition:19.0.0")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.9.0")

    // Google sign-in via Android Credential Manager. The ID token will be verified by our Cloudflare API.
    implementation("androidx.credentials:credentials:1.5.0")
    implementation("androidx.credentials:credentials-play-services-auth:1.5.0")
    implementation("com.google.android.libraries.identity.googleid:googleid:1.1.1")

    debugImplementation("androidx.compose.ui:ui-tooling")

    testImplementation("junit:junit:4.13.2")
    // la clase real: en las pruebas locales la de Android solo trae métodos vacíos
    testImplementation("org.json:json:20250517")

    androidTestImplementation(platform("androidx.compose:compose-bom:2026.09.00"))
    androidTestImplementation("androidx.compose.ui:ui-test-junit4")
    androidTestImplementation("androidx.test:runner:1.7.0")
    androidTestImplementation("androidx.test:rules:1.7.0")
    androidTestImplementation("androidx.test.ext:junit:1.3.0")
    debugImplementation("androidx.compose.ui:ui-test-manifest")
}
