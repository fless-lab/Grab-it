plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.hilt)
    alias(libs.plugins.ksp)
    alias(libs.plugins.google.services)
    alias(libs.plugins.firebase.crashlytics)
}

// Auto-version from git tag: "v1.2.0" → versionName "1.2.0", versionCode from commit count
// -PasVersion=1.9.9 pretends to be another version, to try the offer of a newer one.
fun gitVersionName(): String = providers.gradleProperty("asVersion").orNull ?:
    providers.exec { commandLine("git", "describe", "--tags", "--abbrev=0") }
        .standardOutput.asText.get().trim().removePrefix("v").ifBlank { "1.0.0" }

fun gitVersionCode(): Int =
    providers.exec { commandLine("git", "rev-list", "--count", "HEAD") }
        .standardOutput.asText.get().trim().toIntOrNull() ?: 1

android {
    namespace = "com.raouf.grabit"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.raouf.grabit"
        minSdk = 26
        targetSdk = 35
        versionCode = gitVersionCode()
        versionName = gitVersionName()

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }

    signingConfigs {
        create("release") {
            val ksFile = file("../keystore/grabit-release.jks")
            val ksPass = System.getenv("GRABIT_KS_PASS")
            val keyPass = System.getenv("GRABIT_KEY_PASS")
            if (ksFile.exists() && ksPass != null && keyPass != null) {
                storeFile = ksFile
                storePassword = ksPass
                keyAlias = "grabit"
                keyPassword = keyPass
            }
        }
    }

    buildTypes {
        debug {
            // Installs next to the published app instead of replacing it.
            applicationIdSuffix = ".dev"
        }
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            val releaseSigning = signingConfigs.getByName("release")
            if (releaseSigning.storeFile != null) {
                signingConfig = releaseSigning
            }
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    kotlinOptions {
        jvmTarget = "17"
    }

    testOptions {
        unitTests.isIncludeAndroidResources = true
    }

    sourceSets["androidTest"].assets.srcDir("$projectDir/schemas")

    // A lighter app for each kind of phone, next to the one for all: ./gradlew :app:assembleRelease -PperPhone
    splits.abi {
        isEnable = providers.gradleProperty("perPhone").isPresent
        reset()
        include("arm64-v8a", "armeabi-v7a", "x86_64")
        isUniversalApk = true
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }
}

// The Firebase project only knows the published package: development builds run without it.
tasks.matching { it.name == "processDebugGoogleServices" }.configureEach { enabled = false }

ksp {
    arg("room.schemaLocation", "$projectDir/schemas")
}

dependencies {
    // Compose
    implementation(platform(libs.compose.bom))
    implementation(libs.compose.ui)
    implementation(libs.compose.ui.graphics)
    implementation(libs.compose.material3)
    implementation(libs.compose.material.icons)
    implementation(libs.compose.animation)
    debugImplementation(libs.compose.ui.tooling)
    implementation(libs.compose.ui.tooling.preview)

    // Core
    implementation(libs.core.ktx)
    implementation(libs.activity.compose)
    implementation(libs.lifecycle.runtime)
    implementation(libs.lifecycle.viewmodel)
    implementation(libs.navigation.compose)

    // Hilt
    implementation(libs.hilt.android)
    ksp(libs.hilt.compiler)
    implementation(libs.hilt.navigation.compose)

    // Room
    implementation(libs.room.runtime)
    implementation(libs.room.ktx)
    ksp(libs.room.compiler)

    // DataStore
    implementation(libs.datastore)

    // DocumentFile (SAF)
    implementation(libs.documentfile)

    // Image loading
    implementation(libs.coil.compose)
    implementation(libs.coil.video)

    // Media3 (ExoPlayer)
    implementation(libs.media3.exoplayer)
    implementation(libs.media3.exoplayer.hls)
    implementation(libs.media3.ui)
    implementation(libs.media3.session)

    // yt-dlp Android
    implementation(libs.youtubedl.library)
    implementation(libs.youtubedl.ffmpeg)

    // Coroutines
    implementation(libs.coroutines.core)
    implementation(libs.coroutines.android)

    // Biometric
    implementation(libs.biometric)

    // Firebase
    implementation(platform(libs.firebase.bom))
    implementation(libs.firebase.analytics)
    implementation(libs.firebase.crashlytics)

    // Work Manager
    implementation(libs.work.runtime)

    // Gson
    implementation(libs.gson)
    implementation(libs.okhttp)
    // Pairing two phones: drawing the QR code, and reading it with the camera
    implementation(libs.zxing.core)
    // Running a script before a page's own, for the ads that only that can stop
    implementation(libs.androidx.webkit)
    implementation(libs.camerax.camera2)
    implementation(libs.camerax.lifecycle)
    implementation(libs.camerax.view)

    // Torrents
    implementation(libs.libtorrent4j)
    implementation(libs.libtorrent4j.arm64)
    implementation(libs.libtorrent4j.arm)
    implementation(libs.libtorrent4j.x64)
    testImplementation(libs.libtorrent4j.linux)

    // Testing
    testImplementation(libs.junit)
    testImplementation(libs.coroutines.test)
    testImplementation(libs.robolectric)
    testImplementation(libs.androidx.test.core)
    testImplementation(libs.room.testing)
    androidTestImplementation(libs.androidx.test.runner)
    androidTestImplementation(libs.androidx.test.ext.junit)
    androidTestImplementation(libs.room.testing)
}
