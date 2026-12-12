plugins {
    alias(libs.plugins.android.library)
}

android {
    namespace = "io.github.verdux0.sendo.core.data"
    compileSdk = 37

    defaultConfig {
        minSdk = 26
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}

dependencies {
    implementation(libs.datastore.preferences)
    testImplementation(libs.junit)
}
