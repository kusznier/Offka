import org.jetbrains.kotlin.gradle.dsl.JvmTarget
import java.security.MessageDigest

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

val balanced = providers.gradleProperty("wakeBalanced").orNull in setOf("", "true")
val wakeListening = balanced || providers.gradleProperty("wakeListening").orNull in setOf("", "true")
val trialFiles = File(System.getProperty("user.home"), "Library/Application Support/OFFKA/balanced-v7b-assets")
val nativeTrial = file("../experiments/wakeword/build/balanced")
if (balanced) {
    tasks.matching { it.name == "preDebugBuild" }.configureEach {
        val privateDir = trialFiles
        val compiled = nativeTrial
        doFirst {
            val expected = setOf("offka.tflite", "offka.check", "offka.sha256", "offka.rule")
            check(privateDir.list()?.toSet() == expected && expected.all { privateDir.resolve(it).isFile })
            check(compiled.resolve("notices").list()?.toSet() == setOf("balanced-licenses.txt"))
            check(compiled.resolve("jni/arm64-v8a/libbalanced.so").isFile)
            val digest = MessageDigest.getInstance("SHA-256")
            check(digest.digest(privateDir.resolve("offka.tflite").readBytes()).toHexString() ==
                "1b3ddaf28b5f097c51f4468a912583e54631d0306ea201790aee1c269a8e8bfb")
        }
    }
}
android {
    sourceSets {
        if (wakeListening) getByName("testDebug").kotlin.apply {
            srcDir("src/wakeTest/kotlin")
            srcDir(if (balanced) "src/balancedTest/kotlin" else "src/dftTest/kotlin")
        }
        getByName("release").kotlin.srcDir("src/noWake/kotlin")
        getByName("debug") {
            if (wakeListening) {
                kotlin.srcDir("src/wake/kotlin")
                manifest.srcFile("src/wake/AndroidManifest.xml")
                java.srcDir("../experiments/wakeword/detector/java")
                if (balanced) {
                    kotlin.srcDir("src/balanced/kotlin")
                    assets.srcDir(trialFiles)
                    assets.srcDir(nativeTrial.resolve("notices"))
                    jniLibs.srcDir(nativeTrial.resolve("jni"))
                } else {
                    kotlin.srcDir("src/dft/kotlin")
                    assets.srcDir(providers.gradleProperty("wakeAssets").orElse("../experiments/wakeword/training/local/assets").get())
                }
            } else kotlin.srcDir("src/noWake/kotlin")
        }
    }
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
        versionCode = 4
        versionName = "0.2.2-operit.1"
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
            manifestPlaceholders["balanced"] = balanced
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
    if (wakeListening) debugImplementation("com.google.ai.edge.litert:litert:1.4.0")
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
