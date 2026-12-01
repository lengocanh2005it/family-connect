plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.kotlin.serialization)
    alias(libs.plugins.ksp)
    alias(libs.plugins.hilt)
}

val env: Map<String, String> = rootProject.file(".env").takeIf { it.exists() }
    ?.readLines()
    ?.map { it.trim() }
    ?.filter { it.isNotEmpty() && !it.startsWith("#") && "=" in it }
    ?.associate { line ->
        val (key, value) = line.split("=", limit = 2)
        key.trim() to value.trim().removeSurrounding("\"").removeSurrounding("'")
    }
    .orEmpty()

// Release settings come from a Gradle property (-PNAME=...) or an environment variable,
// so CI can pass secrets without writing them to a file. Nothing here is committed.
fun releaseSetting(name: String): String? =
    (providers.gradleProperty(name).orNull ?: providers.environmentVariable(name).orNull)
        ?.takeIf { it.isNotBlank() }

val releaseApiBaseUrl = (releaseSetting("RELEASE_API_BASE_URL") ?: "https://api.example.com/")
    .let { if (it.endsWith("/")) it else "$it/" }
require(releaseApiBaseUrl.startsWith("https://")) {
    "RELEASE_API_BASE_URL must use https:// (cleartext is off in release builds)"
}
val releaseKeystorePath = releaseSetting("ANDROID_KEYSTORE_PATH")

android {
    namespace = "com.familyconnect.app"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.familyconnect.app"
        minSdk = 26
        targetSdk = 35
        // CI derives both from the git tag (see .github/workflows/release.yml).
        versionCode = releaseSetting("APP_VERSION_CODE")?.toInt() ?: 1
        versionName = releaseSetting("APP_VERSION_NAME") ?: "0.1.0"
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }

    signingConfigs {
        // Only created when a keystore is supplied; without one, assembleRelease
        // still builds an unsigned APK (used by lint and Android CI).
        if (releaseKeystorePath != null) {
            create("release") {
                storeFile = file(releaseKeystorePath)
                storePassword = releaseSetting("ANDROID_KEYSTORE_PASSWORD")
                keyAlias = releaseSetting("ANDROID_KEY_ALIAS")
                keyPassword = releaseSetting("ANDROID_KEY_PASSWORD")
            }
        }
    }

    buildTypes {
        debug {
            val debugUrl = env["API_BASE_URL"] ?: "http://10.0.2.2:3000/"
            buildConfigField("String", "API_BASE_URL", "\"$debugUrl\"")
        }
        release {
            isMinifyEnabled = false
            buildConfigField("String", "API_BASE_URL", "\"$releaseApiBaseUrl\"")
            signingConfigs.findByName("release")?.let { signingConfig = it }
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }

    buildFeatures {
        compose = true
        buildConfig = true
    }
}

dependencies {
    testImplementation(libs.junit)
    testImplementation(libs.mockk)
    testImplementation(libs.turbine)
    testImplementation(libs.kotlinx.coroutines.test)
    testImplementation(libs.okhttp.mockwebserver)

    implementation(libs.lottie.compose)
    implementation(libs.lucide.compose)
    implementation(platform(libs.compose.bom))
    implementation(libs.compose.ui)
    implementation(libs.compose.ui.tooling.preview)
    implementation(libs.compose.material3)
    debugImplementation(libs.compose.ui.tooling)
    debugImplementation(libs.compose.ui.test.manifest)
    androidTestImplementation(platform(libs.compose.bom))
    androidTestImplementation(libs.compose.ui.test.junit4)
    androidTestImplementation(libs.androidx.test.runner)
    androidTestImplementation(libs.androidx.test.espresso.core)

    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.navigation.compose)

    implementation(libs.hilt.android)
    ksp(libs.hilt.compiler)
    implementation(libs.hilt.navigation.compose)

    implementation(libs.retrofit)
    implementation(libs.retrofit.kotlinx.serialization)
    implementation(libs.okhttp)
    implementation(libs.okhttp.logging)
    implementation(libs.kotlinx.serialization.json)
    implementation(libs.androidx.datastore.preferences)
    implementation(libs.maplibre)
    implementation(libs.play.services.location)
}
