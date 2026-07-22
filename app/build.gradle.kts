plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

android {
    namespace = "com.peaks.tracker"
    compileSdk = 34

    defaultConfig {
        applicationId = "com.peaks.tracker"
        minSdk = 26
        targetSdk = 34
        versionCode = 5
        versionName = "2.3"
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }

    composeOptions {
        kotlinCompilerExtensionVersion = "1.5.12"
    }

    signingConfigs {
        create("release") {
            // Prefer project keystore; fall back to Android debug keystore so assembleRelease always signs.
            // Override via env: PEAKS_STORE_FILE, PEAKS_STORE_PASSWORD, PEAKS_KEY_ALIAS, PEAKS_KEY_PASSWORD
            val projectStore = rootProject.file("keystore/peaks-release.jks")
            val envStore = System.getenv("PEAKS_STORE_FILE")
            val debugStore = file("${System.getProperty("user.home")}/.android/debug.keystore")
            val resolved = when {
                envStore != null && file(envStore).exists() -> file(envStore)
                projectStore.exists() -> projectStore
                debugStore.exists() -> debugStore
                else -> projectStore
            }
            storeFile = resolved
            val usingDebug = resolved.absolutePath.endsWith("debug.keystore")
            storePassword = System.getenv("PEAKS_STORE_PASSWORD")
                ?: if (usingDebug) "android" else "peaks-tracker-release"
            keyAlias = System.getenv("PEAKS_KEY_ALIAS")
                ?: if (usingDebug) "androiddebugkey" else "peaks"
            keyPassword = System.getenv("PEAKS_KEY_PASSWORD")
                ?: if (usingDebug) "android" else "peaks-tracker-release"
        }
    }

    buildTypes {
        debug {
            isMinifyEnabled = false
            applicationIdSuffix = ".debug"
            versionNameSuffix = "-debug"
        }
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            signingConfig = signingConfigs.getByName("release")
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    kotlinOptions {
        jvmTarget = "17"
    }

    packaging {
        resources {
            excludes += "/META-INF/{AL2.0,LGPL2.1}"
        }
    }
}

dependencies {
    val composeBom = platform("androidx.compose:compose-bom:2024.02.00")
    implementation(composeBom)
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-extended")
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.ui:ui-tooling-preview")
    implementation("androidx.compose.foundation:foundation")
    implementation("androidx.activity:activity-compose:1.8.2")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.7.0")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.7.0")
    implementation("androidx.navigation:navigation-compose:2.7.7")
    implementation("androidx.core:core-ktx:1.12.0")

    implementation("com.google.android.material:material:1.11.0")

    // osmdroid for OpenStreetMap
    implementation("org.osmdroid:osmdroid-android:6.1.18")
    // MBTiles support for offline maps (included in osmdroid-android)
    // implementation("org.osmdroid:osmdroid-mbtiles:6.1.18")

    // Retrofit for APIs (Overpass + Open-Elevation + Nominatim + OSRM)
    implementation("com.squareup.retrofit2:retrofit:2.9.0")
    implementation("com.squareup.retrofit2:converter-gson:2.9.0")
    implementation("com.squareup.okhttp3:logging-interceptor:4.12.0")

    // Coroutines
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.7.3")

    // Lifecycle
    implementation("androidx.lifecycle:lifecycle-runtime-ktx:2.7.0")
    implementation("androidx.lifecycle:lifecycle-process:2.7.0")
}
