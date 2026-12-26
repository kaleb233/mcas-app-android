import org.jetbrains.kotlin.gradle.dsl.JvmTarget
import java.time.Duration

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
        // Standalone mode's SQLite comes with the app (about 1.2 MB per ABI): phones, older phones and the emulator.
        ndk { abiFilters += listOf("arm64-v8a", "armeabi-v7a", "x86_64") }
        // Only the device tests (the phone's own database, the sync, the reminder) run on Android; everything else on the JVM.
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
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
        resValues = true
    }
    testOptions {
        unitTests {
            isIncludeAndroidResources = true
            // Gradle gives a test JVM 512 MB: too little for whole pages at 200 % font next to a thousand other pictures.
            all { it.maxHeapSize = "2g" }
        }
    }
    lint {
        // targetSdk stays at 36 (the newest level Robolectric runs) until the screenshot tests can follow.
        disable += "OldTargetApi"
        // Also checks :client (plain JVM) against the app's minSdk: Java APIs that Android lacks show up here.
        checkDependencies = true
    }
}

// For the menu of the app's icon (res/xml/shortcuts.xml): its intents need the package of this very build.
androidComponents {
    onVariants { variant -> variant.makeResValueKey("string", "application_id").let { variant.resValues.put(it, com.android.build.api.variant.ResValue(variant.applicationId.get())) } }
}


kotlin {
    compilerOptions {
        jvmTarget.set(JvmTarget.JVM_17)
    }
}

// Unit tests run standalone mode on real SQLite: the Android build of the bundled driver loads `sqliteJni` from
// java.library.path, which AGP fills from the unit tests' jniLibs folders. The JVM build of the same version carries
// the library for the computer running the tests.
val sqliteNatives: Configuration = configurations.create("sqliteNatives") {
    isTransitive = false
    isCanBeConsumed = false
    attributes {
        attribute(Usage.USAGE_ATTRIBUTE, objects.named(Usage.JAVA_RUNTIME))
        attribute(Category.CATEGORY_ATTRIBUTE, objects.named(Category.LIBRARY))
    }
}
dependencies.add(sqliteNatives.name, libs.androidx.sqlite.bundled.jvm)
val hostNatives: String = run {
    val os = System.getProperty("os.name").lowercase()
    val arm = System.getProperty("os.arch") in setOf("aarch64", "arm64")
    when {
        "linux" in os -> if (arm) "linux_arm64" else "linux_x64"
        "mac" in os -> "osx_arm64"
        else -> "windows_x64"
    }
}
val sqliteNativesDir = layout.buildDirectory.dir("sqlite-natives")
val extractSqliteNatives = tasks.register<Sync>("extractSqliteNatives") {
    from({ sqliteNatives.map { zipTree(it) } }) {
        include("natives/$hostNatives/*")
        eachFile { path = name }
        includeEmptyDirs = false
    }
    into(sqliteNativesDir)
}
android.sourceSets.getByName("test").jniLibs.srcDir(sqliteNativesDir.get().asFile)
tasks.withType<Test>().configureEach { dependsOn(extractSqliteNatives) }

// The app operated as a whole (AppFlowTest) needs Robolectric and SQLite together. Robolectric loads the library in a
// class loader of its own and the JVM then refuses it to every other one: this test gets a JVM to itself.
val flowTests = "io.github.kaleb233.mcas.AppFlowTest"
tasks.withType<Test>().matching { it.name != "appFlowTest" }.configureEach { filter.excludeTestsMatching(flowTests) }
afterEvaluate {
    val unitTests = tasks.named<Test>("testDebugUnitTest")
    tasks.register<Test>("appFlowTest") {
        description = "Operates the app on real SQLite with a server in the same process."
        group = "verification"
        val like = unitTests.get()
        dependsOn(like.taskDependencies)
        testClassesDirs = like.testClassesDirs
        classpath = like.classpath
        systemProperties(like.systemProperties)
        systemProperty("java.library.path", sqliteNativesDir.get().asFile.path)
        jvmArgs(like.jvmArgs.orEmpty())
        jvmArgumentProviders.addAll(like.jvmArgumentProviders)
        filter.includeTestsMatching(flowTests)
        // A page that never comes to rest would otherwise wait forever.
        timeout = Duration.ofMinutes(5)
        testLogging {
            events("failed")
            exceptionFormat = org.gradle.api.tasks.testing.logging.TestExceptionFormat.FULL
        }
    }
}

dependencies {
    implementation(project(":designsystem"))
    implementation(project(":client"))
    implementation(project(":local"))
    implementation(libs.androidx.sqlite.bundled)
    implementation(libs.mcas.core)
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.lifecycle.viewmodel.savedstate)
    implementation(libs.androidx.lifecycle.process)
    implementation(libs.androidx.navigation.compose)
    implementation(libs.androidx.datastore.preferences)
    implementation(libs.androidx.work.runtime)
    implementation(libs.kotlinx.coroutines.android)
    implementation(libs.kotlinx.serialization.json)
    debugImplementation(libs.compose.ui.tooling)

    testImplementation(libs.junit)
    testImplementation(libs.kotlin.test.junit)
    testImplementation(libs.kotlinx.coroutines.test)
    // A server in the same process, for the sync (core's half of it, on a database of its own).
    testImplementation(testFixtures(project(":local")))
    testImplementation(libs.robolectric)
    testImplementation(libs.androidx.test.core)
    testImplementation(libs.androidx.work.testing)
    testImplementation(libs.roborazzi)
    testImplementation(libs.roborazzi.compose)
    testImplementation(platform(libs.compose.bom))
    testImplementation(libs.compose.ui.test.junit4)
    debugImplementation(libs.compose.ui.test.manifest)

    androidTestImplementation(libs.androidx.test.runner)
    androidTestImplementation(libs.androidx.test.ext.junit)
    androidTestImplementation(libs.androidx.test.uiautomator)
    androidTestImplementation(libs.kotlin.test.junit)
    // Core's contract of the sync and a server in the same process, both on the phone's SQLite.
    androidTestImplementation(testFixtures(libs.mcas.core))
    androidTestImplementation(testFixtures(project(":local")))
}
