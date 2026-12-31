import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.kotlin.compose)
}

android {
    namespace = "com.techgenius.tvoslauncher"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.techgenius.tvoslauncher"
        minSdk = 23
        targetSdk = 34
        versionCode = providers.environmentVariable("VERSION_CODE").orNull?.toInt() ?: 19
        versionName = providers.environmentVariable("VERSION_NAME").orNull ?: "2.5.0"
    }

    buildFeatures { compose = true }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    val releaseKey = providers.environmentVariable("RELEASE_KEYSTORE").orNull
    if (!releaseKey.isNullOrBlank()) {
        signingConfigs.create("externalRelease") {
            storeFile = rootProject.file(releaseKey)
            storePassword = providers.environmentVariable("RELEASE_KEYSTORE_PASS").get()
            keyAlias = providers.environmentVariable("RELEASE_KEY_ALIAS").getOrElse("tvos-release")
            keyPassword = providers.environmentVariable("RELEASE_KEY_PASS").orNull ?: storePassword
        }
        buildTypes["release"].signingConfig = signingConfigs["externalRelease"]
    }

    // Reuse a local test key so debug builds can update each other.
    if (rootProject.file("debug.keystore").isFile) {
        signingConfigs["debug"].apply {
            storeFile = rootProject.file("debug.keystore")
            storePassword = "android"
            keyAlias = "debug"
            keyPassword = "android"
        }
    }
}

kotlin {
    compilerOptions {
        jvmTarget.set(JvmTarget.JVM_17)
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
