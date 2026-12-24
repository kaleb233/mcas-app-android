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

// The sync against a real server, like the client's integration tests (see client/build.gradle.kts).
val backendDir: File = rootProject.file(providers.gradleProperty("mcas.backendDir").orElse("backend").get())
val externalServer: String? = providers.environmentVariable("MCAS_TEST_SERVER").orNull

testing {
    suites {
        register<JvmTestSuite>("integrationTest") {
            useJUnit(libs.versions.junit)
            dependencies {
                implementation(project())
                implementation(testFixtures(project(":client")))
                implementation(libs.androidx.sqlite.bundled)
                implementation(libs.kotlin.test.junit)
                implementation(libs.kotlinx.coroutines.test)
            }
            targets.all {
                testTask.configure {
                    description = "Syncs phones with a real MCAS server."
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

tasks.test {
    testLogging {
        events("failed")
        exceptionFormat = org.gradle.api.tasks.testing.logging.TestExceptionFormat.FULL
    }
}
