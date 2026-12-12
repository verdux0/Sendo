plugins {
    alias(libs.plugins.android.library)
}

android {
    namespace = "io.github.verdux0.sendo.core.session"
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
    api(project(":core:network"))
    api(project(":core:server"))
    api(project(":core:qr"))
    api(project(":core:data"))
    api(project(":core:chat"))
    implementation(libs.kotlinx.coroutines.core)
    implementation(libs.kotlinx.serialization.json)
    testImplementation(libs.junit)
    testImplementation(libs.kotlinx.coroutines.test)
}
