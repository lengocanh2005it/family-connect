import java.net.URI
import java.util.Properties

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

val localProperties = Properties().apply {
    rootProject.file("local.properties").takeIf { it.isFile }?.inputStream()?.use { load(it) }
}

fun releaseProperty(name: String): String? =
    sequenceOf(System.getenv(name), providers.gradleProperty(name).orNull, localProperties.getProperty(name))
        .firstOrNull { !it.isNullOrBlank() }

val releaseUrl = (releaseProperty("RELEASE_API_BASE_URL") ?: "https://api.ngocanh2005it.site/")
    .trimEnd('/') + "/"
val releaseUri = URI(releaseUrl)
require(releaseUri.scheme == "https" && releaseUri.host != null && releaseUri.path == "/" &&
    releaseUri.userInfo == null && releaseUri.query == null && releaseUri.fragment == null) {
    "RELEASE_API_BASE_URL must be an HTTPS base URL (https://<domain>/)."
}
val releaseStoreFile = releaseProperty("RELEASE_STORE_FILE")
val releaseStorePassword = releaseProperty("RELEASE_STORE_PASSWORD")
val releaseKeyAlias = releaseProperty("RELEASE_KEY_ALIAS")
val releaseKeyPassword = releaseProperty("RELEASE_KEY_PASSWORD")
val hasReleaseSigning = listOf(releaseStoreFile, releaseStorePassword, releaseKeyAlias, releaseKeyPassword)
    .all { it != null }
val mapsApiKey = releaseProperty("MAPS_API_KEY").orEmpty()

android {
    namespace = "com.familyconnect.app"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.familyconnect.app"
        minSdk = 26
        targetSdk = 35
        versionCode = 1
        versionName = "1.0.0"
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        buildConfigField("String", "MAPS_API_KEY", "\"${mapsApiKey.replace("\\", "\\\\").replace("\"", "\\\"")}\"")
    }

    signingConfigs {
        create("release") {
            if (hasReleaseSigning) {
                storeFile = rootProject.file(requireNotNull(releaseStoreFile))
                storePassword = releaseStorePassword
                keyAlias = releaseKeyAlias
                keyPassword = releaseKeyPassword
            }
        }
    }

    buildTypes {
        debug {
            val debugUrl = env["API_BASE_URL"] ?: "http://10.0.2.2:3000/"
            buildConfigField("String", "API_BASE_URL", "\"$debugUrl\"")
            buildConfigField("String", "APP_LINK_HOST", "\"sandbox-api.ngocanh2005it.site\"")
            buildConfigField("boolean", "BACKGROUND_SHARING", "true")
            manifestPlaceholders["APP_LINK_HOST"] = "sandbox-api.ngocanh2005it.site"
        }
        release {
            isMinifyEnabled = false
            buildConfigField("String", "API_BASE_URL", "\"$releaseUrl\"")
            buildConfigField("String", "APP_LINK_HOST", "\"${releaseUri.host}\"")
            buildConfigField("boolean", "BACKGROUND_SHARING", "false")
            manifestPlaceholders["APP_LINK_HOST"] = releaseUri.host
            if (hasReleaseSigning) {
                signingConfig = signingConfigs.getByName("release")
            }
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
            // ReplayEntry (#98) reads these variables inside the test worker. Declaring them,
            // the files they name and the report folder makes a changed experiment re-run
            // instead of staying UP-TO-DATE with a stale or missing report.
            for (name in listOf("REPLAY_FIXTURE", "REPLAY_CONFIG", "REPLAY_OUT")) {
                test.inputs.property(name, providers.environmentVariable(name).orElse(""))
            }
            for (name in listOf("REPLAY_FIXTURE", "REPLAY_CONFIG")) {
                providers.environmentVariable(name).orNull?.let {
                    test.inputs.files(file(it)).withPathSensitivity(PathSensitivity.NONE)
                }
            }
            test.outputs.dir(layout.buildDirectory.dir("replay"))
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
    implementation(libs.androidx.appcompat)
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
    implementation(libs.coil.compose)
    implementation(libs.coil.network.okhttp)
    implementation(libs.androidx.datastore.preferences)
    implementation(libs.maplibre)
    implementation(libs.play.services.location)
    implementation(libs.play.services.code.scanner)
    implementation(libs.zxing.core)

    implementation(libs.androidx.room.runtime)
    implementation(libs.androidx.room.ktx)
    ksp(libs.androidx.room.compiler)

    implementation(libs.androidx.work.runtime.ktx)
    implementation(libs.androidx.hilt.work)
    ksp(libs.androidx.hilt.compiler)
}
