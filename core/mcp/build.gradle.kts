plugins {
    alias(libs.plugins.logfox.kotlin.jvm)
}

dependencies {
    api(libs.gson)
    api(libs.kotlinx.coroutines.core)

    testImplementation(libs.junit)
}
