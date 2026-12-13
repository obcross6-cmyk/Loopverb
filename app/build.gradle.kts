import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.ksp)
    alias(libs.plugins.room)
}

// Schema history so later phases (playlists) can use Room auto-migrations.
room { schemaDirectory("$projectDir/schemas") }

android {
    namespace = "com.loopverb.app"
    compileSdk = 37

    defaultConfig {
        applicationId = "com.loopverb.app"
        minSdk = 26
        targetSdk = 37
        versionCode = 15
        versionName = "1.1.1"
        // Side-by-side test copy (fresh first run without touching the real app's data): -PtestCopy
        if (project.hasProperty("testCopy")) { applicationIdSuffix = ".firsttest"; manifestPlaceholders["appLabel"] = "Loopverb test" } else manifestPlaceholders["appLabel"] = "@string/app_name"
        ndk { abiFilters += "arm64-v8a" } // S24 Ultra only; keeps the bundled Python small
    }
    packaging { jniLibs.useLegacyPackaging = true } // youtubedl-android needs extracted native libs

    // Optional own release key: keystore.properties (storeFile, storePassword, keyAlias, keyPassword), never committed.
    val keystoreProps = rootProject.file("keystore.properties")
    signingConfigs {
        if (keystoreProps.exists()) create("release") {
            val p = Properties().apply { keystoreProps.inputStream().use { load(it) } }
            storeFile = rootProject.file(p.getProperty("storeFile"))
            storePassword = p.getProperty("storePassword")
            keyAlias = p.getProperty("keyAlias")
            keyPassword = p.getProperty("keyPassword")
        }
    }
    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            // Without its own key, sign with this PC's debug key: the release then installs over the current app and
            // keeps the library. (A different key would need an uninstall = everything lost; use Backup first.)
            signingConfig = if (keystoreProps.exists()) signingConfigs.getByName("release") else signingConfigs.getByName("debug")
        }
    }
    buildFeatures { compose = true }
}

dependencies {
    implementation(platform(libs.compose.bom))
    implementation(libs.compose.material3)
    implementation(libs.compose.ui.tooling.preview)
    debugImplementation(libs.compose.ui.tooling)
    implementation(libs.activity.compose)
    implementation(libs.lifecycle.viewmodel.compose)
    implementation(libs.media3.exoplayer)
    implementation(libs.media3.session)
    implementation(libs.ytdl.library)
    implementation(libs.ytdl.ffmpeg) // MP3 export (7.3)
    implementation(libs.haze.glass) // liquid glass (7.5)
    implementation(libs.coroutines.guava) // answer Android Auto browse requests from the database
    implementation(libs.room.runtime)
    implementation(libs.room.ktx)
    ksp(libs.room.compiler)
    implementation(libs.coil.compose)
    testImplementation(libs.junit)
}
