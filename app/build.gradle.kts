import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
}

/** A signing value from a Gradle property (`~/.gradle/gradle.properties`, `-P`) or the environment. */
fun signingValue(name: String): String? =
    providers.gradleProperty(name).orElse(providers.environmentVariable(name)).orNull?.takeIf { it.isNotBlank() }

val signingNames = listOf(
    "OFFKA_KEYSTORE_FILE",
    "OFFKA_KEYSTORE_PASSWORD",
    "OFFKA_KEY_ALIAS",
    "OFFKA_KEY_PASSWORD",
)
val signingValues = signingNames.associateWith(::signingValue)
val missingSigningNames = signingNames.filter { signingValues[it] == null }

// Without any of them the release APK is built unsigned; a partial set is a mistake worth stopping for.
if (missingSigningNames.isNotEmpty() && missingSigningNames.size < signingNames.size) {
    throw GradleException("Release signing is incomplete. Missing: ${missingSigningNames.joinToString()}")
}

android {
    namespace = "app.kusz.offka"
    // Compose BOM 2026.12.00 does not build against 37.0.
    compileSdk {
        version = release(37) { minorApiLevel = 1 }
    }
    buildToolsVersion = "37.0.0"

    defaultConfig {
        applicationId = "app.kusz.offka"
        minSdk = 33
        targetSdk = 37
        versionCode = 1
        versionName = "0.1.0"
    }

    signingConfigs {
        if (missingSigningNames.isEmpty()) {
            create("release") {
                storeFile = file(signingValues.getValue("OFFKA_KEYSTORE_FILE")!!)
                storePassword = signingValues["OFFKA_KEYSTORE_PASSWORD"]
                keyAlias = signingValues["OFFKA_KEY_ALIAS"]
                keyPassword = signingValues["OFFKA_KEY_PASSWORD"]
            }
        }
    }

    buildTypes {
        debug {
            applicationIdSuffix = ".debug"
        }
        release {
            isMinifyEnabled = false
            signingConfig = signingConfigs.findByName("release")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    buildFeatures {
        compose = true
    }

    testOptions {
        // android.util.Log in the adapters under test.
        unitTests.isReturnDefaultValues = true
        // The manifest and resources, for Robolectric.
        unitTests.isIncludeAndroidResources = true
    }
}

kotlin {
    compilerOptions {
        jvmTarget = JvmTarget.JVM_17
    }
}

dependencies {
    implementation(project(":core"))
    implementation(libs.kotlinx.coroutines.android)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.datastore.preferences)
    implementation(libs.androidx.car.app)
    // The Car Microphone.
    implementation(libs.androidx.car.app.projected)
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.compose.material3)

    testImplementation(libs.kotlin.test.junit)
    testImplementation(libs.kotlinx.coroutines.test)
    testImplementation(libs.robolectric)
    testImplementation(libs.androidx.car.app.testing)
    testImplementation(platform(libs.androidx.compose.bom))
    testImplementation(libs.androidx.compose.ui.test.junit4)
}
