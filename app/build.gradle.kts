import java.util.Properties
import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}

val ciVersionCode = (project.findProperty("versionCode") as String?)?.toIntOrNull() ?: 1
val appVersionName: String = Properties().apply {
    rootProject.file("version.properties").inputStream().use { load(it) }
}.getProperty("VERSION_NAME")

// Khóa ký cố định (CI chuẩn bị, xem .github/workflows/build.yml) để bản mới cài đè được bản cũ.
val keystorePath: String? = System.getenv("MK_KEYSTORE_FILE")
val hasReleaseKey = keystorePath != null && file(keystorePath).exists()

android {
    namespace = "com.mk.vietdub"
    compileSdk = 36

    defaultConfig {
        applicationId = "com.mk.vietdub"
        minSdk = 26
        targetSdk = 36
        versionCode = ciVersionCode
        versionName = appVersionName
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"

        // Chỉ giữ thư viện cho chip 64-bit (Poco X8 Pro) để APK nhẹ.
        ndk {
            abiFilters += "arm64-v8a"
        }
    }

    signingConfigs {
        if (hasReleaseKey) {
            create("release") {
                storeFile = file(keystorePath!!)
                storePassword = System.getenv("MK_KEYSTORE_PASSWORD")
                keyAlias = System.getenv("MK_KEY_ALIAS")
                keyPassword = System.getenv("MK_KEY_PASSWORD")
            }
        }
    }

    buildTypes {
        debug {
            // Bản debug chạy được trên máy ảo x86_64 (kiểm thử tự động trong CI).
            ndk {
                abiFilters += "x86_64"
            }
        }
        release {
            isMinifyEnabled = false
            signingConfig = if (hasReleaseKey) {
                signingConfigs.getByName("release")
            } else {
                signingConfigs.getByName("debug")
            }
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    buildFeatures {
        compose = true
    }

    testOptions {
        unitTests.isReturnDefaultValues = true
    }

    packaging {
        jniLibs {
            pickFirsts += "**/libc++_shared.so"
            // yt-dlp (Python) và ffmpeg cần được giải nén ra thư mục thư viện của app.
            useLegacyPackaging = true
        }
        resources {
            excludes += "/META-INF/{AL2.0,LGPL2.1}"
        }
    }
}

kotlin {
    compilerOptions {
        jvmTarget.set(JvmTarget.JVM_17)
    }
}

dependencies {
    // sherpa-onnx (nhận giọng nói + VAD), tải về app/libs khi build.
    implementation(files("libs/sherpa-onnx.aar"))

    implementation("androidx.core:core-ktx:1.17.0")
    implementation("androidx.activity:activity-compose:1.12.2")
    implementation(platform("androidx.compose:compose-bom:2025.06.00"))
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.foundation:foundation")
    implementation("androidx.compose.material3:material3")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.10.2")

    // Google Dịch offline (cùng model với chế độ offline của app Google Dịch).
    implementation("com.google.mlkit:translate:17.0.3")

    // Tải video Facebook/TikTok bằng yt-dlp (kèm Python và ffmpeg)
    implementation("io.github.junkfood02.youtubedl-android:library:0.18.1")
    implementation("io.github.junkfood02.youtubedl-android:ffmpeg:0.18.1")

    // Giải nén gói giọng đọc .tar.bz2
    implementation("org.apache.commons:commons-compress:1.27.1")

    testImplementation("junit:junit:4.13.2")

    androidTestImplementation("androidx.test:runner:1.7.0")
    androidTestImplementation("androidx.test:core:1.7.0")
    androidTestImplementation("androidx.test.ext:junit:1.3.0")
}
