import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.kotlin.serialization)
    alias(libs.plugins.ksp)
}

/** Environment variable, else local.properties (git-ignored), else empty. Quotes/backslashes stripped. */
fun secret(name: String): String {
    val local = Properties().apply {
        rootProject.file("local.properties").takeIf { it.exists() }?.inputStream()?.use { load(it) }
    }
    return (System.getenv(name) ?: local.getProperty(name) ?: "").trim().replace("\"", "").replace("\\", "")
}

android {
    namespace = "com.outsmart247.scanner"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.outsmart247.scanner"
        minSdk = 26
        targetSdk = 35
        // Each GitHub build gets a higher version (its run number), which is what the in-app updater compares.
        val build = System.getenv("GITHUB_RUN_NUMBER")?.toIntOrNull() ?: 1
        versionCode = build
        versionName = "0.1.$build"

        // Sheet connection baked in at build time, never stored in the code.
        // On GitHub these come from the repo's Actions secrets; locally from env vars or local.properties.
        buildConfigField("String", "SHEET_WEB_APP_URL", "\"${secret("SHEET_WEB_APP_URL")}\"")
        buildConfigField("String", "SHEET_API_KEY", "\"${secret("SHEET_API_KEY")}\"")

        // In-app updates: latest GitHub release of this (private) repo, read with a read-only token.
        buildConfigField("String", "UPDATE_REPO", "\"RusselHarveyMercadoIV/outsmart247-scanner\"")
        buildConfigField("String", "UPDATE_TOKEN", "\"${secret("UPDATE_TOKEN")}\"")
    }

    // Fixed debug key (committed) so every GitHub build installs as an update over the previous one
    // instead of forcing an uninstall, which would wipe unsent sales on the phone.
    signingConfigs {
        getByName("debug") {
            storeFile = rootProject.file("keystore/debug.jks")
            storePassword = "android"
            keyAlias = "androiddebugkey"
            keyPassword = "android"
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions {
        jvmTarget = "17"
    }
    buildFeatures {
        compose = true
        buildConfig = true
    }
}

ksp {
    arg("room.schemaLocation", "$projectDir/schemas")
}

dependencies {
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.activity.compose)
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.ui.tooling.preview)
    implementation(libs.androidx.compose.material3)
    implementation(libs.androidx.compose.material.icons)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.navigation.compose)
    implementation(libs.androidx.room.runtime)
    implementation(libs.androidx.room.ktx)
    ksp(libs.androidx.room.compiler)
    implementation(libs.androidx.datastore.preferences)
    implementation(libs.androidx.work.runtime)
    implementation(libs.androidx.camera.camera2)
    implementation(libs.androidx.camera.lifecycle)
    implementation(libs.androidx.camera.view)
    implementation(libs.mlkit.barcode) // bundled model: works offline, no Play Services download
    implementation(libs.okhttp)
    implementation(libs.kotlinx.serialization.json)
    implementation(libs.kotlinx.coroutines.android)
    debugImplementation(libs.androidx.compose.ui.tooling)

    testImplementation(libs.junit)
}
