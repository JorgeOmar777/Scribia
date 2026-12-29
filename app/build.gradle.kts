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

// Los teléfonos usan arm64-v8a. El emulador de GitHub Actions necesita x86_64: -PtypeflowAbi=x86_64
val typeflowAbi = providers.gradleProperty("typeflowAbi").getOrElse("arm64-v8a")

android {
    namespace = "com.typeflow.app"
    compileSdk = 37
    // uno de los que ya trae GitHub Actions: así compilar no depende de bajarlo cada vez
    ndkVersion = "29.0.14206865"

    defaultConfig {
        applicationId = "com.typeflow.app"
        minSdk = 29
        targetSdk = 36
        versionCode = 21
        versionName = "2.0.0-prueba"
        buildConfigField("String", "TYPEFLOW_WORKER_URL", "\"$escapedWorkerUrl\"")
        ndk { abiFilters += typeflowAbi.split(",").map { it.trim() } }
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        manifestPlaceholders["nombre"] = "TypeFlow"
    }

    buildTypes {
        // Las de prueba son una app aparte: se instalan junto a cualquier otra TypeFlow, sin quitarla ni tocar sus datos.
        getByName("debug") {
            applicationIdSuffix = ".prueba"
            manifestPlaceholders["nombre"] = "TypeFlow 2"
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

    // El núcleo que pinta grafito y tinta; lo comparten el motor en Python y los lienzos en Kotlin.
    externalNativeBuild { cmake { path = file("src/main/cpp/CMakeLists.txt") } }

    testOptions { unitTests.isReturnDefaultValues = true }
}

kotlin {
    compilerOptions { jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17) }
}

ksp { arg("room.schemaLocation", "$projectDir/schemas") }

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
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.9.0")
    // transcribe grabaciones en el teléfono, con un modelo que se baja una sola vez
    implementation("com.microsoft.onnxruntime:onnxruntime-android:1.32.0")
    // lee la escritura a mano en el teléfono, con un paquete por idioma que se baja una sola vez
    implementation("com.google.mlkit:digital-ink-recognition:19.0.0")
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
