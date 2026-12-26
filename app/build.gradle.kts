val configuredOcrEndpoint = providers.gradleProperty("scribiaOcrEndpoint")
    .orElse(providers.environmentVariable("SCRIBIA_OCR_ENDPOINT"))
    .getOrElse("")
val escapedOcrEndpoint = configuredOcrEndpoint.replace("\\", "\\\\").replace("\"", "\\\"")

plugins {
    id("com.android.application")
    // AGP 9 provides Kotlin support itself; do not apply org.jetbrains.kotlin.android.
    id("org.jetbrains.kotlin.plugin.compose")
    id("com.chaquo.python")
}

android {
    namespace = "com.scribia.app"
    compileSdk = 37

    defaultConfig {
        applicationId = "com.scribia.app"
        minSdk = 29
        targetSdk = 36
        versionCode = 11
        versionName = "0.2.0-test"
        buildConfigField("String", "SCRIBIA_OCR_ENDPOINT", "\"$escapedOcrEndpoint\"")
        ndk { abiFilters += listOf("arm64-v8a") }
    }

    // All test APKs use the same private-repository QA key so Android accepts updates.
    // This key is for debug/testing only; never use it for a public production release.
    signingConfigs {
        create("scribiaTest") {
            storeFile = file("keys/scribia-debug.keystore")
            storePassword = "android"
            keyAlias = "scribia-test"
            keyPassword = "android"
        }
    }

    buildTypes {
        getByName("debug") {
            signingConfig = signingConfigs.getByName("scribiaTest")
        }
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}

kotlin {
    compilerOptions { jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17) }
}

chaquopy {
    defaultConfig {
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
    implementation("androidx.compose.ui:ui-tooling-preview")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-extended")
    implementation("androidx.lifecycle:lifecycle-runtime-ktx:2.8.7")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.8.7")
    implementation("androidx.camera:camera-camera2:1.7.0")
    implementation("androidx.camera:camera-lifecycle:1.7.0")
    implementation("androidx.camera:camera-view:1.7.0")
    implementation("androidx.exifinterface:exifinterface:1.3.7")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.9.0")
    testImplementation("junit:junit:4.13.2")
    debugImplementation("androidx.compose.ui:ui-tooling")
}
