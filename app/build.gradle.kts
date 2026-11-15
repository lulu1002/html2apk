plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}
android {
    namespace = "com.lu.livealert"
    compileSdk = 34
    defaultConfig {
        applicationId = "com.lu.livealert"
        minSdk = 26
        targetSdk = 34
        // sobe sozinho a cada build do GitHub Actions
        versionCode = (System.getenv("GITHUB_RUN_NUMBER") ?: "1").toInt()
        versionName = "1.0." + (System.getenv("GITHUB_RUN_NUMBER") ?: "1")
    }
    signingConfigs {
        create("fixed") {
            storeFile = file("lives.p12")
            storeType = "pkcs12"
            storePassword = "livealert123"
            keyAlias = "lives"
            keyPassword = "livealert123"
        }
    }
    buildTypes {
        release { signingConfig = signingConfigs.getByName("fixed"); isMinifyEnabled = false }
        debug { signingConfig = signingConfigs.getByName("fixed") }
    }
    compileOptions { sourceCompatibility = JavaVersion.VERSION_17; targetCompatibility = JavaVersion.VERSION_17 }
    kotlinOptions { jvmTarget = "17" }
    lint { abortOnError = false; checkReleaseBuilds = false }
}
