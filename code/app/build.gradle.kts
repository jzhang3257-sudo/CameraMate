import java.net.URI
import java.security.MessageDigest
import java.util.Properties
import java.util.zip.ZipFile

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("com.google.devtools.ksp")
    id("org.jlleitschuh.gradle.ktlint")
    id("io.gitlab.arturbosch.detekt")
}
// OpenCV Android SDK for the native 360° blend (T-21). Its stitching module is only in the SDK's static libraries
// (the Maven AAR leaves it out), so the SDK is downloaded once, checked and unpacked under code/.opencv/.
val openCvVersion = "4.14.0"
val openCvSha256 = "e8cfaf2e51f2e2127a6ede91718d1ef7587f8b6e62db922816e7c33a1f1116a7"
val openCvSdk = rootProject.layout.projectDirectory.dir(".opencv/$openCvVersion")
val prepareOpenCvSdk by tasks.registering {
    description = "Downloads and unpacks the OpenCV Android SDK used by the native 360° blend."
    val target = openCvSdk.asFile
    val version = openCvVersion
    val sha256 = openCvSha256
    outputs.dir(target)
    doLast {
        if (File(target, "sdk/native/jni/OpenCVConfig.cmake").exists()) return@doLast
        val zip = File(target.parentFile, "opencv-$version-android-sdk.zip")
        target.parentFile.mkdirs()
        fun digest(file: File): String = MessageDigest.getInstance("SHA-256").let { md ->
            file.inputStream().use { input ->
                val buffer = ByteArray(1 shl 16)
                while (true) {
                    val n = input.read(buffer)
                    if (n < 0) break
                    md.update(buffer, 0, n)
                }
            }
            md.digest().joinToString("") { "%02x".format(it) }
        }
        if (!zip.exists() || digest(zip) != sha256) {
            val url = "https://github.com/opencv/opencv/releases/download/$version/opencv-$version-android-sdk.zip"
            logger.lifecycle("Downloading $url")
            val partial = File(zip.path + ".part")
            URI(url).toURL().openStream().use { input -> partial.outputStream().use { input.copyTo(it) } }
            check(digest(partial) == sha256) { "The OpenCV SDK download does not match its SHA-256." }
            zip.delete()
            check(partial.renameTo(zip)) { "Could not save the OpenCV SDK download." }
        }
        // libs/ is only checked by OpenCV's CMake files; the app links the static libraries.
        val keep = listOf("sdk/native/jni/", "sdk/native/libs/", "sdk/native/staticlibs/", "sdk/native/3rdparty/libs/")
        val staging = File(target.parentFile, "$version.part").apply { deleteRecursively() }
        ZipFile(zip).use { archive ->
            for (entry in archive.entries()) {
                val path = entry.name.substringAfter("OpenCV-android-sdk/", "")
                if (entry.isDirectory || keep.none { path.startsWith(it) }) continue
                val out = File(staging, path)
                check(out.canonicalPath.startsWith(staging.canonicalPath)) { "Unexpected path in the OpenCV SDK." }
                out.parentFile.mkdirs()
                archive.getInputStream(entry).use { input -> out.outputStream().use { input.copyTo(it) } }
            }
        }
        target.deleteRecursively()
        check(staging.renameTo(target)) { "Could not unpack the OpenCV SDK." }
    }
}
tasks.configureEach { if (name.startsWith("configureCMake")) dependsOn(prepareOpenCvSdk) }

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
        // 360° blending with OpenCV's static libraries (T-21); 16 KB page alignment for Android 15+ devices.
        externalNativeBuild {
            cmake {
                arguments += listOf(
                    "-DANDROID_STL=c++_shared",
                    "-DANDROID_SUPPORT_FLEXIBLE_PAGE_SIZES=ON",
                    "-DOpenCV_DIR=${openCvSdk.asFile.invariantSeparatorsPath}/sdk/native/jni"
                )
            }
        }
    }
    externalNativeBuild {
        cmake {
            path = file("src/main/cpp/CMakeLists.txt")
            version = "3.22.1"
        }
    }
    androidResources { noCompress += "onnx" }
    sourceSets["main"].assets.srcDir(rootProject.file("licenses"))
    // Compress the large ONNX Runtime native library in the sideloaded APK; it is extracted at install time.
    packaging {
        jniLibs { useLegacyPackaging = true }
        // JavaCPP's jars carry GraalVM native-image configuration, which Android does not use.
        resources { excludes += "META-INF/native-image/**" }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions {
        jvmTarget = "17"
        // T-33: LiteRT-LM is compiled with Kotlin 2.4 metadata; Google's AI Edge Gallery builds it with
        // Kotlin 2.2 the same way, skipping only the metadata version check.
        freeCompilerArgs += "-Xskip-metadata-version-check"
    }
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
            val falKey = providers.environmentVariable("FAL_KEY").orNull
                ?: secrets.getProperty("FAL_KEY", "").trim().trim('"', '\'')
            require(falKey.isEmpty() || falKey.matches(Regex("[A-Za-z0-9:_-]+"))) { "Invalid fal credential format" }
            buildConfigField("String", "FAL_KEY", "\"$falKey\"")
        }
        release {
            buildConfigField("String", "DEMO_API_KEY", "\"\"")
            buildConfigField("String", "FAL_KEY", "\"\"")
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
    implementation("androidx.appcompat:appcompat:1.7.0")
    // Match the GameActivity bridge compiled into Brush's android-activity dependency.
    implementation("androidx.games:games-activity:2.0.2")
    // Walk In finds camera poses in imported videos with OpenCV's SIFT and pose solvers. Same release as the 360°
    // blend's SDK above; 4.14.0 is built for 16 KB pages, including its libc++_shared.
    implementation("org.opencv:opencv:$openCvVersion")
    // FFmpeg decodes camera videos the device's decoders refuse, such as 10-bit HDR HEVC from an iPhone on the
    // emulator. Only JavaCV's frame grabber is used, so its other bindings are left out.
    val javacpp = "1.5.14"
    implementation("org.bytedeco:javacv:$javacpp") { isTransitive = false }
    implementation("org.bytedeco:javacpp:$javacpp")
    implementation("org.bytedeco:ffmpeg:8.1.2-$javacpp")
    for (platform in listOf("android-arm64", "android-x86_64")) {
        implementation("org.bytedeco:javacpp:$javacpp:$platform")
        implementation("org.bytedeco:ffmpeg:8.1.2-$javacpp:$platform")
    }
    implementation("androidx.lifecycle:lifecycle-runtime-ktx:2.9.1")
    implementation("androidx.lifecycle:lifecycle-viewmodel-ktx:2.9.1")
    implementation("androidx.room:room-runtime:$roomVersion")
    ksp("androidx.room:room-compiler:$roomVersion")
    implementation("androidx.camera:camera-camera2:1.5.3")
    implementation("androidx.camera:camera-lifecycle:1.5.3")
    implementation("androidx.camera:camera-view:1.5.3")
    // T-39: video recording in the camera and Walk In's scan mode.
    implementation("androidx.camera:camera-video:1.5.3")
    // Background 360° stitching queue that survives a closed screen and a restarted process.
    implementation("androidx.work:work-runtime-ktx:2.10.1")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.10.2")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-guava:1.10.2")
    implementation("com.squareup.okhttp3:okhttp:4.12.0")
    implementation("com.google.code.gson:gson:2.11.0")
    implementation("com.microsoft.onnxruntime:onnxruntime-android:1.30.0")
    // T-33: on-device Gemma explanation (Apache-2.0). 0.18.1 is the version Google's AI Edge Gallery ships.
    implementation("com.google.ai.edge.litertlm:litertlm-android:0.18.1")
    // GPUPixel beauty engine (Apache-2.0, arm64/armeabi-v7a). The emulator x86_64 build falls back to the CPU path.
    implementation(files("libs/gpupixel-release.aar"))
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
