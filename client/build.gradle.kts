import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    alias(libs.plugins.kotlin.jvm)
    alias(libs.plugins.android.lint)
    `java-library`
    `java-test-fixtures`
}

// Plain Kotlin/JVM, so the API client runs in unit tests without Android; bytecode and APIs as for the app.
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
    api(libs.mcas.core)
    api(libs.kotlinx.coroutines.core)
    implementation(libs.ktor.client.core)
    implementation(libs.ktor.client.okhttp)
    implementation(libs.okhttp)

    // The contract every McasApi keeps (ApiContract): run against the server here, against the phone's database in
    // :local. And the real server for the integration tests of both modules (TestServer).
    testFixturesImplementation(libs.junit)
    testFixturesImplementation(libs.kotlin.test.junit)

    testImplementation(libs.junit)
    testImplementation(libs.kotlin.test.junit)
    testImplementation(libs.kotlinx.coroutines.test)
    testImplementation(libs.ktor.client.mock)
    testImplementation(libs.okhttp.mockwebserver)
    testImplementation(libs.okhttp.tls)
}

// Integration tests against a real server: by default the one in the backend submodule (built with installDist and
// started on the JVM, no Docker); with MCAS_TEST_SERVER=<url> an already running one, e.g. the published image.
val backendDir: File = rootProject.file(providers.gradleProperty("mcas.backendDir").orElse("backend").get())
val externalServer: String? = providers.environmentVariable("MCAS_TEST_SERVER").orNull

testing {
    suites {
        register<JvmTestSuite>("integrationTest") {
            useJUnit(libs.versions.junit)
            dependencies {
                implementation(project())
                implementation(testFixtures(project()))
                implementation(libs.kotlin.test.junit)
                implementation(libs.kotlinx.coroutines.test)
            }
            targets.all {
                testTask.configure {
                    description = "Runs the client against a real MCAS server."
                    shouldRunAfter(tasks.named("test"))
                    // Always runs: the server under test may have changed without this module changing.
                    outputs.upToDateWhen { false }
                    if (externalServer == null) {
                        dependsOn(gradle.includedBuild("backend").task(":server:installDist"))
                        systemProperty("mcas.serverInstall", backendDir.resolve("server/build/install/mcas-server").absolutePath)
                    } else {
                        systemProperty("mcas.testServer", externalServer)
                    }
                    testLogging {
                        events("failed")
                        exceptionFormat = org.gradle.api.tasks.testing.logging.TestExceptionFormat.FULL
                    }
                }
            }
        }
    }
}
