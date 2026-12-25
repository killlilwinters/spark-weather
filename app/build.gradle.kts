plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
}

android {
    namespace = "com.sparkweather.app"
    compileSdk {
        version = release(37) {
            minorApiLevel = 1
        }
    }

    defaultConfig {
        applicationId = "com.sparkweather.app"
        minSdk = 33
        targetSdk = 37
        versionCode = 2
        versionName = "0.2.0-phase2"
        // Not a test suite: reports HDR on a real display, see HdrCheck
        testInstrumentationRunner = "com.sparkweather.app.HdrCheck"
    }

    buildTypes {
        // Display Lab is a tool for development. Speed is measured on release builds, which can ask for it
        val labInRelease = providers.gradleProperty("displayLab").map { it.toBoolean() }.getOrElse(false)
        debug {
            buildConfigField("boolean", "HAS_DISPLAY_LAB", "true")
        }
        release {
            isMinifyEnabled = false
            buildConfigField("boolean", "HAS_DISPLAY_LAB", "$labInRelease")
        }
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_21
        targetCompatibility = JavaVersion.VERSION_21
    }
}

dependencies {
    implementation(project(":core:model"))
    implementation(project(":core:data"))
    implementation(project(":core:designsystem"))
    implementation(project(":core:shaders"))

    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.kotlinx.coroutines.android)

    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.ui.graphics)
    implementation(libs.androidx.compose.foundation)
    implementation(libs.androidx.compose.animation)
    implementation(libs.androidx.compose.material3)
    implementation(libs.androidx.compose.runtime)
    implementation(libs.androidx.work.runtime)

    testImplementation(libs.junit)
}
