plugins {
    alias(libs.plugins.android.library)
    alias(libs.plugins.kotlin.android)
    `maven-publish`
}

group = "com.github.bearsoupapp"
version = "0.1.1"

android {
    namespace = "app.bearsoup.sdk"
    compileSdk = 36

    defaultConfig {
        minSdk = 24
        consumerProguardFiles("consumer-rules.pro")
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    publishing {
        singleVariant("release") {
            withSourcesJar()
        }
    }
}

kotlin {
    compilerOptions {
        jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17)
    }
}

dependencies {
    implementation(libs.androidx.core)
    implementation(libs.androidx.activity)
    implementation(libs.androidx.webkit)

    testImplementation(libs.junit)
    // Android's org.json is a stub in JVM tests.
    testImplementation(libs.json)
}

publishing {
    publications {
        register<MavenPublication>("release") {
            artifactId = "bearsoup-android"
            afterEvaluate { from(components["release"]) }
            pom {
                name.set("Bearsoup Android SDK")
                description.set("The Bearsoup chat inside your Android app: AI and human support, push notifications.")
                url.set("https://github.com/bearsoupapp/bearsoup-android")
                licenses {
                    license {
                        name.set("MIT")
                        url.set("https://opensource.org/licenses/MIT")
                    }
                }
            }
        }
    }
}
