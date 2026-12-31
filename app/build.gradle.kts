import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.ksp)
    alias(libs.plugins.hilt)
}

// ---------------------------------------------------------------------------
// Signing release
// Urutan sumber: environment variable (dipakai GitHub Actions) -> keystore.properties (lokal).
// Kalau tidak ada keduanya, APK release tetap dibangun tapi tidak ditandatangani.
// ---------------------------------------------------------------------------
val keystoreProps = Properties().apply {
    val f = rootProject.file("keystore.properties")
    if (f.exists()) f.inputStream().use { load(it) }
}

fun signingValue(envKey: String, propKey: String): String? =
    System.getenv(envKey)?.takeIf { it.isNotBlank() } ?: keystoreProps.getProperty(propKey)

val releaseStorePath: String? = signingValue("YUKLIVE_KEYSTORE_PATH", "storeFile")
val hasReleaseSigning = releaseStorePath != null && file(releaseStorePath).exists()

android {
    namespace = "com.yuklive.app"
    compileSdk = 37

    defaultConfig {
        applicationId = "com.yuklive.app"
        minSdk = 26
        targetSdk = 37
        versionCode = System.getenv("GITHUB_RUN_NUMBER")?.toIntOrNull() ?: 1
        versionName = "0.2.0"

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"

        // Library native (SRT, UVC, Vosk, RTMP) hanya untuk HP ARM supaya APK tidak membengkak.
        ndk {
            abiFilters += listOf("arm64-v8a", "armeabi-v7a")
        }
    }

    // Peredam bising AI (RNNoise)
    externalNativeBuild {
        cmake { path = file("src/main/cpp/CMakeLists.txt") }
    }

    signingConfigs {
        if (hasReleaseSigning) {
            create("release") {
                storeFile = file(releaseStorePath!!)
                storePassword = signingValue("YUKLIVE_KEYSTORE_PASSWORD", "storePassword")
                keyAlias = signingValue("YUKLIVE_KEY_ALIAS", "keyAlias")
                keyPassword = signingValue("YUKLIVE_KEY_PASSWORD", "keyPassword")
            }
        }
    }

    buildTypes {
        debug {
            applicationIdSuffix = ".debug"
            versionNameSuffix = "-debug"
            // Kunci tetap: bisa dipasang menimpa versi lama, dan sidik jarinya dikenali login Google.
            if (hasReleaseSigning) signingConfig = signingConfigs.getByName("release")
        }
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro",
            )
            if (hasReleaseSigning) {
                signingConfig = signingConfigs.getByName("release")
            }
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }

    packaging {
        resources.excludes += "/META-INF/{AL2.0,LGPL2.1}"
        // Pustaka native dikompres di dalam APK supaya unduhannya kecil, lalu diekstrak saat dipasang.
        jniLibs.useLegacyPackaging = true
        // Jembatan bawaan devolay tidak bisa dimuat di Android; yang dipakai hanya libndi.so-nya (lihat cpp/ndi_jni.c).
        jniLibs.excludes += "**/libdevolay-natives.so"
    }
}

dependencies {
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.appcompat)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.navigation.compose)

    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.ui.graphics)
    implementation(libs.androidx.compose.ui.tooling.preview)
    implementation(libs.androidx.compose.foundation)
    implementation(libs.androidx.compose.animation)
    implementation(libs.androidx.compose.material3)
    implementation(libs.androidx.compose.material.icons.extended)
    debugImplementation(libs.androidx.compose.ui.tooling)

    implementation(libs.hilt.android)
    ksp(libs.hilt.compiler)
    implementation(libs.androidx.hilt.navigation.compose)

    implementation(libs.kotlinx.coroutines.android)
    implementation(libs.androidx.datastore.preferences)

    // Streaming: encoder H.264/H.265 + AAC, RTMP/RTMPS/SRT/RTSP, pipeline OpenGL
    implementation(libs.rootencoder.library)
    // Capture card USB (UVC, berbasis libuvc)
    implementation(libs.uvc.android)
    // Input jaringan: RTSP, RTMP, HTTP-FLV (+ SRT lewat srtdroid)
    implementation(libs.media3.exoplayer)
    // Radio Online: banyak stasiun menyiarkan lewat HLS (.m3u8)
    implementation(libs.media3.exoplayer.hls)
    implementation(libs.media3.exoplayer.rtsp)
    implementation(libs.media3.datasource.rtmp) {
        // Pustaka C-nya dibangun sendiri (cpp/rtmp): yang jadi belum mendukung halaman memori 16 KB.
        exclude(group = "io.antmedia", module = "rtmp-client")
    }
    implementation(libs.srtdroid.core)
    // Subtitle offline
    implementation("com.alphacephei:vosk-android:${libs.versions.vosk.get()}@aar")
    implementation("net.java.dev.jna:jna:${libs.versions.jna.get()}@aar")
    // Input halaman web: skrip penyadap suara dipasang sebelum halaman berjalan
    implementation(libs.androidx.webkit)
    // WebSocket untuk subtitle ElevenLabs
    implementation(libs.okhttp)
    // Input NDI (sudah membawa pustaka NDI untuk ARM; lihat ketentuan lisensi di README)
    implementation("me.walkerknapp:devolay:${libs.versions.devolay.get()}@aar")
    // AI di HP: memisahkan orang dari latar dan mencari wajah (modelnya ikut di dalam aplikasi)
    implementation(libs.mlkit.segmentation)
    implementation(libs.mlkit.face)
    // Masuk dengan Google untuk mengambil stream key YouTube
    implementation(libs.play.services.auth)
    // QR code mode "Terima dari HP lain"
    implementation(libs.zxing.core)

    testImplementation(libs.junit)
    androidTestImplementation("androidx.test:runner:1.7.0")
    androidTestImplementation("androidx.test.ext:junit:1.3.0")
    androidTestImplementation("androidx.test.uiautomator:uiautomator:2.3.0")
    androidTestImplementation("com.squareup.okhttp3:mockwebserver:4.12.0")
    // Di uji lokal, JSONObject bawaan Android hanya kerangka kosong.
    testImplementation(libs.org.json)
}
