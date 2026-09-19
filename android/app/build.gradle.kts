plugins {
  alias(libs.plugins.android.application)
  alias(libs.plugins.kotlin.compose)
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

  buildTypes {
    release {
      isMinifyEnabled = false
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
}
