import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    alias(libs.plugins.android.library)
}

android {
    namespace = "app.bolbol.tv.core.cast"
    compileSdk = libs.versions.compileSdk.get().toInt()
    // Only the phone app uses this module (docs/phone.md), so it may ask for more than the box's API 23.
    defaultConfig { minSdk = 24 }
    testOptions { unitTests.isReturnDefaultValues = true } // android.util.Log
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}

kotlin { compilerOptions { jvmTarget.set(JvmTarget.JVM_17) } }

dependencies {
    api(project(":core:model"))
    implementation(project(":core:player")) // subtitle parser, progress-save rules, media HTTP client
    implementation(project(":core:lanremote")) // LAN address
    implementation(libs.androidx.core.ktx)
    implementation(libs.kotlinx.coroutines.android)
    implementation(libs.nanohttpd)
    implementation(libs.okhttp)
    implementation(libs.play.services.cast.framework)
    implementation(libs.androidx.mediarouter)
    testImplementation(libs.junit)
    testImplementation(libs.kotlinx.coroutines.test)
    testImplementation(libs.okhttp.mockwebserver)
}
