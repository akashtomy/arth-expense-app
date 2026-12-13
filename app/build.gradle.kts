plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}

android {
    namespace = "com.arth.app"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.arth.app"
        minSdk = 26
        targetSdk = 35
        versionCode = 11
        versionName = "0.8.0"
    }

    // One fixed test key, so every GitHub build installs as an update over the previous one.
    // For test builds only; a Play Store release uses a private key kept outside the repository.
    signingConfigs {
        create("test") {
            storeFile = file("arth-test.keystore")
            storePassword = "arthtest"
            keyAlias = "arthtest"
            keyPassword = "arthtest"
        }
    }

    flavorDimensions += "capture"
    productFlavors {
        // Full: reads payment notifications and bank SMS automatically.
        create("full") {
            dimension = "capture"
            buildConfigField("boolean", "CAPTURE_ENABLED", "true")
        }
        // Lite: no SMS or notification access, so it installs from a browser. Reads bank emails from Gmail.
        create("lite") {
            dimension = "capture"
            // Same package as Full, so Google sign-in for Gmail works with the one OAuth client.
            resValue("string", "app_name", "Arth Lite")
            buildConfigField("boolean", "CAPTURE_ENABLED", "false")
        }
    }

    buildTypes {
        debug {
            signingConfig = signingConfigs.getByName("test")
        }
        release {
            isMinifyEnabled = false
            // Test builds are signed with the debug key so they install directly on a phone.
            signingConfig = signingConfigs.getByName("test")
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
    packaging {
        resources.excludes += "/META-INF/{AL2.0,LGPL2.1}"
    }
}

dependencies {
    val composeBom = platform("androidx.compose:compose-bom:2024.12.01")
    implementation(composeBom)
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.foundation:foundation")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-core")
    implementation("androidx.activity:activity-compose:1.9.3")
    implementation("androidx.core:core-ktx:1.15.0")
    implementation("androidx.lifecycle:lifecycle-runtime-ktx:2.8.7")
    implementation("androidx.work:work-runtime-ktx:2.10.0")
    // Gmail sign-in (read-only bank emails), in both builds.
    implementation("com.google.android.gms:play-services-auth:21.2.0")
    // Opens the password-protected CAS PDF (CDSL/NSDL/CAMS) on the phone and extracts its text.
    implementation("com.tom-roush:pdfbox-android:2.0.27.0")

    testImplementation("junit:junit:4.13.2")
}
