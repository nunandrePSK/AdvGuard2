// App AdvGuard para relógios Wear OS (Galaxy Watch 5 Pro, Watch Ultra...).
// Só grava percursos e segue um percurso com alarme. Partilha o código de "core" com o telemóvel.
plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
}

android {
    namespace = "com.advguard.wear"
    compileSdk {
        version = release(37) {
            minorApiLevel = 1
        }
    }

    defaultConfig {
        // O mesmo nome de pacote da app do telemóvel: é isso que deixa os dois trocarem percursos.
        applicationId = "com.advguard.app"
        minSdk = 30          // Wear OS 3 ou mais recente
        targetSdk = 36
        versionCode = 2
        versionName = "0.1.1-wear"
    }

    signingConfigs {
        // A mesma chave da app do telemóvel (também é preciso para trocarem percursos).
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
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"))
            signingConfig = signingConfigs.getByName("debug")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    buildFeatures {
        compose = true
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
    implementation(libs.wear.compose.material3)
    implementation(libs.wear.compose.foundation)
    implementation(libs.wear.ongoing)
    implementation(libs.play.services.location)
    implementation(libs.kotlinx.coroutines.android)
}
