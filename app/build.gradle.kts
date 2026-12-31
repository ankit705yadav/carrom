import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.compose.compiler)
}

// Where the release key lives and its passwords. The file is not in version
// control; see the README for how to make one. Without it, release builds
// come out unsigned.
val keystore = Properties().apply {
    val file = rootProject.file("keystore.properties")
    if (file.exists()) file.inputStream().use { load(it) }
}
val hasKeystore = keystore.getProperty("storeFile") != null

// Phones are arm64-v8a or, if old, armeabi-v7a. x86_64 is the emulator, which
// only test builds are for: it would add 15 MB to everybody's download.
val phones = listOf("arm64-v8a", "armeabi-v7a")
val emulator = "x86_64"
val splitAbis = providers.gradleProperty("splitAbis").isPresent
val asVersion = providers.gradleProperty("asVersion").orNull

android {
    namespace = "app.carrom.p2p"
    // Compose 1.13 needs API 37.1 or newer to compile against.
    compileSdk {
        version = release(37) { minorApiLevel = 2 }
    }

    defaultConfig {
        applicationId = "app.carrom.p2p"
        // iroh's Android library needs 24; 26 adds adaptive icons.
        minSdk = 26
        targetSdk = 36
        // `-PasVersion=0.2.9` builds this same code calling itself an older
        // version, to watch it find and fetch the real one.
        versionCode = if (asVersion != null) 1 else 7
        versionName = asVersion ?: "0.7.0"
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        // Leave out the processor types no supported device has.
        if (!splitAbis) ndk { abiFilters += phones }
    }

    buildFeatures {
        compose = true
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_21
        targetCompatibility = JavaVersion.VERSION_21
    }

    signingConfigs {
        if (hasKeystore) {
            create("release") {
                storeFile = rootProject.file(keystore.getProperty("storeFile"))
                storePassword = keystore.getProperty("storePassword")
                keyAlias = keystore.getProperty("keyAlias")
                keyPassword = keystore.getProperty("keyPassword")
            }
        }
    }

    buildTypes {
        debug {
            if (!splitAbis) ndk { abiFilters += emulator }
        }
        release {
            // Most of Compose and the other libraries is never used here.
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "keep.pro")
            if (hasKeystore) signingConfig = signingConfigs.getByName("release")
        }
        // The release as it is shrunk, but listening to the test scripts. A
        // debuggable build would not do: it is not optimised, so what breaks
        // in a release could still work there.
        create("shrunk") {
            initWith(getByName("release"))
            matchingFallbacks += "release"
            signingConfig = signingConfigs.getByName("debug")
            if (!splitAbis) ndk { abiFilters += emulator }
        }
    }

    // iroh's native library is most of the download, once per processor type.
    // `-PsplitAbis` builds one smaller APK per type next to the one that fits
    // every device.
    splits {
        abi {
            isEnable = splitAbis
            reset()
            include(*phones.toTypedArray(), emulator)
            isUniversalApk = false
        }
    }

    sourceSets {
        getByName("shrunk").kotlin.directories.add("src/debug/kotlin")
    }

    packaging {
        // Compress iroh's native library. Android unpacks it on installing.
        jniLibs {
            useLegacyPackaging = true
        }
        resources {
            excludes += setOf("/META-INF/{AL2.0,LGPL2.1}")
            // iroh's jar also carries its library for desktop computers.
            excludes += setOf("/win32-*/**", "/darwin-*/**", "/linux-*/**")
        }
    }
}

dependencies {
    implementation(project(":core"))
    implementation(project(":net"))
    implementation(libs.iroh.android)
    implementation(libs.kotlinx.coroutines.android)
    implementation(libs.zxing)

    implementation(platform(libs.compose.bom))
    implementation(libs.compose.ui)
    implementation(libs.compose.ui.graphics)
    implementation(libs.compose.foundation)
    implementation(libs.compose.material3)
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.lifecycle.process)

    testImplementation(libs.junit)
    androidTestImplementation(libs.junit)
    androidTestImplementation(libs.androidx.test.runner)
    androidTestImplementation(libs.androidx.test.ext.junit)
}
