plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.ksp)
    alias(libs.plugins.hilt)
}

android {
    namespace = "com.medinest.professional"
    compileSdk = 36

    defaultConfig {
        applicationId = "com.medinest.professional"
        minSdk = 26
        targetSdk = 36
        versionCode = 31
        versionName = "2.13.0"
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        vectorDrawables { useSupportLibrary = true }
        // MediNest Cloud (Firebase Auth + Firestore, Doha). The Web API key is a public project identifier, not a
        // secret: access is enforced by Firestore security rules per signed-in account.
        buildConfigField("String", "CLOUD_PROJECT_ID", "\"medinest-nexonic\"")
        // Web OAuth client created by Firebase for "Sign in with Google" (public identifier).
        buildConfigField("String", "CLOUD_WEB_CLIENT_ID", "\"136736986954-4rnq5mtbhq67m8qabhkpfgj2a3qk286s.apps.googleusercontent.com\"")
        buildConfigField("String", "CLOUD_API_KEY", "\"${(project.findProperty("medinestCloudApiKey") as String?) ?: ""}\"")
    }

    // Release signing is read from the environment (CI secrets or the release machine), never from the repository.
    val keystorePath = System.getenv("MEDINEST_KEYSTORE_FILE")
    signingConfigs {
        if (keystorePath != null) create("release") {
            storeFile = file(keystorePath)
            storePassword = System.getenv("MEDINEST_KEYSTORE_PASSWORD")
            keyAlias = System.getenv("MEDINEST_KEY_ALIAS")
            keyPassword = System.getenv("MEDINEST_KEY_PASSWORD")
        }
    }

    buildTypes {
        release {
            if (keystorePath != null) signingConfig = signingConfigs.getByName("release")
            isShrinkResources = true
            isMinifyEnabled = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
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
    sourceSets["androidTest"].assets.srcDir("$projectDir/schemas")
    lint {
        // This androidx lifecycle lint check has crashed with newer Kotlin sources; the app uses no LiveData.
        disable += "NullSafeMutableLiveData"
        // Urdu (values-ur) provides localized shell/clinical chrome and intentionally falls back to default English strings.
        disable += "MissingTranslation"
    }
    packaging { resources.excludes += "/META-INF/{AL2.0,LGPL2.1}" }
    // Direct-download APKs: one per chip type (most phones need arm64-v8a only) plus a universal fallback.
    // Google Play uses the App Bundle, which already delivers only the matching chip type.
    splits {
        abi {
            // Only when asked (-PabiSplits): AGP cannot build split APKs and an App Bundle in the same invocation.
            isEnable = project.hasProperty("abiSplits")
            reset()
            include("arm64-v8a", "armeabi-v7a", "x86_64", "x86")
            isUniversalApk = true
        }
    }
}

ksp {
    arg("room.schemaLocation", "$projectDir/schemas")
}

dependencies {
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.activity.compose)
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.ui.graphics)
    implementation(libs.androidx.compose.ui.tooling.preview)
    implementation(libs.androidx.compose.material3)
    implementation(libs.androidx.compose.material.icons.core)
    implementation(libs.androidx.navigation.compose)
    implementation(libs.androidx.room.runtime)
    implementation(libs.androidx.room.ktx)
    implementation(libs.litertlm.android)
    ksp(libs.androidx.room.compiler)
    implementation(libs.androidx.datastore.preferences)
    implementation(libs.hilt.android)
    ksp(libs.hilt.compiler)
    // Keeps Hilt's Kotlin metadata reader in step with the project's Kotlin version.
    ksp("org.jetbrains.kotlin:kotlin-metadata-jvm:${libs.versions.kotlin.get()}")
    implementation(libs.hilt.navigation.compose)
    implementation(libs.kotlinx.coroutines.android)
    implementation(libs.androidx.work.runtime)
    implementation(libs.hilt.work)
    ksp(libs.hilt.work.compiler)
    // On-device OCR (bundled model): document images never leave the device.
    implementation(libs.mlkit.text.recognition)
    implementation(libs.okhttp)
    implementation(libs.sqlcipher.android)
    implementation(libs.androidx.sqlite)
    implementation(libs.androidx.biometric)
    implementation(libs.androidx.fragment)
    implementation(libs.tink.android)
    implementation(libs.zip4j)
    implementation(libs.play.services.auth)
    implementation(libs.zxing.core)
    implementation(libs.androidx.health.connect)
    implementation(libs.androidx.credentials)
    implementation(libs.androidx.credentials.play)
    implementation(libs.googleid)

    testImplementation(libs.junit)
    testImplementation(libs.mockk)
    testImplementation(libs.kotlinx.coroutines.test)
    testImplementation(libs.okhttp.mockwebserver)
    // Real org.json for JVM tests (android.jar only has stubs).
    testImplementation(libs.org.json)

    androidTestImplementation(libs.androidx.junit)
    androidTestImplementation(libs.androidx.espresso.core)
    androidTestImplementation(libs.androidx.room.testing)
    androidTestImplementation(libs.androidx.work.testing)
    androidTestImplementation(libs.kotlinx.coroutines.test)
    androidTestImplementation(platform(libs.androidx.compose.bom))
    androidTestImplementation(libs.androidx.compose.ui.test.junit4)
    debugImplementation(libs.androidx.compose.ui.tooling)
    debugImplementation(libs.androidx.compose.ui.test.manifest)
}
