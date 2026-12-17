plugins {
    alias(libs.plugins.android.library)
}

android {
    namespace = "com.smap.core.designsystem"
    compileSdk = 36

    defaultConfig {
        minSdk = 26
    }
}
