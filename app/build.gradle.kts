plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
}

android {
    namespace = "com.advguard.app"
    compileSdk {
        version = release(37) {
            minorApiLevel = 1
        }
    }

    defaultConfig {
        applicationId = "com.advguard.app"
        minSdk = 26
        targetSdk = 36
        versionCode = 5
        versionName = "0.4.1"

        // Só telemóveis de 64 bits (todos os Android dos últimos ~8 anos): APK muito mais pequeno.
        ndk { abiFilters += listOf("arm64-v8a") }

        // Ligação ao Supabase (em gradle.properties). A chave "publishable" é feita para ir dentro de apps.
        buildConfigField("String", "SUPABASE_URL", "\"${providers.gradleProperty("supabaseUrl").getOrElse("")}\"")
        buildConfigField("String", "WEB_URL", "\"${providers.gradleProperty("webUrl").getOrElse("")}\"")
        buildConfigField("String", "SUPABASE_KEY", "\"${providers.gradleProperty("supabaseKey").getOrElse("")}\"")
    }

    signingConfigs {
        // Chave fixa de desenvolvimento: assim cada APK nova instala por cima da anterior.
        getByName("debug") {
            storeFile = file("debug.keystore")
            storePassword = "android"
            keyAlias = "androiddebugkey"
            keyPassword = "android"
        }
    }

    buildTypes {
        debug {
            signingConfig = signingConfigs.getByName("debug")
        }
        release {
            // Versão final: tira código e recursos que não se usam.
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            signingConfig = signingConfigs.getByName("debug")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }
}

kotlin {
    jvmToolchain(17)
}

dependencies {
    implementation(project(":core"))
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.lifecycle.service)
    implementation(platform(libs.compose.bom))
    implementation(libs.compose.ui)
    implementation(libs.compose.material3)
    implementation(libs.compose.material.icons)
    implementation(libs.compose.ui.tooling.preview)
    debugImplementation(libs.compose.ui.tooling)
    implementation(libs.kotlinx.coroutines.android)
    implementation(libs.maplibre.android)
}
