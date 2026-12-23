// Código partilhado entre a app do telemóvel e a do relógio:
// pontos GPS, ler/escrever GPX, guardar percursos, contas do "seguir percurso"
// e o envio de percursos entre telemóvel e relógio.
plugins {
    alias(libs.plugins.android.library)
}

android {
    namespace = "com.advguard.core"
    compileSdk {
        version = release(37) {
            minorApiLevel = 1
        }
    }

    defaultConfig {
        minSdk = 26
        consumerProguardFiles("consumer-rules.pro")
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}

kotlin {
    jvmToolchain(17)
}

dependencies {
    implementation(libs.kotlinx.coroutines.android)
    api(libs.play.services.wearable)
    api(libs.kotlinx.coroutines.play.services)
    testImplementation(libs.junit)
    testImplementation(libs.kotlinx.coroutines.test)
}
