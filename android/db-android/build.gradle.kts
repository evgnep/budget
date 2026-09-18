plugins {
    alias(libs.plugins.android.library)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.kotlin.kapt)
    kotlin("plugin.serialization")
}

android {
    namespace = "su.nepom.budget.db.android"
    compileSdk = 37

    defaultConfig {
        minSdk = 26
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_21
        targetCompatibility = JavaVersion.VERSION_21
    }

    kotlin {
        jvmToolchain(libs.versions.jdk.get().toInt())
    }

    testOptions {
        unitTests {
            isIncludeAndroidResources = true
        }
    }
}

dependencies {
    implementation(project(":common"))
    implementation(libs.room.runtime)
    kapt(libs.room.compiler)
    // Room 2.8.x compiler bundles kotlin-metadata-jvm 2.3.x, which rejects Kotlin 2.4.0 class
    // metadata. Pull the matching version onto the annotation-processor classpath.
    kapt("org.jetbrains.kotlin:kotlin-metadata-jvm:2.4.0")

    implementation(libs.kotlin.coroutines)
    implementation(libs.kotlin.datetime)
    implementation(libs.kotlin.serialization.json)
    implementation(libs.logging.kotlin)
    // kotlin-logging-jvm does not pull slf4j-api itself; the desktop gets it via logback.
    implementation("org.slf4j:slf4j-api:2.0.16")

    testImplementation(libs.test.assertj)
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.robolectric:robolectric:4.14.1")
    testImplementation("androidx.test:core:1.6.1")
    testImplementation(libs.kotlin.coroutines)
    testImplementation("org.slf4j:slf4j-api:2.0.16")
    testRuntimeOnly("org.slf4j:slf4j-nop:2.0.16")
}
