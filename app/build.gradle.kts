import java.net.URI
import java.nio.file.Files
import java.nio.file.StandardCopyOption

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
    id("com.google.gms.google-services")
}

android {
    namespace = "com.nexoracloud.app"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.nexoracloud.app.lhkklf"
        minSdk = 26
        targetSdk = 35
        versionCode = 30
        versionName = "30.0.0"
        // Pangkas bahasa library pihak ketiga yang tidak dipakai (hemat ukuran APK)
        resourceConfigurations += listOf("id", "in", "en")
        // libtdjni.so hanya tersedia untuk arm64-v8a (lihat scripts/fetch-tdlib.sh)
        ndk { abiFilters += "arm64-v8a" }

        // Deteksi otomatis apakah google-services.json asli atau placeholder CI
        val gsFile = file("google-services.json")
        val gsRaw = if (gsFile.isFile) runCatching { gsFile.readText(Charsets.UTF_8) }.getOrDefault("") else ""
        val isPlaceholder = gsRaw.isBlank() ||
            gsRaw.contains("CI_PLACEHOLDER_KEY") ||
            gsRaw.contains("nexora-ci-placeholder")
        val projectId = Regex("\"project_id\"\\s*:\\s*\"([^\"]+)\"")
            .find(gsRaw)?.groupValues?.getOrNull(1)
            ?.replace("\\", "\\\\")?.replace("\"", "\\\"")
            ?: "tidak-tersedia"
        buildConfigField("boolean", "FIREBASE_CONFIG_PLACEHOLDER", isPlaceholder.toString())
        buildConfigField("String", "FIREBASE_PROJECT_ID", "\"$projectId\"")
    }

    signingConfigs {
        create("debugConfig") {
            storeFile = file("${rootDir}/debug.keystore")
            storePassword = "android"
            keyAlias = "androiddebugkey"
            keyPassword = "android"
        }
    }

    buildTypes {
        release {
            // R8 + shrinkResources aktif dengan keep rules aman di proguard-rules.pro
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro",
            )
            signingConfig = signingConfigs.getByName("debugConfig")
        }
        debug {
            signingConfig = signingConfigs.getByName("debugConfig")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }
    buildFeatures {
        compose = true
        buildConfig = true
    }
    packaging {
        resources {
            excludes += listOf(
                "/META-INF/{AL2.0,LGPL2.1}",
                "META-INF/LICENSE*",
                "META-INF/NOTICE*",
                "META-INF/DEPENDENCIES",
                "META-INF/versions/9/OSGI-INF/MANIFEST.MF",
                "META-INF/*.version",
                "META-INF/proguard/*",
                "DebugProbesKt.bin",
                "kotlin-tooling-metadata.json",
            )
        }
    }
}

dependencies {
    val composeBom = platform("androidx.compose:compose-bom:2024.12.01")
    implementation(composeBom)
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.ui:ui-graphics")
    implementation("androidx.compose.foundation:foundation")
    implementation("androidx.compose.animation:animation")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-extended")
    // Tidak ada @Preview di proyek — dinonaktifkan untuk mengecilkan ukuran APK debug
    // debugImplementation("androidx.compose.ui:ui-tooling")

    implementation("androidx.core:core-ktx:1.15.0")
    implementation("androidx.activity:activity-compose:1.9.3")
    implementation("androidx.fragment:fragment-ktx:1.8.5")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.8.7")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.8.7")
    implementation("androidx.biometric:biometric:1.1.0")
    implementation("com.google.android.material:material:1.12.0") // tema XML Material3 saja

    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.9.0")
    implementation("com.google.zxing:core:3.5.3") // render QR login Telegram
    implementation("androidx.work:work-runtime-ktx:2.10.0") // auto-backup terjadwal
    implementation("androidx.media3:media3-exoplayer:1.5.0") // pratinjau video/audio
    implementation("androidx.media3:media3-ui:1.5.0")
    implementation("com.google.android.gms:play-services-auth:21.3.0") // Google Account Picker & AuthorizationClient
    implementation("androidx.browser:browser:1.8.0") // Chrome Custom Tabs fallback OAuth 2.0 PKCE
    implementation("com.squareup.okhttp3:okhttp:4.12.0") // WebDAV (PROPFIND/MKCOL/PUT/DELETE) & S3/Dropbox HTTP
    implementation("commons-net:commons-net:3.11.1") // FTP & FTPS native client
    implementation("com.github.mwiede:jsch:0.2.21") // SFTP native client (modern key algorithms)
    implementation("com.google.mlkit:image-labeling:17.0.9") // Smart Gallery: deteksi objek offline
    implementation("com.google.mlkit:face-detection:16.1.7") // Smart Gallery: deteksi & grup wajah offline
    implementation("com.google.mlkit:text-recognition:16.0.1") // Smart Gallery & Smart Exclusion: OCR teks offline
    implementation("com.google.mlkit:barcode-scanning:17.3.0") // Nexora Engine: deteksi QR / barcode offline
    implementation("androidx.exifinterface:exifinterface:1.4.2") // Ekstraksi koordinat GPS & tanggal EXIF foto
    implementation("androidx.documentfile:documentfile:1.0.1") // Dukungan SD Card, USB OTG & folder unduhan SAF

    // Firebase AI Logic (Gemini tanpa API key) + App Check
    implementation(platform("com.google.firebase:firebase-bom:35.3.0"))
    implementation("com.google.firebase:firebase-ai")
    implementation("com.google.firebase:firebase-appcheck-recaptcha")
    implementation("com.google.firebase:firebase-appcheck-debug")

    // TDLib prebuilt: app/libs/classes3.jar  +  app/src/main/jniLibs/arm64-v8a/libtdjni.so
    // Unduh dengan:  ./scripts/fetch-tdlib.sh
    implementation(fileTree(mapOf("dir" to "libs", "include" to listOf("*.jar"))))
}

val fetchTdlib by tasks.registering {
    val jarFile = file("libs/classes3.jar")
    val soFile = file("src/main/jniLibs/arm64-v8a/libtdjni.so")
    outputs.files(jarFile, soFile)
    onlyIf { !jarFile.exists() || jarFile.length() == 0L || !soFile.exists() || soFile.length() == 0L }
    doLast {
        fun download(url: String, dest: File) {
            dest.parentFile.mkdirs()
            val tmp = File(dest.parentFile, "${dest.name}.tmp")
            val conn = URI(url).toURL().openConnection().apply {
                connectTimeout = 15_000
                readTimeout = 30_000
            }
            conn.getInputStream().use { input ->
                Files.copy(input, tmp.toPath(), StandardCopyOption.REPLACE_EXISTING)
            }
            if (!tmp.renameTo(dest)) {
                tmp.copyTo(dest, overwrite = true)
                tmp.delete()
            }
        }
        if (!jarFile.exists() || jarFile.length() == 0L) {
            download("https://raw.githubusercontent.com/ganjarboy033/lib/main/classes3.jar", jarFile)
        }
        if (!soFile.exists() || soFile.length() == 0L) {
            download("https://raw.githubusercontent.com/ganjarboy033/lib/main/libtdjni.so", soFile)
        }
    }
}

tasks.named("preBuild") {
    dependsOn(fetchTdlib)
}

