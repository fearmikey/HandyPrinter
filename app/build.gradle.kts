plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
}

android {
    namespace = "com.fearmikey.handyprinter"
    compileSdk {
        version = release(37) { minorApiLevel = 1 }
    }

    defaultConfig {
        applicationId = "com.fearmikey.handyprinter"
        minSdk = 26            // must be >= 24: the release is signed with v2+v3 only
        targetSdk = 37
        versionCode = 2
        versionName = "1.0.1"

    }

    buildTypes {
        release {
            // No signingConfig: the build must produce app-release-unsigned.apk.
            // scripts/build-release.sh signs it; F-Droid compares against the unsigned build.
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    buildFeatures {
        compose = true
    }

    // F-Droid: don't embed the Google-signed dependency metadata blob in the APK/AAB.
    dependenciesInfo {
        includeInApk = false
        includeInBundle = false
    }
}

// Reproducible builds: AGP's compiled ART baseline profile (assets/dexopt/baseline.prof[m]) is not
// byte-stable across machines, so F-Droid's build would not match the signed GitHub APK. Don't
// generate or package it (the F-Droid-recommended workaround); costs a little first-launch speed.
tasks.whenTaskAdded {
    if (name.contains("ArtProfile")) enabled = false
}

dependencies {
    implementation(libs.androidx.core.ktx)
    // Branded launch screen on all API levels (Apache-2.0, Google Maven)
    implementation(libs.androidx.core.splashscreen)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.lifecycle.service)
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.ui)
    implementation(libs.androidx.ui.graphics)
    implementation(libs.androidx.ui.tooling.preview)
    implementation(libs.androidx.material3)
    implementation(libs.androidx.compose.material.icons.extended)
    implementation(libs.kotlinx.coroutines.android)

    // Camera live view for printers that stream RTSP over TLS (X1 / H2 series)
    implementation(libs.androidx.media3.exoplayer)
    implementation(libs.androidx.media3.exoplayer.rtsp)

    testImplementation(libs.junit)
    testImplementation(libs.org.json)
    debugImplementation(libs.androidx.ui.tooling)
}
