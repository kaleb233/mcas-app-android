import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.kotlin.serialization)
    alias(libs.plugins.roborazzi)
}

// Releases get their number from the CI (next v0.1.N tag); previews use the run number; local builds are 0.1.1.
val buildNumber = providers.environmentVariable("MCAS_VERSION_CODE")
    .orElse(providers.environmentVariable("GITHUB_RUN_NUMBER"))
    .map { it.toInt() }
    .orElse(1)
    .get()

// Signing keys exist only as CI secrets: the workflow writes the keystore to a temporary file and passes its path
// and passwords through these variables. Without them, preview builds fall back to the debug key and release
// builds stay unsigned.
val keystoreFile = providers.environmentVariable("MCAS_KEYSTORE_FILE").orNull
val signedByCi = keystoreFile != null && file(keystoreFile).exists()

android {
    namespace = "io.github.kaleb233.mcas"
    compileSdk = 37
    compileSdkMinor = 2

    defaultConfig {
        applicationId = "io.github.kaleb233.mcas"
        minSdk = 29
        targetSdk = 36
        versionCode = buildNumber
        versionName = "0.1.$buildNumber"
    }

    signingConfigs {
        if (signedByCi) {
            create("ci") {
                storeFile = file(keystoreFile!!)
                storePassword = providers.environmentVariable("MCAS_KEYSTORE_PASSWORD").get()
                keyAlias = providers.environmentVariable("MCAS_KEY_ALIAS").get()
                keyPassword = providers.environmentVariable("MCAS_KEY_PASSWORD").get()
            }
        }
    }

    buildTypes {
        debug {
            applicationIdSuffix = ".debug"
            versionNameSuffix = "-debug"
        }
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            if (signedByCi) signingConfig = signingConfigs.getByName("ci")
        }
        // One APK per pull request, built like the release (R8 problems show up early), installable next to it;
        // a stable key lets previews update each other.
        create("preview") {
            initWith(getByName("release"))
            applicationIdSuffix = ".preview"
            versionNameSuffix = "-preview"
            matchingFallbacks += "release"
            signingConfig = if (signedByCi) signingConfigs.getByName("ci") else signingConfigs.getByName("debug")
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
    testOptions {
        unitTests.isIncludeAndroidResources = true
    }
    lint {
        // targetSdk stays at 36 (the newest level Robolectric runs) until the screenshot tests can follow.
        disable += "OldTargetApi"
        // Also checks :client (plain JVM) against the app's minSdk: Java APIs that Android lacks show up here.
        checkDependencies = true
    }
}

kotlin {
    compilerOptions {
        jvmTarget.set(JvmTarget.JVM_17)
    }
}

dependencies {
    implementation(project(":designsystem"))
    implementation(project(":client"))
    implementation(libs.mcas.core)
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.lifecycle.viewmodel.savedstate)
    implementation(libs.androidx.lifecycle.process)
    implementation(libs.androidx.navigation.compose)
    implementation(libs.androidx.datastore.preferences)
    implementation(libs.kotlinx.coroutines.android)
    implementation(libs.kotlinx.serialization.json)
    debugImplementation(libs.compose.ui.tooling)

    testImplementation(libs.junit)
    testImplementation(libs.kotlin.test.junit)
    testImplementation(libs.kotlinx.coroutines.test)
    testImplementation(libs.robolectric)
    testImplementation(libs.androidx.test.core)
    testImplementation(libs.roborazzi)
    testImplementation(libs.roborazzi.compose)
    testImplementation(platform(libs.compose.bom))
    testImplementation(libs.compose.ui.test.junit4)
    debugImplementation(libs.compose.ui.test.manifest)
}
