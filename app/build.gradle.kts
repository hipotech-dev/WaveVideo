plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.ksp)
    alias(libs.plugins.hilt)
}

// Release builds pass -PversionName=1.2.3 (taken from the git tag).
val appVersionName = (findProperty("versionName") as String?) ?: "0.1.0"
val versionParts = Regex("^(\\d+)\\.(\\d{1,2})\\.(\\d{1,2})$").matchEntire(appVersionName)
    ?.groupValues?.drop(1)?.map { it.toInt() }
    ?: error("versionName must be MAJOR.MINOR.PATCH with minor and patch below 100, got $appVersionName")
val keystorePath: String? = System.getenv("ANDROID_KEYSTORE_PATH")

android {
    namespace = "com.hipotech.wavevideo"
    defaultConfig {
        applicationId = "com.hipotech.wavevideo"
        targetSdk = 36
        versionName = appVersionName
        versionCode = versionParts[0] * 10_000 + versionParts[1] * 100 + versionParts[2]
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }
    signingConfigs {
        if (keystorePath != null) {
            create("release") {
                storeFile = file(keystorePath)
                storePassword = System.getenv("ANDROID_KEYSTORE_PASSWORD")
                keyAlias = System.getenv("ANDROID_KEY_ALIAS")
                keyPassword = System.getenv("ANDROID_KEY_PASSWORD")
            }
        }
    }
    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            // Never falls back to the debug key: without secrets the APK stays unsigned.
            signingConfig = signingConfigs.findByName("release")
        }
    }
    buildFeatures {
        compose = true
        buildConfig = true
    }
    lint {
        abortOnError = true
        checkDependencies = true
    }
}

dependencies {
    implementation(project(":core:model"))
    implementation(project(":core:data"))
    implementation(project(":core:playback"))
    implementation(project(":core:ui"))
    implementation(project(":feature:library"))
    implementation(project(":feature:player"))
    implementation(project(":feature:settings"))
    implementation(libs.core.ktx)
    implementation(libs.splashscreen)
    implementation(libs.navigation.compose)
    implementation(libs.hilt.android)
    ksp(libs.hilt.compiler)

    debugImplementation(libs.compose.ui.test.manifest)
    androidTestImplementation(platform(libs.compose.bom))
    androidTestImplementation(libs.compose.ui.test)
    androidTestImplementation(libs.test.runner)
    androidTestImplementation(libs.test.ext)
    androidTestImplementation(libs.room.runtime)
    androidTestImplementation(libs.room.ktx)
}
