plugins {
    alias(libs.plugins.android.library)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.ksp)
    alias(libs.plugins.hilt)
}

android {
    namespace = "com.hipotech.wavevideo.player"
    buildFeatures { compose = true }
}

dependencies {
    implementation(project(":core:data"))
    implementation(project(":core:ui"))
    implementation(project(":core:playback"))
    implementation(libs.media3.ui)
    implementation(libs.core.ktx)
    implementation(libs.coroutines.guava)
    implementation(libs.lifecycle.viewmodel.compose)
    implementation(libs.annotation.experimental)
    implementation(libs.hilt.android)
    implementation(libs.hilt.navigation.compose)
    ksp(libs.hilt.compiler)
}
