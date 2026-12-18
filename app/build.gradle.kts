import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.ksp)
}

// ---------------------------------------------------------------------------
// Version: single source of truth lives in gradle.properties (VERSION_NAME /
// VERSION_CODE). Git tags must be "v<VERSION_NAME>" and CI verifies this.
// ---------------------------------------------------------------------------
val appProps = Properties().apply {
    rootProject.file("gradle.properties").inputStream().use { load(it) }
}
val appVersionName: String = appProps.getProperty("VERSION_NAME", "0.0.0")
val appVersionCode: Int = appProps.getProperty("VERSION_CODE", "1").toInt()
// Isolated CI trials coexist with installed builds; no signing-key/data-loss workaround.
val isolatedTrial = providers.gradleProperty("isolatedTrial").orNull == "true"

// ---------------------------------------------------------------------------
// Release signing. Values live in keystore.properties at the repo root
// (gitignored). CI generates it from the RELEASE_KEYSTORE_* secrets; local
// developers may create it manually. No file = release variant stays
// unsigned (only assembleDebug runs on plain CI).
// ---------------------------------------------------------------------------
val keystorePropertiesFile = rootProject.file("keystore.properties")
val keystoreProperties = Properties().apply {
    if (keystorePropertiesFile.exists()) {
        keystorePropertiesFile.inputStream().use { load(it) }
    }
}


tasks.withType<Test>().configureEach {
    testLogging {
        events("failed", "skipped")
        exceptionFormat = org.gradle.api.tasks.testing.logging.TestExceptionFormat.FULL
        showStackTraces = true
        showCauses = true
        showStandardStreams = false
    }
}

android {
    namespace = "com.aumakua.app"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.aumakua.app"
        manifestPlaceholders["appLabel"] = if (isolatedTrial) "Aumakua beta${appVersionName.substringAfterLast('.')}" else "@string/app_name"
        minSdk = 29
        targetSdk = 35
        versionCode = appVersionCode
        versionName = appVersionName

        // CI emulator builds keep their own ABI; downloadable phone tests are ARM64 only.
        providers.gradleProperty("targetAbi").orNull?.let { requested ->
            require(requested in setOf("arm64-v8a", "x86_64")) { "Unsupported targetAbi: $requested" }
            ndk { abiFilters += requested }
        }

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"

        buildConfigField("String", "VERSION_NAME", "\"$appVersionName\"")
        buildConfigField("int", "VERSION_CODE", "$appVersionCode")
        // GitHub repository used by the in-app update checker (public repo).
        buildConfigField("String", "UPDATE_REPO", "\"PaRHaM-M0/Aumakua\"")
        // SHA-256 of the release signing certificate (lowercase hex, no colons).
        // Populated after the release keystore is generated; empty = skip
        // signer-pin verification (checksum + HTTPS still enforced).
        buildConfigField("String", "EXPECTED_SIGNER_SHA256", "\"${signerSha256()}\"")
    }

    splits {
        abi {
            isEnable = providers.gradleProperty("releaseAbiSplits").orNull == "true"
            reset()
            include("arm64-v8a", "x86_64")
            isUniversalApk = false
        }
    }

    signingConfigs {
        if (keystorePropertiesFile.exists()) {
            create("release") {
                storeFile = rootProject.file(keystoreProperties.getProperty("storeFile", ""))
                storePassword = keystoreProperties.getProperty("storePassword", "")
                keyAlias = keystoreProperties.getProperty("keyAlias", "")
                keyPassword = keystoreProperties.getProperty("keyPassword", "")
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
            if (keystorePropertiesFile.exists()) {
                signingConfig = signingConfigs.getByName("release")
            }
        }
        debug {
            applicationIdSuffix = if (isolatedTrial) ".trial.b$appVersionCode" else ".debug"
            versionNameSuffix = "-debug"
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
    sourceSets["main"].assets.srcDir(layout.buildDirectory.dir("generated/mediaEngine/assets"))
    sourceSets["main"].jniLibs.srcDir(layout.buildDirectory.dir("generated/jsRuntime/jniLibs"))
    packaging {
        // The source-built replacement uses the wrapper's existing runtime path.
        // CI verifies its build ID in the APK; never ship a second runtime name.
        jniLibs.pickFirsts += "**/libqjs.so"
        jniLibs.useLegacyPackaging = true
        resources {
            excludes += "/META-INF/{AL2.0,LGPL2.1}"
        }
    }
    testOptions {
        unitTests.isReturnDefaultValues = true
    }
}

fun signerSha256(): String {
    val f = rootProject.file("signer.sha256")
    return if (f.exists()) f.readText().trim() else ""
}

dependencies {
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.activity.compose)
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.ui.graphics)
    implementation(libs.androidx.compose.ui.tooling.preview)
    implementation(libs.androidx.compose.material3)
    implementation(libs.androidx.compose.material.icons)
    implementation(libs.androidx.navigation.compose)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.room.runtime)
    implementation(libs.androidx.room.ktx)
    ksp(libs.androidx.room.compiler)
    implementation(libs.androidx.work.runtime.ktx)
    implementation(libs.androidx.security.crypto)
    implementation(libs.okhttp)
    implementation("org.jsoup:jsoup:1.18.3")
    implementation(libs.coil.compose)
    implementation(libs.kotlinx.coroutines.android)
    implementation("io.github.junkfood02.youtubedl-android:library:0.18.1")
    implementation("io.github.junkfood02.youtubedl-android:ffmpeg:0.18.1")

    testImplementation(libs.junit)
    testImplementation("com.squareup.okhttp3:mockwebserver:4.12.0")
    testImplementation("org.json:json:20240303")
    androidTestImplementation("androidx.work:work-testing:2.10.0")
    androidTestImplementation(libs.androidx.junit)
    androidTestImplementation(platform(libs.androidx.compose.bom))
    androidTestImplementation("androidx.compose.ui:ui-test-junit4")
    androidTestImplementation(libs.androidx.espresso.core)
    debugImplementation("androidx.compose.ui:ui-test-manifest")
    debugImplementation(libs.androidx.compose.ui.tooling)
}

// Downloaded executables are never fetched or updated by the installed app.
val requireMediaEngine by tasks.registering {
    doLast {
        check(layout.buildDirectory.file("generated/jsRuntime/jniLibs/arm64-v8a/libqjs.so").get().asFile.exists()) {
            "Run python3 tools/prepare_js_runtime.py before Gradle (fixed, hash-locked QuickJS)."
        }
        check(layout.buildDirectory.file("generated/mediaEngine/assets/media-engine/yt-dlp.zip").get().asFile.exists()) {
            "Run python3 tools/prepare_media_engine.py before Gradle (hash-locked media engine)."
        }
        check(layout.buildDirectory.file("generated/mediaEngine/assets/media-engine/streamrip.zip").get().asFile.exists()) {
            "Run python3 tools/prepare_media_engine.py before Gradle (pinned Streamrip SoundCloud client)."
        }
    }
}
tasks.named("preBuild").configure { dependsOn(requireMediaEngine) }
