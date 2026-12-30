import java.io.File
import java.net.URI
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.security.MessageDigest

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.jetbrains.kotlin.android)
}

android {
    namespace = "com.mobilerun.portal"
    compileSdk = 34

    defaultConfig {
        applicationId = "com.khayom.missminutes"
        // Optional single-ABI build for the owner's ARM64 Samsung phone.
        if (project.findProperty("personalArm64") == "true") {
            ndk { abiFilters += "arm64-v8a" }
        }
        minSdk = 26
        targetSdk = 34
        versionCode = (project.findProperty("versionCode") as String).toInt()
        versionName = project.findProperty("versionName") as String

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        setProperty("archivesBaseName", "$applicationId-$versionName")

        val updateFeedUrl =
            (project.findProperty("updateFeedUrl") as String?)
                ?: ""
        buildConfigField(
            "String",
            "UPDATE_FEED_URL",
            "\"${updateFeedUrl.replace("\\", "\\\\").replace("\"", "\\\"")}\"",
        )
    }

    buildFeatures {
        viewBinding = true
        buildConfig = true
    }

    androidResources {
        // Match the in-app picker; dependency translations must not advertise extra languages.
        localeFilters += listOf("tg", "ru", "en")
    }

    signingConfigs {
        create("release") {
            storeFile = file(System.getenv("DROIDRUN_KEYSTORE_PATH") ?: "/dev/null")
            storePassword = System.getenv("DROIDRUN_KEYSTORE_PASSWORD")
            keyAlias = System.getenv("DROIDRUN_KEYSTORE_KEY_ALIAS")
            keyPassword = System.getenv("DROIDRUN_KEYSTORE_KEY_PASSWORD")
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            signingConfig = signingConfigs.getByName("release")
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_1_8
        targetCompatibility = JavaVersion.VERSION_1_8
    }
    kotlinOptions {
        jvmTarget = "1.8"
    }
    packaging {
        jniLibs {
            // Text-to-speech needs only MediaPipe's audio library, and Phonon runs on arm64 phones only.
            excludes += setOf(
                "**/libmediapipe_tasks_jni.so",
                "**/armeabi-v7a/libmediapipe_tasks_audio_jni.so",
                "**/x86/libmediapipe_tasks_audio_jni.so",
                "**/x86_64/libmediapipe_tasks_audio_jni.so",
            )
        }
    }
}

// Pinned, unmodified upstream runtime. A clean checkout can fetch it during build; users never
// download executable code at runtime. Optional scripts/fetch-sherpa-runtime.sh prefetches it.
val sherpaRuntimeFile = layout.projectDirectory.file("libs/sherpa-onnx-static-link-onnxruntime-1.13.8.aar")
val prepareSherpaRuntime = tasks.register("prepareSherpaRuntime") {
    outputs.file(sherpaRuntimeFile)
    // Always recheck even if a local archive was replaced.
    outputs.upToDateWhen { false }
    doLast {
        val expectedSize = 38_691_998L
        val expectedSha = "b22c3fc1b6a45666d28892bb2f7694beeb77a8362d7ebd77c1a5431ec9435471"
        val destination = sherpaRuntimeFile.asFile
        fun verified(file: File): Boolean {
            if (!file.isFile || file.length() != expectedSize) return false
            val digest = MessageDigest.getInstance("SHA-256")
            file.inputStream().buffered().use { input ->
                val buffer = ByteArray(128 * 1024)
                while (true) {
                    val n = input.read(buffer)
                    if (n < 0) break
                    digest.update(buffer, 0, n)
                }
            }
            return digest.digest().joinToString("") { "%02x".format(it.toInt() and 255) } == expectedSha
        }
        if (!verified(destination)) {
            destination.parentFile.mkdirs()
            val tmp = File.createTempFile(".sherpa-runtime-", ".tmp", destination.parentFile)
            try {
                val url = URI("https://github.com/k2-fsa/sherpa-onnx/releases/download/v1.13.8/sherpa-onnx-static-link-onnxruntime-1.13.8.aar").toURL()
                val connection = url.openConnection().apply { connectTimeout = 30_000; readTimeout = 60_000 }
                connection.getInputStream().buffered().use { input ->
                    tmp.outputStream().buffered().use { output ->
                        val buffer = ByteArray(128 * 1024)
                        var total = 0L
                        while (true) {
                            val n = input.read(buffer)
                            if (n < 0) break
                            total += n
                            check(total <= expectedSize) { "Sherpa runtime exceeds pinned size" }
                            output.write(buffer, 0, n)
                        }
                    }
                }
                check(verified(tmp)) { "Sherpa runtime failed pinned SHA-256/size verification" }
                Files.move(tmp.toPath(), destination.toPath(), StandardCopyOption.REPLACE_EXISTING)
            } finally {
                tmp.delete()
            }
        }
    }
}
tasks.configureEach { if (name == "preBuild") dependsOn(prepareSherpaRuntime) }

dependencies {

    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.appcompat)
    implementation(libs.material)
    implementation(libs.androidx.recyclerview)
    implementation(libs.androidx.swiperefreshlayout)
    implementation(libs.java.websocket)
    implementation(libs.webrtc)
    implementation(libs.okhttp)
    implementation(libs.zxing.core)
    implementation(libs.mediapipe.tasks.audio)
    // Official Apache-2 Sherpa Android runtime, pinned v1.13.8; models are downloaded only on request.
    implementation(files(sherpaRuntimeFile).builtBy(prepareSherpaRuntime))
    testImplementation(libs.junit)
    testImplementation(libs.json)
    testImplementation(libs.mockk)
    androidTestImplementation(libs.androidx.junit)
    androidTestImplementation(libs.androidx.espresso.core)
}
