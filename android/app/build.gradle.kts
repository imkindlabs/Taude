// SPDX-License-Identifier: AGPL-3.0-only
// Copyright 2026-present the Taude contributors. See /studio/LICENSE.AGPL-3.0

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.kotlin.serialization)
}

// One number for all parts of Taude: the two ends of a link compare it.
val taudeVersion = providers.fileContents(rootProject.layout.projectDirectory.file("../studio/backend/utils/taude_version.py")).asText.get()
    .let { Regex("""TAUDE_VERSION = "(\d+)\.(\d+)\.(\d+)"""").find(it)!!.destructured.toList().map(String::toInt) }

android {
    namespace = "app.taude"
    compileSdk {
        version = release(37) { minorApiLevel = 2 }
    }

    defaultConfig {
        applicationId = "app.taude"
        minSdk = 28
        targetSdk = 36
        versionCode = taudeVersion.let { (major, minor, patch) -> major * 10_000 + minor * 100 + patch }
        versionName = taudeVersion.joinToString(".")
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        // An old phone of 32 bits still works with a computer or an API key; only the engine is not for it.
        ndk.abiFilters += listOf("arm64-v8a", "armeabi-v7a")
    }

    // The engine for models on the phone, from android/engine/build.sh. Without it the app builds and works all the
    // same, and says that this build cannot run models itself.
    sourceSets["main"].jniLibs.directories += "../engine/libs"
    sourceSets["main"].assets.directories += "../engine/info"
    // Taude's server for a cloud machine, from android/server/pack.py. Without it this build only signs in where Taude is.
    sourceSets["main"].assets.directories += "../server/out"

    buildTypes {
        debug {
            applicationIdSuffix = ".debug"
            ndk.abiFilters += "x86_64"
        }
        release {
            // A virtual phone on a PC wants the same optimized app: gradlew assembleRelease -Pvirtual
            if (providers.gradleProperty("virtual").isPresent) ndk.abiFilters += "x86_64"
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
        buildConfig = true
    }

    // Pressed as hard as it goes already, and this way its size is known without unpacking it.
    androidResources.noCompress += "xz"

    // The engine is a program of its own. Android only lets those run that it unpacked itself.
    packaging.jniLibs.useLegacyPackaging = true
    packaging.resources.excludes += "/META-INF/{AL2.0,LGPL2.1,LICENSE*,NOTICE*,versions/**}"
    // iroh brings its programs for computers along, which only the tests use.
    packaging.resources.excludes += listOf("/win32-*/**", "/linux-*/**", "/darwin-*/**")
    // 32-bit phones are old and few, and they keep the tunnel: this would be 5 MB in everybody's download.
    packaging.jniLibs.excludes += "lib/armeabi-v7a/libiroh_ffi.so"
}

dependencies {
    implementation(platform(libs.compose.bom))
    implementation(libs.compose.ui)
    implementation(libs.compose.foundation)
    implementation(libs.compose.animation)
    implementation(libs.activity.compose)
    implementation(libs.lifecycle.compose)
    implementation(libs.lifecycle.viewmodel)
    implementation(libs.core.ktx)
    implementation(libs.splash)
    implementation(libs.coroutines)
    implementation(libs.serialization)
    implementation(libs.okhttp)
    implementation(libs.camera.camera2)
    implementation(libs.camera.lifecycle)
    implementation(libs.camera.view)
    implementation(libs.zxing)
    implementation(libs.biometric)
    implementation(libs.jsch)
    // The direct line to a computer from anywhere.
    implementation(libs.iroh.android)
    // The newer kinds of keys, which Android does not know by itself.
    implementation(libs.bouncy)
    debugImplementation(libs.compose.tooling)
    debugImplementation(libs.compose.test.manifest)
    testImplementation(libs.junit)
    testImplementation(libs.coroutines.test)
    testImplementation(libs.okhttp.mockserver)
    testImplementation(libs.sshd)
    testImplementation(libs.jna)
    androidTestImplementation(platform(libs.compose.bom))
    androidTestImplementation(libs.compose.test)
    androidTestImplementation(libs.androidx.junit)
}
