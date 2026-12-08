// Accompanist Lyrics UI 2.0.0-rc.4 (github.com/6xingyv/accompanist-lyrics-ui,
// Apache-2.0, see LICENSE) as Android source: commonMain + androidMain merged,
// expect/actual pairs collapsed. Resona changes are listed in RESONA_CHANGES.md.
plugins {
    alias(libs.plugins.android.library)
    alias(libs.plugins.compose.compiler)
}

android {
    namespace = "com.mocharealm.accompanist.lyrics.ui"
    compileSdk = 37
    compileSdkMinor = 2
    defaultConfig {
        minSdk = 26
        consumerProguardFiles("consumer-rules.pro")
    }
    buildFeatures { compose = true }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_21
        targetCompatibility = JavaVersion.VERSION_21
    }
}

kotlin { jvmToolchain(21) }

dependencies {
    implementation(libs.compose.runtime)
    implementation(libs.compose.foundation)
    implementation(libs.compose.ui)
    implementation(libs.material3)
    api(libs.accompanist.lyrics.core)
    implementation("com.mocharealm.gaze:capsule:2.1.1-patch2")
    implementation("androidx.tracing:tracing:2.0.5")
}
