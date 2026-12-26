import java.util.Properties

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
        versionCode = 16
        versionName = "1.2.1"
        // Not a test suite: reports HDR on a real display, see HdrCheck
        testInstrumentationRunner = "com.sparkweather.app.HdrCheck"
    }

    // The key of the published app lies outside the repository: -PreleaseKey=<path of a properties file>
    // with storeFile, storePassword, keyAlias and keyPassword
    val releaseKey = providers.gradleProperty("releaseKey").orNull?.let { path ->
        val key = Properties().apply { file(path).inputStream().use { load(it) } }
        signingConfigs.create("release") {
            storeFile = file(key.getProperty("storeFile"))
            storePassword = key.getProperty("storePassword")
            keyAlias = key.getProperty("keyAlias")
            keyPassword = key.getProperty("keyPassword")
        }
    }

    buildTypes {
        // Display Lab is a tool for development. Speed is measured on release builds, which can ask for it
        val labInRelease = providers.gradleProperty("displayLab").map { it.toBoolean() }.getOrElse(false)
        debug {
            buildConfigField("boolean", "HAS_DISPLAY_LAB", "true")
        }
        release {
            // Not for the size alone: a phone runs a fresh install without compiling it, and code that R8
            // has shrunk and inlined gets the first screens done in far less of that slow time
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            // A build for one's own phone, installable as it comes, is signed with the debug key
            signingConfig = if (labInRelease && releaseKey == null) signingConfigs.getByName("debug") else releaseKey
            buildConfigField("boolean", "HAS_DISPLAY_LAB", "$labInRelease")
        }
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }

    androidResources {
        generateLocaleConfig = true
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
