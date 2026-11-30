plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.kotlin.compose)
}

val runNumber = (System.getenv("GITHUB_RUN_NUMBER") ?: "1").toInt()

android {
    namespace = "dev.afkscreen"
    compileSdk = 35
    buildToolsVersion = "35.0.0"

    defaultConfig {
        applicationId = "com.hiderlab.vd"
        minSdk = 26
        targetSdk = 35
        versionCode = runNumber
        versionName = System.getenv("APP_VERSION") ?: project.property("appVersion").toString()
    }

    buildFeatures {
        compose = true
        aidl = true
        buildConfig = true
    }

    signingConfigs {
        create("hider") {
            storeFile = file("hiderlab.jks")
            storePassword = "hiderlab123"
            keyAlias = "hiderlab"
            keyPassword = "hiderlab123"
        }
    }

    buildTypes {
        getByName("debug") {
            signingConfig = signingConfigs.getByName("hider")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }
}

dependencies {
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.material3)
    implementation(libs.androidx.compose.material.icons.core)
    implementation(libs.androidx.datastore.preferences)
    implementation(libs.kotlinx.coroutines.android)
    implementation(libs.shizuku.api)
    implementation(libs.shizuku.provider)
    implementation(libs.hidden.api.bypass)
    implementation(libs.androidx.lifecycle.viewmodel.ktx)
    implementation(libs.libsu.core)
    implementation(libs.libsu.service)
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.json:json:20240303")
}
