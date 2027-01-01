plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
}

android {
    namespace = "app.tvhome"
    compileSdk {
        version = release(37) { minorApiLevel = 2 }
    }

    defaultConfig {
        applicationId = "app.tvhome"
        minSdk = 24
        targetSdk = 34
        versionCode = providers.environmentVariable("VERSION_CODE").orNull?.toInt() ?: 19
        versionName = providers.environmentVariable("VERSION_NAME").orNull ?: "2.5.0"
    }

    buildFeatures { compose = true }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro",
            )
        }
    }

    // Lint runs on demand; it should not block a tagged release.
    lint { checkReleaseBuilds = false }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    val releaseKey = providers.environmentVariable("RELEASE_KEYSTORE").orNull
    if (!releaseKey.isNullOrBlank()) {
        signingConfigs.create("externalRelease") {
            storeFile = rootProject.file(releaseKey)
            storePassword = providers.environmentVariable("RELEASE_KEYSTORE_PASS").get()
            keyAlias = providers.environmentVariable("RELEASE_KEY_ALIAS").getOrElse("tvhome")
            keyPassword = providers.environmentVariable("RELEASE_KEY_PASS").orNull ?: storePassword
        }
        buildTypes.getByName("release").signingConfig =
            signingConfigs.getByName("externalRelease")
    }

    // Reuse a local test key so debug builds can update each other.
    if (rootProject.file("debug.keystore").isFile) {
        signingConfigs.getByName("debug").apply {
            storeFile = rootProject.file("debug.keystore")
            storePassword = "android"
            keyAlias = "debug"
            keyPassword = "android"
        }
    }
}

dependencies {
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.lifecycle.runtime)
    implementation(libs.androidx.savedstate)
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.foundation)
    implementation(libs.androidx.compose.animation)
}
