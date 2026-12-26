import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.ksp)
}

// Load optional personal Telegram credentials from local.properties (gitignored)
// or environment variables (for private CI builds). Never hardcode secrets here!
val localProps = Properties().apply {
    val file = rootProject.file("local.properties")
    if (file.exists()) {
        file.inputStream().use { load(it) }
    }
}

fun readConfig(key: String): String {
    val fromLocal = localProps.getProperty(key)?.trim()
    if (!fromLocal.isNullOrEmpty()) return fromLocal
    return System.getenv(key)?.trim().orEmpty()
}

fun String.escapeBuildConfig(): String =
    this.replace("\\", "\\\\").replace("\"", "\\\"")

val tgApiId = readConfig("TELEGRAM_API_ID").toIntOrNull() ?: 0
val tgApiHash = readConfig("TELEGRAM_API_HASH").escapeBuildConfig()
val tgPhone = readConfig("TELEGRAM_PHONE").escapeBuildConfig()
val tgChannel = readConfig("TELEGRAM_CHANNEL").escapeBuildConfig()

android {
    namespace = "com.teledrive.my"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.teledrive.my"
        minSdk = 26
        targetSdk = 35
        versionCode = 3
        versionName = "1.2.0"

        vectorDrawables {
            useSupportLibrary = true
        }

        // Default credentials (can always be changed inside the app Login / Settings screen)
        buildConfigField("int", "TELEGRAM_API_ID", tgApiId.toString())
        buildConfigField("String", "TELEGRAM_API_HASH", "\"$tgApiHash\"")
        buildConfigField("String", "TELEGRAM_PHONE", "\"$tgPhone\"")
        buildConfigField("String", "TELEGRAM_CHANNEL", "\"$tgChannel\"")

        ndk {
            abiFilters += listOf("arm64-v8a", "armeabi-v7a", "x86_64")
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            // Signed with debug key so personal-use release APK installs directly without extra setup
            signingConfig = signingConfigs.getByName("debug")
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
        }
        debug {
            isMinifyEnabled = false
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    kotlinOptions {
        jvmTarget = "17"
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }

    packaging {
        resources {
            excludes += "/META-INF/{AL2.0,LGPL2.1}"
        }
        jniLibs {
            useLegacyPackaging = false
        }
    }
}

dependencies {
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.activity.compose)

    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.ui)
    implementation(libs.androidx.ui.graphics)
    implementation(libs.androidx.ui.tooling.preview)
    implementation(libs.androidx.material3)
    implementation(libs.androidx.material.icons.extended)
    implementation(libs.androidx.navigation.compose)

    implementation(libs.androidx.room.runtime)
    implementation(libs.androidx.room.ktx)
    ksp(libs.androidx.room.compiler)

    implementation(libs.androidx.work.runtime.ktx)
    implementation(libs.androidx.documentfile)
    implementation(libs.androidx.security.crypto)

    implementation(libs.kotlinx.coroutines.android)
    implementation(libs.coil.compose)
    implementation(libs.androidx.media3.exoplayer)
    implementation(libs.androidx.media3.ui)

    // Prebuilt official TDLib for Android (arm64-v8a, armeabi-v7a, x86_64, x86) + Coroutines/Flow wrapper
    implementation(libs.tdlib.core)
    implementation(libs.tdlib.ktx)

    debugImplementation(libs.androidx.ui.tooling)
}
