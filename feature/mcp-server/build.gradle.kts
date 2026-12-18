plugins {
    alias(libs.plugins.logfox.android.library)
    alias(libs.plugins.logfox.android.hilt)
}

android {
    namespace = "com.f0x1d.logfox.feature.mcp.server"

    buildFeatures {
        buildConfig = true
    }
}

dependencies {
    api(projects.core.mcp)

    implementation(projects.core.di)
    implementation(projects.core.context)
    implementation(projects.strings)
    implementation(projects.feature.logging.api)
    implementation(projects.feature.filters.api)
    implementation(projects.feature.preferences.api)
    implementation(projects.feature.terminals.api)

    implementation(libs.gson)
    implementation(libs.kotlinx.coroutines.core)
    implementation(libs.androidx.core)
    implementation(libs.androidx.preference)
    implementation(libs.androidx.fragment)
    implementation(libs.androidx.lifecycle.service)
    implementation(libs.timber)

    testImplementation(libs.junit)
    testImplementation(libs.kotlinx.coroutines.core)
}
