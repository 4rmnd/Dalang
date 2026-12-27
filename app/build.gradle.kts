plugins {
    alias(libs.plugins.android.application)
}

android {
    namespace = "app.remotetv"
    compileSdk {
        version = release(37)
    }

    defaultConfig {
        applicationId = "app.remotetv"
        minSdk = 23
        targetSdk = 23
        versionCode = 1
        versionName = "1.0"
    }

    lint {
        checkReleaseBuilds = false
        abortOnError = false
    }

    buildTypes {
        release {
            isMinifyEnabled = false
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}

dependencies {
    implementation(libs.androidx.core.ktx)
    implementation("com.google.zxing:core:3.5.3")
}
