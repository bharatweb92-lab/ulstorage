import java.net.URI

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("com.google.devtools.ksp")
}

// ---------------------------------------------------------------------------
// TDLib native library (prebuilt AAR).
//
// Upstream TDLib (https://github.com/tdlib/td) no longer ships prebuilt
// Android binaries in the repo, so we download a prebuilt AAR built from the
// official upstream sources by the FaiBah/TDLibAndroidPrebuilt project
// (release v1.8.72-ba53e6a-Java == TDLib 1.8.72). The AAR contains the
// org.drinkless.tdlib Java classes plus libtdjni.so for arm64-v8a,
// armeabi-v7a, x86 and x86_64.
//
// The download happens automatically on the first build (needs internet once)
// and the file is stored in app/libs/tdlib.aar (git-ignored). Delete that file
// and rebuild any time you want to re-download / upgrade it.
// ---------------------------------------------------------------------------
val tdlibAarUrl =
    "https://github.com/FaiBah/TDLibAndroidPrebuilt/releases/download/v1.8.72-ba53e6a-Java/tdlib.aar"
val tdlibAarFile = layout.projectDirectory.file("libs/tdlib.aar").asFile

tasks.register("downloadTdlibAar") {
    description = "Downloads the prebuilt TDLib Android AAR if it is missing."
    group = "build setup"
    outputs.file(tdlibAarFile)
    doLast {
        if (!tdlibAarFile.exists() || tdlibAarFile.length() < 1_000_000L) {
            tdlibAarFile.parentFile.mkdirs()
            val tmp = File(tdlibAarFile.parentFile, "tdlib.aar.tmp")
            logger.lifecycle("Downloading TDLib AAR from $tdlibAarUrl")
            URI.create(tdlibAarUrl).toURL().openStream().use { input ->
                tmp.outputStream().use { output -> input.copyTo(output) }
            }
            if (!tmp.renameTo(tdlibAarFile)) {
                tmp.copyTo(tdlibAarFile, overwrite = true)
                tmp.delete()
            }
            check(tdlibAarFile.length() > 1_000_000L) { "TDLib AAR download failed or incomplete." }
            logger.lifecycle("TDLib AAR ready: ${tdlibAarFile.length() / 1024 / 1024} MB")
        }
    }
}
tasks.named("preBuild") { dependsOn("downloadTdlibAar") }

// Optional pre-configured Telegram credentials for personal builds.
// Values are read ONLY from environment variables (CI secrets) or the
// git-ignored local.properties file - real secrets must never be committed.
// When empty, the app simply shows the first-run setup form on the phone.
// (Parsed manually: java.util.Properties clashes with the `java` DSL extension.)
val localProps = mutableMapOf<String, String>()
val localPropsFile = rootProject.file("local.properties")
if (localPropsFile.exists()) {
    localPropsFile.readLines().forEach { line ->
        val trimmed = line.trim()
        if (trimmed.isNotEmpty() && !trimmed.startsWith("#")) {
            val eq = trimmed.indexOf('=')
            if (eq > 0) localProps[trimmed.substring(0, eq).trim()] = trimmed.substring(eq + 1).trim()
        }
    }
}
fun cfgValue(envName: String, propName: String, default: String): String =
    System.getenv(envName)?.takeIf { it.isNotBlank() } ?: (localProps[propName] ?: default)

val cfgApiId = cfgValue("TELEGRAM_API_ID", "telegram.apiId", "0").toIntOrNull() ?: 0
val cfgApiHash = cfgValue("TELEGRAM_API_HASH", "telegram.apiHash", "").replace("\\", "\\\\").replace("\"", "\\\"")
val cfgPhone = cfgValue("TELEGRAM_PHONE", "telegram.phone", "").replace("\\", "\\\\").replace("\"", "\\\"")
val cfgChannelRef = cfgValue("TELEGRAM_CHANNEL_REF", "telegram.channelRef", "").replace("\\", "\\\\").replace("\"", "\\\"")

android {
    namespace = "com.teledrive.my"
    compileSdk = 34

    defaultConfig {
        applicationId = "com.teledrive.my"
        minSdk = 26
        targetSdk = 34
        versionCode = 1
        versionName = "1.0.0"

        buildConfigField("int", "TELEGRAM_API_ID", cfgApiId.toString())
        buildConfigField("String", "TELEGRAM_API_HASH", "\"$cfgApiHash\"")
        buildConfigField("String", "TELEGRAM_PHONE", "\"$cfgPhone\"")
        buildConfigField("String", "TELEGRAM_CHANNEL_REF", "\"$cfgChannelRef\"")

        // TDLib native library (libtdjni.so) is shipped for these ABIs.
        ndk { abiFilters += listOf("arm64-v8a", "armeabi-v7a", "x86_64") }

        vectorDrawables { useSupportLibrary = true }
    }

    buildTypes {
        release {
            // Personal sideload build: signed with the debug key so the APK is
            // directly installable. No minification (keeps the reflective /
            // JNI-based TDLib client and WorkManager defaults intact).
            signingConfig = signingConfigs.getByName("debug")
            isMinifyEnabled = false
            isShrinkResources = false
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_1_8
        targetCompatibility = JavaVersion.VERSION_1_8
    }
    kotlinOptions { jvmTarget = "1.8" }

    buildFeatures {
        compose = true
        buildConfig = true
    }
    composeOptions { kotlinCompilerExtensionVersion = "1.5.14" }

    packaging {
        resources {
            excludes += "/META-INF/{AL2.0,LGPL2.1}"
        }
    }
}

dependencies {
    val composeBom = platform("androidx.compose:compose-bom:2024.09.00")
    implementation(composeBom)
    androidTestImplementation(composeBom)

    implementation("androidx.core:core-ktx:1.13.1")
    implementation("androidx.activity:activity-compose:1.9.2")
    implementation("androidx.lifecycle:lifecycle-viewmodel-ktx:2.8.4")
    implementation("androidx.lifecycle:lifecycle-runtime-ktx:2.8.4")

    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.ui:ui-graphics")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-extended")

    // Local database (Room) — see data/TeleFile.kt
    val roomVersion = "2.6.1"
    implementation("androidx.room:room-runtime:$roomVersion")
    implementation("androidx.room:room-ktx:$roomVersion")
    ksp("androidx.room:room-compiler:$roomVersion")

    // Background auto-backup
    implementation("androidx.work:work-runtime-ktx:2.9.0")

    // SAF tree access for the auto-backup folder
    implementation("androidx.documentfile:documentfile:1.0.1")

    // Encrypted storage for telegram credentials / session secrets
    implementation("androidx.security:security-crypto:1.0.0")

    // Image thumbnails for downloaded pictures
    implementation("io.coil-kt:coil-compose:2.7.0")

    // Coroutines
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.8.1")

    // Telegram Database Library (prebuilt AAR downloaded by the task above)
    implementation(files("libs/tdlib.aar"))
}
