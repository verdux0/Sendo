import com.android.build.api.artifact.SingleArtifact

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
}

android {
    namespace = "io.github.verdux0.sendo"
    compileSdk = 37

    defaultConfig {
        applicationId = "io.github.verdux0.sendo"
        minSdk = 26
        targetSdk = 36
        versionCode = 14
        versionName = "2.0.0-dev"
    }

    // Clave de desarrollo compartida (keystore/README.md): permite instalar cada APK
    // de la integración continua encima del anterior. No sirve para Google Play.
    signingConfigs {
        create("dev") {
            storeFile = rootProject.file("keystore/sendo-dev.jks")
            storePassword = "sendo-dev"
            keyAlias = "sendo-dev"
            keyPassword = "sendo-dev"
        }
        // Clave propia del dueño (keystore/README.md). La CI la escribe desde los secretos de
        // GitHub; si no está, se usa la de desarrollo y todo sigue funcionando.
        val own = System.getenv("SENDO_KEYSTORE_FILE")?.let { file(it) }?.takeIf { it.exists() }
        if (own != null) {
            create("own") {
                storeFile = own
                storePassword = System.getenv("SENDO_KEYSTORE_PASSWORD")
                keyAlias = System.getenv("SENDO_KEY_ALIAS")
                keyPassword = System.getenv("SENDO_KEY_PASSWORD")
            }
        }
    }
    val signing = signingConfigs.findByName("own") ?: signingConfigs.getByName("dev")

    buildTypes {
        debug {
            signingConfig = signing
        }
        release {
            isMinifyEnabled = false
            signingConfig = signing
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
        isCoreLibraryDesugaringEnabled = true
    }

    buildFeatures {
        compose = true
    }

    packaging {
        resources {
            excludes += setOf(
                "/META-INF/{AL2.0,LGPL2.1}",
                "/META-INF/INDEX.LIST",
                "/META-INF/io.netty.versions.properties",
            )
        }
    }
}

// APK de depuración también en debug-apks/<versión>/, con el commit en el nombre, para no
// confundir unas pruebas con otras. Esa carpeta no va a Git.
androidComponents {
    onVariants(selector().withBuildType("debug")) { variant ->
        val version = variant.outputs.first().versionName.orElse("dev")
        val commit = providers.exec {
            commandLine("git", "rev-parse", "--short", "HEAD")
            isIgnoreExitValue = true
        }.standardOutput.asText.map { it.trim().ifEmpty { "sin-git" } }
        val copy = tasks.register<Copy>("copyDebugApkByVersion") {
            // Sin esto Gradle no vería que el commit ha cambiado y se saltaría la copia.
            inputs.property("commit", commit)
            from(variant.artifacts.get(SingleArtifact.APK)) { include("*.apk") }
            into(rootProject.layout.projectDirectory.dir("debug-apks").dir(version))
            rename { "sendo-${version.get()}-${commit.get()}-debug.apk" }
        }
        tasks.matching { it.name == "assembleDebug" }.configureEach { finalizedBy(copy) }
    }
}

dependencies {
    implementation(project(":core:session"))

    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    implementation(platform(libs.compose.bom))
    implementation(libs.compose.ui)
    implementation(libs.compose.material3)
    implementation(libs.compose.ui.tooling.preview)
    debugImplementation(libs.compose.ui.tooling)
    implementation(libs.kotlinx.coroutines.android)

    coreLibraryDesugaring(libs.desugar.jdk.libs)

    testImplementation(libs.junit)
}
