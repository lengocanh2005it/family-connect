import java.net.URI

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

android {
    namespace = "com.familyconnect.app"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.familyconnect.app"
        minSdk = 26
        targetSdk = 35
        versionCode = 1
        versionName = "0.1.0"
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        // Opened by the "Update required" screen (426 APP_UPDATE_REQUIRED). Override with APP_UPDATE_URL in .env.
        val updateUrl = env["APP_UPDATE_URL"] ?: "https://play.google.com/store/apps/details?id=com.familyconnect.app"
        buildConfigField("String", "APP_UPDATE_URL", "\"$updateUrl\"")
    }

    buildTypes {
        debug {
            val debugUrl = env["API_BASE_URL"] ?: "http://10.0.2.2:3000/"
            buildConfigField("String", "API_BASE_URL", "\"$debugUrl\"")
            manifestPlaceholders["inviteHost"] = URI(debugUrl).host
        }
        release {
            isMinifyEnabled = false
            val releaseUrl = "https://api.example.com/"
            buildConfigField("String", "API_BASE_URL", "\"$releaseUrl\"")
            // The verified invite link host is the API host, like the QR (InviteQrPayload).
            manifestPlaceholders["inviteHost"] = URI(releaseUrl).host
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

    // GoldenContractTest decodes the API's golden responses (#158). Declaring the
    // folder as an input reruns the unit tests when a golden file changes.
    testOptions {
        unitTests.all { test ->
            val golden = rootProject.file("../contracts/golden")
            test.systemProperty("contracts.golden.dir", golden.absolutePath)
            test.inputs.dir(golden).withPathSensitivity(PathSensitivity.RELATIVE)
        }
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
    implementation(libs.androidx.lifecycle.process)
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
    implementation(libs.zxing.core)
    implementation(libs.play.services.code.scanner)
}
