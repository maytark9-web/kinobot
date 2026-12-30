// arm64-v8a only by default: the universal build is 4x the size and the deliverable has to
// travel over chat. Build the universal APK with -PuniversalAbi=true (see README).
val universalAbi = (project.findProperty("universalAbi") as String?)?.toBoolean() ?: false

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    // Renders the real layouts on the JVM (layoutlib, the engine behind Android Studio previews)
    // so the design can be inspected without a device. Only used by :app:recordPaparazziDebug.
    id("app.cash.paparazzi") version "1.3.5"
}

// Paparazzi 2.x pulls coroutines built with a newer Kotlin than this project compiles with.
// Pin the version the app already uses so the screenshot harness compiles.
configurations.configureEach {
    resolutionStrategy.eachDependency {
        if (requested.group == "org.jetbrains.kotlinx" && requested.name.startsWith("kotlinx-coroutines")) {
            useVersion("1.8.1")
        }
        if (requested.group == "org.jetbrains.kotlin" && requested.name.startsWith("kotlin-stdlib")) {
            useVersion("2.0.21")
        }
    }
}

android {
    namespace = "ai.maytark.kinobot"
    compileSdk = 35

    defaultConfig {
        applicationId = "ai.maytark.kinobot"
        minSdk = 26
        targetSdk = 35
        versionCode = 12
        versionName = "1.11"
        resourceConfigurations += listOf("ar", "en")
        ndk {
            if (!universalAbi) abiFilters += listOf("arm64-v8a")
        }
    }

    buildTypes {
        debug {
            // Shrinking (not obfuscation) is what keeps the deliverable under the size a chat
            // attachment allows; keep rules live in proguard-rules.pro.
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
            // unstripped native libraries are most of the APK; strip them for the debug build too
            ndk {
                debugSymbolLevel = "NONE"
            }
        }
        release {
            isMinifyEnabled = false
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

    testOptions {
        unitTests.all {
            it.maxHeapSize = "1024m"
        }
    }

    lint {
        abortOnError = false
        checkReleaseBuilds = false
    }

    androidResources {
        // The phrase pack is played straight from assets with MediaPlayer.openFd, which needs
        // the clips stored uncompressed.
        noCompress += listOf("wav", "ogg", "mp3", "m4a")
    }

    packaging {
        // Compress the native libraries inside the APK (default is to store them). Costs a little
        // install time, saves about half the APK size, which is what makes it sendable over chat.
        jniLibs {
            useLegacyPackaging = true
        }
        resources {
            excludes += setOf("META-INF/DEPENDENCIES", "META-INF/LICENSE*", "META-INF/NOTICE*")
        }
    }
}

dependencies {
    implementation("androidx.core:core-ktx:1.13.1")
    implementation("androidx.appcompat:appcompat:1.7.0")
    implementation("com.google.android.material:material:1.12.0")
    implementation("androidx.constraintlayout:constraintlayout:2.1.4")
    implementation("androidx.lifecycle:lifecycle-runtime-ktx:2.8.7")
    implementation("androidx.activity:activity-ktx:1.9.3")
    implementation("androidx.security:security-crypto:1.1.0-alpha06")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.8.1")

    // Offline wake word, engine 2 (no account needed).
    implementation("com.alphacephei:vosk-android:0.3.47@aar")
    implementation("net.java.dev.jna:jna:5.13.0@aar")

    // Arabic OCR. ML Kit has no Arabic model, so Arabic screen text goes through Tesseract
    // with the `ara` model; the traineddata files ship in assets/tessdata.zip (offline).
    // ML Kit stays as the fallback for Latin-only frames.
    implementation("com.github.adaptech-cz.Tesseract4Android:tesseract4android:4.7.0")

    // On-device text recognition for the screen reader. ML Kit's recogniser is Latin only:
    // it has no Arabic model at all (the ML Kit text-recognition family covers Latin,
    // Chinese, Devanagari, Japanese and Korean). Arabic screen text needs another engine,
    // which this build does not carry yet — see README.
    // Unbundled on purpose: the bundled Latin model costs ~3 MB of APK, and this build has
    // a 20 MB ceiling. The model is fetched once through Google Play services.
    implementation("com.google.android.gms:play-services-mlkit-text-recognition:19.0.2")

    // On-device translation, optional (models download once per language).
    implementation("com.google.mlkit:translate:17.0.3")
    implementation("com.google.mlkit:language-id:17.0.6")

    testImplementation("junit:junit:4.13.2")

    // Offline wake word, engine 1 (needs a free Picovoice AccessKey).
    implementation("ai.picovoice:porcupine-android:3.0.2")
}
