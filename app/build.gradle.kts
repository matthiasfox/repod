import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.kotlin.compose)
}

// Release signing stays outside Git: pass -Prepod.signing=/absolute/path/to/signing.properties
// (storeFile, storePassword, keyAlias, keyPassword). Every QR code pins this key's certificate.
val releaseSigning = providers.gradleProperty("repod.signing").orNull?.let { path ->
    Properties().apply { file(path).inputStream().use { load(it) } }
}

android {
    namespace = "org.repod.app"
    compileSdk = 36

    defaultConfig {
        applicationId = "org.repod.app"
        minSdk = 24
        targetSdk = 36
        versionCode = 21
        versionName = "0.20.1-preview"
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }

    signingConfigs {
        if (releaseSigning != null) create("release") {
            storeFile = file(releaseSigning.getProperty("storeFile"))
            storePassword = releaseSigning.getProperty("storePassword")
            keyAlias = releaseSigning.getProperty("keyAlias")
            keyPassword = releaseSigning.getProperty("keyPassword")
            // Android 7/8 provisioning and archive parsing are safest with a JAR signature as well.
            enableV1Signing = true
            enableV2Signing = true
        }
    }

    buildTypes {
        debug {
            applicationIdSuffix = ".debug"
            versionNameSuffix = "-debug"
        }
        release {
            isDebuggable = false
            isMinifyEnabled = true
            if (releaseSigning != null) signingConfig = signingConfigs.getByName("release")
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

    // Local verification is intentionally kept outside the project repository.
    val localTests = rootProject.file("../tools/tests")
    if (localTests.isDirectory) {
        sourceSets.getByName("test").java.srcDir(localTests.resolve("unit/java"))
        sourceSets.getByName("androidTest").java.srcDir(localTests.resolve("android/java"))
        sourceSets.getByName("androidTest").assets.srcDir(localTests.resolve("android/assets"))
    }
}

kotlin {
    compilerOptions {
        jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17)
    }
}

dependencies {
    implementation(libs.androidx.media3.exoplayer)
    implementation(libs.androidx.media3.session)
    // Official Spotify Android SDK (App Remote 0.8.0, Apache 2.0, from github.com/spotify/android-sdk releases;
    // not published to Maven). It controls the installed Spotify app; Gson is its JSON mapper.
    implementation(files("libs/spotify-app-remote-release-0.8.0.aar"))
    implementation(libs.gson)
    implementation(libs.spotify.auth)
    implementation(libs.zxing.core)
    implementation(platform(libs.androidx.compose.bom))
    androidTestImplementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.foundation)
    implementation(libs.androidx.compose.material3)
    implementation(libs.androidx.compose.ui.tooling.preview)
    debugImplementation(libs.androidx.compose.ui.tooling)
    debugImplementation(libs.androidx.compose.ui.test.manifest)
    testImplementation(libs.junit)
    androidTestImplementation(libs.androidx.test.ext.junit)
    androidTestImplementation(libs.androidx.test.runner)
    androidTestImplementation(libs.androidx.compose.ui.test.junit4)
}
