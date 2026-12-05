plugins {
    kotlin("jvm")
    kotlin("plugin.serialization")
}

kotlin {
    jvmToolchain(libs.versions.jdk.get().toInt())
}

dependencies {
    implementation(project(":common"))
    implementation(libs.kotlin.coroutines)
    implementation(libs.kotlin.serialization.json)
    implementation(libs.logging.kotlin)
    implementation(libs.mcp.server)
    implementation(libs.ktor.server.cio)

    testImplementation(project(":db-sqlite"))
    testImplementation(libs.mcp.client)
    testImplementation(libs.ktor.client.okhttp)
    testImplementation(libs.logging.logback)
    testImplementation(libs.bundles.test.junit5)
    testImplementation(libs.kotlin.coroutines.test)
}

tasks.test {
    useJUnitPlatform()
}
