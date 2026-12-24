plugins {
    alias(libs.plugins.android.library)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.ksp)
    alias(libs.plugins.hilt)
}

android { namespace = "com.hipotech.wavevideo.playback" }

dependencies {
    api(project(":core:model"))
    api(project(":core:data"))
    api(libs.media3.exoplayer)
    api(libs.media3.session)
    implementation(libs.annotation.experimental)
    implementation(libs.coroutines.guava)
    implementation(libs.hilt.android)
    ksp(libs.hilt.compiler)
}
