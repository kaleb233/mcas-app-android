import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    alias(libs.plugins.kotlin.jvm)
    alias(libs.plugins.android.lint)
    `java-library`
    `java-test-fixtures`
}

// The phone's own database (standalone mode, ADR 0021) as plain Kotlin/JVM like :client: its tests run on the JVM
// with the JVM build of the same bundled SQLite and share the API contract with the client's integration tests.
kotlin {
    compilerOptions {
        jvmTarget.set(JvmTarget.JVM_17)
        freeCompilerArgs.add("-Xjdk-release=17")
    }
}

java {
    sourceCompatibility = JavaVersion.VERSION_17
    targetCompatibility = JavaVersion.VERSION_17
}

dependencies {
    api(project(":client"))
    // Only the driver interfaces: they are the same on Android and the JVM, the bundled driver itself is not.
    api(libs.androidx.sqlite)

    // A server in the same process for the sync's tests, here and in the app. Without a driver: the app brings its own.
    testFixturesImplementation(libs.kotlin.test.junit)

    testImplementation(libs.androidx.sqlite.bundled)
    testImplementation(testFixtures(project(":client")))
    testImplementation(testFixtures(libs.mcas.core))
    testImplementation(libs.junit)
    testImplementation(libs.kotlin.test.junit)
    testImplementation(libs.kotlinx.coroutines.test)
}

tasks.test {
    testLogging {
        events("failed")
        exceptionFormat = org.gradle.api.tasks.testing.logging.TestExceptionFormat.FULL
    }
}
