import java.util.Properties

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("com.google.devtools.ksp")
    id("org.jlleitschuh.gradle.ktlint")
    id("io.gitlab.arturbosch.detekt")
}
android {
    namespace = "edu.wisc.cameramate"
    compileSdk = 36
    defaultConfig {
        applicationId = "edu.wisc.cameramate"
        minSdk = 29
        targetSdk = 36
        versionCode = 4
        versionName = "0.4"
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        // ONNX Runtime ships native libraries per ABI; keep phones (arm64) and the emulator (x86_64).
        ndk { abiFilters += listOf("arm64-v8a", "x86_64") }
    }
    androidResources { noCompress += "onnx" }
    // Compress the large ONNX Runtime native library in the sideloaded APK; it is extracted at install time.
    packaging { jniLibs { useLegacyPackaging = true } }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }
    buildFeatures { buildConfig = true }
    buildTypes {
        debug {
            val serviceUrl = providers.gradleProperty("cameraMateDebugServiceUrl").orElse("https://openrouter.ai/api/v1/").get()
            require(serviceUrl.matches(Regex("https?://[A-Za-z0-9./:_-]+/"))) { "Invalid debug service URL" }
            buildConfigField("String", "SERVICE_URL", "\"$serviceUrl\"")
            val secrets = Properties().apply {
                val file = rootProject.file("backend/.env")
                if (file.exists()) file.inputStream().use { load(it) }
            }
            val demoKey = providers.environmentVariable("OPENROUTER_API_KEY").orNull
                ?: secrets.getProperty("OPENROUTER_API_KEY", "").trim().trim('\"', '\'')
            require(demoKey.isEmpty() || demoKey.matches(Regex("[A-Za-z0-9_-]+"))) { "Invalid demo credential format" }
            buildConfigField("String", "DEMO_API_KEY", "\"$demoKey\"")
        }
        release {
            buildConfigField("String", "DEMO_API_KEY", "\"\"")
            val serviceUrl = providers.gradleProperty("cameraMateServiceUrl").orElse("").get()
            require(serviceUrl.isEmpty() || serviceUrl.matches(Regex("https://[A-Za-z0-9./:_-]+/"))) {
                "cameraMateServiceUrl must be an HTTPS base URL ending in /"
            }
            buildConfigField("String", "SERVICE_URL", "\"$serviceUrl\"")
        }
    }
    lint { abortOnError = true }
}
dependencies {
    val roomVersion = "2.8.5"

    implementation("androidx.core:core-ktx:1.16.0")
    implementation("androidx.activity:activity-ktx:1.10.1")
    implementation("androidx.lifecycle:lifecycle-runtime-ktx:2.9.1")
    implementation("androidx.lifecycle:lifecycle-viewmodel-ktx:2.9.1")
    implementation("androidx.room:room-runtime:$roomVersion")
    ksp("androidx.room:room-compiler:$roomVersion")
    implementation("androidx.camera:camera-camera2:1.5.3")
    implementation("androidx.camera:camera-lifecycle:1.5.3")
    implementation("androidx.camera:camera-view:1.5.3")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.10.2")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-guava:1.10.2")
    implementation("com.squareup.okhttp3:okhttp:4.12.0")
    implementation("com.google.code.gson:gson:2.11.0")
    implementation("com.microsoft.onnxruntime:onnxruntime-android:1.30.0")
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.json:json:20240303")
    testImplementation("com.squareup.okhttp3:mockwebserver:4.12.0")
    testImplementation("org.jetbrains.kotlinx:kotlinx-coroutines-test:1.10.2")
    androidTestImplementation("androidx.test:runner:1.6.2")
    androidTestImplementation("androidx.test.ext:junit:1.2.1")
}
ksp {
    arg("room.schemaLocation", "$projectDir/schemas")
}
detekt {
    buildUponDefaultConfig = true
    config.setFrom(files("$rootDir/config/detekt.yml"))
}
