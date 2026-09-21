import java.util.Properties

plugins {
  alias(libs.plugins.android.application)
  alias(libs.plugins.kotlin.compose)
  kotlin("plugin.serialization")
}

// local.properties is gitignored - keystore path/passwords live there, not in the build script.
val localProperties = Properties().apply {
  val file = rootProject.file("local.properties")
  if (file.exists()) file.inputStream().use { load(it) }
}

android {
  namespace = "su.nepom.budget.android"
  compileSdk = 37
  buildToolsVersion = "36.0.0"

  defaultConfig {
    applicationId = "su.nepom.budget.android"
    minSdk = 26
    targetSdk = 37
    versionCode = 1
    versionName = rootProject.version.toString()
  }

  val releaseStoreFilePath = localProperties.getProperty("release.storeFile")

  // Only registered when local.properties has the keystore - keeps CI (no local.properties)
  // building an unsigned release APK instead of failing on an incomplete signing config.
  if (releaseStoreFilePath != null) {
    signingConfigs {
      create("release") {
        storeFile = file(releaseStoreFilePath)
        storePassword = localProperties.getProperty("release.storePassword")
        keyAlias = localProperties.getProperty("release.keyAlias")
        keyPassword = localProperties.getProperty("release.keyPassword")
      }
    }
  }

  buildTypes {
    debug {
      applicationIdSuffix = ".debug"
    }
    release {
      isMinifyEnabled = false
      if (releaseStoreFilePath != null) {
        signingConfig = signingConfigs.getByName("release")
      }
    }
  }

  compileOptions {
    sourceCompatibility = JavaVersion.VERSION_21
    targetCompatibility = JavaVersion.VERSION_21
  }

  kotlin {
    jvmToolchain(libs.versions.jdk.get().toInt())
  }

  buildFeatures {
    compose = true
    buildConfig = true
  }

  testOptions {
    unitTests {
      isIncludeAndroidResources = true
    }
  }
}

dependencies {
  implementation(libs.android.core.ktx)
  implementation(libs.android.activity.compose)
  implementation(platform(libs.android.compose.bom))
  implementation(libs.android.compose.ui)
  implementation(libs.android.compose.ui.tooling.preview)
  implementation(libs.android.compose.material3)
  implementation(libs.android.compose.material.icons.extended)
  implementation(libs.android.lifecycle.viewmodel.compose)
  implementation(libs.android.lifecycle.runtime.compose)
  implementation(libs.android.paging.runtime)
  implementation(libs.android.paging.compose)
  implementation(libs.android.navigation.compose)
  implementation(libs.kotlin.serialization.core)
  implementation(libs.koin.android)
  implementation(libs.koin.androidx.compose)
  implementation(libs.kotlin.coroutines)
  implementation(libs.logging.kotlin)
  implementation(project(":common"))
  implementation(project(":events"))
  implementation(project(":android:db-android"))
  // slf4j provider for kotlin-logging at runtime (writes to logcat via android.util.Log).
  runtimeOnly(libs.logging.logback.android)
  debugImplementation(libs.android.compose.ui.tooling)

  testImplementation("junit:junit:4.13.2")
  testImplementation(libs.test.robolectric)
  testImplementation(libs.android.test.core)
  testImplementation(libs.android.compose.ui.test.junit4)
  testImplementation(libs.android.compose.ui.test.manifest)
  testImplementation(libs.koin.test)
  testImplementation(libs.kotlin.coroutines.test)
  testImplementation(libs.test.assertj)
  // logback-android (main runtimeOnly above) leaks onto the test runtime classpath too and wins
  // as the slf4j provider there, silently swallowing logs - it's built for writing to
  // android.util.Log/assets config, not for reading src/test/resources/logback.xml. Exclude it for
  // tests and use plain logback-classic instead, same as the desktop module.
  testRuntimeOnly(libs.logging.logback)
}

androidComponents {
  onVariants(selector().withBuildType("release")) { variant ->
    variant.outputs.forEach { output ->
      output.outputFileName.set("budget.apk")
    }
  }
}

// AGP names the local-unit-test runtime classpath per variant (e.g. testDebugRuntimeClasspath),
// created lazily - configureEach (not named()) is needed to reach it without a hardcoded variant.
configurations.configureEach {
  if (name.contains("Test") && name.endsWith("RuntimeClasspath")) {
    exclude(group = "com.github.tony19", module = "logback-android")
  }
}
