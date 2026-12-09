plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

// Versão do GeckoView (motor do Firefox). Pode ser trocada com -PgeckoVersion=...
val geckoVersion = (findProperty("geckoVersion") as String?) ?: "147.0.20260105210555"
val runNumber = (System.getenv("GITHUB_RUN_NUMBER") ?: "1").toInt()
val repoName = System.getenv("GITHUB_REPOSITORY") ?: ""

android {
    namespace = "com.lu.browser"
    compileSdk = 36

    defaultConfig {
        applicationId = "com.lu.browser"
        minSdk = 26
        targetSdk = 34
        versionCode = runNumber
        versionName = "1.0.$runNumber"
        ndk { abiFilters += listOf("arm64-v8a") }
        buildConfigField("String", "GITHUB_REPO", "\"$repoName\"")
    }

    signingConfigs {
        create("release") {
            storeFile = file("release.keystore")
            storeType = "pkcs12"
            storePassword = "lubrowser"
            keyAlias = "lubrowser"
            keyPassword = "lubrowser"
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            signingConfig = signingConfigs.getByName("release")
        }
    }

    buildFeatures { buildConfig = true }

    // Sem isso a pasta "_locales" das extensões (uBlock etc.) seria descartada do APK
    androidResources {
        ignoreAssetsPattern = "!.svn:!.git:!.ds_store:!*.scc:!CVS:!thumbs.db:!picasa.ini:!*~"
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }
}

dependencies {
    implementation("org.mozilla.geckoview:geckoview-omni:$geckoVersion")
    implementation("androidx.appcompat:appcompat:1.7.0")
    implementation("androidx.core:core-ktx:1.15.0")
    implementation("androidx.preference:preference-ktx:1.2.1")
}
