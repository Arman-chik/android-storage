plugins {
    alias(libs.plugins.android.application)
}

android {
    namespace = "ru.vsu.cs.storage"
    compileSdk = 37

    defaultConfig {
        applicationId = "ru.vsu.cs.storage"
        minSdk = 26
        targetSdk = 36
        versionCode = 1
        versionName = "1.0"
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_11
        targetCompatibility = JavaVersion.VERSION_11
    }

    buildFeatures {
        viewBinding = true
    }
}

dependencies {
    implementation(libs.androidx.activity)
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.lifecycle.runtime.ktx)
}
