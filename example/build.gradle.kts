plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
}

// Project and address come from Gradle properties, to test against the local
// help center without changing code: -PbearsoupProject=... -PbearsoupHost=...
val bearsoupProject = providers.gradleProperty("bearsoupProject").getOrElse("acme")
val bearsoupHost = providers.gradleProperty("bearsoupHost").getOrElse("")

android {
    namespace = "app.bearsoup.example"
    compileSdk = 36

    defaultConfig {
        applicationId = "app.bearsoup.example.android"
        minSdk = 24
        targetSdk = 36
        versionCode = 1
        versionName = "1.0"
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        buildConfigField("String", "BEARSOUP_PROJECT", "\"$bearsoupProject\"")
        buildConfigField("String", "BEARSOUP_HOST", "\"$bearsoupHost\"")
    }

    buildFeatures {
        buildConfig = true
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}

kotlin {
    compilerOptions {
        jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17)
    }
}

dependencies {
    implementation(project(":bearsoup"))
    implementation(libs.androidx.activity)

    androidTestImplementation(libs.androidx.junit)
    androidTestImplementation(libs.androidx.test.runner)
    androidTestImplementation(libs.androidx.uiautomator)
}
