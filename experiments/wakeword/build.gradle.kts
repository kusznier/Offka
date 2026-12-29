plugins { alias(libs.plugins.android.application) }

android {
    sourceSets["main"].java.srcDir("detector/java")
    sourceSets["debug"].assets.srcDir("training/local/assets")
    namespace = "app.kusz.wakeprobe"
    compileSdk { version = release(37) { minorApiLevel = 1 } }
    defaultConfig {
        applicationId = "app.kusz.wakeprobe"
        minSdk = 37
        targetSdk = 37
    }
}

dependencies {
    implementation("com.google.ai.edge.litert:litert:1.4.0")
}
